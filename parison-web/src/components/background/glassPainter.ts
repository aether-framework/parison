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
 * The WebGL side of the account screens' background: the programs that paint the glass, in three passes, or in one where
 * the context has no float textures to draw into.
 *
 * @packageDocumentation
 */

import {
  glassFragmentShader,
  glassFrostShader,
  glassHeightShader,
  glassQuadVertexShader,
  glassShadeShader,
  glassVertexShader,
  glassWarpShader,
} from "@/components/background/glassShader";

/**
 * What one paint draws: a stack of frames of one size, a frame step apart, into the context's own canvas.
 */
export interface PaintRequest {
  /** The time of the lowest frame, in seconds. */
  readonly time: number;
  /** The seconds between two stacked frames. */
  readonly step: number;
  /** The number of frames stacked. */
  readonly count: number;
  /** The width of one frame in pixels. */
  readonly width: number;
  /** The height of one frame in pixels. */
  readonly height: number;
  /** The noise octaves. */
  readonly octaves: number;
  /** The weight of the third octave in the lowest frame, from zero to one. */
  readonly detail: number;
  /** How much the third octave's weight changes from one frame of the stack to the next. */
  readonly detailStep: number;
  /** Whether the pale palette of the light theme is drawn. */
  readonly day: boolean;
  /** The panes whose frost is painted under them, in a frame's pixels; ignored by a painter that does not frost. */
  readonly frost: readonly FrostPane[];
  /** The panes' blur, a standard deviation in a frame's pixels. */
  readonly frostBlur: number;
  /** The panes' saturation, as CSS's `saturate()` takes it. */
  readonly frostSaturation: number;
}

/**
 * A glass pane over the background, in a frame's pixels, measured from the frame's lower left corner as WebGL counts.
 */
export interface FrostPane {
  /** The left edge. */
  readonly x: number;
  /** The bottom edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
  /** The radius of the rounded corners. */
  readonly radius: number;
  /** A tint laid over the frost, red, green, blue and opacity from zero to one; `null` for none. */
  readonly tint: readonly [number, number, number, number] | null;
}

/**
 * Paints the glass into a WebGL context's canvas.
 */
export interface Painter {
  /** How many passes the painter takes; three are cheaper and free of the one pass's blocks on a coarse buffer. */
  readonly passes: 1 | 3;
  /** Whether the painter paints the panes' frost; only a painter that paints off the screen does. */
  readonly frosts: boolean;
  /**
   * Paints a stack of frames; the canvas must already be `width` by `height * count` pixels.
   *
   * @param request - what to paint
   * @returns `false` if the context refused a target the painting needs, so nothing was painted
   */
  paint(request: PaintRequest): boolean;
  /** Releases the programs, textures and framebuffers. */
  dispose(): void;
}

/**
 * Compiles one shader stage.
 *
 * @param gl - the context
 * @param type - the stage, `VERTEX_SHADER` or `FRAGMENT_SHADER`
 * @param source - the GLSL source
 * @returns the shader, or `null` if it did not compile
 */
function compileShader(gl: WebGL2RenderingContext, type: number, source: string): WebGLShader | null {
  const shader = gl.createShader(type);
  if (!shader) {
    return null;
  }
  gl.shaderSource(shader, source);
  gl.compileShader(shader);
  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    console.error("Background shader did not compile:", gl.getShaderInfoLog(shader));
    gl.deleteShader(shader);
    return null;
  }
  return shader;
}

/**
 * Compiles and links a program of a fragment shader and a vertex shader, the background's full screen triangle unless
 * another is given.
 *
 * @param gl - the context
 * @param fragmentSource - the fragment shader's GLSL source
 * @param vertexSource - the vertex shader's GLSL source
 * @returns the program, or `null` if a stage did not compile or the program did not link
 */
function createProgram(gl: WebGL2RenderingContext, fragmentSource: string, vertexSource: string = glassVertexShader): WebGLProgram | null {
  const vertexShader = compileShader(gl, gl.VERTEX_SHADER, vertexSource);
  const fragmentShader = compileShader(gl, gl.FRAGMENT_SHADER, fragmentSource);
  if (!vertexShader || !fragmentShader) {
    if (vertexShader) {
      gl.deleteShader(vertexShader);
    }
    if (fragmentShader) {
      gl.deleteShader(fragmentShader);
    }
    return null;
  }

  const program = gl.createProgram();
  let linked = false;
  if (program) {
    gl.attachShader(program, vertexShader);
    gl.attachShader(program, fragmentShader);
    gl.linkProgram(program);
    linked = gl.getProgramParameter(program, gl.LINK_STATUS) as boolean;
    if (!linked) {
      console.error("Background program did not link:", gl.getProgramInfoLog(program));
    }
  }

  // The shaders are only needed until the program is linked, whether or not that succeeded.
  gl.deleteShader(vertexShader);
  gl.deleteShader(fragmentShader);

  if (!program || !linked) {
    if (program) {
      gl.deleteProgram(program);
    }
    return null;
  }
  return program;
}

/**
 * Sets the uniforms every pass of the glass reads.
 *
 * @param gl - the context
 * @param program - the program in use
 * @param request - what is painted
 */
function setShared(gl: WebGL2RenderingContext, program: WebGLProgram, request: PaintRequest): void {
  gl.uniform2f(gl.getUniformLocation(program, "uResolution"), request.width, request.height);
  gl.uniform1f(gl.getUniformLocation(program, "uTime"), request.time);
  gl.uniform1f(gl.getUniformLocation(program, "uFrameHeight"), request.height);
  gl.uniform1f(gl.getUniformLocation(program, "uFrameStep"), request.step);
  gl.uniform1i(gl.getUniformLocation(program, "uOctaves"), request.octaves);
  gl.uniform1f(gl.getUniformLocation(program, "uDetail"), request.detail);
  gl.uniform1f(gl.getUniformLocation(program, "uDetailStep"), request.detailStep);
  gl.uniform1f(gl.getUniformLocation(program, "uDay"), request.day ? 1 : 0);
}

/**
 * A texture of the size and format a pass draws into, with the framebuffer that draws into it.
 */
interface Target {
  /** The texture. */
  readonly texture: WebGLTexture;
  /** The framebuffer drawing into it. */
  readonly framebuffer: WebGLFramebuffer;
  /** Its width in pixels. */
  width: number;
  /** Its height in pixels. */
  height: number;
}

/**
 * Makes a float texture to draw into, with its framebuffer, sized on first use.
 *
 * @param gl - the context
 * @param smooth - whether reads between its pixels blend them
 * @returns the target, or `null` if the context refused one
 */
function createTarget(gl: WebGL2RenderingContext, smooth: boolean): Target | null {
  const texture = gl.createTexture();
  const framebuffer = gl.createFramebuffer();
  if (texture === null || framebuffer === null) {
    return null;
  }
  gl.bindTexture(gl.TEXTURE_2D, texture);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, smooth ? gl.LINEAR : gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, smooth ? gl.LINEAR : gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
  gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
  return { texture, framebuffer, width: 0, height: 0 };
}

/**
 * Lets a target's texture and framebuffer go.
 *
 * @param gl - the context
 * @param target - the target
 */
function releaseTarget(gl: WebGL2RenderingContext, target: Target): void {
  gl.deleteTexture(target.texture);
  gl.deleteFramebuffer(target.framebuffer);
}

/**
 * Sizes a target and makes it the framebuffer drawn into.
 *
 * @param gl - the context
 * @param target - the target
 * @param width - its width
 * @param height - its height
 * @param internalFormat - the texture's format: `RG16F`, `RG32F`, `R32F` or `RGBA8`
 * @param format - the matching pixel format: `RG`, `RED` or `RGBA`
 * @param type - the matching pixel type: `FLOAT` or `UNSIGNED_BYTE`
 * @returns `false` if the framebuffer cannot be drawn into
 */
function bindTarget(
  gl: WebGL2RenderingContext,
  target: Target,
  width: number,
  height: number,
  internalFormat: number,
  format: number,
  type: number,
): boolean {
  gl.bindFramebuffer(gl.FRAMEBUFFER, target.framebuffer);
  if (target.width !== width || target.height !== height) {
    gl.bindTexture(gl.TEXTURE_2D, target.texture);
    gl.texImage2D(gl.TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, null);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, target.texture, 0);
    // Until it proves usable the target has no size, so the next use checks it again.
    target.width = 0;
    target.height = 0;
    if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) {
      return false;
    }
    target.width = width;
    target.height = height;
  }
  gl.viewport(0, 0, width, height);
  return true;
}

/**
 * The size of the coarse grid the warp is drawn on, per frame: a quarter of the frame each way, two cells at least.
 *
 * @example
 * ```ts
 * warpGridSize(360, 226); // { width: 90, height: 57 }
 * ```
 *
 * @param width - the frame's width
 * @param height - the frame's height
 * @returns the grid's width and height
 */
export function warpGridSize(width: number, height: number): { readonly width: number; readonly height: number } {
  return { width: Math.max(2, Math.ceil(width / 4)), height: Math.max(2, Math.ceil(height / 4)) };
}

/** The farthest a frost blur reaches to either side, in pixels; the frost shader holds this many weights and one. */
export const MAX_FROST_REACH = 24;

/**
 * The weights of a Gaussian blur, from the center outward, normalized so the center and both sides sum to one.
 *
 * @remarks
 * The blur reaches three standard deviations to either side, at most {@link MAX_FROST_REACH} pixels; a deviation of
 * nothing is no blur at all, a single weight of one.
 *
 * @example
 * ```ts
 * frostWeights(0); // { reach: 0, weights: [1] }
 * frostWeights(1).reach; // 3
 * ```
 *
 * @param sigma - the standard deviation in pixels, as CSS's `blur()` takes it
 * @returns how far the blur reaches and its weights, the center first
 */
export function frostWeights(sigma: number): { readonly reach: number; readonly weights: readonly number[] } {
  if (!(sigma > 0)) {
    return { reach: 0, weights: [1] };
  }
  const reach = Math.min(MAX_FROST_REACH, Math.ceil(sigma * 3));
  const raw: number[] = [];
  for (let offset = 0; offset <= reach; offset++) {
    raw.push(Math.exp((-0.5 * offset * offset) / (sigma * sigma)));
  }
  const total = raw.reduce((sum, weight, offset) => sum + (offset === 0 ? weight : 2 * weight), 0);
  return { reach, weights: raw.map((weight) => weight / total) };
}

/**
 * Paints the frost of the panes into a stack already painted into a color target, one pane after another in the order
 * they lie on each other: a pane over a tile blurs the tile's frost again, as its backdrop filter would.
 *
 * @param gl - the context
 * @param frost - the frost program and its two half-size targets
 * @param color - the target holding the stack, frosted in place under the panes
 * @param request - what was painted, with the panes
 */
function paintFrost(gl: WebGL2RenderingContext, frost: Offscreen["frost"], color: Target, request: PaintRequest): void {
  if (request.frost.length === 0) {
    return;
  }
  const { program, across, up } = frost;
  // Blurred at half size: the deviation halves with it.
  const { reach, weights } = frostWeights(request.frostBlur / 2);
  const padded = new Float32Array(MAX_FROST_REACH + 1);
  padded.set(weights);
  const halfWidth = Math.ceil(request.width / 2);
  const halfHeight = request.height / 2;
  const stackHeight = request.height * request.count;

  gl.useProgram(program);
  setShared(gl, program, request);
  gl.uniform1i(gl.getUniformLocation(program, "uReach"), reach);
  gl.uniform1fv(gl.getUniformLocation(program, "uWeights"), padded);
  gl.uniform1i(gl.getUniformLocation(program, "uImage"), 2);
  const modeLocation = gl.getUniformLocation(program, "uMode");
  const rectLocation = gl.getUniformLocation(program, "uRect");
  const radiusLocation = gl.getUniformLocation(program, "uRadius");
  const tintLocation = gl.getUniformLocation(program, "uTint");
  gl.uniform1f(gl.getUniformLocation(program, "uSaturation"), request.frostSaturation);
  const quadLocation = gl.getUniformLocation(program, "uQuad");
  const quadStepLocation = gl.getUniformLocation(program, "uQuadStep");
  const targetLocation = gl.getUniformLocation(program, "uTarget");
  gl.activeTexture(gl.TEXTURE2);
  const vertices = 6 * request.count;

  for (const pane of request.frost) {
    // The pane at half size, and as far above and below it as the upward blur reads, within one frame.
    const left = Math.max(0, Math.floor(pane.x / 2) - 1);
    const right = Math.min(halfWidth, Math.ceil((pane.x + pane.width) / 2) + 1);
    const bottom = Math.max(0, Math.floor(pane.y / 2) - 1);
    const top = Math.min(halfHeight, Math.ceil((pane.y + pane.height) / 2) + 1);
    if (right <= left || top <= bottom) {
      continue;
    }

    bindTarget(gl, across, halfWidth, stackHeight / 2, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE);
    gl.bindTexture(gl.TEXTURE_2D, color.texture);
    gl.uniform1i(modeLocation, 0);
    gl.uniform2f(targetLocation, halfWidth, stackHeight / 2);
    gl.uniform1f(quadStepLocation, halfHeight);
    const from = Math.max(0, bottom - reach);
    gl.uniform4f(quadLocation, left, from, right - left, Math.min(halfHeight, top + reach) - from);
    gl.drawArrays(gl.TRIANGLES, 0, vertices);

    bindTarget(gl, up, halfWidth, stackHeight / 2, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE);
    gl.bindTexture(gl.TEXTURE_2D, across.texture);
    gl.uniform1i(modeLocation, 1);
    gl.uniform4f(quadLocation, left, bottom, right - left, top - bottom);
    gl.drawArrays(gl.TRIANGLES, 0, vertices);

    bindTarget(gl, color, request.width, stackHeight, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE);
    gl.bindTexture(gl.TEXTURE_2D, up.texture);
    gl.uniform1i(modeLocation, 2);
    gl.uniform2f(targetLocation, request.width, stackHeight);
    gl.uniform1f(quadStepLocation, request.height);
    gl.uniform4f(rectLocation, pane.x, pane.y, pane.width, pane.height);
    gl.uniform1f(radiusLocation, Math.max(0, Math.min(pane.radius, pane.width / 2, pane.height / 2)));
    const tint = pane.tint ?? [0, 0, 0, 0];
    gl.uniform4f(tintLocation, tint[0], tint[1], tint[2], tint[3]);
    const x = Math.max(0, Math.floor(pane.x));
    const y = Math.max(0, Math.floor(pane.y));
    gl.uniform4f(quadLocation, x, y, Math.min(request.width, Math.ceil(pane.x + pane.width)) - x, Math.min(request.height, Math.ceil(pane.y + pane.height)) - y);
    gl.drawArrays(gl.TRIANGLES, 0, vertices);
  }
  gl.activeTexture(gl.TEXTURE0);
}

/**
 * What both painters need to paint a stack off the screen: the color target the stack ends in, and the frost of the
 * panes on it.
 */
interface Offscreen {
  /** The target the stack is painted into and read back from; read with smoothing by the frost. */
  readonly color: Target;
  /** The frost program and its two half-size targets, one per direction of the blur. */
  readonly frost: { readonly program: WebGLProgram; readonly across: Target; readonly up: Target };
  /** Releases them. */
  readonly release: () => void;
}

/**
 * Makes the color target and the frost for painting off the screen.
 *
 * @param gl - the context
 * @returns them, or `null` if the context refused one
 */
function createOffscreen(gl: WebGL2RenderingContext): Offscreen | null {
  const color = createTarget(gl, true);
  const across = createTarget(gl, false);
  const up = createTarget(gl, true);
  const program = createProgram(gl, glassFrostShader, glassQuadVertexShader);
  const release = () => {
    [color, across, up].forEach((target) => target !== null && releaseTarget(gl, target));
    if (program !== null) {
      gl.deleteProgram(program);
    }
  };
  if (color === null || across === null || up === null || program === null) {
    release();
    return null;
  }
  return { color, frost: { program, across, up }, release };
}

/**
 * The painter of one pass: every pixel computes the whole glass. The fallback where float targets are missing.
 *
 * @param gl - the context
 * @param offscreen - the color target and frost to paint into, or `null` to paint onto the canvas
 * @returns the painter, or `null` if the program was rejected
 */
function onePass(gl: WebGL2RenderingContext, offscreen: Offscreen | null): Painter | null {
  const program = createProgram(gl, glassFragmentShader);
  if (program === null) {
    offscreen?.release();
    return null;
  }
  return {
    passes: 1,
    frosts: offscreen !== null,
    paint: (request) => {
      if (offscreen === null) {
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        gl.viewport(0, 0, request.width, request.height * request.count);
      } else if (!bindTarget(gl, offscreen.color, request.width, request.height * request.count, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE)) {
        return false;
      }
      gl.useProgram(program);
      setShared(gl, program, request);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      if (offscreen !== null) {
        paintFrost(gl, offscreen.frost, offscreen.color, request);
      }
      return true;
    },
    dispose: () => {
      gl.deleteProgram(program);
      offscreen?.release();
    },
  };
}

/**
 * The painter of three passes: the warp on a coarse grid, the height of every pixel, and its color from the heights
 * around it, onto the canvas or off the screen; off the screen, then the frost of the panes.
 *
 * @remarks
 * Needs float textures to draw into; without them, or where the driver refuses their formats, it is not made. The color
 * takes its slope from the heights beside each pixel, so the picture stays smooth at every size of buffer, which is what
 * lets the quality ladder go down on a graphics card without squares showing in the highlights.
 *
 * The warp is read with smoothing. On a large buffer its steps between two pixels are finer than a half float holds,
 * which would show as grain in the highlights, so a context that can smooth full floats keeps it in those.
 *
 * @param gl - the context
 * @param offscreen - whether to paint off the screen, with the panes' frost, rather than onto the canvas
 * @returns the painter, or `null` if a program or a target was rejected
 */
function threePasses(gl: WebGL2RenderingContext, offscreen: boolean): Painter | null {
  if (gl.getExtension("EXT_color_buffer_float") === null) {
    return null;
  }
  const fullFloats = !offscreen && gl.getExtension("OES_texture_float_linear") !== null;
  const warp = createProgram(gl, glassWarpShader);
  const height = createProgram(gl, glassHeightShader);
  const shade = createProgram(gl, glassShadeShader);
  const warpTarget = createTarget(gl, true);
  const heightTarget = createTarget(gl, false);
  const target = offscreen ? createOffscreen(gl) : null;
  const release = () => {
    [warp, height, shade].forEach((program) => program !== null && gl.deleteProgram(program));
    [warpTarget, heightTarget].forEach((target) => target !== null && releaseTarget(gl, target));
    target?.release();
  };
  if (warp === null || height === null || shade === null || warpTarget === null || heightTarget === null || (offscreen && target === null)) {
    release();
    return null;
  }
  // A driver may offer float targets and still refuse one of their formats, which shows only once one is drawn into.
  const warpFormat = (fullFloats ? [gl.RG32F, gl.RG16F] : [gl.RG16F]).find((format) => bindTarget(gl, warpTarget, 2, 2, format, gl.RG, gl.FLOAT));
  if (warpFormat === undefined || !bindTarget(gl, heightTarget, 2, 2, gl.R32F, gl.RED, gl.FLOAT)) {
    release();
    return null;
  }
  return {
    passes: 3,
    frosts: target !== null,
    paint: (request) => {
      const frames = request.height * request.count;
      const grid = warpGridSize(request.width, request.height);

      if (!bindTarget(gl, warpTarget, grid.width, grid.height * request.count, warpFormat, gl.RG, gl.FLOAT)) {
        return false;
      }
      gl.useProgram(warp);
      setShared(gl, warp, request);
      gl.uniform2f(gl.getUniformLocation(warp, "uWarpSize"), grid.width, grid.height);
      gl.drawArrays(gl.TRIANGLES, 0, 3);

      if (!bindTarget(gl, heightTarget, request.width, frames, gl.R32F, gl.RED, gl.FLOAT)) {
        return false;
      }
      gl.useProgram(height);
      setShared(gl, height, request);
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, warpTarget.texture);
      gl.uniform1i(gl.getUniformLocation(height, "uWarp"), 0);
      gl.uniform1f(gl.getUniformLocation(height, "uFrames"), request.count);
      gl.drawArrays(gl.TRIANGLES, 0, 3);

      if (target === null) {
        gl.bindFramebuffer(gl.FRAMEBUFFER, null);
        gl.viewport(0, 0, request.width, frames);
      } else if (!bindTarget(gl, target.color, request.width, frames, gl.RGBA8, gl.RGBA, gl.UNSIGNED_BYTE)) {
        return false;
      }
      gl.useProgram(shade);
      setShared(gl, shade, request);
      gl.activeTexture(gl.TEXTURE1);
      gl.bindTexture(gl.TEXTURE_2D, heightTarget.texture);
      gl.uniform1i(gl.getUniformLocation(shade, "uHeight"), 1);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      gl.activeTexture(gl.TEXTURE0);

      if (target !== null) {
        paintFrost(gl, target.frost, target.color, request);
      }
      return true;
    },
    dispose: release,
  };
}

/**
 * Makes the painter for a context.
 *
 * @remarks
 * It is the three passes, or the one pass where float targets are missing. Painting off the screen, for a software
 * renderer that shows its frames from stacks read back, the panes' frost comes after either; the stack then ends in a
 * color target, bound for reading, since reading back the canvas's own buffer costs a software renderer far more than
 * reading a texture.
 *
 * @param gl - the context
 * @param offscreen - whether to paint off the screen, the cheap way for a software renderer
 * @param plain - whether to take the one pass although float targets are there, after the three passes failed to paint
 * @returns the painter, or `null` if not even the one pass could be made
 */
export function createPainter(gl: WebGL2RenderingContext, offscreen: boolean, plain = false): Painter | null {
  return (plain ? null : threePasses(gl, offscreen)) ?? onePass(gl, offscreen ? createOffscreen(gl) : null);
}
