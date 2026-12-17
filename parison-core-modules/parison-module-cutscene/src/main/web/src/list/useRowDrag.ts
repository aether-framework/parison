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
 * Dragging rows by their grip: a line shows the slot, a label beside the pointer says what letting go does, Escape lets
 * go without a change, and letting go makes one change.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { PointerEvent as ReactPointerEvent, RefObject } from "react";

import type { Refusal, SceneEdit } from "../edit/edit.ts";
import type { SceneContent } from "../scene/document.ts";
import { dropAt, dropEdit } from "./drop.ts";
import type { Drop } from "./drop.ts";
import type { Row, StepRow } from "./rows.ts";

/** How far the pointer moves before a press on a grip becomes a drag, in pixels. */
const SLACK = 4;

/** What {@link useRowDrag} needs. */
export interface RowDragOptions {
  /** The list, whose rows the pointer is looked up in. */
  readonly root: RefObject<HTMLElement | null>;
  /** The rows of the list. */
  readonly rows: readonly Row[];
  /** The scene as it is now, to tell a drop that would be refused. */
  readonly scene: SceneContent;
  /** Returns the steps a press on a row's grip drags: the marked ones when the row is among them, else the row's own. */
  readonly dragged: (row: StepRow) => readonly string[];
  /** Says what letting go would do, or why it would do nothing. */
  readonly labelOf: (drop: Drop, refusal: Refusal | null) => string;
  /** Makes the change of a drop, which says why when it is refused. */
  readonly commit: (change: SceneEdit) => void;
}

/** The drag that goes on, as the list draws it. */
export interface RowDrag {
  /** What letting go would do and where the pointer is; `null` while nothing is dragged or the pointer is over no row. */
  readonly label: { readonly words: string; readonly x: number; readonly y: number } | null;
  /** Begins a press on the grip of a row. */
  readonly start: (event: ReactPointerEvent, row: StepRow) => void;
}

/** A press on a grip that may become a drag. */
interface Press {
  readonly ids: readonly string[];
  readonly y: number;
}

/**
 * Follows the pointer from a press on a grip until it lets go, and turns the drag into one change.
 *
 * @param options - the list, the scene and what to do with a drop
 * @returns the drag
 */
export function useRowDrag(options: RowDragOptions): RowDrag {
  const [press, setPress] = useState<Press | null>(null);
  const [label, setLabel] = useState<RowDrag["label"]>(null);
  const latest = useRef(options);
  useLayoutEffect(() => {
    latest.current = options;
  });
  useEffect(() => {
    if (press === null) return undefined;
    let moved = false;
    let drop: Drop | null = null;
    // The slot is shown on the row itself, so that no row is drawn again while the pointer moves.
    let marked: Element | null = null;
    const unmark = (): void => {
      marked?.removeAttribute("data-drop");
      marked = null;
    };
    const end = (): void => {
      unmark();
      setPress(null);
      setLabel(null);
    };
    const onMove = (event: PointerEvent): void => {
      if (!moved && Math.abs(event.clientY - press.y) < SLACK) return;
      moved = true;
      const { root, rows, scene, labelOf } = latest.current;
      const over = event.target instanceof Element ? event.target.closest("[data-row]") : null;
      const key = over !== null && root.current?.contains(over) === true ? over.getAttribute("data-row") : null;
      const box = over?.getBoundingClientRect();
      drop = key === null || box === undefined ? null : dropAt(rows, key, (event.clientY - box.top) / Math.max(box.height, 1), press.ids);
      const refusal = drop === null ? null : dropEdit(press.ids, drop).refused(scene);
      unmark();
      if (drop !== null && (refusal === null || refusal === "nothing")) {
        marked = over;
        marked?.setAttribute("data-drop", drop.edge);
      }
      setLabel(drop === null ? null : { words: labelOf(drop, refusal === "nothing" ? null : refusal), x: event.clientX, y: event.clientY });
    };
    const onUp = (): void => {
      if (moved && drop !== null) latest.current.commit(dropEdit(press.ids, drop));
      end();
    };
    const onKey = (event: KeyboardEvent): void => {
      if (event.key !== "Escape") return;
      event.preventDefault();
      event.stopPropagation();
      end();
    };
    globalThis.addEventListener("pointermove", onMove);
    globalThis.addEventListener("pointerup", onUp);
    globalThis.addEventListener("pointercancel", end);
    globalThis.addEventListener("keydown", onKey, true);
    return () => {
      unmark();
      globalThis.removeEventListener("pointermove", onMove);
      globalThis.removeEventListener("pointerup", onUp);
      globalThis.removeEventListener("pointercancel", end);
      globalThis.removeEventListener("keydown", onKey, true);
    };
  }, [press]);
  const start = (event: ReactPointerEvent, row: StepRow): void => {
    if (event.button !== 0 || press !== null) return;
    event.stopPropagation();
    setPress({ ids: latest.current.dragged(row), y: event.clientY });
  };
  return { label, start };
}
