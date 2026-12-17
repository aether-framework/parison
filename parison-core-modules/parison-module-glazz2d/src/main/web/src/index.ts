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
 * The UI of the Glazz2D module: the game's light and weather over the map, the collision mask of each tile in the
 * tileset editor, the note its data files open in, and the section of the character editor that sets how a
 * character moves and stands in the engine, with its foot box and emote bubble in the appearance preview; next to a
 * translation it says whether the text fits the game's dialog box.
 * Three view settings choose the time of day, the weather and the season's colors, each fixed or following the
 * project's world clock; one overlay draws them with the map's painter.
 *
 * @packageDocumentation
 */

import { contribute, defineModule, documentType } from "@parison/module-sdk";
import type { MapViewSettingContribution } from "@parison-api/core.map";

import { CLOCK } from "./clock/follow.ts";
import { ENGINE_PAYLOAD } from "./characters/engine/engine.ts";
import type { AspectSectionContribution } from "./characters/npcSlots.ts";
import { EMOTE_LAYER, FOOT_LAYER } from "./characters/preview/layers.ts";
import { MASK_PAYLOAD, MASK_VERSION } from "./mask.ts";
import type { EntryContextBlockLike } from "./translation/slot.ts";
import { messages } from "./messages.ts";
import { SEASONS, TIMES, WEATHERS } from "./shader.ts";

/** The choice of the time of day. */
const TIME: MapViewSettingContribution = {
  kind: "choice",
  title: "preview.time",
  choices: [...TIMES.map((value) => ({ value, title: `preview.${value}` })), { value: CLOCK, title: "clock.time" }],
  initial: "off",
};

/** The choice of the weather. */
const WEATHER: MapViewSettingContribution = {
  kind: "choice",
  title: "preview.weather",
  choices: [...WEATHERS.map((value) => ({ value, title: `preview.${value}` })), { value: CLOCK, title: "clock.weather" }],
  initial: "clear",
};

/** The choice of the season's colors. */
const SEASON: MapViewSettingContribution = {
  kind: "choice",
  title: "preview.season",
  choices: [...["none", ...SEASONS].map((value) => ({ value, title: `preview.${value}` })), { value: CLOCK, title: "clock.season" }],
  initial: "none",
};

/** The engine's data files beside the maps, such as `seasons.json`. */
const DATA_FILE = documentType("core.glazz2d", "data-file");

export default defineModule({
  id: "core.glazz2d",
  messages,
  views: [{ id: "data-file", documentType: DATA_FILE, load: async () => (await import("./DataFileNote.tsx")).DataFileNote }],
  contributions: [
    contribute("core.map/view-settings@1", "time", TIME),
    contribute("core.map/view-settings@1", "weather", WEATHER),
    contribute("core.map/view-settings@1", "season", SEASON),
    contribute("core.map/overlays@1", "light", {
      title: "preview.overlay",
      group: "view",
      initiallyOn: true,
      load: async () => (await import("./overlay.ts")).preview,
    }),
    contribute("core.map/tileset-panels@1", "mask", {
      title: "mask.title",
      payload: MASK_PAYLOAD,
      version: MASK_VERSION,
      load: async () => (await import("./MaskPanel.tsx")).MaskPanel,
    }),
    contribute("core.npc/sections@1", "engine", {
      payload: ENGINE_PAYLOAD,
      load: async () => (await import("./characters/engine/EngineSection.tsx")).EngineSection,
    } satisfies AspectSectionContribution),
    contribute("core.npc/preview-layers@1", "foot", FOOT_LAYER),
    contribute("core.npc/preview-layers@1", "emote", EMOTE_LAYER),
    contribute("core.translation/context@1", "box-fit", {
      load: async () => (await import("./translation/BoxFitBlock.tsx")).BoxFitBlock,
    } satisfies EntryContextBlockLike),
  ],
});
