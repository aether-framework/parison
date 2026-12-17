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
 * The sound preference of the scene preview, in a file of its own so that the module can declare it without loading the
 * preview.
 *
 * @packageDocumentation
 */

import { definePreferences, preference } from "@parison/module-sdk";

/**
 * Whether the person hears the preview: `null` until the first Play, which turns it on; then what they chose. It shows
 * on "How I work here" as a switch, ticked while the sound is on.
 */
export const SOUND_PREFERENCES = definePreferences("core.cutscene", {
  sound: preference.json<boolean | null>((kept) => (typeof kept === "boolean" ? kept : null), {
    scope: "person",
    default: null,
    label: "sound.preference",
    description: "sound.first",
    control: "boolean",
  }),
});
