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
 * Points an embedded stage where its embedder asks, and keeps it the size of its box.
 *
 * @packageDocumentation
 */

import { usePreference, useTheme } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import type { RefObject } from "react";

import type { MapStageCamera, MapStageProps } from "../../api.ts";
import { preferences } from "../../preferences.ts";
import { centerCamera, fitCamera } from "../../view/canvas/camera.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import { depthOf, stageHandle } from "./cameraHandle.ts";
import { CameraLead } from "./cameraLead.ts";
import type { StageScene } from "./useStageScene.ts";

/** The camera of an embedded stage. */
export interface StageCamera {
  /** Who leads it. */
  readonly lead: CameraLead;
  /** Whether the person asked for less motion. */
  readonly less: boolean;
  /** Whether camera moves are played for a person who asked for less motion. */
  readonly plays: boolean;
  /**
   * Remembers for the person whether camera moves are played.
   *
   * @param plays - whether they are
   */
  readonly setPlays: (plays: boolean) => void;
}

/**
 * Leads a stage's camera by the embedder's shot until the person moves the map, or moves it whenever the asked camera
 * changes; a map that changed leaves it where it is. Hands the embedder the stage's handle.
 *
 * @param stage - the stage
 * @param boxRef - the stage's box
 * @param props - the embedder's properties: where to look, the whole map by default, and who hears of it
 * @param scene - the scene
 * @returns the camera
 */
export function useStageCamera(
  stage: MapStage,
  boxRef: RefObject<HTMLElement | null>,
  props: Pick<MapStageProps, "camera" | "shot" | "onCamera" | "onStage" | "onDepth" | "playing">,
  scene: StageScene,
): StageCamera {
  const { camera, shot, onCamera, onStage, onDepth, playing = true } = props;
  const { geometry, renderMap } = scene;
  const { reducedMotion } = useTheme();
  const [plays, setPlays] = usePreference(preferences.playCameraMoves);
  const [lead] = useState(() => new CameraLead(stage));
  useLayoutEffect(() => {
    stage.setDirector(lead);
    return () => stage.setDirector(null);
  }, [stage, lead]);
  // Before the camera is placed: the shot decides what is read first.
  useLayoutEffect(() => {
    lead.ask({ playing, reducedMotion, playMoves: plays, ...(shot === undefined ? {} : { shot }), ...(onCamera === undefined ? {} : { onCamera }) });
  }, [lead, shot, onCamera, playing, reducedMotion, plays]);

  const hearStage = useRef(onStage);
  useLayoutEffect(() => {
    hearStage.current = onStage;
  }, [onStage]);
  const heard = onStage !== undefined;
  useEffect(() => {
    if (!heard) {
      return undefined;
    }
    const { handle, end } = stageHandle(stage, lead);
    hearStage.current?.(handle);
    return () => {
      end();
      hearStage.current?.(null);
    };
  }, [stage, lead, heard]);

  const hearDepth = useRef(onDepth);
  useLayoutEffect(() => {
    hearDepth.current = onDepth;
  }, [onDepth]);
  const depthHeard = onDepth !== undefined;
  useEffect(() => {
    if (!depthHeard) {
      return undefined;
    }
    // What was last told, so that only a change is: the same place is the same text.
    let told: string | undefined;
    const stop = lead.afterFrames(() => {
      const depth = depthOf(stage);
      const key = JSON.stringify(depth);
      if (key !== told) {
        told = key;
        hearDepth.current?.(depth);
      }
    });
    return stop;
  }, [stage, lead, depthHeard]);

  // The camera follows what the embedder asks for, once the stage knows its size.
  const cameraKey = JSON.stringify(camera ?? null);
  const applied = useRef<string | null>(null);
  const applyCamera = useCallback(() => {
    const size = stage.viewSize;
    if (size.width <= 0 || applied.current === cameraKey) {
      return;
    }
    if (lead.place()) {
      applied.current = cameraKey;
      return;
    }
    const wanted = JSON.parse(cameraKey) as MapStageCamera | null;
    if (wanted === null || ("fit" in wanted && wanted.fit === "map")) {
      const bounds = stage.bounds;
      if (bounds === null) {
        return;
      }
      stage.setCamera(fitCamera(bounds, size));
    } else if ("fit" in wanted && typeof wanted.fit === "object") {
      const area = wanted.fit;
      const a = geometry.cellRect(area.x, area.y);
      const b = geometry.cellRect(area.x + Math.max(0, area.width - 1), area.y + Math.max(0, area.height - 1));
      const x0 = Math.min(a.x, b.x);
      const y0 = Math.min(a.y, b.y);
      stage.setCamera(fitCamera({ x: x0, y: y0, width: Math.max(a.x + a.width, b.x + b.width) - x0, height: Math.max(a.y + a.height, b.y + b.height) - y0 }, size));
    } else if ("center" in wanted) {
      const zoom = wanted.zoom === "keep" ? (stage.camera?.zoom ?? 1) : typeof wanted.zoom === "number" && wanted.zoom > 0 ? wanted.zoom : 1;
      stage.setCamera(centerCamera(wanted.center, zoom, size));
    }
    applied.current = cameraKey;
    lead.pointed();
  }, [stage, lead, cameraKey, geometry]);
  useEffect(() => {
    applyCamera();
  }, [applyCamera, renderMap]);

  useEffect(() => {
    const box = boxRef.current;
    if (box === null) {
      return undefined;
    }
    const measure = (): void => {
      stage.resize(stage.measure(box), window.devicePixelRatio || 1);
      // A shot places the camera itself, so that a large map is not read whole before its first frame.
      lead.place();
      // The map may come after the size: a stage that is to show the whole map starts there, never at the opening
      // view, which would stay once the asked camera found no map yet.
      const wanted = JSON.parse(cameraKey) as MapStageCamera | null;
      stage.startAt(wanted === null || ("fit" in wanted && wanted.fit === "map") ? "fit" : "open");
      applyCamera();
    };
    measure();
    if (typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const observer = new ResizeObserver(measure);
    observer.observe(box);
    return () => observer.disconnect();
  }, [stage, lead, boxRef, applyCamera, cameraKey]);
  return { lead, less: reducedMotion, plays, setPlays };
}
