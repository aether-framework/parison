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
 * Reads a story as a whole: its moments in order, who is in them, which threads they carry, which flags they set and
 * need, and what is left open. The server reads stories by the same rules, and both are held to the same examples.
 *
 * @packageDocumentation
 */

import type { ArcJson, PointJson, SlotJson, StoryJson } from "../api.ts";
import { compareRanks } from "../model/rank.ts";
import { slotState } from "../model/story.ts";

/** A document as the reading needs it. */
export interface ReadDocument<T> {
  /** The id of the document. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its content. */
  readonly content: T;
}

/** Whether something a document names is there, is gone or hidden, or cannot be told because its module is off. */
export type Presence = "found" | "gone" | "unavailable";

/** A person, by the document of their character. */
export interface Person {
  /** The id of the character's document. */
  readonly id: string;
  /** The name; empty for a person who is not `found`. */
  readonly name: string;
  /** Whether the character is there. */
  readonly presence: Presence;
}

/** A flag of the game. */
export interface Flag {
  /** The world's document and the flag's id, joined with `#`. */
  readonly id: string;
  /** The key the game's code reads; empty for a flag that is not `found`. */
  readonly key: string;
  /** Whether the flag is on when a game starts. */
  readonly start: boolean;
  /** Whether the flag is there. */
  readonly presence: Presence;
}

/** What other modules know; `null` while the module is off or not read. */
export interface Surroundings {
  /** The names of the characters by the id of their document. */
  readonly characters: ReadonlyMap<string, string> | null;
  /** The flags by {@link Flag.id}. */
  readonly flags: ReadonlyMap<string, { readonly key: string; readonly start: boolean }> | null;
}

/** A moment as read; what it names and the story no longer has is left out. */
export interface ReadMoment {
  /** The id of its document. */
  readonly id: string;
  /** Its title, or the name of its document for one without. */
  readonly title: string;
  /** The content as stored. */
  readonly content: PointJson;
  /** The slot it stands in, or `null`. */
  readonly slot: string | null;
  /** The threads it carries, in its own order. */
  readonly threads: readonly string[];
  /** The people in it, each once, in its own order. */
  readonly people: readonly Person[];
  /** The flags it sets, each once. */
  readonly sets: readonly Flag[];
  /** The flags it needs, each once. */
  readonly needs: readonly Flag[];
}

/** A person and where they are. */
export interface ReadPerson extends Person {
  /** The moments they are in, in order. */
  readonly moments: readonly string[];
  /** The document of their arc, or `null`. */
  readonly arc: string | null;
}

/** A flag and the moments that depend on it. */
export interface ReadFlag extends Flag {
  /** The moments that set it, in order. */
  readonly setBy: readonly string[];
  /** The moments that need it, in order. */
  readonly neededBy: readonly string[];
}

/** What the reading noticed. */
export type FindingCode =
  | "flag-not-set"
  | "flag-not-needed"
  | "flag-gone"
  | "point-loose"
  | "slot-gone"
  | "thread-gone"
  | "thread-one-point"
  | "person-without-arc"
  | "person-in-no-point"
  | "person-gone"
  | "arc-person-gone";

/** One thing the reading noticed. */
export interface Finding {
  /** What it is. */
  readonly code: FindingCode;
  /** The document it is in. */
  readonly document: string;
  /** The place in the document, as the server writes it; empty for the whole document. */
  readonly path: string;
  /** The flag it is about, for `flag-not-set` and `flag-not-needed`. */
  readonly flag?: Flag;
}

/** How far a slot is: answered, put off, or open. */
export type SlotProgress = "filled" | "later" | "open";

/** A story as read. */
export interface StoryReading {
  /** The moments, in the order of the story. */
  readonly moments: readonly ReadMoment[];
  /** The slots with the moments that stand in them. */
  readonly slots: readonly { readonly id: string; readonly progress: SlotProgress; readonly moments: readonly string[] }[];
  /** The threads with the moments that carry them. */
  readonly threads: readonly { readonly id: string; readonly name: string; readonly color: string; readonly moments: readonly string[] }[];
  /** The people: those of the moments as they first appear, then those only an arc names. */
  readonly people: readonly ReadPerson[];
  /** The flags, as the moments first name them. */
  readonly flags: readonly ReadFlag[];
  /** What is left open. */
  readonly findings: readonly Finding[];
}

/**
 * Reads a story. The same documents in another order give the same reading.
 *
 * @param story - the story, or `null` for none or a hidden one
 * @param points - its moments
 * @param arcs - the arcs of its characters
 * @param surroundings - what the other modules know
 * @returns the reading
 */
export function readStory(
  story: ReadDocument<StoryJson> | null,
  points: readonly ReadDocument<PointJson>[],
  arcs: readonly ReadDocument<ArcJson>[],
  surroundings: Surroundings,
): StoryReading {
  const slots = story?.content.slots ?? [];
  const threads = story?.content.threads ?? [];
  const moments = readMoments(points, slots.map((slot) => slot.id), new Set(threads.map((thread) => thread.id)), surroundings);
  const ordered = [...arcs].sort((a, b) => compareRanks(a.id, b.id));
  const people = readPeople(moments, ordered, surroundings);
  const flags = readFlags(moments);
  const reading = {
    moments,
    slots: slots.map((slot) => ({ id: slot.id, progress: progressOf(slot), moments: moments.filter((moment) => moment.slot === slot.id).map((moment) => moment.id) })),
    threads: threads.map(({ id, name, color }) => ({ id, name, color, moments: moments.filter((moment) => moment.threads.includes(id)).map((moment) => moment.id) })),
    people,
    flags,
  };
  return { ...reading, findings: findingsOf(story?.id ?? null, reading, ordered) };
}

/**
 * Tells how far a slot is.
 *
 * @param slot - the slot
 * @returns the progress; `open` for a state of a newer version
 */
function progressOf(slot: SlotJson): SlotProgress {
  const state = slotState(slot);
  return state === "filled" ? "filled" : state === "ask-later" ? "later" : "open";
}

/**
 * Reads the moments in the order of the story: by their slot, those without one last, then by rank and document.
 *
 * @param points - the moments
 * @param slots - the ids of the story's slots, in order
 * @param threads - the ids of its threads
 * @param surroundings - what the other modules know
 * @returns the moments
 */
function readMoments(points: readonly ReadDocument<PointJson>[], slots: readonly string[], threads: ReadonlySet<string>, surroundings: Surroundings): readonly ReadMoment[] {
  const place = new Map(slots.map((slot, index) => [slot, index]));
  const people = new Map<string, Person>();
  const flags = new Map<string, Flag>();
  const flagsOf = (point: PointJson, meaning: string): readonly Flag[] => {
    const ids = new Set(point.flags.filter((use) => use.meaning === meaning).map((use) => `${use.flag.world.document}#${use.flag.flag}`));
    return [...ids].map((id) => once(flags, id, () => {
      const known = surroundings.flags?.get(id);
      return { id, key: known?.key ?? "", start: known?.start ?? false, presence: presenceOf(surroundings.flags, id) };
    }));
  };
  return points
    .map((point) => ({ point, at: place.get(point.content.slotId) ?? Number.MAX_SAFE_INTEGER }))
    .sort((a, b) => a.at - b.at || compareRanks(a.point.content.rank, b.point.content.rank) || compareRanks(a.point.id, b.point.id))
    .map(({ point: { id, name, content } }) => ({
      id,
      title: content.title.trim() === "" ? name : content.title,
      content,
      slot: place.has(content.slotId) ? content.slotId : null,
      threads: content.threads.map((thread) => thread.id).filter((thread) => threads.has(thread)),
      people: [...new Set(content.people.map((person) => person.character.character.document))].map((person) => once(people, person, () => personOf(person, surroundings))),
      sets: flagsOf(content, "sets"),
      needs: flagsOf(content, "needs"),
    }));
}

/**
 * Returns what a map holds for a key, and makes it once when it holds nothing.
 *
 * @typeParam V - what the map holds
 * @param map - the map
 * @param key - the key
 * @param make - makes it
 * @returns the value
 */
function once<V>(map: Map<string, V>, key: string, make: () => V): V {
  const held = map.get(key) ?? make();
  map.set(key, held);
  return held;
}

/**
 * Tells whether something is there.
 *
 * @param known - what its module knows, or `null`
 * @param id - its id
 * @returns the presence
 */
function presenceOf(known: ReadonlyMap<string, unknown> | null, id: string): Presence {
  return known === null ? "unavailable" : known.has(id) ? "found" : "gone";
}

/**
 * Reads a person.
 *
 * @param id - the id of the character's document
 * @param surroundings - what the other modules know
 * @returns the person
 */
function personOf(id: string, surroundings: Surroundings): Person {
  return { id, name: surroundings.characters?.get(id) ?? "", presence: presenceOf(surroundings.characters, id) };
}

/**
 * Reads the people of the moments and the arcs.
 *
 * @param moments - the moments in order
 * @param arcs - the arcs by document id
 * @param surroundings - what the other modules know
 * @returns the people
 */
function readPeople(moments: readonly ReadMoment[], arcs: readonly ReadDocument<ArcJson>[], surroundings: Surroundings): readonly ReadPerson[] {
  const found = new Map<string, { readonly person: Person; readonly moments: string[] }>();
  for (const moment of moments) for (const person of moment.people) once(found, person.id, () => ({ person, moments: [] })).moments.push(moment.id);
  const own = new Map<string, string>();
  for (const arc of arcs) {
    const character = arc.content.character?.character.document;
    if (character === undefined) continue;
    once(own, character, () => arc.id);
    once(found, character, () => ({ person: personOf(character, surroundings), moments: [] }));
  }
  return [...found.values()].map(({ person, moments: named }) => ({ ...person, moments: named, arc: own.get(person.id) ?? null }));
}

/**
 * Reads the flags of the moments.
 *
 * @param moments - the moments in order
 * @returns the flags
 */
function readFlags(moments: readonly ReadMoment[]): readonly ReadFlag[] {
  const found = new Map<string, { readonly flag: Flag; readonly setBy: string[]; readonly neededBy: string[] }>();
  const entry = (flag: Flag) => once(found, flag.id, () => ({ flag, setBy: [], neededBy: [] }));
  for (const moment of moments) {
    for (const flag of moment.sets) entry(flag).setBy.push(moment.id);
    for (const flag of moment.needs) entry(flag).neededBy.push(moment.id);
  }
  return [...found.values()].map(({ flag, setBy, neededBy }) => ({ ...flag, setBy, neededBy }));
}

/**
 * Lists what is left open: moment by moment, then threads, people and arcs.
 *
 * @param story - the document of the story, or `null`
 * @param reading - what was read
 * @param arcs - the arcs by document id
 * @returns the findings
 */
function findingsOf(story: string | null, reading: Omit<StoryReading, "findings">, arcs: readonly ReadDocument<ArcJson>[]): readonly Finding[] {
  const { moments, threads, people, flags } = reading;
  const found: Finding[] = [];
  const neverSet = new Set(flags.filter((flag) => flag.presence === "found" && !flag.start && flag.setBy.length === 0).map((flag) => flag.id));
  const neverNeeded = new Set(flags.filter((flag) => flag.presence === "found" && flag.neededBy.length === 0).map((flag) => flag.id));
  for (const moment of moments) {
    const { id, content } = moment;
    const gone = new Set<string>();
    for (const [meaning, named, open, code] of [["needs", moment.needs, neverSet, "flag-not-set"], ["sets", moment.sets, neverNeeded, "flag-not-needed"]] as const) {
      for (const flag of named) {
        const path = `/flags/{${content.flags.find((use) => use.meaning === meaning && `${use.flag.world.document}#${use.flag.flag}` === flag.id)?.id ?? ""}}`;
        if (open.has(flag.id)) found.push({ code, document: id, path, flag });
        else if (flag.presence === "gone" && !gone.has(flag.id)) {
          gone.add(flag.id);
          found.push({ code: "flag-gone", document: id, path });
        }
      }
    }
    const goneThreads = content.threads.filter((thread) => !moment.threads.includes(thread.id));
    const goneSlot = moment.slot === null && content.slotId !== "";
    if (moment.slot === null && !goneSlot && content.threads.length === 0) found.push({ code: "point-loose", document: id, path: "" });
    // Without the story nobody can tell which of its parts are gone.
    if (story !== null && goneSlot) found.push({ code: "slot-gone", document: id, path: "/slotId" });
    if (story !== null) for (const thread of goneThreads) found.push({ code: "thread-gone", document: id, path: `/threads/{${thread.id}}` });
    for (const person of moment.people) if (person.presence === "gone") found.push({ code: "person-gone", document: id, path: personPath(moment, person) });
  }
  if (story !== null) for (const thread of threads) if (thread.moments.length === 1) found.push({ code: "thread-one-point", document: story, path: `/threads/{${thread.id}}` });
  const byId = new Map(moments.map((moment) => [moment.id, moment]));
  for (const person of people) {
    const first = byId.get(person.moments[0] ?? "");
    if (person.presence === "found" && person.arc === null && first !== undefined) found.push({ code: "person-without-arc", document: first.id, path: personPath(first, person) });
  }
  const byPerson = new Map(people.map((person) => [person.id, person]));
  for (const arc of arcs) {
    const person = byPerson.get(arc.content.character?.character.document ?? "");
    if (person?.presence === "gone") found.push({ code: "arc-person-gone", document: arc.id, path: "/character" });
    else if (person?.presence === "found" && person.moments.length === 0) found.push({ code: "person-in-no-point", document: arc.id, path: "/character" });
  }
  return found;
}

/**
 * Returns the place of a person in a moment.
 *
 * @param moment - the moment
 * @param person - the person
 * @returns the path of their first entry
 */
function personPath(moment: ReadMoment, person: Person): string {
  return `/people/{${moment.content.people.find((entry) => entry.character.character.document === person.id)?.id ?? ""}}`;
}
