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
 * Small hooks the editor frame shares: the current time that moves on, and media queries.
 *
 * @packageDocumentation
 */

import { useEffect, useState, useSyncExternalStore } from "react";

/** How often relative times such as "5 minutes ago" are brought up to date. */
const NOW_INTERVAL_MS = 60 * 1000;

/**
 * The current time, brought up to date once a minute, so relative times do not age while a screen stays open.
 *
 * @param intervalMs - how often the time moves on, in milliseconds
 * @returns the current time in milliseconds since the epoch, as of the last tick
 */
export function useNow(intervalMs: number = NOW_INTERVAL_MS): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), intervalMs);
    return () => window.clearInterval(timer);
  }, [intervalMs]);
  return now;
}

/**
 * Returns the moment a "changed … ago" is measured from: the clock, or the change itself when the change is newer.
 *
 * @remarks
 * The header's clock ticks once a minute, so a change that arrives between two ticks is newer than the clock; measured
 * from the clock it would read "in 30 seconds". A server's clock that runs ahead of the browser's does the same.
 *
 * @param now - the clock, in milliseconds since the epoch
 * @param iso - the moment of the change, as an ISO 8601 string
 * @returns the moment to measure from
 */
export function sinceReference(now: number, iso: string): number {
  const at = new Date(iso).getTime();
  return Number.isFinite(at) ? Math.max(now, at) : now;
}

/**
 * Tells whether a media query matches, and follows it when the window or the system settings change.
 *
 * @param query - the media query, for example `(min-width: 64rem)`
 * @returns `true` while the query matches
 */
export function useMediaQuery(query: string): boolean {
  return useSyncExternalStore(
    (listener) => {
      const list = window.matchMedia(query);
      list.addEventListener("change", listener);
      return () => list.removeEventListener("change", listener);
    },
    () => window.matchMedia(query).matches,
  );
}
