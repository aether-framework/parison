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
 * Which moments one request carries, and what its failure says about them.
 *
 * @packageDocumentation
 */

import { CREATE_LIMIT } from "../service/actions.ts";

import type { NewMoment } from "./keptMoments.ts";

/** How many characters of sentences one request carries, unless a single sentence is longer. */
const BATCH_LENGTH = 200_000;

/** The answers of a server that did not look at the request: the person has to sign in again, or too much came at once. */
const UNREAD = new Set([401, 425, 429]);

/**
 * Says what a failed request means for its moments.
 *
 * @param error - why it failed
 * @returns `unknown` if the server may have stored them, also for a failure that says nothing of the server; `later` if
 *   it did not look at them, `broken` if it failed over them,
 *   `invalid` if it does not take what is in the request, `refused` if it takes nothing from this person now
 */
export function fateOf(error: unknown): "unknown" | "later" | "broken" | "invalid" | "refused" {
  const status = typeof error === "object" && error !== null && "status" in error && typeof error.status === "number" ? error.status : null;
  if (status !== null && UNREAD.has(status)) return "later";
  if (status === null || status < 400 || status === 408 || (status > 501 && status < 505)) return "unknown";
  if (status >= 500) return "broken";
  return status === 403 || status === 404 ? "refused" : "invalid";
}

/**
 * Finds what goes into the next request.
 *
 * @param entries - the moments the server does not have, in the order they were written in
 * @param tried - the moments that had their turn already
 * @param alone - the moments that go without others
 * @returns the moments; none if all were tried
 */
export function nextBatch(entries: readonly NewMoment[], tried: ReadonlySet<string>, alone: ReadonlySet<string>): readonly NewMoment[] {
  const batch: NewMoment[] = [];
  let length = 0;
  for (const entry of entries) {
    if (entry.state !== "waiting" || tried.has(entry.id)) continue;
    // New places of other moments belong to one sentence, and are sent before it.
    const single = alone.has(entry.id) || entry.moved.length > 0;
    length += entry.title.length;
    if (batch.length > 0 && (single || batch.length === CREATE_LIMIT || length > BATCH_LENGTH)) break;
    batch.push(entry);
    if (single) break;
  }
  return batch;
}
