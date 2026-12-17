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
 * The camera of a map view: zoom steps, fitting, zooming about a point, panning and keeping a cell in sight. Pure
 * functions over the renderer's {@link Camera}, so they are tested without a browser.
 *
 * @packageDocumentation
 */

import type { Camera, WorldPoint, WorldRect } from "../../render/geometry.ts";

/** The size of a view in CSS pixels. */
export interface Size {
  /** The width. */
  readonly width: number;
  /** The height. */
  readonly height: number;
}

/** The smallest zoom: a 720-column map of 16-pixel tiles fits 360 pixels. */
export const MIN_ZOOM = 1 / 32;

/** The largest zoom. */
export const MAX_ZOOM = 16;

/** The zoom steps the keys and buttons walk, as Tiled's do. */
export const ZOOM_STEPS: readonly number[] = [1 / 32, 1 / 16, 1 / 8, 1 / 6, 1 / 4, 1 / 3, 1 / 2, 2 / 3, 3 / 4, 1, 1.5, 2, 3, 4, 6, 8, 12, 16];

/**
 * Keeps a zoom between {@link MIN_ZOOM} and {@link MAX_ZOOM}.
 *
 * @param zoom - the zoom
 * @returns the zoom within the bounds
 */
export function clampZoom(zoom: number): number {
  return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, Number.isFinite(zoom) ? zoom : 1));
}

/**
 * Returns the next zoom step in a direction.
 *
 * @param zoom - the current zoom
 * @param direction - 1 to zoom in, -1 to zoom out
 * @returns the next step; the last step when there is none further
 */
export function stepZoom(zoom: number, direction: 1 | -1): number {
  if (direction > 0) {
    return ZOOM_STEPS.find((step) => step > zoom * 1.001) ?? MAX_ZOOM;
  }
  return [...ZOOM_STEPS].reverse().find((step) => step < zoom * 0.999) ?? MIN_ZOOM;
}

/**
 * Returns the camera that keeps the world point under a screen point while the zoom changes.
 *
 * @param camera - the camera
 * @param zoom - the new zoom, clamped
 * @param at - the screen point that stays put
 * @returns the camera
 */
export function zoomAbout(camera: Camera, zoom: number, at: { readonly x: number; readonly y: number }): Camera {
  const next = clampZoom(zoom);
  const worldX = camera.x + at.x / camera.zoom;
  const worldY = camera.y + at.y / camera.zoom;
  return { x: worldX - at.x / next, y: worldY - at.y / next, zoom: next };
}

/** What a wheel event asks of a layout: a move by screen pixels, or a zoom by a wheel delta about the pointer. */
export type WheelStep = { readonly kind: "pan"; readonly dx: number; readonly dy: number } | { readonly kind: "zoom"; readonly delta: number };

/**
 * Reads a wheel event the way every layout of the module does, the map and the world alike: the wheel zooms about the
 * pointer, a pinch on a touchpad (which arrives with Ctrl) zooms faster, and a swipe with a sideways part moves the
 * layout. A layout fills its view, so there is nothing under it to scroll.
 *
 * @param event - the event's deltas, their unit and whether Ctrl is held
 * @param pageHeight - the height a page of the wheel moves, in pixels
 * @returns the step to take
 */
export function wheelStep(
  event: { readonly deltaX: number; readonly deltaY: number; readonly deltaMode: number; readonly ctrlKey: boolean },
  pageHeight: number,
): WheelStep {
  const scale = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? pageHeight : 1;
  if (!event.ctrlKey && event.deltaX !== 0) {
    return { kind: "pan", dx: -event.deltaX * scale, dy: -event.deltaY * scale };
  }
  return { kind: "zoom", delta: event.deltaY * scale * (event.ctrlKey ? 4 : 1) };
}

/**
 * Returns the zoom after a wheel turn: smooth for touchpads, about one step for a mouse notch.
 *
 * @param zoom - the current zoom
 * @param deltaY - the wheel's vertical delta in pixels; negative zooms in
 * @returns the zoom, clamped
 */
export function wheelZoom(zoom: number, deltaY: number): number {
  const bounded = Math.max(-200, Math.min(200, deltaY));
  return clampZoom(zoom * Math.exp(-bounded * 0.0025));
}

/**
 * Returns the camera that shows a rectangle whole and centered.
 *
 * @param rect - the rectangle in world pixels
 * @param view - the view's size
 * @param padding - the room kept free at each edge, in CSS pixels
 * @returns the camera
 */
export function fitCamera(rect: WorldRect, view: Size, padding = 24): Camera {
  const width = Math.max(1, view.width - padding * 2);
  const height = Math.max(1, view.height - padding * 2);
  const zoom = clampZoom(Math.min(width / Math.max(1, rect.width), height / Math.max(1, rect.height)));
  return centerCamera({ x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 }, zoom, view);
}

/**
 * Returns the camera that puts a world point in the middle of the view.
 *
 * @param point - the world point
 * @param zoom - the zoom
 * @param view - the view's size
 * @returns the camera
 */
export function centerCamera(point: WorldPoint, zoom: number, view: Size): Camera {
  const next = clampZoom(zoom);
  return { x: point.x - view.width / 2 / next, y: point.y - view.height / 2 / next, zoom: next };
}

/**
 * Returns the middle that keeps a picture inside the map: moved as little as needed, or the map's own middle along a
 * side on which the map is smaller than the picture.
 *
 * @param center - the middle asked for
 * @param picture - the picture's size in world pixels
 * @param bounds - the map's rectangle, or `null` for an infinite map, which has no edge
 * @returns the middle
 */
export function centerInside(center: WorldPoint, picture: Size, bounds: WorldRect | null): WorldPoint {
  if (bounds === null) {
    return center;
  }
  const along = (at: number, length: number, start: number, whole: number): number =>
    whole <= length ? start + whole / 2 : Math.min(start + whole - length / 2, Math.max(start + length / 2, at));
  return { x: along(center.x, picture.width, bounds.x, bounds.width), y: along(center.y, picture.height, bounds.y, bounds.height) };
}

/**
 * Returns a camera on the way from one to another: the middle moves straight, the zoom in equal ratios.
 *
 * @param from - the camera at the start
 * @param to - the camera at the end
 * @param along - how far it has come, from 0 to 1
 * @param view - the view's size
 * @returns the camera
 */
export function betweenCameras(from: Camera, to: Camera, along: number, view: Size): Camera {
  if (along >= 1) {
    return to;
  }
  const a = { x: from.x + view.width / 2 / from.zoom, y: from.y + view.height / 2 / from.zoom };
  const b = { x: to.x + view.width / 2 / to.zoom, y: to.y + view.height / 2 / to.zoom };
  return centerCamera({ x: a.x + (b.x - a.x) * along, y: a.y + (b.y - a.y) * along }, from.zoom * (to.zoom / from.zoom) ** along, view);
}

/**
 * Returns the world rectangle a camera shows.
 *
 * @param camera - the camera
 * @param view - the view's size
 * @returns the rectangle
 */
export function viewRect(camera: Camera, view: Size): WorldRect {
  return { x: camera.x, y: camera.y, width: view.width / camera.zoom, height: view.height / camera.zoom };
}

/**
 * Returns the camera moved by a distance on screen.
 *
 * @param camera - the camera
 * @param dx - the distance across in CSS pixels; positive moves the map right
 * @param dy - the distance down
 * @returns the camera
 */
export function panBy(camera: Camera, dx: number, dy: number): Camera {
  return { x: camera.x - dx / camera.zoom, y: camera.y - dy / camera.zoom, zoom: camera.zoom };
}

/**
 * Keeps part of the map in the view, so a pan or a zoom never loses it entirely.
 *
 * @param camera - the camera
 * @param bounds - the map's rectangle, or `null` for an infinite map, which is never held
 * @param view - the view's size
 * @param keep - how much of the view the map keeps at least, in CSS pixels per side
 * @returns the camera
 */
export function holdMap(camera: Camera, bounds: WorldRect | null, view: Size, keep = 64): Camera {
  if (bounds === null) {
    return camera;
  }
  const keepX = Math.min(keep, view.width / 2) / camera.zoom;
  const keepY = Math.min(keep, view.height / 2) / camera.zoom;
  const minX = bounds.x - view.width / camera.zoom + keepX;
  const maxX = bounds.x + bounds.width - keepX;
  const minY = bounds.y - view.height / camera.zoom + keepY;
  const maxY = bounds.y + bounds.height - keepY;
  return { x: Math.min(maxX, Math.max(minX, camera.x)), y: Math.min(maxY, Math.max(minY, camera.y)), zoom: camera.zoom };
}

/**
 * Moves the camera as little as needed to show a rectangle with a margin, so the keyboard cursor is never hidden.
 *
 * @param camera - the camera
 * @param rect - the rectangle in world pixels
 * @param view - the view's size
 * @param margin - the room around the rectangle, in CSS pixels
 * @returns the camera, the same object when nothing had to move
 */
export function keepInView(camera: Camera, rect: WorldRect, view: Size, margin = 48): Camera {
  const m = margin / camera.zoom;
  const width = view.width / camera.zoom;
  const height = view.height / camera.zoom;
  let x = camera.x;
  let y = camera.y;
  if (rect.width + 2 * m > width) {
    x = rect.x + rect.width / 2 - width / 2;
  } else if (rect.x - m < x) {
    x = rect.x - m;
  } else if (rect.x + rect.width + m > x + width) {
    x = rect.x + rect.width + m - width;
  }
  if (rect.height + 2 * m > height) {
    y = rect.y + rect.height / 2 - height / 2;
  } else if (rect.y - m < y) {
    y = rect.y - m;
  } else if (rect.y + rect.height + m > y + height) {
    y = rect.y + rect.height + m - height;
  }
  return x === camera.x && y === camera.y ? camera : { x, y, zoom: camera.zoom };
}

/**
 * Says a zoom as a percentage people read, rounded to whole percents above 10 % and to one decimal below.
 *
 * @param zoom - the zoom
 * @returns the number of percent
 */
export function zoomPercent(zoom: number): number {
  const percent = zoom * 100;
  return percent >= 10 ? Math.round(percent) : Math.round(percent * 10) / 10;
}
