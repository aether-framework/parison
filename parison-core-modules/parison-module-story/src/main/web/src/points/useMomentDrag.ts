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
 * Dragging a moment of the list to another place with the mouse, a pen or a finger.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef, useState } from "react";
import type { PointerEvent as ReactPointerEvent, RefObject } from "react";

/** How far the pointer moves before a press becomes a drag, in pixels. */
const THRESHOLD = 4;

/** How near to the edge of the list it begins to scroll, in pixels. */
const EDGE = 48;

/** How fast it scrolls at the very edge, in pixels a frame. */
const SPEED = 14;

/** A moment that is being dragged. */
export interface Drag {
  /** Its document id. */
  readonly id: string;
  /** The gap it would fall into: the index of the row below it, or the number of rows for the end. */
  readonly gap: number;
}

/** The properties of the drag. */
export interface DragOptions {
  /** The element that scrolls; its rows carry the document id in `data-moment`. */
  readonly scroller: RefObject<HTMLElement | null>;
  /** Puts a moment into a gap. */
  readonly onDrop: (id: string, gap: number) => void;
}

/** What a list needs to drag its rows. */
export interface DragState {
  /** The moment in the air, or `null`. */
  readonly drag: Drag | null;
  /** Starts with the press on the grip of a moment. */
  readonly start: (event: ReactPointerEvent<HTMLElement>, id: string) => void;
}

/**
 * Finds the gap below a height.
 *
 * @param scroller - the element with the rows
 * @param y - the height in the window
 * @returns the gap
 */
function gapAt(scroller: HTMLElement, y: number): number {
  const rows = [...scroller.querySelectorAll<HTMLElement>("[data-moment]")];
  const below = rows.findIndex((row) => {
    const { top, height } = row.getBoundingClientRect();
    return y < top + height / 2;
  });
  return below === -1 ? rows.length : below;
}

/**
 * Follows a press on a grip until the person lets go. Escape, and a pointer the system takes away, leave the moment
 * where it was.
 *
 * @param options - the list
 * @returns the drag
 */
export function useMomentDrag({ scroller, onDrop }: DragOptions): DragState {
  const [drag, setDrag] = useState<Drag | null>(null);
  const stop = useRef<(() => void) | null>(null);
  const drop = useRef(onDrop);
  useEffect(() => {
    drop.current = onDrop;
  });
  useEffect(() => () => stop.current?.(), []);

  const start = useCallback((event: ReactPointerEvent<HTMLElement>, id: string): void => {
    if (event.button !== 0 || !event.isPrimary) return;
    stop.current?.();
    const { pointerId, clientY: from } = event;
    let y = from;
    let gap: number | null = null;
    let frame = 0;
    /** Shows where the moment would fall. */
    const follow = (): void => {
      const list = scroller.current;
      if (list === null) return;
      const next = gapAt(list, y);
      if (next === gap) return;
      gap = next;
      setDrag({ id, gap });
    };
    /** Scrolls while the pointer is near an edge. */
    const scroll = (): void => {
      const list = scroller.current;
      if (list !== null && gap !== null) {
        const { top, bottom } = list.getBoundingClientRect();
        const pull = y < top + EDGE ? (y - top - EDGE) / EDGE : y > bottom - EDGE ? (y - bottom + EDGE) / EDGE : 0;
        if (pull !== 0) {
          list.scrollTop += Math.max(-1, Math.min(1, pull)) * SPEED;
          follow();
        }
      }
      frame = requestAnimationFrame(scroll);
    };
    /** Ends the drag. */
    const end = (): void => {
      cancelAnimationFrame(frame);
      window.removeEventListener("pointermove", onMove);
      window.removeEventListener("pointerup", onUp);
      window.removeEventListener("pointercancel", onCancel);
      window.removeEventListener("keydown", onKey, true);
      stop.current = null;
      setDrag(null);
    };
    const onMove = (moved: PointerEvent): void => {
      if (moved.pointerId !== pointerId) return;
      y = moved.clientY;
      if (gap === null && Math.abs(y - from) < THRESHOLD) return;
      if (gap === null) frame = requestAnimationFrame(scroll);
      follow();
    };
    const onUp = (up: PointerEvent): void => {
      if (up.pointerId !== pointerId) return;
      const target = gap;
      end();
      if (target !== null) drop.current(id, target);
    };
    const onCancel = (cancelled: PointerEvent): void => {
      if (cancelled.pointerId === pointerId) end();
    };
    const onKey = (key: KeyboardEvent): void => {
      if (key.key !== "Escape" || gap === null) return;
      key.preventDefault();
      key.stopPropagation();
      end();
    };
    window.addEventListener("pointermove", onMove);
    window.addEventListener("pointerup", onUp);
    window.addEventListener("pointercancel", onCancel);
    window.addEventListener("keydown", onKey, true);
    stop.current = end;
  }, [scroller]);

  return { drag, start };
}
