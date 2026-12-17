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
 * Tests that the browser reads a story exactly as the server does, whatever the order its documents arrive in.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { goldenCases, randomStory, type StoryDocuments } from "../testing/stories.ts";

import { readStory, type StoryReading } from "./reading.ts";

/**
 * Writes a reading as the examples write it. The sentences of the findings are the server's own and not compared here.
 *
 * @param documents - what was read
 * @param reading - the reading
 * @returns the JSON
 */
function written({ story, arcs }: StoryDocuments, reading: StoryReading): unknown {
  const { moments, slots, threads, people, flags, findings } = reading;
  const inState = (state: string): number => moments.filter((moment) => moment.content.state === state).length;
  const inProgress = (progress: string): number => slots.filter((slot) => slot.progress === progress).length;
  return {
    points: moments.map((moment) => moment.id),
    notPlaced: moments.filter((moment) => moment.slot === null).map((moment) => moment.id),
    slots: slots.map(({ id, progress, moments: points }) => ({ id, progress, points })),
    threads: threads.map(({ id, moments: points }) => ({ id, points })),
    people: people.map(({ id, name, presence, moments: points, arc }) => ({ id, name, presence, points, arc })),
    flags: flags.map(({ id, key, presence, setBy, neededBy }) => ({ id, key, presence, setBy, neededBy })),
    counts: {
      points: moments.length, ideas: inState("idea"), drafted: inState("drafted"), agreed: inState("agreed"),
      planned: moments.filter((moment) => moment.content.serves.length > 0).length,
      slots: (story?.content.slots ?? []).length, filledSlots: inProgress("filled"), laterSlots: inProgress("later"), openSlots: inProgress("open"),
      threads: threads.length, people: people.length, arcs: arcs.length,
    },
    findings: findings.map(({ code, document, path }) => ({ code, document, path })),
  };
}

const cases = goldenCases();

test("every example is there", () => assert.ok(cases.length >= 11));

for (const example of cases) {
  test(`${example.name} reads as on the server, in any order`, () => {
    const expected = example.expected as { readonly findings: readonly { readonly code: string; readonly document: string; readonly path: string }[] };
    const wanted = { ...expected, findings: expected.findings.map(({ code, document, path }) => ({ code, document, path })) };
    for (const turned of [false, true]) {
      const documents = turned ? { ...example, points: [...example.points].reverse(), arcs: [...example.arcs].reverse() } : example;
      assert.deepEqual(written(example, readStory(documents.story, documents.points, documents.arcs, documents.surroundings)), wanted);
    }
  });
}

const SEEDS = seedRange(1, 400, 60);

test(`a random story reads the same in any order, and every moment is in it once, ${seedsTitle(SEEDS, 400)}`, () => {
  for (const seed of SEEDS) {
    const { story, points, arcs, surroundings } = randomStory(seed);
    const reading = readStory(story, points, arcs, surroundings);
    const at = seed % Math.max(1, points.length);
    assert.deepEqual(readStory(story, [...points.slice(at), ...points.slice(0, at)].reverse(), [...arcs].reverse(), surroundings), reading, `seed ${String(seed)}`);
    assert.deepEqual(reading.moments.map((moment) => moment.id).sort(), points.map((point) => point.id).sort(), `seed ${String(seed)}`);
  }
});
