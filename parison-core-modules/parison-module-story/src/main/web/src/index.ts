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
 * The UI of the Story module: the story with its first questions, a story point and the arc of a character.
 *
 * @packageDocumentation
 */

import { defineModule } from "@parison/module-sdk";

import { messages } from "./messages.ts";
import { preferences } from "./preferences.ts";
import { ARC_DOCUMENT, POINT_DOCUMENT, STORY_DOCUMENT } from "./service/documents.ts";

/** The story module: its documents, views, strings and preferences, as the host loads them. */
export default defineModule({
  id: "core.story",
  messages,
  preferences,
  views: [
    { id: "story", documentType: STORY_DOCUMENT, load: async () => (await import("./home/StoryHome.tsx")).StoryHome },
    { id: "point", documentType: POINT_DOCUMENT, load: async () => (await import("./point/PointView.tsx")).PointView },
    { id: "arc", documentType: ARC_DOCUMENT, load: async () => (await import("./cast/ArcView.tsx")).ArcView },
  ],
});
