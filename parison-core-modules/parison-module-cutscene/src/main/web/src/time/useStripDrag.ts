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
 * Dragging in the strip: a block onto the left half of another starts it together with that one, onto the right half
 * after it, with Ctrl it shifts its delay; the edge of a block stretches it. The drag says what it would do while it
 * goes, Escape lets go without a change, and letting go makes one change.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { PointerEvent as ReactPointerEvent } from "react";

import { stepOf } from "../edit/place.ts";
import { startOf } from "../edit/start.ts";
import type { SceneContent } from "../scene/document.ts";
import type { Timeline } from "../timeline/timeline.ts";
import { MOST_MILLIS } from "./gestures.ts";
import type { Gesture } from "./gestures.ts";
import type { StripBlock } from "./layout.ts";

/** How far the pointer goes before a press becomes a drag, in pixels. */
const SLACK = 4;

/** What {@link useStripDrag} needs. */
export interface StripDragOptions {
  /** Pixels per second. */
  readonly zoom: number;
  /** Whether the person may change the scene; without, nothing can be dragged. */
  readonly canEdit: boolean;
  /** Does a gesture as one change. */
  readonly commit: (gesture: Gesture) => void;
  /** Says what a gesture does, in the person's words. */
  readonly labelOf: (gesture: Gesture) => string;
  /** The scene. */
  readonly scene: SceneContent;
  /** The timeline the blocks are drawn from. */
  readonly timeline: Timeline | null;
}

/** A drag in the strip, as {@link useStripDrag} gives it. */
export interface StripDrag {
  /** Whether a drag is under way. */
  readonly active: boolean;
  /** The step whose block is being moved, `null` when none is. */
  readonly moving: string | null;
  /** What letting go would do and where the pointer is, `null` when it would do nothing. */
  readonly label: { readonly words: string; readonly x: number; readonly y: number } | null;
  /** Begins a press on a block or on its edge. */
  readonly start: (event: ReactPointerEvent, block: StripBlock, mode: "move" | "edge") => void;
}

/** A press that may become a drag. */
interface Press {
  readonly block: StripBlock;
  readonly mode: "move" | "edge";
  readonly x: number;
  readonly from: number;
}

/**
 * Follows the pointer from a press on a block until it lets go, and turns the drag into one gesture.
 *
 * @param options - the zoom, the scene and what to do with a gesture
 * @returns the drag
 */
export function useStripDrag(options: StripDragOptions): StripDrag {
  const [press, setPress] = useState<Press | null>(null);
  const [active, setActive] = useState(false);
  const [gesture, setGesture] = useState<{ readonly gesture: Gesture; readonly x: number; readonly y: number } | null>(null);
  const latest = useRef(options);
  useLayoutEffect(() => {
    latest.current = options;
  });
  useEffect(() => {
    if (press === null) return undefined;
    let moved = false;
    let now: Gesture | null = null;
    const id = press.block.step;
    const end = (): void => {
      setPress(null);
      setActive(false);
      setGesture(null);
    };
    const onMove = (event: PointerEvent): void => {
      const dx = event.clientX - press.x;
      if (!moved && Math.abs(dx) < SLACK) return;
      moved = true;
      setActive(true);
      const scale = latest.current.zoom / 1_000;
      if (press.mode === "edge") now = { kind: "length", step: id, millis: clamp(Math.round((press.from + dx / scale) / 100) * 100, 0, MOST_MILLIS) };
      else if (event.ctrlKey) now = { kind: "delay", step: id, delay: clamp(Math.round((press.from + dx / scale) / 100) * 100, 0, MOST_MILLIS) };
      else {
        const cell = event.target instanceof Element ? event.target.closest<HTMLElement>("[data-cell]") : null;
        const target = cell?.dataset["cell"];
        const box = cell?.getBoundingClientRect();
        now = target === undefined || target === id || box === undefined ? null : event.clientX < box.left + box.width / 2 ? { kind: "with", step: id, target } : { kind: "after", step: id, target };
      }
      setGesture(now === null ? null : { gesture: now, x: event.clientX, y: event.clientY });
    };
    const onUp = (): void => {
      if (moved && now !== null) latest.current.commit(now);
      end();
    };
    const onKey = (event: KeyboardEvent): void => {
      if (event.key !== "Escape") return;
      event.preventDefault();
      event.stopPropagation();
      end();
    };
    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("pointercancel", end);
    window.addEventListener("keydown", onKey, true);
    return () => {
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("pointercancel", end);
      window.removeEventListener("keydown", onKey, true);
    };
  }, [press]);
  const start = (event: ReactPointerEvent, block: StripBlock, mode: "move" | "edge"): void => {
    const { canEdit, scene, timeline } = latest.current;
    if (!canEdit || event.button !== 0 || press !== null) return;
    const step = stepOf(scene.steps, block.step);
    const length = timeline?.steps[block.step]?.length;
    if (step === undefined || (mode === "edge" && length?.known !== true)) return;
    event.stopPropagation();
    const from = mode === "edge" && length?.known === true ? length.millis : (startOf(step)?.delay ?? 0);
    setPress({ block, mode, x: event.clientX, from });
  };
  return {
    active,
    moving: active && press?.mode === "move" ? press.block.step : null,
    label: gesture === null ? null : { words: options.labelOf(gesture.gesture), x: gesture.x, y: gesture.y },
    start,
  };
}

/**
 * Keeps a number between two bounds.
 *
 * @param value - the number
 * @param least - the lower bound
 * @param most - the upper bound
 * @returns the number within the bounds
 */
function clamp(value: number, least: number, most: number): number {
  return Math.min(most, Math.max(least, value));
}
