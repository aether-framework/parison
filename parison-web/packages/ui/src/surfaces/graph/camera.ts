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
 * The camera of a graph: where the picture lies in its view and how large it is. Pure functions, so they are tested
 * without a browser.
 *
 * @packageDocumentation
 */

import type { GraphBox, GraphPoint } from "@parison/module-sdk";

/** Where a picture lies: a point of it is drawn at `point * zoom + (x, y)`. */
export interface GraphCamera extends GraphPoint {
  /** How large it is; 1 is its own size. */
  readonly zoom: number;
}

/** The size of something in pixels. */
export interface GraphSize {
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** The zooms the buttons and keys walk. */
const STEPS = [0.2, 0.25, 0.33, 0.5, 0.67, 0.8, 1, 1.25, 1.5, 2] as const;

/** The smallest zoom. */
const MIN_ZOOM = 0.2;

/** How much of the picture stays in the view at least, however far somebody moves it. */
const KEEP = 72;

/** The smallest zoom a picture opens at: a title of two lines still reads. */
export const READABLE_ZOOM = 0.8;

/** The clear room between the name of a row and its first node, in pixels at every zoom. */
export const NAME_GAP = 8;

/** The room kept free around the picture where it begins. */
export const MARGIN = 16;

/**
 * Keeps a zoom within what a graph offers.
 *
 * @param zoom - the zoom
 * @returns the zoom within the bounds
 */
export function clampZoom(zoom: number): number {
  return Math.min(2, Math.max(MIN_ZOOM, Number.isFinite(zoom) ? zoom : 1));
}

/**
 * Returns the next zoom in a direction.
 *
 * @param zoom - the zoom now
 * @param direction - 1 for larger, -1 for smaller
 * @returns the next zoom, the last one when there is none further
 */
export function stepZoom(zoom: number, direction: 1 | -1): number {
  return (direction > 0 ? STEPS.find((step) => step > zoom * 1.01) : STEPS.findLast((step) => step < zoom * 0.99)) ?? clampZoom(zoom);
}

/**
 * Changes the zoom and keeps what lies at a point of the view there.
 *
 * @param camera - the camera
 * @param zoom - the new zoom
 * @param at - the point of the view
 * @returns the camera
 */
export function zoomAbout(camera: GraphCamera, zoom: number, at: GraphPoint): GraphCamera {
  const next = clampZoom(zoom);
  const ratio = next / camera.zoom;
  return { x: at.x - (at.x - camera.x) * ratio, y: at.y - (at.y - camera.y) * ratio, zoom: next };
}

/**
 * Answers the wheel as everywhere in Parison: it zooms about the pointer, a pinch on a touchpad zooms faster, and a
 * swipe with a sideways part moves the picture.
 *
 * @param camera - the camera
 * @param event - what the wheel did; `shiftKey` turns the wheel into a sideways move
 * @param at - where the pointer is in the view
 * @param page - the height of the view, for a wheel that counts in pages
 * @returns the camera
 */
export function wheel(camera: GraphCamera, event: Pick<WheelEvent, "deltaX" | "deltaY" | "deltaMode" | "ctrlKey" | "shiftKey">, at: GraphPoint, page: number): GraphCamera {
  const scale = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? page : 1;
  const sideways = event.shiftKey && event.deltaX === 0;
  const [dx, dy] = sideways ? [event.deltaY, 0] : [event.deltaX, event.deltaY];
  if (!event.ctrlKey && dx !== 0) return { ...camera, x: camera.x - dx * scale, y: camera.y - dy * scale };
  const turn = Math.max(-200, Math.min(200, dy * scale * (event.ctrlKey ? 4 : 1)));
  return zoomAbout(camera, camera.zoom * Math.exp(-turn * 0.0025), at);
}

/**
 * Keeps a part of the picture in the view, so that nobody loses it.
 *
 * @param camera - the camera
 * @param picture - the size of the picture at zoom 1
 * @param view - the size of the view
 * @returns the camera
 */
export function holdPicture(camera: GraphCamera, picture: GraphSize, view: GraphSize): GraphCamera {
  /**
   * Holds one axis.
   *
   * @param at - where the picture begins
   * @param size - how long it is at zoom 1
   * @param room - how long the view is
   * @returns where it begins now
   */
  const hold = (at: number, size: number, room: number): number => {
    const keep = Math.min(KEEP, (size * camera.zoom) / 2, room / 2);
    return Math.min(room - keep, Math.max(keep - size * camera.zoom, at));
  };
  return { x: hold(camera.x, picture.width, view.width), y: hold(camera.y, picture.height, view.height), zoom: camera.zoom };
}

/**
 * Keeps a node where it is in the view after the picture around it changed. It opens no more empty room before the
 * beginning of the picture than there was.
 *
 * @param camera - the camera
 * @param was - where the node was in the picture
 * @param is - where it is now
 * @returns the camera
 */
export function followNode(camera: GraphCamera, was: GraphPoint, is: GraphPoint): GraphCamera {
  /**
   * Follows on one axis.
   *
   * @param at - where the picture begins
   * @param by - how far the node moved back in the picture
   * @returns where the picture begins now
   */
  const follow = (at: number, by: number): number => Math.min(Math.max(MARGIN, at), at + by * camera.zoom);
  return { x: follow(camera.x, was.x - is.x), y: follow(camera.y, was.y - is.y), zoom: camera.zoom };
}

/**
 * Shows the whole picture in the middle of the view, never larger than it is.
 *
 * @remarks
 * A picture too wide to be seen whole even at the smallest zoom would be an unreadable strip. It is shown at the zoom
 * that fits its height instead, never larger than its own size, and the middle of the view keeps the place it had in
 * the picture, so a person who fits the picture does not lose where they were reading.
 *
 * @param picture - the size of the picture
 * @param view - the size of the view
 * @param camera - the camera now; without it the picture begins at its left edge
 * @returns the camera
 */
export function fitPicture(picture: GraphSize, view: GraphSize, camera?: GraphCamera): GraphCamera {
  const wide = (view.width - MARGIN * 2) / Math.max(1, picture.width);
  if (wide < MIN_ZOOM) {
    const zoom = clampZoom(Math.min(1, (view.height - MARGIN * 2) / Math.max(1, picture.height)));
    const middle = camera === undefined ? (view.width / 2 - MARGIN) / zoom : (view.width / 2 - camera.x) / camera.zoom;
    return { x: view.width / 2 - middle * zoom, y: Math.max(MARGIN, (view.height - picture.height * zoom) / 2), zoom };
  }
  const zoom = clampZoom(Math.min(1, wide, (view.height - MARGIN * 2) / Math.max(1, picture.height)));
  return { x: Math.max(MARGIN, (view.width - picture.width * zoom) / 2), y: Math.max(MARGIN, (view.height - picture.height * zoom) / 2), zoom };
}

/**
 * Counts how many of some rectangles lie at least partly in the view.
 *
 * @param boxes - the rectangles of the picture
 * @param camera - the camera
 * @param view - the size of the view
 * @returns how many are in sight
 */
export function countInView(boxes: Iterable<GraphBox>, camera: GraphCamera, view: GraphSize): number {
  let count = 0;
  for (const box of boxes) {
    const [left, top] = [box.x * camera.zoom + camera.x, box.y * camera.zoom + camera.y];
    if (left < view.width && left + box.width * camera.zoom > 0 && top < view.height && top + box.height * camera.zoom > 0) count++;
  }
  return count;
}

/**
 * Shows the beginning of the picture: as large as fits its width, but never smaller than {@link READABLE_ZOOM}, so
 * titles stay readable. A picture that fits the whole view, height too, at a readable zoom is shown whole. A picture
 * longer than that begins at its beginning and is cut off at the edge, which says that it goes on.
 *
 * @param picture - the size of the picture
 * @param first - the rectangle of the first node; `null` for none
 * @param view - the size of the view
 * @returns the camera
 */
export function startPicture(picture: GraphSize, first: GraphBox | null, view: GraphSize): GraphCamera {
  const wide = Math.min(1, (view.width - MARGIN * 2) / Math.max(1, picture.width));
  const whole = Math.min(wide, (view.height - MARGIN * 2) / Math.max(1, picture.height));
  const zoom = clampZoom(whole >= READABLE_ZOOM ? whole : Math.max(READABLE_ZOOM, wide));
  /**
   * Begins one axis.
   *
   * @param size - how long the picture is
   * @param room - how long the view is
   * @param middle - the middle of the first node
   * @returns where the picture begins
   */
  const begin = (size: number, room: number, middle: number): number =>
    size * zoom + MARGIN * 2 <= room ? Math.max(MARGIN, (room - size * zoom) / 2) : Math.min(MARGIN, Math.max(room - size * zoom - MARGIN, room / 2 - middle * zoom));
  return { x: begin(picture.width, view.width, (first?.x ?? 0) + (first?.width ?? 0) / 2), y: first === null || (first.y + first.height) * zoom + MARGIN * 2 <= view.height ? MARGIN : view.height / 2 - first.y * zoom, zoom };
}

/**
 * Says where the name of a row stands: right above its first node with {@link NAME_GAP} clear, never on a node.
 *
 * @param cards - where the nodes of the row begin in the view
 * @param height - how high the name is
 * @param floor - the least the name may stand at, below whatever is pinned above the picture
 * @returns where the name begins; `null` where there is no clear room, such as in a picture shrunk very small
 */
export function laneNameTop(cards: number, height: number, floor: number): number | null {
  const top = cards - height - NAME_GAP;
  return top >= floor ? top : null;
}

/**
 * Moves the picture as little as needed to show a rectangle of it, with room around it.
 *
 * @param camera - the camera
 * @param box - the rectangle
 * @param view - the size of the view
 * @param margin - the room around it
 * @returns the camera, the same object if nothing had to move
 */
export function reveal(camera: GraphCamera, box: GraphBox, view: GraphSize, margin = 44): GraphCamera {
  /**
   * Moves one axis.
   *
   * @param from - where the picture begins
   * @param start - where the rectangle begins in the picture
   * @param size - how long the rectangle is
   * @param room - how long the view is
   * @returns where the picture begins now
   */
  const move = (from: number, start: number, size: number, room: number): number => {
    const free = Math.max(0, Math.min(margin, (room - size * camera.zoom) / 2));
    const at = start * camera.zoom + from;
    return from + Math.max(0, free - at) - Math.max(0, at + size * camera.zoom + free - room);
  };
  const [x, y] = [move(camera.x, box.x, box.width, view.width), move(camera.y, box.y, box.height, view.height)];
  return x === camera.x && y === camera.y ? camera : { x, y, zoom: camera.zoom };
}

/** A key that moves from one node to another. */
export type MoveKey = "ArrowLeft" | "ArrowRight" | "ArrowUp" | "ArrowDown" | "Home" | "End";

/**
 * Finds the node a key moves to: the nearest one in its direction, or the first or last one in reading order.
 *
 * @param nodes - the nodes that can be reached, with their rectangles, in reading order
 * @param from - the id of the node the person is on
 * @param key - the key
 * @returns the id of the node; `null` if there is none that way
 */
export function nextNode(nodes: ReadonlyMap<string, GraphBox>, from: string, key: MoveKey): string | null {
  const ids = [...nodes.keys()];
  if (key === "Home") return ids[0] ?? null;
  if (key === "End") return ids.at(-1) ?? null;
  const own = nodes.get(from);
  if (own === undefined) return ids[0] ?? null;
  const sideways = key === "ArrowLeft" || key === "ArrowRight";
  const forward = key === "ArrowRight" || key === "ArrowDown" ? 1 : -1;
  let best: { readonly id: string; readonly cost: number } | null = null;
  for (const [id, box] of nodes) {
    const dx = box.x + box.width / 2 - own.x - own.width / 2;
    const dy = box.y + box.height / 2 - own.y - own.height / 2;
    const [ahead, aside] = sideways ? [dx * forward, Math.abs(dy)] : [dy * forward, Math.abs(dx)];
    // Something aside counts more than something ahead, so the keys follow a row before they leave it.
    const cost = ahead + aside * 3;
    if (id !== from && ahead > 1 && (best === null || cost < best.cost)) best = { id, cost };
  }
  return best?.id ?? null;
}
