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
 * Whether the browser draws with a graphics card or in software, decided once per page so that costly effects can take
 * their cheap way where every frame of them would be painted by the processor.
 *
 * @packageDocumentation
 */

/**
 * How the browser draws: with a graphics card, or in software on the processor.
 *
 * @remarks
 * A browser with hardware acceleration turned off, or with its graphics card on a block list, runs WebGL in a software
 * renderer (SwiftShader, llvmpipe) and composites the page on the processor as well. Then every blurred glass pane is
 * blurred again on every frame that changes anything behind it, and a full-screen shader is drawn and copied back
 * pixel by pixel; a fast machine lags.
 */
export type Rendering = "gpu" | "software";

/** The class on the root element while the browser draws in software; the glass styles respond to it. */
export const SOFTWARE_RENDERING_CLASS = "software-rendering";

/**
 * Renderer names that mean the drawing is done in software: Chrome's SwiftShader, Mesa's llvmpipe, softpipe and
 * lavapipe, Windows' Basic Render Driver, and every renderer that calls itself software (Apple's, Microsoft's adapter).
 */
const SOFTWARE_RENDERER = /swiftshader|llvmpipe|softpipe|lavapipe|basic render driver|software/i;

/**
 * What a look at WebGL found.
 */
export interface RenderingProbe {
  /** Whether a WebGL context could be made at all. */
  readonly webgl: boolean;
  /** Whether the browser refused a context because it would come with a major performance caveat. */
  readonly caveat: boolean;
  /** The renderer's name, as unmasked as the browser allows, or `null` when it is not known. */
  readonly renderer: string | null;
}

/**
 * Tells whether a WebGL renderer's name is a software renderer's.
 *
 * @example
 * ```ts
 * isSoftwareRenderer("ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero)), SwiftShader driver)"); // true
 * isSoftwareRenderer("ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)"); // false
 * ```
 *
 * @param name - the renderer's name
 * @returns `true` for a software renderer
 */
export function isSoftwareRenderer(name: string): boolean {
  return SOFTWARE_RENDERER.test(name);
}

/**
 * Decides how the browser draws from what a look at WebGL found.
 *
 * @remarks
 * Without WebGL there is no graphics card at work the page could tell of, so the browser counts as drawing in
 * software: the costly effects then take their cheap way, which costs only a little sharpness on the rare browser that
 * composites on a card yet offers no WebGL. A context refused for a major performance caveat, or a renderer that names itself
 * software, means software as well.
 *
 * @example
 * ```ts
 * judgeRendering({ webgl: true, caveat: false, renderer: "Apple M2" }); // "gpu"
 * judgeRendering({ webgl: true, caveat: true, renderer: null }); // "software"
 * ```
 *
 * @param probe - what the look found
 * @returns how the browser draws
 */
export function judgeRendering(probe: RenderingProbe): Rendering {
  if (!probe.webgl || probe.caveat) {
    return "software";
  }
  return probe.renderer !== null && isSoftwareRenderer(probe.renderer) ? "software" : "gpu";
}

/**
 * The part of a WebGL context the probe reads.
 */
interface ProbedContext {
  /** The `RENDERER` parameter's number. */
  readonly RENDERER: number;
  /**
   * Reads a parameter.
   *
   * @param name - the parameter's number
   * @returns its value
   */
  getParameter(name: number): unknown;
  /**
   * Finds an extension.
   *
   * @param name - the extension's name
   * @returns the extension, or `null`
   */
  getExtension(name: string): unknown;
}

/**
 * Makes a context, without throwing.
 *
 * @param canvas - the canvas to ask
 * @param caveat - whether the context must come without a major performance caveat
 * @returns the context, or `null`
 */
function contextOf(canvas: HTMLCanvasElement, caveat: boolean): ProbedContext | null {
  const attributes = { failIfMajorPerformanceCaveat: caveat, antialias: false, depth: false, stencil: false, powerPreference: "low-power" as const };
  try {
    return (canvas.getContext("webgl2", attributes) ?? canvas.getContext("webgl", attributes)) as ProbedContext | null;
  } catch {
    return null;
  }
}

/**
 * Lets a probe's context go at once instead of waiting for the garbage collector, since browsers allow only a few.
 *
 * @param context - the context
 */
function release(context: ProbedContext): void {
  const lose = context.getExtension("WEBGL_lose_context") as { loseContext?: () => void } | null;
  lose?.loseContext?.();
}

/**
 * Looks at WebGL on a canvas of its own: whether a context comes without a performance caveat, and which renderer
 * draws it.
 *
 * @param makeCanvas - makes the canvas to look with
 * @returns what it found
 */
export function probeRendering(makeCanvas: () => HTMLCanvasElement): RenderingProbe {
  const fast = contextOf(makeCanvas(), true);
  const context = fast ?? contextOf(makeCanvas(), false);
  if (context === null) {
    return { webgl: false, caveat: false, renderer: null };
  }
  const renderer = rendererName(context);
  release(context);
  return { webgl: true, caveat: fast === null, renderer };
}

/**
 * Reads a context's renderer name, unmasked where the browser allows it, without throwing.
 *
 * @param context - the context
 * @returns the name, or `null` when it cannot be read
 */
function rendererName(context: ProbedContext): string | null {
  try {
    const info = context.getExtension("WEBGL_debug_renderer_info") as { UNMASKED_RENDERER_WEBGL?: number } | null;
    const name = context.getParameter(info?.UNMASKED_RENDERER_WEBGL ?? context.RENDERER);
    return typeof name === "string" ? name : null;
  } catch {
    return null;
  }
}

/** How the browser draws, once decided for this page. */
let decided: Rendering | null = null;

/**
 * Tells how the browser draws, looking once per page and remembering the answer.
 *
 * @remarks
 * Outside a browser, as in a test, the answer is `gpu`, so nothing steps aside where nothing was measured; a test that
 * needs the other answer sets it with {@link setRendering}.
 *
 * @returns how the browser draws
 */
export function rendering(): Rendering {
  if (decided === null) {
    decided = typeof document === "undefined" || typeof document.createElement !== "function" ? "gpu" : judgeRendering(probeRendering(() => document.createElement("canvas")));
  }
  return decided;
}

/**
 * Sets how the browser draws instead of looking, or forgets it with `null` so the next call looks again; for tests.
 *
 * @param value - the answer to use, or `null`
 */
export function setRendering(value: Rendering | null): void {
  decided = value;
}

/**
 * Puts {@link SOFTWARE_RENDERING_CLASS} on the root element while the browser draws in software.
 *
 * @remarks
 * Called once at start-up, before the first render, so the glass never shows its costly blur first and then drops it.
 *
 * @param root - the root element
 * @returns how the browser draws
 */
export function applyRendering(root: Element = document.documentElement): Rendering {
  const result = rendering();
  root.classList.toggle(SOFTWARE_RENDERING_CLASS, result === "software");
  return result;
}
