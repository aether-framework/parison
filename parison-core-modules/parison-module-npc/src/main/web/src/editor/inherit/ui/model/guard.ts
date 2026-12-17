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
 * The safety net under every edit of the character editor: an edit that would take away a value the document holds
 * itself is applied only after the person confirmed it.
 *
 * @remarks
 * A document's own values are flattened to places: the archetype it inherits from, each own value slot, each item
 * with an id inside an own list (a relation, a home, a gift), each own team field and each own aspect. An edit is a
 * pure function from the stored content to the next; {@link commit} compares the places before and after and answers
 * which ones the edit would remove. Changing a value never counts, removing one does, unless the edit names the place
 * as one it removes on purpose (clearing a field with nothing to inherit, say).
 *
 * ```ts
 * const outcome = commit(stored, resetSlot(stored, "relations"), new Set(), false);
 * if (outcome.kind === "ask") await confirm(outcome.lost);   // then commit again with confirmed = true
 * ```
 *
 * @packageDocumentation
 */

import type { CharacterJson, JsonValue } from "../../model/inheritance.ts";

/** A place of a document's own values, such as `values/relations/<id>`, `fields/health` or `aspects/acme.quests:giver`. */
export type Place = string;

/** What an edit comes to. */
export type Outcome =
  | {
      /** The edit takes nothing away, or the person confirmed what it takes. */
      readonly kind: "done";
      /** The content to store. */
      readonly content: CharacterJson;
    }
  | {
      /** The edit would take own values away; the person decides first. */
      readonly kind: "ask";
      /** The places it would remove, in document order. */
      readonly lost: readonly Place[];
      /** The content it would store. */
      readonly content: CharacterJson;
    }
  | {
      /** Nothing changes. */
      readonly kind: "unchanged";
    };

/**
 * Lists a document's own places with their values.
 *
 * @param content - the document
 * @returns each place and its value, in document order
 */
export function ownPlaces(content: CharacterJson): ReadonlyMap<Place, JsonValue> {
  const found = new Map<Place, JsonValue>();
  const parent = content.inherits?.archetype.document;
  if (parent !== undefined) {
    found.set("inherits", parent);
  }
  for (const [slot, value] of Object.entries(content.values ?? {})) {
    found.set(`values/${slot}`, value);
    itemsOf(`values/${slot}`, value, found);
  }
  for (const [field, value] of Object.entries(content.fields ?? {})) {
    found.set(`fields/${field}`, value);
  }
  for (const aspect of content.aspects ?? []) {
    found.set(`aspects/${aspect.$payload}`, aspect.data);
  }
  return found;
}

/**
 * Adds the items with an id of a value's lists as places of their own, one level into objects, so a gift removed from
 * the social value counts as lost although the value stays.
 *
 * @param prefix - the value's place
 * @param value - the value
 * @param found - where the places go
 */
function itemsOf(prefix: Place, value: JsonValue, found: Map<Place, JsonValue>): void {
  if (Array.isArray(value)) {
    for (const item of value as readonly JsonValue[]) {
      const id = idOf(item);
      if (id !== null) {
        found.set(`${prefix}/${id}`, item);
      }
    }
    return;
  }
  if (typeof value === "object" && value !== null) {
    for (const [key, inner] of Object.entries(value)) {
      if (Array.isArray(inner)) {
        itemsOf(`${prefix}/${key}`, inner, found);
      }
    }
  }
}

/**
 * Reads the id of a list item.
 *
 * @param item - the item
 * @returns its `id` when it is a text, else `null`
 */
function idOf(item: JsonValue): string | null {
  if (typeof item !== "object" || item === null || Array.isArray(item)) {
    return null;
  }
  const id = (item as { readonly [key: string]: JsonValue }).id;
  return typeof id === "string" ? id : null;
}

/**
 * Lists the own places a change would remove.
 *
 * @param before - the content before
 * @param after - the content after
 * @returns the places present before and missing after, in document order
 */
export function lostPlaces(before: CharacterJson, after: CharacterJson): readonly Place[] {
  const kept = ownPlaces(after);
  return [...ownPlaces(before).keys()].filter((place) => !kept.has(place));
}

/**
 * Judges an edit: applied when it takes no own value away, else asked for.
 *
 * @param before - the content as stored
 * @param after - the content the edit makes
 * @param removes - the places the edit removes on purpose and needs no confirmation for
 * @param confirmed - the places the person confirmed may go; `true` for any
 * @returns the outcome
 */
export function commit(before: CharacterJson, after: CharacterJson, removes: ReadonlySet<Place>, confirmed: ReadonlySet<Place> | boolean): Outcome {
  if (after === before || JSON.stringify(after) === JSON.stringify(before)) {
    return { kind: "unchanged" };
  }
  const lost = lostPlaces(before, after).filter((place) => !removes.has(place) && !covered(place, removes));
  const open = confirmed === true ? [] : confirmed === false ? lost : lost.filter((place) => !confirmed.has(place) && !covered(place, confirmed));
  return open.length === 0 ? { kind: "done", content: after } : { kind: "ask", lost: open, content: after };
}

/**
 * Says whether a place lies inside one of the given places, as a relation inside the relations value.
 *
 * @param place - the place
 * @param within - the places
 * @returns whether one of them contains it
 */
function covered(place: Place, within: ReadonlySet<Place>): boolean {
  for (const outer of within) {
    if (place.startsWith(`${outer}/`)) {
      return true;
    }
  }
  return false;
}
