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
 * Tests that every place of the module's documents has a name people understand.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { SHAPES } from "../catalog.ts";
import { EMPTY_ARC } from "../model/arcs.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { addThread, answerSlot, chooseShape, EMPTY_STORY } from "../model/story.ts";

import { arcPlace, pointPlace, storyPlace } from "./documents.ts";

const DE = { language: "de" } as Parameters<typeof storyPlace>[2];

test("an answer is named by its question, wherever it is stored", () => {
  assert.match(storyPlace(["setting"], EMPTY_STORY, DE), /^Wo spielt dein Spiel/u);
  assert.match(storyPlace(["answers", "lead"], EMPTY_STORY, DE), /^Um wen geht es/u);
  assert.match(storyPlace(["ending"], EMPTY_STORY, DE), /^Wie soll dein Spiel ausgehen/u);
});

test("a slot and a thread are named by name, also inside", () => {
  const [spine] = SHAPES;
  assert.ok(spine);
  const story = answerSlot(addThread(chooseShape(EMPTY_STORY, spine, () => "s1"), { id: "t1", name: "Der Schlüssel", color: "", question: "" }), "s1", "x");

  assert.equal(storyPlace(["slots", { id: "s1" }, "answer"], { ...story, slots: story.slots.slice(0, 1) }, DE), "Abschnitt „Bevor es losgeht“");
  assert.equal(storyPlace(["threads", { id: "t1" }, "question"], story, DE), "Strang „Der Schlüssel“");
  assert.equal(storyPlace(["threads", { id: "gone" }], story, DE), "Stränge");
});

test("a note is named by how it begins", () => {
  const point = { ...EMPTY_POINT, notes: [{ id: "n1", text: "Wer hat den Schlüssel zum großen Tor?" }, { id: "n2", text: " " }] };

  assert.equal(pointPlace(["notes", { id: "n1" }, "text"], point, DE), "Notiz „Wer hat den Schlüssel zu…“");
  assert.equal(pointPlace(["notes", { id: "n2" }, "text"], point, DE), "Notizen");
  assert.equal(pointPlace(["summary"], point, DE), "Was passiert");
});

test("no place shows its stored name", () => {
  for (const key of Object.keys(EMPTY_POINT)) assert.notEqual(pointPlace([key], EMPTY_POINT, DE), "Teil einer neueren Version", key);
  for (const key of [...Object.keys(EMPTY_ARC), "character"]) assert.notEqual(arcPlace([key], EMPTY_ARC, DE), "Teil einer neueren Version", key);
  assert.equal(storyPlace(["tone"], EMPTY_STORY, DE), "Teil einer neueren Version");
});
