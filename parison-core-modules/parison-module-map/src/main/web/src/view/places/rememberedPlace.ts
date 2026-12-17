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
 * A map opens as the person left it: the camera, the layer they painted on, the tool, the tileset in the Tilesets tab
 * and the stamp come back after a reload and on another device, per person and map. A map opened for the first time
 * starts with the topmost tile layer the person sees and may paint on as the active one, so the Layers panel shows
 * from the first second where painting goes.
 *
 * @packageDocumentation
 */

import { useHostClock, usePreference, useViewState } from "@parison/module-sdk";
import { useEffect, useRef } from "react";

import { lockOf } from "../../edit/headEdits.ts";
import { isObjectTool } from "../../edit/objects/session.ts";
import { isEditTool } from "../../edit/session.ts";
import type { MapTool } from "../../edit/session.ts";
import type { Stamp } from "../../edit/stamp.ts";
import { stampSize } from "../../edit/stamp.ts";
import type { EditingState } from "../../edit/useEditing.ts";
import { walkLayers } from "../../model/head.ts";
import type { MapHeadJson } from "../../model/head.ts";
import { MAX_KEPT_STAMP_CELLS, preferences } from "../../preferences.ts";
import type { RememberedPlace } from "../../preferences.ts";
import type { Camera } from "../../render/geometry.ts";
import type { MapStage } from "../canvas/stage.ts";

/** How long the place rests before it is kept, in milliseconds, so a pan sends one write and not hundreds. */
const KEEP_AFTER = 1000;

/** The tools a place brings back without editing: the ones that only look. */
const LOOK_TOOLS: ReadonlySet<string> = new Set(["inspect", "pan", "comment"]);

/**
 * Returns the camera a kept place starts the view at.
 *
 * @param place - the kept place, or `null`
 * @returns the camera, or `null`
 */
export function cameraOf(place: RememberedPlace | null): Camera | null {
  return place === null ? null : { x: place.x, y: place.y, zoom: place.zoom };
}

/**
 * Chooses the layer a map opens with when the person has none kept: the topmost tile layer they see that is not
 * locked, else the topmost tile layer they see.
 *
 * @param head - the map's head
 * @param shown - the layers that show
 * @returns the layer's id, or `null` when no tile layer shows
 */
export function openingLayer(head: MapHeadJson, shown: ReadonlySet<string>): string | null {
  const tiles = walkLayers(head.layers)
    .map((entry) => entry.layer)
    .filter((layer) => layer.kind === "tiles" && shown.has(layer.id))
    .reverse();
  return (tiles.find((layer) => lockOf(head, layer.id)?.lockedBy === null) ?? tiles[0])?.id ?? null;
}

/**
 * Brings a kept place back when the view opens, and keeps the place while the person works.
 *
 * @param inputs - the stage, the map's head and shown layers, the editing state, the active layer and whether this
 *   view opened fresh (not coming back to a tab that kept its own state)
 */
export function useRememberedPlace(inputs: {
  readonly stage: MapStage;
  readonly head: MapHeadJson;
  readonly shown: ReadonlySet<string>;
  readonly editing: EditingState;
  readonly activeLayer: string | null;
  readonly setActiveLayer: (id: string | null) => void;
  readonly fresh: boolean;
}): void {
  const { stage, head, shown, editing, activeLayer, setActiveLayer, fresh } = inputs;
  const [place, keep] = usePreference(preferences.place);
  const [tileset, setTileset] = useViewState<number>("tilesetIndex", 0);
  const clock = useHostClock();
  const restored = useRef(!fresh);
  const kept = useRef(place);
  // A kept place whose stamp and tool wait for this view to edit.
  const waiting = useRef<RememberedPlace | null>(null);

  // When the view opens fresh, the layer painting goes to shows at once: the kept one once it is known, the opening
  // layer until then.
  const opened = useRef(false);
  useEffect(() => {
    if (opened.current || !fresh) {
      return;
    }
    opened.current = true;
    const layer = openingLayer(head, shown);
    if (activeLayer === null && layer !== null) {
      setActiveLayer(layer);
    }
    // Only the first render's map decides where it opens.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // The kept place may arrive a moment after the view opened: it comes back then, unless the person already started
  // working, whose own choices win. Until it came back or the person started, nothing is written over it.
  useEffect(() => {
    if (restored.current) {
      return undefined;
    }
    const start = (event: Event): void => {
      if (event instanceof KeyboardEvent && ["Shift", "Alt", "Control", "Meta"].includes(event.key)) {
        return;
      }
      restored.current = true;
    };
    const options = { capture: true, passive: true } as const;
    globalThis.addEventListener("pointerdown", start, options);
    globalThis.addEventListener("keydown", start, options);
    globalThis.addEventListener("wheel", start, options);
    return () => {
      globalThis.removeEventListener("pointerdown", start, options);
      globalThis.removeEventListener("keydown", start, options);
      globalThis.removeEventListener("wheel", start, options);
    };
  }, []);
  useEffect(() => {
    if (restored.current || place === null) {
      return;
    }
    restored.current = true;
    kept.current = place;
    stage.setCamera({ x: place.x, y: place.y, zoom: place.zoom });
    const layers = new Set(walkLayers(head.layers).map((entry) => entry.layer.id));
    if (place.layer !== null && layers.has(place.layer)) {
      setActiveLayer(place.layer);
    }
    setTileset(place.tileset);
    waiting.current = place;
    // Only the kept place's arrival brings it back; the other values are read as they are then.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [place]);

  // The stamp and an editing tool come back once this view edits, which a tab that only reads at first does a moment
  // later. The stamp goes first, since a stamp chooses the stamp tool by itself.
  useEffect(() => {
    const kept = waiting.current;
    if (kept === null) {
      return;
    }
    const tool = kept.tool as MapTool | null;
    const looks = tool !== null && LOOK_TOOLS.has(tool);
    if (!editing.enabled && !looks) {
      return;
    }
    waiting.current = null;
    if (kept.stamp !== null && editing.enabled) {
      editing.setStamp({ width: kept.stamp.width, height: kept.stamp.height, cells: Uint32Array.from(kept.stamp.cells) });
    }
    if (tool !== null && (looks || isEditTool(tool) || isObjectTool(tool))) {
      editing.setTool(tool);
    }
  });

  // The place is kept a moment after it last changed: the camera by its own signal, the rest as the view renders. A
  // change still waiting when the view closes or the page goes away (a reload, a closed tab) is kept at once, since
  // the moment after never comes.
  const latest = useRef({ layer: activeLayer, tool: editing.tool, tileset, stamp: editing.stamp });
  const cancel = useRef<(() => void) | null>(null);
  const write = useRef<(() => void) | null>(null);
  useEffect(() => {
    const now = (): void => {
      cancel.current?.();
      cancel.current = null;
      const camera = stage.camera;
      if (camera === null || !restored.current) {
        return;
      }
      const at = latest.current;
      const next: RememberedPlace = { x: camera.x, y: camera.y, zoom: camera.zoom, layer: at.layer, tool: at.tool, tileset: at.tileset, stamp: keptStamp(at.stamp) };
      // Only a place that changed is written.
      if (JSON.stringify(next) !== JSON.stringify(kept.current)) {
        kept.current = next;
        keep(next);
      }
    };
    write.current = now;
    const store = (): void => {
      cancel.current?.();
      cancel.current = clock.schedule(now, KEEP_AFTER);
    };
    latest.current = { layer: activeLayer, tool: editing.tool, tileset, stamp: editing.stamp };
    store();
    const stop = stage.subscribeCamera(store);
    return () => {
      stop();
    };
  }, [stage, clock, keep, activeLayer, editing.tool, tileset, editing.stamp]);
  useEffect(() => {
    const leave = (): void => {
      if (cancel.current !== null) {
        write.current?.();
      }
    };
    globalThis.addEventListener("pagehide", leave);
    return () => {
      globalThis.removeEventListener("pagehide", leave);
      leave();
    };
  }, []);
}

/**
 * Returns a stamp as a place keeps it, or `null` for none or one too large to keep.
 *
 * @param stamp - the stamp
 * @returns the kept stamp
 */
function keptStamp(stamp: Stamp): RememberedPlace["stamp"] {
  if (stampSize(stamp) === 0 || stamp.width * stamp.height > MAX_KEPT_STAMP_CELLS) {
    return null;
  }
  return { width: stamp.width, height: stamp.height, cells: Array.from(stamp.cells) };
}
