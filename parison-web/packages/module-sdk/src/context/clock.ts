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
 * The host's clock for views: the time that decides how long something has been on screen.
 *
 * @packageDocumentation
 */

import { useContext } from "react";

import type { HostClock } from "../contracts/host.ts";
import { HostContext } from "../host/bridge-helpers.ts";

/** The clock of the browser, for a component rendered without a host. */
const SYSTEM_CLOCK: HostClock = Object.freeze({
  now: () => Date.now(),
  schedule: (callback: () => void, delayMs: number): (() => void) => {
    const timer = setTimeout(callback, Math.max(0, delayMs));
    return () => clearTimeout(timer);
  },
});

/**
 * Returns the host's clock, so a view measures time as the host does: in a test against the fake host, time moves only
 * when the test advances it.
 *
 * @remarks
 * Use it for durations a person experiences, such as how long a note has been on screen; never `Date.now()` directly,
 * which a test cannot control. Without a host above the component, the browser's own clock is returned.
 *
 * @example
 * ```tsx
 * function Note(): ReactElement {
 *   const clock = useHostClock();
 *   const shownAt = useRef(clock.now());
 *   return <button onClick={() => console.log(clock.now() - shownAt.current)}>How long?</button>;
 * }
 * ```
 *
 * @returns the clock
 * @category Context
 */
export function useHostClock(): HostClock {
  return useContext(HostContext)?.clock ?? SYSTEM_CLOCK;
}
