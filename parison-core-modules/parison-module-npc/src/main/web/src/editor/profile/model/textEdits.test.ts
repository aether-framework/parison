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
 * Tests the text store one rule at a time: a refused write keeps the typed text, Esc ends only its own edit, writes of a
 * field go out one at a time, and a text in the trash is brought back before a refusal reaches the person.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import { TextEdits } from "./textEdits.ts";
import type { TextActions, WriteInput, WrittenText } from "./textEdits.ts";

/** A pending answer of the fake actions. */
interface Pending {
  /** The input. */
  readonly input: WriteInput;
  /** Settles it as written. */
  readonly ok: () => void;
  /** Settles it as refused. */
  readonly no: (reason: string, status?: number) => void;
}

/** Fake actions that answer only when told to. */
class Fake implements TextActions {
  /** The writes not answered yet, oldest first. */
  readonly writes: Pending[] = [];
  /** How many texts each restore marks. */
  restoreAnswer = 0;
  /** How often texts were restored. */
  restores = 0;

  /**
   * Records a write.
   *
   * @param input - the input
   * @returns the answer, once given
   */
  write(input: WriteInput): Promise<WrittenText> {
    return new Promise((resolve, reject) => {
      this.writes.push({
        input,
        ok: () => resolve({ key: "k", text: input.text, linked: false }),
        no: (reason, status) => reject(Object.assign(new Error(reason), { status })),
      });
    });
  }

  /**
   * Restores the texts.
   *
   * @returns how many were marked
   */
  restoreTexts(): Promise<{ readonly texts: number }> {
    this.restores += 1;
    return Promise.resolve({ texts: this.restoreAnswer });
  }
}

/**
 * Lets settled promises run their continuations.
 */
async function drain(): Promise<void> {
  for (let round = 0; round < 4; round += 1) await new Promise<void>((resolve) => setImmediate(resolve));
}

test("a refused write keeps the typed text as the field's value, with the reason", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  assert.deepEqual(fake.writes[0]?.input, { character: "c", slot: "name", text: "Mira", base: "Bert" });
  fake.writes.shift()?.no('Someone else changed the text. Your text: "Mira"');
  await drain();
  assert.equal(edits.shown("c", "name"), "Mira");
  assert.match(edits.field("c", "name").refusal ?? "", /Someone else/);
  edits.stored("c", "name", "Tom");
  assert.equal(edits.shown("c", "name"), "Mira", "a newer stored text never replaces a kept draft");
});

test("a text someone else stores while the person types is never written over, whatever they type next", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "description", "Old");
  edits.begin("c", "description");
  edits.type("c", "description", "A baker");
  edits.stored("c", "description", "Tom's long text");
  edits.commit("c", "description");
  assert.equal(fake.writes[0]?.input.base, "Old");
  fake.writes.shift()?.no("Someone else changed the text.");
  await drain();
  // Typing on is not the person's word about the other text; only "Try again" is.
  edits.type("c", "description", "A baker by the sea");
  edits.commit("c", "description");
  assert.equal(fake.writes[0]?.input.base, "Old");
  fake.writes.shift()?.no("Someone else changed the text.");
  await drain();
  edits.retry("c", "description");
  assert.equal(fake.writes[0]?.input.base, "Tom's long text");
});

test("a first text someone else stores while the person types is never written over either", () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "description", null);
  edits.type("c", "description", "A baker");
  edits.stored("c", "description", "Tom's text");
  edits.commit("c", "description");
  assert.equal(fake.writes[0]?.input.base, "");
});

test("a draft keeps the text it was typed over across a reload", () => {
  const backup = new MemoryBackup();
  const before = new TextEdits(new Fake(), backup);
  before.stored("c", "name", "Old");
  before.type("c", "name", "Mira");
  before.stored("c", "name", "Tom's name");
  const fake = new Fake();
  new TextEdits(null, backup).connect(fake);
  assert.equal(fake.writes[0]?.input.base, "Old");
});

test("retry writes the kept text over the text stored now, and a success clears it", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("refused");
  await drain();
  edits.stored("c", "name", "Tom");
  edits.retry("c", "name");
  assert.equal(fake.writes[0]?.input.base, "Tom");
  fake.writes.shift()?.ok();
  await drain();
  assert.deepEqual(edits.field("c", "name").draft, null);
  assert.equal(edits.shown("c", "name"), "Mira");
});

test("discard drops a kept text, so the field shows the stored text", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("refused");
  await drain();
  edits.discard("c", "name");
  assert.equal(edits.shown("c", "name"), "Bert");
  assert.equal(edits.field("c", "name").refusal, null);
});

test("Esc ends only the edit it is pressed in", () => {
  const edits = new TextEdits(new Fake());
  edits.stored("c", "name", "Bert");
  edits.stored("c", "description", "Baker");
  edits.type("c", "description", "Baker of the town");
  edits.type("c", "name", "Mi");
  edits.cancel("c", "name");
  assert.equal(edits.shown("c", "name"), "Bert");
  assert.equal(edits.field("c", "name").editing, false);
  assert.equal(edits.shown("c", "description"), "Baker of the town", "the other field keeps its edit");
  assert.equal(edits.field("c", "description").editing, true);
  edits.type("d", "name", "Other");
  edits.cancel("c", "description");
  assert.equal(edits.shown("d", "name"), "Other", "another character keeps its edit");
});

test("Esc brings back a kept refused text, not the stored one", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("refused");
  await drain();
  edits.type("c", "name", "Mirabel");
  edits.cancel("c", "name");
  assert.equal(edits.shown("c", "name"), "Mira");
  assert.equal(fake.writes.length, 0, "Esc does not resend a refused text");
});

test("a field writes one text at a time and sends the newest after the first answer", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.type("c", "name", "Mi");
  edits.commit("c", "name");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  assert.equal(fake.writes.length, 1);
  assert.equal(fake.writes[0]?.input.base, "", "the field showed no text, and the write says so");
  fake.writes.shift()?.ok();
  await drain();
  assert.equal(fake.writes.length, 1);
  assert.deepEqual(fake.writes[0]?.input, { character: "c", slot: "name", text: "Mira", base: "Mi" });
  fake.writes.shift()?.ok();
  await drain();
  assert.equal(edits.field("c", "name").draft, null);
  assert.equal(edits.shown("c", "name"), "Mira");
});

test("a refusal first brings the texts back from the trash and writes once more", async () => {
  const fake = new Fake();
  fake.restoreAnswer = 2;
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("The text is in the trash.");
  await drain();
  assert.equal(fake.restores, 1);
  assert.equal(fake.writes.length, 1, "written once more");
  fake.writes.shift()?.no("The text is in the trash.");
  await drain();
  assert.equal(fake.restores, 1, "brought back only once per text");
  assert.equal(edits.shown("c", "name"), "Mira");
  assert.match(edits.field("c", "name").refusal ?? "", /trash/);
});

test("typing while a write is on its way keeps the newer text", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  edits.type("c", "name", "Mirabel");
  fake.writes.shift()?.ok();
  await drain();
  assert.equal(edits.shown("c", "name"), "Mirabel");
  assert.equal(edits.field("c", "name").stored, "Mira");
});

test("a store without actions keeps the text and says why", () => {
  const edits = new TextEdits();
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  assert.equal(edits.shown("c", "name"), "Mira");
  assert.notEqual(edits.field("c", "name").refusal, null);
});

test("looking at a refused text without changing it does not send it again", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("refused");
  await drain();
  edits.begin("c", "name");
  edits.commit("c", "name");
  assert.equal(fake.writes.length, 0);
  edits.type("c", "name", "Mira B");
  edits.commit("c", "name");
  assert.equal(fake.writes[0]?.input.text, "Mira B", "a changed text goes out");
});

/**
 * A backup in memory, as local storage is across a reload.
 */
class MemoryBackup {
  /** The kept text. */
  value: string | null = null;

  /**
   * Reads the kept text.
   *
   * @returns the text, or `null`
   */
  read(): string | null {
    return this.value;
  }

  /**
   * Keeps a text.
   *
   * @param value - the text, or `null`
   */
  write(value: string | null): void {
    this.value = value;
  }
}

test("a text typed and left in the field comes back after a reload and is written over the text it was typed on", async () => {
  const backup = new MemoryBackup();
  const before = new TextEdits(new Fake(), backup);
  before.stored("c", "description", "Old");
  before.begin("c", "description");
  before.type("c", "description", "A baker");
  // The page reloads at once: nothing reached the server.
  const fake = new Fake();
  const after = new TextEdits(null, backup);
  assert.equal(after.shown("c", "description"), "A baker");
  assert.equal(after.hasDrafts("c"), true);
  // Someone else changed the text meanwhile; the restored write still carries the text it was typed over.
  after.stored("c", "description", "Changed by Tom");
  after.connect(fake);
  assert.deepEqual(fake.writes[0]?.input, { character: "c", slot: "description", text: "A baker", base: "Old" });
  fake.writes.shift()?.ok();
  await drain();
  assert.equal(after.hasDrafts("c"), false);
  assert.equal(backup.value, null, "a written text is no longer kept");
});

test("a broken or foreign backup brings nothing back", () => {
  const backup = new MemoryBackup();
  for (const raw of ["{", "[]", "null", '{"c/age":{"text":"x"}}', '{"c/name":{"text":3}}']) {
    backup.value = raw;
    assert.equal(new TextEdits(null, backup).hasDrafts("c"), false, raw);
  }
});

test("a text refused because the session ran out goes out again when the person is back, and only such a text", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.stored("c", "name", "Bert");
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  edits.type("d", "name", "Tom");
  edits.commit("d", "name");
  fake.writes.shift()?.no("Signed out", 401);
  fake.writes.shift()?.no("Someone else changed the text.", 409);
  await drain();
  assert.equal(edits.shown("c", "name"), "Mira");
  assert.equal(fake.writes.length, 0, "nothing is sent while the person is away");
  edits.comeBack();
  assert.deepEqual(fake.writes.map((write) => write.input), [{ character: "c", slot: "name", text: "Mira", base: "Bert" }]);
  fake.writes.shift()?.ok();
  await drain();
  assert.equal(edits.hasDrafts("c"), false);
  edits.comeBack();
  assert.equal(fake.writes.length, 0);
});

test("a text the session refused while it was edited again goes out with the end of that edit", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  fake.writes.shift()?.no("Signed out", 401);
  await drain();
  edits.begin("c", "name");
  edits.comeBack();
  assert.equal(fake.writes.length, 0);
  edits.commit("c", "name");
  assert.equal(fake.writes[0]?.input.text, "Mira");
});

test("a refusal of the session that arrives after the person is back sends the text once more", async () => {
  const fake = new Fake();
  const edits = new TextEdits(fake);
  edits.type("c", "name", "Mira");
  edits.commit("c", "name");
  edits.comeBack();
  fake.writes.shift()?.no("Signed out", 401);
  await drain();
  assert.equal(fake.writes.length, 1);
  fake.writes.shift()?.no("Signed out", 401);
  await drain();
  assert.equal(fake.writes.length, 0, "a second refusal waits for the person");
});

/**
 * A small seeded random source.
 *
 * @param seed - the seed
 * @returns the next number in [0, 1)
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

const MODEL_SEEDS = process.env["PARISON_SEEDS"] === "all" ? Array.from({ length: 200 }, (_, index) => index + 1) : [1, 7, 23, 42, 99];

for (const seed of MODEL_SEEDS) {
  test(`seed ${seed}: every typed text is either on the server or comes back after a reload`, async () => {
    const random = mulberry32(seed);
    const backup = new MemoryBackup();
    let server: string | null = null;
    // The newest text the person typed and the server does not hold yet.
    let typed: string | null = null;
    let fake = new Fake();
    let edits = new TextEdits(fake, backup);
    edits.stored("c", "name", server);
    for (let step = 0; step < 40; step += 1) {
      const pick = random();
      if (pick < 0.4) {
        if (!edits.field("c", "name").editing) edits.begin("c", "name");
        typed = `t${step}`;
        edits.type("c", "name", typed);
      } else if (pick < 0.55) {
        if (edits.field("c", "name").editing) edits.commit("c", "name");
      } else if (pick < 0.8) {
        const pending = fake.writes.shift();
        if (pending !== undefined) {
          server = pending.input.text;
          pending.ok();
          await drain();
          if (typed === server && !edits.field("c", "name").editing && edits.field("c", "name").draft === null) typed = null;
        }
      } else {
        // A reload: writes on their way are lost with the page unless they were answered.
        fake = new Fake();
        edits = new TextEdits(null, backup);
        if (typed !== null) assert.equal(edits.shown("c", "name"), typed, `step ${step}: the typed text came back`);
        edits.stored("c", "name", server);
        edits.connect(fake);
        if (typed === server) typed = null;
      }
      if (typed !== null) assert.equal(edits.shown("c", "name"), typed, `step ${step}: the typed text is shown`);
    }
  });
}
