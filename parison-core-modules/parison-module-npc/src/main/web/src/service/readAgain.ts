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
 * Reading a service again after a pause, for views that keep what they showed when a read fails.
 *
 * @packageDocumentation
 */

/** How long a view waits before it reads a service again after a failed read, in milliseconds. */
export const READ_AGAIN_PAUSE_MS = 5_000;

/** A pending second try. */
export interface ReadAgain {
  /** Plans one more try after the pause, replacing a try already planned. */
  readonly later: () => void;
  /** Drops the planned try; call it when the view stops reading. */
  readonly stop: () => void;
}

/**
 * Makes the planner of the second tries of one read.
 *
 * @param read - the read to run again
 * @returns the planner
 */
export function readAgain(read: () => void): ReadAgain {
  let timer: ReturnType<typeof setTimeout> | undefined;
  return {
    later: () => {
      clearTimeout(timer);
      timer = setTimeout(read, READ_AGAIN_PAUSE_MS);
    },
    stop: () => clearTimeout(timer),
  };
}
