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
 * What the live models of a person left in the browser that the server does not have: painted slices and edits without
 * an answer, and refused edits that wait for the person's decision.
 *
 * @packageDocumentation
 */

import { HELD_KEY_PREFIX, INFLIGHT_KEY_PREFIX } from "./model.ts";
import { OUTBOX_KEY_PREFIX } from "./outbox.ts";

/**
 * Finds a person's unsent work in live models.
 *
 * @param storage - the storage the browser's tabs share; `null` when there is none
 * @param username - the person
 * @returns the storage keys by the id of their document; empty when the storage cannot be read
 */
export function unsentLiveWork(storage: Storage | null, username: string): ReadonlyMap<string, readonly string[]> {
  const found = new Map<string, string[]>();
  try {
    for (let index = 0; index < (storage?.length ?? 0); index++) {
      const key = storage?.key(index) ?? "";
      const prefix = [OUTBOX_KEY_PREFIX, HELD_KEY_PREFIX, INFLIGHT_KEY_PREFIX].find((each) => key.startsWith(`${each}:${username}:`));
      if (prefix !== undefined) {
        const document = key.slice(`${prefix}:${username}:`.length).split(":")[0] ?? "";
        found.set(document, [...(found.get(document) ?? []), key]);
      }
    }
  } catch {
    // Only what could be read.
  }
  return found;
}
