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
 * Live inheritance of characters from archetypes, on their stored form: a document's effective values and where each
 * came from, the archetype changes that would loop, customizing and resetting a value, and the own values that no
 * longer fit the cast.
 *
 * @remarks
 * The server resolves by the same rules, and both run the same shared cases. The effective value of a slot is the
 * document's own value if it has one, else the nearest archetype's of its chain: scalars and texts one by one, lists
 * and maps whole (an own empty list means "none"), aspects per payload type and team fields per field id. Resolution
 * only reads; an archetype's change never alters a value a character holds itself.
 *
 * A chain is walked once per archetype. When it reaches an archetype a second time (a loop two saves at the same time
 * can make) or names a missing one, the walk stops, keeps what it found and reports the {@link Break}.
 *
 * ```ts
 * const resolution = resolve(miraId, mira, (id) => archetypes.get(id));
 * resolution.values.role;     // own role, or the archetype's
 * resolution.valueFrom.role;  // miraId, or the archetype's id
 * ```
 *
 * @packageDocumentation
 */

import type { ArchetypeRef } from "../../../api.ts";

/** A value of the stored form. */
export type JsonValue = null | boolean | number | string | readonly JsonValue[] | { readonly [key: string]: JsonValue };

/** An aspect of a character as stored: a payload contributed by a module. */
export interface StoredAspect {
  /** The payload type id, such as `acme.quests:giver`. */
  readonly $payload: string;
  /** The payload's data version. */
  readonly version: number;
  /** The payload's data. */
  readonly data: JsonValue;
}

/** The stored form of a character or an archetype, as far as inheritance reads it. */
export interface CharacterJson {
  /** The export key. */
  readonly key: string;
  /** The former export keys. */
  readonly formerKeys?: readonly string[];
  /** The archetype inherited from, if any. */
  readonly inherits?: ArchetypeRef;
  /** The own values by slot; a slot left out is inherited. */
  readonly values?: { readonly [slot: string]: JsonValue };
  /** The own aspects, one per type. */
  readonly aspects?: readonly StoredAspect[];
  /** The own team field values by field id. */
  readonly fields?: { readonly [field: string]: JsonValue };
  /** How often maps may place it, if limited. */
  readonly instanceLimit?: number;
}

/** The values inherited one by one, by their stored names, in the order the server lists them. */
export const SLOTS = [
  "name",
  "description",
  "role",
  "homes",
  "appearance",
  "portraits",
  "schedule",
  "relations",
  "social",
  "walkSpeed",
] as const;

/** One value inherited on its own. */
export type Slot = (typeof SLOTS)[number];

/**
 * Finds an archetype by document id; answers `undefined` for anything that is not an archetype or is in the trash.
 */
export type Archetypes = (id: string) => CharacterJson | undefined;

/** Where a chain of archetypes stops before its end. */
export interface Break {
  /** `cycle` when the chain reaches an archetype again, `missing` when it names one that does not exist. */
  readonly kind: "cycle" | "missing";
  /** The archetype reached again, or the missing one. */
  readonly archetype: string;
}

/** A document's effective values and where each came from: a document id, its own for own values. */
export interface Resolution {
  /** The effective values; a slot is left out only if no document of the chain has it. */
  readonly values: Readonly<Partial<Record<Slot, JsonValue>>>;
  /** The document each present value came from. */
  readonly valueFrom: Readonly<Partial<Record<Slot, string>>>;
  /** The effective aspects: the own ones in their order, then the inherited ones by the chain's order. */
  readonly aspects: readonly StoredAspect[];
  /** The document each aspect came from, by payload type id. */
  readonly aspectFrom: Readonly<Record<string, string>>;
  /** The effective team field values by field id. */
  readonly fields: Readonly<Record<string, JsonValue>>;
  /** The document each team field value came from. */
  readonly fieldFrom: Readonly<Record<string, string>>;
  /** The archetypes walked, nearest first, each once. */
  readonly chain: readonly string[];
  /** Where the chain stopped before its end, or `null`. */
  readonly broken: Break | null;
}

/**
 * Reads the archetype id a document inherits from.
 *
 * @param content - the document
 * @returns the archetype's id, or `undefined` for none
 */
export function parentOf(content: CharacterJson): string | undefined {
  return content.inherits?.archetype.document;
}

/**
 * Resolves a character's or an archetype's effective values.
 *
 * @param id - the document's id; the chain reaching it again closes a loop
 * @param content - the document's stored content
 * @param archetypes - finds the project's archetypes
 * @returns the resolution; it always ends, after at most one step per archetype
 */
export function resolve(id: string, content: CharacterJson, archetypes: Archetypes): Resolution {
  const holders: { readonly id: string; readonly content: CharacterJson }[] = [{ id, content }];
  const seen = new Set<string>([id]);
  let broken: Break | null = null;
  let next = parentOf(content);
  while (next !== undefined) {
    // Looked up first: a character naming itself names no archetype, so it is missing, not a loop.
    const found = archetypes(next);
    if (found === undefined) {
      broken = { kind: "missing", archetype: next };
      break;
    }
    if (seen.has(next)) {
      broken = { kind: "cycle", archetype: next };
      break;
    }
    seen.add(next);
    holders.push({ id: next, content: found });
    next = parentOf(found);
  }
  const values: Partial<Record<Slot, JsonValue>> = {};
  const valueFrom: Partial<Record<Slot, string>> = {};
  for (const slot of SLOTS) {
    for (const holder of holders) {
      const own = holder.content.values;
      if (own !== undefined && Object.hasOwn(own, slot) && own[slot] !== undefined) {
        values[slot] = own[slot];
        valueFrom[slot] = holder.id;
        break;
      }
    }
  }
  const aspects: StoredAspect[] = [];
  const aspectFrom = new Map<string, string>();
  const fields = new Map<string, JsonValue>();
  const fieldFrom = new Map<string, string>();
  for (const holder of holders) {
    for (const aspect of holder.content.aspects ?? []) {
      if (!aspectFrom.has(aspect.$payload)) {
        aspectFrom.set(aspect.$payload, holder.id);
        aspects.push(aspect);
      }
    }
    for (const [field, value] of Object.entries(holder.content.fields ?? {})) {
      if (!fieldFrom.has(field)) {
        fieldFrom.set(field, holder.id);
        fields.set(field, value);
      }
    }
  }
  return {
    values,
    valueFrom,
    aspects,
    aspectFrom: Object.fromEntries(aspectFrom),
    fields: Object.fromEntries(fields),
    fieldFrom: Object.fromEntries(fieldFrom),
    chain: holders.slice(1).map((holder) => holder.id),
    broken,
  };
}

/**
 * Says whether a change of what an archetype inherits from must be refused because the archetype would come to
 * inherit from itself, directly or through others.
 *
 * @remarks
 * Only a change of `inherits` is judged, so a document already in a loop that two saves made can still be edited,
 * and the loop can be cut at any of its archetypes. A chain that reaches a loop the archetype is not part of is
 * allowed; resolution reports it. An archetype picker offers exactly the archetypes for which this answers `false`.
 *
 * @param id - the archetype's id
 * @param before - the content as stored now
 * @param after - the content the change would store
 * @param archetypes - the project's archetypes as the person sees them; the archetype itself is read as `after`
 * @returns `true` if the change would make the archetype inherit from itself
 */
export function inheritsRefused(id: string, before: CharacterJson, after: CharacterJson, archetypes: Archetypes): boolean {
  if (parentOf(before) === parentOf(after)) {
    return false;
  }
  const broken = resolve(id, after, (other) => (other === id ? after : archetypes(other))).broken;
  return broken !== null && broken.kind === "cycle" && broken.archetype === id;
}

/**
 * Makes an inherited value the document's own: a copy of the effective value, which then stays as it is when the
 * archetype changes. A value the document holds already stays.
 *
 * @param content - the document's content
 * @param resolution - the document's resolution
 * @param slot - the slot to customize
 * @returns the content with the slot's effective value as its own; the same content if there is nothing to copy
 */
export function customize(content: CharacterJson, resolution: Resolution, slot: Slot): CharacterJson {
  const own = content.values ?? {};
  const effective = resolution.values[slot];
  if (Object.hasOwn(own, slot) || effective === undefined) {
    return content;
  }
  return { ...content, values: { ...own, [slot]: structuredClone(effective) } };
}

/**
 * Gives up a document's own value, so the slot is inherited again.
 *
 * @param content - the document's content
 * @param slot - the slot
 * @returns the content without the own value; the same content if it has none
 */
export function reset(content: CharacterJson, slot: Slot): CharacterJson {
  const own = content.values;
  if (own === undefined || !Object.hasOwn(own, slot)) {
    return content;
  }
  return { ...content, values: without(own, slot) };
}

/**
 * Gives up a document's own team field value, so the field is inherited again.
 *
 * @param content - the document's content
 * @param field - the field id
 * @returns the content without the own value; the same content if it has none
 */
export function resetField(content: CharacterJson, field: string): CharacterJson {
  const own = content.fields;
  if (own === undefined || !Object.hasOwn(own, field)) {
    return content;
  }
  return { ...content, fields: without(own, field) };
}

/**
 * Gives up a document's own aspect of a type, so the archetype's is inherited again.
 *
 * @param content - the document's content
 * @param type - the payload type id
 * @returns the content without the own aspect; the same content if it has none
 */
export function resetAspect(content: CharacterJson, type: string): CharacterJson {
  const own = content.aspects ?? [];
  if (!own.some((aspect) => aspect.$payload === type)) {
    return content;
  }
  return { ...content, aspects: own.filter((aspect) => aspect.$payload !== type) };
}

/** What a document's own values may name: the cast's role keys, expression ids and team field ids. */
export interface Vocabulary {
  /** The role keys. */
  readonly roles: ReadonlySet<string>;
  /** The expression ids. */
  readonly expressions: ReadonlySet<string>;
  /** The team field ids, presets included. */
  readonly fields: ReadonlySet<string>;
}

/** An own value that no longer fits the cast; the person keeps it as it is or discards it. */
export interface Misfit {
  /** What kind of value it is. */
  readonly kind: "role" | "portrait" | "field";
  /** Where it is in the document, as a document path such as `/values/role`. */
  readonly path: string;
  /** The name the cast no longer has: the role key, the expression id or the field id. */
  readonly value: string;
}

/**
 * Finds the own values that no longer fit the cast: the role, then the portraits in their order, then the team
 * fields in their order. Inherited values are judged at the archetype that holds them.
 *
 * @param content - the document's content
 * @param vocabulary - what the cast has
 * @returns the misfits, empty if every own value fits
 */
export function misfits(content: CharacterJson, vocabulary: Vocabulary): readonly Misfit[] {
  const found: Misfit[] = [];
  const own = content.values ?? {};
  const role = own.role;
  if (typeof role === "string" && !vocabulary.roles.has(role)) {
    found.push({ kind: "role", path: "/values/role", value: role });
  }
  const portraits = own.portraits;
  if (isObject(portraits)) {
    for (const expression of Object.keys(portraits)) {
      if (!vocabulary.expressions.has(expression)) {
        found.push({ kind: "portrait", path: `/values/portraits/${pathSegment(expression)}`, value: expression });
      }
    }
  }
  for (const field of Object.keys(content.fields ?? {})) {
    if (!vocabulary.fields.has(field)) {
      found.push({ kind: "field", path: `/fields/${pathSegment(field)}`, value: field });
    }
  }
  return found;
}

/**
 * Discards one own value that no longer fits, as the person decided: a role or a team field is inherited again, a
 * portrait is removed and the other own portraits stay.
 *
 * @param content - the document's content
 * @param misfit - the value to discard
 * @returns the content without the value; the same content if it no longer holds it
 */
export function discard(content: CharacterJson, misfit: Misfit): CharacterJson {
  switch (misfit.kind) {
    case "role":
      return content.values?.role === misfit.value ? reset(content, "role") : content;
    case "portrait": {
      const portraits = content.values?.portraits;
      if (!isObject(portraits) || !Object.hasOwn(portraits, misfit.value)) {
        return content;
      }
      return { ...content, values: { ...content.values, portraits: without(portraits, misfit.value) } };
    }
    case "field":
      return resetField(content, misfit.value);
  }
}

/**
 * Says whether a stored value is an object.
 *
 * @param value - the value
 * @returns whether it is a plain object
 */
function isObject(value: JsonValue | undefined): value is { readonly [key: string]: JsonValue } {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Copies an object without one property.
 *
 * @param object - the object
 * @param key - the property to leave out
 * @returns the copy
 */
function without<V>(object: { readonly [key: string]: V }, key: string): { readonly [key: string]: V } {
  const copy: { [key: string]: V } = {};
  for (const [name, value] of Object.entries(object)) {
    if (name !== key) {
      copy[name] = value;
    }
  }
  return copy;
}

/**
 * Writes a property name as a document path segment.
 *
 * @param name - the property name
 * @returns the segment: `~` as `~0`, `/` as `~1`, `{` as `~2`
 */
function pathSegment(name: string): string {
  return name.replaceAll("~", "~0").replaceAll("/", "~1").replaceAll("{", "~2");
}
