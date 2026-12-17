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
 * Tests that the UI reads the same catalog as the server, complete in every language.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { ENDINGS, QUESTIONS, SHAPES, shapeOf, suggestedShape, textIn } from "./catalog.ts";

test("every question, ending and shape is there in English, German and Japanese", () => {
  const texts = [
    ...QUESTIONS.flatMap((question) => [question.question, question.hint, question.example]),
    ...ENDINGS.map((ending) => ending.label),
    ...SHAPES.flatMap((shape) => [shape.name, shape.fits, shape.exampleGame, ...shape.slots.flatMap((slot) => [slot.label, slot.question, slot.example])]),
  ];

  assert.equal(QUESTIONS.length, 6);
  assert.equal(SHAPES.length, 4);
  for (const text of texts) for (const language of ["en", "de", "ja"]) assert.notEqual((text[language] ?? "").trim(), "", JSON.stringify(text));
});

test("the first question is the one about a place, and one question asks for an ending", () => {
  assert.equal(QUESTIONS[0]?.id, "setting");
  assert.deepEqual(QUESTIONS.filter((question) => question.kind === "ending").map((question) => question.id), ["ending"]);
});

test("every ending suggests a shape, also one a newer version wrote", () => {
  for (const ending of ENDINGS) assert.equal(suggestedShape(ending.id)?.id, ending.shape);
  assert.equal(suggestedShape("bittersweet"), suggestedShape(""));
});

test("a language without a text falls back to English, and an unknown shape is none", () => {
  assert.equal(textIn({ en: "Gate", de: "Tor" }, "de"), "Tor");
  assert.equal(textIn({ en: "Gate", de: "Tor" }, "fr"), "Gate");
  assert.equal(shapeOf("five-acts"), null);
});
