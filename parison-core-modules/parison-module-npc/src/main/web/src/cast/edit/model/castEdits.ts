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
 * The edits of the cast's roles and activities, as pure functions of the cast document.
 *
 * Every edit returns a new cast and keeps every other part of the document as it was: expressions, relation types,
 * the field schema, relations and social settings travel along untouched. Keys are made from names the way the
 * server makes export keys, and kept distinct. Characters are never touched by a cast edit: a character whose role
 * goes keeps its value, which the character studio then shows as one that does not fit, and a stop whose activity
 * goes keeps its reference.
 *
 * @packageDocumentation
 */

import type { CastEntryJson, CastJson, CastRoleJson } from "../../../service/documents.ts";

/** The longest key, as on the server. */
export const MAX_KEY_LENGTH = 64;

/** The key a name without a usable letter or digit becomes. */
export const FALLBACK_KEY = "entry";

/** The form every key has: a lower-case letter, then lower-case letters, digits and underscores. */
const KEY = /^[a-z][a-z0-9_]*$/;

/** Letters `normalize("NFD")` does not take apart, spelled with plain letters. */
const SPELLED: readonly (readonly [string, string])[] = [
  ["ß", "ss"],
  ["ẞ", "SS"],
  ["æ", "ae"],
  ["Æ", "AE"],
  ["œ", "oe"],
  ["Œ", "OE"],
  ["ø", "o"],
  ["Ø", "O"],
  ["ł", "l"],
  ["Ł", "L"],
  ["đ", "d"],
  ["Đ", "D"],
];

/**
 * Tells whether a text is a valid key.
 *
 * @param key - the text
 * @returns `true` if it is a key the server accepts
 */
export function isKey(key: string): boolean {
  return key.length <= MAX_KEY_LENGTH && KEY.test(key);
}

/**
 * Makes a key from a name: accents are dropped, letters lower-cased, every run of other characters becomes one
 * underscore, and a key that would start with a digit gets the prefix `c_`. `"Night watch"` becomes `night_watch`.
 *
 * @param name - the name, as people typed it
 * @returns a valid key; not necessarily free, see {@link uniqueKey}
 */
export function keyFromName(name: string): string {
  let spelled = name;
  for (const [from, to] of SPELLED) spelled = spelled.replaceAll(from, to);
  const plain = spelled.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
  let key = "";
  let gap = false;
  for (const letter of plain) {
    if ((letter >= "a" && letter <= "z") || (letter >= "0" && letter <= "9")) {
      if (gap && key !== "") key += "_";
      key += letter;
      gap = false;
    } else {
      gap = true;
    }
  }
  if (key === "") return FALLBACK_KEY;
  if (key[0] !== undefined && key[0] >= "0" && key[0] <= "9") key = `c_${key}`;
  return key.slice(0, MAX_KEY_LENGTH);
}

/**
 * Returns a key that is not taken: the wanted key itself, or the wanted key with the first free suffix `_2`, `_3`
 * and so on, cut so the result keeps {@link MAX_KEY_LENGTH} characters.
 *
 * @param wanted - the wanted key, a valid key
 * @param taken - tells whether a key is taken
 * @returns a valid key `taken` does not hold
 */
export function uniqueKey(wanted: string, taken: (key: string) => boolean): string {
  if (wanted.length <= MAX_KEY_LENGTH && !taken(wanted)) return wanted;
  for (let number = 2; ; number++) {
    const suffix = `_${String(number)}`;
    const candidate = wanted.slice(0, MAX_KEY_LENGTH - suffix.length) + suffix;
    if (!taken(candidate)) return candidate;
  }
}

/**
 * Adds a role named by the person; its key is made from the name.
 *
 * @param cast - the cast
 * @param name - the role's name
 * @returns the cast with the role last, or `null` for a blank name
 */
export function addRole(cast: CastJson, name: string): CastJson | null {
  const trimmed = name.trim();
  if (trimmed === "") return null;
  const roles = cast.roles ?? [];
  const key = uniqueKey(keyFromName(trimmed), (candidate) => roles.some((role) => role.key === candidate));
  return { ...cast, roles: [...roles, { key, name: trimmed }] };
}

/**
 * Renames a role. Its key stays, so the characters that play it keep playing it.
 *
 * @param cast - the cast
 * @param key - the role's key
 * @param name - the new name
 * @returns the cast with the new name; the same cast for a blank name, the same name or an unknown role
 */
export function renameRole(cast: CastJson, key: string, name: string): CastJson {
  const trimmed = name.trim();
  const roles = cast.roles ?? [];
  const role = roles.find((entry) => entry.key === key);
  if (trimmed === "" || role === undefined || role.name === trimmed) return cast;
  return { ...cast, roles: roles.map((entry) => (entry.key === key ? { ...entry, name: trimmed } : entry)) };
}

/**
 * Removes a role from the cast. The characters that play it keep their value.
 *
 * @param cast - the cast
 * @param key - the role's key
 * @returns the cast without the role; the same cast for an unknown role
 */
export function removeRole(cast: CastJson, key: string): CastJson {
  const roles = cast.roles ?? [];
  if (!roles.some((entry) => entry.key === key)) return cast;
  return { ...cast, roles: roles.filter((entry) => entry.key !== key) };
}

/**
 * Adds an activity named by the person, under a stable id the caller made.
 *
 * @param cast - the cast
 * @param name - the activity's name
 * @param id - its stable id
 * @returns the cast with the activity last, or `null` for a blank name or an id already in use
 */
export function addActivity(cast: CastJson, name: string, id: string): CastJson | null {
  const trimmed = name.trim();
  const activities = cast.activities ?? [];
  if (trimmed === "" || activities.some((entry) => entry.id === id)) return null;
  const key = uniqueKey(keyFromName(trimmed), (candidate) => activities.some((entry) => entry.key === candidate));
  return { ...cast, activities: [...activities, { id, key, name: trimmed }] };
}

/**
 * Renames an activity. Its id and key stay.
 *
 * @param cast - the cast
 * @param id - the activity's id
 * @param name - the new name
 * @returns the cast with the new name; the same cast for a blank name, the same name or an unknown activity
 */
export function renameActivity(cast: CastJson, id: string, name: string): CastJson {
  const trimmed = name.trim();
  const activities = cast.activities ?? [];
  const activity = activities.find((entry) => entry.id === id);
  if (trimmed === "" || activity === undefined || activity.name === trimmed) return cast;
  return { ...cast, activities: activities.map((entry) => (entry.id === id ? { ...entry, name: trimmed } : entry)) };
}

/** Why a key was not taken. */
export type KeyRefusal = "invalid" | "taken";

/**
 * Gives an activity a new export key. Stops name activities by id, so no stop changes.
 *
 * @param cast - the cast
 * @param id - the activity's id
 * @param key - the new key
 * @returns the cast with the new key, the same cast for the same key or an unknown activity, or why the key was refused
 */
export function rekeyActivity(cast: CastJson, id: string, key: string): CastJson | KeyRefusal {
  const activities = cast.activities ?? [];
  const activity = activities.find((entry) => entry.id === id);
  if (activity === undefined || activity.key === key) return cast;
  if (!isKey(key)) return "invalid";
  if (activities.some((entry) => entry.key === key)) return "taken";
  return { ...cast, activities: activities.map((entry) => (entry.id === id ? { ...entry, key } : entry)) };
}

/**
 * Removes an activity from the cast. The stops that name it keep the reference.
 *
 * @param cast - the cast
 * @param id - the activity's id
 * @returns the cast without the activity; the same cast for an unknown activity
 */
export function removeActivity(cast: CastJson, id: string): CastJson {
  const activities = cast.activities ?? [];
  if (!activities.some((entry) => entry.id === id)) return cast;
  return { ...cast, activities: activities.filter((entry) => entry.id !== id) };
}

/** A character or archetype as the cast editors read it. */
export interface CastMember {
  /** The document id. */
  readonly id: string;
  /** The name people know it by. */
  readonly name: string;
  /** The stored content. */
  readonly content: unknown;
}

/**
 * Lists the characters and archetypes that play a role as their own value.
 *
 * @param key - the role's key
 * @param members - the characters and archetypes
 * @returns the ones whose own role is `key`, in the given order
 */
export function roleUses(key: string, members: readonly CastMember[]): readonly CastMember[] {
  return members.filter((member) => {
    const content = member.content as { readonly values?: { readonly role?: unknown } } | null;
    return content?.values?.role === key;
  });
}

/**
 * Counts the places in a document that name an activity: every object with an `activity` that is the id and a
 * `cast` beside it, wherever the schedule keeps it.
 *
 * @param value - a part of the document
 * @param id - the activity's id
 * @returns how often it is named
 */
function countActivity(value: unknown, id: string): number {
  if (Array.isArray(value)) return value.reduce((sum: number, item) => sum + countActivity(item, id), 0);
  if (typeof value !== "object" || value === null) return 0;
  const record = value as Readonly<Record<string, unknown>>;
  let count = record.activity === id && "cast" in record ? 1 : 0;
  for (const child of Object.values(record)) count += countActivity(child, id);
  return count;
}

/** A character or archetype whose stops name an activity. */
export interface ActivityUse {
  /** The character or archetype. */
  readonly member: CastMember;
  /** How many of its stops name the activity. */
  readonly stops: number;
}

/**
 * Lists the characters and archetypes whose stops name an activity.
 *
 * @param id - the activity's id
 * @param members - the characters and archetypes
 * @returns the ones that name it, with how often, in the given order
 */
export function activityUses(id: string, members: readonly CastMember[]): readonly ActivityUse[] {
  return members.flatMap((member) => {
    const stops = countActivity(member.content, id);
    return stops === 0 ? [] : [{ member, stops }];
  });
}

/**
 * Finds a role by key.
 *
 * @param cast - the cast
 * @param key - the key
 * @returns the role, or `undefined`
 */
export function roleOf(cast: CastJson, key: string): CastRoleJson | undefined {
  return (cast.roles ?? []).find((entry) => entry.key === key);
}

/**
 * Finds an activity by id.
 *
 * @param cast - the cast
 * @param id - the id
 * @returns the activity, or `undefined`
 */
export function activityOf(cast: CastJson, id: string): CastEntryJson | undefined {
  return (cast.activities ?? []).find((entry) => entry.id === id);
}
