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
 * The render loop of the account screens' background, with the quality steps that keep it affordable.
 *
 * @packageDocumentation
 */

import {
  adapt,
  bufferSize,
  FRAME_BUDGET,
  SCROLL_BUDGET,
  startPace,
  type FrameBudget,
  type FrameSample,
  type Pace,
  type QualityLadder,
  type QualityStep,
} from "@/components/background/glassQuality";
import { createPainter, type FrostPane, type PaintRequest } from "@/components/background/glassPainter";

/**
 * How often the renderer measures what a frame costs. Each measurement waits for one frame to finish drawing, which
 * holds the page for that frame's time, so it is taken twice a second rather than on every frame.
 */
const SAMPLE_INTERVAL_MS = 500;

/**
 * A frame that comes this much later than its step's rate asked for counts as late: the device could not deliver it
 * in time, rather than the loop choosing to wait.
 */
const LATE_FACTOR = 1.45;

/**
 * How early a frame may come and still be drawn, in milliseconds. The browser's frames do not land exactly on the
 * rate's interval; without the slack, 30 frames per second on a 60 Hz screen would often wait a third frame.
 */
const PACING_SLACK_MS = 4;

/**
 * The most the background moves on between two frames, in milliseconds. After a longer wait, a busy page or a machine
 * that slept, it goes on from the frame it showed instead of leaping to where it would have been.
 */
const LONGEST_ADVANCE_MS = 150;

/**
 * A single gap between two frames longer than this, in milliseconds, is the machine's sleep or the browser's, and says
 * nothing about what the frames cost. A second one in a row does.
 */
const SLEEP_MS = 1000;

/**
 * The moment shown by a background that is held before it ever moved, in seconds, chosen so the still frame is not the
 * degenerate composition at zero. The pre-rendered still image shows the same moment.
 */
const STILL_TIME_SECONDS = 12;

/**
 * The longest side of a texture every WebGL 2 context offers, taken where the context does not tell its own.
 */
const LEAST_MAX_SIDE = 2048;

/**
 * How long after the panes, the palette or the size last changed the frames are drawn one at a time instead of in
 * stacks, in milliseconds. A stack is drawn well ahead with the panes where they were, so while they move, as they do
 * when the page scrolls, every frame is drawn for the moment it shows.
 */
const SETTLE_MS = 150;

/**
 * How long the third noise octave takes to fade in or out when a quality step asks for more or fewer of them, in
 * seconds. It shapes the folds, so switching it at once would make the whole picture jump.
 */
const DETAIL_FADE_SECONDS = 2;

/**
 * A running background render loop.
 */
export interface GlassRenderer {
  /** Stops the loop and releases the WebGL resources. */
  dispose: () => void;
  /**
   * Switches between the night and the day palette; a held background is drawn again at the moment it shows.
   *
   * @param day - `true` for the pale palette of the light theme
   */
  setDay: (day: boolean) => void;
  /**
   * Holds the background on the frame it shows, or lets it move on from there. A background held before it ever moved
   * is drawn once, at a moment chosen for a still.
   *
   * @param paused - `true` to hold it
   */
  setPaused: (paused: boolean) => void;
  /**
   * Tells the renderer where the glass panes over it lie, so it paints their frost under them; a renderer that does
   * not paint frost ignores it.
   *
   * @param panes - the panes, in CSS pixels from the canvas's top left corner
   */
  setPanes: (panes: readonly GlassPane[]) => void;
  /**
   * Whether the renderer paints the panes' frost into the background itself, so the panes need no backdrop filter
   * over it.
   */
  readonly frosts: boolean;
}

/**
 * A glass pane over the background, in CSS pixels from the canvas's top left corner.
 */
export interface GlassPane {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
  /** The radius of the rounded corners. */
  readonly radius: number;
  /**
   * The tint of a tile that lies behind a pane, red, green, blue and opacity from zero to one, painted into the
   * background with its frost so the pane over it blurs it; `null` for a pane that draws its own fill.
   */
  readonly tint: readonly [number, number, number, number] | null;
}

/**
 * The frost of the panes over the background: what their backdrop filter would do.
 */
export interface GlassFrost {
  /** The blur's standard deviation in CSS pixels, as `blur()` takes it. */
  readonly blur: number;
  /** The saturation, as `saturate()` takes it. */
  readonly saturation: number;
}

/**
 * The options of {@link createGlassRenderer}.
 */
export interface GlassRendererOptions {
  /**
   * Called when the background cannot be rendered: the shader was rejected by a context that came back after a loss,
   * or the graphics driver refused everything there is to draw into, or a frame could not be brought onto the canvas
   * and none had been. The caller is expected to show the still image instead. A slow device never leads here; the renderer keeps
   * moving on its lowest quality step.
   */
  onUnsupported: () => void;
  /**
   * Called with `true` when the canvas went blank because the browser took its WebGL context away, as it does when the
   * graphics driver restarts, and with `false` once the context came back and the canvas is drawn again. The caller is
   * expected to show the still image in between. Where the canvas keeps its last frame meanwhile, it is not called.
   *
   * @param blank - whether the canvas is blank
   */
  onBlank?: (blank: boolean) => void;
  /** Whether to start with the pale palette of the light theme. */
  day: boolean;
  /** The quality steps the renderer walks, and the one it starts on. */
  ladder: QualityLadder;
  /** The frost painted under the panes, where the renderer paints it. */
  frost: GlassFrost;
}

/**
 * What one draw renders: a stack of frames of one size, starting at a time and a frame step apart.
 */
interface Stack {
  /** The time of the first frame, in seconds since the background started moving. */
  readonly start: number;
  /** The seconds between two frames. */
  readonly step: number;
  /** The number of frames. */
  readonly count: number;
  /** The width of one frame in pixels. */
  readonly width: number;
  /** The height of one frame in pixels. */
  readonly height: number;
}

/**
 * A stack read back from the software renderer, ready to be shown frame by frame.
 */
interface ReadyStack extends Stack {
  /**
   * The frames, from the first to the last, turned the right way up and scaled to the canvas; a frame is `null` once
   * it was shown or skipped, since showing it hands it over to the canvas.
   */
  readonly frames: (ImageBitmap | null)[];
}

/**
 * A stack drawn and being read back, not yet finished.
 */
interface PendingStack extends Stack {
  /** The fence that signals when the drawing and the read are done. */
  readonly sync: WebGLSync;
  /**
   * When it was handed to the renderer, in milliseconds on the page's clock; `null` if the time it takes says nothing
   * about the step the renderer is on, because the step changed or the loop stood still since.
   */
  readonly submittedAt: number | null;
}

/**
 * A change of the third noise octave's weight over time.
 */
interface Fade {
  /** The moment it starts, in seconds. */
  readonly since: number;
  /** The weight it starts from. */
  readonly from: number;
  /** The weight it ends on. */
  readonly to: number;
}

/**
 * Returns the moment a stack's last frame has been shown for its whole time, which is where the next stack starts.
 *
 * @param stack - the stack
 * @returns the moment, in seconds
 */
function endOf(stack: Stack): number {
  return stack.start + stack.step * stack.count;
}

/**
 * Tells whether two lists of panes are the same, to the CSS pixel.
 *
 * @param a - one list
 * @param b - the other
 * @returns `true` if they list the same panes in the same order
 */
export function samePanes(a: readonly GlassPane[], b: readonly GlassPane[]): boolean {
  return (
    a.length === b.length &&
    a.every((pane, index) => {
      const other = b[index];
      return (
        other !== undefined &&
        Math.round(pane.x) === Math.round(other.x) &&
        Math.round(pane.y) === Math.round(other.y) &&
        Math.round(pane.width) === Math.round(other.width) &&
        Math.round(pane.height) === Math.round(other.height) &&
        Math.round(pane.radius) === Math.round(other.radius) &&
        String(pane.tint) === String(other.tint)
      );
    })
  );
}

/** The attributes of the background's WebGL context: no alpha, depth, stencil or smoothing, and the frugal adapter. */
const CONTEXT_ATTRIBUTES: WebGLContextAttributes = {
  alpha: false,
  antialias: false,
  depth: false,
  stencil: false,
  preserveDrawingBuffer: false,
  powerPreference: "low-power",
};

/**
 * Makes the WebGL 2 context the stacks are drawn with, away from the page: on an offscreen canvas where the browser
 * offers WebGL 2 there, on a canvas outside the document otherwise.
 *
 * @returns the context and its canvas, or `null` if neither offers WebGL 2
 */
function stackContext(): { readonly gl: WebGL2RenderingContext; readonly target: HTMLCanvasElement | OffscreenCanvas } | null {
  if (typeof OffscreenCanvas === "function") {
    const offscreen = new OffscreenCanvas(1, 1);
    const gl = offscreen.getContext("webgl2", CONTEXT_ATTRIBUTES);
    if (gl !== null) {
      return { gl, target: offscreen };
    }
  }
  const detached = document.createElement("canvas");
  const gl = detached.getContext("webgl2", CONTEXT_ATTRIBUTES);
  return gl === null ? null : { gl, target: detached };
}

/**
 * Returns a function that turns one frame read back from WebGL into a bitmap at once, the right way up. The frost a
 * frame carries has to reach the screen together with the scroll that moved its pane, and a bitmap made the usual way
 * arrives a few frames later.
 *
 * @returns the function, or `null` where the browser has no offscreen 2D canvas to make the bitmap with
 */
function instantBitmaps(): ((pixels: Uint8ClampedArray<ArrayBuffer>, width: number, height: number) => ImageBitmap) | null {
  const canvas = typeof OffscreenCanvas === "function" ? new OffscreenCanvas(1, 1) : null;
  const context = canvas?.getContext("2d", { alpha: false }) ?? null;
  if (canvas === null || context === null) {
    return null;
  }
  return (pixels, width, height) => {
    canvas.width = width;
    canvas.height = height;
    const image = new ImageData(width, height);
    const rowBytes = width * 4;
    for (let row = 0; row < height; row++) {
      image.data.set(pixels.subarray(row * rowBytes, (row + 1) * rowBytes), (height - 1 - row) * rowBytes);
    }
    context.putImageData(image, 0, 0);
    return canvas.transferToImageBitmap();
  };
}

/**
 * Starts rendering the background into a canvas.
 *
 * @remarks
 * Returns null when the device offers no WebGL 2 context or rejects the shader; the caller then shows the still image.
 * A context a software renderer draws is used like any other; the ladder it is given keeps it cheap there.
 *
 * On a ladder that draws one frame per call, the canvas is the WebGL canvas and every frame is drawn straight onto
 * it. On a ladder that draws stacks, the canvas shows the frames through a 2D context: the WebGL context draws the
 * next stack of frames into a canvas of its own, reads it back without waiting for it, and the frames are put on the
 * canvas one after another while the stack after them is drawn. A software renderer pays a fixed cost for every draw
 * it is handed, mostly its worker threads waking and spinning, so a stack of sixteen costs it about a sixteenth. While
 * the panes, the palette or the size change, frames are drawn one at a time for the moment they show.
 *
 * The frames of the stacks follow on each other without a gap: where the next stack is not back in time, the background
 * waits on the last frame and goes on from there, and a new quality step begins where the frames already drawn end.
 *
 * A driver that refuses the float targets of the three passes gets the one pass; one that refuses that too gets the
 * still image from the caller.
 *
 * When the browser takes the WebGL context away, the renderer waits and goes on once it is given back.
 *
 * Twice a second the renderer measures what its frames cost and walks its ladder to stay within the frame budget, a
 * step down when the frames cost too much or come late, a step up when the finer step would fit.
 *
 * @param canvas - the canvas to draw into; its CSS size decides the resolution
 * @param options - what to do when the background cannot be rendered, the palette and the quality ladder
 * @returns the running renderer, or `null` if WebGL 2 or the shader is not available
 */
export function createGlassRenderer(
  canvas: HTMLCanvasElement,
  options: GlassRendererOptions,
): GlassRenderer | null {
  const ladder: QualityLadder = options.ladder;
  const stacked = ladder.batch > 1;
  const view = stacked ? canvas.getContext("bitmaprenderer") : null;
  if (stacked && view === null) {
    return null;
  }
  const context = stacked ? stackContext() : { gl: canvas.getContext("webgl2", CONTEXT_ATTRIBUTES), target: canvas };
  if (context === null || context.gl === null) {
    return null;
  }
  const { gl, target } = context;

  const firstPainter = createPainter(gl, stacked);
  if (firstPainter === null) {
    return null;
  }
  let painter = firstPainter;
  let readBuffer = stacked ? gl.createBuffer() : null;
  let readBufferBytes = 0;
  const maxSide = Number(gl.getParameter(gl.MAX_TEXTURE_SIZE)) || LEAST_MAX_SIDE;
  let day = options.day;

  let pace: Pace = startPace(ladder);
  let disposed = false;
  let animationFrame = 0;
  let lastFrameAt = 0;
  let moved = false;
  let presented = false;
  let blank = false;
  let slept = false;
  let paused = false;
  let lastElapsed = 0;
  let onScreen = true;

  let sampledAt = 0;
  let framesSinceSample = 0;
  let lateSinceSample = 0;
  let workSinceSample = 0;
  let stillWorkSinceSample = 0;
  let settling = false;

  let shown: ReadyStack | null = null;
  let queued: ReadyStack | null = null;
  let pending: PendingStack | null = null;
  let shownFrame = -1;
  let panes: readonly GlassPane[] = [];
  let converting: Stack | null = null;
  let stackCostMs: number | null = null;
  let stackGeneration = 0;
  let lost = false;
  let changedAt = performance.now();
  let lastStillAt = Number.NEGATIVE_INFINITY;
  let lastStill = 0;
  const instantBitmap = stacked ? instantBitmaps() : null;
  let stillConverting = false;
  let stillWanted: number | null = null;
  const firstDetail = (ladder.steps[pace.step]?.octaves ?? 3) > 2 ? 1 : 0;
  let fade: Fade = { since: 0, from: firstDetail, to: firstDetail };
  let fadeBefore = fade;

  /**
   * Writes the step the renderer is on onto the canvas as `data-quality`, its scale and frame rate (`0.25@24`), so it
   * can be read off the element.
   */
  const markQuality = () => {
    canvas.dataset.quality = `${Math.round(level().scale * 1000) / 1000}@${level().fps}`;
  };

  /**
   * Returns the quality step the renderer is on.
   *
   * @returns the step
   */
  const level = (): QualityStep =>
    ladder.steps[pace.step] ?? ladder.steps[ladder.steps.length - 1] ?? { scale: 0.25, octaves: 2, fps: 20 };

  /**
   * Returns the weight of the third noise octave at a moment, on its way to what the step asks for.
   *
   * @param elapsed - the moment, in seconds
   * @returns the weight, from zero to one
   */
  const detailAt = (elapsed: number): number => {
    const { since, from, to } = elapsed < fade.since ? fadeBefore : fade;
    const way = Math.min(1, Math.max(0, (elapsed - since) / DETAIL_FADE_SECONDS));
    return from + (to - from) * way;
  };

  /**
   * Returns the moment the background shows now: a little past the last frame while it moves, or the one it is held at.
   *
   * @returns the moment, in seconds
   */
  const currentElapsed = (): number => {
    if (animationFrame === 0 || lastFrameAt === 0) {
      return lastElapsed;
    }
    return lastElapsed + Math.min(Math.max(0, performance.now() - lastFrameAt), 1000 / level().fps) / 1000;
  };

  /**
   * Paints with the painter at hand. If the driver refuses it a target it needs, the one pass takes over; if that
   * cannot paint either, the caller is told that the background cannot be rendered.
   *
   * @param request - what to paint
   * @returns whether it was painted
   */
  const paint = (request: PaintRequest): boolean => {
    if (painter.paint(request)) {
      return true;
    }
    if (gl.isContextLost()) {
      // The loss is announced in a moment and dealt with there.
      return false;
    }
    const plain = painter.passes === 3 ? createPainter(gl, stacked, true) : null;
    if (plain !== null) {
      painter.dispose();
      painter = plain;
      if (painter.paint(request)) {
        return true;
      }
    }
    options.onUnsupported();
    return false;
  };

  /**
   * Draws a stack of frames with the WebGL context, sized for the step the renderer is on. The stack holds fewer
   * frames than asked for where they would grow taller than the driver allows, as on a tall or very large window.
   *
   * @param start - the time of the first frame
   * @param step - the seconds between two frames
   * @param most - the number of frames, at most
   * @returns the stack drawn, or `null` if it could not be drawn
   */
  const drawStack = (start: number, step: number, most: number): Stack | null => {
    const size = bufferSize(canvas.clientWidth, canvas.clientHeight, window.devicePixelRatio || 1, level().scale, maxSide);
    // Stacked frames have an even height, so the frost's half-size frames line up with them. They are painted into
    // textures; only frames painted straight into the context's canvas size it.
    const height = stacked ? Math.max(2, size.height + (size.height % 2)) : size.height;
    const count = Math.max(1, Math.min(most, Math.floor(maxSide / height)));
    if (!painter.frosts && (target.width !== size.width || target.height !== height * count)) {
      target.width = size.width;
      target.height = height * count;
    }
    // The panes, from CSS pixels measured down from the top to the frame's pixels measured up from the bottom.
    const across = size.width / Math.max(1, canvas.clientWidth);
    const up = height / Math.max(1, canvas.clientHeight);
    const frost: FrostPane[] = panes.map((pane) => ({
      x: pane.x * across,
      y: (canvas.clientHeight - pane.y - pane.height) * up,
      width: pane.width * across,
      height: pane.height * up,
      radius: pane.radius * across,
      tint: pane.tint,
    }));
    const detail = detailAt(start);
    const detailStep = count > 1 ? (detailAt(start + step * (count - 1)) - detail) / (count - 1) : 0;
    const painted = paint({
      time: start,
      step,
      count,
      width: size.width,
      height,
      octaves: detail > 0 || detailStep > 0 ? 3 : 2,
      detail,
      detailStep,
      day,
      frost,
      frostBlur: options.frost.blur * across,
      frostSaturation: options.frost.saturation,
    });
    return painted ? { start, step, count, width: size.width, height } : null;
  };

  /**
   * Draws one frame straight onto the canvas.
   *
   * @param elapsedSeconds - the time to draw
   */
  const drawFrame = (elapsedSeconds: number) => {
    presented = drawStack(elapsedSeconds, 0, 1) !== null || presented;
  };

  /**
   * Draws a stack and starts reading it back without waiting for it.
   *
   * @param start - the time of the first frame
   * @param count - the number of frames, at most
   */
  const submitStack = (start: number, count: number) => {
    const began = performance.now();
    const stack = drawStack(start, 1 / level().fps, count);
    if (stack === null) {
      return;
    }
    const bytes = stack.width * stack.height * stack.count * 4;
    gl.bindBuffer(gl.PIXEL_PACK_BUFFER, readBuffer);
    if (bytes !== readBufferBytes) {
      gl.bufferData(gl.PIXEL_PACK_BUFFER, bytes, gl.STREAM_READ);
      readBufferBytes = bytes;
    }
    gl.readPixels(0, 0, stack.width, stack.height * stack.count, gl.RGBA, gl.UNSIGNED_BYTE, 0);
    gl.bindBuffer(gl.PIXEL_PACK_BUFFER, null);
    const sync = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0);
    gl.flush();
    pending = sync === null ? null : { ...stack, sync, submittedAt: began };
    workSinceSample += performance.now() - began;
  };

  /**
   * Turns frames read back from the software renderer into bitmaps the canvas can show, the right way up: WebGL reads
   * rows bottom up. They stay at the stack's small size; the compositor scales the canvas up with smoothing.
   *
   * @param pixels - the frames' pixels, one frame after another
   * @param stack - the stack they belong to
   * @returns the bitmaps, in the stack's order
   */
  const toBitmaps = (pixels: Uint8ClampedArray<ArrayBuffer>, stack: Stack): Promise<ImageBitmap[]> => {
    const frameBytes = stack.width * stack.height * 4;
    const conversions: Promise<ImageBitmap>[] = [];
    for (let index = 0; index < stack.count; index++) {
      const image = new ImageData(pixels.subarray(index * frameBytes, (index + 1) * frameBytes), stack.width, stack.height);
      conversions.push(
        createImageBitmap(image, { imageOrientation: "flipY" }),
      );
    }
    return Promise.all(conversions);
  };

  /**
   * Takes the pending stack once the software renderer is done with it, and starts turning it into bitmaps.
   */
  const collectStack = () => {
    const stack = pending;
    if (stack === null) {
      return;
    }
    const status = gl.clientWaitSync(stack.sync, 0, 0);
    if (status !== gl.ALREADY_SIGNALED && status !== gl.CONDITION_SATISFIED) {
      return;
    }
    const began = performance.now();
    gl.deleteSync(stack.sync);
    // What one frame of the stack cost the software renderer: the time it took to finish the stack, shared by its
    // frames. The fence is looked at once per animation frame, so this errs a little high, never low.
    if (stack.submittedAt !== null) {
      stackCostMs = (began - stack.submittedAt) / stack.count;
    }
    pending = null;
    const pixels = new Uint8ClampedArray(stack.width * stack.height * 4 * stack.count);
    gl.bindBuffer(gl.PIXEL_PACK_BUFFER, readBuffer);
    gl.getBufferSubData(gl.PIXEL_PACK_BUFFER, 0, pixels);
    gl.bindBuffer(gl.PIXEL_PACK_BUFFER, null);
    if (gl.isContextLost()) {
      return;
    }
    const generation = stackGeneration;
    const done: Stack = { start: stack.start, step: stack.step, count: stack.count, width: stack.width, height: stack.height };
    converting = done;
    void toBitmaps(pixels, done).then(
      (bitmaps) => {
        if (generation !== stackGeneration || disposed) {
          bitmaps.forEach((bitmap) => bitmap.close());
          return;
        }
        converting = null;
        queued = { ...done, frames: bitmaps };
      },
      () => {
        if (generation === stackGeneration) {
          converting = null;
        }
      },
    );
    workSinceSample += performance.now() - began;
  };

  /**
   * Lets go of a stack's frames that were not shown.
   *
   * @param stack - the stack, or `null`
   */
  const closeStack = (stack: ReadyStack | null) => {
    stack?.frames.forEach((bitmap) => bitmap?.close());
  };

  /**
   * Forgets every stack drawn, so the next frame draws afresh: after the palette, the size or the step changed.
   */
  const dropStacks = () => {
    if (pending !== null) {
      gl.deleteSync(pending.sync);
      pending = null;
    }
    stackGeneration += 1;
    converting = null;
    closeStack(queued);
    closeStack(shown);
    queued = null;
    shown = null;
    shownFrame = -1;
  };

  /**
   * Hands one frame of a stack to the canvas, and lets go of the frames skipped before it.
   *
   * @param stack - the stack
   * @param index - the frame's index in it
   */
  const showFrame = (stack: ReadyStack, index: number) => {
    const bitmap = stack.frames[index];
    if (view === null || bitmap === null || bitmap === undefined) {
      return;
    }
    const began = performance.now();
    for (let skipped = Math.max(0, shownFrame + 1); skipped < index; skipped++) {
      stack.frames[skipped]?.close();
      stack.frames[skipped] = null;
    }
    view.transferFromImageBitmap(bitmap);
    presented = true;
    stack.frames[index] = null;
    shownFrame = index;
    workSinceSample += performance.now() - began;
  };

  /**
   * Forgets what a stacked frame costs, and takes no measure of the stack being drawn: the step changed, or the loop
   * stood still. The next stack handed over is measured again.
   */
  const forgetCost = () => {
    stackCostMs = null;
    if (pending !== null) {
      pending = { ...pending, submittedAt: null };
    }
  };

  /**
   * Shows the frame of the moment the background is at, drawing the stacks ahead of it as they are needed. Where the
   * frames shown ran out before the next ones are back, the moment waits for them.
   *
   * @returns `false` when the stack shown ran out before the next one was drawn
   */
  const showStacked = (): boolean => {
    if (settling || !presented) {
      // A pane that moved was drawn with its moment already; a second frame beside it would never be seen.
      if (performance.now() - lastStillAt >= 1000 / level().fps - PACING_SLACK_MS) {
        drawStill(lastElapsed);
      }
      return true;
    }
    collectStack();
    const covers = (stack: Stack): boolean => lastElapsed >= stack.start && lastElapsed < endOf(stack);
    if (queued !== null && (shown === null || !covers(shown))) {
      if (!covers(queued)) {
        lastElapsed = queued.start;
      }
      closeStack(shown);
      shown = queued;
      queued = null;
      shownFrame = -1;
    }
    const current = shown;
    if (current === null || !covers(current)) {
      if (pending === null && converting === null) {
        submitStack(current === null ? lastElapsed : endOf(current), ladder.batch);
      }
      const next: Stack | null = pending ?? converting;
      lastElapsed = next?.start ?? lastElapsed;
      // The first stack, or the first after the stacks were dropped, is on its way; waiting for it is not lateness.
      return current === null;
    }
    // The next stack is drawn once half of the frames shown are used up, so it is back before they run out.
    if (pending === null && converting === null && queued === null && (lastElapsed - current.start) / current.step >= current.count / 2) {
      submitStack(endOf(current), ladder.batch);
    }
    const index = Math.min(current.count - 1, Math.floor((lastElapsed - current.start) / current.step));
    if (index > shownFrame) {
      showFrame(current, index);
    }
    return true;
  };

  /**
   * Draws a moment at once and on its own: a frozen, paused or repainted frame, or one drawn while the panes move.
   * Off the screen the frame becomes a bitmap first. Where that takes a while, a moment asked for meanwhile is drawn
   * right after, so the frame shown last is always of the newest state, and a steady run of changes still shows frames
   * on the way.
   *
   * @param elapsedSeconds - the moment
   */
  const drawStill = (elapsedSeconds: number) => {
    if (disposed || lost) {
      return;
    }
    if (!stacked) {
      drawFrame(elapsedSeconds);
      return;
    }
    if (stillConverting) {
      stillWanted = elapsedSeconds;
      return;
    }
    dropStacks();
    const began = performance.now();
    lastStillAt = began;
    const stack = drawStack(elapsedSeconds, 0, 1);
    if (stack === null) {
      return;
    }
    const pixels = new Uint8ClampedArray(stack.width * stack.height * 4);
    gl.readPixels(0, 0, stack.width, stack.height, gl.RGBA, gl.UNSIGNED_BYTE, pixels);
    if (gl.isContextLost()) {
      return;
    }
    if (instantBitmap !== null) {
      view?.transferFromImageBitmap(instantBitmap(pixels, stack.width, stack.height));
      presented = true;
      stillWorkSinceSample += performance.now() - began;
      return;
    }
    stillWorkSinceSample += performance.now() - began;
    const drawnDay = day;
    stillConverting = true;
    const finish = (bitmap: ImageBitmap | undefined) => {
      stillConverting = false;
      const wanted = stillWanted;
      stillWanted = null;
      // A stack that is already moving on, or the other palette, is newer than this frame.
      if (disposed || view === null || shown !== null || drawnDay !== day) {
        bitmap?.close();
      } else if (bitmap !== undefined) {
        view.transferFromImageBitmap(bitmap);
        presented = true;
      } else if (!presented) {
        // Not one frame ever reached the canvas, so it would stay empty.
        options.onUnsupported();
        return;
      }
      if (wanted !== null) {
        drawStill(wanted);
      }
    };
    void toBitmaps(pixels, stack).then(
      (bitmaps) => finish(bitmaps[0]),
      // A frame that cannot become a bitmap leaves the one shown; the next draw tries again.
      () => finish(undefined),
    );
  };

  /**
   * Redraws the moment shown after the panes, the palette or the size changed, before the browser paints the change
   * where it can, and keeps the frames single until the changes settle.
   */
  const redraw = () => {
    changedAt = performance.now();
    lastStill = currentElapsed();
    drawStill(lastStill);
  };

  /**
   * Draws one frame straight onto the canvas and waits for it, which tells what a frame of this step costs.
   *
   * @param elapsedSeconds - the time to draw
   * @returns the milliseconds the frame took
   */
  const drawMeasured = (elapsedSeconds: number): number => {
    const before = performance.now();
    drawFrame(elapsedSeconds);
    // Reading a pixel waits for the frame; a finish alone may return before the frame is drawn.
    gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, probePixel);
    return performance.now() - before;
  };
  const probePixel = new Uint8Array(4);

  const stop = () => {
    if (animationFrame !== 0) {
      cancelAnimationFrame(animationFrame);
      animationFrame = 0;
      // The frame a moving pane was drawn with may lie a moment ahead; the background goes on from there, not before it.
      lastElapsed = Math.max(lastElapsed, lastStill);
    }
  };

  /**
   * Starts counting the frames anew, after a measurement or where the frames before say nothing about the ones to come.
   *
   * @param now - the frame's time, or zero to start with the next frame
   */
  const restartMeasurement = (now: number) => {
    sampledAt = now;
    framesSinceSample = 0;
    lateSinceSample = 0;
    workSinceSample = 0;
    stillWorkSinceSample = 0;
  };

  /**
   * Moves the pace by a measurement of what the frames cost since the last one, and starts the next.
   *
   * @param now - the frame's time
   * @param measured - the measurement
   * @param budget - the budget the frames have to keep
   */
  const sample = (now: number, measured: FrameSample, budget: FrameBudget) => {
    const before = pace.step;
    pace = adapt(pace, measured, ladder, budget);
    if (pace.step !== before) {
      // The frames drawn ahead are still shown, so the third octave fades from where they end.
      const drawn = [shown, queued, pending, converting].map((stack) => (stack === null ? 0 : endOf(stack)));
      const since = Math.max(lastElapsed, ...drawn);
      const to = level().octaves > 2 ? 1 : 0;
      if (to !== fade.to) {
        const next = { since, from: detailAt(since), to };
        fadeBefore = fade;
        fade = next;
      }
      forgetCost();
      markQuality();
    }
    restartMeasurement(now);
  };

  /**
   * Tells whether most frames since the last measurement came late.
   *
   * @returns `true` if more than half did
   */
  const mostlyLate = (): boolean => framesSinceSample > 0 && lateSinceSample * 2 > framesSinceSample;

  const frame = (now: number) => {
    if (disposed) {
      return;
    }
    animationFrame = requestAnimationFrame(frame);

    const interval = 1000 / level().fps;
    const gap = lastFrameAt === 0 ? 0 : now - lastFrameAt;
    if (lastFrameAt !== 0 && gap < interval - PACING_SLACK_MS) {
      return;
    }
    const woke = gap > SLEEP_MS && !slept;
    slept = gap > SLEEP_MS;
    const late = gap > interval * LATE_FACTOR && !woke;
    lastFrameAt = now;
    lastElapsed = Math.max(lastElapsed + Math.min(gap, LONGEST_ADVANCE_MS) / 1000, lastStill);
    moved = true;

    const changing = stacked && performance.now() - changedAt < SETTLE_MS;
    if (woke) {
      forgetCost();
    }
    if (sampledAt === 0 || woke || changing !== settling) {
      restartMeasurement(now);
    }
    settling = changing;
    framesSinceSample += 1;

    if (stacked) {
      const onTime = showStacked();
      if (late || !onTime) {
        lateSinceSample += 1;
      }
      const since = now - sampledAt;
      if (since < SAMPLE_INTERVAL_MS) {
        return;
      }
      if (settling) {
        // Frames drawn one at a time are drawn as often as the panes move, not as often as the step asks for.
        sample(now, { costMs: (stillWorkSinceSample * 1000) / since / level().fps, late: false }, SCROLL_BUDGET);
      } else if (stackCostMs !== null) {
        sample(now, { costMs: stackCostMs + workSinceSample / framesSinceSample, late: mostlyLate() }, FRAME_BUDGET);
      }
      return;
    }
    if (late) {
      lateSinceSample += 1;
    }
    if (now - sampledAt < SAMPLE_INTERVAL_MS) {
      drawFrame(lastElapsed);
      return;
    }
    sample(now, { costMs: drawMeasured(lastElapsed), late: mostlyLate() }, FRAME_BUDGET);
  };

  const start = () => {
    if (disposed || lost || paused || !onScreen || document.visibilityState === "hidden" || animationFrame !== 0) {
      return;
    }
    // The background moves on from the frame it held (paused, hidden or out of sight), and the gap is neither motion
    // nor a late frame.
    lastFrameAt = 0;
    restartMeasurement(0);
    forgetCost();
    animationFrame = requestAnimationFrame(frame);
  };

  const onVisibilityChange = () => {
    if (document.visibilityState === "hidden") {
      stop();
    } else {
      start();
    }
  };

  const onContextLost = (event: Event) => {
    // Without this the browser would never give the context back.
    event.preventDefault();
    stop();
    lost = true;
    dropStacks();
    if (!stacked || !presented) {
      blank = true;
      options.onBlank?.(true);
    }
  };

  const onContextRestored = () => {
    // The context comes back empty: its programs, textures and buffers went with the loss.
    const again = createPainter(gl, stacked);
    if (again === null) {
      options.onUnsupported();
      return;
    }
    painter = again;
    readBuffer = stacked ? gl.createBuffer() : null;
    readBufferBytes = 0;
    lost = false;
    redraw();
    start();
    if (blank) {
      blank = false;
      options.onBlank?.(false);
    }
  };

  const resizeObserver = new ResizeObserver(() => {
    // The frame shown was drawn for the old size and would be stretched. The observer runs before the browser paints,
    // so a frame drawn here is the one painted at the new size.
    if (presented) {
      redraw();
    }
  });
  resizeObserver.observe(canvas);
  target.addEventListener("webglcontextlost", onContextLost);
  target.addEventListener("webglcontextrestored", onContextRestored);

  // A canvas scrolled out of sight draws nothing; it moves on from where it stopped once it shows again.
  const visibilityObserver =
    typeof IntersectionObserver === "function"
      ? new IntersectionObserver((entries) => {
          const entry = entries[entries.length - 1];
          if (entry === undefined) {
            return;
          }
          onScreen = entry.isIntersecting;
          if (onScreen) {
            start();
          } else {
            stop();
          }
        })
      : null;
  visibilityObserver?.observe(canvas);

  markQuality();
  document.addEventListener("visibilitychange", onVisibilityChange);
  start();

  return {
    frosts: stacked && painter.frosts,
    setPanes: (next) => {
      if (disposed || samePanes(panes, next)) {
        return;
      }
      panes = next;
      if (!stacked || !painter.frosts) {
        return;
      }
      // The frame shown and the ones drawn ahead carry the panes where they were.
      redraw();
    },
    setDay: (next) => {
      if (next === day) {
        return;
      }
      day = next;
      redraw();
    },
    setPaused: (next) => {
      if (disposed || next === paused) {
        return;
      }
      paused = next;
      if (!next) {
        start();
        return;
      }
      stop();
      if (!moved) {
        lastElapsed = STILL_TIME_SECONDS;
      }
      if (!moved || !presented) {
        // Held before the loop drew anything: nothing else would draw the one frame to be seen.
        redraw();
      }
    },
    dispose: () => {
      disposed = true;
      stop();
      dropStacks();
      resizeObserver.disconnect();
      visibilityObserver?.disconnect();
      target.removeEventListener("webglcontextlost", onContextLost as EventListener);
      target.removeEventListener("webglcontextrestored", onContextRestored);
      document.removeEventListener("visibilitychange", onVisibilityChange);
      if (readBuffer !== null) {
        gl.deleteBuffer(readBuffer);
      }
      painter.dispose();
      // A browser keeps only so many contexts and takes the oldest away beyond that, so the context goes at once rather
      // than when its canvas is collected. A canvas still in the document may be rendered into again, and it would be
      // handed this same context.
      if (stacked || !canvas.isConnected) {
        gl.getExtension("WEBGL_lose_context")?.loseContext();
      }
    },
  };
}
