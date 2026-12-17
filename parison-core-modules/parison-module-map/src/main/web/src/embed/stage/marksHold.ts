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
 * The one mark of an embedded stage that is under a person's hand, by pointer or by keyboard, and what the embedder
 * hears of it.
 *
 * @packageDocumentation
 */

import type { StageMark, StageMarkEvent } from "../../stage-api/marks.ts";
import type { MarkStop } from "./marksSnap.ts";

/** The mark under the hand; a new object whenever something in it changes. */
export interface HeldMark {
  /** The mark's id. */
  readonly id: string;
  /** What holds it. */
  readonly by: "pointer" | "keys";
  /** Where it is, or `null` for a press that has not moved it yet. */
  readonly stop: MarkStop | null;
}

/**
 * Holds one mark at a time.
 *
 * @remarks
 * Every way out of a move goes through here, so that each ends exactly once: after the first `move` follows one `drop`
 * or one `cancel`, and the `drop` names what was shown last.
 */
export class MarkHold {
  /** Tells the embedder. */
  private tell: (event: StageMarkEvent) => void;
  /** The mark under the hand. */
  private current: HeldMark | null = null;
  /** Who hears of a change. */
  private readonly listeners = new Set<() => void>();

  /**
   * Makes a hand that holds nothing.
   *
   * @param tell - tells the embedder of an event
   */
  constructor(tell: (event: StageMarkEvent) => void) {
    this.tell = tell;
  }

  /**
   * Returns the mark under the hand.
   *
   * @returns the mark, or `null`
   */
  readonly held = (): HeldMark | null => this.current;

  /**
   * Says who hears of the events from now on.
   *
   * @param tell - tells the embedder of an event
   */
  answerTo(tell: (event: StageMarkEvent) => void): void {
    this.tell = tell;
  }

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
   * Takes a mark with the pointer. What the keyboard moved before is set down; a mark the pointer holds already stays.
   *
   * @param id - the mark
   * @returns whether the pointer took it
   */
  press(id: string): boolean {
    if (this.current?.by === "pointer") {
      return false;
    }
    this.drop();
    this.set({ id, by: "pointer", stop: null });
    return true;
  }

  /**
   * Moves the mark the pointer holds, if it may be moved.
   *
   * @param mark - the mark, as the embedder gives it
   * @param stop - where it goes
   */
  drag(mark: StageMark, stop: MarkStop): void {
    if (this.current?.by === "pointer" && this.current.id === mark.id && mark.movable === true) {
      this.move(mark, "pointer", stop);
    }
  }

  /**
   * Moves a mark with a key, if it may be moved; nothing while the pointer holds one.
   *
   * @param mark - the mark, as the embedder gives it
   * @param stop - where it goes
   * @returns whether the key counted
   */
  step(mark: StageMark, stop: MarkStop): boolean {
    if (this.current?.by === "pointer" || mark.movable !== true) {
      return false;
    }
    if (this.current !== null && this.current.id !== mark.id) {
      this.drop();
    }
    this.move(mark, "keys", stop);
    return true;
  }

  /**
   * Lets go of the mark the pointer holds: sets it down where it was moved to, or selects it.
   *
   * @param click - whether the pointer stayed where it was pressed
   */
  release(click: boolean): void {
    const held = this.current;
    if (held?.by !== "pointer") {
      return;
    }
    if (held.stop === null) {
      this.set(null);
      if (click) {
        this.tell({ type: "select", id: held.id });
      }
      return;
    }
    this.drop();
  }

  /**
   * Sets the mark down where it is; a press that moved nothing just ends.
   *
   * @returns whether something was moved
   */
  drop(): boolean {
    return this.end((id, stop) => ({ type: "drop", id, to: stop.to }));
  }

  /**
   * Takes the whole move back; a press that moved nothing just ends.
   *
   * @returns whether something was moved
   */
  cancel(): boolean {
    return this.end((id) => ({ type: "cancel", id }));
  }

  /**
   * Looks at the marks the embedder gives now: takes the move back when its mark is gone or may not be moved any more,
   * and forgets a press on a mark that is gone.
   *
   * @param find - finds a mark by its id
   */
  keep(find: (id: string) => StageMark | undefined): void {
    if (this.current === null) {
      return;
    }
    const mark = find(this.current.id);
    if (mark === undefined || (this.current.stop !== null && mark.movable !== true)) {
      this.cancel();
    }
  }

  /**
   * Moves the mark, and tells the embedder when that puts it somewhere else.
   *
   * @param mark - the mark, as the embedder gives it
   * @param by - what moves it
   * @param stop - where it goes
   */
  private move(mark: StageMark, by: HeldMark["by"], stop: MarkStop): void {
    const before = this.current?.stop ?? null;
    const still = before === null ? sameAt(stop.to.at, mark.at) : sameAt(stop.to.at, before.to.at) && stop.to.place?.object === before.to.place?.object;
    if (still) {
      return;
    }
    this.set({ id: mark.id, by, stop });
    this.tell(Object.freeze({ type: "move", id: mark.id, to: stop.to }));
  }

  /**
   * Ends the hold. It is over before the embedder hears of it, so nothing the embedder does can end it twice.
   *
   * @param event - makes what the embedder hears of a mark that was moved
   * @returns whether something was moved
   */
  private end(event: (id: string, stop: MarkStop) => StageMarkEvent): boolean {
    const held = this.current;
    if (held === null) {
      return false;
    }
    this.set(null);
    if (held.stop === null) {
      return false;
    }
    this.tell(Object.freeze(event(held.id, held.stop)));
    return true;
  }

  /**
   * Changes what is held.
   *
   * @param next - the mark under the hand
   */
  private set(next: HeldMark | null): void {
    this.current = next;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/**
 * Tells whether two points are the same.
 *
 * @param a - a point
 * @param b - another
 * @returns `true` when they are
 */
function sameAt(a: StageMark["at"], b: StageMark["at"]): boolean {
  return a.x === b.x && a.y === b.y;
}
