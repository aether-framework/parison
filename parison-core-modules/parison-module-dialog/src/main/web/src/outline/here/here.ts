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
 * Where a person is in the outline: the row they are on, and what they opened there. There is one for the whole
 * editor, so every place of it means the same part.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";

import { AT_END, partOf } from "../rows.ts";
import type { Row } from "../rows.ts";

/** What can be open below a row; one at a time. */
export type Panel = "when" | "effects" | "name" | "somebody" | "added" | "jump" | "target" | "call" | "scene" | "to" | "add" | "more";

/** Where a person is. */
export interface HereState {
  /** The key of the row, or `null` before the person was anywhere. */
  readonly at: string | null;
  /** What is open below that row, or `null`. */
  readonly panel: Panel | null;
  /** Counts how often the keyboard was sent to that row, or into what is open there. */
  readonly turn: number;
  /** Whether the row was just added, so that its words come next. */
  readonly fresh: boolean;
}

/** Holds where one person is, for as long as the editor is open. */
export class Here {
  /** Who is told of a change. */
  private readonly listeners = new Set<() => void>();

  /** Where the person is now. */
  private now: HereState = { at: null, panel: null, turn: 0, fresh: false };

  /** The last turn that reached its row. */
  private arrived = 0;

  /**
   * Returns where the person is.
   *
   * @returns the state, the same object until it changes
   */
  readonly state = (): HereState => this.now;

  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Goes to a row. What was open below another one closes.
   *
   * @param at - the key of the row
   */
  go(at: string | null): void {
    if (at !== this.now.at) this.set({ at, panel: null, fresh: false });
  }

  /**
   * Opens something below a row, or closes it.
   *
   * @param at - the key of the row
   * @param panel - what to open; `null` closes
   */
  open(at: string, panel: Panel | null): void {
    if (at !== this.now.at || panel !== this.now.panel) this.set({ at, panel, fresh: at === this.now.at && this.now.fresh });
  }

  /**
   * Closes something, unless something else is open by now.
   *
   * @param at - the key of the row it was open at
   * @param panel - what to close
   */
  close(at: string, panel: Panel): void {
    if (at === this.now.at && panel === this.now.panel) this.set({ panel: null });
  }

  /**
   * Sends the keyboard to the row the person is on, or into what is open there, as soon as it is drawn.
   *
   * @param fresh - whether the row was just added
   */
  settle(fresh = false): void {
    this.set({ turn: this.now.turn + 1, fresh });
  }

  /**
   * Tells whether the keyboard is still on its way to the row.
   *
   * @returns whether it was sent and did not arrive
   */
  isSent(): boolean {
    return this.arrived !== this.now.turn;
  }

  /** Notes that the keyboard arrived, so that it is sent once, however often the row is drawn. */
  arrive(): void {
    this.arrived = this.now.turn;
  }

  /**
   * Follows the conversation after parts came, went or were hidden, whoever changed it.
   *
   * @param before - the rows before
   * @param after - the rows now
   */
  follow(before: readonly Row[], after: readonly Row[]): void {
    const { at } = this.now;
    if (at === null || after.some((row) => row.key === at)) return;
    this.set({ at: heirOf(before, after, at), panel: null, fresh: false });
  }

  /**
   * Takes a new state and tells everyone.
   *
   * @param next - what is different
   */
  private set(next: Partial<HereState>): void {
    this.now = { ...this.now, ...next };
    for (const listener of [...this.listeners]) listener();
  }
}

/**
 * Finds the row that takes the place of one that is gone: what was put into the free place, else what follows it, else
 * what stood before it.
 *
 * @param before - the rows before
 * @param after - the rows now
 * @param gone - the key of the row
 * @returns the key of the row to go on from
 */
export function heirOf(before: readonly Row[], after: readonly Row[], gone: string): string {
  const there = new Set(after.map((row) => row.key));
  const at = before.findIndex((row) => row.key === gone);
  const row = before[at];
  if (row === undefined) return AT_END;
  if (row.is === "new" && row.place !== undefined) {
    const way = after.findIndex((each) => each.key === gone.slice(0, -1));
    const first = after[way + 1];
    if (way !== -1 && first !== undefined) return first.key;
  }
  const beside = (rows: readonly Row[]): Row | undefined => rows.find((each) => each.level < row.level || (there.has(each.key) && each.level === row.level));
  const next = beside(before.slice(at + 1));
  if (next !== undefined && next.level === row.level && there.has(next.key)) return next.key;
  const last = beside(before.slice(0, at).toReversed());
  if (last !== undefined && there.has(last.key)) return last.key;
  return before.slice(0, at).findLast((each) => there.has(each.key) && (partOf(each) !== partOf(row) || each.level < row.level))?.key ?? AT_END;
}

/**
 * Reads one fact of where the person is. The component renders again only when that fact changes, so walking through
 * thousands of rows renders two of them at a time.
 *
 * @typeParam T - the fact
 * @param here - where the person is
 * @param read - picks the fact: a plain value
 * @returns the fact
 */
export function useHere<T>(here: Here, read: (state: HereState) => T): T {
  return useSyncExternalStore(here.subscribe, () => read(here.state()));
}
