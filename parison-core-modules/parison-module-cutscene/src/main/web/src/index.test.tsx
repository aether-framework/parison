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
 * Tests what the module tells the shell about itself.
 *
 * @packageDocumentation
 */

import { expect, test } from "vitest";

import definition from "./index.ts";
import { SOUND } from "./messages/sound.ts";

test("the sound of the preview is a setting on How I work here, named in every language", () => {
  const sound = definition.preferences?.["sound"];
  expect(sound?.definition.label).toBe("sound.preference");
  expect(sound?.definition.control).toBe("boolean");
  for (const language of ["en", "de", "ja"] as const) {
    expect(SOUND[language].preference, language).toBeTruthy();
    expect(SOUND[language].first, language).toBeTruthy();
  }
});
