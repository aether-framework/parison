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
 * The maps of the project, as the scene's questions about places need them.
 *
 * @packageDocumentation
 */

import { useService } from "@parison/module-sdk";
import type { MapSummary } from "@parison-api/core.map";
import { useCallback, useEffect, useState } from "react";

import type { SceneStepJson } from "../api.ts";
import type { SceneContent } from "../scene/document.ts";
import { isObject } from "../scene/document.ts";
import { stepOf, stepsIn } from "../edit/place.ts";

/** Where the reading of the maps stands; a failed reading is never an empty list. */
export type MapsFound =
  | { readonly state: "absent" }
  | { readonly state: "loading" }
  | { readonly state: "failed"; readonly retry: () => void }
  | { readonly state: "ready"; readonly value: readonly MapSummary[] };

/**
 * Returns the maps of the project and follows them.
 *
 * @returns where the list stands
 */
export function useMaps(): MapsFound {
  const service = useService("core.map/maps@1", "^1.0");
  const [read, setRead] = useState<{ readonly from: unknown; readonly value: readonly MapSummary[] | null } | null>(null);
  const [turn, setTurn] = useState(0);
  const retry = useCallback(() => {
    setRead(null);
    setTurn((before) => before + 1);
  }, []);
  useEffect(() => {
    if (service === null) return undefined;
    let last = 0;
    const load = (): void => {
      last += 1;
      const mine = last;
      service.maps().then(
        (value) => {
          if (mine === last) setRead({ from: service, value });
        },
        () => {
          // What was read before stays: a lost connection takes no maps away.
          if (mine === last) setRead((before) => (before?.from === service && before.value !== null ? before : { from: service, value: null }));
        },
      );
    };
    load();
    const stop = service.subscribe(load);
    return () => {
      last = -1;
      stop();
    };
  }, [service, turn]);
  if (service === null) return { state: "absent" };
  if (read === null || read.from !== service) return { state: "loading" };
  return read.value === null ? { state: "failed", retry } : { state: "ready", value: read.value };
}

/**
 * Returns the document a reference points at.
 *
 * @param value - what is stored
 * @returns the id, or `null` when there is none
 */
export function documentOf(value: unknown): string | null {
  return isObject(value) && typeof value.document === "string" ? value.document : null;
}

/**
 * Returns the map of the scene.
 *
 * @param scene - the scene
 * @returns the map document's id, or `null` while none is chosen
 */
export function sceneMap(scene: SceneContent): string | null {
  return documentOf((scene as SceneContent & { readonly map?: unknown }).map);
}

/**
 * Returns the map a step plays on: the one the scene last went to before it, the one of the memory around it, or the
 * one the scene begins on.
 *
 * @param scene - the scene
 * @param id - the step's id
 * @returns the map document's id, or `null` while none is chosen
 */
export function mapAt(scene: SceneContent, id: string): string | null {
  const seen = new Set<string>();
  for (let step: SceneStepJson | undefined = stepOf(scene.steps, id); step !== undefined && !seen.has(step.id); ) {
    seen.add(step.id);
    const own: string = step.id;
    const beside = stepsIn(scene.steps, step.in);
    const before = beside.slice(0, beside.findIndex((each) => each.id === own));
    const went = before.findLast((each) => each.step?.$payload === "core.cutscene:go-to-map" && documentOf(dataIn(each).map) !== null);
    if (went !== undefined) return documentOf(dataIn(went).map);
    const around: SceneStepJson | undefined = step.in === undefined ? undefined : stepOf(scene.steps, step.in.step);
    if (around?.step?.$payload === "core.cutscene:memory") {
      const inside = documentOf(dataIn(around).map);
      if (inside !== null) return inside;
    }
    step = around;
  }
  return sceneMap(scene);
}

/**
 * Returns the fields of a step.
 *
 * @param step - the step
 * @returns the fields; none when something else is stored
 */
function dataIn(step: SceneStepJson): Readonly<Record<string, unknown>> {
  return isObject(step.step?.data) ? step.step.data : {};
}
