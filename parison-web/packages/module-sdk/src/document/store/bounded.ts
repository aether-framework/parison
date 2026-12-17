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
 * The bound on every request the document stores make, so a server that never answers holds nothing behind it.
 *
 * @remarks
 * Internal to the SDK.
 *
 * @packageDocumentation
 */

import type { HostClock } from "../../contracts/host.ts";
import type { ProblemResult } from "../../contracts/protocol.ts";

/**
 * How long a document store waits for the server to answer one request before it counts the request as a network
 * failure, which is retried like any other.
 */
export const REQUEST_TIMEOUT_MS = 20_000;

/**
 * Runs a request and answers with a network problem when it takes longer than {@link REQUEST_TIMEOUT_MS}.
 *
 * @remarks
 * The request is given a signal that is aborted when the bound passes, so a read the bridge can cancel is cancelled.
 * An answer that comes after the bound is ignored here; the store that made the request decides what a late save
 * means when it meets its content again.
 *
 * @typeParam T - the answer
 * @param clock - the host's clock, which measures the bound
 * @param request - makes the request with the signal
 * @returns the answer, or a network problem after the bound; rejects with what the request rejects with
 */
export function bounded<T>(clock: HostClock, request: (signal: AbortSignal) => Promise<T>): Promise<T | ProblemResult> {
  const controller = new AbortController();
  return new Promise<T | ProblemResult>((resolve, reject) => {
    const cancel = clock.schedule(() => {
      controller.abort();
      resolve({ kind: "problem", problem: "network", status: 0, message: `no answer within ${String(REQUEST_TIMEOUT_MS / 1000)} s` });
    }, REQUEST_TIMEOUT_MS);
    let started: Promise<T>;
    try {
      started = request(controller.signal);
    } catch (error: unknown) {
      cancel();
      reject(error);
      return;
    }
    started.then(
      (answer) => {
        cancel();
        resolve(answer);
      },
      (error: unknown) => {
        cancel();
        reject(error);
      },
    );
  });
}
