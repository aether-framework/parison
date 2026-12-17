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
 * The browser UI of the Map module: the entry of its bundle, which the Parison shell loads.
 *
 * @remarks
 * Maps open in the map view, where those who may edit paint tiles live; tilesets open in the tileset view and worlds
 * in the world view, which only look. Project types still open in a note that they are kept but not shown. Each
 * view's code is loaded when a document of its type is first opened, so the entry stays small; the entry also
 * contributes the live demo "paint a path" and provides the service `core.map/maps@1`, through which other modules'
 * code reads the project's maps.
 *
 * Other modules build on the map through the slots it opens (overlays, tools, inspector sections, actions, view
 * settings and status items, typed in `api.ts`) and through the two components it provides for their own views: a
 * read-only map stage and a field that picks a location.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, defineSlot, provideComponent } from "@parison/module-sdk";
import type { DocumentViewDefinition } from "@parison/module-sdk";

import { MAP, MODULE_ID, TILESET, TYPES, WORLD } from "./documents.ts";
import { messages } from "./messages.ts";
import { preferences } from "./preferences.ts";
import { paintPathDemo } from "./demo.ts";
import { mapsService } from "./service/maps.ts";

/**
 * The views of the module's document types, in the order of the types; tests render them with `renderView`.
 */
export const views: readonly DocumentViewDefinition<unknown>[] = [
  { id: "map", documentType: MAP, load: async () => (await import("./view/MapView.tsx")).MapView },
  { id: "tileset", documentType: TILESET, load: async () => (await import("./tileset/TilesetView.tsx")).TilesetView },
  { id: "world", documentType: WORLD, load: async () => (await import("./world/WorldView.tsx")).WorldView },
  { id: "types-view", documentType: TYPES, load: async () => (await import("./ReadOnlyNote.tsx")).ReadOnlyNote },
];

/**
 * The definition of the module's UI.
 */
export default defineModule({
  id: MODULE_ID,
  messages,
  views: [...views],
  preferences,
  slots: [
    defineSlot("core.map/overlays@1"),
    defineSlot("core.map/tools@1"),
    defineSlot("core.map/inspectors@1"),
    defineSlot("core.map/commands@1"),
    defineSlot("core.map/view-settings@1"),
    defineSlot("core.map/status@1"),
    defineSlot("core.map/tileset-panels@1"),
    defineProvidedComponent("core.map/stage@1"),
    defineProvidedComponent("core.map/location-field@1"),
  ],
  contributions: [
    paintPathDemo,
    provideComponent("core.map/stage@1", async () => (await import("./embed/MapStageEmbed.tsx")).MapStageEmbed),
    provideComponent("core.map/location-field@1", async () => (await import("./embed/LocationField.tsx")).LocationField),
  ],
  services: [mapsService],
});
