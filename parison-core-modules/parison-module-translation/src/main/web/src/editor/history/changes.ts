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
 * Who changed which string when, read from the latest change per property: the person's own changes, the time a
 * source text last changed, and the order that puts the newest first.
 *
 * @packageDocumentation
 */

import { parseHistoryPath } from "@parison/module-sdk";
import type { ContentRevision, LastChange } from "@parison/module-sdk";

/**
 * The entry and, for a text, the language a history path belongs to.
 *
 * @param path - a history path under `/entries`
 * @returns the entry id and the locale of a text, or `null` for a path outside an entry
 */
export function placeOfPath(path: string): { readonly entryId: string; readonly locale: string | null } | null {
  let segments;
  try {
    segments = parseHistoryPath(path);
  } catch {
    return null;
  }
  const [entries, element, area, locale] = segments;
  if (entries !== "entries" || typeof element !== "object") {
    return null;
  }
  return { entryId: String(element.id), locale: area === "texts" && typeof locale === "string" ? locale : null };
}

/**
 * Finds the strings a person changed last, with the time of their latest change of each.
 *
 * @remarks
 * A string counts when the person is the last one who changed any of its properties: a text in any language, its
 * key, note, speaker or maximum length. A change an agent made, also one acting for the person, is not theirs. A string someone else changed after them is theirs no longer for that
 * property, but still is through another they were last on.
 *
 * @example
 * ```ts
 * myChanges(lastChanges, "erik").get(entryId); // "2026-11-27T10:12:00Z", or undefined
 * ```
 *
 * @param changes - the latest change per history path
 * @param username - the person's login name
 * @returns the time of the person's latest change by entry id
 */
export function myChanges(changes: ReadonlyMap<string, LastChange>, username: string): ReadonlyMap<string, string> {
  const mine = new Map<string, string>();
  for (const [path, change] of changes) {
    // An agent's change is never the person's own, even one the agent made for them.
    if (change.user?.username !== username || change.user.agent !== undefined) {
      continue;
    }
    const place = placeOfPath(path);
    if (place === null) {
      continue;
    }
    const known = mine.get(place.entryId);
    if (known === undefined || Date.parse(change.at) > Date.parse(known)) {
      mine.set(place.entryId, change.at);
    }
  }
  return mine;
}

/**
 * Finds when the text of each string in one language last changed, by anyone.
 *
 * @param changes - the latest change per history path
 * @param locale - the language, such as the source language
 * @returns the time of the latest change of the text by entry id
 */
export function textChangedAt(changes: ReadonlyMap<string, LastChange>, locale: string): ReadonlyMap<string, string> {
  const times = new Map<string, string>();
  for (const [path, change] of changes) {
    const place = placeOfPath(path);
    if (place !== null && place.locale === locale && path.endsWith("/text")) {
      times.set(place.entryId, change.at);
    }
  }
  return times;
}

/**
 * Orders strings by a time, the newest first; strings without one keep their order after them.
 *
 * @typeParam E - a string with an id
 * @param entries - the strings in their order
 * @param times - the time of each string by id
 * @returns the strings, newest first
 */
export function newestFirst<E extends { readonly id: string }>(entries: readonly E[], times: ReadonlyMap<string, string>): readonly E[] {
  const timed = entries.filter((entry) => times.has(entry.id));
  const rest = entries.filter((entry) => !times.has(entry.id));
  const at = (entry: E): number => Date.parse(times.get(entry.id) ?? "");
  return [...[...timed].sort((left, right) => at(right) - at(left)), ...rest];
}

/**
 * Groups changes by the string they belong to, keeping the newest-first order inside each group and of the groups.
 *
 * @param revisions - the changes, newest first
 * @returns the changes by entry id, the entry with the newest change first
 */
export function revisionsByEntry(revisions: readonly ContentRevision[]): ReadonlyMap<string, readonly ContentRevision[]> {
  const grouped = new Map<string, ContentRevision[]>();
  for (const revision of revisions) {
    const place = placeOfPath(revision.path);
    if (place === null) {
      continue;
    }
    const list = grouped.get(place.entryId) ?? [];
    list.push(revision);
    grouped.set(place.entryId, list);
  }
  return grouped;
}
