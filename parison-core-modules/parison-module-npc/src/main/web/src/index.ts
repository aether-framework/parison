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
 * The UI of the Characters module: the cast of a project, the editors of characters and archetypes, the slot that lets
 * other modules draw into the appearance preview, and the service and components through which other modules show its
 * characters.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";

import { PREVIEW_LAYERS } from "./appearance/studio/slots.ts";
import { BACKGROUND_CONTRIBUTIONS } from "./background/contributions.ts";
import { ASPECT_SECTIONS } from "./editor/aspects/slots.ts";
import { charactersService } from "./figure/service.ts";
import { MAP_CONTRIBUTIONS } from "./map/contributions.ts";
import { messages } from "./messages.ts";
import { RIG_DOCUMENT } from "./rig/document.ts";
import { ARCHETYPE_DOCUMENT, CAST_DOCUMENT, CHARACTER_DOCUMENT } from "./service/documents.ts";
import { TRANSLATION_CONTRIBUTIONS } from "./translation/contributions.ts";

export default defineModule({
  id: "core.npc",
  messages,
  views: [
    { id: "cast", documentType: CAST_DOCUMENT, load: async () => (await import("./cast/CastView.tsx")).CastView },
    { id: "character", documentType: CHARACTER_DOCUMENT, load: async () => (await import("./editor/frame/CharacterEditor.tsx")).CharacterEditor },
    { id: "archetype", documentType: ARCHETYPE_DOCUMENT, load: async () => (await import("./editor/frame/CharacterEditor.tsx")).ArchetypeEditor },
    { id: "rig", documentType: RIG_DOCUMENT, load: async () => (await import("./rig/RigEditor.tsx")).RigEditor },
  ],
  slots: [PREVIEW_LAYERS, ASPECT_SECTIONS, defineProvidedComponent("core.npc/figure@1"), defineProvidedComponent("core.npc/character-field@1")],
  contributions: [
    ...BACKGROUND_CONTRIBUTIONS,
    ...MAP_CONTRIBUTIONS,
    ...TRANSLATION_CONTRIBUTIONS,
    provideComponent("core.npc/figure@1", async () => (await import("./figure/CharacterFigure.tsx")).CharacterFigure),
    provideComponent("core.npc/character-field@1", async () => (await import("./figure/CharacterField.tsx")).CharacterField),
  ],
  services: [charactersService],
});
