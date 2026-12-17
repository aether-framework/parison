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
 * Stories for tests: the examples the server's reading is held to as well, and a random one for a seed.
 *
 * @packageDocumentation
 */

import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";

import type { ArcJson, PointJson, StoryJson } from "../api.ts";
import type { ReadDocument, Surroundings } from "../graph/reading.ts";
import { EMPTY_ARC } from "../model/arcs.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";

import { choicesOf } from "./random.ts";

/** The documents a reading is made of. */
export interface StoryDocuments {
  /** The story, or `null`. */
  readonly story: ReadDocument<StoryJson> | null;
  /** The moments. */
  readonly points: readonly ReadDocument<PointJson>[];
  /** The arcs. */
  readonly arcs: readonly ReadDocument<ArcJson>[];
  /** What the other modules know. */
  readonly surroundings: Surroundings;
}

/** An example of the server's tests. */
export interface GoldenCase extends StoryDocuments {
  /** The name of its file. */
  readonly name: string;
  /** What the server reads, as it writes it. */
  readonly expected: unknown;
}

/** The folder of the examples. */
const CASES = path.join(import.meta.dirname, "../../../../test/resources/story/graph-cases");

/**
 * Reads the examples.
 *
 * @returns one for each file
 */
export function goldenCases(): readonly GoldenCase[] {
  return readdirSync(CASES).filter((file) => file.endsWith(".json")).map((file) => {
    const raw = JSON.parse(readFileSync(path.join(CASES, file), "utf8")) as Omit<StoryDocuments, "surroundings"> & { readonly expected: unknown; readonly surroundings: { readonly characters: Record<string, string> | null; readonly flags: Record<string, { key: string; start: boolean }> | null } };
    const { characters, flags } = raw.surroundings;
    return {
      name: file,
      story: raw.story,
      points: raw.points,
      arcs: raw.arcs,
      expected: raw.expected,
      surroundings: { characters: characters === null ? null : new Map(Object.entries(characters)), flags: flags === null ? null : new Map(Object.entries(flags)) },
    };
  });
}

/**
 * Makes a random story: threads that cross, people who come and go, flags set and needed, and references to what is
 * gone.
 *
 * @param seed - the seed
 * @returns its documents
 */
export function randomStory(seed: number): StoryDocuments {
  const { below, chance, pick } = choicesOf(seed);
  const some = (count: number, limit: number): readonly number[] => [...new Set(Array.from({ length: below(limit + 1) }, () => below(count)))];
  const threads = Array.from({ length: below(5) }, (_, index) => ({ id: `t${String(index)}`, name: chance(0.8) ? `Thread ${String(index)}` : "", color: pick(["coral", "", "unknown"]), question: "" }));
  const slots = Array.from({ length: below(5) }, (_, index) => ({ id: `s${String(index)}`, shapeSlot: pick(["hook", "unknown"]), answer: "", state: "open" as const }));
  const points = Array.from({ length: below(24) }, (_, index): ReadDocument<PointJson> => ({
    id: `p${String(index)}`,
    name: `Moment ${String(index)}`,
    content: {
      ...EMPTY_POINT,
      title: chance(0.9) ? `Something happens ${String(index)}` : "",
      slotId: chance(0.2) ? "" : `s${String(below(6))}`,
      rank: pick(["a", "b", "c", "V"]),
      threads: some(6, 3).map((thread) => ({ id: `t${String(thread)}` })),
      people: some(6, 3).map((person, at) => ({ id: `e${String(at)}`, character: { character: { document: `c${String(person)}` } } })),
      flags: some(5, 3).map((flag, at) => ({ id: `u${String(at)}`, flag: { world: { document: "world" }, flag: `f${String(flag)}` }, meaning: pick(["sets", "needs"] as const) })),
    },
  }));
  const arcs = some(7, 3).map((person, index) => ({ id: `a${String(index)}`, name: `Arc ${String(index)}`, content: { ...EMPTY_ARC, ...(chance(0.8) ? { character: { character: { document: `c${String(person)}` } } } : {}) } }));
  return {
    story: chance(0.9) ? { id: "story", name: "Story", content: { ...EMPTY_STORY, threads, slots } } : null,
    points,
    arcs,
    surroundings: {
      characters: chance(0.9) ? new Map([0, 1, 2, 3, 4].map((person) => [`c${String(person)}`, `Person ${String(person)}`])) : null,
      flags: chance(0.9) ? new Map([0, 1, 2, 3].map((flag) => [`world#f${String(flag)}`, { key: `flag_${String(flag)}`, start: flag === 3 }])) : null,
    },
  };
}
