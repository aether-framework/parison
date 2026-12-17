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
 * Tests of reading a string's history as events: grouping, the state each event left, the source changes shown
 * beside a language, and what a restore writes back.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { parseHistoryPath } from "@parison/module-sdk";
import type { ContentRevision, HistoryValue } from "@parison/module-sdk";

import { textHash } from "../../hash.ts";
import type { TranslationTable } from "../../table.ts";
import { countFor, entryEvents, eventsIn, restoreText } from "./events.ts";

const ENTRY = "01900000-0000-7000-8000-000000000001";
const aiko = { username: "aiko", displayName: "Aiko Tanaka" };
const erik = { username: "erik", displayName: "Erik" };
const jonas = { username: "jonas", displayName: "Jonas Weber" };

/**
 * Returns a side of a change.
 *
 * @param value - the value, or `undefined` for absent
 * @returns the side
 */
function side(value: unknown): HistoryValue {
  return value === undefined ? { state: "absent" } : { state: "present", value };
}

/**
 * Builds a change of the entry.
 *
 * @param id - the change id
 * @param revision - the document version
 * @param user - who
 * @param rest - the path below the entry
 * @param before - the value before, `undefined` for absent
 * @param after - the value after, `undefined` for absent
 * @param options - the kind and whether it can be restored
 * @returns the change
 */
function change(
  id: string,
  revision: number,
  user: ContentRevision["user"],
  rest: string,
  before: unknown,
  after: unknown,
  options: { readonly kind?: ContentRevision["kind"]; readonly restorable?: boolean } = {},
): ContentRevision {
  const path = `/entries/{${ENTRY}}${rest}`;
  return {
    id,
    path,
    segments: parseHistoryPath(path),
    kind: options.kind ?? "edit",
    revision,
    dataVersion: 2,
    at: new Date(Date.UTC(2026, 10, 27, 9, revision)).toISOString(),
    user,
    before: side(before),
    after: side(after),
    restorable: options.restorable ?? true,
  };
}

const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de"],
  review: true,
  entries: [{ id: ENTRY, key: "shout.fire", texts: { en: { text: "Fire!" }, de: { text: "Feuer!", basis: textHash("Fire!"), approved: textHash("Feuer!") } } }],
};

/** The changes that led to the table, newest first. */
const HISTORY: readonly ContentRevision[] = [
  change("c7", 5, jonas, "/texts/de/approved", undefined, textHash("Feuer!")),
  change("c6", 4, aiko, "/texts/de/text", "Feuer", "Feuer!"),
  change("c5", 4, aiko, "/texts/de/basis", textHash("Fire"), textHash("Fire!")),
  change("c4", 3, erik, "/texts/en/text", "Fire", "Fire!"),
  change("c3", 2, aiko, "/texts/de/draft", true, undefined),
  change("c2", 1, aiko, "/texts/de/text", undefined, "Feuer"),
  change("c1", 1, aiko, "/texts/de/draft", undefined, true),
  change("c0", 1, aiko, "/texts/de/basis", undefined, textHash("Fire")),
];

describe("entryEvents", () => {
  test("joins one save's changes and tells the state each event left", () => {
    const events = entryEvents(TABLE, ENTRY, HISTORY);
    assert.deepEqual(
      events.map((event) => (event.kind === "text" ? [event.id, event.locale, event.state, event.textChanged, event.before, event.after] : [event.id])),
      [
        ["c7", "de", "approved", false, null, "Feuer!"],
        ["c6", "de", "review", true, "Feuer", "Feuer!"],
        ["c4", "en", "done", true, "Fire", "Fire!"],
        ["c3", "de", "review", false, null, "Feuer"],
        ["c2", "de", "draft", true, null, "Feuer"],
      ],
    );
    assert.equal(countFor(events, "de"), 4);
  });

  test("shows the source changes beside a language, and only them", () => {
    const events = entryEvents(TABLE, ENTRY, HISTORY);
    const german = eventsIn(events, { kind: "language", locale: "de" }, "en");
    assert.deepEqual(german.map(({ event, aside }) => [event.id, aside]), [["c7", false], ["c6", false], ["c4", true], ["c3", false], ["c2", false]]);
    assert.deepEqual(eventsIn(events, { kind: "source" }, "en").map(({ event }) => event.id), ["c4"]);
  });

  test("restores the text, basis and draft mark of an event, without its approval", () => {
    const events = entryEvents(TABLE, ENTRY, HISTORY);
    const first = events.at(-1);
    assert.ok(first?.kind === "text");
    assert.deepEqual(first.restore, { text: "Feuer", basis: textHash("Fire"), draft: true });
    const restored = restoreText(TABLE, ENTRY, "de", first.restore ?? null);
    assert.deepEqual(restored.entries[0]?.texts["de"], { text: "Feuer", basis: textHash("Fire"), draft: true });
    const approvedEvent = events[0];
    assert.ok(approvedEvent?.kind === "text");
    assert.equal(Object.hasOwn(restoreText(TABLE, ENTRY, "de", approvedEvent.restore ?? null).entries[0]?.texts["de"] ?? {}, "approved"), false);
    assert.equal(restoreText(TABLE, "missing", "de", null), TABLE);
  });

  test("stops telling states past a change that cannot be undone, and names detail changes", () => {
    const events = entryEvents(TABLE, ENTRY, [
      change("d2", 9, erik, "/note", "old", "new"),
      change("d1", 8, aiko, "/texts/de/text", "Alt", "Feuer!", { restorable: false }),
      change("d0", 7, aiko, "/texts/de/text", undefined, "Alt"),
      change("id", 1, erik, "/id", undefined, ENTRY),
    ]);
    assert.deepEqual(events[0], { kind: "detail", id: "d2", field: "note", at: "2026-11-27T09:09:00.000Z", user: erik, change: "edit", before: "old", after: "new" });
    const older = events[1];
    assert.ok(older?.kind === "text");
    assert.equal(older.older, true);
    assert.equal(older.restore, undefined);
    const oldest = events[2];
    assert.ok(oldest?.kind === "text");
    assert.equal(oldest.state, null);
    assert.equal(events[3]?.kind === "detail" ? events[3].field : null, "created");
  });
});
