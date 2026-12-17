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
 * The way of texts a module kept in the browser under keys of its own into the place the host keeps for the person.
 *
 * @packageDocumentation
 */

/**
 * Moves what a module kept in the browser's `localStorage` under keys of its own, before it used
 * {@link PersonAtWork.storage}, to that place.
 *
 * @remarks
 * Call it right before the first read of the new place. A text already there is never overwritten: an old entry with
 * another text stays until its new key is free. The old entry goes only after the new one is stored, and one that the
 * browser refuses to read, store or delete stays for the next time and stops no other.
 *
 * Put the person's login name into the prefix. An entry that is not taken over yet, because the module was not opened
 * for its project since, then simply waits: its key names its person, so nobody else ever reads or sends it. Signing
 * out does not ask about it and does not delete it either; it is there when its person opens the module again.
 *
 * @example
 * ```ts
 * const storage = person.storage();
 * // acme.notes:mara:p1:n7 becomes notes/p1/n7 in the module's place for mara.
 * takeOverEntries(storage, `acme.notes:${person.username}:${project}:`, (rest) => `notes/${project}/${rest}`);
 * ```
 *
 * @param storage - the module's place for the person; `null` when the browser keeps nothing, then nothing happens
 * @param prefix - what the full old keys of the person start with
 * @param place - returns the new key for what follows the prefix in an old key, or `null` for a key to leave alone
 * @category Context
 */
export function takeOverEntries(storage: Storage | null, prefix: string, place: (rest: string) => string | null): void {
  if (storage === null) {
    return;
  }
  for (const old of keysWith(prefix)) {
    try {
      const key = place(old.slice(prefix.length));
      const text = localStorage.getItem(old);
      if (key === null || text === null) {
        continue;
      }
      const kept = storage.getItem(key);
      if (kept === null) {
        storage.setItem(key, text);
      }
      if (kept === null || kept === text) {
        localStorage.removeItem(old);
      }
    } catch {
      // The entry stays for the next time.
    }
  }
}

/**
 * Lists the keys of the browser's storage with a beginning.
 *
 * @param prefix - the beginning
 * @returns the keys; none when the browser keeps nothing or refuses to list them
 */
function keysWith(prefix: string): readonly string[] {
  const keys: string[] = [];
  try {
    for (let index = 0; index < localStorage.length; index += 1) {
      const key = localStorage.key(index);
      if (key?.startsWith(prefix) === true) {
        keys.push(key);
      }
    }
  } catch {
    // Only what could be read.
  }
  return keys;
}
