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
 * Tests that the texts of a scene say what Translation's handle says, lose no first words that come before it, and
 * hand copies over with the row their translations come from.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { OwnedNewText, OwnedRowRef, OwnedTexts, OwnedTextView } from "@parison-api/core.translation";

import { pageBackup } from "./backup.ts";
import { HandleTexts } from "./handleTexts.ts";
import { answerTextOf, textOf } from "./sceneTexts.ts";

/** A handle over texts held here. */
class FakeHandle implements OwnedTexts {
  /** The texts by slot; `null` before they are read. */
  views: Map<string, OwnedTextView> | null = null;

  /** The rows by slot. */
  readonly rows = new Map<string, OwnedRowRef>();

  /** What was begun. */
  readonly begun: OwnedNewText[] = [];

  /** How often a retry was asked for. */
  retries = 0;

  /** Who listens. */
  readonly listeners = new Set<() => void>();

  readonly read = (slot: string): OwnedTextView | null => (this.views === null ? null : (this.views.get(slot) ?? { text: "", stage: "stored", other: null, refusal: null }));

  readonly rowOf = (slot: string): OwnedRowRef | null => this.rows.get(slot) ?? null;

  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  readonly begin = (texts: readonly OwnedNewText[]): void => void this.begun.push(...texts);

  readonly retry = (): void => void (this.retries += 1);

  /**
   * Sets texts and tells the listeners.
   *
   * @param views - the texts by slot
   */
  set(views: Readonly<Record<string, OwnedTextView>>): void {
    this.views = new Map(Object.entries(views));
    for (const listener of this.listeners) listener();
  }
}

/**
 * Makes a view.
 *
 * @param text - the text
 * @param stage - where it stands
 * @param more - the other text or the refusal
 * @returns the view
 */
function view(text: string, stage: OwnedTextView["stage"] = "stored", more: Partial<OwnedTextView> = {}): OwnedTextView {
  return { text, stage, other: null, refusal: null, ...more };
}

const LINE = textOf("a");
const ANSWER = answerTextOf("q", "yes");

test("a text says where it stands, the same object until it changes", () => {
  const texts = new HandleTexts((name) => `label of ${name}`);
  assert.deepEqual(texts.read(LINE), { state: "loading" });
  const handle = new FakeHandle();
  texts.connect(handle);
  assert.deepEqual(texts.read(LINE), { state: "loading" }, "rows not read yet are no empty text");
  assert.equal(texts.known(LINE), false);
  const stored = view("Hello");
  handle.set({ [LINE]: stored, "step.b.text": view("Hi", "waiting"), "step.c.text": view("Oh", "failed", { refusal: "No." }), [ANSWER]: view("Yes", "asked", { other: "Yeah" }) });
  assert.deepEqual(texts.read(LINE), { state: "stored", text: "Hello" });
  assert.equal(texts.read(LINE), texts.read(LINE));
  assert.deepEqual(texts.read("step.b.text"), { state: "sending", text: "Hi" });
  assert.deepEqual(texts.read("step.c.text"), { state: "waiting", text: "Oh", why: "failed", said: "No." });
  assert.deepEqual(texts.read(ANSWER), { state: "waiting", text: "Yes", why: "changed", said: "", theirs: "Yeah" });
  assert.deepEqual(texts.read("step.d.text"), { state: "empty" });
  assert.equal(texts.known("step.d.text"), true);
});

test("first words that come before the handle are shown, and handed over once it is there", () => {
  const texts = new HandleTexts((name) => `label of ${name}`);
  let told = 0;
  texts.subscribe(() => (told += 1));
  texts.begin(LINE, "Hello");
  assert.deepEqual(texts.read(LINE), { state: "sending", text: "Hello" });
  assert.equal(texts.read(LINE), texts.read(LINE), "a view that reads twice sees the same object");
  assert.deepEqual(texts.clip(LINE), { text: "Hello" });
  const handle = new FakeHandle();
  texts.connect(handle);
  assert.deepEqual(handle.begun, [{ slot: LINE, text: "Hello", place: ["steps", { id: "a" }], label: `label of ${LINE}`, copyOf: null }]);
  assert.ok(told >= 2);
});

/**
 * Makes a storage in memory with the methods of the browser's.
 *
 * @returns the storage and its items
 */
function storage(): { readonly items: Map<string, string>; readonly storage: Storage } {
  const items = new Map<string, string>();
  return {
    items,
    storage: {
      get length() {
        return items.size;
      },
      key: (index: number) => [...items.keys()][index] ?? null,
      getItem: (key: string) => items.get(key) ?? null,
      setItem: (key: string, value: string) => void items.set(key, value),
      removeItem: (key: string) => void items.delete(key),
      clear: () => items.clear(),
    },
  };
}

test("first words that wait for the handle outlive the page, and a later page hands them over", () => {
  const { items, storage: kept } = storage();
  const first = new HandleTexts((name) => `label of ${name}`, pageBackup(kept, "early:", "1"));
  first.begin(LINE, "Hello");
  assert.equal(first.waiting(), true);
  assert.equal(items.size, 1);
  // The page closes before Translation came; a later one shows the words, and copies them, before it comes too.
  const second = new HandleTexts((name) => `label of ${name}`, pageBackup(kept, "early:", "2"));
  assert.deepEqual(second.read(LINE), { state: "sending", text: "Hello" });
  assert.deepEqual(second.clip(LINE), { text: "Hello" });
  assert.deepEqual([...items.keys()], [`early:2/${LINE}`]);
  const handle = new FakeHandle();
  second.connect(handle);
  assert.deepEqual(handle.begun.map(({ slot, text }) => ({ slot, text })), [{ slot: LINE, text: "Hello" }]);
  assert.equal(second.waiting(), false);
  assert.equal(items.size, 0, "the handle keeps them now");
});

test("first words stay on the page where the browser keeps nothing", () => {
  const { storage: kept } = storage();
  const full = { ...pageBackup(kept, "early:", "1"), write: () => { throw new Error("The storage is full"); } };
  const texts = new HandleTexts((name) => name, full);
  texts.begin(LINE, "Hello");
  assert.deepEqual(texts.read(LINE), { state: "sending", text: "Hello" });
  assert.equal(texts.waiting(), true);
});

test("a copy brings the row its translations come from, and an answer is placed in its choice", () => {
  const texts = new HandleTexts(() => "Line");
  const handle = new FakeHandle();
  texts.connect(handle);
  handle.set({ [LINE]: view("Hello") });
  handle.rows.set(LINE, { table: "t1", entry: "e1" });
  assert.deepEqual(texts.clip(LINE), { text: "Hello", row: { table: { document: "t1" }, entry: "e1" } });
  assert.equal(texts.clip("step.d.text"), null, "no words, nothing to copy");
  texts.copy([{ to: ANSWER, text: { text: "Hello", row: { table: { document: "t1" }, entry: "e1" } } }]);
  assert.deepEqual(handle.begun.at(-1), { slot: ANSWER, text: "Hello", place: ["steps", { id: "q" }, "step", "data", "answers", { id: "yes" }], label: "Line", copyOf: { table: "t1", entry: "e1" } });
  texts.retry();
  assert.equal(handle.retries, 1);
});

test("gathering waits for the rows, and gives up where Translation is missing", async () => {
  const texts = new HandleTexts(() => "Line");
  const handle = new FakeHandle();
  texts.connect(handle);
  const gathered = texts.gather([LINE]);
  handle.set({ [LINE]: view("Hello") });
  assert.equal(await gathered, true);
  const other = new HandleTexts(() => "Line");
  const missing = other.gather([LINE]);
  other.setAbsent(true);
  assert.equal(await missing, false);
  assert.deepEqual(other.read(LINE), { state: "elsewhere" });
});

test("a handle that goes away is no longer listened to", () => {
  const texts = new HandleTexts(() => "Line");
  const handle = new FakeHandle();
  texts.connect(handle);
  texts.connect(null);
  assert.equal(handle.listeners.size, 0);
  assert.deepEqual(texts.read(LINE), { state: "loading" });
});
