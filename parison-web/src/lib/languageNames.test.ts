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
 * Tests of how the shell names a language where someone picks it.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { languageLabel, languageNames } from "./languageNames.ts";

describe("language names", () => {
  it("leads with the language's own name and adds the interface's only when it differs", () => {
    assert.deepEqual(languageNames("de", "en"), { own: "Deutsch", local: "German" });
    assert.deepEqual(languageNames("en", "en"), { own: "English", local: undefined });
    assert.deepEqual(languageNames("ja", "de"), { own: "日本語", local: "Japanisch" });
  });

  it("writes both in one line, in the brackets of the interface's script", () => {
    assert.equal(languageLabel("de", "en"), "Deutsch (German)");
    assert.equal(languageLabel("de", "ja"), "Deutsch（ドイツ語）");
    assert.equal(languageLabel("en", "en"), "English");
  });

  it("names a tag the browser cannot name by the tag itself", () => {
    assert.equal(languageLabel("en-US-x1", "en"), "en-US-x1");
  });
});
