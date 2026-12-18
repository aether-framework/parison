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
 * How long a test waits before it gives up: its own limit on a developer's machine, many times that on CI.
 *
 * @remarks
 * A time limit in a test exists to end a test that hangs. A CI runner has few cores and shares them, so a healthy
 * test can take many times as long there as on a developer's machine; a limit that fits the one ends healthy tests on
 * the other. Every limit of a test goes through {@link patience}, which is the one place that decides how much longer
 * CI waits. The environment variable `CI`, which every common CI service sets to `true`, chooses: unset, empty or
 * `false` leaves each limit as it is.
 *
 * Only a limit that a healthy test never reaches belongs here. A wait that a test means to run out, such as "nothing
 * arrives within 300 ms", stays a plain number.
 *
 * @example
 * ```ts
 * import { patience } from "@parison/module-sdk/testing";
 *
 * test("packs the module", { timeout: patience(60_000) }, () => {
 *   execFileSync(process.execPath, ["pack.mjs"], { timeout: patience(30_000) });
 * });
 * ```
 *
 * @packageDocumentation
 */

/** How many times as long CI waits, as far as {@link MOST_EXTRA} allows. */
const FACTOR = 20;

/** The most that CI waits on top of a limit, in milliseconds: ten minutes, so a hanging test ends before its job does. */
const MOST_EXTRA = 600_000;

/**
 * Returns the limit to use for a wait that ends a hanging test.
 *
 * @remarks
 * On CI it is twenty times the limit, and at most the limit and ten minutes. A longer limit stays longer than a
 * shorter one, so a wait inside a test still ends, and says what it waited for, before the test around it does.
 *
 * @param milliseconds - how long to wait on a developer's machine, in milliseconds
 * @returns how long to wait in this process, in milliseconds; never less than `milliseconds`
 */
export function patience(milliseconds: number): number {
  const ci = (globalThis as { readonly process?: { readonly env?: Readonly<Record<string, string | undefined>> } }).process?.env?.CI;
  if (ci === undefined || ci === "" || ci === "false") {
    return milliseconds;
  }
  return Math.min(milliseconds * FACTOR, milliseconds + MOST_EXTRA);
}
