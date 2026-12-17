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
 * The UI of the Cutscenes module: a scene, step by step.
 *
 * @packageDocumentation
 */

import { defineModule } from "@parison/module-sdk";

import { messages } from "./messages.ts";
import { SOUND_PREFERENCES } from "./preview/sound/preferences.ts";
import { SCENE_DOCUMENT } from "./scene/document.ts";

export default defineModule({
  id: "core.cutscene",
  messages,
  preferences: SOUND_PREFERENCES,
  views: [{ id: "scene", documentType: SCENE_DOCUMENT, load: async () => (await import("./scene/SceneView.tsx")).SceneView }],
});
