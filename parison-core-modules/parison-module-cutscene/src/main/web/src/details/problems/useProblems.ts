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
 * What is open and broken in the scene on the screen, current while the project changes.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useService } from "@parison/module-sdk";
import type { Maps } from "@parison-api/core.map";
import { createContext, useContext, useEffect, useMemo, useState } from "react";

import type { StepKindJson } from "../../api.ts";
import type { PlaceProps } from "../../frame/places.ts";
import { isObject } from "../../scene/document.ts";
import { characterOf } from "../../start/cast.ts";
import { mapOfSpot } from "../../start/changeMap.ts";
import { changeSpots } from "../../start/people.ts";
import { namesOn } from "../../start/places.ts";
import { useMaps } from "../../start/useMaps.ts";
import { useCharacters } from "../../start/useWho.ts";
import { holesOf, problemsOf } from "./problems.ts";
import type { Hole, Problem } from "./problems.ts";

/** What is open and what is broken. */
export interface Found {
  /** What is open. */
  readonly holes: readonly Hole[];
  /** What is broken. */
  readonly problems: readonly Problem[];
}

/** Nothing at all. */
const NOTHING: Found = { holes: [], problems: [] };

/** What is open and broken, for the rows and the details. */
export const FoundContext = createContext<Found>(NOTHING);

/**
 * Returns what is open and broken in one step.
 *
 * @param step - the step
 * @returns its part of everything
 */
export function useFoundIn(step: string): Found {
  const found = useContext(FoundContext);
  return useMemo(() => ({ holes: found.holes.filter((hole) => hole.step === step), problems: found.problems.filter((problem) => problem.steps.includes(step)) }), [found, step]);
}

/**
 * Reads which places there are on some maps. A map whose places cannot be read is left out.
 *
 * @param maps - the maps' documents, as one text
 * @returns the ids of the places by map
 */
function usePlaces(maps: string): ReadonlyMap<string, ReadonlySet<string>> {
  const service = useService("core.map/maps@1", "^1.1");
  const [places, setPlaces] = useState<ReadonlyMap<string, ReadonlySet<string>>>(new Map());
  useEffect(() => {
    if (service === null || maps === "") return undefined;
    let turn = 0;
    const load = (): void => {
      turn += 1;
      const mine = turn;
      void readPlaces(service, maps.split(" ")).then((read) => {
        if (mine === turn) setPlaces(read);
      });
    };
    load();
    const stop = service.subscribe(load);
    return () => {
      turn = -1;
      stop();
    };
  }, [maps, service]);
  return places;
}

/**
 * Reads the places of several maps.
 *
 * @param service - the maps
 * @param maps - their documents
 * @returns the ids by map, without the maps that could not be read and those without an end
 */
async function readPlaces(service: Maps, maps: readonly string[]): Promise<ReadonlyMap<string, ReadonlySet<string>>> {
  const read = await Promise.all(
    maps.map(async (map) => {
      try {
        const { names, whole } = await namesOn(service, map);
        return whole ? ([map, new Set(names.keys())] as const) : null;
      } catch {
        return null;
      }
    }),
  );
  return new Map(read.filter((each) => each !== null));
}

/**
 * Finds what is open and broken.
 *
 * @param props - the scene and its timeline, so that flashes one after the other are counted together
 * @returns everything found
 */
export function useProblems({ scene, outline, kinds, timeline }: Pick<PlaceProps, "scene" | "outline" | "kinds" | "timeline">): Found {
  const added = useDescribedContributions<StepKindJson>("core.cutscene/steps@1");
  const maps = useMaps();
  const { service, found } = useCharacters();
  const used = useMemo(() => {
    const on = new Set<string>();
    for (const step of scene.steps) {
      if (!isObject(step)) continue;
      changeSpots(step, kinds, (spot) => {
        const map = isObject(spot) && spot.at === "place" ? mapOfSpot(spot) : null;
        if (map !== null) on.add(map);
        return spot;
      });
    }
    return [...on].sort().join(" ");
  }, [kinds, scene.steps]);
  const places = usePlaces(used);
  // Read while drawing: the list changes whenever a character does.
  const characters = JSON.stringify(found.state === "ready" ? scene.cast.map((member) => [characterOf(member), service?.get(characterOf(member) ?? "")?.state]) : []);
  const allKinds = added.status === "ready";
  return useMemo(() => {
    const states = new Map(JSON.parse(characters) as readonly (readonly [string | null, string | undefined])[]);
    return {
      holes: holesOf(scene, kinds),
      problems: problemsOf(scene, outline, kinds, {
        allKinds,
        character: (document) => {
          const state = states.get(document);
          return state === "ready" || state === "missing" || state === "unreadable" ? state : null;
        },
        map: (document) => (maps.state === "ready" ? maps.value.some((each) => each.id === document) : null),
        place: (map, object) => places.get(map)?.has(object) ?? null,
        timeline,
      }),
    };
  }, [allKinds, characters, kinds, maps, outline, places, scene, timeline]);
}
