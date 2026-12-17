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
 * Tells the preferences when the server can be reached again.
 *
 * @packageDocumentation
 */

import type { LiveHost } from "@parison/module-sdk/host";

/**
 * Sends the settings that wait and reads all of them again as soon as the connection is back, so a change made without
 * a network does not wait for the person to leave the window and return.
 *
 * @remarks
 * Two signals are followed, because neither covers the other. The live channel notices when the server itself was gone,
 * but it is connected only while something uses it. The browser's `online` event comes on every page, but only when the
 * device was without a network.
 *
 * @param live - the live channel
 * @param reread - sends what waits and reads the preferences again
 * @param target - where the browser says that it is online; the window in a browser
 * @returns a function that stops following
 */
export function rereadPreferencesWhenBack(
  live: Pick<LiveHost, "status" | "subscribeStatus">,
  reread: () => void,
  target: Pick<EventTarget, "addEventListener" | "removeEventListener"> | null = typeof window === "undefined" ? null : window,
): () => void {
  let online = live.status() === "online";
  let everOnline = online;
  const stopLive = live.subscribeStatus(() => {
    const now = live.status() === "online";
    if (now && !online && everOnline) {
      reread();
    }
    everOnline ||= now;
    online = now;
  });
  target?.addEventListener("online", reread);
  return () => {
    stopLive();
    target?.removeEventListener("online", reread);
  };
}
