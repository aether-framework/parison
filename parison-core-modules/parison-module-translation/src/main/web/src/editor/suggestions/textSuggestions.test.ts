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
 * Tests of reading agents' suggestions as texts of the table: which string and language, what they propose, and when
 * they are outdated.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { cellsSuggestionFixture, pathSuggestionFixture } from "@parison/module-sdk/testing";

import type { TranslationTable } from "../../table.ts";
import { firstSuggestion, textSuggestions } from "./textSuggestions.ts";

/** Ids of two strings. */
const E1 = "01900000-0000-7000-8000-000000000001";
const E2 = "01900000-0000-7000-8000-000000000002";

/** A table: the first string has a Japanese text, the second none. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "ja"],
  entries: [
    { id: E1, key: "menu.start", texts: { en: { text: "Start" }, ja: { text: "スタート" } } },
    { id: E2, key: "menu.quit", texts: { en: { text: "Quit" } } },
  ],
};

describe("textSuggestions", () => {
  test("a proposed text at the text itself, and one at the language's entry", () => {
    const byCell = textSuggestions(
      [
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/text`, "スタート", "はじめる", { id: "s1" }),
        pathSuggestionFixture(`/entries/{${E2}}/texts/ja`, undefined, { text: "やめる", draft: true }, { id: "s2" }),
      ],
      TABLE,
    );
    const first = byCell.get(E1)?.get("ja")?.[0];
    assert.equal(first?.proposed, "はじめる");
    assert.equal(first?.base, "スタート");
    assert.equal(first?.outdated, false);
    const second = byCell.get(E2)?.get("ja")?.[0];
    assert.equal(second?.proposed, "やめる");
    assert.equal(second?.base, null);
    assert.equal(second?.outdated, false);
  });

  test("a proposal to remove a text has no proposed text", () => {
    const byCell = textSuggestions([pathSuggestionFixture(`/entries/{${E1}}/texts/ja`, { text: "スタート" }, undefined, { id: "s1" })], TABLE);
    assert.equal(byCell.get(E1)?.get("ja")?.[0]?.proposed, null);
  });

  test("outdated: stale on the server, a text that moved on, or a string that is gone; not when the text is already the proposal", () => {
    const byCell = textSuggestions(
      [
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/text`, "スタート", "開始", { id: "stale", status: "STALE", created: "2026-12-05T10:00:01Z" }),
        pathSuggestionFixture(`/entries/{${E1}}/texts/en/text`, "Begin", "Go", { id: "moved" }),
        pathSuggestionFixture(`/entries/{${E1}}/texts/en/text`, "Begin", "Start", { id: "already" }),
        pathSuggestionFixture("/entries/{01900000-0000-7000-8000-0000000000ff}/texts/ja/text", "x", "y", { id: "gone" }),
      ],
      TABLE,
    );
    assert.equal(byCell.get(E1)?.get("ja")?.[0]?.outdated, true);
    const english = byCell.get(E1)?.get("en") ?? [];
    assert.deepEqual(english.map((each) => [each.suggestion.id, each.outdated]), [["moved", true], ["already", false]]);
    assert.equal(byCell.get("01900000-0000-7000-8000-0000000000ff")?.get("ja")?.[0]?.outdated, true);
  });

  test("the oldest first, and the first that still fits is shown before an outdated one", () => {
    const byCell = textSuggestions(
      [
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/text`, "スタート", "始める", { id: "newer", created: "2026-12-05T11:00:00Z" }),
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/text`, "古い", "開始", { id: "older", created: "2026-12-05T10:00:00Z" }),
      ],
      TABLE,
    );
    const list = byCell.get(E1)?.get("ja");
    assert.deepEqual(list?.map((each) => each.suggestion.id), ["older", "newer"]);
    assert.equal(firstSuggestion(list)?.suggestion.id, "newer");
    assert.equal(firstSuggestion(undefined), undefined);
  });

  test("anything but a text is left to the shell: keys, notes, strings, cells and decided suggestions", () => {
    const byCell = textSuggestions(
      [
        pathSuggestionFixture(`/entries/{${E1}}/key`, "menu.start", "menu.begin", { id: "key" }),
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/draft`, undefined, true, { id: "draft" }),
        pathSuggestionFixture(`/entries/{${E1}}`, undefined, { id: E1 }, { id: "string" }),
        pathSuggestionFixture("not a path", "a", "b", { id: "broken" }),
        pathSuggestionFixture(`/entries/{${E1}}/texts/ja/text`, "スタート", "x", { id: "done", status: "ACCEPTED" }),
        cellsSuggestionFixture({ chunkX: 0, chunkY: 0 }, [{ x: 0, y: 0, base: 0, value: 1 }], { id: "cells" }),
      ],
      TABLE,
    );
    assert.equal(byCell.size, 0);
  });
});
