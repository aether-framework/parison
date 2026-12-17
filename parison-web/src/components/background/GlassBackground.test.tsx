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
 * Tests of when the glass background moves: the shader runs wherever WebGL 2 does, a software renderer included; the
 * still image is left for a browser without WebGL 2, and reduced motion draws the shader's own still frame. Also the
 * loop that stops while the canvas is out of sight, the panes' frost painted where the browser draws in software, and
 * the helpers that measure the panes and weigh the frost's blur.
 *
 * @packageDocumentation
 */

import { act, cleanup, render } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { GlassBackground, parseColor } from "@/components/background/GlassBackground";
import { frostWeights, MAX_FROST_REACH, warpGridSize } from "@/components/background/glassPainter";
import { GPU_LADDER, SOFTWARE_LADDER } from "@/components/background/glassQuality";
import { createGlassRenderer, samePanes, type GlassPane, type GlassRendererOptions } from "@/components/background/glassRenderer";
import { setRendering } from "@/lib/rendering";

/** The attributes the renderer asked its WebGL context with, or `undefined` if it asked for none. */
let asked: WebGLContextAttributes | undefined;

/** The animation frames asked for and not cancelled, by their number. */
const frames = new Map<number, FrameRequestCallback>();

/** The callbacks of the visibility observers the renderer made. */
let observers: ((entries: { readonly isIntersecting: boolean }[]) => void)[] = [];

/** Whether the browser under test offers WebGL 2 contexts. */
let webgl = true;

/** The media queries that match. */
let matching: string[] = [];

/**
 * A WebGL 2 context that accepts every call and draws nothing: every method not listed returns an empty object, and
 * every constant is a function, which no comparison mistakes for another.
 *
 * @returns the context
 */
function fakeContext(): WebGL2RenderingContext {
  const known: Record<string, unknown> = {
    getShaderParameter: () => true,
    getProgramParameter: () => true,
    getExtension: () => null,
    getUniformLocation: () => ({}),
  };
  return new Proxy(known, {
    get: (target, name: string) => target[name] ?? (() => ({})),
  }) as unknown as WebGL2RenderingContext;
}

/**
 * The renderer's options, on a ladder.
 *
 * @param ladder - the ladder
 * @returns the options
 */
function options(ladder = GPU_LADDER): GlassRendererOptions {
  return { onUnsupported: () => undefined, day: false, ladder, frost: { blur: 14, saturation: 1.5 } };
}

beforeEach(() => {
  asked = undefined;
  webgl = true;
  matching = [];
  frames.clear();
  observers = [];
  let next = 0;
  vi.stubGlobal("WebGL2RenderingContext", function WebGL2RenderingContext() {});
  vi.stubGlobal("requestAnimationFrame", (callback: FrameRequestCallback) => {
    next += 1;
    frames.set(next, callback);
    return next;
  });
  vi.stubGlobal("cancelAnimationFrame", (handle: number) => frames.delete(handle));
  vi.stubGlobal("createImageBitmap", () => Promise.resolve({ close: () => undefined }));
  vi.stubGlobal(
    "IntersectionObserver",
    class {
      /**
       * Keeps the callback.
       *
       * @param callback - what to tell
       */
      constructor(callback: (entries: { readonly isIntersecting: boolean }[]) => void) {
        observers.push(callback);
      }
      /** Watches nothing. */
      observe(): void {}
      /** Stops nothing. */
      disconnect(): void {}
    },
  );
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: matching.includes(query),
    media: query,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }));
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(((kind: string, attributes?: WebGLContextAttributes) => {
    if (kind === "bitmaprenderer") {
      return { transferFromImageBitmap: () => undefined };
    }
    if (kind !== "webgl2" || !webgl) {
      return null;
    }
    asked = attributes;
    return fakeContext();
  }) as typeof HTMLCanvasElement.prototype.getContext);
});

afterEach(() => {
  cleanup();
  setRendering(null);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

/**
 * Runs the animation frames asked for so far, once each.
 *
 * @returns how many frames were asked for while they ran
 */
function runFrames(): number {
  const due = [...frames.entries()];
  frames.clear();
  due.forEach(([, callback]) => callback(performance.now()));
  return frames.size;
}

/**
 * Reads which background is on screen.
 *
 * @param container - the rendered container
 * @returns `shader` or `still`
 */
function shown(container: HTMLElement): string | null {
  return container.querySelector("[data-background]")?.getAttribute("data-background") ?? null;
}

describe("the glass background", () => {
  it("runs the shader where the browser draws in software, with a context like any other", () => {
    setRendering("software");
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("shader");
    expect(container.querySelector("canvas")).not.toBeNull();
    expect(asked).toBeDefined();
    expect(asked?.failIfMajorPerformanceCaveat).not.toBe(true);
    // The loop asks for its next frame each time it runs.
    expect(runFrames()).toBeGreaterThan(0);
    expect(runFrames()).toBeGreaterThan(0);
  });

  it("paints the panes' frost itself where the browser draws in software, and says so", () => {
    setRendering("software");
    const { container } = render(<GlassBackground />);
    expect(container.querySelector("[data-background]")?.getAttribute("data-frost")).toBe("painted");
  });

  it("leaves the panes their own backdrop filter on a graphics card", () => {
    setRendering("gpu");
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("shader");
    expect(container.querySelector("[data-background]")?.hasAttribute("data-frost")).toBe(false);
  });

  it("runs the shader on a small touch screen too, rather than the still image", () => {
    setRendering("gpu");
    matching = ["(pointer: coarse)"];
    vi.stubGlobal("innerWidth", 390);
    vi.stubGlobal("innerHeight", 844);
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("shader");
  });

  it("draws the shader's own still frame for reduced motion, and asks for no frames", () => {
    setRendering("software");
    matching = ["(prefers-reduced-motion: reduce)"];
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("shader");
    // Only the panes are measured once; no loop asks for frames after that.
    runFrames();
    expect(runFrames()).toBe(0);
  });

  it("shows the still image only where the browser has no WebGL 2", () => {
    setRendering("software");
    vi.stubGlobal("WebGL2RenderingContext", undefined);
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("still");
    expect(container.querySelector("canvas")).toBeNull();
    expect(asked).toBeUndefined();
  });

  it("shows the still image where WebGL 2 exists but gives no context", () => {
    webgl = false;
    const { container } = render(<GlassBackground />);
    expect(shown(container)).toBe("still");
  });
});

describe("the renderer", () => {
  it("is not made without a WebGL 2 context", () => {
    webgl = false;
    expect(createGlassRenderer(document.createElement("canvas"), options())).toBeNull();
  });

  it("asks for no frame while its canvas is out of sight, and moves on once it shows again", () => {
    const renderer = createGlassRenderer(document.createElement("canvas"), options());
    expect(renderer).not.toBeNull();
    expect(frames.size).toBe(1);

    observers.forEach((tell) => tell([{ isIntersecting: false }]));
    expect(frames.size).toBe(0);

    observers.forEach((tell) => tell([{ isIntersecting: true }]));
    expect(frames.size).toBe(1);

    renderer?.setPaused(true);
    expect(frames.size).toBe(0);
    observers.forEach((tell) => tell([{ isIntersecting: true }]));
    expect(frames.size).toBe(0);
    renderer?.dispose();
  });

  it("paints the panes' frost on the software ladder and not on a graphics card's", () => {
    const software = createGlassRenderer(document.createElement("canvas"), options(SOFTWARE_LADDER));
    const gpu = createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER));
    expect(software?.frosts).toBe(true);
    expect(gpu?.frosts).toBe(false);
    software?.dispose();
    gpu?.dispose();
  });
});

describe("the panes' frost", () => {
  it("weighs a Gaussian that sums to one across both sides", () => {
    const { reach, weights } = frostWeights(3.5);
    expect(reach).toBe(11);
    expect(weights).toHaveLength(reach + 1);
    const total = weights.reduce((sum, weight, offset) => sum + (offset === 0 ? weight : 2 * weight), 0);
    expect(total).toBeCloseTo(1, 10);
    for (let offset = 1; offset < weights.length; offset++) {
      expect(weights[offset]).toBeLessThan(weights[offset - 1] ?? 0);
    }
  });

  it("keeps a wide blur within the reach the shader holds, and makes no blur of nothing", () => {
    expect(frostWeights(100).reach).toBe(MAX_FROST_REACH);
    expect(frostWeights(0)).toEqual({ reach: 0, weights: [1] });
    expect(frostWeights(Number.NaN)).toEqual({ reach: 0, weights: [1] });
  });

  it("draws the warp on a grid a quarter of the frame each way", () => {
    expect(warpGridSize(360, 226)).toEqual({ width: 90, height: 57 });
    expect(warpGridSize(1, 1)).toEqual({ width: 2, height: 2 });
  });

  it("tells panes apart only by a whole CSS pixel or a different tint", () => {
    const pane: GlassPane = { x: 10, y: 20, width: 300, height: 400, radius: 20, tint: null };
    expect(samePanes([pane], [{ ...pane, x: 10.2 }])).toBe(true);
    expect(samePanes([pane], [{ ...pane, x: 12 }])).toBe(false);
    expect(samePanes([pane], [{ ...pane, tint: [0.3, 0.4, 0.8, 0.3] }])).toBe(false);
    expect(samePanes([pane], [])).toBe(false);
  });

  it("reads the tile's tint in hex and in rgb notation", () => {
    expect(parseColor("#5865c74d")).toEqual([88 / 255, 101 / 255, 199 / 255, 77 / 255]);
    expect(parseColor("#fff")).toEqual([1, 1, 1, 1]);
    expect(parseColor("rgb(88 101 199 / 0.3)")).toEqual([88 / 255, 101 / 255, 199 / 255, 0.3]);
    expect(parseColor("rgba(88, 101, 199, 30%)")).toEqual([88 / 255, 101 / 255, 199 / 255, 0.3]);
    expect(parseColor("transparent")).toBeNull();
  });
});

/** What a recording context was told, and the events its canvas can be sent. */
interface Recording {
  /** The canvas the context was asked on. */
  readonly canvas: HTMLCanvasElement;
  /** How many draws were issued. */
  draws: number;
  /** The fragment and vertex shaders handed over. */
  readonly sources: string[];
  /** Every weight of the third octave set, in order. */
  readonly detail: number[];
  /** Every palette set, in order. */
  readonly days: number[];
  /** How often the context was given back to the browser on purpose. */
  released: number;
}

/**
 * Makes every WebGL context asked for from here on a recording one that has the given extensions.
 *
 * @param extensions - the names of the extensions the contexts have beside `WEBGL_lose_context`
 * @returns the recordings, one per context, in the order they were asked for
 */
function recordContexts(extensions: readonly string[] = ["EXT_color_buffer_float"]): Recording[] {
  const recordings: Recording[] = [];
  const contexts = new Map<HTMLCanvasElement, WebGL2RenderingContext>();
  vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockImplementation(function (this: HTMLCanvasElement, kind: string) {
    if (kind === "bitmaprenderer") {
      return { transferFromImageBitmap: () => undefined };
    }
    const existing = contexts.get(this);
    if (kind !== "webgl2" || existing !== undefined) {
      return existing ?? null;
    }
    const recording: Recording = { canvas: this, draws: 0, sources: [], detail: [], days: [], released: 0 };
    recordings.push(recording);
    const known: Record<string, unknown> = {
      getShaderParameter: () => true,
      getProgramParameter: () => true,
      isContextLost: () => false,
      FRAMEBUFFER: 36160,
      FRAMEBUFFER_COMPLETE: 36053,
      checkFramebufferStatus: () => 36053,
      getExtension: (name: string) => {
        if (name === "WEBGL_lose_context") {
          return { loseContext: () => (recording.released += 1) };
        }
        return extensions.includes(name) ? {} : null;
      },
      getUniformLocation: (_program: unknown, name: string) => ({ name }),
      uniform1f: (location: { readonly name: string }, value: number) => {
        if (location.name === "uDetail") {
          recording.detail.push(value);
        }
        if (location.name === "uDay") {
          recording.days.push(value);
        }
      },
      shaderSource: (_shader: unknown, source: string) => recording.sources.push(source),
      drawArrays: () => (recording.draws += 1),
    };
    const context = new Proxy(known, { get: (target, name: string) => target[name] ?? (() => ({})) }) as unknown as WebGL2RenderingContext;
    contexts.set(this, context);
    return context;
  } as typeof HTMLCanvasElement.prototype.getContext);
  return recordings;
}

/**
 * Returns the only recording made.
 *
 * @param recordings - the recordings
 * @returns the recording
 */
function only(recordings: readonly Recording[]): Recording {
  expect(recordings).toHaveLength(1);
  return recordings[0] as Recording;
}

/** Lets the promises of the bitmaps settle, in a bounded number of turns. */
async function settleBitmaps(): Promise<void> {
  for (let turn = 0; turn < 10; turn++) {
    await Promise.resolve();
  }
}

describe("the glass on a tall, scrolling screen", () => {
  it("is sized by the window and not by the screen that grew around it", () => {
    const { container } = render(<GlassBackground />);
    const classes = container.querySelector("[data-background]")?.classList;
    expect(classes?.contains("fixed")).toBe(true);
    expect(classes?.contains("h-lvh")).toBe(true);
    expect(classes?.contains("absolute")).toBe(false);
  });

  it("repaints the frost under a pane the page scrolled, and only when one moved", async () => {
    setRendering("software");
    matching = ["(prefers-reduced-motion: reduce)"];
    const recordings = recordContexts();
    let top = 300;
    vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(function (this: HTMLElement) {
      return this.classList.contains("prism-pane") ? new DOMRect(100, top, 400, 500) : new DOMRect(0, 0, 1280, 420);
    });
    render(
      <main>
        <GlassBackground />
        <section className="prism-pane" />
      </main>,
    );
    runFrames();
    await settleBitmaps();
    const before = only(recordings).draws;

    document.dispatchEvent(new Event("scroll"));
    runFrames();
    await settleBitmaps();
    expect(only(recordings).draws).toBe(before);

    top = 220;
    document.dispatchEvent(new Event("scroll"));
    runFrames();
    await settleBitmaps();
    expect(only(recordings).draws).toBeGreaterThan(before);
  });
});

describe("a renderer whose surroundings change", () => {
  it("takes the highlights' slope from the neighbors on a graphics card too, so coarse steps show no blocks", () => {
    const recordings = recordContexts();
    const renderer = createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER));
    runFrames();
    expect(only(recordings).draws).toBe(3);
    expect(only(recordings).sources.some((source) => /dFd[xy]\(/.test(source))).toBe(false);
    expect(renderer?.frosts).toBe(false);
    renderer?.dispose();
  });

  it("still draws in one pass on a graphics card without float targets", () => {
    const recordings = recordContexts([]);
    const renderer = createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER));
    runFrames();
    expect(renderer).not.toBeNull();
    expect(only(recordings).draws).toBe(1);
    renderer?.dispose();
  });

  it("fades the third octave out over many frames when the ladder drops it, instead of switching", () => {
    const recordings = recordContexts();
    let now = 1000;
    vi.spyOn(performance, "now").mockImplementation(() => now);
    const renderer = createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER));
    for (let turn = 0; turn < 200; turn++) {
      // Every frame comes far too late, so the ladder goes down to its last step.
      now += 100;
      runFrames();
    }
    const weights = only(recordings).detail;
    expect(weights[0]).toBe(1);
    expect(weights.at(-1)).toBe(0);
    const jumps = weights.slice(1).map((weight, index) => Math.abs(weight - (weights[index] ?? 0)));
    expect(Math.max(...jumps)).toBeLessThan(0.1);
    renderer?.dispose();
  });

  it.each([
    ["software", SOFTWARE_LADDER],
    ["a graphics card", GPU_LADDER],
  ])("draws the other palette at once on %s", async (_name, ladder) => {
    const recordings = recordContexts();
    const renderer = createGlassRenderer(document.createElement("canvas"), options(ladder));
    runFrames();
    await settleBitmaps();
    renderer?.setDay(true);
    await settleBitmaps();
    expect(only(recordings).days.at(-1)).toBe(1);
    renderer?.dispose();
  });

  it("shows the frost of a moved pane before it returns, so the frost scrolls with its pane", () => {
    recordContexts();
    const shownBitmaps: unknown[] = [];
    const getContext = HTMLCanvasElement.prototype.getContext;
    vi.stubGlobal(
      "OffscreenCanvas",
      class {
        /** The canvas's width. */
        width = 1;
        /** The canvas's height. */
        height = 1;
        /** The canvas that answers for the WebGL context. */
        private readonly canvas = document.createElement("canvas");
        /**
         * Returns a 2D context that keeps nothing, or the recording WebGL context.
         *
         * @param kind - the kind of context
         * @returns the context
         */
        getContext(kind: string): unknown {
          return kind === "2d" ? { putImageData: () => undefined } : getContext.call(this.canvas, kind as "webgl2");
        }
        /** Passes the events on to nobody. */
        addEventListener(): void {}
        /** Stops nothing. */
        removeEventListener(): void {}
        /**
         * Returns a bitmap of nothing.
         *
         * @returns the bitmap
         */
        transferToImageBitmap(): unknown {
          return { close: () => undefined };
        }
      },
    );
    const canvas = document.createElement("canvas");
    const recorded = canvas.getContext.bind(canvas);
    Object.defineProperty(canvas, "getContext", {
      value: (kind: string) =>
        kind === "bitmaprenderer" ? { transferFromImageBitmap: (bitmap: unknown) => shownBitmaps.push(bitmap) } : recorded(kind as "webgl2"),
    });
    const renderer = createGlassRenderer(canvas, options(SOFTWARE_LADDER));
    runFrames();
    const before = shownBitmaps.length;
    renderer?.setPanes([{ x: 10, y: 20, width: 300, height: 400, radius: 20, tint: null }]);
    expect(shownBitmaps.length).toBe(before + 1);
    renderer?.dispose();
  });

  it("redraws in the same frame when its canvas is resized, also while it holds still", () => {
    const resized: (() => void)[] = [];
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
    const recordings = recordContexts();
    const renderer = createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER));
    runFrames();
    renderer?.setPaused(true);
    const before = only(recordings).draws;
    resized.forEach((tell) => tell());
    expect(only(recordings).draws).toBeGreaterThan(before);
    renderer?.dispose();
  });

  it("shows the still image while the context is lost, and the moving glass again once it is back", () => {
    setRendering("gpu");
    const recordings = recordContexts();
    const { container } = render(<GlassBackground />);
    runFrames();
    const canvas = container.querySelector("canvas") as HTMLCanvasElement;
    const loss = new Event("webglcontextlost", { cancelable: true });
    act(() => void canvas.dispatchEvent(loss));
    // Only a loss whose default is prevented is ever followed by a restore.
    expect(loss.defaultPrevented).toBe(true);
    expect(shown(container)).toBe("still");
    const before = only(recordings).draws;
    const compiled = only(recordings).sources.length;
    runFrames();
    expect(only(recordings).draws).toBe(before);

    act(() => void canvas.dispatchEvent(new Event("webglcontextrestored")));
    expect(shown(container)).toBe("shader");
    expect(only(recordings).draws).toBeGreaterThan(before);
    expect(runFrames()).toBeGreaterThan(0);
    expect(only(recordings).sources.length, "the programs are made anew").toBe(compiled * 2);
  });

  it("keeps its last frame in software while the context is lost, and goes on once it is back", async () => {
    const recordings = recordContexts();
    const onUnsupported = vi.fn();
    const onBlank = vi.fn();
    const renderer = createGlassRenderer(document.createElement("canvas"), { ...options(SOFTWARE_LADDER), onUnsupported, onBlank });
    // The first frame reaches the canvas once its bitmap is there.
    runFrames();
    await Promise.resolve();
    await Promise.resolve();
    const { sources } = only(recordings);
    const compiled = sources.length;
    const { canvas } = only(recordings);
    canvas.dispatchEvent(new Event("webglcontextlost", { cancelable: true }));
    expect(frames.size).toBe(0);
    canvas.dispatchEvent(new Event("webglcontextrestored"));
    expect(frames.size).toBe(1);
    expect(sources.length, "the programs are made anew").toBe(compiled * 2);
    expect(onUnsupported).not.toHaveBeenCalled();
    expect(onBlank).not.toHaveBeenCalled();
    renderer?.dispose();
  });

  it("gives its context back when it goes, but never that of a canvas still in the document", () => {
    const recordings = recordContexts();
    createGlassRenderer(document.createElement("canvas"), options(SOFTWARE_LADDER))?.dispose();
    createGlassRenderer(document.createElement("canvas"), options(GPU_LADDER))?.dispose();
    const placed = document.body.appendChild(document.createElement("canvas"));
    createGlassRenderer(placed, options(GPU_LADDER))?.dispose();
    placed.remove();
    expect(recordings.map((recording) => recording.released)).toEqual([1, 1, 0]);
  });
});
