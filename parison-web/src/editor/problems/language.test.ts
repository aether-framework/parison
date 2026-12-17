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
 * Tests that a problem reads in the person's language, falling back by subtag and to the source's message.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { messageIn } from "./language.ts";

const TRANSLATIONS = { de: "Das Rig hat Frames von 32 × 32 Pixeln", ja: "リグのフレームは 32 × 32 ピクセルです" };

describe("messageIn", () => {
  it("shows the translation of the chosen language, ignoring case and extra subtags", () => {
    assert.equal(messageIn("The rig has frames of 32 × 32 pixels", TRANSLATIONS, "de"), "Das Rig hat Frames von 32 × 32 Pixeln");
    assert.equal(messageIn("The rig has frames of 32 × 32 pixels", TRANSLATIONS, "DE-at"), "Das Rig hat Frames von 32 × 32 Pixeln");
    assert.equal(messageIn("The rig has frames of 32 × 32 pixels", TRANSLATIONS, "ja"), "リグのフレームは 32 × 32 ピクセルです");
  });

  it("falls back to the source's message for an untranslated language or a problem without translations", () => {
    assert.equal(messageIn("The rig has frames of 32 × 32 pixels", TRANSLATIONS, "en"), "The rig has frames of 32 × 32 pixels");
    assert.equal(messageIn("The rig has frames of 32 × 32 pixels", TRANSLATIONS, "fr"), "The rig has frames of 32 × 32 pixels");
    assert.equal(messageIn("The rig", undefined, "de"), "The rig");
    assert.equal(messageIn("The rig", null, "de"), "The rig");
    assert.equal(messageIn("The rig", {}, ""), "The rig");
  });
});
