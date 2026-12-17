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
 * What the characters module adds to Translation: its characters as speakers to pick, and the card of the speaking
 * character beside the string in focus.
 *
 * @packageDocumentation
 */

import { contribute } from "@parison/module-sdk";

/** The Translation contributions of the characters module. */
export const TRANSLATION_CONTRIBUTIONS = [
  contribute("core.translation/speaker-field@1", "characters", {
    load: async () => (await import("./speakers.ts")).CHARACTER_SPEAKERS,
  }),
  contribute("core.translation/context@1", "speaker", {
    load: async () => (await import("./SpeakerCard.tsx")).SpeakerCard,
  }),
];
