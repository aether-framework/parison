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
 * Lets three people edit archetypes and characters at random from copies that grow stale, saving through a merge per
 * value as the document store does, and checks that every edit of the inheritance model changes only the value it
 * names, that loops refused in a person's view are never stored from it, and that every document resolves to what a
 * plain walk of its chain gives, loops and missing archetypes included.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { patience, seedRange } from "@parison/module-sdk/testing";

import {
  customize,
  discard,
  inheritsRefused,
  misfits,
  parentOf,
  reset,
  resetAspect,
  resetField,
  resolve,
  SLOTS,
} from "./inheritance.ts";
import type { CharacterJson, JsonValue, Slot, StoredAspect } from "./inheritance.ts";

/** A document flattened to its places: `inherits`, `values.<slot>`, `fields.<id>`, `aspects.<type>`. */
type Places = Map<string, JsonValue>;

/** The roles, expressions and fields values may name. */
const ROLES = ["merchant", "guard", "smith", "ghost"];
const EXPRESSIONS = ["e1", "e2", "e3"];
const FIELDS = ["health", "mood", "old"];
const ASPECT_TYPES = ["acme.quests:giver", "acme.shop:stock"];
const EDITED_SLOTS: readonly Slot[] = ["role", "walkSpeed", "portraits", "homes"];

/**
 * Makes a seeded random source.
 *
 * @param seed - the seed
 * @returns a function giving whole numbers below a bound
 */
function randomOf(seed: number): (bound: number) => number {
  let state = seed >>> 0 || 1;
  return (bound) => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) % bound;
  };
}

/**
 * Flattens a document to its places.
 *
 * @param content - the document
 * @returns its places
 */
function places(content: CharacterJson): Places {
  const found: Places = new Map();
  const parent = parentOf(content);
  if (parent !== undefined) {
    found.set("inherits", parent);
  }
  for (const [slot, value] of Object.entries(content.values ?? {})) {
    found.set(`values.${slot}`, value);
  }
  for (const [field, value] of Object.entries(content.fields ?? {})) {
    found.set(`fields.${field}`, value);
  }
  for (const aspect of content.aspects ?? []) {
    found.set(`aspects.${aspect.$payload}`, aspect as unknown as JsonValue);
  }
  return found;
}

/**
 * Builds a document from its places.
 *
 * @param key - the export key
 * @param from - the places
 * @returns the document
 */
function fromPlaces(key: string, from: Places): CharacterJson {
  const values: Record<string, JsonValue> = {};
  const fields: Record<string, JsonValue> = {};
  const aspects: StoredAspect[] = [];
  let inherits: string | undefined;
  for (const [place, value] of from) {
    const dot = place.indexOf(".");
    const kind = dot < 0 ? place : place.slice(0, dot);
    const name = place.slice(dot + 1);
    if (kind === "inherits") {
      inherits = value as string;
    } else if (kind === "values") {
      values[name] = value;
    } else if (kind === "fields") {
      fields[name] = value;
    } else {
      aspects.push(value as unknown as StoredAspect);
    }
  }
  return {
    key,
    formerKeys: [],
    ...(inherits === undefined ? {} : { inherits: { archetype: { document: inherits } } }),
    values,
    aspects,
    fields,
  };
}

/**
 * Lists the places two documents hold differently.
 *
 * @param before - one document
 * @param after - the other
 * @returns the places that differ
 */
function changed(before: CharacterJson, after: CharacterJson): readonly string[] {
  const left = places(before);
  const right = places(after);
  const names = new Set([...left.keys(), ...right.keys()]);
  return [...names].filter((name) => JSON.stringify(left.get(name)) !== JSON.stringify(right.get(name)));
}

/**
 * Merges a save into the stored document per place, the saver's change winning, as the store merges per property.
 *
 * @param base - what the saver loaded
 * @param mine - what the saver saves
 * @param theirs - what is stored now
 * @returns the merged document
 */
function merge(base: CharacterJson, mine: CharacterJson, theirs: CharacterJson): CharacterJson {
  const mineChanged = new Set(changed(base, mine));
  const merged: Places = new Map(places(theirs));
  const own = places(mine);
  for (const place of mineChanged) {
    const value = own.get(place);
    if (value === undefined) {
      merged.delete(place);
    } else {
      merged.set(place, value);
    }
  }
  return fromPlaces(theirs.key, merged);
}

/** One person: the copies loaded and the copies being edited. */
interface Person {
  loaded: Map<string, CharacterJson>;
}

/**
 * Runs one seed.
 *
 * @param seed - the seed
 */
function runSeed(seed: number): void {
  const random = randomOf(seed);
  const pick = <T>(list: readonly T[]): T => list[random(list.length)] as T;
  const archetypeIds = ["a0", "a1", "a2", "a3", "a4"];
  const characterIds = ["c0", "c1", "c2"];
  const server = new Map<string, CharacterJson>();
  for (const id of [...archetypeIds, ...characterIds]) {
    server.set(id, { key: id, formerKeys: [], values: {}, aspects: [], fields: {} });
  }
  const trashed = new Set<string>();
  const archetypesOf =
    (documents: ReadonlyMap<string, CharacterJson>) =>
    (id: string): CharacterJson | undefined =>
      archetypeIds.includes(id) && !trashed.has(id) ? documents.get(id) : undefined;
  const people: Person[] = [0, 1, 2].map(() => ({ loaded: new Map(server) }));
  const value = (slot: Slot): JsonValue => {
    switch (slot) {
      case "role":
        return pick(ROLES);
      case "walkSpeed":
        return 0.5 + random(4) * 0.5;
      case "portraits":
        return Object.fromEntries(EXPRESSIONS.filter(() => random(2) === 0).map((id) => [id, { asset: `x${String(random(9))}` }]));
      default:
        return Array.from({ length: random(3) }, (_unused, index) => ({ id: `h${String(index)}` }));
    }
  };
  for (let step = 0; step < 120; step += 1) {
    const person = pick(people);
    const id = pick([...server.keys()]);
    const mine = person.loaded.get(id) as CharacterJson;
    const view = archetypesOf(person.loaded);
    const roll = random(100);
    const slot = pick(EDITED_SLOTS);
    let edited: CharacterJson = mine;
    let allowed: readonly string[] = [];
    let what = "";
    if (roll < 20) {
      edited = { ...mine, values: { ...mine.values, [slot]: value(slot) } };
      allowed = [`values.${slot}`];
      what = `set ${slot}`;
    } else if (roll < 30) {
      edited = reset(mine, slot);
      allowed = [`values.${slot}`];
      what = `reset ${slot}`;
    } else if (roll < 40) {
      edited = customize(mine, resolve(id, mine, view), slot);
      allowed = [`values.${slot}`];
      what = `customize ${slot}`;
    } else if (roll < 50) {
      const field = pick(FIELDS);
      edited = random(2) === 0 ? resetField(mine, field) : { ...mine, fields: { ...mine.fields, [field]: random(50) } };
      allowed = [`fields.${field}`];
      what = `field ${field}`;
    } else if (roll < 58) {
      const type = pick(ASPECT_TYPES);
      const aspect: StoredAspect = { $payload: type, version: 1, data: { n: random(5) } };
      edited =
        random(2) === 0
          ? resetAspect(mine, type)
          : { ...mine, aspects: [...(mine.aspects ?? []).filter((own) => own.$payload !== type), aspect] };
      allowed = [`aspects.${type}`];
      what = `aspect ${type}`;
    } else if (roll < 66) {
      const vocabulary = {
        roles: new Set(ROLES.filter(() => random(3) > 0)),
        expressions: new Set(EXPRESSIONS.filter(() => random(3) > 0)),
        fields: new Set(FIELDS.filter(() => random(3) > 0)),
      };
      const found = misfits(mine, vocabulary);
      if (found.length > 0) {
        const misfit = pick(found);
        edited = discard(mine, misfit);
        allowed = [misfit.kind === "field" ? `fields.${misfit.value}` : misfit.kind === "role" ? "values.role" : "values.portraits"];
        what = `discard ${misfit.path}`;
      }
    } else if (roll < 82) {
      const parent = random(archetypeIds.length + 2);
      const target = parent < archetypeIds.length ? archetypeIds[parent] : parent === archetypeIds.length ? undefined : "gone";
      const after: CharacterJson = {
        ...mine,
        inherits: target === undefined ? undefined : { archetype: { document: target } },
      };
      const refused = inheritsRefused(id, mine, after, view);
      const loops = parentOf(mine) !== target && reaches(id, target, view);
      assert.equal(refused, loops, `seed ${String(seed)} step ${String(step)}: refusal of ${id} -> ${String(target)}`);
      if (!refused) {
        edited = after;
        allowed = ["inherits"];
      }
      what = `inherit ${String(target)}`;
    } else if (roll < 88) {
      if (archetypeIds.includes(id) && !trashed.delete(id)) {
        trashed.add(id);
      }
      what = "trash or restore";
    } else {
      person.loaded = new Map(server);
      what = "reload";
    }
    const at = `seed ${String(seed)} step ${String(step)} (${what})`;
    for (const place of changed(mine, edited)) {
      assert.ok(allowed.includes(place), `${at}: the edit changed ${place}`);
    }
    if (edited !== mine) {
      const stored = merge(mine, edited, server.get(id) as CharacterJson);
      for (const place of changed(server.get(id) as CharacterJson, stored)) {
        assert.ok(changed(mine, edited).includes(place), `${at}: the save changed ${place}, which the edit left`);
      }
      server.set(id, stored);
      person.loaded.set(id, stored);
    }
    check(at, server, archetypesOf(server));
  }
}

/**
 * Says whether a chain starting at an archetype reaches a document, walking each archetype once.
 *
 * @param id - the document
 * @param start - the first archetype, if any
 * @param archetypes - the archetypes as seen
 * @returns whether the walk reaches `id`
 */
function reaches(id: string, start: string | undefined, archetypes: (id: string) => CharacterJson | undefined): boolean {
  const seen = new Set<string>();
  let next = start;
  while (next !== undefined && !seen.has(next)) {
    if (next === id) {
      return true;
    }
    seen.add(next);
    const found = archetypes(next);
    next = found === undefined ? undefined : parentOf(found);
  }
  return false;
}

/**
 * Checks every stored document's resolution against a plain walk of its chain.
 *
 * @param at - the step, for messages
 * @param server - the stored documents
 * @param archetypes - the archetypes not in the trash
 */
function check(at: string, server: ReadonlyMap<string, CharacterJson>, archetypes: (id: string) => CharacterJson | undefined): void {
  for (const [id, content] of server) {
    const before = JSON.stringify(content);
    const resolution = resolve(id, content, archetypes);
    assert.equal(JSON.stringify(content), before, `${at}: resolution changed ${id}`);
    const holders: string[] = [id];
    let broken: { kind: string; archetype: string } | null = null;
    let next = parentOf(content);
    while (next !== undefined) {
      const found = archetypes(next);
      if (found === undefined) {
        broken = { kind: "missing", archetype: next };
        break;
      }
      if (holders.includes(next)) {
        broken = { kind: "cycle", archetype: next };
        break;
      }
      holders.push(next);
      next = parentOf(found);
    }
    assert.deepEqual(resolution.chain, holders.slice(1), `${at}: chain of ${id}`);
    assert.deepEqual(resolution.broken, broken, `${at}: break of ${id}`);
    for (const slot of SLOTS) {
      const holder = holders.find((holderId) => {
        const values = (holderId === id ? content : archetypes(holderId))?.values ?? {};
        return Object.hasOwn(values, slot);
      });
      assert.equal(resolution.valueFrom[slot], holder, `${at}: origin of ${slot} of ${id}`);
      if (holder === id) {
        assert.deepEqual(resolution.values[slot], content.values?.[slot], `${at}: own ${slot} of ${id} wins`);
      }
    }
    for (const field of Object.keys(content.fields ?? {})) {
      assert.equal(resolution.fieldFrom[field], id, `${at}: own field ${field} of ${id} wins`);
    }
    for (const aspect of content.aspects ?? []) {
      assert.equal(resolution.aspectFrom[aspect.$payload], id, `${at}: own aspect ${aspect.$payload} of ${id} wins`);
    }
  }
}

for (const seed of seedRange(1, 300, 20)) {
  test(`inheritance survives concurrent edits, seed ${String(seed)}`, { timeout: patience(10_000) }, () => {
    runSeed(seed);
  });
}
