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
 * The layers Glazz2D adds to the appearance studio's preview: the foot box the engine collides with and the place of
 * the emote bubble, from the character's own values or the engine's. They only draw; they never change the character.
 *
 * @packageDocumentation
 */

import { ENGINE_PAYLOAD, engineValues } from "../engine/engine.ts";
import type { PreviewLayerContext, PreviewLayerContribution } from "../npcSlots.ts";

/** A rectangle in frame pixels. */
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

/** Where the emote bubble points. */
export interface EmoteAnchor {
  /** The point's x, in frame pixels. */
  readonly x: number;
  /** The point's y, in frame pixels. */
  readonly y: number;
  /** Whether the character sets the place; `false` for the engine's place above the head. */
  readonly own: boolean;
}

/** The bubble's width in frame pixels. */
const BUBBLE_WIDTH = 12;

/** The bubble's height in frame pixels. */
const BUBBLE_HEIGHT = 8;

/** The length of the bubble's tail in frame pixels. */
const TAIL = 3;

/** The color used when the canvas's text color cannot be read. */
const FALLBACK_COLOR = "#8a8a8a";

/**
 * Returns the center of the rig's foot box: the point Glazz2D places a character by.
 *
 * @param layer - the layer context
 * @returns the point
 */
function footPoint(layer: PreviewLayerContext): { readonly x: number; readonly y: number } {
  const foot = layer.rig.foot;
  return { x: foot.x + foot.width / 2, y: foot.y + foot.height / 2 };
}

/**
 * Computes the engine's foot box: its size from the character or the engine, centered on the rig's feet.
 *
 * @param layer - the layer context
 * @returns the box in frame pixels
 */
export function footBox(layer: PreviewLayerContext): Box {
  const values = engineValues(layer.aspects?.[ENGINE_PAYLOAD]);
  const point = footPoint(layer);
  return {
    x: Math.round(point.x - values.footWidth / 2),
    y: Math.round(point.y - values.footHeight / 2),
    width: values.footWidth,
    height: values.footHeight,
  };
}

/**
 * Computes where the emote bubble points: the feet plus the character's offset, or the top of the frame above the
 * feet when the engine places the bubble.
 *
 * @param layer - the layer context
 * @returns the anchor
 */
export function emoteAnchor(layer: PreviewLayerContext): EmoteAnchor {
  const values = engineValues(layer.aspects?.[ENGINE_PAYLOAD]);
  const point = footPoint(layer);
  if (values.emoteX === null || values.emoteY === null) {
    return { x: Math.round(point.x), y: 0, own: false };
  }
  return { x: Math.round(point.x + values.emoteX), y: Math.round(point.y + values.emoteY), own: true };
}

/**
 * Reads the color the canvas's text is drawn in, so the layers follow the light and dark theme.
 *
 * @param context - the canvas context
 * @returns the color
 */
function inkOf(context: CanvasRenderingContext2D): string {
  const canvas = context.canvas as HTMLCanvasElement | undefined;
  if (canvas === undefined || typeof globalThis.getComputedStyle !== "function" || !(canvas instanceof globalThis.Element)) {
    return FALLBACK_COLOR;
  }
  const color = globalThis.getComputedStyle(canvas).color;
  return color === "" ? FALLBACK_COLOR : color;
}

/**
 * Draws the engine's foot box as a dashed outline, so it stays apart from the studio's solid rig foot box without
 * relying on color.
 *
 * @param layer - the layer context
 */
export function drawFoot(layer: PreviewLayerContext): void {
  const { context } = layer;
  const box = footBox(layer);
  context.strokeStyle = inkOf(context);
  context.lineWidth = 1;
  context.setLineDash([2, 1]);
  context.strokeRect(box.x + 0.5, box.y + 0.5, Math.max(0, box.width - 1), Math.max(0, box.height - 1));
}

/**
 * Draws the emote bubble's outline with its tail at the anchor: solid where the character sets the place, dashed
 * where the engine places it above the head.
 *
 * @param layer - the layer context
 */
export function drawEmote(layer: PreviewLayerContext): void {
  const { context } = layer;
  const anchor = emoteAnchor(layer);
  // The engine's place is above the head, outside the frame; the bubble then hangs from the frame's top edge.
  const top = anchor.own ? anchor.y - TAIL - BUBBLE_HEIGHT : anchor.y;
  const tip = anchor.own ? anchor.y : anchor.y + BUBBLE_HEIGHT + TAIL;
  const left = anchor.x - BUBBLE_WIDTH / 2;
  const bottom = top + BUBBLE_HEIGHT;
  context.strokeStyle = inkOf(context);
  context.lineWidth = 1;
  context.setLineDash(anchor.own ? [] : [2, 1]);
  context.beginPath();
  context.moveTo(left + 0.5, top + 0.5);
  context.lineTo(left + BUBBLE_WIDTH - 0.5, top + 0.5);
  context.lineTo(left + BUBBLE_WIDTH - 0.5, bottom - 0.5);
  context.lineTo(anchor.x + 1.5, bottom - 0.5);
  context.lineTo(anchor.x + 0.5, tip - 0.5);
  context.lineTo(anchor.x - 0.5, bottom - 0.5);
  context.lineTo(left + 0.5, bottom - 0.5);
  context.closePath();
  context.stroke();
}

/** The foot box layer, drawn above the character. */
export const FOOT_LAYER: PreviewLayerContribution = { title: "layers.foot", place: "above", on: true, draw: drawFoot };

/** The emote bubble layer, drawn above the character. */
export const EMOTE_LAYER: PreviewLayerContribution = { title: "layers.emote", place: "above", on: false, draw: drawEmote };
