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
 * Tests of telling software rendering from a graphics card: the renderer names, the verdict, the look at WebGL and
 * the class on the root element.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, describe, it } from "node:test";

import { applyRendering, isSoftwareRenderer, judgeRendering, probeRendering, setRendering, SOFTWARE_RENDERING_CLASS } from "./rendering.ts";

/** The number of the `RENDERER` parameter. */
const RENDERER = 0x1f01;

/** The number of the unmasked renderer parameter. */
const UNMASKED_RENDERER = 0x9246;

/**
 * Makes a canvas whose WebGL answers as told.
 *
 * @param answer - the context for a request with and without the performance caveat; `null` refuses
 * @param log - where each request's caveat flag is written
 * @returns the canvas factory
 */
function canvases(answer: { readonly fast: object | null; readonly any: object | null }, log: boolean[] = []): () => HTMLCanvasElement {
  return () =>
    ({
      getContext: (kind: string, attributes: { failIfMajorPerformanceCaveat: boolean }) => {
        if (kind !== "webgl2") {
          return null;
        }
        log.push(attributes.failIfMajorPerformanceCaveat);
        return attributes.failIfMajorPerformanceCaveat ? answer.fast : answer.any;
      },
    }) as unknown as HTMLCanvasElement;
}

/**
 * Makes a WebGL context that names a renderer.
 *
 * @param name - the renderer's name
 * @param unmasked - whether the debug extension unmasks it
 * @returns the context and whether it was released
 */
function context(name: string, unmasked = true): { readonly gl: object; readonly released: () => boolean } {
  let lost = false;
  const gl = {
    RENDERER,
    getParameter: (parameter: number) => (parameter === (unmasked ? UNMASKED_RENDERER : RENDERER) ? name : "WebKit WebGL"),
    getExtension: (extension: string) => {
      if (extension === "WEBGL_debug_renderer_info") {
        return unmasked ? { UNMASKED_RENDERER_WEBGL: UNMASKED_RENDERER } : null;
      }
      if (extension === "WEBGL_lose_context") {
        return { loseContext: () => (lost = true) };
      }
      return null;
    },
  };
  return { gl, released: () => lost };
}

afterEach(() => setRendering(null));

describe("software renderer names", () => {
  it("are Chrome's SwiftShader, Mesa's llvmpipe and every renderer that calls itself software", () => {
    for (const name of [
      "ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero) (0x0000C0DE)), SwiftShader driver)",
      "Google SwiftShader",
      "llvmpipe (LLVM 15.0.7, 256 bits)",
      "softpipe",
      "ANGLE (Microsoft, Microsoft Basic Render Driver Direct3D11 vs_5_0 ps_5_0, D3D11)",
      "Apple Software Renderer",
    ]) {
      assert.equal(isSoftwareRenderer(name), true, name);
    }
  });

  it("are not a graphics card's", () => {
    for (const name of [
      "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 (0x00002503) Direct3D11 vs_5_0 ps_5_0, D3D11)",
      "ANGLE (Intel, Intel(R) UHD Graphics 770 Direct3D11 vs_5_0 ps_5_0, D3D11)",
      "Apple M2",
      "AMD Radeon RX 6800 (radeonsi, navi21, LLVM 15.0.7, DRM 3.49)",
      "Mali-G78",
    ]) {
      assert.equal(isSoftwareRenderer(name), false, name);
    }
  });
});

describe("the verdict", () => {
  it("is software without WebGL, with a performance caveat, or with a software renderer", () => {
    assert.equal(judgeRendering({ webgl: false, caveat: false, renderer: null }), "software");
    assert.equal(judgeRendering({ webgl: true, caveat: true, renderer: "NVIDIA GeForce RTX 3060" }), "software");
    assert.equal(judgeRendering({ webgl: true, caveat: false, renderer: "Google SwiftShader" }), "software");
  });

  it("is a graphics card for a fast context with a card's name or no name at all", () => {
    assert.equal(judgeRendering({ webgl: true, caveat: false, renderer: "Apple M2" }), "gpu");
    assert.equal(judgeRendering({ webgl: true, caveat: false, renderer: null }), "gpu");
  });
});

describe("the look at WebGL", () => {
  it("asks for a context without a performance caveat first, reads the unmasked name and lets the context go", () => {
    const card = context("ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)");
    const log: boolean[] = [];
    const probe = probeRendering(canvases({ fast: card.gl, any: card.gl }, log));
    assert.deepEqual(probe, { webgl: true, caveat: false, renderer: "ANGLE (NVIDIA, NVIDIA GeForce RTX 3060 Direct3D11 vs_5_0 ps_5_0, D3D11)" });
    assert.deepEqual(log, [true]);
    assert.equal(card.released(), true);
    assert.equal(judgeRendering(probe), "gpu");
  });

  it("finds the caveat when only a context with one is offered", () => {
    const software = context("Google SwiftShader");
    const probe = probeRendering(canvases({ fast: null, any: software.gl }));
    assert.equal(probe.caveat, true);
    assert.equal(probe.renderer, "Google SwiftShader");
    assert.equal(software.released(), true);
    assert.equal(judgeRendering(probe), "software");
  });

  it("reads the plain renderer name where the browser does not unmask it", () => {
    const probe = probeRendering(canvases({ fast: context("llvmpipe (LLVM 15.0.7, 256 bits)", false).gl, any: null }));
    assert.equal(probe.renderer, "llvmpipe (LLVM 15.0.7, 256 bits)");
    assert.equal(judgeRendering(probe), "software");
  });

  it("finds no WebGL when every context is refused or making one throws", () => {
    assert.deepEqual(probeRendering(canvases({ fast: null, any: null })), { webgl: false, caveat: false, renderer: null });
    const throwing = (): HTMLCanvasElement =>
      ({
        getContext: () => {
          throw new Error("blocked");
        },
      }) as unknown as HTMLCanvasElement;
    assert.equal(probeRendering(throwing).webgl, false);
  });
});

describe("the class on the root element", () => {
  /**
   * Makes an element that keeps its classes.
   *
   * @returns the element and its classes
   */
  function element(): { readonly root: Element; readonly classes: Set<string> } {
    const classes = new Set<string>(["dark"]);
    const root = {
      classList: {
        toggle: (name: string, on: boolean) => {
          if (on) {
            classes.add(name);
          } else {
            classes.delete(name);
          }
          return on;
        },
      },
    } as unknown as Element;
    return { root, classes };
  }

  it("is there while the browser draws in software, and only then", () => {
    const { root, classes } = element();
    setRendering("software");
    assert.equal(applyRendering(root), "software");
    assert.equal(classes.has(SOFTWARE_RENDERING_CLASS), true);

    setRendering("gpu");
    assert.equal(applyRendering(root), "gpu");
    assert.equal(classes.has(SOFTWARE_RENDERING_CLASS), false);
    assert.equal(classes.has("dark"), true);
  });
});
