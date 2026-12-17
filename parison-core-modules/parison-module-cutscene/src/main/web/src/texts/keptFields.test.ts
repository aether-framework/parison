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

/*
 * Tests of the typing kept for fields whose place went away: it is kept until the person lets it go, also over a
 * reload, and it is not kept where the person took the place away themselves.
 */

import assert from "node:assert/strict";
import { test } from "node:test";
import type { SceneContent } from "../scene/document.ts";
import type { TextBackup } from "./backup.ts";
import { KeptFields } from "./keptFields.ts";

/** A backup in memory, as the storage of one browser. */
class Memory implements TextBackup {
  /** What is kept, by name. */
  readonly items = new Map<string, string>();
  /** Whether writing fails, as with a full storage. */
  full = false;
  /** Whether a later page said it took the kept words over. */
  taken = false;
  /**
   * Returns what is kept.
   *
   * @returns the kept texts by name
   */
  readonly read = (): ReadonlyMap<string, string> => new Map(this.items);
  /** {@inheritDoc TextBackup.adopted} */
  readonly adopted = (): void => {
    this.taken = true;
  };
  /**
   * Keeps a text or lets it go.
   *
   * @param name - its name
   * @param kept - the text, or `null` to let it go
   */
  readonly write = (name: string, kept: string | null): void => {
    if (this.full) throw new Error("The storage is full.");
    if (kept === null) this.items.delete(name);
    else this.items.set(name, kept);
  };
}

/**
 * Makes the steps of a scene with notes.
 *
 * @param notes - the note of each step by its id
 * @returns the steps
 */
function steps(notes: Readonly<Record<string, string>>): SceneContent["steps"] {
  return Object.entries(notes).map(([id, note]) => ({ id, kind: "line", note })) as unknown as SceneContent["steps"];
}

test("a name whose field went away is kept over a reload until the person lets it go", () => {
  const memory = new Memory();
  const kept = new KeptFields(memory);
  let told = 0;
  kept.subscribe(() => (told += 1));
  kept.keepName("  Mira ");
  kept.keepName("Mira");
  assert.deepEqual(kept.read(), [{ key: "0", kind: "speaker", text: "Mira" }], "kept once, without the spaces");
  assert.equal(told, 1);
  assert.equal(kept.read(), kept.read(), "the same list until it changes");
  const again = new KeptFields(memory);
  assert.deepEqual(again.read().map(({ kind, text }) => [kind, text]), [["speaker", "Mira"]], "the next page has it");
  again.drop(again.read()[0]?.key ?? "");
  assert.deepEqual(again.read(), []);
  assert.ok(![...memory.items.values()].some((each) => each.includes("Mira")), "and it leaves the storage");
  kept.keepName("");
  assert.equal(told, 1, "an empty name is nothing to keep");
});

test("a note whose step somebody else deleted is kept, one the person deleted themselves is not", () => {
  const kept = new KeptFields(new Memory());
  kept.note("a", "Rain starts");
  kept.follow(steps({ a: "" }));
  assert.deepEqual(kept.read(), [], "the step is still there");
  kept.follow(steps({}));
  assert.deepEqual(kept.read().map(({ kind, text, id }) => [kind, text, id]), [["note", "Rain starts", "a"]]);
  kept.note("b", "Thunder");
  kept.edited(steps({}));
  kept.follow(steps({}));
  assert.equal(kept.read().length, 1, "deleting the step is the person's own choice");
  kept.note("c", "   ");
  kept.follow(steps({}));
  assert.equal(kept.read().length, 1, "blank typing is nothing to keep");
});

test("a kept note goes when its step comes back with it, as after an undo", () => {
  const kept = new KeptFields(new Memory());
  kept.note("a", "Rain starts");
  kept.follow(steps({}));
  kept.follow(steps({ a: "Rain" }));
  assert.equal(kept.read().length, 1, "another note is no reason to let it go");
  kept.follow(steps({ a: "Rain starts" }));
  assert.deepEqual(kept.read(), []);
});

test("lines kept by an earlier version of the page come back, and are taken over", () => {
  const memory = new Memory();
  memory.items.set("line/step.a.text", JSON.stringify({ text: "Hold the door" }));
  memory.items.set("field/0", JSON.stringify({ kind: "note", text: "Rain", id: "a" }));
  memory.items.set("field/1", "not json");
  memory.items.set("field/2", JSON.stringify({ kind: "speaker", text: " " }));
  const kept = new KeptFields(memory);
  assert.deepEqual(kept.read().map(({ kind, text }) => [kind, text]).toSorted(), [["line", "Hold the door"], ["note", "Rain"]]);
  assert.equal(memory.taken, true);
});

test("words an earlier version of the editor could not send come back to be copied, and are taken over", () => {
  const older = new Memory();
  older.items.set("step.a.text", JSON.stringify({ text: "Mine", shown: "", sent: [] }));
  older.items.set("step.b.text", JSON.stringify({ text: "Stored", shown: "Stored", sent: [] }));
  older.items.set("step.c.text", JSON.stringify({ text: "Newer", shown: "Old", sent: ["Newer"], later: [{ text: "Newest", shown: "Old", sent: [] }] }));
  older.items.set("step.d.text", "not json");
  const memory = new Memory();
  const kept = new KeptFields(memory, older);
  assert.deepEqual(kept.read().map(({ kind, text }) => [kind, text]).toSorted(), [["line", "Mine"], ["line", "Newer"], ["line", "Newest"]]);
  assert.equal(older.taken, true);
  assert.deepEqual([...older.items.keys()], ["step.d.text"], "what was read is taken over; what cannot be read stays");
  const again = new KeptFields(memory, older);
  assert.equal(again.read().length, 3, "the next page has them from the storage of this one");
});

test("words an earlier version kept stay where they are while the storage takes nothing", () => {
  const older = new Memory();
  older.items.set("step.a.text", JSON.stringify({ text: "Mine", shown: "", sent: [] }));
  const memory = new Memory();
  memory.full = true;
  const kept = new KeptFields(memory, older);
  assert.deepEqual(kept.read().map(({ text }) => text), ["Mine"]);
  assert.equal(older.taken, false);
  assert.equal(older.items.size, 1);
});

test("a full storage keeps the typing on the page, and it is written once there is room", () => {
  const memory = new Memory();
  const kept = new KeptFields(memory);
  memory.full = true;
  kept.keepName("Mira");
  assert.deepEqual(kept.read().map(({ text }) => text), ["Mira"], "still shown");
  memory.full = false;
  kept.keepName("Ada");
  assert.deepEqual([...memory.items.values()].map((each) => JSON.parse(each).text).toSorted(), ["Ada", "Mira"]);
});
