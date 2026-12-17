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
 * The color collision is drawn in, which each person chooses for themselves: the presets, reading a stored choice, and
 * how a shape is painted in it so it reads on light, dark and busy tile art alike.
 *
 * @remarks
 * Kept free of React and the UI kit, so the module's preferences can read a stored color without loading the editor.
 *
 * A collision shape is painted in three layers: a translucent wash of the color, a wide halo line in near black or white
 * (whichever stands further from the color), and a narrower line of the color on top of the halo. On light art the dark
 * halo carries the outline, on dark art the colored line does, and the wash marks the area on both. The selected shape
 * gets a black-and-white dashed outline and handles that look the same whatever color the person chose, so a selection
 * never depends on the color.
 *
 * @packageDocumentation
 */

/** A preset color of collision. */
export interface CollisionPreset {
  /** The color, as `#rrggbb`. */
  readonly color: string;
  /** Its name's key below `tilesetEdit.collisionColor.presets`. */
  readonly name: "red" | "orange" | "yellow" | "cyan" | "magenta" | "white";
}

/**
 * The color collision takes until the person chooses one: a strong red, the color collision has in most level
 * editors. It stands apart from the selection's cobalt and from the amber of a conflict, and keeps well over 3:1 against
 * its dark halo.
 */
export const DEFAULT_COLLISION_COLOR = "#ff3048";

/** The presets the picker offers, strong colors that read over game art; the first is the default. */
export const COLLISION_PRESETS: readonly CollisionPreset[] = [
  { color: DEFAULT_COLLISION_COLOR, name: "red" },
  { color: "#ff8a00", name: "orange" },
  { color: "#ffe14a", name: "yellow" },
  { color: "#22d3ee", name: "cyan" },
  { color: "#ff4fd8", name: "magenta" },
  { color: "#ffffff", name: "white" },
];

/** A color as the picker and the preference keep it. */
const HEX = /^#[0-9a-f]{6}$/;

/**
 * Reads a stored collision color.
 *
 * @param raw - the stored value
 * @returns the color as lowercase `#rrggbb`, or `undefined` for anything else
 */
export function readCollisionColor(raw: unknown): string | undefined {
  if (typeof raw !== "string") {
    return undefined;
  }
  const color = raw.trim().toLowerCase();
  return HEX.test(color) ? color : undefined;
}

/**
 * Returns the relative luminance of a `#rrggbb` color, as WCAG defines it.
 *
 * @param color - the color
 * @returns the luminance, 0 for black to 1 for white
 */
export function luminance(color: string): number {
  const channel = (offset: number): number => {
    const value = Number.parseInt(color.slice(offset, offset + 2), 16) / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5);
}

/**
 * Returns the contrast ratio of two `#rrggbb` colors, as WCAG defines it.
 *
 * @param a - one color
 * @param b - the other
 * @returns the ratio, from 1 to 21
 */
export function contrast(a: string, b: string): number {
  const one = luminance(a);
  const two = luminance(b);
  return (Math.max(one, two) + 0.05) / (Math.min(one, two) + 0.05);
}

/** The dark halo under a light color. */
export const DARK_HALO = "#0b0d10";

/** The light halo under a dark color. */
export const LIGHT_HALO = "#ffffff";

/** How a collision shape is painted in a color. */
export interface CollisionStyle {
  /** The line of the color. */
  readonly line: string;
  /** The halo under the line: near black or white, whichever stands further from the color. */
  readonly halo: string;
  /** The wash inside the shape: the color, translucent. */
  readonly fill: string;
  /** The wash inside the selected shape, stronger. */
  readonly selectedFill: string;
}

/**
 * Returns how collision is painted in a color.
 *
 * @param color - the person's color, as `#rrggbb`
 * @returns the line, the halo and the washes
 */
export function collisionStyle(color: string): CollisionStyle {
  const line = readCollisionColor(color) ?? DEFAULT_COLLISION_COLOR;
  const halo = contrast(line, DARK_HALO) >= contrast(line, LIGHT_HALO) ? DARK_HALO : LIGHT_HALO;
  return { line, halo, fill: `${line}4d`, selectedFill: `${line}80` };
}

/**
 * Paints a traced shape (the context's current path) as collision: the wash, the halo and the line.
 *
 * @param context - the context, with the shape's path traced
 * @param style - the style of the person's color
 * @param pixel - the size of one device pixel in the context's units
 * @param options - `fill` false for an open line, which takes no wash; `selected` for the stronger wash
 */
export function paintCollision(
  context: CanvasRenderingContext2D,
  style: CollisionStyle,
  pixel: number,
  options: { readonly fill: boolean; readonly selected?: boolean },
): void {
  if (options.fill) {
    context.fillStyle = options.selected === true ? style.selectedFill : style.fill;
    context.fill();
  }
  context.setLineDash([]);
  context.lineWidth = 5 * pixel;
  context.strokeStyle = style.halo;
  context.stroke();
  context.lineWidth = 3 * pixel;
  context.strokeStyle = style.line;
  context.stroke();
}

/** How far outside a shape's box its selection frame runs, in device pixels: clear of the shape's halo. */
export const SELECTION_GAP = 5;

/** A box in the context's units. */
export interface Box {
  /** The left edge. */
  readonly x: number;
  /** The top edge. */
  readonly y: number;
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/**
 * Returns the corners of a selection frame: the shape's box grown by {@link SELECTION_GAP} device pixels on every side,
 * kept inside the drawn area so the frame of a shape that covers the whole tile stays in sight.
 *
 * @param box - the shape's box in the context's units
 * @param pixel - the size of one device pixel in the context's units
 * @param area - the drawn area's width and height in the context's units
 * @returns the north-west, north-east, south-west and south-east corners
 */
export function selectionCorners(box: Box, pixel: number, area: { readonly width: number; readonly height: number }): readonly (readonly [number, number])[] {
  const gap = SELECTION_GAP * pixel;
  const inset = 1.5 * pixel;
  const clampX = (value: number): number => Math.max(inset, Math.min(area.width - inset, value));
  const clampY = (value: number): number => Math.max(inset, Math.min(area.height - inset, value));
  const left = clampX(box.x - gap);
  const top = clampY(box.y - gap);
  const right = clampX(box.x + box.width + gap);
  const bottom = clampY(box.y + box.height + gap);
  return [[left, top], [right, top], [left, bottom], [right, bottom]];
}

/**
 * Paints the selection of a shape: a black-and-white dashed frame just outside its box, as image editors draw a
 * selection, with a square handle at each corner when it can be resized. Both look the same in every color, so a
 * selected shape never depends on the color the person chose.
 *
 * @param context - the context
 * @param box - the shape's box in the context's units
 * @param pixel - the size of one device pixel in the context's units
 * @param area - the drawn area's width and height in the context's units, which the frame stays inside
 * @param handles - whether to draw the corner handles
 */
export function paintSelection(context: CanvasRenderingContext2D, box: Box, pixel: number, area: { readonly width: number; readonly height: number }, handles: boolean): void {
  const corners = selectionCorners(box, pixel, area);
  const [nw, , , se] = corners;
  if (nw === undefined || se === undefined) {
    return;
  }
  context.lineWidth = 2 * pixel;
  context.setLineDash([]);
  context.strokeStyle = "#ffffff";
  context.strokeRect(nw[0], nw[1], se[0] - nw[0], se[1] - nw[1]);
  context.setLineDash([4 * pixel, 4 * pixel]);
  context.strokeStyle = "#000000";
  context.strokeRect(nw[0], nw[1], se[0] - nw[0], se[1] - nw[1]);
  context.setLineDash([]);
  if (!handles) {
    return;
  }
  const side = 8 * pixel;
  for (const [cx, cy] of corners) {
    context.fillStyle = "#ffffff";
    context.fillRect(cx - side / 2, cy - side / 2, side, side);
    context.lineWidth = 1.5 * pixel;
    context.strokeStyle = "#000000";
    context.strokeRect(cx - side / 2, cy - side / 2, side, side);
  }
}
