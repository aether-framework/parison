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
 * The extension point of the studio's preview: other modules draw their own layers under or over a character, such as
 * an engine's shadow, its collision box or a light, and the person turns each on or off.
 *
 * @packageDocumentation
 */

import { defineSlot } from "@parison/module-sdk";

/** The slot id of the preview's extra layers. */
export const PREVIEW_LAYERS_SLOT = "core.npc/preview-layers@1";

/** The slot's definition, for the Characters module's `defineModule`. */
export const PREVIEW_LAYERS = defineSlot(PREVIEW_LAYERS_SLOT);

export type { PreviewLayerContext, PreviewLayerContribution } from "./slotTypes.ts";
