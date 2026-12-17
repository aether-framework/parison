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
 * The edge between two places, which a person drags or moves with the arrow keys.
 *
 * @packageDocumentation
 */

import { useRef } from "react";
import type { KeyboardEvent, PointerEvent, ReactElement } from "react";

/** The properties of {@link Edge}. */
export interface EdgeProps {
  /** What it is called. */
  readonly label: string;
  /** Whether it stands upright between two columns, or lies between two rows. */
  readonly upright: boolean;
  /** The size of the place it belongs to, in pixels. */
  readonly size: number;
  /** The least and the greatest size. */
  readonly limits: readonly [number, number];
  /** Whether the place lies after the edge, so that dragging back makes it larger. */
  readonly after?: boolean;
  /** Changes the size. */
  readonly onSize: (size: number) => void;
}

/** How far an arrow key moves it, in pixels. */
const STEP = 16;

/**
 * Draws the edge.
 *
 * @param props - what it is for
 * @returns the edge
 */
export function Edge(props: EdgeProps): ReactElement {
  const drag = useRef<{ at: number; size: number } | null>(null);
  const [least, greatest] = props.limits;
  const sense = props.after === true ? -1 : 1;
  const set = (size: number): void => props.onSize(Math.round(Math.min(greatest, Math.max(least, size))));
  const onKeyDown = (event: KeyboardEvent): void => {
    const keys = props.upright ? ["ArrowLeft", "ArrowRight"] : ["ArrowUp", "ArrowDown"];
    const at = keys.indexOf(event.key);
    if (at === -1) return;
    event.preventDefault();
    set(props.size + (at === 0 ? -STEP : STEP) * sense);
  };
  const onPointerMove = (event: PointerEvent): void => {
    if (drag.current !== null) set(drag.current.size + ((props.upright ? event.clientX : event.clientY) - drag.current.at) * sense);
  };
  return (
    <div
      role="separator"
      tabIndex={0}
      aria-label={props.label}
      aria-orientation={props.upright ? "vertical" : "horizontal"}
      aria-valuenow={props.size}
      aria-valuemin={least}
      aria-valuemax={greatest}
      onKeyDown={onKeyDown}
      onPointerDown={(event) => {
        event.currentTarget.setPointerCapture?.(event.pointerId);
        drag.current = { at: props.upright ? event.clientX : event.clientY, size: props.size };
      }}
      onPointerMove={onPointerMove}
      onPointerUp={() => void (drag.current = null)}
      onPointerCancel={() => void (drag.current = null)}
      className={`group relative z-10 flex shrink-0 touch-none items-center justify-center rounded-full outline-none focus-visible:ring-2 focus-visible:ring-ring ${props.upright ? "w-2 cursor-col-resize" : "h-2 cursor-row-resize"}`}
    >
      <span aria-hidden className={`rounded-full bg-border transition-colors group-hover:bg-primary group-focus-visible:bg-primary motion-reduce:transition-none ${props.upright ? "h-10 w-1" : "h-1 w-10"}`} />
    </div>
  );
}
