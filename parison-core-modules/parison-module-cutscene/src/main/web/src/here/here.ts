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
 * Where a person is in a scene: what they marked, and where the playhead stands. There is one for the whole editor, so
 * the list, the strip, the picture and the details always mean the same step.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";

/** The place in a scene that is shown or played. */
export interface Playhead {
  /** The id of the step, or `null` for the beginning of the scene. */
  readonly step: string | null;
  /** Milliseconds since the step began. */
  readonly millis: number;
}

/** Where a person is. */
export interface HereState {
  /** The ids of the marked steps, in the order they were marked; the details show the last. */
  readonly steps: readonly string[];
  /** The marked person, by the id in the cast; `null` while steps or nothing is marked. */
  readonly person: string | null;
  /** Where the playhead stands. */
  readonly playhead: Playhead;
  /** Whether the scene plays. */
  readonly playing: boolean;
}

/** What a click does to the marks: `only` replaces them, `add` is Shift, `remove` is Alt. */
export type MarkMode = "only" | "add" | "remove";

/** Nothing marked, at the beginning. */
const NOWHERE: HereState = { steps: [], person: null, playhead: { step: null, millis: 0 }, playing: false };

/**
 * Compares two lists of ids.
 *
 * @param left - the one
 * @param right - the other
 * @returns whether they hold the same ids in the same order
 */
function same(left: readonly string[], right: readonly string[]): boolean {
  return left.length === right.length && left.every((id, index) => id === right[index]);
}

/** Holds where one person is, for as long as the editor is open. */
export class Here {
  /** Who is told of a change. */
  private readonly listeners = new Set<() => void>();

  /** Where the person is now. */
  private now: HereState = NOWHERE;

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
   * Marks steps. While nothing plays, the playhead goes to the beginning of the last one.
   *
   * @param ids - the steps
   * @param mode - what happens to the marks there are
   */
  mark(ids: readonly string[], mode: MarkMode = "only"): void {
    const others = this.now.steps.filter((id) => !ids.includes(id));
    const steps = mode === "only" ? [...new Set(ids)] : mode === "add" ? [...others, ...new Set(ids)] : others;
    const last = steps.at(-1);
    this.set({ ...this.now, steps, person: null, playhead: this.now.playing || last === undefined || last === this.now.playhead.step ? this.now.playhead : { step: last, millis: 0 } });
  }

  /**
   * Marks a person of the cast instead of steps.
   *
   * @param person - the id in the cast
   */
  markPerson(person: string): void {
    this.set({ ...this.now, steps: [], person });
  }

  /** Takes every mark away, everywhere; the playhead stays. */
  clear(): void {
    this.set({ ...this.now, steps: [], person: null });
  }

  /**
   * Moves the playhead without marking anything.
   *
   * @param step - the step, or `null` for the beginning of the scene
   * @param millis - milliseconds since the step began
   */
  moveTo(step: string | null, millis = 0): void {
    this.set({ ...this.now, playhead: { step, millis } });
  }

  /**
   * Starts or stops playing.
   *
   * @param playing - whether the scene plays
   */
  play(playing: boolean): void {
    this.set({ ...this.now, playing });
  }

  /**
   * Follows the scene after steps came or went, whoever changed it. A mark on a step that is gone moves to the step
   * that took its place, so the keyboard goes on from there.
   *
   * @param before - the ids of the steps in reading order before
   * @param after - the ids now
   */
  follow(before: readonly string[], after: readonly string[]): void {
    const there = new Set(after);
    const heir = (gone: string): string | null => {
      const at = before.indexOf(gone);
      if (at === -1) return after.at(-1) ?? null;
      return before.slice(at).find((id) => there.has(id)) ?? before.slice(0, at).findLast((id) => there.has(id)) ?? null;
    };
    const kept = this.now.steps.filter((id) => there.has(id));
    const last = this.now.steps.at(-1);
    const next = kept.length > 0 || last === undefined ? null : heir(last);
    const { step } = this.now.playhead;
    this.set({
      ...this.now,
      steps: next === null ? kept : [next],
      playhead: step === null || there.has(step) ? this.now.playhead : { step: heir(step), millis: 0 },
    });
  }

  /**
   * Takes a new state and tells everyone, unless nothing changed.
   *
   * @param next - the state
   */
  private set(next: HereState): void {
    const { now } = this;
    const steps = same(now.steps, next.steps) ? now.steps : next.steps;
    const playhead = now.playhead.step === next.playhead.step && now.playhead.millis === next.playhead.millis ? now.playhead : next.playhead;
    if (steps === now.steps && playhead === now.playhead && now.person === next.person && now.playing === next.playing) return;
    this.now = { ...next, steps, playhead };
    for (const listener of [...this.listeners]) listener();
  }
}

/**
 * Reads one fact of where the person is. The component renders again only when that fact changes, so with hundreds of
 * steps marking one renders two rows.
 *
 * @typeParam T - the fact
 * @param here - where the person is
 * @param read - picks the fact: a plain value, or an object the state holds
 * @returns the fact
 */
export function useHere<T>(here: Here, read: (state: HereState) => T): T {
  return useSyncExternalStore(here.subscribe, () => read(here.state()));
}
