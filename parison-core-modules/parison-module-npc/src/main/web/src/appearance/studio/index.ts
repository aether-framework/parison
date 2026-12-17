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
 * The appearance studio of the Characters module: the component a character editor mounts, its strings and the slot
 * of its preview.
 *
 * @packageDocumentation
 */

export { AppearanceStudio } from "./AppearanceStudio.tsx";
export type { AppearanceStudioProps } from "./AppearanceStudio.tsx";
export { studioMessages } from "./messages.ts";
export type { AppearanceJson, VariantJson } from "./model/appearance.ts";
export { PREVIEW_LAYERS, PREVIEW_LAYERS_SLOT } from "./slots.ts";
export type { PreviewLayerContext, PreviewLayerContribution } from "./slots.ts";
