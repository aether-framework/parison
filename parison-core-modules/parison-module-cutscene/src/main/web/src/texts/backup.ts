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
 * Typed words in the browser's storage, where they outlive the page.
 *
 * @packageDocumentation
 */

/** Where typed words outlive the page: the browser's storage. */
export interface TextBackup {
  /**
   * Reads what earlier pages kept.
   *
   * @returns the words by name; several where more than one page kept the same name, the newest page first
   */
  readonly read: () => ReadonlyMap<string, string | readonly string[]>;
  /** Says that what earlier pages kept is taken over, so that it can go from their part of the storage. */
  readonly adopted?: () => void;
  /**
   * Keeps words, or lets them go.
   *
   * @param name - their name
   * @param kept - the words, or `null` to let them go
   * @throws Error when the storage is full or forbidden
   */
  readonly write: (name: string, kept: string | null) => void;
}

/**
 * Keeps the words of one scene for one page.
 *
 * @remarks
 * Each page keeps its words under its own name, so that two tabs with the same scene never write over each other. A page
 * that opens the scene takes over what all of them kept; a page that is still open goes on with its own.
 *
 * @param storage - the browser's storage
 * @param start - what the names in the storage start with: the person and the scene
 * @param page - the name of this page, which sorts behind the pages opened before it
 * @returns the backup
 */
export function pageBackup(storage: Storage, start: string, page: string): TextBackup {
  const others: string[] = [];
  return {
    read: () => {
      const keys = Array.from({ length: storage.length }, (_, index) => storage.key(index)).filter((key): key is string => key?.startsWith(start) === true);
      const texts = new Map<string, string[]>();
      for (const key of keys.sort().reverse()) {
        const [from = "", ...rest] = key.slice(start.length).split("/");
        const name = rest.join("/");
        texts.set(name, [...(texts.get(name) ?? []), storage.getItem(key) ?? ""]);
        if (from !== page) others.push(key);
      }
      return texts;
    },
    adopted: () => {
      for (const key of others.splice(0)) storage.removeItem(key);
    },
    write: (name, kept) => (kept === null ? storage.removeItem(`${start}${page}/${name}`) : storage.setItem(`${start}${page}/${name}`, kept)),
  };
}
