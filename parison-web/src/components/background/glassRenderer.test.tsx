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
 * Tests of what the glass background puts on the screen over time, against a driver that keeps books instead of
 * painting: every frame shown says which moment it is of and how much of the third noise octave it carries. What has to
 * hold is that the canvas is never left empty, that the picture never jumps, and that a driver which refuses something
 * gets a cheaper way rather than nothing.
 *
 * @packageDocumentation
 */

import { act, cleanup, render } from "@testing-library/react";
import { StrictMode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { GlassBackground } from "@/components/background/GlassBackground";
import { GPU_LADDER, SOFTWARE_LADDER, type QualityLadder } from "@/components/background/glassQuality";
import { createGlassRenderer, type GlassPane, type GlassRenderer, type GlassRendererOptions } from "@/components/background/glassRenderer";
import { setRendering } from "@/lib/rendering";

/** A frame that reached the screen. */
interface Shown {
  /** The moment it is of, in seconds. */
  readonly time: number;
  /** The weight of the third octave it was drawn with. */
  readonly weight: number;
  /** When it was shown, in milliseconds. */
  readonly at: number;
}

/** What a draw painted: a stack of frames. */
interface Painted {
  /** The lowest frame's moment. */
  readonly time: number;
  /** The seconds between two frames. */
  readonly step: number;
  /** The lowest frame's weight of the third octave. */
  readonly weight: number;
  /** The change of the weight from frame to frame. */
  readonly weightStep: number;
  /** The frames' height in pixels. */
  readonly frameHeight: number;
}

/** A texture as the driver keeps it. */
interface Texture {
  /** Whether it holds an image that can be drawn into. */
  usable: boolean;
}

/** The moment the test is at, in milliseconds. */
let now = 0;

/** The frames shown on the screen so far. */
let shown: Shown[] = [];

/** What the driver under test is like. */
const driver = {
  /** The longest side of a texture. */
  maxSide: 8192,
  /** The texture formats it refuses to draw into, by their WebGL number. */
  refused: [] as number[],
  /** The milliseconds it takes to draw one stacked frame. */
  frameCost: 1,
  /** The milliseconds a frame drawn on its own holds the page. */
  stillCost: 0,
  /** The size of every canvas in CSS pixels. */
  size: { width: 64, height: 40 },
};

/** The WebGL contexts made so far. */
let contexts: {
  /** The canvas the context draws into. */
  readonly canvas: HTMLCanvasElement;
  /** Loses the context. */
  readonly lose: () => void;
  /** Gives it back, empty. */
  readonly restore: () => void;
  /** Whether the renderer gave it back to the browser. */
  released: boolean;
}[] = [];

/** How many frames were drawn on their own and read back at once. */
let stills = 0;

/** The tallest stack painted, in pixels. */
let tallest = 0;

/** The animation frames asked for, by their number. */
const frames = new Map<number, FrameRequestCallback>();

/** The resize observers' callbacks. */
let resized: (() => void)[] = [];

/** The listeners of the wish for less motion. */
let motionListeners: (() => void)[] = [];

/** Whether the person asks for less motion. */
let reduced = false;

/** The WebGL numbers the tests and the driver name. */
const GL = { RG16F: 0x822f, RG32F: 0x8230, R32F: 0x822e, RGBA8: 0x8058 };

/**
 * Makes a WebGL 2 context that keeps the books of what it would have painted.
 *
 * @param canvas - the canvas it draws into
 * @returns the context
 */
function driverContext(canvas: HTMLCanvasElement): WebGL2RenderingContext {
  let generation = 0;
  let lost = false;
  let program = -1;
  let framebuffer: { texture: Texture | null } | null = null;
  let texture: Texture | null = null;
  let buffered: Painted | null = null;
  let painted: Painted | null = null;
  // A pass that had nowhere to draw leaves the passes after it nothing to read: the frame is black.
  let black = false;
  const values: Record<string, number> = {};
  const self = {
    canvas,
    lose: () => {
      lost = true;
      generation += 1;
      painted = null;
      canvas.dispatchEvent(new Event("webglcontextlost", { cancelable: true }));
    },
    restore: () => {
      lost = false;
      canvas.dispatchEvent(new Event("webglcontextrestored"));
    },
    released: false,
  };
  contexts.push(self);
  /**
   * Writes what was painted into pixels: each frame's weight and moment, in its first pixel.
   *
   * @param picture - what was painted, or `null` for an empty buffer
   * @param pixels - where to write it
   */
  const write = (picture: Painted | null, pixels: Uint8ClampedArray) => {
    if (picture === null) {
      return;
    }
    const count = Math.round(pixels.length / 4 / picture.frameHeight / (values.uWidth ?? 1));
    for (let index = 0; index < count; index++) {
      const at = index * picture.frameHeight * (values.uWidth ?? 1) * 4;
      const moment = Math.round((picture.time + index * picture.step) * 1000);
      pixels.set([Math.round((picture.weight + index * picture.weightStep) * 255), moment >> 16, (moment >> 8) & 255, moment & 255], at);
    }
  };
  const known: Record<string, unknown> = {
    ...GL,
    MAX_TEXTURE_SIZE: 0x0d33,
    FRAMEBUFFER_COMPLETE: 0x8cd5,
    ALREADY_SIGNALED: 0x911a,
    CONDITION_SATISFIED: 0x911c,
    getParameter: (name: number) => (name === 0x0d33 ? driver.maxSide : null),
    isContextLost: () => lost,
    getShaderParameter: () => true,
    getProgramParameter: () => true,
    getExtension: (name: string) => (name === "WEBGL_lose_context" ? { loseContext: () => (self.released = true) } : {}),
    createProgram: () => ({ generation }),
    useProgram: (next: { readonly generation: number }) => (program = next.generation),
    createTexture: () => ({ usable: false }),
    createFramebuffer: () => ({ texture: null }),
    bindTexture: (_kind: number, next: Texture) => (texture = next),
    bindFramebuffer: (_kind: number, next: { texture: Texture | null } | null) => (framebuffer = next),
    texImage2D: (_kind: number, _level: number, format: number, width: number, height: number) => {
      if (texture !== null) {
        texture.usable = width <= driver.maxSide && height <= driver.maxSide && !driver.refused.includes(format);
      }
    },
    framebufferTexture2D: () => {
      if (framebuffer !== null) {
        framebuffer.texture = texture;
      }
    },
    checkFramebufferStatus: () => (framebuffer === null || framebuffer.texture?.usable === true ? 0x8cd5 : 0x8cd6),
    getUniformLocation: (_program: unknown, name: string) => name,
    uniform1f: (name: string, value: number) => (values[name] = value),
    uniform2f: (name: string, x: number) => {
      if (name === "uResolution") {
        values.uWidth = x;
      }
    },
    viewport: (_x: number, _y: number, _width: number, height: number) => (tallest = Math.max(tallest, height)),
    drawArrays: () => {
      if (lost || program !== generation) {
        return;
      }
      black ||= framebuffer !== null && framebuffer.texture?.usable !== true;
      if (black) {
        painted = null;
        black = framebuffer !== null;
        return;
      }
      painted = {
        time: values.uTime ?? 0,
        step: values.uFrameStep ?? 0,
        weight: values.uDetail ?? 0,
        weightStep: values.uDetailStep ?? 0,
        frameHeight: values.uFrameHeight ?? 1,
      };
      if (framebuffer === null) {
        shown.push({ time: painted.time, weight: painted.weight, at: now });
      }
    },
    readPixels: (...read: readonly unknown[]) => {
      const into = read[6];
      black = false;
      if (into instanceof Uint8ClampedArray) {
        stills += 1;
        now += driver.stillCost;
        write(painted, into);
      } else if (into === 0) {
        buffered = painted;
        values.stackHeight = read[3] as number;
      }
    },
    getBufferSubData: (_kind: number, _offset: number, into: Uint8ClampedArray) => write(buffered, into),
    fenceSync: () => ({ doneAt: now + (driver.frameCost * (values.stackHeight ?? 1)) / (values.uFrameHeight ?? 1) }),
    clientWaitSync: (sync: { readonly doneAt: number }) => (now >= sync.doneAt ? 0x911a : 0),
  };
  return new Proxy(known, { get: (target, name: string) => target[name] ?? (() => ({})) }) as unknown as WebGL2RenderingContext;
}

beforeEach(() => {
  now = 1000;
  shown = [];
  contexts = [];
  stills = 0;
  tallest = 0;
  resized = [];
  motionListeners = [];
  reduced = false;
  frames.clear();
  Object.assign(driver, { maxSide: 8192, refused: [], frameCost: 1, stillCost: 0, size: { width: 64, height: 40 } });
  let next = 0;
  vi.spyOn(performance, "now").mockImplementation(() => now);
  vi.stubGlobal("WebGL2RenderingContext", function WebGL2RenderingContext() {});
  vi.stubGlobal("OffscreenCanvas", undefined);
  vi.stubGlobal("requestAnimationFrame", (callback: FrameRequestCallback) => {
    next += 1;
    frames.set(next, callback);
    return next;
  });
  vi.stubGlobal("cancelAnimationFrame", (handle: number) => frames.delete(handle));
  vi.stubGlobal(
    "ImageData",
    class {
      /** The pixels. */
      readonly data: Uint8ClampedArray;
      /**
       * Keeps the pixels.
       *
       * @param data - the pixels
       */
      constructor(data: Uint8ClampedArray) {
        this.data = data;
      }
    },
  );
  vi.stubGlobal("createImageBitmap", (image: ImageData) => Promise.resolve({ data: image.data, close: () => undefined }));
  vi.stubGlobal(
    "ResizeObserver",
    class {
      /**
       * Keeps the callback.
       *
       * @param callback - what to tell
       */
      constructor(callback: () => void) {
        resized.push(callback);
      }
      /** Watches nothing. */
      observe(): void {}
      /** Stops nothing. */
      disconnect(): void {}
    },
  );
  vi.stubGlobal("matchMedia", (query: string) => ({
    /**
     * Tells whether the query matches now.
     *
     * @returns `true` for the wish for less motion while it is there
     */
    get matches(): boolean {
      return reduced && query === "(prefers-reduced-motion: reduce)";
    },
    media: query,
    addEventListener: (_kind: string, listener: () => void) => motionListeners.push(listener),
    removeEventListener: (_kind: string, listener: () => void) => (motionListeners = motionListeners.filter((one) => one !== listener)),
  }));
  vi.spyOn(HTMLCanvasElement.prototype, "clientWidth", "get").mockImplementation(() => driver.size.width);
  vi.spyOn(HTMLCanvasElement.prototype, "clientHeight", "get").mockImplementation(() => driver.size.height);
  const made = new Map<HTMLCanvasElement, unknown>();
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(function (this: HTMLCanvasElement, kind: string) {
    if (!made.has(this)) {
      made.set(
        this,
        kind === "bitmaprenderer"
          ? {
              transferFromImageBitmap: ({ data }: { readonly data: Uint8ClampedArray }) => {
                const [weight = 0, high = 0, middle = 0, low = 0] = data;
                shown.push({ time: ((high << 16) + (middle << 8) + low) / 1000, weight: weight / 255, at: now });
              },
            }
          : driverContext(this),
      );
    }
    return made.get(this) ?? null;
  } as typeof HTMLCanvasElement.prototype.getContext);
});

afterEach(() => {
  cleanup();
  setRendering(null);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

/** Lets the promises of the bitmaps settle, in a bounded number of turns. */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 8; turn++) {
    await Promise.resolve();
  }
}

/**
 * Lets the browser show its next frame.
 *
 * @param after - the milliseconds since the last one
 */
async function tick(after = 1000 / 60): Promise<void> {
  now += after;
  const due = [...frames.values()];
  frames.clear();
  const at = now;
  due.forEach((callback) => callback(at));
  await settle();
}

/**
 * Lets the browser run for a while at 60 frames a second.
 *
 * @param ms - how long
 */
async function run(ms: number): Promise<void> {
  for (let passed = 0; passed < ms; passed += 1000 / 60) {
    await tick();
  }
}

/**
 * Starts a renderer on a canvas outside the page.
 *
 * @param ladder - its ladder
 * @param more - other options
 * @param canvas - the canvas
 * @returns the renderer
 */
function start(
  ladder: QualityLadder,
  more: Partial<GlassRendererOptions> = {},
  canvas = document.createElement("canvas"),
): GlassRenderer {
  const renderer = createGlassRenderer(canvas, {
    onUnsupported: () => {
      throw new Error("the background gave up");
    },
    day: false,
    ladder,
    frost: { blur: 14, saturation: 1.5 },
    ...more,
  });
  if (renderer === null) {
    throw new Error("no renderer");
  }
  return renderer;
}

/**
 * The largest changes between two frames shown after each other.
 *
 * @param from - the first frame looked at
 * @returns the largest change of the third octave's weight, of the moment, and the largest step back in time
 */
function jumps(from = 0): { readonly weight: number; readonly time: number; readonly back: number } {
  let [weight, time, back] = [0, 0, 0];
  for (let index = from + 1; index < shown.length; index++) {
    const before = shown[index - 1] as Shown;
    const after = shown[index] as Shown;
    weight = Math.max(weight, Math.abs(after.weight - before.weight));
    time = Math.max(time, after.time - before.time);
    back = Math.max(back, before.time - after.time);
  }
  return { weight, time, back };
}

/**
 * A pane at a height on the screen.
 *
 * @param y - the height
 * @returns the pane
 */
function pane(y: number): GlassPane {
  return { x: 8, y, width: 30, height: 20, radius: 4, tint: null };
}

/**
 * A seeded source of numbers from zero up to one, the same for the same seed.
 *
 * @param seed - the seed
 * @returns the source
 */
function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 2 ** 32;
  };
}

/** The two ways the background is drawn. */
const WAYS = [
  ["a graphics card", "gpu", GPU_LADDER],
  ["the processor", "software", SOFTWARE_LADDER],
] as const;

describe.each(WAYS)("the background drawn by %s", (_name, rendering, ladder) => {
  it("shows the chosen still moment when the page opens paused, and moves on from there", async () => {
    setRendering(rendering);
    const view = render(<GlassBackground paused />, { wrapper: StrictMode });
    await settle();
    expect(shown.at(-1)?.time).toBe(12);
    const opened = shown.length;
    await run(1000);
    expect(shown).toHaveLength(opened);
    act(() => resized.forEach((tell) => tell()));
    await settle();
    expect(shown.length).toBeGreaterThan(opened);
    expect(shown.at(-1)?.time).toBe(12);

    view.rerender(<GlassBackground />);
    await run(1000);
    expect(shown.at(-1)?.time).toBeGreaterThan(12.7);
    expect(jumps(opened - 1).time).toBeLessThan(0.2);
    expect(jumps(opened - 1).back).toBe(0);
  });

  it("shows something when it is held before its first frames came, however late that is", async () => {
    const renderer = start(ladder);
    now += 5000;
    renderer.setPaused(true);
    await settle();
    expect(shown).not.toHaveLength(0);
    renderer.dispose();
  });

  it("follows the wish for less motion while the page is open, without a jump either way", async () => {
    setRendering(rendering);
    render(<GlassBackground />);
    await run(2000);
    const moving = shown.length;
    reduced = true;
    act(() => motionListeners.forEach((tell) => tell()));
    await run(1000);
    expect(shown.length - moving).toBeLessThanOrEqual(1);
    reduced = false;
    act(() => motionListeners.forEach((tell) => tell()));
    await run(1000);
    expect(shown.length).toBeGreaterThan(moving + 10);
    expect(jumps().time).toBeLessThan(0.2);
  });

  it("goes on from the frame it showed after the machine slept, and stays on its step", async () => {
    const canvas = document.createElement("canvas");
    const renderer = start(ladder, {}, canvas);
    const quality = canvas.dataset.quality;
    expect(quality).toBeDefined();
    await run(2000);
    const before = shown.length - 1;
    for (let turn = 0; turn < 4; turn++) {
      await tick(3_600_000);
      await run(500);
    }
    expect(jumps(before).time).toBeLessThan(0.2);
    expect(jumps(before).back).toBe(0);
    expect(canvas.dataset.quality).toBe(quality);
    renderer.dispose();
  });

  it("paints the glass again with new programs after the context was lost, also while it holds still", async () => {
    const renderer = start(ladder);
    await run(500);
    renderer.setPaused(true);
    const [context] = contexts;
    const held = shown.at(-1) as Shown;
    context?.lose();
    await settle();
    const before = shown.length;
    context?.restore();
    await settle();
    // Programs of the lost context paint nothing, so a frame is shown only if they were made anew.
    expect(shown.length).toBeGreaterThan(before);
    expect(shown.at(-1)?.time).toBeCloseTo(held.time, 1);
    renderer.setPaused(false);
    await run(1000);
    expect(shown.at(-1)?.time).toBeGreaterThan(held.time + 0.5);
    renderer.dispose();
  });

  it("stands in with the still image when the context is lost before anything was shown", () => {
    const onBlank = vi.fn();
    const renderer = start(ladder, { onBlank });
    contexts[0]?.lose();
    expect(onBlank).toHaveBeenLastCalledWith(true);
    contexts[0]?.restore();
    expect(onBlank).toHaveBeenLastCalledWith(false);
    renderer.dispose();
  });

  it.each([
    ["half and full float warps", [GL.RG16F, GL.RG32F]],
    ["full float warps", [GL.RG32F]],
    ["heights", [GL.R32F]],
  ])("paints although the driver refuses %s", async (_format, refused) => {
    driver.refused = refused;
    const renderer = start(ladder);
    await run(1000);
    expect(shown.length).toBeGreaterThan(10);
    renderer.dispose();
  });

  it("paints within the driver's largest texture on a tall window", async () => {
    driver.maxSide = 2048;
    driver.size = { width: 1440, height: 2560 };
    const renderer = start(ladder);
    await run(2000);
    expect(tallest).toBeLessThanOrEqual(2048);
    expect(shown.length).toBeGreaterThan(20);
    expect(jumps().time).toBeLessThan(0.2);
    renderer.dispose();
  });

  it("gives every context back when the page leaves it, also under strict mode", async () => {
    setRendering(rendering);
    const view = render(<GlassBackground />, { wrapper: StrictMode });
    await run(200);
    view.unmount();
    await settle();
    expect(contexts).not.toHaveLength(0);
    expect(contexts.every((context) => context.released)).toBe(true);
  });

  it("fades the third octave across every change of step, up and down", async () => {
    const steps = [
      { scale: 0.15, octaves: 3, fps: 20 },
      { scale: 0.25, octaves: 2, fps: 20 },
    ];
    const renderer = start({ steps, start: 0, batch: ladder.batch });
    let from = 0;
    for (let turn = 0; turn < 3; turn++) {
      // Frames that come far too late move it down; a calm page lets it up again after a rest.
      for (let late = 0; late < 40; late++) {
        await tick(120);
      }
      await run(3000);
      expect(shown.at(-1)?.weight).toBe(0);
      await run(130_000 * (turn + 1));
      expect(shown.slice(from).some((frame) => frame.weight === 1)).toBe(true);
      from = shown.length;
    }
    expect(jumps().weight).toBeLessThan(0.1);
    renderer.dispose();
  });
});

describe("a driver that refuses everything", () => {
  it("gets the still image", async () => {
    setRendering("software");
    driver.refused = [GL.RG16F, GL.RG32F, GL.R32F, GL.RGBA8];
    const { container } = render(<GlassBackground />);
    await act(() => run(500));
    expect(container.querySelector("[data-background]")?.getAttribute("data-background")).toBe("still");
  });

  it("gets the still image where no frame can be brought onto the canvas", async () => {
    setRendering("software");
    vi.stubGlobal("createImageBitmap", () => Promise.reject(new Error("no bitmaps")));
    const { container } = render(<GlassBackground />);
    await act(() => run(500));
    expect(container.querySelector("[data-background]")?.getAttribute("data-background")).toBe("still");
  });
});

describe("scrolling over a background drawn by the processor", () => {
  it("draws one frame per screen frame at most", async () => {
    const renderer = start(SOFTWARE_LADDER);
    await run(500);
    const before = stills;
    for (let turn = 0; turn < 120; turn++) {
      await tick();
      renderer.setPanes([pane(turn + 2)]);
    }
    expect(stills - before).toBeGreaterThanOrEqual(118);
    expect(stills - before).toBeLessThanOrEqual(121);
    renderer.dispose();
  });

  it.each([
    ["steps down on a machine the scrolling keeps busy", 14, "0.25@20"],
    ["keeps its step on a machine that scrolls smoothly", 4, "0.25@24"],
  ])("%s", async (_name, stillCost, quality) => {
    const canvas = document.createElement("canvas");
    const renderer = start(SOFTWARE_LADDER, {}, canvas);
    await run(300);
    driver.stillCost = stillCost;
    for (let turn = 0; turn < 80; turn++) {
      await tick(Math.max(1, 1000 / 60 - stillCost));
      renderer.setPanes([pane(turn + 2)]);
    }
    expect(canvas.dataset.quality).toBe(quality);
    renderer.dispose();
  });
});

describe("the background through an ordinary hour on the processor", () => {
  it.each(Array.from({ length: 24 }, (_, index) => index + 1))("never jumps, runs backward or stops (seed %i)", async (seed) => {
    const next = random(seed);
    const renderer = start(SOFTWARE_LADDER);
    await run(400);
    let paused = false;
    let day = false;
    for (let turn = 0; turn < 60; turn++) {
      const what = Math.floor(next() * 9);
      if (what === 0) {
        // A browser busy elsewhere: the stacks come back slowly or quickly from here on.
        driver.frameCost = next() < 0.5 ? 0.5 : next() * 120;
      } else if (what === 1) {
        driver.stillCost = next() * 12;
        for (let moves = 0; moves < 20; moves++) {
          await tick();
          renderer.setPanes([pane(Math.floor(next() * 4000))]);
        }
        driver.stillCost = 0;
      } else if (what === 2) {
        paused = !paused;
        renderer.setPaused(paused);
      } else if (what === 3) {
        day = !day;
        renderer.setDay(day);
      } else if (what === 4) {
        driver.size = { width: 200 + Math.floor(next() * 3000), height: 200 + Math.floor(next() * 12000) };
        resized.forEach((tell) => tell());
      } else if (what === 5) {
        await tick(next() * 5000);
      } else if (what === 6) {
        contexts[0]?.lose();
        await tick();
        contexts[0]?.restore();
      } else {
        const slow = next() < 0.4;
        for (let passed = 0; passed < 3000; passed += slow ? 110 : 17) {
          await tick(slow ? 110 : 17);
        }
      }
      await settle();
    }
    if (paused) {
      renderer.setPaused(false);
    }
    driver.frameCost = 1;
    const last = shown.length;
    await run(3000);
    expect(shown.length - last, "it moves on").toBeGreaterThan(20);
    expect(tallest).toBeLessThanOrEqual(8192);
    const { weight, time, back } = jumps();
    expect(weight, "the third octave's weight").toBeLessThan(0.15);
    expect(time, "the moment").toBeLessThan(0.3);
    expect(back, "back in time").toBeLessThan(0.05);
    renderer.dispose();
  });
});
