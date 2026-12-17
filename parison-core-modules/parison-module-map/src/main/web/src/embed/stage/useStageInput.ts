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
 * Moves an embedded stage and picks on it, by pointer, wheel and keyboard.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef, useState } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, PointerEvent as ReactPointerEvent, RefObject } from "react";

import type { MapStageProps } from "../../api.ts";
import { objectViewOf } from "../../extend/actions.ts";
import { messages } from "../../messages.ts";
import type { Cell } from "../../render/geometry.ts";
import type { MapGeometry } from "../../render/orientation.ts";
import { panBy, wheelStep, wheelZoom, zoomAbout } from "../../view/canvas/camera.ts";
import { pointIn } from "../../view/canvas/pointer.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import type { LayerContentStore } from "../../view/content.ts";
import { useObjectKinds } from "../../view/inspector/kinds.ts";
import type { CameraLead } from "./cameraLead.ts";

/** How far an arrow key moves the view, in CSS pixels. */
const ARROW_STEP = 48;

/** The input of an embedded stage. */
export interface StageInput {
  /** What was done last, for a screen reader. */
  readonly said: string;
  /** The handlers of the stage's box; they do nothing on a stage one only looks at. */
  readonly handlers: {
    /**
     * Moves the view or the cursor, zooms or picks.
     *
     * @param event - the key
     */
    readonly onKeyDown: (event: ReactKeyboardEvent<HTMLDivElement>) => void;
    /**
     * Starts a drag or a click.
     *
     * @param event - the press
     */
    readonly onPointerDown: (event: ReactPointerEvent<HTMLDivElement>) => void;
    /**
     * Moves the view with the pointer.
     *
     * @param event - the move
     */
    readonly onPointerMove: (event: ReactPointerEvent<HTMLDivElement>) => void;
    /**
     * Ends a drag, or picks when the pointer did not move.
     *
     * @param event - the release
     */
    readonly onPointerUp: (event: ReactPointerEvent<HTMLDivElement>) => void;
    /** Forgets a drag the browser ended. */
    readonly onPointerCancel: () => void;
  };
}

/**
 * Handles the input of a stage.
 *
 * @param stage - the stage
 * @param lead - who leads the stage's camera, which the person takes by moving the map
 * @param boxRef - the stage's box
 * @param geometry - the map's geometry
 * @param content - the content of the map's layers
 * @param props - what the person may do, and who hears a pick
 * @returns the input
 */
export function useStageInput(stage: MapStage, lead: CameraLead, boxRef: RefObject<HTMLElement | null>, geometry: MapGeometry, content: LayerContentStore, props: Pick<MapStageProps, "interactive" | "onPick">): StageInput {
  const t = messages.useT();
  const kinds = useObjectKinds();
  const { interactive = "pan", onPick } = props;
  const active = interactive !== "none";
  const drag = useRef<{ readonly id: number; x: number; y: number; moved: boolean } | null>(null);
  const [cursor, setCursor] = useState<Cell | null>(null);
  const [said, setSaid] = useState("");
  const pick = useCallback(
    (cell: Cell, at: { readonly x: number; readonly y: number } | null) => {
      if (onPick === undefined) {
        return;
      }
      const rect = geometry.cellRect(cell.x, cell.y);
      const world = { x: rect.x + rect.width / 2, y: rect.y + rect.height / 2 };
      const screen = at ?? { x: (world.x - (stage.camera?.x ?? 0)) * (stage.camera?.zoom ?? 1), y: (world.y - (stage.camera?.y ?? 0)) * (stage.camera?.zoom ?? 1) };
      const hit = stage.objectsAt(screen)[0];
      const stored = hit === undefined ? undefined : content.objects(hit.layerId).get(hit.object.id);
      setSaid(t("extend.stage.picked", { x: cell.x, y: cell.y }));
      onPick(Object.freeze({ cell: Object.freeze({ x: cell.x, y: cell.y }), at: Object.freeze(world), object: stored === undefined || hit === undefined ? null : objectViewOf(hit.layerId, stored, kinds) }));
    },
    [onPick, geometry, stage, content, kinds, t],
  );
  // Whether the cursor was last moved by a key: the view that follows it is then moved by the person.
  const walked = useRef(false);
  useEffect(() => {
    const before = stage.camera;
    stage.setCursor(interactive === "pick" ? cursor : null);
    if (walked.current && stage.camera !== before) {
      lead.moved();
    }
    walked.current = false;
  }, [stage, lead, cursor, interactive]);

  useEffect(() => {
    const box = boxRef.current;
    if (box === null || interactive === "none") {
      return undefined;
    }
    const onWheel = (event: WheelEvent): void => {
      event.preventDefault();
      const current = stage.camera;
      if (current === null) {
        return;
      }
      const step = wheelStep(event, box.getBoundingClientRect().height);
      const at = pointIn(box, event.clientX, event.clientY);
      if (step.kind === "pan") {
        lead.moved();
        stage.setCamera(panBy(current, step.dx, step.dy));
      } else {
        lead.zoomed();
        stage.setCamera(zoomAbout(current, wheelZoom(current.zoom, step.delta), at));
      }
    };
    box.addEventListener("wheel", onWheel, { passive: false });
    return () => box.removeEventListener("wheel", onWheel);
  }, [stage, lead, boxRef, interactive]);

  const onKeyDown = (event: ReactKeyboardEvent<HTMLDivElement>): void => {
    if (!active) {
      return;
    }
    const current = stage.camera;
    const arrows: Readonly<Record<string, readonly [number, number]>> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    const arrow = arrows[event.key];
    if (arrow !== undefined) {
      event.preventDefault();
      if (interactive === "pick") {
        const from = cursor ?? stage.cellAt({ x: stage.viewSize.width / 2, y: stage.viewSize.height / 2 }) ?? { x: 0, y: 0 };
        const next = { x: from.x + arrow[0], y: from.y + arrow[1] };
        walked.current = true;
        setCursor(next);
        setSaid(t("extend.stage.picked", { x: next.x, y: next.y }));
      } else if (current !== null) {
        lead.moved();
        stage.setCamera(panBy(current, -arrow[0] * ARROW_STEP, -arrow[1] * ARROW_STEP));
      }
      return;
    }
    if (event.key === "+" || event.key === "=") {
      event.preventDefault();
      lead.zoomed();
      stage.zoomStep(1);
    } else if (event.key === "-") {
      event.preventDefault();
      lead.zoomed();
      stage.zoomStep(-1);
    } else if (event.key === "0") {
      event.preventDefault();
      lead.moved();
      stage.fit();
    } else if (event.key === "Enter" && interactive === "pick" && cursor !== null) {
      event.preventDefault();
      pick(cursor, null);
    }
  };

  const onPointerDown = (event: ReactPointerEvent<HTMLDivElement>): void => {
    if (!active || (event.button !== 0 && event.button !== 2 && event.button !== 1)) {
      return;
    }
    event.currentTarget.setPointerCapture?.(event.pointerId);
    drag.current = { id: event.pointerId, x: event.clientX, y: event.clientY, moved: false };
  };
  const onPointerMove = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const held = drag.current;
    if (held === null || held.id !== event.pointerId) {
      return;
    }
    const dx = event.clientX - held.x;
    const dy = event.clientY - held.y;
    if (!held.moved && Math.hypot(dx, dy) < 3) {
      return;
    }
    held.moved = true;
    held.x = event.clientX;
    held.y = event.clientY;
    const current = stage.camera;
    if (current !== null) {
      lead.moved();
      stage.setCamera(panBy(current, dx, dy));
    }
  };
  const onPointerUp = (event: ReactPointerEvent<HTMLDivElement>): void => {
    const held = drag.current;
    drag.current = null;
    if (held === null || held.moved || interactive !== "pick" || event.button !== 0 || boxRef.current === null) {
      return;
    }
    const at = pointIn(boxRef.current, event.clientX, event.clientY);
    const cell = stage.cellAt(at);
    if (cell !== null) {
      setCursor(cell);
      pick(cell, at);
    }
  };
  const onPointerCancel = (): void => {
    drag.current = null;
  };
  return { said, handlers: { onKeyDown, onPointerDown, onPointerMove, onPointerUp, onPointerCancel } };
}
