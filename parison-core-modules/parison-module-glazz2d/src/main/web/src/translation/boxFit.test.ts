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
 * Tests of reading the dialog box check's problems: both problem kinds are read with their language, text and
 * numbers, a message of another shape is never guessed at, and the path names the text it belongs to.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { fitProblemsFor, readFitProblem, textOfPath } from "./boxFit.ts";

test("an overflow message is read with its language, text and numbers", () => {
  assert.deepEqual(
    readFitProblem({ code: "glazz2d-text-overflow", message: "de: Mira's description needs 5 lines, the box holds 3", path: "values.description" }),
    { kind: "overflow", language: "de", text: "description", needed: 5, holds: 3 },
  );
});

test("a missing glyph message is read with the glyphs", () => {
  assert.deepEqual(
    readFitProblem({ code: "glazz2d-glyph-missing", message: "ja: the font has no glyph for 猫 犬 in Mira's name", path: "/values/name" }),
    { kind: "glyph", language: "ja", text: "name", glyphs: "猫 犬" },
  );
});

test("messages of another shape and other codes are not guessed at", () => {
  assert.equal(readFitProblem({ code: "glazz2d-text-overflow", message: "too long", path: "values.name" }), null);
  assert.equal(readFitProblem({ code: "glazz2d-font-unreadable", message: "de: x", path: "" }), null);
  assert.equal(readFitProblem({ code: "other", message: "de: Mira's name needs 2 lines, the box holds 1", path: "" }), null);
  assert.equal(readFitProblem({ code: "glazz2d-text-overflow", message: "<script>: Mira's name needs 2 lines, the box holds 1", path: "" }), null);
});

test("the path names the text, or nothing", () => {
  assert.equal(textOfPath("values.name"), "name");
  assert.equal(textOfPath("/values/description"), "description");
  assert.equal(textOfPath("/lines/2"), null);
  assert.equal(textOfPath(""), null);
});

test("an entry's problems are those of its text, the working language first", () => {
  const problems = [
    { code: "glazz2d-text-overflow", message: "en: M's name needs 2 lines, the box holds 1", path: "values.name" },
    { code: "glazz2d-text-overflow", message: "de: M's name needs 3 lines, the box holds 1", path: "values.name" },
    { code: "glazz2d-text-overflow", message: "de: M's description needs 3 lines, the box holds 1", path: "values.description" },
  ];
  const found = fitProblemsFor(problems, "name", "de");
  assert.deepEqual(found.map((problem) => problem.language), ["de", "en"]);
});
