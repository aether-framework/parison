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
 * Keeps what an embedder asks of a stage the same while it says the same, works out what it shows of the map, and warns
 * once of everything the map or the project does not have.
 *
 * @packageDocumentation
 */

import { useSlot } from "@parison/module-sdk";
import { useEffect, useMemo, useRef } from "react";

import type { MapSettingValue } from "../../api.ts";
import type { StageState } from "../../stage-api/state.ts";
import { askedOf, lookOf, settingsOf, stateKey } from "./state.ts";
import type { AskedState, StageLayers, StageLook } from "./state.ts";
import type { StageParts } from "./useStageParts.ts";

/** What a stage was asked to show. */
export interface StageAsked {
  /** The layers the embedder lists; the same list until it names others. */
  readonly layers: StageLayers;
  /** The state; the same object until it says something else. */
  readonly state: AskedState;
  /** A text that is another one whenever the layers or the state are. */
  readonly key: string;
}

/**
 * Returns what an embedder asks for, the same while it says the same; an embedder may write new objects on every render.
 *
 * @param layers - the layers as given
 * @param state - the state as given
 * @returns what is asked for
 */
export function useStageAsked(layers: StageLayers | undefined, state: StageState | undefined): StageAsked {
  const layersKey = layers === undefined || layers === "all" || !Array.isArray(layers) ? '"all"' : JSON.stringify(layers);
  const ownKey = stateKey(state);
  const list = useMemo(() => JSON.parse(layersKey) as StageLayers, [layersKey]);
  const asked = useMemo(() => askedOf(ownKey), [ownKey]);
  return useMemo(() => ({ layers: list, state: asked, key: `${layersKey}${ownKey}` }), [list, asked, layersKey, ownKey]);
}

/** What a stage shows now. */
export interface StageShows {
  /** The layers and variants. */
  readonly look: StageLook;
  /** The values of the contributed view settings, by module and contribution id. */
  readonly settings: ReadonlyMap<string, Readonly<Record<string, MapSettingValue>>>;
}

/**
 * Works out what a stage shows of the revision it draws.
 *
 * @param parts - what was read of the map
 * @param asked - what the embedder asks for
 * @returns what is shown
 */
export function useStageShows(parts: StageParts, asked: StageAsked): StageShows {
  const { shown, incoming } = parts;
  const contributions = useSlot("core.map/view-settings@1");
  const look = useMemo(() => lookOf(shown.head, asked.layers, asked.state), [shown.head, asked]);
  const { byModule, problems } = useMemo(() => settingsOf(contributions, asked.state), [contributions, asked]);
  const warned = useRef(new Set<string>());
  useEffect(() => {
    // A newer revision on its way may have what this one lacks.
    if (shown !== incoming) {
      return;
    }
    for (const problem of [...look.problems, ...problems]) {
      if (!warned.current.has(problem)) {
        warned.current.add(problem);
        console.warn(`A map stage was asked for something it doesn't have, and shows the rest: ${problem} (map "${shown.name}")`);
      }
    }
  }, [shown, incoming, look, problems]);
  return useMemo(() => ({ look, settings: byModule }), [look, byModule]);
}
