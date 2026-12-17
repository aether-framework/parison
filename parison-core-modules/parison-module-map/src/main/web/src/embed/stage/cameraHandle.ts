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
 * The handle an embedded stage gives its embedder: points of the map on screen and back, and elements pinned to them.
 *
 * @packageDocumentation
 */

import type { MapStageHandle } from "../../stage-api/camera.ts";
import type { StageDepthFound } from "../../stage-api/figures.ts";
import type { MapStage } from "../../view/canvas/stage.ts";
import type { CameraLead } from "./cameraLead.ts";
import { isPoint } from "./cameraShot.ts";

/**
 * Reads where figures stand among the layers now.
 *
 * @param stage - the stage
 * @returns the place and who says so, or `null` while the stage has no figures on a shown map
 */
export function depthOf(stage: MapStage): StageDepthFound | null {
  if (!stage.depthKnown) {
    return null;
  }
  const { from, sorted } = stage.depth();
  return Object.freeze({ from, sorted: Object.freeze([...sorted]) });
}

/**
 * Makes the handle of a stage.
 *
 * @param stage - the stage
 * @param lead - who leads its camera
 * @returns the handle, and what ends it with everything pinned through it
 */
export function stageHandle(stage: MapStage, lead: CameraLead): { readonly handle: MapStageHandle; readonly end: () => void } {
  let ended = false;
  const pins = new Set<() => void>();
  const toScreen: MapStageHandle["toScreen"] = (point) => {
    const camera = stage.camera;
    return ended || camera === null ? null : { x: (point.x - camera.x) * camera.zoom, y: (point.y - camera.y) * camera.zoom };
  };
  const pin: MapStageHandle["pin"] = (element, at) => {
    if (ended) {
      return () => undefined;
    }
    const { translate, visibility } = element.style;
    // Until the first frame nobody knows where it belongs.
    element.style.visibility = "hidden";
    const release = (): void => {
      if (pins.delete(release)) {
        stop();
        element.style.translate = translate;
        element.style.visibility = visibility;
      }
    };
    const stop = lead.afterFrames(() => {
      let point;
      try {
        point = at();
      } catch (error) {
        console.warn("An element pinned to a map stage was let go, as asking for its place failed", error);
        release();
        element.style.visibility = "hidden";
        return;
      }
      const screen = isPoint(point) ? toScreen(point) : null;
      if (screen === null) {
        element.style.visibility = "hidden";
        return;
      }
      // Whole device pixels keep its text sharp.
      const ratio = window.devicePixelRatio || 1;
      element.style.translate = `${String(Math.round(screen.x * ratio) / ratio)}px ${String(Math.round(screen.y * ratio) / ratio)}px`;
      element.style.visibility = visibility;
    });
    pins.add(release);
    return release;
  };
  const handle: MapStageHandle = {
    toScreen,
    toWorld: (point) => {
      const camera = stage.camera;
      return ended || camera === null ? null : { x: point.x / camera.zoom + camera.x, y: point.y / camera.zoom + camera.y };
    },
    footOf: (cell) => {
      const geometry = stage.mapGeometry;
      if (ended || geometry === null) {
        return null;
      }
      const rect = geometry.cellRect(cell.x, cell.y);
      return { x: rect.x + rect.width / 2, y: rect.y + (stage.mapShape?.orientation === "orthogonal" ? rect.height : rect.height / 2) };
    },
    pin,
    returnToShot: () => {
      if (!ended) {
        lead.returnToShot();
      }
    },
    redraw: () => {
      if (!ended) {
        stage.request();
      }
    },
    get depth() {
      return ended ? null : depthOf(stage);
    },
  };
  return {
    handle: Object.freeze(handle),
    end: () => {
      ended = true;
      for (const release of [...pins]) {
        release();
      }
    },
  };
}
