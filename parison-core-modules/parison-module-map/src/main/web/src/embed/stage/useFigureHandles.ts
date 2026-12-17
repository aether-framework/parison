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
 * Lets a person take a figure of an embedded stage by its picture: the press goes to the mark with the figure's id.
 *
 * A press counts the picture's whole box, its clear corners too, and the figure in front wins. A figure with opacity 0
 * is not shown and lets the press through to the one behind it. A figure in front that has no mark lets the press
 * through too, to a figure with a mark behind it, and to the map when there is none.
 *
 * @packageDocumentation
 */

import { useCallback, useRef, useState } from "react";
import type { MouseEvent as ReactMouseEvent, PointerEvent as ReactPointerEvent, RefObject } from "react";

import type { StageMark } from "../../stage-api/marks.ts";
import { pointIn } from "../../view/canvas/pointer.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import type { TakeMark } from "./MarksLayer.tsx";

/** The figures of a stage as handles of their marks. */
export interface FigureHandles {
  /** Gets what takes a mark. */
  readonly takeRef: RefObject<TakeMark | null>;
  /** What the pointer is over: a figure that can be moved, one that can be selected, or `null` for none. */
  readonly over: "movable" | "selectable" | null;
  /**
   * Takes the figure under a press of the main button or a finger.
   *
   * @param event - the press on the stage
   * @returns whether a figure was taken; the map is left alone then
   */
  readonly press: (event: ReactPointerEvent<HTMLElement>) => boolean;
  /**
   * Keeps the focus on the mark that was taken.
   *
   * @param event - the press on the stage
   */
  readonly onMouseDown: (event: ReactMouseEvent<HTMLElement>) => void;
  /**
   * Looks for a figure under the pointer.
   *
   * @param event - the move over the stage
   */
  readonly hover: (event: ReactPointerEvent<HTMLElement>) => void;
}

/**
 * Finds the figures of a stage that can be taken by their picture.
 *
 * @param stage - the stage
 * @param boxRef - the stage's box
 * @param marks - the marks
 * @param heard - whether anybody hears of a move; without, no mark is movable
 * @returns the figures as handles
 */
export function useFigureHandles(stage: MapStage, boxRef: RefObject<HTMLElement | null>, marks: readonly StageMark[], heard: boolean): FigureHandles {
  const takeRef = useRef<TakeMark | null>(null);
  const taken = useRef(false);
  const [over, setOver] = useState<FigureHandles["over"]>(null);
  const markAt = useCallback(
    (event: ReactPointerEvent): StageMark | undefined => {
      const box = boxRef.current;
      if (box === null || marks.length === 0) {
        return undefined;
      }
      for (const id of stage.figuresAt(pointIn(box, event.clientX, event.clientY))) {
        const mark = marks.find((candidate) => candidate.id === id);
        if (mark !== undefined) {
          return mark;
        }
      }
      return undefined;
    },
    [stage, boxRef, marks],
  );
  return {
    takeRef,
    over,
    press: (event) => {
      taken.current = false;
      if (event.button !== 0 || !(event.pointerType === "mouse" || event.isPrimary)) {
        return false;
      }
      const mark = markAt(event);
      if (mark === undefined || takeRef.current === null) {
        return false;
      }
      taken.current = true;
      takeRef.current(event, mark.id, stage.figureFoot(mark.id) ?? undefined);
      return true;
    },
    onMouseDown: (event) => {
      if (taken.current && event.button === 0) {
        event.preventDefault();
      }
    },
    hover: (event) => {
      const mark = event.buttons === 0 ? markAt(event) : undefined;
      setOver(mark === undefined ? null : heard && mark.movable === true ? "movable" : "selectable");
    },
  };
}
