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
 * Which problems the look section shows: the checks' problems of this character at its look and portraits, never
 * another document's, another place's, a part's or a mere hint.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { lookProblems } from "./problems.ts";
import type { LookProblemSource } from "./problems.ts";

/**
 * A problem as the listing gives it, reduced to what the section reads.
 *
 * @param path - where in the document
 * @param severity - how bad it is
 * @param documentId - the document it is in
 * @param part - the part of the document, or `null`
 * @returns the problem
 */
function problem(path: string, severity: "error" | "warning" | "info" = "error", documentId = "c-1", part: string | null = null): LookProblemSource {
  return { documentId, part, path, severity, message: `${severity} at ${path}` };
}

test("a rig that does not fit the game's frame shows as a problem at the look", () => {
  const shown = lookProblems([problem("/values/appearance/look/layered/rig")], "c-1");
  assert.deepEqual(shown, [{ severity: "problem", text: "error at /values/appearance/look/layered/rig" }]);
});

test("warnings at the look and portraits show as notices, in the listing's order", () => {
  const shown = lookProblems([problem("/values/portraits/happy", "warning"), problem("/values/appearance", "warning")], "c-1");
  assert.deepEqual(shown.map((each) => each.severity), ["notice", "notice"]);
  assert.deepEqual(shown.map((each) => each.text), ["warning at /values/portraits/happy", "warning at /values/appearance"]);
});

test("hints, other places, other documents and parts stay out", () => {
  const shown = lookProblems(
    [
      problem("/values/appearance/look", "info"),
      problem("/values/appearanceNote"),
      problem("/values/schedule"),
      problem("/values/appearance", "error", "c-2"),
      problem("/values/appearance", "error", "c-1", "variant"),
    ],
    "c-1",
  );
  assert.deepEqual(shown, []);
});
