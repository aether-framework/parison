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
 * The overlay of characters: who is where on the open map at the world clock's minute, and where their stops are.
 *
 * @packageDocumentation
 */

import type { MapInfo, MapOverlayImplementation } from "@parison-api/core.map";
import { useEditorContext } from "@parison/module-sdk";
import { useEffect, useMemo } from "react";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { asSchedule } from "../schedule/model/targets.ts";
import type { SimulatedDayJson } from "../schedule/model/wire.ts";

import { mapMessages } from "./messages.ts";
import { drawCharacters, hitCharacters } from "./model/figures.ts";
import type { CharactersOnMap, OverlayWords } from "./model/figures.ts";
import { locateStop, markersOn } from "./model/stops.ts";
import type { StopHome } from "./model/stops.ts";
import { store } from "./model/store.ts";
import { splitPlace } from "./model/whereabouts.ts";
import type { MapGrid } from "./model/whereabouts.ts";
import { useCharacterDay, useMapCharacters } from "./useCharacterDay.ts";
import { useFigureLooks } from "./useFigureLooks.ts";

/**
 * Tells whether a simulated day ever touches a map.
 *
 * @param day - the day
 * @param map - the map document's id
 * @returns whether a visit or a stretch of a walk lies on it
 */
function touches(day: SimulatedDayJson, map: string): boolean {
  return day.spans.some((span) => (span.walking ? span.stretches.some((stretch) => stretch.map === map) : span.place != null && splitPlace(span.place)?.map === map));
}

/**
 * Gathers what the overlay draws on a map.
 *
 * @param map - the open map
 * @returns the data
 */
function useCharactersOnMap(map: MapInfo): CharactersOnMap {
  const day = useCharacterDay();
  const shared = useMapCharacters();
  const project = useEditorContext().project.id;
  const t = mapMessages.useT();
  const grid = useMemo<MapGrid>(
    () => ({ id: map.id, orientation: map.orientation, tileWidth: map.tileWidth, tileHeight: map.tileHeight }),
    [map.id, map.orientation, map.tileWidth, map.tileHeight],
  );

  const visitors = useMemo(() => {
    const found = new Map<string, CharacterJson>();
    for (const each of day.days) {
      const content = day.characters.get(each.character);
      if (content !== undefined && touches(each, grid.id)) found.set(each.character, content);
    }
    return found;
  }, [day.days, day.characters, grid.id]);
  const { looks, misses } = useFigureLooks(visitors);

  const markers = useMemo(() => {
    const home = (character: string, stop: string): StopHome | null => {
      const own = locateStop(asSchedule(day.characters.get(character)?.values?.schedule), stop);
      if (own !== null) return { kind: "own", plan: own.plan, stop: own.stop };
      const owner = day.owners.find((each) => each.id !== character && locateStop(each.schedule, stop) !== null);
      return owner === undefined ? null : { kind: "elsewhere", owner: owner.name };
    };
    return markersOn(day.days, grid, (character) => day.names.get(character) ?? "", home);
  }, [day.days, day.characters, day.owners, day.names, grid]);

  useEffect(() => {
    store.update((state) => ({ ...state, map: grid.id, project, markers }));
  }, [grid.id, project, markers]);
  useEffect(
    () => () => {
      store.update((state) => (state.map === grid.id ? { ...state, map: null, project: null, markers: [] } : state));
    },
    [grid.id],
  );

  const words = useMemo<OverlayWords>(() => {
    const doing = (where: Parameters<OverlayWords["doing"]>[0]): string => {
      if (where.walking) return t("overlay.walking");
      return day.activity(where.activity) ?? t("overlay.staying");
    };
    return {
      figure: (name, where) => `${name}: ${doing(where)}`,
      doing,
      stop: (marker) => t("overlay.stop", { name: marker.name }),
      miss: (name, reason) => t(`overlay.miss.${reason}`, { name }),
    };
  }, [t, day]);

  return useMemo(
    () => ({ grid, days: day.days, minute: day.minute, names: day.names, looks, misses, markers, mark: shared.mark, words }),
    [grid, day.days, day.minute, day.names, looks, misses, markers, shared.mark, words],
  );
}

/** The overlay of characters. */
export const charactersOverlay: MapOverlayImplementation<CharactersOnMap> = {
  useData: useCharactersOnMap,
  drawLive: drawCharacters,
  hit: hitCharacters,
};
