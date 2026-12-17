/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The shell's live channel: the SDK's client over the browser's WebSocket, woken when the browser comes back online.
 *
 * @packageDocumentation
 */

import { createLiveChannel, liveUrl, type HostClock, type LiveChannel } from "@parison/module-sdk/host";

import { requestWriter, signalProblem } from "../../api/client.ts";

/**
 * What the shell's live channel needs from the page.
 */
export interface ShellLiveOptions {
  /** The clock of the stores. */
  readonly clock: HostClock;
  /**
   * Returns the CSRF token the server keeps in a cookie.
   *
   * @returns the token, or `null` before the server set one
   */
  readonly csrfToken: () => string | null;
  /**
   * Names the person the channel belongs to.
   *
   * @returns the login name; `null` while the person is not at the browser, which keeps the channel closed until it is
   *   woken
   * @defaultValue nobody is named, and the channel belongs to whoever is signed in
   */
  readonly person?: () => string | null;
  /** Called when the server ended the connection because the session ended. */
  readonly sessionEnded: () => void;
  /**
   * Called when the server says the rules that decide what the person may do in a project changed (a role, a module,
   * scope or folder rule); the shell reads the permissions of the project again, so open documents turn read-only, or
   * editable, in place.
   *
   * @param projectId - the project
   * @defaultValue nothing is done
   */
  readonly accessChanged?: (projectId: string) => void;
  /**
   * Called when the server says the suggestions agents left in a project changed; the shell reads them again where
   * they are shown: in the project's inbox and beside the document.
   *
   * @param projectId - the project
   * @param documentId - the document, or `null` for a proposed creation of a document
   * @defaultValue nothing is done
   */
  readonly suggestionsChanged?: (projectId: string, documentId: string | null) => void;
}

/** Every shell channel that has not been disposed, so a test environment can stop them before it goes away. */
const openChannels = new Set<LiveChannel>();

/**
 * Reads the problem type of a refused admission check.
 *
 * @param answer - the answer
 * @returns the type, or `null` when the answer names none
 */
async function problemTypeOf(answer: Response): Promise<string | null> {
  try {
    const problem = (await answer.json()) as { readonly type?: unknown } | null;
    return typeof problem?.type === "string" ? problem.type : null;
  } catch {
    return null;
  }
}

/**
 * Creates the live channel of a signed-in user.
 *
 * @remarks
 * The channel reconnects at once when the browser reports that it is online again or the page becomes visible,
 * instead of waiting for its next attempt; disposing it stops listening to the window. When handshakes keep failing,
 * or the server closes because the session ended, it asks `GET /api/v1/live/admission` whether the session really
 * ended, because a browser does not tell why a handshake was refused. When the server waits for the person's agreement
 * to a legal document, the agreement step opens at once, and the channel goes on after it with everything not yet
 * confirmed.
 *
 * @param options - the clock, the token, the session callback and what to do when access changed
 * @returns the channel
 */
export function createShellLive(options: ShellLiveOptions): LiveChannel {
  const personNow = (): string | null => (options.person === undefined ? "" : options.person());
  const live = createLiveChannel({
    url: () => {
      const person = personNow();
      return person === null ? null : liveUrl(window.location, options.csrfToken(), person);
    },
    open: (url, protocol, events) => {
      const socket = new WebSocket(url, protocol);
      socket.onmessage = (event) => events.message(event.data);
      socket.onclose = (event) => events.close(event.code);
      return socket;
    },
    clock: options.clock,
    sessionEnded: options.sessionEnded,
    accessChanged: (projectId) => options.accessChanged?.(projectId),
    suggestionsChanged: (projectId, documentId) => options.suggestionsChanged?.(projectId, documentId),
    admission: async () => {
      try {
        const answer = await window.fetch("/api/v1/live/admission", {
          credentials: "same-origin",
          headers: { ...requestWriter().headers, Accept: "application/json" },
        });
        if (answer.status === 403) {
          signalProblem(answer.status, await problemTypeOf(answer));
        }
        return answer.status;
      } catch {
        return null;
      }
    },
  });
  const wake = (): void => {
    if (document.visibilityState !== "hidden") {
      live.wake();
    }
  };
  window.addEventListener("online", wake);
  document.addEventListener("visibilitychange", wake);
  const channel: LiveChannel = {
    ...live,
    dispose() {
      window.removeEventListener("online", wake);
      document.removeEventListener("visibilitychange", wake);
      live.dispose();
      openChannels.delete(channel);
    },
  };
  openChannels.add(channel);
  return channel;
}

/**
 * Disposes every shell live channel that is still open.
 *
 * @remarks
 * The module runtime keeps its channel for the whole page, and the channel schedules its reconnects on timers. A test
 * file that renders the runtime ends while such a timer is pending; the timer would then fire after the test
 * environment removed `window` and fail the run with an error that no test caused. The component tests' setup calls
 * this after each file.
 */
export function disposeShellLiveChannels(): void {
  for (const channel of [...openChannels]) {
    channel.dispose();
  }
}
