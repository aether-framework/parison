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
 * The memory the embedded stages of a page share: each one in view gets an equal part, so many small stages never use
 * more than one large one would, down to a least that a stage needs to draw at all.
 *
 * @packageDocumentation
 */

import { DEFAULT_CACHE_BYTES } from "../../render/renderer.ts";

/** The least a stage in view gets, 48 MiB, however many there are. */
export const LEAST_BYTES = 48 * 1024 * 1024;

/** What a stage out of view keeps while another one is in view, 16 MiB. */
export const HIDDEN_BYTES = 16 * 1024 * 1024;

/** The most stages in view that still share the budget; more of them use more than the budget. */
export const MOST_STAGES = DEFAULT_CACHE_BYTES / LEAST_BYTES;

/** What takes a part of the budget: a stage. */
export interface BudgetTaker {
  /**
   * Takes a part.
   *
   * @param bytes - the part in bytes
   */
  readonly setBudget: (bytes: number) => void;
}

/** A budget shared by stages. */
export class SharedBudget {
  /** The memory to share. */
  private readonly total: number;
  /** Tells a developer about too many stages. */
  private readonly warn: (message: string) => void;
  /** The stages, with whether each is in view. */
  private readonly takers = new Map<BudgetTaker, boolean>();
  /** Whether the warning was given since there were last few enough. */
  private warned = false;

  /**
   * Makes a budget.
   *
   * @param total - the memory to share, in bytes
   * @param warn - tells a developer about too many stages
   */
  constructor(total: number, warn: (message: string) => void) {
    this.total = total;
    this.warn = warn;
  }

  /**
   * Lets a stage in, or changes whether it is in view, and shares anew.
   *
   * @param taker - the stage
   * @param visible - whether it is in view
   */
  place(taker: BudgetTaker, visible: boolean): void {
    if (this.takers.get(taker) !== visible) {
      this.takers.set(taker, visible);
      this.share();
    }
  }

  /**
   * Lets a stage go and shares its part among the others.
   *
   * @param taker - the stage
   */
  leave(taker: BudgetTaker): void {
    if (this.takers.delete(taker)) {
      this.share();
    }
  }

  /**
   * Gives every stage its part, the smaller ones first so that the sum never rises above the budget on the way.
   */
  private share(): void {
    const visible = [...this.takers.values()].filter(Boolean).length;
    const part = Math.max(LEAST_BYTES, Math.floor(this.total / Math.max(1, visible)));
    for (const [taker, shown] of this.takers) {
      if (!shown) {
        // A stage alone on the page keeps its images while it is scrolled away: nobody else needs the memory.
        taker.setBudget(visible === 0 ? part : HIDDEN_BYTES);
      }
    }
    for (const [taker, shown] of this.takers) {
      if (shown) {
        taker.setBudget(part);
      }
    }
    if (visible <= MOST_STAGES) {
      this.warned = false;
    } else if (!this.warned) {
      this.warned = true;
      this.warn(`${String(visible)} map stages are in view at once; above ${String(MOST_STAGES)} they use more memory than one map editor. Show fewer, or a picture where nothing moves.`);
    }
  }
}

/** The budget of the page's embedded stages; the map editor's own view has its own. */
export const STAGE_BUDGET = new SharedBudget(DEFAULT_CACHE_BYTES, (message) => console.warn(message));
