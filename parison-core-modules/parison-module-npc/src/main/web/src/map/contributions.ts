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
 * What the characters module adds to the map editor: the overlay of who is where, the tools that place characters
 * and move their stops, the inspector section of a place, and the status item.
 *
 * @packageDocumentation
 */

import { contribute } from "@parison/module-sdk";

import { PLACEMENT_KIND, SPOT_KIND } from "./model/whereabouts.ts";

/** The kind of the world's passages, whose users the inspector section lists too. */
const PASSAGE_KIND = "core.world:passage";

/** The map contributions of the characters module. */
export const MAP_CONTRIBUTIONS = [
  contribute("core.map/overlays@1", "characters", {
    title: "map.overlay",
    group: "gameplay",
    // A project turns Characters on to see who is where; the map remembers when a person switches it off.
    initiallyOn: true,
    load: async () => (await import("./overlay.ts")).charactersOverlay,
  }),
  contribute("core.map/tools@1", "place", {
    title: "map.place",
    icon: "user-round",
    kinds: [PLACEMENT_KIND],
    load: async () => (await import("./tools/place.ts")).placeTool,
  }),
  contribute("core.map/tools@1", "stops", {
    title: "map.stops",
    icon: "footprints",
    load: async () => (await import("./tools/stops.ts")).stopTool,
  }),
  contribute("core.map/inspectors@1", "place", {
    kinds: [PLACEMENT_KIND, SPOT_KIND, PASSAGE_KIND],
    title: "map.inspector",
    load: async () => (await import("./PlaceInspector.tsx")).PlaceInspector,
  }),
  contribute("core.map/status@1", "characters", {
    load: async () => (await import("./CharactersStatus.tsx")).CharactersStatus,
  }),
];
