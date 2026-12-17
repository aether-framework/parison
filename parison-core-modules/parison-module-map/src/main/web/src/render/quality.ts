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
 * The adaptive allowance: how much main-thread time a frame may spend on work beyond composing (stepping animations,
 * patches, baking on the main thread), and how often animations step, adjusted from measured frames.
 *
 * @packageDocumentation
 */

import type { MipLevel } from "./geometry.ts";

/** A step of the ladder. */
export interface QualityStep {
  /** The main-thread milliseconds a frame may spend on extra work. */
  readonly allowance: number;
  /** How much longer than the level's own interval a chunk's animated tiles wait before they step again. */
  readonly stretch: number;
}

/**
 * The ladder, best first. The last step still animates; nothing is ever switched off for speed.
 */
export const QUALITY_LADDER: readonly QualityStep[] = [
  { allowance: 3, stretch: 1 },
  { allowance: 2.5, stretch: 1.5 },
  { allowance: 2, stretch: 2 },
  { allowance: 1.5, stretch: 3 },
  { allowance: 1, stretch: 4 },
  { allowance: 0.75, stretch: 6 },
];

/** The best step. */
const BEST: QualityStep = { allowance: 3, stretch: 1 };

/**
 * The shortest interval between two steps of a chunk's animated tiles at each zoom level, in milliseconds, before the
 * ladder stretches it: near levels keep the tiles' own rate, far ones step at most ten or five times a second.
 */
export const LEVEL_INTERVAL: Readonly<Record<MipLevel, number>> = { 1: 0, 0.5: 0, 0.25: 100, 0.125: 200 };

/** The main-thread time a frame of the renderer should stay under, in milliseconds. */
export const FRAME_WORK_BUDGET = 4;

/** A frame longer than this, from the previous one, counts as late, in milliseconds. */
export const LATE_FRAME = 25;

/** The frames a decision looks back on. */
const WINDOW = 30;

/** The frames in a row that must be comfortable before the ladder climbs. */
const CLIMB_AFTER = 60;

/**
 * The ladder's position, moved by measured frames: down when frames come late or the renderer's own work goes over
 * its budget, up again after a run of comfortable frames (no later than the last, under three quarters of the
 * budget). Down is quick and up is slower, so it settles instead of swinging.
 *
 * A frame is late only when the renderer expected to draw it: the view draws on demand, so a gap after a frame that
 * needed no follower (an idle view, a single repaint) is a pause, not a late frame.
 */
export class QualityLadder {
  /** The current step's index. */
  private index = 0;
  /** The work of the recent frames, in milliseconds. */
  private readonly work: number[] = [];
  /** Whether each recent frame was late. */
  private readonly late: boolean[] = [];
  /** Comfortable frames in a row. */
  private comfortable = 0;
  /** When the previous frame started, or `null`. */
  private last: number | null = null;

  /**
   * Returns the current step.
   *
   * @returns the current step
   */
  get step(): QualityStep {
    return QUALITY_LADDER[this.index] ?? BEST;
  }

  /**
   * Returns the current step's index, 0 for the best.
   *
   * @returns the current step's index, 0 for the best
   */
  get stepIndex(): number {
    return this.index;
  }

  /**
   * Returns the label of the current step, for the canvas's `data-quality`: the allowance and the stretch.
   *
   * @returns the label, such as `5ms@1x`
   */
  label(): string {
    return `${this.step.allowance}ms@${this.step.stretch}x`;
  }

  /**
   * Returns how long a chunk's animated tiles at a level wait between steps.
   *
   * @param level - the zoom level
   * @returns the interval in milliseconds
   */
  interval(level: MipLevel): number {
    const base = LEVEL_INTERVAL[level];
    return base === 0 && this.step.stretch === 1 ? 0 : Math.max(base, 1000 / 60) * this.step.stretch;
  }

  /**
   * Records a frame.
   *
   * @param start - when the frame started, in milliseconds
   * @param work - the main-thread time the renderer spent on it, in milliseconds
   * @param expected - whether the previous frame asked for this one (an animation or baking ran); a gap after a frame
   *   that did not is a pause
   */
  record(start: number, work: number, expected = true): void {
    if (!expected) {
      this.resume();
    }
    // A gap of a quarter second or more is a pause (a hidden tab), not a late frame.
    const gap = this.last === null ? 0 : start - this.last;
    const late = gap > LATE_FRAME && gap < 250;
    this.last = start;
    this.work.push(work);
    this.late.push(late);
    if (this.work.length > WINDOW) {
      this.work.shift();
      this.late.shift();
    }
    const average = this.work.reduce((sum, value) => sum + value, 0) / this.work.length;
    const lateShare = this.late.filter(Boolean).length / this.late.length;
    if (this.work.length >= WINDOW / 2 && (average > FRAME_WORK_BUDGET || lateShare > 0.1)) {
      if (this.index < QUALITY_LADDER.length - 1) {
        this.index++;
      }
      this.reset();
      return;
    }
    if (!late && work < FRAME_WORK_BUDGET * 0.75) {
      this.comfortable++;
      if (this.comfortable >= CLIMB_AFTER && this.index > 0) {
        this.index--;
        this.reset();
      }
    } else {
      this.comfortable = 0;
    }
  }

  /**
   * Forgets the measured frames after a pause, such as a hidden tab, so the pause does not count as a late frame.
   */
  resume(): void {
    this.last = null;
  }

  /**
   * Forgets the window after a move on the ladder, so the next decision measures the new step.
   */
  private reset(): void {
    this.work.length = 0;
    this.late.length = 0;
    this.comfortable = 0;
  }
}
