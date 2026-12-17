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
 * The steps, generator and runner of the chaos tests of the grid's cell editor, where a text being typed in a cell
 * meets everything that can happen around it. The seeds run in several files, so the test workers run them side by
 * side.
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
 * A failure names its seed, the step and the shortest sequence that still fails.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent } from "@testing-library/react";

import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";

import type { ChaosFailure, Random } from "../chaos.test-support.ts";
import definition, { tableEditor } from "../index.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";

/** How many strings the table starts with. */
const ROWS = 5;

/** How many steps one seed runs. */
const STEPS = 28;

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
export function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/**
 * Returns the table every run starts from: five strings, some with a German text.
 *
 * @returns the table
 */
function startTable(): TranslationTable {
  return {
    sourceLocale: "en",
    locales: ["en", "de"],
    entries: Array.from({ length: ROWS }, (_, index): TranslationEntry => ({
      id: id(index + 1),
      key: `key.${String(index + 1)}`,
      texts: index % 2 === 0 ? { en: { text: `Source ${String(index + 1)}` }, de: { text: `Start${String(index + 1)}` } } : { en: { text: `Source ${String(index + 1)}` } },
    })),
  };
}

/**
 * One step of a run.
 *
 * @remarks
 * `row` is the number of a string, 1 to {@link ROWS}; a step on a string that is gone, or that needs an open field
 * where none is, does nothing.
 */
export type Op =
  | { readonly op: "open"; readonly row: number }
  | { readonly op: "type"; readonly text: string }
  | { readonly op: "enter" }
  | { readonly op: "escape" }
  | { readonly op: "tab" }
  | { readonly op: "arrow"; readonly key: "ArrowUp" | "ArrowDown" | "ArrowLeft" | "ArrowRight" }
  | { readonly op: "leave" }
  | { readonly op: "remount" }
  | { readonly op: "theirsSame"; readonly row: number; readonly text: string }
  | { readonly op: "theirsOther"; readonly row: number; readonly text: string }
  | { readonly op: "theirsDelete"; readonly row: number }
  | { readonly op: "theirsReorder" }
  | { readonly op: "advance" }
  | { readonly op: "keepMine" }
  | { readonly op: "takeTheirs" }
  | { readonly op: "noticeAction" }
  | { readonly op: "composeStart"; readonly text: string }
  | { readonly op: "composeEnd" }
  | { readonly op: "theirsUnread"; readonly row: number; readonly text: string }
  | { readonly op: "saveFails" }
  | { readonly op: "answerLost" }
  | { readonly op: "answerLate" }
  | { readonly op: "answerArrives" };

/**
 * Generates the steps of a seed.
 *
 * @remarks
 * Other people's saves aim at the string whose cell was opened last more often than at any other, since that is
 * where a text being typed meets them.
 *
 * @param rng - the generator
 * @param without - the kinds of steps to leave out, to look past a failure class that is already known
 * @returns the steps
 */
export function generate(rng: Random, without: readonly Op["op"][] = []): Op[] {
  const ops: Op[] = [];
  let serial = 0;
  let last = 1;
  while (ops.length < STEPS) {
    const roll = rng.below(30);
    const any = 1 + rng.below(ROWS);
    const row = rng.below(5) < 3 ? last : any;
    serial++;
    let op: Op;
    if (roll < 5) {
      op = { op: "open", row: any };
      last = any;
    } else if (roll < 11) {
      op = { op: "type", text: `m${String(serial)}` };
    } else if (roll < 13) {
      op = { op: "enter" };
    } else if (roll < 14) {
      op = { op: "escape" };
    } else if (roll < 15) {
      op = { op: "tab" };
    } else if (roll < 16) {
      op = { op: "arrow", key: rng.pick(["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"] as const) };
    } else if (roll < 18) {
      op = { op: "leave" };
    } else if (roll < 19) {
      op = { op: "remount" };
    } else if (roll < 22) {
      op = { op: "theirsSame", row, text: `t${String(serial)}` };
    } else if (roll < 24) {
      op = { op: "theirsOther", row, text: `o${String(serial)}` };
    } else if (roll < 25) {
      op = { op: "theirsDelete", row };
    } else if (roll < 26) {
      op = { op: "theirsReorder" };
    } else if (roll < 28) {
      op = { op: "advance" };
    } else if (roll < 29) {
      op = { op: rng.below(2) === 0 ? "keepMine" : "takeTheirs" };
    } else {
      op = { op: "noticeAction" };
    }
    if (!without.includes(op.op)) {
      ops.push(op);
    }
  }
  return ops;
}

/**
 * Generates the steps of a seed with a network that fails and an input method that composes.
 *
 * @remarks
 * Two steps in five come from {@link generate}; the others are compositions, another person's save the store has not
 * read yet, and saves that fail, lose their answer or get it late.
 *
 * @param rng - the generator
 * @returns the steps
 */
export function generateHard(rng: Random): Op[] {
  const calm = generate(rng);
  const ops: Op[] = [];
  let serial = 1000;
  let last = 1;
  for (const op of calm) {
    if (op.op === "open") {
      last = op.row;
    }
    const roll = rng.below(20);
    serial++;
    if (roll < 8) {
      ops.push(op);
    } else if (roll < 10) {
      ops.push({ op: "composeStart", text: `c${String(serial)}` });
    } else if (roll < 12) {
      ops.push({ op: "composeEnd" });
    } else if (roll < 15) {
      ops.push({ op: "theirsUnread", row: rng.below(4) < 3 ? last : 1 + rng.below(ROWS), text: `u${String(serial)}` });
    } else if (roll < 16) {
      ops.push({ op: "saveFails" });
    } else if (roll < 17) {
      ops.push({ op: "answerLost" });
    } else if (roll < 19) {
      ops.push({ op: "answerLate" });
    } else {
      ops.push({ op: "answerArrives" });
    }
  }
  return ops;
}

/** The view under test. */
export type View = Awaited<ReturnType<typeof renderView<TranslationTable>>>;

/**
 * Renders the editor on its grid.
 *
 * @returns the view
 */
export async function renderGrid(): Promise<View> {
  const view = await renderView(tableEditor, { content: startTable(), module: definition, workingLanguage: "de" });
  await openGrid(view);
  return view;
}

/**
 * Switches to a view of the editor by its tab.
 *
 * @param view - the view
 * @param index - 0 for the Work view, 1 for the grid
 */
async function openTab(view: View, index: number): Promise<void> {
  const tab = view.getAllByRole("tab")[index];
  if (tab === undefined) {
    throw new Error(`no tab ${String(index)}`);
  }
  await view.user.click(tab);
}

/**
 * Switches to the grid.
 *
 * @param view - the view
 */
async function openGrid(view: View): Promise<void> {
  await openTab(view, 1);
}

/**
 * Returns the field of the cell editor, if one is open.
 *
 * @param view - the view
 * @returns the field, or `null`
 */
export function editorField(view: View): HTMLTextAreaElement | null {
  return view.container.ownerDocument.querySelector<HTMLTextAreaElement>("[data-cell-editor] textarea");
}

/**
 * Returns a cell of the grid.
 *
 * @param view - the view
 * @param row - the string's number
 * @param column - the column id
 * @returns the cell, or `null` when the grid does not show it
 */
export function cell(view: View, row: number, column: string): HTMLElement | null {
  return view.container.ownerDocument.querySelector<HTMLElement>(`[data-cell="${id(row)} ${column}"]`);
}

/**
 * Returns the German text of a string in a table.
 *
 * @param table - the table
 * @param row - the string's number
 * @returns the text, `""` when the string has none, or `null` when the string is gone
 */
export function textIn(table: TranslationTable, row: number): string | null {
  const entry = table.entries.find((each) => each.id === id(row));
  return entry === undefined ? null : (entry.texts["de"]?.text ?? "");
}

/**
 * Returns the table the server holds.
 *
 * @param view - the view
 * @returns the table
 */
export function serverTable(view: View): TranslationTable {
  return view.host.server.get(view.documentId)?.content as TranslationTable;
}

/**
 * Returns the open conflicts that lie in a string.
 *
 * @param view - the view
 * @param row - the string's number
 * @returns the conflicts
 */
export function conflictsOf(view: View, row: number): View["document"]["handle"]["conflicts"] {
  return view.document.handle.conflicts.filter((conflict) => {
    const segment = conflict.path[1];
    return conflict.path[0] === "entries" && typeof segment === "object" && segment.id === id(row);
  });
}

/**
 * Tells whether an open conflict of a string holds a text as the person's side.
 *
 * @param view - the view
 * @param row - the string's number
 * @param text - the text
 * @returns `true` when a conflict's held value is, or contains, the text
 */
function holds(view: View, row: number, text: string): boolean {
  return conflictsOf(view, row).some((conflict) => JSON.stringify(conflict.mine ?? null).includes(JSON.stringify(text)));
}

/**
 * What the person has on their mind while a run goes on.
 */
interface Model {
  /** The text being typed: the string, the text, and whether it was typed in since the field opened. */
  draft: { row: number; text: string; typed: boolean } | null;
  /** Whether an input method composes in the field. */
  composing: boolean;
  /** Lets a save through whose answer is held back, or `null`. */
  release: (() => void) | null;
  /** The texts the person committed and did not give up since, by string. */
  readonly mine: Map<number, string>;
  /** The texts another person saved under an unsaved text of the person, which only a decision may replace. */
  readonly unseen: Map<number, string>;
}

/**
 * Applies another person's save on the server and lets the store read it.
 *
 * @param view - the view
 * @param update - computes the other person's table
 */
export async function theySave(view: View, update: (table: TranslationTable) => TranslationTable): Promise<void> {
  view.host.server.edit(view.documentId, (content) => update(content as TranslationTable));
  if (answerHeld) {
    // A read waits for the save in flight, whose answer is held back: the store reads once the answer is through.
    return;
  }
  await act(async () => {
    await view.document.refresh();
  });
}

/** Whether the answer of a save is held back right now, so nothing may wait for the store's next read. */
let answerHeld = false;

/**
 * Runs a sequence of steps against a fresh grid and checks the model after every step.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
export async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  cleanup();
  answerHeld = false;
  const view = await renderGrid();
  const model: Model = { draft: null, mine: new Map(), unseen: new Map(), composing: false, release: null };
  try {
    for (let step = 0; step < ops.length; step++) {
      const op = ops[step] as Op;
      const toastsBefore = view.host.toasts.length;
      const draftBefore = model.draft;
      let endedByPerson = false;
      let commits = false;
      let undecided = false;
      if (model.composing && ["escape", "tab", "leave", "remount", "composeEnd", "open"].includes(op.op)) {
        // A browser ends the composition before the field loses its place; Enter is the input method's own key.
        const composed = editorField(view);
        if (composed !== null) {
          fireEvent.compositionEnd(composed);
        }
        model.composing = false;
      }
      switch (op.op) {
        case "composeStart": {
          const field = editorField(view);
          if (field === null || model.draft === null || model.composing) {
            break;
          }
          const next = field.value + op.text;
          fireEvent.compositionStart(field);
          fireEvent.change(field, { target: { value: next } });
          model.draft = { row: model.draft.row, text: next, typed: true };
          model.composing = true;
          break;
        }
        case "composeEnd":
          break;
        case "theirsUnread": {
          // Saved on the server, not read by the store yet: the person's next save is answered with 409.
          const before = textIn(serverTable(view), op.row);
          if (before === null) {
            break;
          }
          const mine = model.mine.get(op.row);
          const typing = model.draft !== null && model.draft.row === op.row && model.draft.typed;
          if (mine !== undefined && before === mine) {
            model.mine.delete(op.row);
          }
          if ((mine !== undefined && before !== mine) || typing || model.unseen.has(op.row)) {
            model.unseen.set(op.row, op.text);
          }
          view.host.server.edit(view.documentId, (content) => ({
            ...(content as TranslationTable),
            entries: (content as TranslationTable).entries.map((entry) => (entry.id === id(op.row) ? { ...entry, texts: { ...entry.texts, de: { text: op.text } } } : entry)),
          }));
          break;
        }
        case "saveFails": {
          if (view.document.handle.saveState.status !== "pending") {
            break;
          }
          view.host.server.failNext("save", { problem: "network" });
          await act(async () => {
            await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          });
          break;
        }
        case "answerLost": {
          // The save is stored, its answer never arrives: the server holds the person's content, the store hears of
          // a failure, and its retry meets a version it has not read.
          if (view.document.handle.saveState.status !== "pending" || view.document.handle.conflicts.length > 0) {
            break;
          }
          const sent = view.content();
          if (JSON.stringify(serverTable(view).entries.map((entry) => entry.id)) !== JSON.stringify(sent.entries.map((entry) => entry.id))) {
            // Another person's unread save is on the server: this save would be refused, not stored.
            break;
          }
          if ([...model.unseen.keys()].some((row) => textIn(serverTable(view), row) !== textIn(sent, row))) {
            break;
          }
          view.host.server.edit(view.documentId, () => sent);
          view.host.server.failNext("save", { problem: "network" });
          await act(async () => {
            await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          });
          break;
        }
        case "answerLate": {
          if (model.release !== null || view.document.handle.saveState.status !== "pending") {
            break;
          }
          model.release = view.host.server.hold("save");
          answerHeld = true;
          await act(async () => {
            await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          });
          break;
        }
        case "answerArrives": {
          const release = model.release;
          model.release = null;
          answerHeld = false;
          if (release !== null) {
            await act(async () => {
              release();
              await view.host.clock.advance(1);
            });
          }
          break;
        }
        case "open": {
          const target = cell(view, op.row, "text:de");
          if (editorField(view) !== null || target === null) {
            break;
          }
          await view.user.click(target);
          await view.user.keyboard("{Enter}");
          const field = editorField(view);
          if (field === null) {
            return { step, message: `Enter on the German cell of string ${String(op.row)} opened no field` };
          }
          model.draft = { row: op.row, text: field.value, typed: false };
          if (conflictsOf(view, op.row).length === 0) {
            // The field shows what is stored: the person has now seen the other text and writes on top of it.
            model.unseen.delete(op.row);
          }
          const held = model.mine.get(op.row);
          if (held !== undefined && field.value !== held) {
            return { step, message: `the field of string ${String(op.row)} opened with "${field.value}", but the person's text is "${held}"` };
          }
          break;
        }
        case "type": {
          const field = editorField(view);
          if (field === null || model.draft === null) {
            break;
          }
          const next = field.value + op.text;
          fireEvent.change(field, { target: { value: next } });
          model.draft = { row: model.draft.row, text: next, typed: true };
          break;
        }
        case "enter":
        case "tab": {
          const field = editorField(view);
          if (field === null) {
            break;
          }
          if (model.composing) {
            // Enter picks a candidate of the input method; it never ends the edit.
            fireEvent.keyDown(field, { key: "Enter", isComposing: true });
            break;
          }
          // Another person's text under the person's: only Enter and Escape decide, Tab keeps both.
          undecided = op.op === "tab" && model.draft !== null && (conflictsOf(view, model.draft.row).length > 0 || model.unseen.has(model.draft.row));
          fireEvent.keyDown(field, { key: op.op === "enter" ? "Enter" : "Tab" });
          commits = true;
          endedByPerson = true;
          break;
        }
        case "escape": {
          const field = editorField(view);
          if (field === null || model.draft === null) {
            break;
          }
          const row = model.draft.row;
          const conflicted = conflictsOf(view, row).length > 0;
          fireEvent.keyDown(field, { key: "Escape" });
          // Escape gives up what was typed; in a conflicted cell it also takes the other text, as the note says.
          model.draft = null;
          if (conflicted) {
            model.mine.delete(row);
          }
          model.unseen.delete(row);
          endedByPerson = true;
          break;
        }
        case "arrow": {
          const field = editorField(view);
          if (field !== null) {
            fireEvent.keyDown(field, { key: op.key });
          }
          break;
        }
        case "leave": {
          const field = editorField(view);
          if (field === null || model.draft === null) {
            break;
          }
          const other = [1, 2, 3, 4, 5].map((row) => cell(view, row, "text:en")).find((each, index) => each !== null && index + 1 !== model.draft?.row);
          if (other === null || other === undefined) {
            fireEvent.blur(field);
          } else {
            await view.user.click(other);
          }
          endedByPerson = true;
          break;
        }
        case "remount": {
          await openTab(view, 0);
          await openGrid(view);
          endedByPerson = true;
          break;
        }
        case "theirsSame": {
          const before = textIn(serverTable(view), op.row);
          if (before === null) {
            break;
          }
          const mine = model.mine.get(op.row);
          const typing = model.draft !== null && model.draft.row === op.row && model.draft.typed;
          if (mine !== undefined && before === mine) {
            // The other person wrote over a text they could see: it is theirs to change.
            model.mine.delete(op.row);
          }
          if ((mine !== undefined && before !== mine) || typing || model.unseen.has(op.row)) {
            model.unseen.set(op.row, op.text);
          }
          await theySave(view, (table) => ({
            ...table,
            entries: table.entries.map((entry) => (entry.id === id(op.row) ? { ...entry, texts: { ...entry.texts, de: { text: op.text } } } : entry)),
          }));
          break;
        }
        case "theirsOther": {
          if (textIn(serverTable(view), op.row) === null) {
            break;
          }
          await theySave(view, (table) => ({
            ...table,
            entries: table.entries.map((entry) => (entry.id === id(op.row) ? { ...entry, note: op.text } : entry)),
          }));
          break;
        }
        case "theirsDelete": {
          const before = textIn(serverTable(view), op.row);
          if (before === null || serverTable(view).entries.length <= 2) {
            break;
          }
          if (model.mine.get(op.row) === before) {
            model.mine.delete(op.row);
          }
          model.unseen.delete(op.row);
          await theySave(view, (table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== id(op.row)) }));
          break;
        }
        case "theirsReorder": {
          await theySave(view, (table) => ({ ...table, entries: [...table.entries.slice(1), ...table.entries.slice(0, 1)].reverse() }));
          break;
        }
        case "advance": {
          await act(async () => {
            await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
          });
          break;
        }
        case "keepMine":
        case "takeTheirs": {
          const conflict = view.document.handle.conflicts[0];
          if (conflict === undefined) {
            break;
          }
          const segment = conflict.path[1];
          const row = typeof segment === "object" ? Number.parseInt(String(segment.id).slice(-12), 16) : 0;
          act(() => {
            if (op.op === "keepMine") {
              conflict.keepMine();
            } else {
              conflict.takeTheirs();
            }
          });
          if (op.op === "takeTheirs") {
            model.mine.delete(row);
          }
          model.unseen.delete(row);
          // A field open on the decided cell is the person's to finish; what it holds is no longer promised.
          if (model.draft !== null && model.draft.row === row) {
            model.draft = editorField(view) === null ? null : { row, text: editorField(view)?.value ?? "", typed: false };
          }
          break;
        }
        case "noticeAction": {
          const notice = view.host.toasts.at(-1);
          const label = notice?.action?.label;
          if (notice === undefined || label !== "Keep mine") {
            break;
          }
          const match = /^Your “(.*)” for key\.(\d+) in German was not stored/.exec(notice.message);
          if (match === null) {
            break;
          }
          const row = Number(match[2]);
          if (textIn(view.content(), row) === null) {
            break;
          }
          act(() => notice.action?.run());
          model.mine.set(row, match[1] ?? "");
          model.unseen.delete(row);
          break;
        }
        default:
          break;
      }

      // What became of the text being typed.
      const field = editorField(view);
      if (commits && draftBefore !== null) {
        // Enter and Tab store what the field holds; in a conflicted or changed cell that is the person's decision.
        if (field !== null && field.getAttribute("aria-label") === `key.${String(draftBefore.row)} in German`) {
          return { step, message: `${op.op} left the field of string ${String(draftBefore.row)} open` };
        }
        if (draftBefore.typed || model.mine.has(draftBefore.row)) {
          // A field nobody typed in holds nothing of the person's: Enter and Tab on it store nothing.
          model.mine.set(draftBefore.row, draftBefore.text);
        }
        if (!undecided) {
          model.unseen.delete(draftBefore.row);
        } else if (!holds(view, draftBefore.row, draftBefore.text) && textIn(view.content(), draftBefore.row) !== draftBefore.text) {
          return { step, message: `Tab out of string ${String(draftBefore.row)} kept neither the person's "${draftBefore.text}" as their version nor in the document` };
        }
        model.draft = field === null ? null : { row: Number(/^key\.(\d+)/.exec(field.getAttribute("aria-label") ?? "")?.[1] ?? 0), text: field.value, typed: false };
      } else if (model.draft !== null) {
        const draft = model.draft;
        if (field !== null) {
          const label = field.getAttribute("aria-label");
          if (label !== `key.${String(draft.row)} in German`) {
            return { step, message: `the field of string ${String(draft.row)} is now labeled "${String(label)}" after ${op.op}` };
          }
          if (!draft.typed && field.value !== draft.text && field.value === textIn(view.content(), draft.row) && conflictsOf(view, draft.row).length === 0) {
            // A field the person has not typed in goes on from what is stored now: nothing of theirs is at stake.
            model.draft = { row: draft.row, text: field.value, typed: false };
          } else if (field.value !== draft.text) {
            return { step, message: `the field of string ${String(draft.row)} holds "${field.value}" after ${op.op}, the person typed "${draft.text}"` };
          }
        } else {
          model.draft = null;
          if (draft.typed) {
            const committed = textIn(view.content(), draft.row) === draft.text || holds(view, draft.row, draft.text);
            const told = view.host.toasts.slice(toastsBefore).some((toast) => toast.message.includes(draft.text));
            if (committed) {
              model.mine.set(draft.row, draft.text);
            } else if (!told) {
              return {
                step,
                message:
                  `the text "${draft.text}" typed into string ${String(draft.row)} is gone after ${op.op}` +
                  `${endedByPerson ? "" : " (not the person's doing)"}: not in the field, not in the document, not held by a conflict, and no notice names it`,
              };
            }
          }
        }
      }

      // What became of the texts the person committed.
      for (const [row, text] of model.mine) {
        const now = textIn(view.content(), row);
        if (now !== text && !holds(view, row, text)) {
          const told = now === null && view.host.toasts.slice(toastsBefore).some((toast) => toast.message.includes(text));
          if (told) {
            model.mine.delete(row);
            continue;
          }
          return {
            step,
            message: `the committed text "${text}" of string ${String(row)} is gone after ${op.op}: the document holds ${JSON.stringify(now)} and no conflict holds it`,
          };
        }
      }

      // What another person saved is never written over unseen.
      for (const [row, text] of model.unseen) {
        const stored = textIn(serverTable(view), row);
        if (stored !== text) {
          return {
            step,
            message: `the server holds ${JSON.stringify(stored)} for string ${String(row)} after ${op.op}, but another person saved "${text}" there and the person never decided`,
          };
        }
      }
    }

    // At rest: let the held answer through, leave the field, decide every conflict for the person, save, and compare
    // with the server.
    answerHeld = false;
    if (model.release !== null) {
      const release = model.release;
      await act(async () => {
        release();
        await view.host.clock.advance(1);
      });
    }
    await act(async () => {
      await view.document.refresh();
    });
    const open = editorField(view);
    if (open !== null) {
      const conflicted = model.draft !== null && conflictsOf(view, model.draft.row).length > 0;
      fireEvent.keyDown(open, { key: "Escape" });
      if (conflicted && model.draft !== null) {
        model.mine.delete(model.draft.row);
      }
    }
    for (let round = 0; round < 8 && view.document.handle.conflicts.length > 0; round++) {
      const conflict = view.document.handle.conflicts[0];
      act(() => conflict?.keepMine());
    }
    for (let round = 0; round < 6; round++) {
      await act(async () => {
        await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs * 2);
        await view.document.handle.flush();
      });
      for (let each = 0; each < 8 && view.document.handle.conflicts.length > 0; each++) {
        const conflict = view.document.handle.conflicts[0];
        act(() => conflict?.keepMine());
      }
      if (view.document.handle.saveState.status === "saved" && view.document.handle.conflicts.length === 0) {
        break;
      }
    }
    if (view.document.handle.saveState.status !== "saved") {
      return { step: ops.length - 1, message: `at rest the document is ${view.document.handle.saveState.status}, not saved` };
    }
    if (view.document.handle.conflicts.length > 0) {
      return { step: ops.length - 1, message: `at rest ${String(view.document.handle.conflicts.length)} conflicts are still open after Keep mine on each` };
    }
    for (const [row, text] of model.mine) {
      const stored = textIn(serverTable(view), row);
      if (stored !== text) {
        return { step: ops.length - 1, message: `at rest the server holds ${JSON.stringify(stored)} for string ${String(row)}, the person committed "${text}"` };
      }
    }
    if (JSON.stringify(view.content()) !== JSON.stringify(serverTable(view))) {
      return { step: ops.length - 1, message: "at rest the document and the server differ" };
    }
    return null;
  } catch (error: unknown) {
    return { step: ops.length - 1, message: `threw: ${error instanceof Error ? error.message.split("\n")[0] ?? "" : String(error)}` };
  } finally {
    cleanup();
  }
}
