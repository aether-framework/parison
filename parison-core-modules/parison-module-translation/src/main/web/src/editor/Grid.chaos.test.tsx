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
 * Chaos tests of the grid's cell editor: a text being typed in a cell meets everything that can happen around it.
 *
 * @remarks
 * A seeded generator interleaves what the person does (open a cell, type, Enter, Escape, Tab, arrow keys, leave the
 * field, switch to the Work view and back, decide a conflict elsewhere, use a notice's action) with what another
 * person saves meanwhile (the same text, another text, the string removed, the strings reordered) and with the
 * store's saving. After every step a model of what the person typed and committed is compared with the screen, the
 * document and the server:
 *
 * - a text being typed is still in its field, or was committed, or was ended where the person can see it;
 * - a field the person has not typed in shows what is stored, also when another person saves under it;
 * - only Enter and Escape decide between the person's text and another person's; Tab and leaving keep both;
 * - the field never shows another string's text, however the rows move;
 * - a committed text is in the document or held by an open conflict until the person decides otherwise;
 * - a text another person saved under an unsaved one is never written over without a decision.
 *
 * A second batch adds what a network and an input method do: another person's save the store has not read yet (so
 * the person's next save is answered with 409), a save that is stored while its answer is lost, a save that fails,
 * a save whose answer comes late, and compositions of an input method around all of it.
 *
 * A failure names its seed, the step and the shortest sequence that still fails. The steps and the runner are in
 * `Grid.chaos.test-support.tsx`; the other sequences' seeds run in `Grid.*-1.chaos.test.tsx` and
 * `Grid.*-2.chaos.test.tsx`, so the test workers run them side by side.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, fireEvent } from "@testing-library/react";

import { DOCUMENT_TIMING, patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";

import { chaos } from "../chaos.test-support.ts";
import { cell, conflictsOf, editorField, generateHard, id, renderGrid, run, serverTable, textIn, theySave } from "./Grid.chaos.test-support.tsx";

/** The seeds of the sequences: 7001 to 7060 in the long run, the first 5 of them in the gate. */
const SEEDS = seedRange(7001, 60, 5);

afterEach(() => {
  cleanup();
});

describe("a text typed into a cell of the grid", () => {
  test(`survives them with an input method composing, unread saves, and saves that fail, lose their answer or get it late: ${seedsTitle(SEEDS, 60)}`, { timeout: patience(60_000) }, async () => {
    await chaos(SEEDS, (rng) => generateHard(rng), run);
  });
});

describe("the failure classes, one by one", () => {
  test("the string is removed by another person while its cell is being typed in: the typed text is not dropped without a word", async () => {
    const failure = await run([
      { op: "open", row: 2 },
      { op: "type", text: "typed" },
      { op: "theirsDelete", row: 2 },
    ]);
    expect(failure).toBeNull();
  });

  test("switching to the Work view while a cell is being typed in keeps or stores the typed text, or says what happened to it", async () => {
    const failure = await run([
      { op: "open", row: 2 },
      { op: "type", text: "typed" },
      { op: "remount" },
    ]);
    expect(failure).toBeNull();
  });

  test("the rows are reordered by another person while a cell is being typed in: the field stays with its string", async () => {
    const failure = await run([
      { op: "open", row: 3 },
      { op: "type", text: "typed" },
      { op: "theirsReorder" },
      { op: "enter" },
      { op: "advance" },
    ]);
    expect(failure).toBeNull();
  });

  test("leaving a cell nobody typed in after another person saved it offers no text of the person to keep", async () => {
    const view = await renderGrid();
    await view.user.click(cell(view, 1, "text:de") as HTMLElement);
    await view.user.keyboard("{Enter}");
    expect(editorField(view)?.value).toBe("Start1");
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(1) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    await view.user.click(cell(view, 2, "text:en") as HTMLElement);
    expect(textIn(view.content(), 1)).toBe("Theirs");
    expect(
      view.host.toasts.map((toast) => toast.message),
      "the person typed nothing, so nothing of theirs was left unstored",
    ).toEqual([]);
  });

  test("a cell nobody typed in goes on from what another person saved: no note, and Enter and Tab write nothing over it", async () => {
    for (const key of ["Enter", "Tab"] as const) {
      const view = await renderGrid();
      await view.user.click(cell(view, 1, "text:de") as HTMLElement);
      await view.user.keyboard("{Enter}");
      await theySave(view, (table) => ({
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(1) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
      }));
      expect(editorField(view)?.value).toBe("Theirs");
      expect(view.queryByText(/meanwhile/)).toBeNull();
      fireEvent.keyDown(editorField(view) as HTMLElement, { key });
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      });
      expect(textIn(serverTable(view), 1)).toBe("Theirs");
      expect(view.document.handle.conflicts).toEqual([]);
      expect(view.host.toasts).toEqual([]);
      cleanup();
    }
  });

  test("Tab and leaving a cell whose text changed under the typing keep the typed text as a conflict and decide nothing", async () => {
    for (const how of ["Tab", "leave"] as const) {
      const view = await renderGrid();
      await view.user.click(cell(view, 1, "text:de") as HTMLElement);
      await view.user.keyboard("{Enter}");
      fireEvent.change(editorField(view) as HTMLElement, { target: { value: "Mine" } });
      await theySave(view, (table) => ({
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(1) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
      }));
      expect(view.getByText("Changed to “Theirs” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
      if (how === "Tab") {
        fireEvent.keyDown(editorField(view) as HTMLElement, { key: "Tab" });
      } else {
        await view.user.click(cell(view, 2, "text:en") as HTMLElement);
      }
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      });
      expect(editorField(view)).toBeNull();
      expect(textIn(serverTable(view), 1)).toBe("Theirs");
      expect(conflictsOf(view, 1).map((conflict) => conflict.mine)).toEqual(["Mine"]);
      // The cell offers the person's text again, with the same two keys.
      await view.user.click(cell(view, 1, "text:de") as HTMLElement);
      await view.user.keyboard("{Enter}");
      expect(editorField(view)?.value).toBe("Mine");
      fireEvent.keyDown(editorField(view) as HTMLElement, { key: "Enter" });
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      });
      expect(textIn(serverTable(view), 1)).toBe("Mine");
      cleanup();
    }
  });

  test("the string is removed while its cell is being typed in: the text waits in a conflict that brings the string back, and a notice says so", async () => {
    const view = await renderGrid();
    await view.user.click(cell(view, 2, "text:de") as HTMLElement);
    await view.user.keyboard("{Enter}");
    fireEvent.change(editorField(view) as HTMLElement, { target: { value: "typed" } });
    await theySave(view, (table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== id(2)) }));
    expect(editorField(view)).toBeNull();
    expect(view.host.toasts.map((toast) => toast.message)).toEqual([
      "“key.2” was removed while you were typing. Your “typed” is kept as a conflict: decide at the top of the document whether “key.2” comes back with it.",
    ]);
    const conflict = view.document.handle.conflicts[0];
    expect(conflict?.theirs).toBeUndefined();
    act(() => conflict?.keepMine());
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(textIn(serverTable(view), 2)).toBe("typed");
    expect(serverTable(view).entries.find((entry) => entry.id === id(2))?.key).toBe("key.2");
  });

  test("an input method's Enter never ends the edit, and a save by another person during the composition is not written over by Tab", async () => {
    const view = await renderGrid();
    await view.user.click(cell(view, 1, "text:de") as HTMLElement);
    await view.user.keyboard("{Enter}");
    const field = editorField(view) as HTMLElement;
    fireEvent.compositionStart(field);
    fireEvent.change(field, { target: { value: "Start1にほん" } });
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(1) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    fireEvent.keyDown(field, { key: "Enter", isComposing: true });
    expect(editorField(view)?.value).toBe("Start1にほん");
    fireEvent.compositionEnd(field);
    expect(editorField(view)?.value).toBe("Start1にほん");
    fireEvent.keyDown(editorField(view) as HTMLElement, { key: "Tab" });
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(textIn(serverTable(view), 1)).toBe("Theirs");
    expect(conflictsOf(view, 1).map((conflict) => conflict.mine)).toEqual(["Start1にほん"]);
  });

  test("arrow keys in a conflicted cell decide nothing", async () => {
    const view = await renderGrid();
    const target = cell(view, 2, "text:de");
    expect(target).not.toBeNull();
    await view.user.click(target as HTMLElement);
    await view.user.keyboard("Mine{Enter}");
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(conflictsOf(view, 2)).toHaveLength(1);
    await view.user.click(cell(view, 2, "text:de") as HTMLElement);
    await view.user.keyboard("{Enter}");
    const field = editorField(view);
    expect(field?.value).toBe("Mine");
    for (const key of ["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"]) {
      fireEvent.keyDown(field as HTMLElement, { key });
    }
    expect(conflictsOf(view, 2), "the choice is still open").toHaveLength(1);
    expect(textIn(serverTable(view), 2)).toBe("Theirs");
    expect(editorField(view)?.value).toBe("Mine");
  });

  test("Tab out of a conflicted cell decides nothing: the note offers Enter and Escape only", async () => {
    const view = await renderGrid();
    await view.user.click(cell(view, 2, "text:de") as HTMLElement);
    await view.user.keyboard("Mine{Enter}");
    await theySave(view, (table) => ({
      ...table,
      entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
    }));
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    await view.user.click(cell(view, 2, "text:de") as HTMLElement);
    await view.user.keyboard("{Enter}");
    expect(view.getByText("Changed to “Theirs” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
    fireEvent.keyDown(editorField(view) as HTMLElement, { key: "Tab" });
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    expect(textIn(serverTable(view), 2), "the other person's text is not written over by moving on").toBe("Theirs");
    expect(conflictsOf(view, 2), "the choice is still open").toHaveLength(1);
  });

  test("Enter and Escape in a conflicted cell do what the note says", async () => {
    for (const key of ["Enter", "Escape"] as const) {
      const view = await renderGrid();
      await view.user.click(cell(view, 2, "text:de") as HTMLElement);
      await view.user.keyboard("Mine{Enter}");
      await theySave(view, (table) => ({
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Theirs" } } } : entry)),
      }));
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      });
      await view.user.click(cell(view, 2, "text:de") as HTMLElement);
      await view.user.keyboard("{Enter}");
      expect(view.getByText("Changed to “Theirs” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
      fireEvent.keyDown(editorField(view) as HTMLElement, { key });
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
      });
      expect(textIn(serverTable(view), 2)).toBe(key === "Enter" ? "Mine" : "Theirs");
      expect(conflictsOf(view, 2)).toEqual([]);
      cleanup();
    }
  });
});
