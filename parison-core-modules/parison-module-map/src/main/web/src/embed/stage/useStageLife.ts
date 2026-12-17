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
 * The life of an embedded stage: it ends with its component, draws only while it can be seen, shares the memory with
 * the page's other stages, and says when the browser took its canvas for long.
 *
 * @packageDocumentation
 */

import { useEffect, useState, useSyncExternalStore } from "react";
import type { RefObject } from "react";

import type { MapStage } from "../../view/canvas/stage.ts";
import { STAGE_BUDGET } from "./budget.ts";

/** How long a lost canvas may take to come back before the stage says so, in milliseconds. */
export const LOST_MS = 5000;

/** The elements an embedded stage draws on. */
export interface StageElements {
  /** The box. */
  readonly box: RefObject<HTMLElement | null>;
  /** The canvas. */
  readonly canvas: RefObject<HTMLCanvasElement | null>;
  /** The plate of marks over the canvas. */
  readonly marks: RefObject<SVGSVGElement | null>;
}

/**
 * Runs a stage for as long as its component lives.
 *
 * @param stage - the stage
 * @param elements - what it draws on
 * @returns whether the browser took the canvas and has kept it for {@link LOST_MS}
 */
export function useStageLife(stage: MapStage, elements: StageElements): boolean {
  const { box: boxRef, canvas, marks } = elements;
  const [visible, setVisible] = useState(true);
  useEffect(() => {
    stage.hold();
    return () => stage.release();
  }, [stage]);

  // The stage draws only while it can be seen.
  useEffect(() => {
    const box = boxRef.current;
    if (box === null || typeof IntersectionObserver === "undefined") {
      return undefined;
    }
    const observer = new IntersectionObserver((entries) => {
      // Entries come in the order they happened: the last one is how things are now.
      const last = entries.at(-1);
      if (last !== undefined) {
        setVisible(last.isIntersecting);
      }
    });
    observer.observe(box);
    return () => observer.disconnect();
  }, [boxRef]);
  useEffect(() => {
    if (!visible) {
      return undefined;
    }
    stage.attach(canvas.current, marks.current, null);
    return () => stage.attach(null, null, null);
  }, [stage, visible, canvas, marks]);
  useEffect(() => {
    STAGE_BUDGET.place(stage, visible);
  }, [stage, visible]);
  useEffect(() => {
    return () => STAGE_BUDGET.leave(stage);
  }, [stage]);

  const lost = useSyncExternalStore(stage.subscribe, () => stage.status().lost);
  const [longLost, setLongLost] = useState(false);
  useEffect(() => {
    if (!lost) {
      return undefined;
    }
    const timer = setTimeout(() => setLongLost(true), LOST_MS);
    return () => {
      clearTimeout(timer);
      setLongLost(false);
    };
  }, [lost]);
  return lost && longLost;
}
