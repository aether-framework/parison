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
 * Tests of the undo history: joining typed runs, the limit, and undo and redo around others' changes.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { UNDO_LIMIT, UndoHistory, type UndoStep } from "./undo.ts";

describe("UndoHistory", () => {
  test("undoes and redoes a change", () => {
    const history = new UndoHistory(800);
    history.record({ a: 1 }, { a: 2 }, "Edit", null, 0);
    const undone = history.undo({ a: 2 });
    assert.deepEqual(undone, { content: { a: 1 }, skipped: [], merged: false });
    assert.equal(history.canRedo, true);
    assert.deepEqual(history.redo({ a: 1 }), { content: { a: 2 }, skipped: [], merged: false });
    assert.equal(history.canUndo, true);
    assert.equal(history.canRedo, false);
  });

  test("names the change an undo or a redo would act on, and null where there is none or it has no label", () => {
    const history = new UndoHistory(800);
    assert.equal(history.undoLabel, null);
    history.record({ a: 1 }, { a: 2 }, "Paint stroke", null, 0);
    history.record({ a: 2 }, { a: 3 }, null, null, 1);
    assert.equal(history.undoLabel, null);
    history.undo({ a: 3 });
    assert.equal(history.undoLabel, "Paint stroke");
    assert.equal(history.redoLabel, null);
    history.undo({ a: 2 });
    assert.equal(history.undoLabel, null);
    assert.equal(history.redoLabel, "Paint stroke");
  });

  test("an undo never puts half of a point back that another person moved meanwhile", () => {
    const moved = { at: { x: 8, y: 5 }, note: "" };
    const others = { at: { x: 8, y: 9 }, note: "" };
    const history = new UndoHistory(800, undefined, (path) => path.at(-1) === "at");
    history.record({ at: { x: 5, y: 5 }, note: "" }, moved, null, null, 0);
    assert.deepEqual((history.undo(others)?.content ?? others), others);
    const plain = new UndoHistory(800);
    plain.record({ at: { x: 5, y: 5 }, note: "" }, moved, null, null, 0);
    assert.deepEqual(plain.undo(others)?.content, { at: { x: 5, y: 9 }, note: "" }, "a plain object merges by property");
  });

  test("returns null with nothing to undo or redo", () => {
    const history = new UndoHistory(800);
    assert.equal(history.undo({}), null);
    assert.equal(history.redo({}), null);
  });

  test("joins changes with the same key within the pause, and no others", () => {
    const history = new UndoHistory(800);
    history.record({ t: "" }, { t: "a" }, "Type", "title", 0);
    history.record({ t: "a" }, { t: "ab" }, "Type", "title", 800);
    history.record({ t: "ab" }, { t: "abc" }, "Type", "title", 1_601);
    assert.deepEqual(history.undo({ t: "abc" })?.content, { t: "ab" });
    assert.deepEqual(history.undo({ t: "ab" })?.content, { t: "" });
    assert.equal(history.canUndo, false);
  });

  test("ends a run on another key, a change without a key and an explicit end", () => {
    const history = new UndoHistory(800);
    history.record(0, 1, null, "a", 0);
    history.record(1, 2, null, "b", 1);
    history.record(2, 3, null, null, 2);
    history.record(3, 4, null, "a", 3);
    history.endRun();
    history.record(4, 5, null, "a", 4);
    let count = 0;
    let content: unknown = 5;
    while (history.canUndo) {
      content = history.undo(content)?.content;
      count++;
    }
    assert.equal(count, 5);
    assert.equal(content, 0);
  });

  test("keeps at most the limit, dropping the oldest", () => {
    const history = new UndoHistory(800);
    for (let index = 0; index < UNDO_LIMIT + 5; index++) {
      history.record({ n: index }, { n: index + 1 }, null, null, index);
    }
    let content: unknown = { n: UNDO_LIMIT + 5 };
    let count = 0;
    while (history.canUndo) {
      content = history.undo(content)?.content;
      count++;
    }
    assert.equal(count, UNDO_LIMIT);
    assert.deepEqual(content, { n: 5 });
  });

  test("keeps others' changes and skips a place someone else changed since", () => {
    const history = new UndoHistory(800);
    history.record({ a: 1, b: 1 }, { a: 2, b: 2 }, "Edit", null, 0);
    // Ada changed b afterwards, and c.
    const outcome = history.undo({ a: 2, b: 5, c: 1 });
    // The result combines the undo with Ada's changes, so the store checks it like a merge.
    assert.deepEqual(outcome, { content: { a: 1, b: 5, c: 1 }, skipped: [["b"]], merged: true });
  });

  test("rewrites the redo entry with what the undo did, so a skipped place stays skipped", () => {
    const history = new UndoHistory(800);
    history.record({ a: 1, b: 1 }, { a: 2, b: 2 }, "Edit", null, 0);
    const undone = history.undo({ a: 2, b: 5 });
    assert.deepEqual(undone?.content, { a: 1, b: 5 });
    const redone = history.redo({ a: 1, b: 5 });
    assert.deepEqual(redone, { content: { a: 2, b: 5 }, skipped: [], merged: false });
  });

  test("rewrites the undo entry after a redo the same way", () => {
    const history = new UndoHistory(800);
    history.record({ a: 1 }, { a: 2 }, null, null, 0);
    history.undo({ a: 2 });
    history.redo({ a: 1, b: 7 });
    assert.deepEqual(history.undo({ a: 2, b: 7 }), { content: { a: 1, b: 7 }, skipped: [], merged: false });
  });

  test("does not bring back an element someone removed", () => {
    const history = new UndoHistory(800);
    const before = { entries: [{ id: "x", key: "a" }] };
    const after = { entries: [{ id: "x", key: "b" }] };
    history.record(before, after, null, null, 0);
    const outcome = history.undo({ entries: [] });
    assert.deepEqual(outcome, { content: { entries: [] }, skipped: [["entries", { id: "x" }]], merged: false });
  });

  test("drops every entry on clear and clears redo on a new change", () => {
    const history = new UndoHistory(800);
    history.record(0, 1, null, null, 0);
    history.undo(1);
    history.record(0, 2, null, null, 1);
    assert.equal(history.canRedo, false);
    history.clear();
    assert.equal(history.canUndo, false);
  });

  describe("steps the content does not hold", () => {
    /**
     * Makes a text kept outside the content, and the step that replaced its value.
     *
     * @param from - the text before the step
     * @param to - the text the step wrote
     * @returns the text's holder and the step
     */
    function written(from: string, to: string): { readonly text: { value: string }; readonly step: UndoStep } {
      const text = { value: to };
      const swap = (expected: string, next: string): boolean => {
        if (text.value !== expected) {
          return false;
        }
        text.value = next;
        return true;
      };
      return { text, step: { label: "Write line", undo: () => swap(to, from), redo: () => swap(from, to) } };
    }

    test("stand in one order with the changes of the content", () => {
      const history = new UndoHistory(800);
      const { text, step } = written("", "Who wrote this?");
      history.record({ a: 1 }, { a: 2 }, "First", null, 0);
      history.recordStep(step);
      history.record({ a: 2 }, { a: 3 }, "Last", null, 1);
      assert.deepEqual(history.undo({ a: 3 })?.content, { a: 2 });
      assert.equal(text.value, "Who wrote this?");
      assert.equal(history.undoLabel, "Write line");
      const content = { a: 2 };
      const outcome = history.undo(content);
      assert.deepEqual(outcome, { content, skipped: [], merged: false, step: "done" });
      assert.equal(outcome?.content, content, "the content is the same object, so nothing is saved");
      assert.equal(text.value, "");
      assert.equal(history.redoLabel, "Write line");
      assert.deepEqual(history.undo(content)?.content, { a: 1 });
      assert.equal(history.canUndo, false);
      history.redo({ a: 1 });
      assert.equal(history.redo(content)?.step, "done");
      assert.equal(text.value, "Who wrote this?");
      assert.deepEqual(history.redo(content)?.content, { a: 3 });
      assert.equal(history.canRedo, false);
    });

    test("leave alone what someone else changed since, say so, and leave nothing to redo", () => {
      const history = new UndoHistory(800);
      const { text, step } = written("", "mine");
      history.recordStep(step);
      text.value = "Ada's";
      assert.equal(history.undo({})?.step, "leftAlone");
      assert.equal(text.value, "Ada's");
      assert.equal(history.canUndo, false);
      assert.equal(history.canRedo, false);
      history.recordStep(step);
      text.value = "mine";
      history.undo({});
      text.value = "Ada's";
      assert.equal(history.redo({})?.step, "leftAlone");
      assert.equal(text.value, "Ada's");
      assert.equal(history.canUndo, false);
    });

    test("clear what was undone and end a run of typing", () => {
      const history = new UndoHistory(800);
      history.record(0, 1, null, null, 0);
      history.undo(1);
      history.recordStep(written("", "a").step);
      assert.equal(history.canRedo, false);
      history.record(0, 1, null, "title", 1);
      history.recordStep(written("", "b").step);
      history.record(1, 2, null, "title", 2);
      assert.deepEqual(history.undo(2)?.content, 1);
      assert.equal(history.undo(1)?.step, "done");
      assert.deepEqual(history.undo(1)?.content, 0);
    });

    test("count toward the limit", () => {
      const history = new UndoHistory(800);
      history.record(0, 1, "Oldest", null, 0);
      for (let index = 0; index < UNDO_LIMIT; index++) {
        history.recordStep(written("", "a").step);
      }
      let count = 0;
      while (history.undo(1) !== null) {
        count++;
      }
      assert.equal(count, UNDO_LIMIT);
    });

    test("show no change of the content in a preview and are not run by it", () => {
      const history = new UndoHistory(800);
      const { text, step } = written("", "a");
      const content = { a: 1 };
      history.recordStep(step);
      assert.deepEqual(history.previewUndo(content), { from: content, to: content, content });
      assert.equal(text.value, "a");
      history.undo(content);
      assert.deepEqual(history.previewRedo(content), { from: content, to: content, content });
      assert.equal(text.value, "");
    });

    test("stay in the history when they throw", () => {
      const history = new UndoHistory(800);
      let broken = true;
      const run = (): boolean => {
        if (broken) {
          throw new Error("no storage");
        }
        return true;
      };
      history.recordStep({ label: "Write line", undo: run, redo: run });
      assert.throws(() => history.undo({}), /no storage/);
      assert.equal(history.undoLabel, "Write line");
      assert.equal(history.canRedo, false);
      broken = false;
      assert.equal(history.undo({})?.step, "done");
      broken = true;
      assert.throws(() => history.redo({}), /no storage/);
      assert.equal(history.redoLabel, "Write line");
    });

    test("may change the content while they run, and may not record a step", () => {
      const history = new UndoHistory(800);
      history.recordStep({
        label: "Write line",
        undo: () => {
          history.record(0, 1, "Own change", null, 1);
          return true;
        },
        redo: () => true,
      });
      assert.equal(history.undo(0)?.step, "done");
      assert.equal(history.undoLabel, "Own change");
      assert.equal(history.redoLabel, "Write line");
      history.clear();
      history.recordStep({
        label: "Wrong",
        undo: () => {
          history.recordStep(written("", "a").step);
          return true;
        },
        redo: () => true,
      });
      assert.throws(() => history.undo(0), /must change the value without recording it/);
      assert.equal(history.undoLabel, "Wrong");
    });
  });
});
