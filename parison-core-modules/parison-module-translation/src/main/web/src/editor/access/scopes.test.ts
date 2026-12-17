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
 * Tests of the browser's mirror of the `language` scope: which languages a change at each place of a table touches.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { mayChange } from "@parison/module-sdk";

import { MODULE_ID, TABLE } from "../document.ts";
import { LANGUAGE_SCOPE, WHOLE_LANGUAGE_SCOPE, tableScopes } from "./scopes.ts";

/** The languages as a whole. */
const WHOLE = { [LANGUAGE_SCOPE]: [WHOLE_LANGUAGE_SCOPE] };

describe("tableScopes, as the module's resolver on the server answers", () => {
  test("a text and every field of it touch its language alone", () => {
    assert.deepEqual(tableScopes(["entries", { id: "e1" }, "texts", "ja"]), { [LANGUAGE_SCOPE]: ["ja"] });
    assert.deepEqual(tableScopes(["entries", { id: "e1" }, "texts", "ja", "text"]), { [LANGUAGE_SCOPE]: ["ja"] });
    assert.deepEqual(tableScopes(["entries", { id: "e1" }, "texts", "de", "draft"]), { [LANGUAGE_SCOPE]: ["de"] });
    assert.deepEqual(tableScopes(["entries", 0, "texts", "en", "basis"]), { [LANGUAGE_SCOPE]: ["en"] });
  });

  test("the earlier source texts touch no language", () => {
    assert.deepEqual(tableScopes(["entries", { id: "e1" }, "earlierSources"]), {});
    assert.deepEqual(tableScopes(["entries", { id: "e1" }, "earlierSources", "abc"]), {});
  });

  test("a string's key, note, speaker, limit and id, and fields a newer version wrote, touch the languages as a whole", () => {
    for (const field of ["id", "key", "note", "speaker", "maxLength", "contributions", "somethingNew"]) {
      assert.deepEqual(tableScopes(["entries", { id: "e1" }, field]), WHOLE, field);
    }
  });

  test("a whole string, all its texts, the strings, the languages, the source, the review and the table touch them as a whole", () => {
    for (const path of [["entries", { id: "e1" }], ["entries", 1], ["entries", { id: "e1" }, "texts"], ["entries"], ["locales"], ["locales", 2], ["sourceLocale"], ["review"], []] as const) {
      assert.deepEqual(tableScopes(path), WHOLE, JSON.stringify(path));
    }
  });

  test("the whole marker is refused to anyone a language rule narrows, even to every language, and allowed without a rule", () => {
    const narrowed = { role: "EDITOR" as const, modules: { [MODULE_ID]: { access: "CHANGE" as const, scopes: { [LANGUAGE_SCOPE]: ["en", "de", "ja"] } } } };
    assert.equal(mayChange(narrowed, true, MODULE_ID, tableScopes(["entries", { id: "e1" }, "key"])), false);
    assert.equal(mayChange(narrowed, true, MODULE_ID, tableScopes(["entries", { id: "e1" }, "texts", "de", "text"])), true);
    assert.equal(mayChange({ role: "EDITOR", modules: {} }, true, MODULE_ID, tableScopes(["entries", { id: "e1" }, "key"])), true);
  });

  test("the table type names its scopes with it", () => {
    assert.equal(TABLE.options.scopes, tableScopes);
  });
});
