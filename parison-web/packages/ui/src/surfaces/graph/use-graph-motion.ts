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
 * Moves a graph in its view: dragging with any button, the wheel, two fingers, buttons and keys.
 *
 * @remarks
 * A move writes the style of the moved elements once per frame and never renders React, so a graph of hundreds of nodes
 * follows the pointer.
 *
 * @packageDocumentation
 */

import type { GraphLayout, GraphPoint } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef } from "react";
import type { RefObject } from "react";

import { followNode, holdPicture, reveal, startPicture, wheel } from "./camera.ts";
import type { GraphCamera, GraphSize } from "./camera.ts";

/** How far a pointer moves before a press becomes a drag, in pixels. */
const DRAG_FROM = 4;

/** How long the picture takes to a place somebody asked for, in milliseconds. */
const GLIDE_MS = 180;

/** The hold on a moving graph. */
export interface GraphMotion {
  /** The element the graph is seen through. */
  readonly view: RefObject<HTMLDivElement | null>;
  /** The element that holds the picture and is moved. */
  readonly world: RefObject<HTMLDivElement | null>;
  /** Moves the picture, gliding unless the person asked for less motion. */
  readonly move: (change: (camera: GraphCamera, view: GraphSize) => GraphCamera) => void;
  /** Shows a node, moving as little as needed. */
  readonly show: (id: string) => void;
}

/**
 * Returns the node nearest to the middle of the view, which stays in place when the layout changes.
 *
 * @param layout - the layout
 * @param camera - the camera
 * @param view - the size of the view
 * @param also - the layout that has to have the node too
 * @returns the id of the node; `null` without one
 */
function nearest(layout: GraphLayout, camera: GraphCamera, view: GraphSize, also: GraphLayout): string | null {
  let best: { readonly id: string; readonly far: number } | null = null;
  for (const [id, box] of layout.nodes) {
    if (!also.nodes.has(id)) continue;
    const far = Math.hypot((box.x + box.width / 2) * camera.zoom + camera.x - view.width / 2, (box.y + box.height / 2) * camera.zoom + camera.y - view.height / 2);
    if (best === null || far < best.far) best = { id, far };
  }
  return best?.id ?? null;
}

/** How long a view rests after the person moved it before it is reported, in milliseconds. */
const REMEMBER_MS = 400;

/** What a graph remembers of how the person looked at it. */
export interface GraphMemory {
  /** Where the person left it; the picture opens there instead of at its beginning. */
  readonly camera?: GraphCamera | null;
  /** Told where the person left it, once they stop moving it and when the graph goes away; never for a move the graph made itself. */
  readonly onCamera?: (camera: GraphCamera) => void;
}

/**
 * Moves a graph in its view.
 *
 * @param layout - the graph with its places
 * @param draw - writes what does not move with the picture, such as the names of rows; called at most once per frame
 * @param memory - where the person left it before, and where they leave it now
 * @returns the hold on it
 */
export function useGraphMotion(layout: GraphLayout, draw: (camera: GraphCamera, view: GraphSize) => void, memory: GraphMemory = {}): GraphMotion {
  const kept = useRef(memory);
  const moved = useRef(false);
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  useEffect(() => {
    kept.current = memory;
  });
  const view = useRef<HTMLDivElement>(null);
  const world = useRef<HTMLDivElement>(null);
  const camera = useRef<GraphCamera | null>(null);
  const shown = useRef(layout);
  const frame = useRef(0);
  const latest = useRef(draw);

  const size = useCallback((): GraphSize => ({ width: view.current?.clientWidth ?? 0, height: view.current?.clientHeight ?? 0 }), []);
  const paint = useCallback((glide: boolean): void => {
    cancelAnimationFrame(frame.current);
    frame.current = requestAnimationFrame(() => {
      const [element, now] = [world.current, camera.current];
      if (element === null || now === null) return;
      view.current?.style.setProperty("--graph-glide", glide ? `${GLIDE_MS}ms` : "0ms");
      element.style.transform = `translate(${now.x}px, ${now.y}px) scale(${now.zoom})`;
      latest.current(now, size());
    });
  }, [size]);
  /** Tells where the person left the picture. */
  const report = useCallback((): void => {
    clearTimeout(timer.current);
    if (moved.current && camera.current !== null) kept.current.onCamera?.(camera.current);
    moved.current = false;
  }, []);
  const set = useCallback((next: GraphCamera, glide: boolean, person = true): void => {
    camera.current = holdPicture(next, shown.current, size());
    paint(glide);
    if (!person) return;
    moved.current = true;
    clearTimeout(timer.current);
    timer.current = setTimeout(report, REMEMBER_MS);
  }, [paint, size, report]);
  const move = useCallback<GraphMotion["move"]>((change) => {
    if (camera.current !== null) set(change(camera.current, size()), true);
  }, [set, size]);
  const show = useCallback((id: string): void => {
    const box = shown.current.nodes.get(id);
    if (box !== undefined) move((now, room) => reveal(now, box, room));
  }, [move]);

  useLayoutEffect(() => {
    latest.current = draw;
    const before = shown.current;
    shown.current = layout;
    const now = camera.current;
    if (now === null) return;
    // The node in the middle stays where it is, whatever was added around it.
    const id = before === layout ? null : nearest(before, now, size(), layout);
    const [was, is] = [before.nodes.get(id ?? ""), layout.nodes.get(id ?? "")];
    set(was === undefined || is === undefined ? now : followNode(now, was, is), false, false);
  }, [layout, draw, set, size]);

  useEffect(() => {
    const element = view.current;
    if (element === null) return undefined;
    /** Shows the beginning once the view has a size, and keeps the picture in it afterwards. */
    const measure = (): void => {
      const room = size();
      if (room.width === 0) return;
      const first = shown.current.nodes.values().next().value ?? null;
      set(camera.current ?? kept.current.camera ?? startPicture(shown.current, first, room), false, false);
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => {
      observer.disconnect();
      cancelAnimationFrame(frame.current);
      report();
    };
  }, [set, size, report]);

  useEffect(() => {
    const element = view.current;
    if (element === null) return undefined;
    const pointers = new Map<number, GraphPoint>();
    let start: GraphPoint | null = null;
    let dragged = false;
    /**
     * Returns where an event is in the view.
     *
     * @param event - the event
     * @returns the point
     */
    const at = (event: MouseEvent): GraphPoint => {
      const box = element.getBoundingClientRect();
      return { x: event.clientX - box.left, y: event.clientY - box.top };
    };
    const onDown = (event: PointerEvent): void => {
      if (pointers.size === 0) [start, dragged] = [at(event), false];
      pointers.set(event.pointerId, at(event));
      // The middle button would start the browser's own scrolling.
      if (event.button === 1) event.preventDefault();
    };
    const onUp = (event: PointerEvent): void => {
      pointers.delete(event.pointerId);
      if (pointers.size === 0) delete element.dataset.dragging;
    };
    const onMove = (event: PointerEvent): void => {
      const before = pointers.get(event.pointerId);
      const now = camera.current;
      if (before === undefined || start === null || now === null) return;
      // The button was let go outside the view, where nobody told it.
      if (event.pointerType === "mouse" && event.buttons === 0) {
        onUp(event);
        return;
      }
      const point = at(event);
      if (!dragged && pointers.size === 1 && Math.hypot(point.x - start.x, point.y - start.y) < DRAG_FROM) return;
      if (!dragged) {
        dragged = true;
        element.dataset.dragging = "";
        for (const id of pointers.keys()) if (element.hasPointerCapture?.(id) === false) element.setPointerCapture(id);
      }
      const other = [...pointers].find(([id]) => id !== event.pointerId)?.[1];
      pointers.set(event.pointerId, point);
      if (other === undefined) {
        set({ ...now, x: now.x + point.x - before.x, y: now.y + point.y - before.y }, false);
        return;
      }
      const ratio = Math.hypot(point.x - other.x, point.y - other.y) / Math.max(1, Math.hypot(before.x - other.x, before.y - other.y));
      const middle = { x: (point.x + other.x) / 2, y: (point.y + other.y) / 2 };
      const zoomed = wheel(now, { deltaX: 0, deltaY: -Math.log(ratio) / 0.0025, deltaMode: 0, ctrlKey: false, shiftKey: false }, middle, 0);
      set({ ...zoomed, x: zoomed.x + (point.x - before.x) / 2, y: zoomed.y + (point.y - before.y) / 2 }, false);
    };
    /**
     * Keeps a press that became a drag from opening the node under it.
     *
     * @param event - the click
     */
    const onClick = (event: MouseEvent): void => {
      if (!dragged || event.detail === 0) return;
      event.preventDefault();
      event.stopPropagation();
    };
    const onWheel = (event: WheelEvent): void => {
      event.preventDefault();
      if (camera.current !== null) set(wheel(camera.current, event, at(event), element.clientHeight), false);
    };
    /**
     * Leaves the right button to moving the picture.
     *
     * @param event - the event
     */
    const onMenu = (event: MouseEvent): void => {
      event.preventDefault();
    };
    element.addEventListener("pointerdown", onDown);
    element.addEventListener("pointermove", onMove);
    element.addEventListener("pointerup", onUp);
    element.addEventListener("pointercancel", onUp);
    element.addEventListener("click", onClick, true);
    element.addEventListener("wheel", onWheel, { passive: false });
    element.addEventListener("contextmenu", onMenu);
    return () => {
      element.removeEventListener("pointerdown", onDown);
      element.removeEventListener("pointermove", onMove);
      element.removeEventListener("pointerup", onUp);
      element.removeEventListener("pointercancel", onUp);
      element.removeEventListener("click", onClick, true);
      element.removeEventListener("wheel", onWheel);
      element.removeEventListener("contextmenu", onMenu);
    };
  }, [set]);

  return useMemo(() => ({ view, world, move, show }), [move, show]);
}
