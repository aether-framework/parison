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
 * Tinting what is drawn on a surface.
 *
 * @packageDocumentation
 */

import { parseTint } from "../layers/layers.ts";
import type { DrawableImage, Surface } from "../surface.ts";

/**
 * How often the picture is laid on itself before it is multiplied. Every time halves what is still see-through in the
 * exponent: after eight times a pixel of any opacity ends less than half an eighth bit step from its color times the
 * tint.
 */
const FILLS = 8;

/**
 * Draws a picture tinted: every pixel's color times the tint's, with the pixel's own opacity. The tint's opacity is
 * left to the caller, who lays the result with it.
 *
 * @remarks
 * A canvas multiplies a color only where the picture below is opaque; where it is half transparent it mixes the tint
 * itself in, which shows as light seams at shadows and soft edges. So the picture is filled up first: laid on itself,
 * a pixel keeps its color and grows opaque. Then it is multiplied and cut back to its own opacity.
 *
 * @param target - the surface, at least of the size; its top left corner is drawn over, and its context must have no
 *   clip; transform, opacity and operation are left as they were
 * @param source - the picture, not the target's own canvas
 * @param tint - the tint, as a layer names it
 * @param width - the picture's width in pixels
 * @param height - the picture's height in pixels
 */
export function drawTinted(target: Surface, source: DrawableImage, tint: string, width: number, height: number): void {
  const { r, g: green, b } = parseTint(tint);
  const g = target.context;
  g.save();
  g.setTransform(1, 0, 0, 1, 0, 0);
  g.globalAlpha = 1;
  g.globalCompositeOperation = "source-over";
  g.clearRect(0, 0, width, height);
  g.drawImage(source, 0, 0, width, height, 0, 0, width, height);
  for (let count = 0; count < FILLS; count++) {
    g.drawImage(target.canvas, 0, 0, width, height, 0, 0, width, height);
  }
  g.globalCompositeOperation = "multiply";
  g.fillStyle = `rgb(${r} ${green} ${b})`;
  g.fillRect(0, 0, width, height);
  g.globalCompositeOperation = "destination-in";
  g.drawImage(source, 0, 0, width, height, 0, 0, width, height);
  g.restore();
}
