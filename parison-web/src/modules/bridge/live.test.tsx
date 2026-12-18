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
 * Tests of the shell's live channel: what it does when the server says the person's access to a document changed.
 *
 * @packageDocumentation
 */

import { createFakeHost, patience } from "@parison/module-sdk/testing";
import { afterEach, describe, expect, it, vi } from "vitest";

import { setLegalAgreementHandler } from "@/api/client";
import { createSuggestionInbox, INBOX_REFRESH_DELAY_MS } from "@/editor/suggestions/inbox";
import { forwardSuggestionsChanged } from "@/editor/suggestions/live";
import { createShellLive, disposeShellLiveChannels } from "@/modules/bridge/live";
import { createShellSuggestions } from "@/modules/bridge/suggestions";

/** The sockets the channel opened, newest last. */
const sockets: FakeSocket[] = [];

/**
 * A WebSocket the test speaks for the server.
 */
class FakeSocket {
  /** Hears the server's messages. */
  onmessage: ((event: { readonly data: string }) => void) | null = null;
  /** Hears the close. */
  onclose: ((event: { readonly code: number }) => void) | null = null;
  /** The frames the client sent. */
  readonly sent: string[] = [];

  /**
   * Opens the socket and remembers it.
   */
  constructor() {
    sockets.push(this);
  }

  /**
   * Records a frame.
   *
   * @param frame - the frame
   */
  send(frame: string): void {
    this.sent.push(frame);
  }

  /** Closes nothing: the test decides what the server does. */
  close(): void {
    // Nothing to close.
  }

  /**
   * Delivers a message from the server.
   *
   * @param message - the message
   */
  receive(message: unknown): void {
    this.onmessage?.({ data: JSON.stringify(message) });
  }
}

afterEach(() => {
  disposeShellLiveChannels();
  sockets.length = 0;
  vi.unstubAllGlobals();
  setLegalAgreementHandler(null);
});

describe("shell live channel", () => {
  it("reads the permissions of the project again when the server says the person's access to a document changed", () => {
    vi.stubGlobal("WebSocket", FakeSocket);
    const refreshed: string[] = [];
    const live = createShellLive({
      clock: createFakeHost().clock,
      csrfToken: () => "token",
      sessionEnded: () => undefined,
      accessChanged: (projectId) => refreshed.push(projectId),
    });
    live.openStream("p1", "d1", () => undefined);
    const socket = sockets.at(-1);
    expect(socket).toBeDefined();
    socket?.receive({ t: "welcome", v: 1, connection: "c-me", heartbeatMs: 20_000 });
    socket?.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket?.receive({ t: "access", doc: "d1", access: "read" });
    socket?.receive({ t: "access", doc: "d1", access: "change" });
    expect(refreshed).toEqual(["p1", "p1"]);
  });

  it("reads the suggestions again where they are shown when the server says they changed", async () => {
    vi.stubGlobal("WebSocket", FakeSocket);
    const host = createFakeHost();
    const reads: string[] = [];
    const documents = createShellSuggestions({
      list: async (projectId, documentId) => {
        reads.push(`document ${projectId}/${documentId}`);
        return [];
      },
      accept: async () => ({ status: "stale" }),
      reject: async () => undefined,
      acceptAll: async () => ({}),
      clearStale: async () => 0,
    });
    const inbox = createSuggestionInbox({
      clock: host.clock,
      requests: {
        list: async (projectId) => {
          reads.push(`inbox ${projectId}`);
          return [];
        },
        accept: async () => ({ status: "stale" }),
        reject: async () => undefined,
        acceptCall: async () => ({}),
        rejectCall: async () => 0,
        clearStale: async () => 0,
      },
    });
    const live = createShellLive({
      clock: host.clock,
      csrfToken: () => "token",
      sessionEnded: () => undefined,
      suggestionsChanged: forwardSuggestionsChanged({ inbox, documents }),
    });
    documents.subscribe("p1", "d1", () => undefined);
    inbox.subscribe("p1", () => undefined);
    live.subscribePeople("p1", () => undefined);
    await Promise.resolve();
    reads.length = 0;
    const socket = sockets.at(-1);
    socket?.receive({ t: "welcome", v: 1, connection: "c-me", heartbeatMs: 20_000 });
    socket?.receive({ t: "suggestions", project: "p1", doc: "d1" });
    socket?.receive({ t: "suggestions", project: "p1", doc: "d2" });
    socket?.receive({ t: "suggestions", project: "p1" });
    await Promise.resolve();
    // The shown document at once; the inbox once for the burst, after its short pause.
    expect(reads).toEqual(["document p1/d1"]);
    await host.clock.advance(INBOX_REFRESH_DELAY_MS);
    expect(reads).toEqual(["document p1/d1", "inbox p1"]);
  });

  it("asks for the agreement at once when the server lets go of the person, and sends what was typed after it", async () => {
    const host = createFakeHost();
    const asked: string[] = [];
    let agreed = false;
    vi.stubGlobal("WebSocket", FakeSocket);
    vi.stubGlobal("fetch", async () =>
      agreed
        ? new Response(null, { status: 204 })
        : new Response(JSON.stringify({ type: "urn:parison:problem:legal-agreement-required", status: 403 }), {
            status: 403,
            headers: { "Content-Type": "application/problem+json" },
          }),
    );
    setLegalAgreementHandler(() => asked.push("agreement"));
    const live = createShellLive({ clock: host.clock, csrfToken: () => "token", sessionEnded: () => asked.push("session") });
    const stream = live.openStream("p1", "d1", () => undefined);
    const first = sockets.at(-1);
    first?.receive({ t: "welcome", v: 1, connection: "c-me", heartbeatMs: 20_000 });
    first?.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const answer = stream.send("stroke", { cells: 3 });
    const typed = first?.sent.find((frame) => frame.includes('"stroke"'));
    expect(typed).toBeDefined();

    first?.onclose?.({ code: 4401 });
    await vi.waitFor(() => expect(asked).toEqual(["agreement"]), { timeout: patience(2000) });
    expect(sockets).toHaveLength(1);

    agreed = true;
    live.wake();
    const second = sockets.at(-1);
    expect(second).not.toBe(first);
    second?.receive({ t: "welcome", v: 1, connection: "c-new", heartbeatMs: 20_000 });
    second?.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    // The same operation under the same id; on the new connection the number of the run is new, and it says that it is late.
    const before = JSON.parse(typed ?? "{}") as { id: string; run: number };
    expect(before).not.toHaveProperty("late");
    expect(second?.sent.map((frame) => JSON.parse(frame) as unknown)).toContainEqual({ ...before, run: before.run + 1, late: true });
    const id = before.id;
    second?.receive({ t: "ack", doc: "d1", id, seq: 1 });
    expect((await answer).status).toBe("accepted");
    expect(asked).toEqual(["agreement"]);
  });
});
