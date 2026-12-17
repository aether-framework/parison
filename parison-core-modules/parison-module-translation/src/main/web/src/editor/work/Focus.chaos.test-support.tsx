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
 * The steps, generator and runner of the chaos tests of the Work view's text field, where the text a person writes in
 * focus meets everything around it. The seeds run in several files, so the test workers run them side by side.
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
 * A failure names its seed, the step and the shortest sequence that still fails.
 *
 * @packageDocumentation
 */

import { act, cleanup, fireEvent, within } from "@testing-library/react";

import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";

import type { ChaosFailure, Random } from "../../chaos.test-support.ts";
import definition, { tableEditor } from "../../index.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";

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
 * Returns the number of the string an entry id names.
 *
 * @param entryId - the id
 * @returns the number
 */
function rowOf(entryId: string): number {
  return Number.parseInt(entryId.slice(-12), 16);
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
 * `row` is the number of a string, 1 to {@link ROWS}; a step on a string that is gone does nothing. While an input
 * method composes, only typing, other people's saves and the store's saving go on; every other step ends the
 * composition first, as a browser does when the field loses its place.
 */
export type Op =
  | { readonly op: "select"; readonly row: number }
  | { readonly op: "type"; readonly text: string }
  | { readonly op: "retype"; readonly text: string | null }
  | { readonly op: "composeStart"; readonly text: string }
  | { readonly op: "composeEnd" }
  | { readonly op: "confirm" }
  | { readonly op: "escape" }
  | { readonly op: "key"; readonly key: "ArrowUp" | "ArrowDown" | "ArrowLeft" | "ArrowRight" | "Tab" }
  | { readonly op: "move"; readonly by: 1 | -1 }
  | { readonly op: "leave" }
  | { readonly op: "remount" }
  | { readonly op: "theirsSame"; readonly row: number | null; readonly text: string }
  | { readonly op: "theirsOther"; readonly row: number | null; readonly text: string }
  | { readonly op: "theirsDelete"; readonly row: number | null }
  | { readonly op: "theirsReorder" }
  | { readonly op: "advance" }
  | { readonly op: "keepMine" }
  | { readonly op: "takeTheirs" }
  | { readonly op: "theirsUnread"; readonly row: number | null; readonly text: string }
  | { readonly op: "saveFails" }
  | { readonly op: "answerLost" }
  | { readonly op: "answerLate" }
  | { readonly op: "answerArrives" };

/**
 * Generates the steps of a seed.
 *
 * @remarks
 * Other people's saves aim at the string in focus (`row: null`) more often than at any other.
 *
 * @param rng - the generator
 * @param without - the kinds of steps to leave out, to look past a failure class that is already known
 * @returns the steps
 */
export function generate(rng: Random, without: readonly Op["op"][] = []): Op[] {
  const ops: Op[] = [];
  let serial = 0;
  while (ops.length < STEPS) {
    const roll = rng.below(34);
    const row = rng.below(5) < 3 ? null : 1 + rng.below(ROWS);
    serial++;
    let op: Op;
    if (roll < 4) {
      op = { op: "select", row: 1 + rng.below(ROWS) };
    } else if (roll < 10) {
      op = { op: "type", text: `m${String(serial)}` };
    } else if (roll < 12) {
      op = { op: "retype", text: rng.below(2) === 0 ? null : `r${String(serial)}` };
    } else if (roll < 14) {
      op = { op: "composeStart", text: `c${String(serial)}` };
    } else if (roll < 16) {
      op = { op: "composeEnd" };
    } else if (roll < 18) {
      op = { op: "confirm" };
    } else if (roll < 19) {
      op = { op: "escape" };
    } else if (roll < 20) {
      op = { op: "key", key: rng.pick(["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight", "Tab"] as const) };
    } else if (roll < 21) {
      op = { op: "move", by: rng.below(2) === 0 ? 1 : -1 };
    } else if (roll < 22) {
      op = { op: "leave" };
    } else if (roll < 23) {
      op = { op: "remount" };
    } else if (roll < 26) {
      op = { op: "theirsSame", row, text: `t${String(serial)}` };
    } else if (roll < 28) {
      op = { op: "theirsOther", row, text: `o${String(serial)}` };
    } else if (roll < 29) {
      op = { op: "theirsDelete", row };
    } else if (roll < 30) {
      op = { op: "theirsReorder" };
    } else if (roll < 32) {
      op = { op: "advance" };
    } else {
      op = { op: roll === 32 ? "keepMine" : "takeTheirs" };
    }
    if (!without.includes(op.op)) {
      ops.push(op);
    }
  }
  return ops;
}

/**
 * Generates the steps of a seed with a network that fails.
 *
 * @remarks
 * Half of the steps come from {@link generate}; the others are another person's save the store has not read yet, and
 * saves that fail, lose their answer or get it late.
 *
 * @param rng - the generator
 * @returns the steps
 */
export function generateHard(rng: Random): Op[] {
  const ops: Op[] = [];
  let serial = 1000;
  for (const op of generate(rng)) {
    const roll = rng.below(20);
    serial++;
    if (roll < 10) {
      ops.push(op);
    } else if (roll < 14) {
      ops.push({ op: "theirsUnread", row: rng.below(4) < 3 ? null : 1 + rng.below(ROWS), text: `u${String(serial)}` });
    } else if (roll < 15) {
      ops.push({ op: "saveFails" });
    } else if (roll < 16) {
      ops.push({ op: "answerLost" });
    } else if (roll < 18) {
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
 * Shows every string in the Work view's list, so the list does not change as texts are written.
 *
 * @param view - the view
 */
async function showAll(view: View): Promise<void> {
  await view.user.click(within(view.getByRole("group", { name: /^Work in/ })).getByRole("button", { name: /^All strings/ }));
}

/**
 * Renders the editor on its Work view with every string listed.
 *
 * @returns the view
 */
export async function renderWork(): Promise<View> {
  const view = await renderView(tableEditor, { content: startTable(), module: definition, workingLanguage: "de" });
  await showAll(view);
  return view;
}

/**
 * Returns the text field of the string in focus.
 *
 * @param view - the view
 * @returns the field, or `null` when no string is in focus
 */
export function field(view: View): HTMLTextAreaElement | null {
  return view.queryByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement | null;
}

/**
 * Returns the number of the string in focus.
 *
 * @param view - the view
 * @returns the number, or `null` when the list selects none
 */
function current(view: View): number | null {
  const option = view.container.querySelector<HTMLElement>('[data-entry][aria-selected="true"]');
  const entryId = option?.getAttribute("data-entry");
  return entryId === null || entryId === undefined ? null : rowOf(entryId);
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
 * @returns `true` when a conflict's held value is, or contains, the text, or holds no text for an empty one
 */
function holds(view: View, row: number, text: string): boolean {
  return conflictsOf(view, row).some((conflict) => {
    const held = JSON.stringify(conflict.mine ?? null);
    return held.includes(JSON.stringify(text)) || (text === "" && !held.includes('"text"'));
  });
}

/**
 * What the person has on their mind while a run goes on.
 */
interface Model {
  /** The text an input method is composing, not yet written anywhere but the field. */
  composing: { row: number; text: string } | null;
  /** The texts the person wrote and did not give up since, by string. */
  readonly mine: Map<number, string>;
  /** The texts another person saved under an unsaved or unfinished text of the person. */
  readonly unseen: Map<number, string>;
  /**
   * The texts another person saved that the store has not read yet: the server keeps each until the store has read
   * it and the person has decided a conflict it opened.
   */
  readonly unread: Map<number, string>;
  /** Lets a save through whose answer is held back, or `null`. */
  release: (() => void) | null;
}

/** Whether the answer of a save is held back right now, so nothing may wait for the store's next read. */
let answerHeld = false;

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

/**
 * Ends the composition of an input method in the field, which writes the composed text.
 *
 * @param view - the view
 * @param model - the model
 */
function endComposition(view: View, model: Model): void {
  const composing = model.composing;
  model.composing = null;
  const target = field(view);
  if (composing === null || target === null || current(view) !== composing.row) {
    return;
  }
  fireEvent.compositionEnd(target, { target: { value: composing.text } });
  model.mine.set(composing.row, composing.text);
}

/**
 * Runs a sequence of steps against a fresh Work view and checks the model after every step.
 *
 * @param ops - the steps
 * @returns the first broken invariant, or `null`
 */
export async function run(ops: readonly Op[]): Promise<ChaosFailure | null> {
  cleanup();
  answerHeld = false;
  const view = await renderWork();
  const model: Model = { composing: null, mine: new Map(), unseen: new Map(), unread: new Map(), release: null };
  try {
    for (let step = 0; step < ops.length; step++) {
      const op = ops[step] as Op;
      const toastsBefore = view.host.toasts.length;
      for (const [row, text] of model.unread) {
        // Once the store has read the text and shows it without a conflict, the person works on top of it knowingly.
        if (textIn(view.content(), row) === text && conflictsOf(view, row).length === 0) {
          model.unread.delete(row);
        }
      }
      if (model.composing !== null && !["type", "theirsSame", "theirsOther", "theirsDelete", "theirsReorder", "advance", "composeEnd"].includes(op.op)) {
        endComposition(view, model);
      }
      const focused = current(view);
      const target = field(view);
      const conflictedBefore = focused !== null && conflictsOf(view, focused).length > 0;
      switch (op.op) {
        case "select": {
          const option = view.container.querySelector<HTMLElement>(`[data-entry="${id(op.row)}"]`);
          if (option !== null) {
            await view.user.click(option);
          }
          break;
        }
        case "type":
        case "retype": {
          if (target === null || focused === null) {
            break;
          }
          if (model.composing !== null) {
            const next = model.composing.text + (op.text ?? "");
            fireEvent.change(target, { target: { value: next } });
            model.composing = { row: focused, text: next };
            break;
          }
          const theirs = textIn(view.content(), focused) ?? "";
          const next = op.op === "type" ? target.value + op.text : (op.text ?? theirs);
          if (next === target.value) {
            break;
          }
          fireEvent.change(target, { target: { value: next } });
          model.mine.set(focused, next);
          if (conflictsOf(view, focused).length === 0) {
            // The field showed what is stored: the person writes on top of a text they have seen.
            model.unseen.delete(focused);
          }
          break;
        }
        case "composeStart": {
          if (target === null || focused === null || model.composing !== null) {
            break;
          }
          const next = target.value + op.text;
          fireEvent.compositionStart(target);
          fireEvent.change(target, { target: { value: next } });
          model.composing = { row: focused, text: next };
          break;
        }
        case "composeEnd": {
          endComposition(view, model);
          break;
        }
        case "confirm": {
          if (target === null || focused === null) {
            break;
          }
          const value = target.value;
          const entryBefore = JSON.stringify(view.content().entries.find((each) => each.id === id(focused)));
          fireEvent.keyDown(target, { key: "Enter", ctrlKey: true });
          const wrote = entryBefore !== JSON.stringify(view.content().entries.find((each) => each.id === id(focused)));
          if (value.trim() !== "") {
            // Confirming stores what the field holds and decides an open conflict for it. A text the person did
            // not write, confirmed while another person's newer one is still unread, is no text of theirs: the two
            // changes merge (their text, this person's confirmation), which is recorded as an open question.
            // Confirming a text that is confirmed already changes nothing in the document: the person wrote nothing
            // then, and whoever removes the string afterwards removes a text they could see.
            if (model.mine.has(focused) || conflictedBefore || (wrote && !model.unread.has(focused))) {
              model.mine.set(focused, value);
            }
            model.unseen.delete(focused);
            const entry = view.content().entries.find((each) => each.id === id(focused));
            if (entry?.texts["de"]?.text !== value || entry.texts["de"].draft === true) {
              return { step, message: `Ctrl+Enter on "${value}" of string ${String(focused)} left ${JSON.stringify(entry?.texts["de"])} in the document` };
            }
            if (conflictsOf(view, focused).length > 0) {
              return { step, message: `Ctrl+Enter on string ${String(focused)} left its conflict open` };
            }
          }
          break;
        }
        case "escape": {
          if (target !== null) {
            fireEvent.keyDown(target, { key: "Escape" });
          }
          break;
        }
        case "key": {
          if (target !== null) {
            fireEvent.keyDown(target, { key: op.key });
          }
          break;
        }
        case "move": {
          if (target !== null) {
            fireEvent.keyDown(target, { key: op.by === 1 ? "ArrowDown" : "ArrowUp", altKey: true });
          }
          break;
        }
        case "leave": {
          if (target !== null) {
            fireEvent.blur(target);
          }
          break;
        }
        case "remount": {
          const grid = view.getAllByRole("tab")[1];
          const work = view.getAllByRole("tab")[0];
          if (grid !== undefined && work !== undefined) {
            await view.user.click(grid);
            await view.user.click(work);
            await showAll(view);
          }
          break;
        }
        case "theirsSame": {
          const row = op.row ?? focused;
          const before = row === null ? null : textIn(serverTable(view), row);
          if (row === null || before === null) {
            break;
          }
          const mine = model.mine.get(row);
          const composing = model.composing !== null && model.composing.row === row;
          if (mine !== undefined && before === mine) {
            // The other person wrote over a text they could see: it is theirs to change.
            model.mine.delete(row);
          }
          if ((mine !== undefined && before !== mine) || composing || model.unseen.has(row)) {
            model.unseen.set(row, op.text);
          }
          if (model.unread.has(row) || answerHeld) {
            // The other person's newer save replaces their earlier one; unread while the store cannot read.
            if (answerHeld) {
              model.unread.set(row, op.text);
              model.unseen.delete(row);
            } else {
              model.unread.delete(row);
            }
          }
          await theySave(view, (table) => ({
            ...table,
            entries: table.entries.map((entry) => (entry.id === id(row) ? { ...entry, texts: { ...entry.texts, de: { text: op.text } } } : entry)),
          }));
          break;
        }
        case "theirsUnread": {
          // Saved on the server, not read by the store yet: the person's next save is answered with 409.
          const row = op.row ?? focused;
          const before = row === null ? null : textIn(serverTable(view), row);
          if (row === null || before === null) {
            break;
          }
          if (model.mine.get(row) === before) {
            model.mine.delete(row);
          }
          model.unseen.delete(row);
          model.unread.set(row, op.text);
          view.host.server.edit(view.documentId, (content) => ({
            ...(content as TranslationTable),
            entries: (content as TranslationTable).entries.map((entry) => (entry.id === id(row) ? { ...entry, texts: { ...entry.texts, de: { text: op.text } } } : entry)),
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
          if (answerHeld) {
            break;
          }
          await act(async () => {
            await view.document.refresh();
          });
          if (view.document.handle.saveState.status !== "pending" || view.document.handle.conflicts.length > 0) {
            break;
          }
          const sent = view.content();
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
        case "theirsOther": {
          const row = op.row ?? focused;
          if (row === null || textIn(serverTable(view), row) === null) {
            break;
          }
          await theySave(view, (table) => ({
            ...table,
            entries: table.entries.map((entry) => (entry.id === id(row) ? { ...entry, note: op.text } : entry)),
          }));
          break;
        }
        case "theirsDelete": {
          const row = op.row ?? focused;
          const before = row === null ? null : textIn(serverTable(view), row);
          if (row === null || before === null || serverTable(view).entries.length <= 2) {
            break;
          }
          if (model.mine.get(row) === before) {
            model.mine.delete(row);
          }
          model.unseen.delete(row);
          model.unread.delete(row);
          await theySave(view, (table) => ({ ...table, entries: table.entries.filter((entry) => entry.id !== id(row)) }));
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
          const row = typeof segment === "object" ? rowOf(String(segment.id)) : 0;
          const button = row === focused ? view.queryByRole("button", { name: op.op === "keepMine" ? "Keep mine" : "Take theirs" }) : null;
          if (button !== null) {
            await view.user.click(button);
          } else {
            act(() => {
              if (op.op === "keepMine") {
                conflict.keepMine();
              } else {
                conflict.takeTheirs();
              }
            });
          }
          if (op.op === "takeTheirs") {
            model.mine.delete(row);
          }
          model.unseen.delete(row);
          model.unread.delete(row);
          break;
        }
        default:
          break;
      }
      if (op.op === "confirm" && focused !== null && conflictedBefore) {
        // Confirming with the other text on screen in a conflict is the person's decision.
        model.unread.delete(focused);
      }
      for (const [row, text] of model.unread) {
        const stored = textIn(serverTable(view), row);
        if (stored !== text && stored !== null) {
          return { step, message: `another person saved "${text}" into string ${String(row)}, which the store had not read; after ${op.op} the server holds ${JSON.stringify(stored)}, and the person never decided` };
        }
      }

      // The field shows the string in focus: the composed text, the person's text, or what the document holds.
      const now = current(view);
      const shown = field(view);
      if (model.composing !== null && (now !== model.composing.row || shown === null)) {
        const lost = model.composing;
        model.composing = null;
        const told = view.host.toasts.slice(toastsBefore).some((toast) => toast.message.includes(lost.text));
        if (!told && textIn(view.content(), lost.row) !== lost.text && !holds(view, lost.row, lost.text)) {
          return { step, message: `the text "${lost.text}" being composed in string ${String(lost.row)} is gone after ${op.op} with no notice` };
        }
      }
      if (now !== null && shown !== null) {
        const stored = textIn(view.content(), now);
        const expected = model.composing !== null ? model.composing.text : (model.mine.get(now) ?? (conflictsOf(view, now).length > 0 ? shown.value : stored));
        if (shown.value !== expected) {
          return {
            step,
            message: `the field of string ${String(now)} shows "${shown.value}" after ${op.op}; expected "${String(expected)}" (the document holds ${JSON.stringify(stored)})`,
          };
        }
      }

      // What became of the texts the person wrote.
      for (const [row, text] of model.mine) {
        const stored = textIn(view.content(), row);
        if (stored !== text && !holds(view, row, text)) {
          const told = stored === null && (view.host.toasts.slice(toastsBefore).some((toast) => toast.message.includes(text)) || view.document.handle.conflicts.length > 0);
          if (told) {
            model.mine.delete(row);
            continue;
          }
          return {
            step,
            message: `the text "${text}" the person wrote into string ${String(row)} is gone after ${op.op}: the document holds ${JSON.stringify(stored)} and no conflict holds it`,
          };
        }
      }

      // What another person saved is never written over unseen.
      for (const [row, text] of model.unseen) {
        const inDocument = textIn(view.content(), row);
        const stored = textIn(serverTable(view), row);
        if (model.composing?.row === row) {
          continue;
        }
        if (inDocument !== text || stored !== text) {
          return {
            step,
            message:
              `another person saved "${text}" into string ${String(row)} under the person's unfinished text; after ${op.op} the document holds ` +
              `${JSON.stringify(inDocument)} and the server ${JSON.stringify(stored)}, and the person never decided`,
          };
        }
      }
    }

    // At rest: let the held answer through, finish composing, decide every conflict for the person, save, and
    // compare with the server.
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
    endComposition(view, model);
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
      if (stored !== text && !model.unseen.has(row) && !model.unread.has(row)) {
        return { step: ops.length - 1, message: `at rest the server holds ${JSON.stringify(stored)} for string ${String(row)}, the person wrote "${text}"` };
      }
    }
    if (JSON.stringify(view.content()) !== JSON.stringify(serverTable(view))) {
      return { step: ops.length - 1, message: "at rest the document and the server differ" };
    }
    return null;
  } catch (error: unknown) {
    return { step: ops.length - 1, message: `threw: ${error instanceof Error ? (error.message.split("\n")[0] ?? "") : String(error)}` };
  } finally {
    cleanup();
  }
}
