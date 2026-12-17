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
 * Tests reading who is built on a character that was not moved to the trash.
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { heldSentences, holdersOf } from "./held.ts";

/** Nobody uses it. */
const NOBODY = { keeps: [], loses: [], locked: [], others: false };

test("names each visible one once, by what becomes of it, and says whether there are others", () => {
  const mira = { document: { name: "Mira" }, outcome: "KEEPS" };
  const failure = Object.assign(new Error("in use"), {
    type: "urn:parison:problem:document-in-use",
    body: {
      documents: [
        { holders: [mira, { document: { name: "Harbor" }, outcome: "LOSES" }], others: false },
        { holders: [mira, { document: { name: "Tom" }, outcome: "LOCKED" }], others: true },
      ],
    },
  });
  assert.deepEqual(holdersOf(failure), { keeps: ["Mira"], loses: ["Harbor"], locked: ["Tom"], others: true });
});

test("promises that everything stays only for the ones it stays for", () => {
  assert.deepEqual(heldSentences({ ...NOBODY, keeps: ["Mira"], loses: ["Harbor"] }), [
    { key: "trashHeld", names: ["Mira", "Harbor"] },
    { key: "trashTree", names: [] },
    { key: "trashKeeps", names: ["Mira"] },
    { key: "trashLoses", names: ["Harbor"] },
  ]);
  assert.deepEqual(heldSentences({ ...NOBODY, loses: ["Harbor"] }), [
    { key: "trashHeld", names: ["Harbor"] },
    { key: "trashTree", names: [] },
    { key: "trashLoses", names: ["Harbor"] },
  ]);
});

test("does not send anyone to the project tree who would be refused there too", () => {
  assert.deepEqual(heldSentences({ ...NOBODY, keeps: ["Mira"], locked: ["Tom"] }), [
    { key: "trashHeld", names: ["Tom", "Mira"] },
    { key: "trashLocked", names: ["Tom"] },
  ]);
  assert.deepEqual(heldSentences({ ...NOBODY, keeps: ["Mira"], locked: ["Tom"], others: true }), [
    { key: "trashHeld", names: ["Tom", "Mira"] },
    { key: "trashHidden", names: [] },
  ]);
  assert.deepEqual(heldSentences({ ...NOBODY, others: true }), [{ key: "trashHidden", names: [] }]);
});

test("leaves every other failure alone", () => {
  assert.equal(holdersOf(new Error("offline")), null);
  assert.equal(holdersOf(undefined), null);
  assert.equal(holdersOf(Object.assign(new Error("in use"), { type: "urn:parison:problem:document-in-use", body: undefined })), null);
});
