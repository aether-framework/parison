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
 * A seeded, model-based run of the character editor's edits: several people with stale views edit team fields,
 * aspects, relations from either side, social values, the look, the portraits and the daily routine, and customize or
 * reset inherited values, while others change archetypes, the cast's fields and which modules are switched on. Every edit goes through the same safety net the
 * editor uses.
 *
 * Invariants after every step:
 * - no own value is lost unless the person confirmed exactly that loss, or the edit removed it on purpose (a cleared
 *   field with nothing to inherit);
 * - an edit changes only the places it names, on the document it names;
 * - an aspect whose module is off or absent never changes;
 * - a relation is stored once: no character states the same tie twice, and no edit makes two characters state one tie
 *   from both sides; a relation edited from either side keeps its note unless the note was the edit;
 * - a value a section replaces whole, such as the look, changes only while it is the document's own or nothing is
 *   inherited, so a stale view never cuts it off from its archetype.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { addableAspects, addAspect, aspectRows, changeAspectField, customizeAspect, dropAspect, versionOf, whileOn } from "../../../aspects/model/aspects.ts";
import type { AspectDescription } from "../../../aspects/model/aspects.ts";
import { applyTeamField, inheritedFields } from "../../../fields/model/teamFields.ts";
import { addRelation, editTie, existingTie, removeTie, ties } from "../../../relations/model/ties.ts";
import type { Holder, RelationJson, RelationTypeJson, Write } from "../../../relations/model/ties.ts";
import { addGift, changeGift, EMPTY_SOCIAL, readSocial, REACTIONS, removeGift, setBirthday, setRomanceable } from "../../../social/model/social.ts";
import { customize, reset, resolve } from "../../model/inheritance.ts";
import type { CharacterJson, JsonValue, Resolution, Slot } from "../../model/inheritance.ts";

import { commit, ownPlaces } from "./guard.ts";
import type { Place } from "./guard.ts";
import { slotState, startSlot } from "./slots.ts";
import { wholeEdit } from "./whole.ts";

/** Seeds 1 to 300; an ordinary run takes 100. */
const SEEDS = seedRange(1, 300, 100);

/** Steps per seed. */
const STEPS = 160;

/** The characters and archetypes. */
const CHARACTERS = ["c1", "c2", "c3"];
const ARCHETYPES = ["a1", "a2"];

/** The cast's relation kinds; `mentor` is stored but unknown to the cast. */
const TYPES: readonly RelationTypeJson[] = [
  { key: "parent", name: "Parent", inverse: "child" },
  { key: "child", name: "Child", inverse: "parent" },
  { key: "friend", name: "Friend", inverse: "friend" },
];
const KINDS = ["parent", "child", "friend", "mentor"];

/** The aspects of installed modules; `old.mod:legacy` belongs to a module that is gone. */
const QUESTS: AspectDescription = { type: "acme.quests:giver", title: { en: "Quests" }, inheritable: true, start: { quest: "q0" } };
const SHOP: AspectDescription = { type: "acme.shop:stock", title: { en: "Shop" }, inheritable: false, start: { size: 1 } };
const LEGACY = "old.mod:legacy";
const LEGACY_DATA: JsonValue = { keep: ["me", 1, { deep: true }] };

/** The team fields the schema may hold. */
const FIELDS = ["health", "mood", "stats", "old"];
/** The values a section replaces whole: the look, the portraits and the daily routine. */
const WHOLE: readonly Slot[] = ["appearance", "portraits", "schedule"];

/** One person's view: the documents and the switched-on modules as they were some steps ago. */
interface World {
  readonly docs: ReadonlyMap<string, CharacterJson>;
  readonly modules: ReadonlySet<string>;
}

/**
 * Reads a list's entry, failing the test when the index lies outside.
 *
 * @param list - the list
 * @param index - the index
 * @returns the entry
 */
function at<T>(list: readonly T[], index: number): T {
  const entry = list[index];
  if (entry === undefined) throw new Error(`no entry ${index} in ${list.length}`);
  return entry;
}

/**
 * Makes a xorshift random source.
 *
 * @param seed - the seed
 * @returns a function answering a number below its bound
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
 * Makes the starting world: archetypes with values, aspects and relations, characters built on them.
 *
 * @returns the world
 */
function start(): World {
  const ref = (id: string) => ({ archetype: { document: id } });
  const rel = (id: string, other: string, kind: string, note: string): RelationJson => ({ id, other: { character: { document: other } }, kind, note });
  const docs = new Map<string, CharacterJson>(([
    ["a1", { key: "a1", values: { social: { romanceable: true, gifts: [{ id: "g1", item: "apple", reaction: "LOVE" }] }, relations: [rel("r-a1", "c3", "friend", "Village")], appearance: { rig: "r", variants: [{ id: "v1", name: "Rain" }] }, portraits: { neutral: { asset: "p1" } }, schedule: { sets: [{ id: "s1", name: "Week" }] } }, fields: { health: 10, stats: { str: 1, dex: 2 } }, aspects: [{ $payload: QUESTS.type, version: 1, data: { quest: "qa" } }, { $payload: LEGACY, version: 3, data: LEGACY_DATA }] }],
    ["a2", { key: "a2", inherits: ref("a1"), fields: { mood: "calm" }, aspects: [{ $payload: SHOP.type, version: 1, data: { size: 9 } }] }],
    ["c1", { key: "c1", inherits: ref("a2"), values: { relations: [rel("r1", "c2", "parent", "Raised her"), rel("r2", "c3", "mentor", "Old kind")], schedule: { sets: [{ id: "s9", name: "Own week" }] } }, aspects: [{ $payload: LEGACY, version: 3, data: LEGACY_DATA }] }],
    ["c2", { key: "c2", inherits: ref("a1"), fields: { old: "x" } }],
    ["c3", { key: "c3" }],
  ] as unknown as [string, CharacterJson][]));
  return { docs, modules: new Set([QUESTS.type, SHOP.type]) };
}

/**
 * Looks archetypes up in a set of documents.
 *
 * @param docs - the documents
 * @returns the lookup
 */
function lookupIn(docs: ReadonlyMap<string, CharacterJson>): (id: string) => CharacterJson | undefined {
  return (id) => (ARCHETYPES.includes(id) ? docs.get(id) : undefined);
}

/**
 * Resolves a document.
 *
 * @param docs - the documents
 * @param id - the document
 * @returns its resolution
 */
function resolutionOf(docs: ReadonlyMap<string, CharacterJson>, id: string): Resolution {
  return resolve(id, docs.get(id) as CharacterJson, lookupIn(docs));
}

/**
 * Reads every character's effective relations, as the relations section does.
 *
 * @param docs - the documents
 * @returns the holders
 */
function holdersIn(docs: ReadonlyMap<string, CharacterJson>): readonly Holder[] {
  return CHARACTERS.map((id) => {
    const resolution = resolutionOf(docs, id);
    const from = resolution.valueFrom.relations;
    const relations = Array.isArray(resolution.values.relations) ? (resolution.values.relations as unknown as readonly RelationJson[]) : [];
    return { id, relations, inheritedFrom: from === undefined || from === id ? undefined : from };
  });
}

/** An edit a person makes: writes on documents, the places each may touch, and what it removes on purpose. */
interface Edit {
  readonly what: string;
  readonly writes: readonly (Write & { readonly scope: readonly Place[]; readonly removes?: ReadonlySet<Place> })[];
  /** For a relation edit: the relation and the note it must keep, if the note was not the edit. */
  readonly keepsNote?: { readonly holder: string; readonly relation: string; readonly note: string };
  /** For a relation added or edited: the tie the person must then see from their side, if the write went through. */
  readonly seen?: { readonly viewer: string; readonly other: string; readonly kind: string; readonly relation: string };
}

/**
 * Picks an edit a person may make in the editor from their view, as the sections offer them.
 *
 * @param view - the person's view
 * @param fresh - the documents as stored now, which the relations section checks a new tie against
 * @param isOn - answers whether a type's module is on when the edit is applied
 * @param random - the random source
 * @param serial - a counter for new ids
 * @returns the edit, or `null` when the pick offers nothing
 */
function pickEdit(view: World, fresh: ReadonlyMap<string, CharacterJson>, isOn: (type: string) => boolean, random: (bound: number) => number, serial: () => string): Edit | null {
  const all = [...CHARACTERS, ...ARCHETYPES];
  const id = at(all, random(all.length));
  const content = view.docs.get(id) as CharacterJson;
  const resolution = resolutionOf(view.docs, id);
  const archetypes = lookupIn(view.docs);
  switch (random(6)) {
    case 0: {
      // Team fields.
      const field = at(FIELDS, random(FIELDS.length));
      const inherited = inheritedFields(id, content, archetypes).values;
      const change =
        random(3) === 0
          ? ({ path: [field], remove: true } as const)
          : field === "stats"
            ? { path: ["stats", random(2) === 0 ? "str" : "dex"], value: random(20) }
            : { path: [field], value: random(50) };
      return {
        what: `field ${JSON.stringify(change)} on ${id}`,
        writes: [{ holder: id, scope: [`fields/${field}`], apply: (current) => applyTeamField(current, inherited, change).content, removes: applyTeamField(content, inherited, change).removes }],
      };
    }
    case 1: {
      // Aspects, through the actions their rows offer.
      const described = [QUESTS, SHOP].filter((description) => view.modules.has(description.type));
      const rows = aspectRows(id, content, resolution, archetypes, described);
      const addable = addableAspects(rows, described);
      if (addable.length > 0 && random(4) === 0) {
        const description = at(addable, random(addable.length));
        return { what: `add aspect ${description.type} to ${id}`, writes: [{ holder: id, scope: [`aspects/${description.type}`], apply: whileOn(isOn, description.type, (current) => addAspect(current, description)) }] };
      }
      const offered = rows.filter((row) => row.actions.length > 0);
      if (offered.length === 0) return null;
      const row = at(offered, random(offered.length));
      const action = at(row.actions, random(row.actions.length));
      const scope = [`aspects/${row.type}`];
      switch (action) {
        case "edit":
          return { what: `edit aspect ${row.type} on ${id}`, writes: [{ holder: id, scope, apply: whileOn(isOn, row.type, (current) => changeAspectField(current, row.type, versionOf(row.description ?? {}), { path: ["quest"], value: `q${random(9)}` })) }] };
        case "customize":
          return { what: `customize aspect ${row.type} on ${id}`, writes: [{ holder: id, scope, apply: whileOn(isOn, row.type, (current) => customizeAspect(current, resolution, row.type)) }] };
        default:
          return { what: `${action} aspect ${row.type} on ${id}`, writes: [{ holder: id, scope, apply: whileOn(isOn, row.type, (current) => dropAspect(current, row.type)) }] };
      }
    }
    case 2: {
      // Customize, reset or start a whole value.
      const slots: readonly Slot[] = ["relations", "social", ...WHOLE];
      const slot = at(slots, random(slots.length));
      const state = slotState(id, content, resolution, archetypes, slot);
      const scope = [`values/${slot}`];
      if (state.kind === "inherited") return { what: `customize ${slot} on ${id}`, writes: [{ holder: id, scope, apply: (current) => customize(current, resolution, slot) }] };
      if (state.kind === "own") return { what: `reset ${slot} on ${id}`, writes: [{ holder: id, scope, apply: (current) => reset(current, slot) }] };
      return { what: `start ${slot} on ${id}`, writes: [{ holder: id, scope, apply: (current) => startSlot(id, current, lookupIn(fresh), slot, slot === "social" ? (EMPTY_SOCIAL as unknown as JsonValue) : slot === "relations" ? [] : {}) }] };
    }
    case 4: {
      // The look, the portraits or the daily routine: the section shows the resolved value, edits it only while it is
      // the document's own or nothing is inherited, and hands the whole next value over.
      const slot = at(WHOLE, random(WHOLE.length));
      const state = slotState(id, content, resolution, archetypes, slot);
      if (state.kind === "inherited") return null;
      const seen = resolution.values[slot];
      const next = changeWhole(slot, seen, random, serial);
      const edit = wholeEdit(id, lookupIn(fresh), slot, seen, next);
      return { what: `look ${slot} on ${id}`, writes: [{ holder: id, scope: [`values/${slot}`], apply: edit.apply, removes: edit.removes }] };
    }
    case 3: {
      // Relations, from a character's side.
      if (!CHARACTERS.includes(id)) return null;
      const shown = ties(id, holdersIn(view.docs), TYPES);
      const pick = random(3);
      if (pick === 0 || shown.length === 0) {
        const other = at(CHARACTERS.filter((candidate) => candidate !== id), random(CHARACTERS.length - 1));
        const kind = at(KINDS, random(KINDS.length));
        // The section checks against the stored documents before it adds.
        if (existingTie(ties(id, holdersIn(fresh), TYPES), other, kind) !== undefined) return null;
        // The section offers adding only while the list is not inherited, as the person's view shows it.
        if (slotState(id, content, resolution, archetypes, "relations").kind === "inherited") return null;
        const relation = serial();
        const added = addRelation(id, { id: relation, other: { character: { document: other } }, kind, note: `n${random(5)}` }, lookupIn(fresh));
        return { what: `add ${kind} ${other} on ${id}`, writes: [{ ...added, scope: ["values/relations"] }], seen: { viewer: id, other, kind, relation } };
      }
      const tie = at(shown, random(shown.length));
      if (pick === 1) {
        const kind = random(2) === 0 ? at(KINDS, random(KINDS.length)) : undefined;
        if (kind !== undefined && existingTie(ties(id, holdersIn(fresh), TYPES), tie.other, kind) !== undefined) return null;
        const note = kind === undefined ? `edited ${random(9)}` : undefined;
        const write = editTie(tie, { kind, note }, TYPES);
        if (write === null) return null;
        const stored = (fresh.get(tie.holder)?.values?.relations as unknown as readonly RelationJson[] | undefined)?.find((relation) => relation.id === tie.relation);
        return {
          what: `edit ${tie.relation} (${kind ?? note}) from ${id}`,
          writes: [{ ...write, scope: ["values/relations"] }],
          keepsNote: kind !== undefined && stored !== undefined ? { holder: tie.holder, relation: tie.relation, note: stored.note } : undefined,
          seen: kind !== undefined ? { viewer: id, other: tie.other, kind, relation: tie.relation } : undefined,
        };
      }
      const write = removeTie(tie);
      return write === null ? null : { what: `remove ${tie.relation} from ${id}`, writes: [{ ...write, scope: ["values/relations"] }] };
    }
    default: {
      // Social, on an own value.
      if (slotState(id, content, resolution, archetypes, "social").kind !== "own") return null;
      const social = readSocial(content.values?.social);
      const scope = ["values/social"];
      const gift = social.gifts.length > 0 ? at(social.gifts, random(social.gifts.length)) : undefined;
      switch (random(5)) {
        case 0:
          return { what: `birthday on ${id}`, writes: [{ holder: id, scope, apply: (current) => setBirthday(current, random(3) === 0 ? null : { period: "spring", day: 1 + random(28) }) }] };
        case 1:
          return { what: `romance on ${id}`, writes: [{ holder: id, scope, apply: (current) => setRomanceable(current, random(2) === 0) }] };
        case 2:
          return { what: `add gift on ${id}`, writes: [{ holder: id, scope, apply: (current) => addGift(current, { id: serial(), item: `item${random(6)}`, reaction: at(REACTIONS, random(5)) }) }] };
        case 3:
          return gift === undefined ? null : { what: `change gift on ${id}`, writes: [{ holder: id, scope, apply: (current) => changeGift(current, gift.id, { item: `item${random(6)}`, reaction: at(REACTIONS, random(5)) }) }] };
        default:
          return gift === undefined ? null : { what: `remove gift on ${id}`, writes: [{ holder: id, scope, apply: (current) => removeGift(current, gift.id) }] };
      }
    }
  }
}

/**
 * Changes a value a section replaces whole, as the person's edit in the studio or the routine does: adds an item,
 * renames one or removes one of its list, or picks another portrait.
 *
 * @param slot - the slot
 * @param seen - the value the person saw, `undefined` when there was none
 * @param random - the random source
 * @param serial - a counter for new ids
 * @returns the next value
 */
function changeWhole(slot: Slot, seen: JsonValue | undefined, random: (bound: number) => number, serial: () => string): JsonValue {
  const value = (typeof seen === "object" && seen !== null && !Array.isArray(seen) ? seen : {}) as { readonly [key: string]: JsonValue };
  if (slot === "portraits") {
    const expression = at(["neutral", "happy", "sad"], random(3));
    const kept = Object.fromEntries(Object.entries(value).filter(([key]) => key !== expression));
    return random(3) === 0 ? kept : { ...kept, [expression]: { asset: `p${random(9)}` } };
  }
  const list = slot === "appearance" ? "variants" : "sets";
  const items = (Array.isArray(value[list]) ? value[list] : []) as readonly { readonly id: string; readonly name: string }[];
  const pick = random(3);
  const item = items.length > 0 ? at(items, random(items.length)) : undefined;
  const nextItems =
    pick === 0 || item === undefined
      ? [...items, { id: serial(), name: `n${random(9)}` }]
      : pick === 1
        ? items.map((each) => (each === item ? { ...each, name: `renamed ${random(9)}` } : each))
        : items.filter((each) => each !== item);
  return { ...value, [list]: nextItems } as unknown as JsonValue;
}

/**
 * Says whether a place lies in one of the scopes.
 *
 * @param place - the place
 * @param scope - the scopes
 * @returns whether it does
 */
function inScope(place: Place, scope: readonly Place[]): boolean {
  return scope.some((outer) => place === outer || place.startsWith(`${outer}/`));
}

/**
 * Counts the ties stated from both sides or twice, over every character's effective relations.
 *
 * @param docs - the documents
 * @returns the number of repeated ties
 */
function repeatedTies(docs: ReadonlyMap<string, CharacterJson>): number {
  const seen = new Set<string>();
  let repeated = 0;
  for (const holder of holdersIn(docs)) {
    for (const relation of holder.relations) {
      const other = relation.other.character.document;
      const inverse = TYPES.find((type) => type.key === relation.kind)?.inverse ?? relation.kind;
      const forward = `${holder.id}>${other}:${relation.kind}`;
      const backward = `${other}>${holder.id}:${inverse}`;
      if (seen.has(forward) || seen.has(backward)) repeated++;
      seen.add(forward);
    }
  }
  return repeated;
}

/**
 * Finds the aspects of a document whose module is off or gone.
 *
 * @param content - the document
 * @param modules - the switched-on modules
 * @returns their stored form by type
 */
function offAspects(content: CharacterJson, modules: ReadonlySet<string>): ReadonlyMap<string, string> {
  return new Map((content.aspects ?? []).filter((aspect) => !modules.has(aspect.$payload)).map((aspect) => [aspect.$payload, JSON.stringify(aspect)]));
}

test(`no edit sequence of the character editor loses an own value, ${seedsTitle(SEEDS, 300)}`, () => {
  for (const seed of SEEDS) {
    const random = randomOf(seed);
    let counter = 0;
    const serial = (): string => `n-${seed}-${counter++}`;
    let world = start();
    const history: World[] = [world];
    for (let step = 0; step < STEPS; step++) {
      const context = `seed ${seed}, step ${step}`;
      const before = world.docs;
      const docs = new Map(before);
      let modules = world.modules;
      const roll = random(10);
      if (roll === 0) {
        // Someone switches a module on or off.
        const type = random(2) === 0 ? QUESTS.type : SHOP.type;
        const next = new Set(modules);
        if (next.has(type)) next.delete(type);
        else next.add(type);
        modules = next;
      } else if (roll === 1) {
        // Someone changes an archetype's own values: its fields and its social value.
        const archetype = at(ARCHETYPES, random(2));
        const content = docs.get(archetype) as CharacterJson;
        const field = at(FIELDS, random(FIELDS.length));
        const fields = Object.fromEntries(Object.entries(content.fields ?? {}).filter(([key]) => random(2) !== 0 || key !== field));
        if (random(2) === 0) fields[field] = random(99);
        docs.set(archetype, { ...content, fields });
      } else {
        const view = at(history, Math.max(0, history.length - 1 - random(4)));
        const edit = pickEdit({ docs: view.docs, modules: view.modules }, before, (type) => modules.has(type), random, serial);
        if (edit !== null) {
          const confirms = random(3) !== 0;
          for (const write of edit.writes) {
            const current = docs.get(write.holder) as CharacterJson;
            const removes = write.removes ?? new Set<Place>();
            let outcome = commit(current, write.apply(current), removes, false);
            if (outcome.kind === "ask" && confirms) {
              const asked = new Set(outcome.lost);
              outcome = commit(current, write.apply(current), removes, asked);
              // Invariant: only what the person was asked about goes.
              const lostNow = [...ownPlaces(current).keys()].filter((place) => !ownPlaces(outcome.kind === "done" ? outcome.content : current).has(place));
              for (const place of lostNow) assert.ok(asked.has(place) || removes.has(place) || [...asked].some((outer) => place.startsWith(`${outer}/`)), `${context}: ${edit.what} lost ${place} unasked`);
            }
            if (outcome.kind === "done") {
              const after = outcome.content;
              // Invariant: the edit touches only its places.
              const was = ownPlaces(current);
              const now = ownPlaces(after);
              for (const place of new Set([...was.keys(), ...now.keys()])) {
                if (JSON.stringify(was.get(place)) !== JSON.stringify(now.get(place))) {
                  assert.ok(inScope(place, write.scope), `${context}: ${edit.what} changed ${place}`);
                }
              }
              // Invariant: an own value goes only with a question answered, or on purpose.
              if (!confirms) {
                for (const place of was.keys()) {
                  if (!now.has(place)) assert.ok(removes.has(place), `${context}: ${edit.what} removed ${place} without asking`);
                }
              }
              docs.set(write.holder, after);
            }
          }
          if (edit.keepsNote !== undefined) {
            const relations = (docs.get(edit.keepsNote.holder)?.values?.relations ?? []) as unknown as readonly RelationJson[];
            const relation = relations.find((candidate) => candidate.id === edit.keepsNote?.relation);
            if (relation !== undefined) assert.equal(relation.note, edit.keepsNote.note, `${context}: ${edit.what} lost the note`);
          }
          const seen = edit.seen;
          if (seen !== undefined) {
            const holder = at(edit.writes, 0).holder;
            const stored = ((docs.get(holder)?.values?.relations ?? []) as unknown as readonly RelationJson[]).some((relation) => relation.id === seen.relation);
            if (stored && docs.get(holder) !== before.get(holder)) {
              const shown = ties(seen.viewer, holdersIn(docs), TYPES);
              assert.ok(shown.some((tie) => tie.other === seen.other && tie.kind === seen.kind && tie.relation === seen.relation), `${context}: ${edit.what} does not read back as ${seen.kind}`);
            }
          }
          // Invariant: adding or editing a whole value never hides what the character inherits.
          for (const write of edit.writes) {
            if (!CHARACTERS.includes(write.holder)) continue;
            for (const slot of ["relations", "social", ...WHOLE] as const) {
              const was = resolutionOf(before, write.holder).valueFrom[slot];
              if (was !== undefined && was !== write.holder && (edit.what.startsWith("add ") || edit.what.startsWith("start ") || edit.what.startsWith("look "))) {
                assert.equal(resolutionOf(docs, write.holder).valueFrom[slot], was, `${context}: ${edit.what} hid the inherited ${slot}`);
              }
            }
          }
          if (edit.what.startsWith("add ") || edit.what.startsWith("edit ")) {
            assert.ok(repeatedTies(docs) <= repeatedTies(before), `${context}: ${edit.what} stored a tie twice`);
          }
        }
      }
      // Invariants over every document.
      for (const [id, content] of docs) {
        const legacy = (content.aspects ?? []).find((aspect) => aspect.$payload === LEGACY);
        const legacyBefore = (before.get(id)?.aspects ?? []).find((aspect) => aspect.$payload === LEGACY);
        assert.deepEqual(legacy, legacyBefore, `${context}: the absent module's aspect changed on ${id}`);
        const off = offAspects(before.get(id) as CharacterJson, world.modules);
        for (const [type, stored] of off) {
          if (!modules.has(type) || !world.modules.has(type)) {
            const now = (content.aspects ?? []).find((aspect) => aspect.$payload === type);
            assert.equal(JSON.stringify(now), stored, `${context}: ${type} changed on ${id} while its module was off`);
          }
        }
        const relations = (content.values?.relations ?? []) as unknown as readonly RelationJson[];
        if (Array.isArray(relations)) {
          const keys = relations.map((relation) => `${relation.other.character.document}:${relation.kind}`);
          assert.equal(new Set(keys).size, keys.length, `${context}: ${id} states a tie twice`);
          assert.equal(new Set(relations.map((relation) => relation.id)).size, relations.length, `${context}: ${id} holds a relation id twice`);
        }
      }
      world = { docs, modules };
      history.push(world);
    }
  }
});

test("asks before a reset takes an own list and keeps everything when the person says no", () => {
  const world = start();
  const c1 = world.docs.get("c1") as CharacterJson;
  const asked = commit(c1, reset(c1, "relations"), new Set(), false);
  assert.equal(asked.kind, "ask");
  assert.deepEqual(asked.kind === "ask" ? asked.lost : [], ["values/relations", "values/relations/r1", "values/relations/r2"]);
});

test("a cleared field with nothing to inherit goes without a question; one over an archetype's value asks", () => {
  const world = start();
  const c2 = world.docs.get("c2") as CharacterJson;
  const clear = applyTeamField(c2, inheritedFields("c2", c2, lookupIn(world.docs)).values, { path: ["old"], remove: true });
  assert.equal(commit(c2, clear.content, clear.removes, false).kind, "done");
  const own = { ...c2, fields: { ...c2.fields, health: 99 } };
  const reset = applyTeamField(own, inheritedFields("c2", own, lookupIn(world.docs)).values, { path: ["health"], remove: true });
  assert.equal(commit(own, reset.content, reset.removes, false).kind, "ask");
});

test("a change inside an inherited group keeps the members the person did not touch", () => {
  const world = start();
  const c2 = world.docs.get("c2") as CharacterJson;
  const edit = applyTeamField(c2, inheritedFields("c2", c2, lookupIn(world.docs)).values, { path: ["stats", "str"], value: 7 });
  assert.deepEqual(edit.content.fields?.stats, { str: 7, dex: 2 });
});

test("a relation edited from the other side changes the one stored relation and keeps its note", () => {
  const world = start();
  const shown = ties("c2", holdersIn(world.docs), TYPES);
  const tie = shown.find((candidate) => candidate.relation === "r1");
  assert.ok(tie !== undefined);
  assert.equal(tie.kind, "child");
  assert.equal(tie.holder, "c1");
  const write = editTie(tie, { kind: "friend" }, TYPES);
  assert.ok(write !== null);
  const c1 = write.apply(world.docs.get("c1") as CharacterJson);
  const stored = (c1.values?.relations as unknown as readonly RelationJson[]).find((relation) => relation.id === "r1");
  assert.deepEqual(stored, { id: "r1", other: { character: { document: "c2" } }, kind: "friend", note: "Raised her" });
  assert.equal(existingTie(shown, "c1", "child"), tie);
});

test("a kind the cast does not know is shown and kept", () => {
  const world = start();
  const shown = ties("c3", holdersIn(world.docs), TYPES);
  assert.ok(shown.some((tie) => tie.kind === "mentor" && tie.holder === "c1"));
  const write = editTie(at(shown.filter((tie) => tie.kind === "mentor"), 0), { note: "Still mentor" }, TYPES);
  const c1 = write?.apply(world.docs.get("c1") as CharacterJson);
  assert.equal(at(c1?.values?.relations as unknown as readonly RelationJson[], 1).kind, "mentor");
});

test("an aspect of a switched-off module offers nothing and an inherited one that is not inherited is left out", () => {
  const world = start();
  const c1 = world.docs.get("c1") as CharacterJson;
  const rows = aspectRows("c1", c1, resolutionOf(world.docs, "c1"), lookupIn(world.docs), [SHOP]);
  const legacy = rows.find((row) => row.type === LEGACY);
  assert.ok(legacy !== undefined);
  assert.equal(legacy.description, null);
  assert.deepEqual(legacy.actions, []);
  assert.equal(rows.find((row) => row.type === QUESTS.type)?.actions.length, 0);
  assert.equal(rows.some((row) => row.type === SHOP.type), false);
});
