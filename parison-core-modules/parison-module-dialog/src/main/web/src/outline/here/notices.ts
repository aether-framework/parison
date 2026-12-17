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
 * What a colleague took away where the person was, until the person said that it is fine or brought it back.
 *
 * @packageDocumentation
 */

import type { NodeJson } from "../../script/document.ts";
import { innerOfAnswer } from "../../edit/answers.ts";
import { nodeOf, withInner } from "../../edit/place.ts";
import { takenAway } from "../steps.ts";
import type { TakenAway } from "../steps.ts";

/** The most that is told at once; the oldest goes first. */
export const MOST_NOTICES = 5;

/** One thing that was taken away. */
export interface Notice extends TakenAway {
  /** Tells it from the others. */
  readonly id: number;
  /** How many parts went with it. */
  readonly count: number;
  /** The parts as they were, to bring it back from. */
  readonly before: readonly NodeJson[];
}

/** Holds what was taken away around one person. */
export class Notices {
  /** Who is told of a change. */
  private readonly listeners = new Set<() => void>();

  /** What is told now. */
  private list: readonly Notice[] = [];

  /** How many there were. */
  private made = 0;

  /**
   * Returns what is told.
   *
   * @returns the notices, the same list until it changes
   */
  readonly read = (): readonly Notice[] => this.list;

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
   * Compares the conversation with the one the person knows. What is back, whoever brought it, is no longer told.
   *
   * @param before - the parts as the person knows them
   * @param after - the parts now
   * @param at - the key of the row the person is on, or `null`
   */
  follow(before: readonly NodeJson[], after: readonly NodeJson[], at: string | null): void {
    const left = this.list.filter((notice) => takenAway(notice.before, after, notice.answer === undefined ? notice.node : `${notice.node}/${notice.answer}`) !== null);
    const gone = at === null ? null : takenAway(before, after, at);
    if (gone === null) {
      if (left.length !== this.list.length) this.set(left);
      return;
    }
    const count = gone.answer === undefined ? withInner(before, [gone.node]).size - 1 : innerOfAnswer(before, gone.node, gone.answer).size;
    this.set([...left, { ...gone, id: ++this.made, count, before }].slice(-MOST_NOTICES));
  }

  /**
   * Stops telling something.
   *
   * @param id - the notice
   */
  drop(id: number): void {
    this.set(this.list.filter((notice) => notice.id !== id));
  }

  /**
   * Takes a new list and tells everyone.
   *
   * @param list - the notices
   */
  private set(list: readonly Notice[]): void {
    this.list = list;
    for (const listener of [...this.listeners]) listener();
  }
}

/**
 * Finds the part a notice speaks of.
 *
 * @param notice - the notice
 * @returns the part as it was
 */
export function partIn(notice: Notice): NodeJson | undefined {
  return nodeOf(notice.before, notice.node);
}
