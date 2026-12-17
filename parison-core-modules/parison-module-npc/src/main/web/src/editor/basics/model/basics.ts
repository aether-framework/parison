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
 * The edits behind a character's basics: its one everyday home and the archetype it is built on.
 *
 * A character may have several homes, each applying under a condition. The basics edit only the one that always
 * applies; the others travel along untouched, in their order.
 *
 * @packageDocumentation
 */

import { inheritsRefused } from "../../inherit/model/inheritance.ts";
import type { Archetypes, CharacterJson, JsonValue } from "../../inherit/model/inheritance.ts";
import type { LocationJson } from "../../../schedule/model/schedule.ts";

/** The condition that always holds, as stored. */
const ALWAYS = { all: [] } as const;

/** A home as stored. */
interface HomeJson {
  /** The home's stable id. */
  readonly id: string;
  /** When it applies. */
  readonly when: JsonValue;
  /** The place. */
  readonly at: LocationJson;
}

/**
 * Tells whether a stored home applies always.
 *
 * @param home - the stored home
 * @returns `true` for the home that always applies
 */
function always(home: unknown): home is HomeJson {
  return typeof home === "object" && home !== null && JSON.stringify((home as { readonly when?: unknown }).when) === JSON.stringify(ALWAYS);
}

/** The everyday home of a list of homes. */
export interface PrimaryHome {
  /** The place of the home that always applies, or `null` for none. */
  readonly at: LocationJson | null;
  /** How many homes apply only under a condition. */
  readonly others: number;
}

/**
 * Finds the everyday home.
 *
 * @param homes - the homes, as resolved; anything but a list reads as none
 * @returns the place and how many other homes there are
 */
export function primaryHome(homes: unknown): PrimaryHome {
  const list: readonly unknown[] = Array.isArray(homes) ? homes : [];
  const found = list.find(always);
  return { at: found === undefined ? null : found.at, others: list.length - (found === undefined ? 0 : 1) };
}

/**
 * Sets, moves or clears the everyday home. A moved home keeps its id; the homes with conditions stay as they are.
 *
 * @param homes - the homes, as resolved; anything but a list reads as none
 * @param at - the new place, or `null` to clear it
 * @param id - makes a stable id for a new home
 * @returns the next homes
 */
export function withHome(homes: unknown, at: LocationJson | null, id: () => string): JsonValue {
  const list: readonly unknown[] = Array.isArray(homes) ? homes : [];
  const index = list.findIndex(always);
  if (at === null) return (index < 0 ? list : list.filter((_home, position) => position !== index)) as JsonValue;
  if (index < 0) return [...list, { id: id(), when: ALWAYS, at }] as unknown as JsonValue;
  return list.map((home, position) => (position === index ? { ...(home as HomeJson), at } : home)) as JsonValue;
}

/**
 * Builds a document on another archetype, or on none.
 *
 * @param content - the content
 * @param archetype - the archetype's id, or `null` for none
 * @returns the content with the new link; its own values stay
 */
export function withArchetype(content: CharacterJson, archetype: string | null): CharacterJson {
  const rest = Object.fromEntries(Object.entries(content).filter(([key]) => key !== "inherits")) as unknown as CharacterJson;
  return archetype === null ? rest : { ...rest, inherits: { archetype: { document: archetype } } };
}

/** An archetype as the picker lists it. */
export interface ArchetypeChoice {
  /** The archetype's id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its content. */
  readonly content: CharacterJson;
}

/**
 * Lists the archetypes a document may be built on: every archetype but itself and those that would make it inherit
 * from itself.
 *
 * @param id - the document's id
 * @param content - its content
 * @param list - the project's archetypes
 * @param archetypes - finds the project's archetypes
 * @returns the choices, in the given order
 */
export function archetypeChoices<T extends ArchetypeChoice>(id: string, content: CharacterJson, list: readonly T[], archetypes: Archetypes): readonly T[] {
  return list.filter((entry) => entry.id !== id && !inheritsRefused(id, content, withArchetype(content, entry.id), archetypes));
}
