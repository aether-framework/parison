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
 * The undo history of a document: the user's own changes, undone and redone without touching anyone else's.
 *
 * @remarks
 * Internal to the SDK. Each entry keeps the content before and after one change. Undo merges three ways with the
 * entry's after as base, its before as mine and the current content as theirs, preferring theirs: every place the
 * change touched goes back, unless someone changed it since, in which case it is skipped. The redo entry then holds
 * exactly what the undo did, the content before and after it, so a later redo does not bring back what was skipped.
 * Redo works the same way in the other direction.
 *
 * The key of an element of a keyed array is what the element is: a change that gives an element another key removes
 * that element and adds another one, and undo takes back both halves as such, each skipped where someone changed it
 * since. Views never change a key in place.
 *
 * An undo or redo that changes nothing, because others changed everything the step touched since, leaves nothing to
 * take back: it ends the step and puts no entry on the other stack.
 *
 * Beside changes of the content the history holds {@link UndoStep}s: what a person did that the content does not
 * hold, such as a text stored with another document. Both kinds stand in one order, so undo takes back what the
 * person did last, whichever it was.
 *
 * @packageDocumentation
 */

import type { JsonPath } from "../../contracts/document.ts";
import { deepEqual } from "./diff.ts";
import { merge, type IsOneValue, type MatchArray } from "./merge.ts";

/**
 * The most entries the history keeps; the oldest goes first.
 */
export const UNDO_LIMIT = 200;

/**
 * One change in the history.
 */
export interface UndoEntry {
  /** The content before the change. */
  readonly before: unknown;
  /** The content after the change. */
  readonly after: unknown;
  /** The change's label, or `null`. */
  readonly label: string | null;
  /** The key that joins typing into this entry, or `null`. */
  readonly coalesce: string | null;
  /** When the entry last grew, on the store's clock. */
  readonly at: number;
}

/**
 * Something a person did that the content of the document does not hold, with the ways to take it back and to do it
 * again.
 *
 * @remarks
 * Both functions compare what is there now with what the step left. Where someone else changed it since, they leave
 * it alone and return `false`. They are called while the history moves, so they must not record a step themselves.
 *
 * @example
 * ```ts
 * history.recordStep({
 *   label: "Write line",
 *   undo: () => texts.replace(slot, { from: "Who wrote this?", to: "" }),
 *   redo: () => texts.replace(slot, { from: "", to: "Who wrote this?" }),
 * });
 * ```
 */
export interface UndoStep {
  /** What the person did, already translated, or `null`. */
  readonly label: string | null;
  /**
   * Takes the step back.
   *
   * @returns `true` when it was taken back, `false` when it was left alone because someone else changed it since
   */
  undo(): boolean;
  /**
   * Does the step again after an undo.
   *
   * @returns `true` when it was done again, `false` when it was left alone because someone else changed it since
   */
  redo(): boolean;
}

/**
 * A step in the history.
 */
interface StepEntry {
  /** The step. */
  readonly step: UndoStep;
  /** The step's label, or `null`. */
  readonly label: string | null;
}

/**
 * What an undo or a redo would do, before it is done.
 */
export interface UndoPreview {
  /** The content the step starts from, as the history recorded it. */
  readonly from: unknown;
  /** The content the step leads to, as the history recorded it. */
  readonly to: unknown;
  /** The content the step would give now, with what others changed since kept. */
  readonly content: unknown;
}

/**
 * The outcome of an undo or a redo.
 */
export interface UndoOutcome {
  /** The content afterwards. */
  readonly content: unknown;
  /** The places that were skipped because someone else changed them since. */
  readonly skipped: readonly JsonPath[];
  /**
   * Whether the content combines the entry with changes someone else made since, so that it equals neither the
   * entry's side nor the current content and needs the module's check like any merge.
   */
  readonly merged: boolean;
  /**
   * What became of an {@link UndoStep}: `done`, or `leftAlone` when someone else changed since what it touched. The
   * content is then the current one. Absent when the entry was a change of the content.
   */
  readonly step?: "done" | "leftAlone";
}

/**
 * An undo and a redo stack with joining of typed runs.
 */
export class UndoHistory {
  /** The entries that can be undone, the latest last. */
  private readonly undoStack: (UndoEntry | StepEntry)[] = [];
  /** The entries that can be redone, the latest undone last. */
  private readonly redoStack: (UndoEntry | StepEntry)[] = [];
  /** Whether the latest entry may still be joined. */
  private runOpen = false;
  /** Whether a step is being taken back or done again right now. */
  private stepping = false;
  /** The longest pause between two changes that still joins them. */
  private readonly joinMs: number;
  /** How arrays the default rule does not fit are matched when an undo meets others' changes. */
  private readonly matchArray: MatchArray | undefined;
  /** Which objects are one value when an undo meets others' changes. */
  private readonly isOneValue: IsOneValue | undefined;

  /**
   * Creates an empty history.
   *
   * @param joinMs - the longest pause between two changes that still joins them
   * @param matchArray - how arrays the default rule does not fit are matched, as the document type says
   * @param isOneValue - which objects are one value, as the document type says
   */
  constructor(joinMs: number, matchArray?: MatchArray, isOneValue?: IsOneValue) {
    this.joinMs = joinMs;
    this.matchArray = matchArray;
    this.isOneValue = isOneValue;
  }

  /**
   * Returns whether there is an entry to undo.
   *
   * @returns whether there is an entry to undo
   */
  get canUndo(): boolean {
    return this.undoStack.length > 0;
  }

  /**
   * Returns whether there is an entry to redo.
   *
   * @returns whether there is an entry to redo
   */
  get canRedo(): boolean {
    return this.redoStack.length > 0;
  }

  /**
   * Returns the label of the entry an undo would take back.
   *
   * @returns the label, or `null` when there is nothing to undo or the change has no label
   */
  get undoLabel(): string | null {
    return this.undoStack.at(-1)?.label ?? null;
  }

  /**
   * Returns the label of the entry a redo would bring back.
   *
   * @returns the label, or `null` when there is nothing to redo or the change has no label
   */
  get redoLabel(): string | null {
    return this.redoStack.at(-1)?.label ?? null;
  }

  /**
   * Records a change; clears the redo stack.
   *
   * @remarks
   * The change joins the latest entry when both carry the same `coalesce` key, the run is still open and the pause
   * since the latest entry grew is at most the join pause. The joined entry keeps its before and takes the change's
   * after and label.
   *
   * @param before - the content before the change
   * @param after - the content after the change
   * @param label - the label, or `null`
   * @param coalesce - the joining key, or `null`
   * @param now - the current instant
   */
  record(before: unknown, after: unknown, label: string | null, coalesce: string | null, now: number): void {
    this.redoStack.length = 0;
    const latest = this.undoStack.at(-1);
    if (
      latest !== undefined &&
      !("step" in latest) &&
      this.runOpen &&
      coalesce !== null &&
      latest.coalesce === coalesce &&
      now - latest.at <= this.joinMs
    ) {
      this.undoStack[this.undoStack.length - 1] = { before: latest.before, after, label, coalesce, at: now };
      return;
    }
    this.push({ before, after, label, coalesce, at: now });
    this.runOpen = coalesce !== null;
  }

  /**
   * Records something the person did that the content does not hold; clears the redo stack.
   *
   * @remarks
   * The step stands in one order with the changes of the content. It is always an entry of its own and ends the
   * current run, so typing before and after it is never joined across it.
   *
   * @param step - what was done, with the ways to take it back and to do it again
   * @throws Error if called while a step is being taken back or done again, which would record the undo as a new step
   */
  recordStep(step: UndoStep): void {
    if (this.stepping) {
      throw new Error("An undo step recorded another step while it was being undone or redone. Its undo and redo must change the value without recording it.");
    }
    this.redoStack.length = 0;
    this.push({ step, label: step.label });
    this.runOpen = false;
  }

  /**
   * Puts an entry on the undo stack and drops the oldest one over the limit.
   *
   * @param entry - the entry
   */
  private push(entry: UndoEntry | StepEntry): void {
    this.undoStack.push(entry);
    if (this.undoStack.length > UNDO_LIMIT) {
      this.undoStack.shift();
    }
  }

  /**
   * Runs the latest entry of a stack, which is a step, and moves it to the other stack when it was done.
   *
   * @remarks
   * A step that throws stays where it was, so it can be tried again.
   *
   * @param entry - the step's entry
   * @param direction - whether the step is taken back or done again
   * @param current - the current content, which a step leaves as it is
   * @returns the outcome
   */
  private runStep(entry: StepEntry, direction: "undo" | "redo", current: unknown): UndoOutcome {
    const [from, to] = direction === "undo" ? [this.undoStack, this.redoStack] : [this.redoStack, this.undoStack];
    this.stepping = true;
    let done: boolean;
    try {
      done = entry.step[direction]();
    } finally {
      this.stepping = false;
    }
    // Looked up again: the step may have changed the content, which records an entry of its own above this one.
    const at = from.lastIndexOf(entry);
    if (at >= 0) {
      from.splice(at, 1);
      if (done) {
        to.push(entry);
      }
    }
    this.runOpen = false;
    return { content: current, skipped: [], merged: false, step: done ? "done" : "leftAlone" };
  }

  /**
   * Ends the current run, so the next change starts an entry of its own.
   */
  endRun(): void {
    this.runOpen = false;
  }

  /**
   * Computes what undoing the latest entry would do, without undoing it.
   *
   * @param current - the current content
   * @returns the entry's own contents (what the step changed, as it will be taken back) and the content an undo would
   *   give now, or `null` when there is nothing to undo; for an {@link UndoStep} all three are the current content
   */
  previewUndo(current: unknown): UndoPreview | null {
    const entry = this.undoStack.at(-1);
    if (entry !== undefined && "step" in entry) {
      return { from: current, to: current, content: current };
    }
    return entry === undefined
      ? null
      : { from: entry.after, to: entry.before, content: merge(entry.after, entry.before, current, { prefer: "theirs", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue }).value };
  }

  /**
   * Computes what redoing the latest undone entry would do, without redoing it.
   *
   * @param current - the current content
   * @returns the entry's own contents (what the step changes) and the content a redo would give now, or `null` when
   *   there is nothing to redo; for an {@link UndoStep} all three are the current content
   */
  previewRedo(current: unknown): UndoPreview | null {
    const entry = this.redoStack.at(-1);
    if (entry !== undefined && "step" in entry) {
      return { from: current, to: current, content: current };
    }
    return entry === undefined
      ? null
      : { from: entry.before, to: entry.after, content: merge(entry.before, entry.after, current, { prefer: "theirs", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue }).value };
  }

  /**
   * Undoes the latest entry against the current content.
   *
   * @param current - the current content
   * @returns the outcome, or `null` when there is nothing to undo
   */
  undo(current: unknown): UndoOutcome | null {
    const entry = this.undoStack.at(-1);
    if (entry === undefined || this.stepping) {
      return null;
    }
    if ("step" in entry) {
      return this.runStep(entry, "undo", current);
    }
    this.undoStack.pop();
    this.runOpen = false;
    const result = merge(entry.after, entry.before, current, { prefer: "theirs", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue });
    if (!deepEqual(result.value, current)) {
      this.redoStack.push({ before: result.value, after: current, label: entry.label, coalesce: null, at: entry.at });
    }
    return {
      content: result.value,
      skipped: result.conflicts.map((conflict) => conflict.path),
      merged: result.value !== entry.before && result.value !== current,
    };
  }

  /**
   * Redoes the latest undone entry against the current content.
   *
   * @param current - the current content
   * @returns the outcome, or `null` when there is nothing to redo
   */
  redo(current: unknown): UndoOutcome | null {
    const entry = this.redoStack.at(-1);
    if (entry === undefined || this.stepping) {
      return null;
    }
    if ("step" in entry) {
      return this.runStep(entry, "redo", current);
    }
    this.redoStack.pop();
    this.runOpen = false;
    const result = merge(entry.before, entry.after, current, { prefer: "theirs", removalWins: false, matchArray: this.matchArray, isOneValue: this.isOneValue });
    if (!deepEqual(result.value, current)) {
      this.undoStack.push({ before: current, after: result.value, label: entry.label, coalesce: null, at: entry.at });
    }
    return {
      content: result.value,
      skipped: result.conflicts.map((conflict) => conflict.path),
      merged: result.value !== entry.after && result.value !== current,
    };
  }

  /**
   * Drops every entry.
   */
  clear(): void {
    this.undoStack.length = 0;
    this.redoStack.length = 0;
    this.runOpen = false;
  }
}
