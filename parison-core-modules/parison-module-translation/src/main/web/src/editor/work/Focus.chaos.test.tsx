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
 * Chaos tests of the Work view's text field: the text a person writes in focus meets everything around it.
 *
 * @remarks
 * A seeded generator interleaves what the person does (pick a string, type, retype the whole text, compose with an
 * input method, confirm with Ctrl+Enter, Escape, arrow keys, Alt+arrows, Tab, leave the field, switch to the grid and
 * back, decide a conflict) with what another person saves meanwhile (the same text, another field, the string
 * removed, the strings reordered) and with the store's saving. After every step a model of what the person wrote is
 * compared with the field, the document and the server:
 *
 * - the field shows the text of the string in focus, the person's where they wrote one, never another string's;
 * - a text the person wrote is in the document or held by an open conflict until the person decides otherwise;
 * - a text another person saved under an unsaved or unfinished one is never written over without a decision.
 *
 * A further batch adds what a network does: another person's save the store has not read yet (so the person's next
 * save is answered with 409), a save that is stored while its answer is lost, a save that fails, and a save whose
 * answer comes late, around typing and composing.
 *
 * A failure names its seed, the step and the shortest sequence that still fails. The steps and the runner are in
 * `Focus.chaos.test-support.tsx`; the other sequences' seeds run in `Focus.*-1.chaos.test.tsx` and
 * `Focus.*-2.chaos.test.tsx`, so the test workers run them side by side.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, fireEvent } from "@testing-library/react";

import { DOCUMENT_TIMING, patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { chaos } from "../../chaos.test-support.ts";
import { conflictsOf, field, generateHard, id, renderWork, run, serverTable, textIn, theySave } from "./Focus.chaos.test-support.tsx";

/** The seeds of the sequences: 8001 to 8060 in the long run, the first 5 of them in the gate. */
const SEEDS = seedRange(8001, 60, 5);

afterEach(() => {
  cleanup();
});

describe("a text written in the Work view", () => {
  test(`survives them with unread saves, and saves that fail, lose their answer or get it late: ${seedsTitle(SEEDS, 60)}`, { timeout: patience(90_000) }, async () => {
    await chaos(SEEDS, (rng) => generateHard(rng), run);
  });

});

describe("the failure classes, one by one", () => {
  test("a text another person saves while an input method composes is not written over when the composition ends", async () => {
    const failure = await run([
      { op: "select", row: 2 },
      { op: "composeStart", text: "composed" },
      { op: "theirsSame", row: 2, text: "Theirs" },
      { op: "composeEnd" },
    ]);
    expect(failure).toBeNull();
  });

  test("the string is removed while an input method composes in it: the composed text waits in a conflict, and a notice says so", async () => {
    const view = await renderWork();
    await view.user.click(view.container.querySelector<HTMLElement>(`[data-entry="${id(1)}"]`) as HTMLElement);
    const target = field(view) as HTMLElement;
    fireEvent.compositionStart(target);
    fireEvent.change(target, { target: { value: "Start1にほん" } });
    await theySave(view, (table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== id(1)) }));
    expect(view.host.toasts.map((toast) => toast.message)).toEqual([
      "“key.1” was removed while you were typing. Your “Start1にほん” is kept as a conflict: decide at the top of the document whether “key.1” comes back with it.",
    ]);
    const conflict = view.document.handle.conflicts[0];
    expect(conflict?.theirs).toBeUndefined();
    act(() => conflict?.keepMine());
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(textIn(serverTable(view), 1)).toBe("Start1にほん");
  });

  test("a composition that changes nothing, ended after another person saved, writes nothing and opens no conflict", async () => {
    const view = await renderWork();
    await view.user.click(view.container.querySelector<HTMLElement>(`[data-entry="${id(1)}"]`) as HTMLElement);
    const target = field(view) as HTMLElement;
    fireEvent.compositionStart(target);
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(1) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    fireEvent.compositionEnd(target, { target: { value: "Start1" } });
    expect(view.document.handle.conflicts).toEqual([]);
    expect(field(view)?.value).toBe("Theirs");
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(textIn(serverTable(view), 1)).toBe("Theirs");
  });

  test("typing exactly the other person's text during a conflict is not eaten", async () => {
    const failure = await run([
      { op: "select", row: 2 },
      { op: "type", text: "Mine" },
      { op: "theirsSame", row: 2, text: "Theirs" },
      { op: "retype", text: null },
      { op: "type", text: "x" },
      { op: "retype", text: null },
    ]);
    expect(failure).toBeNull();
  });

  test("arrow keys, Tab and Escape in a conflicted field decide nothing and keep the text", async () => {
    const failure = await run([
      { op: "select", row: 2 },
      { op: "type", text: "Mine" },
      { op: "theirsSame", row: 2, text: "Theirs" },
      { op: "key", key: "ArrowUp" },
      { op: "key", key: "ArrowDown" },
      { op: "key", key: "Tab" },
      { op: "escape" },
      { op: "leave" },
    ]);
    expect(failure).toBeNull();
    const view = await renderWork();
    await view.user.click(view.container.querySelector<HTMLElement>(`[data-entry="${id(2)}"]`) as HTMLElement);
    fireEvent.change(field(view) as HTMLElement, { target: { value: "Mine" } });
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    for (const key of ["ArrowUp", "ArrowDown", "Tab", "Escape"]) {
      fireEvent.keyDown(field(view) as HTMLElement, { key });
    }
    expect(conflictsOf(view, 2)).toHaveLength(1);
    expect(textIn(serverTable(view), 2)).toBe("Theirs");
  });

  test("the string in focus is removed by another person while its text is unsaved: the text is not dropped without a word", async () => {
    const failure = await run([
      { op: "select", row: 2 },
      { op: "type", text: "Mine" },
      { op: "theirsDelete", row: 2 },
    ]);
    expect(failure).toBeNull();
  });

  test("confirming a text that is confirmed already writes nothing: the string another person removes meanwhile stays removed, and nothing of the person's is lost", async () => {
    const failure = await run([
      { op: "confirm" },
      { op: "advance" },
      { op: "type", text: "m6" },
      { op: "answerLate" },
      { op: "remount" },
      { op: "theirsDelete", row: null },
      { op: "confirm" },
    ]);
    expect(failure).toBeNull();
  });

  test("the strings are reordered by another person while one is being written: the field stays with its string", async () => {
    const failure = await run([
      { op: "select", row: 3 },
      { op: "type", text: "Mine" },
      { op: "theirsReorder" },
      { op: "type", text: "More" },
      { op: "advance" },
    ]);
    expect(failure).toBeNull();
  });
});
