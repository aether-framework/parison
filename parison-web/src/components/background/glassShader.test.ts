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
 * Tests that the glass background keeps its light a glow in the glass and never a bright spot: the night light stays
 * within the blue of the mark, and the light never covers the glass whole.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  glassFragmentShader,
  glassFrostShader,
  glassHeightShader,
  glassShadeShader,
  glassWarpShader,
} from "./glassShader.ts";

/** The blue of Parison's mark, which the night light may reach but not pass. */
const MARK_BLUE = [0.212, 0.522, 1.0] as const;

/**
 * Reads the colors of a `vec3` array constant from the shader's source.
 *
 * @param name - the constant's name
 * @returns its colors
 */
function colorsOf(name: string): number[][] {
  const block = new RegExp(`const vec3 ${name}\\[\\d\\] = vec3\\[\\d\\]\\(([^;]*)\\);`).exec(glassFragmentShader)?.[1];
  assert.ok(block !== undefined, `the shader declares ${name}`);
  return [...block.matchAll(/vec3\(([^)]*)\)/g)].map((match) => (match[1] ?? "").split(",").map(Number));
}

/**
 * The relative luminance of a linear color.
 *
 * @param color - red, green and blue from 0 to 1
 * @returns the luminance
 */
function luminance(color: readonly number[]): number {
  return 0.2126 * (color[0] ?? 0) + 0.7152 * (color[1] ?? 0) + 0.0722 * (color[2] ?? 0);
}

describe("the glass background's light", () => {
  it("never grows brighter than the blue of the mark by night, so it has no white core", () => {
    const light = colorsOf("LIGHT");
    assert.equal(light.length, 3);
    for (const color of light) {
      assert.ok(luminance(color) <= luminance(MARK_BLUE), `${color.join(", ")} is no brighter than the mark's blue`);
      color.forEach((channel, index) => assert.ok(channel <= (MARK_BLUE[index] ?? 0), `${color.join(", ")} stays within the mark's blue`));
    }
  });

  it("only ever tints part of the glass, so the folds stay visible inside it", () => {
    const reach = /const vec2 LIGHT_REACH = vec2\(([\d.]+), ([\d.]+)\);/.exec(glassFragmentShader);
    assert.ok(reach !== null, "the shader declares how far the light reaches");
    assert.ok(Number(reach[1]) < 0.85 && Number(reach[2]) < 0.85);
    assert.match(glassFragmentShader, /color = mix\(color, lit, [^;]*LIGHT_REACH/);
  });
});

describe("the cheap passes for a software renderer", () => {
  it("paint the same glass as the single pass: the same fields, noise, colors and shading", () => {
    const library = glassFragmentShader.slice(0, glassFragmentShader.indexOf("void main(void)"));
    for (const pass of [glassWarpShader, glassHeightShader, glassShadeShader, glassFrostShader]) {
      assert.ok(pass.startsWith(library), "the pass is built on the shared library");
    }
    assert.match(glassFragmentShader, /foldHeight\(p, warp\(p, t\)\)/);
    assert.match(glassWarpShader, /warp\(p, t\)/);
    assert.match(glassHeightShader, /foldHeight\(p, r\)/);
    assert.match(glassShadeShader, /shade\(fragment, height, slope\)/);
  });

  it("frost the panes with the saturation matrix CSS's saturate filter uses", () => {
    for (const coefficient of ["0.213 + 0.787 * s", "0.715 + 0.285 * s", "0.072 + 0.928 * s"]) {
      assert.ok(glassFrostShader.includes(coefficient), coefficient);
    }
  });
});

describe("the fragment shaders", () => {
  it("count and sample with the same precision on a phone as on a desktop", () => {
    // A phone's default, sixteen bits, is too short for the noise's wrapping products, the moment in seconds and a float height.
    const shaders = [glassFragmentShader, glassWarpShader, glassHeightShader, glassShadeShader, glassFrostShader];
    for (const type of ["float", "int", "sampler2D"]) {
      assert.ok(
        shaders.every((source) => source.includes(`precision highp ${type};`)),
        type,
      );
    }
  });
});
