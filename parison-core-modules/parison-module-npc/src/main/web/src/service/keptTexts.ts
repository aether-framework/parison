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
 * Keeps small texts for the person in the browser, each under a key of its own, for changes that wait to be written
 * to a document: they outlive the page, every tab of the person shares them, and signing out asks about them.
 *
 * @packageDocumentation
 */

import { takeOverEntries } from "@parison/module-sdk";
import type { PersonAtWork } from "@parison/module-sdk";

/** Where waiting changes are kept across a reload, each by itself; the tabs of a person share it. */
export interface KeptTexts {
  /**
   * Reads what is kept.
   *
   * @returns the kept texts by the id of their change
   */
  read(): ReadonlyMap<string, string>;
  /**
   * Keeps the text of one change in place of the one before.
   *
   * @param id - the change
   * @param value - the text, or `null` to keep nothing
   * @throws DOMException if the browser does not take it, such as when its storage is full
   */
  write(id: string, value: string | null): void;
}

/**
 * Returns the place in a person's storage where changes wait under keys with a prefix, with what an earlier version of
 * the module kept for the person moved there.
 *
 * @param person - the person
 * @param kind - what waits, the first part of the keys
 * @param project - the project id, their second part
 * @returns the place, or `null` where the browser keeps nothing
 */
export function personalTexts(person: PersonAtWork, kind: "tieWrites" | "stopMoves", project: string): KeptTexts | null {
  const storage = person.storage();
  if (storage === null) return null;
  const prefix = `${kind}/${project}/`;
  // What waits in a project not opened yet stays under its old key, which names its person: nobody else reads it.
  takeOverEntries(storage, `parison.npc.${kind}:${person.username}:${project}:`, (id) => `${prefix}${id}`);
  return {
    read: () => {
      const kept = new Map<string, string>();
      for (let at = 0; at < storage.length; at += 1) {
        const key = storage.key(at);
        const text = key?.startsWith(prefix) === true ? storage.getItem(key) : null;
        if (key !== null && text !== null) kept.set(key.slice(prefix.length), text);
      }
      return kept;
    },
    write: (id, value) => (value === null ? storage.removeItem(`${prefix}${id}`) : storage.setItem(`${prefix}${id}`, value)),
  };
}

/**
 * Makes one thing per person and project on first use and keeps it for as long as the person works in the page: after a
 * sign-out the next person, or the same one, starts with what the browser kept.
 *
 * @typeParam T - what is made
 * @param make - makes it
 * @returns finds the thing of a person and a project
 */
export function perPerson<T>(make: (person: PersonAtWork, project: string) => T): (person: PersonAtWork, project: string) => T {
  const persons = new WeakMap<PersonAtWork, Map<string, T>>();
  return (person, project) => {
    const made = persons.get(person) ?? new Map<string, T>();
    persons.set(person, made);
    const found = made.get(project) ?? make(person, project);
    made.set(project, found);
    return found;
  };
}
