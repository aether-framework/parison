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
 * The quality steps of the account screens' background and the rule that walks them, kept free of WebGL so they can be
 * tested on their own.
 *
 * @packageDocumentation
 */

/**
 * One step of a quality ladder: how finely the glass is drawn and how often.
 */
export interface QualityStep {
  /**
   * The drawing buffer's pixels per CSS pixel, before the caps of {@link bufferSize}. The browser scales the buffer up
   * to the canvas's size with smoothing; the glass is soft folds and light, so a buffer of a quarter or less of the
   * size looks nearly the same.
   */
  readonly scale: number;
  /** The noise octaves summed per sample, two or three. */
  readonly octaves: number;
  /** The frames drawn per second. The motion is slow, so a steady 20 or 30 reads as smooth. */
  readonly fps: number;
}

/**
 * A ladder of quality steps, finest first, and the step it starts on.
 */
export interface QualityLadder {
  /** The steps, finest first. */
  readonly steps: readonly QualityStep[];
  /** The index of the step drawn first. */
  readonly start: number;
  /**
   * The frames drawn by one draw call. One means every frame is drawn straight onto the screen; more means the frames
   * are drawn ahead in stacks of this many, read back once and shown one after another, which is what a software
   * renderer needs: it pays a fixed cost for every draw it is handed, however small.
   */
  readonly batch: number;
}

/**
 * The ladder where a graphics card draws: the full picture first, coarser steps only if the card cannot keep up.
 */
export const GPU_LADDER: QualityLadder = {
  steps: [
    { scale: 1, octaves: 3, fps: 30 },
    { scale: 0.75, octaves: 3, fps: 30 },
    { scale: 0.55, octaves: 3, fps: 30 },
    { scale: 0.4, octaves: 2, fps: 30 },
    { scale: 0.25, octaves: 2, fps: 30 },
    { scale: 0.16, octaves: 2, fps: 20 },
  ],
  start: 0,
  batch: 1,
};

/**
 * The ladder where the processor draws: a software renderer such as SwiftShader or llvmpipe, with hardware
 * acceleration turned off or the graphics card blocked.
 *
 * @remarks
 * Every frame is computed on the processor and composited on it too, so the cost is the pixels drawn times the frames
 * per second. The frames are drawn at a quarter of the CSS size each way in three cheap passes and scaled up by the
 * compositor with smoothing, which keeps the folds, their highlights and the light as they are; they are drawn in
 * stacks of sixteen and shown one after another. The ladder starts at 24 frames a second, steady and smooth for motion
 * this slow, and moves a step up or down by what the frames measurably cost.
 */
export const SOFTWARE_LADDER: QualityLadder = {
  steps: [
    { scale: 1 / 3, octaves: 3, fps: 30 },
    { scale: 1 / 4, octaves: 3, fps: 30 },
    { scale: 1 / 4, octaves: 3, fps: 24 },
    { scale: 1 / 4, octaves: 3, fps: 20 },
    { scale: 1 / 5, octaves: 3, fps: 20 },
    { scale: 1 / 6, octaves: 2, fps: 20 },
    { scale: 1 / 8, octaves: 2, fps: 15 },
  ],
  start: 2,
  batch: 16,
};

/**
 * The ladder of a graphics card on a device where the full picture is a poor trade, a small touch screen or very few
 * cores: the steps of {@link GPU_LADDER}, starting lower so the battery is spared until the frames show there is room.
 */
export const ECONOMICAL_LADDER: QualityLadder = { ...GPU_LADDER, start: 3 };

/**
 * Picks the ladder for how the browser draws.
 *
 * @example
 * ```ts
 * ladderFor("software", false) === SOFTWARE_LADDER; // true
 * ladderFor("gpu", true) === ECONOMICAL_LADDER; // true
 * ladderFor("gpu", false) === GPU_LADDER; // true
 * ```
 *
 * @param rendering - how the browser draws
 * @param economical - whether the device should spare its battery or cores even with a graphics card
 * @returns the ladder
 */
export function ladderFor(rendering: "gpu" | "software", economical: boolean): QualityLadder {
  if (rendering === "software") {
    return SOFTWARE_LADDER;
  }
  return economical ? ECONOMICAL_LADDER : GPU_LADDER;
}

/**
 * Upper bound on the device pixel ratio. The glass is soft light without a hard edge anywhere, so pixels beyond one per
 * CSS pixel are not visible in it; on a high-density screen they would only quadruple the work.
 */
const MAX_PIXEL_RATIO = 1;

/**
 * Upper bound on the pixels drawn per frame, about a 1080p screen's. A larger window renders the glass smaller and
 * the browser scales it up, which the soft light hides.
 */
const MAX_PIXELS = 1920 * 1080;

/**
 * Computes the size of the canvas's drawing buffer: the CSS size at the device pixel ratio, capped at one pixel per
 * CSS pixel, scaled by the quality step, and shrunk further when it would exceed about a 1080p screen's pixels or the
 * longest side the graphics driver draws.
 *
 * @example
 * ```ts
 * bufferSize(1440, 900, 2, 1); // { width: 1440, height: 900 }
 * bufferSize(1440, 900, 1, 1 / 6); // { width: 240, height: 150 }
 * bufferSize(3840, 2160, 1, 1); // { width: 1920, height: 1080 }
 * ```
 *
 * @param cssWidth - the canvas's width in CSS pixels
 * @param cssHeight - the canvas's height in CSS pixels
 * @param devicePixelRatio - the device pixels per CSS pixel
 * @param scale - the fraction the quality step renders
 * @param maxSide - the most pixels the driver allows either way; no limit if left out
 * @returns the buffer's width and height, at least one pixel each
 */
export function bufferSize(
  cssWidth: number,
  cssHeight: number,
  devicePixelRatio: number,
  scale: number,
  maxSide = Number.POSITIVE_INFINITY,
): { readonly width: number; readonly height: number } {
  const ratio = Math.min(devicePixelRatio > 0 ? devicePixelRatio : 1, MAX_PIXEL_RATIO) * scale;
  const pixels = cssWidth * ratio * cssHeight * ratio;
  const area = pixels > MAX_PIXELS ? Math.sqrt(MAX_PIXELS / pixels) : 1;
  const fit = Math.min(area, maxSide / Math.max(1, cssWidth * ratio, cssHeight * ratio));
  return {
    width: Math.max(1, Math.round(cssWidth * ratio * fit)),
    height: Math.max(1, Math.round(cssHeight * ratio * fit)),
  };
}

/**
 * How much of the processor or graphics card the background may take: the milliseconds per second its frames may
 * cost, measured as the time a frame takes to finish drawing.
 */
export interface FrameBudget {
  /** Above this the step is too costly and the renderer moves down. */
  readonly high: number;
  /**
   * The step above is taken only while its predicted cost stays below this, so the renderer does not climb to a step
   * it would leave again at once.
   */
  readonly low: number;
}

/**
 * The budget: the frames may keep the renderer busy a tenth of every second at most, and a step up is taken only where
 * it would stay under six hundredths.
 *
 * @remarks
 * The time is wall time from handing a frame over to its being done. A software renderer spreads a frame over its
 * worker threads, so the processor time is a multiple of it, as many as the threads it keeps busy: on a machine with
 * few cores the same frame takes longer and the renderer steps down sooner, which is the point.
 */
export const FRAME_BUDGET: FrameBudget = { high: 100, low: 60 };

/**
 * The budget while the page scrolls in software and every frame is drawn on its own, with the panes where they are.
 *
 * @remarks
 * Such a frame costs several times what a stacked one does, and scrolling lasts moments, so the everyday budget would
 * turn the picture down at every scroll on machines that scroll smoothly. Only a page the drawing keeps busy for two
 * fifths of the time or more moves the renderer down; nothing moves it up meanwhile.
 */
export const SCROLL_BUDGET: FrameBudget = { high: 400, low: 0 };

/**
 * How many measurements the renderer stays away from the finer step after frames came late: half a minute's worth.
 * Lateness is the page's or the browser's doing, so the cost of a frame cannot foretell that the finer step would fit.
 */
export const REST_AFTER_LATE = 60;

/**
 * The longest rest, in measurements, about a quarter of an hour. The rest doubles each time a climb ends in late frames
 * again, so a browser that gives the page too few frames for a step does not move the picture up and down forever.
 */
export const LONGEST_REST = 1920;

/** Consecutive measurements over the budget before the renderer moves a step down. */
export const OVER_BEFORE_DOWN = 2;

/** Consecutive measurements with room to spare before the renderer moves a step up. */
export const UNDER_BEFORE_UP = 6;

/**
 * Where the renderer stands on its ladder, and how many measurements in a row argued for a move.
 */
export interface Pace {
  /** The index of the step drawn. */
  readonly step: number;
  /** Consecutive measurements over the budget. */
  readonly over: number;
  /** Consecutive measurements that left room for the step above. */
  readonly under: number;
  /** The measurements left before the renderer may move up again after late frames. */
  readonly rest: number;
  /** The length of the last rest in measurements; zero if there was none. */
  readonly lastRest: number;
  /** Whether the last move was up. */
  readonly climbed: boolean;
}

/**
 * One measurement of what the frames cost.
 */
export interface FrameSample {
  /** The milliseconds one frame took to finish drawing. */
  readonly costMs: number;
  /**
   * Whether the frames came later than the step's rate asked for, most of the time since the last measurement: the
   * page around the background could not keep up, whatever the frame itself measured.
   */
  readonly late: boolean;
}

/**
 * The first pace on a ladder.
 *
 * @param ladder - the ladder
 * @returns its starting step, with no measurements counted
 */
export function startPace(ladder: QualityLadder): Pace {
  return { step: Math.min(Math.max(ladder.start, 0), ladder.steps.length - 1), over: 0, under: 0, rest: 0, lastRest: 0, climbed: false };
}

/**
 * Predicts what a frame costs on another step, from what it costs on this one: the cost follows the pixels drawn and
 * the octaves summed.
 *
 * @param costMs - the measured cost of one frame on `from`
 * @param from - the step it was measured on
 * @param to - the step to predict
 * @returns the predicted cost of one frame on `to`
 */
export function predictCost(costMs: number, from: QualityStep, to: QualityStep): number {
  return costMs * ((to.scale * to.scale) / (from.scale * from.scale)) * (to.octaves / from.octaves);
}

/**
 * Moves the pace by one measurement: a step down after {@link OVER_BEFORE_DOWN} measurements over the budget or with
 * late frames, a step up after {@link UNDER_BEFORE_UP} measurements in which the step above would stay under the
 * budget's low mark, and otherwise nowhere. The lowest step is never left downward: the background keeps moving at it.
 *
 * After a move down for late frames it rests for {@link REST_AFTER_LATE} measurements before it moves up again, and
 * twice as long as the last time, up to {@link LONGEST_REST}, when it had only just moved up.
 *
 * @example
 * ```ts
 * let pace = startPace(SOFTWARE_LADDER);
 * pace = adapt(pace, { costMs: 9, late: false }, SOFTWARE_LADDER); // 9 ms at 24 fps is 216 ms/s: counted
 * pace = adapt(pace, { costMs: 9, late: false }, SOFTWARE_LADDER); // the second in a row: one step down
 * ```
 *
 * @param pace - where the renderer stands
 * @param sample - what the frames cost
 * @param ladder - the ladder walked
 * @param budget - the budget kept
 * @returns the new pace
 */
export function adapt(pace: Pace, sample: FrameSample, ladder: QualityLadder, budget: FrameBudget = FRAME_BUDGET): Pace {
  const steps = ladder.steps;
  const step = steps[pace.step];
  if (step === undefined) {
    return startPace(ladder);
  }
  const rest = Math.max(0, pace.rest - 1);
  const load = sample.costMs * step.fps;
  if (load > budget.high || sample.late) {
    const over = pace.over + 1;
    if (over >= OVER_BEFORE_DOWN && pace.step + 1 < steps.length) {
      const down = { step: pace.step + 1, over: 0, under: 0, climbed: false };
      if (!sample.late) {
        return { ...down, rest, lastRest: pace.lastRest };
      }
      const length = pace.climbed ? Math.min(LONGEST_REST, Math.max(REST_AFTER_LATE, pace.lastRest * 2)) : Math.max(REST_AFTER_LATE, pace.lastRest);
      return { ...down, rest: length, lastRest: length };
    }
    return { ...pace, over: Math.min(over, OVER_BEFORE_DOWN), under: 0, rest };
  }
  const finer = steps[pace.step - 1];
  if (finer !== undefined && rest === 0 && predictCost(sample.costMs, step, finer) * finer.fps < budget.low) {
    const under = pace.under + 1;
    if (under >= UNDER_BEFORE_UP) {
      return { step: pace.step - 1, over: 0, under: 0, rest, lastRest: pace.lastRest, climbed: true };
    }
    return { ...pace, over: 0, under, rest };
  }
  return { ...pace, over: 0, under: 0, rest };
}
