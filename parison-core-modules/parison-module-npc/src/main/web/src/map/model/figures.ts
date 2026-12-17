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
 * How the overlay of characters draws who is where at the clock's minute, and what it says under the pointer.
 *
 * @remarks
 * A character with a drawable look is drawn with a frame of its composed sheet: the first animation whose key says
 * it walks while it walks, else the first, facing where it heads or the way its stop says. A character without one
 * is drawn as a dot with its name, and its description says why. Characters at the place the inspector shows are
 * ringed. Only what the view shows is drawn.
 *
 * @packageDocumentation
 */

import type { MapPainter, OverlayItem, StageFigure, WorldPoint } from "@parison-api/core.map";

import { poseOf, stillOf } from "../../figure/model/frame.ts";
import type { Still } from "../../figure/model/frame.ts";
import type { FigureLook, FigureMiss } from "../../figure/model/sprites.ts";
import type { SimulatedDayJson } from "../../schedule/model/wire.ts";

import type { StopMarker } from "./stops.ts";
import { figureRect, figuresOn, footPoint, inView, lookDirection } from "./whereabouts.ts";
import type { MapGrid, PixelRect, Whereabout } from "./whereabouts.ts";

/** The words the overlay shows, in the reader's language. */
export interface OverlayWords {
  /**
   * Describes a character where it is.
   *
   * @param name - the character's name
   * @param where - where it is
   * @returns the words, such as "Baker, baking"
   */
  readonly figure: (name: string, where: Whereabout) => string;
  /**
   * Says what a character does, under the pointer.
   *
   * @param where - where it is
   * @returns the words, such as "On the way"
   */
  readonly doing: (where: Whereabout) => string;
  /**
   * Names a stop marker.
   *
   * @param marker - the marker
   * @returns the words
   */
  readonly stop: (marker: StopMarker) => string;
  /**
   * Says why a character is drawn as a dot.
   *
   * @param name - the character's name
   * @param reason - why its look cannot be drawn
   * @returns the words, such as "Baker has no look yet"
   */
  readonly miss: (name: string, reason: FigureMiss) => string;
}

/** What the overlay draws. */
export interface CharactersOnMap {
  /** The map's grid. */
  readonly grid: MapGrid;
  /** The simulated days of the characters. */
  readonly days: readonly SimulatedDayJson[];
  /** The clock's minute of the day. */
  readonly minute: number;
  /** The characters' names by document id. */
  readonly names: ReadonlyMap<string, string>;
  /** The composed looks of the characters, by document id. */
  readonly looks: ReadonlyMap<string, FigureLook>;
  /** Why the characters without a look are drawn as dots, by document id. */
  readonly misses: ReadonlyMap<string, FigureMiss>;
  /** The stops on the map. */
  readonly markers: readonly StopMarker[];
  /** The place the inspector shows, as `map#object`, or `null`. */
  readonly mark: string | null;
  /** The words. */
  readonly words: OverlayWords;
}

/** The size of a figure drawn without a look. */
const DOT = 5;

/** How long a walking frame shows, in milliseconds, when its rig gives no duration. */
const FRAME_MS = 150;

/** A figure placed on the map. */
export interface Placed {
  /** Where the character is. */
  readonly where: Whereabout;
  /** The point its feet stand on. */
  readonly foot: WorldPoint;
  /** The rectangle it covers. */
  readonly rect: PixelRect;
  /** Its look, or `undefined` for a dot. */
  readonly look: FigureLook | undefined;
}

/**
 * Places the characters on the map at the minute.
 *
 * @param data - what the overlay draws
 * @returns the figures, in drawing order: from the top of the map down, so nearer ones cover farther ones
 */
export function placeFigures(data: CharactersOnMap): readonly Placed[] {
  const placed: Placed[] = [];
  for (const where of figuresOn(data.days, data.grid.id, data.minute)) {
    const foot = footPoint(where.cell, data.grid);
    if (foot === null) continue;
    const look = data.looks.get(where.character);
    const rect = look === undefined ? figureRect({ x: foot.x, y: foot.y + DOT }, DOT * 2, DOT * 2) : figureRect(foot, look.rig.frameWidth, look.rig.frameHeight);
    placed.push({ where, foot, rect, look });
  }
  return placed.sort((a, b) => a.foot.y - b.foot.y);
}

/**
 * Finds the frame of its sheet a figure shows: the first animation whose key says it walks while it walks, else the
 * first, facing where it heads or the way its stop says.
 *
 * @param figure - the figure
 * @param look - its look
 * @param time - the time of the frame, in milliseconds
 * @returns the frame, or `null` when the look has none to show
 */
export function stillAt(figure: Pick<Placed, "where">, look: FigureLook, time: number): Still | null {
  const { rig } = look;
  const walking = figure.where.walking;
  const animation = (walking ? rig.animations.find((each) => each.key.toLowerCase().includes("walk")) : undefined) ?? rig.animations[0];
  if (animation === undefined) return null;
  const pose = poseOf(animation, lookDirection(figure.where));
  if (pose === null) return null;
  const duration = animation.durations[0] ?? FRAME_MS;
  const index = walking && animation.frames > 1 ? Math.floor(time / Math.max(1, duration)) % animation.frames : 0;
  return stillOf(rig, pose, index);
}

/**
 * Draws a figure's frame of its sheet.
 *
 * @param painter - the painter
 * @param figure - the figure
 * @param look - its look
 * @param description - what it shows
 * @param time - the time of the frame, in milliseconds
 * @returns whether a frame was drawn
 */
export function drawFrame(painter: MapPainter, figure: Pick<Placed, "where" | "foot">, look: FigureLook, description: string, time: number): boolean {
  const still = stillAt(figure, look, time);
  if (still === null) return false;
  painter.image(look.image, still.frame, figure.foot, { description, ...still.style });
  return true;
}

/**
 * Makes the figure an embedded map stage stands among the map's trees and roofs: the frame of its sheet, or, without a
 * look that has one, no picture, which the stage shows as a dot with the name.
 *
 * @param id - the figure's id, the same from frame to frame
 * @param name - what people call it, never empty
 * @param figure - where it is and where its feet stand
 * @param look - its look, or `undefined` for none
 * @param time - the time of the frame, in milliseconds
 * @returns the figure
 */
export function stageFigure(id: string, name: string, figure: Pick<Placed, "where" | "foot">, look: FigureLook | undefined, time: number): StageFigure {
  const still = look === undefined ? null : stillAt(figure, look, time);
  if (look === undefined || still === null) return { id, name, foot: figure.foot, image: null };
  return { id, name, foot: figure.foot, image: look.image, frame: still.frame, style: still.style };
}

/**
 * Draws the characters and stops the view shows.
 *
 * @param painter - the painter
 * @param view - the part of the map in view
 * @param data - what the overlay draws
 * @param time - the time, in milliseconds, that walking frames follow
 */
export function drawCharacters(painter: MapPainter, view: PixelRect, data: CharactersOnMap, time: number): void {
  for (const marker of inView(data.markers, (each) => figureRect(each.point, 8, 8), view)) {
    painter.circle(marker.point, 3, { stroke: "ink", fill: "paper", lineWidth: 1, dashed: true, description: data.words.stop(marker) });
  }
  for (const figure of inView(placeFigures(data), (each) => each.rect, view)) {
    const name = data.names.get(figure.where.character) ?? "";
    const description = data.words.figure(name, figure.where);
    if (data.mark !== null && figure.where.place === data.mark) {
      painter.circle(figure.foot, 10, { stroke: "accent", lineWidth: 2, description });
    }
    if (figure.look !== undefined && drawFrame(painter, figure, figure.look, description, time)) continue;
    const miss = data.misses.get(figure.where.character);
    drawDot(painter, figure, name, miss === undefined ? description : `${description} · ${data.words.miss(name, miss)}`);
  }
}

/**
 * Draws a figure without a look: a dot, filled by whether it walks, with its name above.
 *
 * @param painter - the painter
 * @param figure - where the figure stands
 * @param name - the character's name
 * @param description - what it shows, with why it is a dot
 */
export function drawDot(painter: MapPainter, figure: Pick<Placed, "where" | "foot">, name: string, description: string): void {
  const center = { x: figure.foot.x, y: figure.foot.y - DOT };
  painter.circle(center, DOT, { fill: figure.where.walking ? "progress" : "accent", stroke: "paper", lineWidth: 1.5, description });
  painter.label(name, { x: center.x, y: center.y - DOT - 2 }, { description, color: "ink", priority: 1 });
}

/**
 * Says what is under the pointer: the topmost character, else the nearest stop.
 *
 * @param at - the pointer
 * @param data - what the overlay draws
 * @returns the item, or `null`
 */
export function hitCharacters(at: WorldPoint, data: CharactersOnMap): OverlayItem | null {
  const figures = placeFigures(data);
  for (let index = figures.length - 1; index >= 0; index--) {
    const figure = figures[index];
    if (figure === undefined) continue;
    const { rect } = figure;
    if (at.x >= rect.x && at.x <= rect.x + rect.width && at.y >= rect.y && at.y <= rect.y + rect.height) {
      const name = data.names.get(figure.where.character) ?? "";
      const doing = data.words.doing(figure.where);
      const miss = figure.look === undefined ? data.misses.get(figure.where.character) : undefined;
      return { label: name, description: miss === undefined ? doing : `${doing} · ${data.words.miss(name, miss)}` };
    }
  }
  for (const marker of data.markers) {
    if (Math.abs(marker.point.x - at.x) <= 4 && Math.abs(marker.point.y - at.y) <= 4) return { label: data.words.stop(marker) };
  }
  return null;
}
