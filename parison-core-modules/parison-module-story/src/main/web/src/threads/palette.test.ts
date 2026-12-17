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
 * Tests the colors of the threads: every one can be seen by day and by night, and new threads differ as long as they
 * can.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { nextColor, THREAD_COLORS, threadColor, threadFill } from "./palette.ts";

/** The grounds a mark stands on, as linear light: the darkest by day and the lightest by night. */
const GROUNDS = { day: luminanceOf([0xe6, 0xea, 0xf0]), night: luminanceOf([0x1d, 0x21, 0x27]) };

/**
 * Weighs linear red, green and blue as the eye does.
 *
 * @param rgb - the linear parts
 * @returns the luminance
 */
function weigh([red, green, blue]: readonly [number, number, number]): number {
  const [r, g, b] = [red, green, blue].map((part) => Math.min(1, Math.max(0, part))) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/**
 * Reads the luminance of a screen color.
 *
 * @param rgb - red, green and blue from 0 to 255
 * @returns the luminance
 */
function luminanceOf(rgb: readonly [number, number, number]): number {
  return weigh(rgb.map((part) => (part / 255 <= 0.04045 ? part / 255 / 12.92 : ((part / 255 + 0.055) / 1.055) ** 2.4)) as [number, number, number]);
}

/**
 * Reads the luminance of an `oklch` color.
 *
 * @param lightness - from 0 to 1
 * @param chroma - the chroma
 * @param hue - the hue in degrees
 * @returns the luminance
 */
function oklchLuminance(lightness: number, chroma: number, hue: number): number {
  const a = chroma * Math.cos((hue * Math.PI) / 180);
  const b = chroma * Math.sin((hue * Math.PI) / 180);
  const l = (lightness + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const m = (lightness - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const s = (lightness - 0.0894841775 * a - 1.291485548 * b) ** 3;
  return weigh([4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s]);
}

test("every color has at least 3:1 against the ground by day and by night", () => {
  const css = readFileSync(new URL("../module.css", import.meta.url), "utf8");
  for (const color of THREAD_COLORS) {
    for (const [time, selector] of [["day", "^"], ["night", "^\\.dark "]] as const) {
      const found = new RegExp(`${selector}\\.story-thread-${color} \\{ background-color: oklch\\(([\\d.]+) ([\\d.]+) ([\\d.]+)\\)`, "m").exec(css);
      assert.ok(found, `${color} has a color by ${time}`);
      const [light, dark] = [oklchLuminance(Number(found[1]), Number(found[2]), Number(found[3])), GROUNDS[time]].sort((one, other) => other - one) as [number, number];
      const contrast = (light + 0.05) / (dark + 0.05);
      assert.ok(contrast >= 3, `${color} by ${time}: ${contrast.toFixed(2)}`);
    }
  }
});

test("new threads take every color before one comes again, and an unknown color is shown as stone", () => {
  let used: readonly string[] = [];
  for (let count = 0; count < THREAD_COLORS.length; count += 1) used = [...used, nextColor(used)];

  assert.deepEqual(used, THREAD_COLORS);
  assert.equal(nextColor(used.filter((color) => color !== "teal")), "teal");
  assert.equal(threadColor("neon"), "stone");
  assert.equal(threadFill("sky"), "story-thread-sky");
});
