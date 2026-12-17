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
 * Tests of the translation table model: the rules, reading and writing, every operation, the missing-text queries and
 * progress, with seeded property-style round trips and a measurement of how the cost grows up to 5,000 entries.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import {
  MAX_KEY_LENGTH,
  TableRuleError,
  addLocale,
  emptyTable,
  englishMessage,
  entryById,
  entryByKey,
  insertEntry,
  isMissing,
  isMissingText,
  isValidEntryId,
  isValidKey,
  isValidLocale,
  keyProblem,
  localeProblem,
  missingCount,
  missingEntries,
  parseTable,
  removeEntries,
  removeLocale,
  renameKey,
  renameLocale,
  serializeTable,
  setNote,
  setSourceLocale,
  setText,
  speakerRefOf,
  tableProblems,
  textOf,
  approveText,
  confirmText,
  dismissCheck,
  isApproved,
  isValidMaxLength,
  isValidSpeaker,
  keepTranslations,
  returnText,
  setMaxLength,
  setReview,
  setSpeaker,
  validateTable,
  type TableRule,
  type TranslationEntry,
  type TranslationTable,
  type TranslationText,
} from "./table.ts";
import { isValidHash, textHash } from "./hash.ts";
import { growthBetween } from "./growth.test-support.ts";
import { TEXT_STATES, progress, progressState, stateCounts, textChecks, textState } from "./states.ts";

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** The id of the first fixture entry. */
const START = id(1);
/** The id of the second fixture entry. */
const QUIT = id(2);
/** The id of the third fixture entry. */
const HELLO = id(3);

/** The hash of `A`. */
const HASH_A = "559aead08264d579";

/**
 * Builds the fixture table: three locales, a note, a missing and a blank text, and unknown properties.
 *
 * @returns the table
 */
function fixture(): TranslationTable {
  return {
    sourceLocale: "en",
    locales: ["en", "de", "ja"],
    entries: [
      { id: START, key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } }, note: "Main menu" },
      { id: QUIT, key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: " " } } },
      { id: HELLO, key: "dialog:mira/hello", texts: { en: { text: "Hello 👋" } }, future: { tone: "warm" } },
    ],
    glossary: ["Mira"],
  };
}

/** The hash of `Fire!`. */
const FIRE = "685d84c2e78e8ec9";

/** The hash of `Fire`. */
const OLD_FIRE = "c141faa80e43a119";

/** The hash of `Start`. */
const START_HASH = "e4bb9f1ece9af926";

/** The id of the dialogue entry of {@link statefulTable}. */
const FIRE_ID = id(4);

/**
 * Builds a table that asks for reviews, with a text in every state: done and approved, outdated with its earlier
 * source, a draft sent back, a problem, waiting for review with a dismissed warning, and an unknown property on a text.
 *
 * @returns the table
 */
function statefulTable(): TranslationTable {
  return {
    sourceLocale: "en",
    locales: ["en", "de", "ja"],
    review: true,
    entries: [
      {
        id: START,
        key: "menu.start",
        texts: {
          en: { text: "Start" },
          de: { text: "Starten", basis: START_HASH, approved: "a6a8d7c2c67ccef9" },
          ja: { text: "スタート", basis: START_HASH, draft: true, returned: "Use the katakana of the logo",
            origin: "vendor" },
        },
        note: "Main menu button",
        maxLength: 12,
      },
      { id: QUIT, key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden  " } } },
      {
        id: FIRE_ID,
        key: "dialog.fire",
        texts: {
          en: { text: "Fire!" },
          de: { text: "Feuer", basis: FIRE, dismissed: ["punctuation"] },
          ja: { text: "火を灯せ", basis: OLD_FIRE },
        },
        speaker: "Mira",
        earlierSources: { [OLD_FIRE]: "Fire" },
      },
    ],
  };
}

/**
 * Lists the earlier sources an entry must keep: the hashes a translation's basis names that differ from the current
 * source text's hash.
 *
 * @param table - the table
 * @param entry - the entry
 * @returns the hashes, sorted, among those the entry has
 */
function referencedEarlierSources(table: TranslationTable, entry: TranslationEntry): string[] {
  const current = textOf(entry, table.sourceLocale);
  const hash = current === undefined ? undefined : textHash(current);
  const referenced = new Set<string>();
  for (const [locale, text] of Object.entries(entry.texts)) {
    if (locale !== table.sourceLocale && text.basis !== undefined && text.basis !== hash) {
      referenced.add(text.basis);
    }
  }
  return Object.keys(entry.earlierSources ?? {}).filter((each) => referenced.has(each)).sort();
}

/**
 * Returns the texts of an entry as strings, for comparing them.
 *
 * @param entry - the entry, or `undefined`
 * @returns the text per locale
 */
function strings(entry: TranslationEntry | undefined): Record<string, string> {
  return Object.fromEntries(Object.entries(entry?.texts ?? {}).map(([locale, text]) => [locale, text.text]));
}

/**
 * Asserts that a function throws a {@link TableRuleError} for a rule.
 *
 * @param run - the function
 * @param rule - the expected rule
 */
function throwsRule(run: () => unknown, rule: TableRule): void {
  assert.throws(run, (error: unknown) => error instanceof TableRuleError && error.rule === rule);
}

describe("rules", () => {
  test("accepts and rejects the server's locales", () => {
    for (const locale of ["en", "de", "pt-BR", "zh-Hant-TW", "yue", "es-419", "en-ab-cd"]) {
      assert.equal(isValidLocale(locale), true, locale);
    }
    for (const locale of ["", "e", "EN", "en_US", "en-", "en-x", "english", "en-123456789", "-en", "en--US", "ën"]) {
      assert.equal(isValidLocale(locale), false, locale);
    }
  });

  test("accepts keys up to 200 characters with every allowed character, and rejects the rest", () => {
    assert.equal(isValidKey("starely:dialog/mira.hello_1-a"), true);
    assert.equal(isValidKey("k".repeat(MAX_KEY_LENGTH)), true);
    assert.equal(isValidKey("k".repeat(MAX_KEY_LENGTH + 1)), false);
    for (const key of ["", "menu start", "menü", "a\\nb", "a\nb", "key!", "😀"]) {
      assert.equal(isValidKey(key), false, key);
    }
  });

  test("accepts only lower-case version 7 ids with the RFC 9562 variant", () => {
    assert.equal(isValidEntryId("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"), true);
    for (const variant of ["8", "9", "a", "b"]) {
      assert.equal(isValidEntryId(`019a4f6e-8b2c-7d31-${variant}f0e-3a5b6c7d8e9f`), true);
    }
    for (const bad of [
      "019A4F6E-8B2C-7D31-9F0E-3A5B6C7D8E9F",
      "019a4f6e-8b2c-4d31-9f0e-3a5b6c7d8e9f",
      "019a4f6e-8b2c-7d31-cf0e-3a5b6c7d8e9f",
      "019a4f6e8b2c7d319f0e3a5b6c7d8e9f",
      "019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9",
      "not-an-id",
      "",
    ]) {
      assert.equal(isValidEntryId(bad), false, bad);
    }
  });

  test("counts absent, empty and blank texts as missing, with the server's white space", () => {
    const blank = [
      " ", "\t\n\r\f\u000B", "\u001C\u001F", "\u1680", "\u2000\u2006", "\u2008\u200A", "\u2028\u2029", "\u205F",
    ];
    for (const text of [undefined, "", ...blank, "\u3000"]) {
      assert.equal(isMissingText(text), true, JSON.stringify(text));
    }
    for (const text of ["a", " a ", "\u00A0", "\u2007", "\u202F", "\uFEFF", "\u0085", "\u200B", "👋"]) {
      assert.equal(isMissingText(text), false, JSON.stringify(text));
    }
  });

  test("names key problems in order and lets an entry keep its own key", () => {
    const table = fixture();
    assert.equal(keyProblem(table, ""), "empty");
    assert.equal(keyProblem(table, "k".repeat(201)), "tooLong");
    assert.equal(keyProblem(table, "ü".repeat(201)), "tooLong");
    assert.equal(keyProblem(table, "menü"), "invalidCharacters");
    assert.equal(keyProblem(table, "menu.start"), "duplicate");
    assert.equal(keyProblem(table, "menu.start", START), null);
    assert.equal(keyProblem(table, "menu.start", QUIT), "duplicate");
    assert.equal(keyProblem(table, "menu"), null);
    assert.equal(keyProblem(table, "k".repeat(200)), null);
  });

  test("names locale problems", () => {
    const table = fixture();
    assert.equal(localeProblem(table, "fr"), null);
    assert.equal(localeProblem(table, "pt-BR"), null);
    assert.equal(localeProblem(table, "de"), "duplicate");
    assert.equal(localeProblem(table, "DE"), "invalid");
    assert.equal(localeProblem(table, ""), "invalid");
  });

  test("treats locales that differ only in case as the same locale", () => {
    const table: TranslationTable = { sourceLocale: "en", locales: ["en", "pt-BR", "zh-Hant"], entries: [] };
    assert.equal(localeProblem(table, "pt-br"), "duplicate");
    assert.equal(localeProblem(table, "zh-HANT"), "duplicate");
    assert.equal(localeProblem(table, "pt-br", "pt-BR"), null);
    assert.equal(localeProblem(table, "zh-hant", "pt-BR"), "duplicate");
    throwsRule(() => addLocale(table, "pt-br"), "duplicateLocale");
    throwsRule(() => parseTable({ sourceLocale: "en", locales: ["en", "pt-BR", "pt-br"] }), "duplicateLocale");
    assert.deepEqual(tableProblems({ ...table, locales: ["en", "pt-BR", "pt-br"] }), [
      { rule: "duplicateLocale", path: ["locales", 2], value: "pt-br" },
    ]);
    throwsRule(() => parseTable({ sourceLocale: "pt-br", locales: ["en", "pt-BR"] }), "unknownSourceLocale");
  });

  test("starts a new document like the server", () => {
    assert.deepEqual(emptyTable(), { sourceLocale: "en", locales: ["en"], entries: [] });
    assert.deepEqual(tableProblems(emptyTable()), []);
  });
});

describe("parseTable", () => {
  test("returns canonical content from the server as it is", () => {
    const content = fixture();
    const table = parseTable(content);
    assert.equal(table, content);
    assert.equal(table.entries[2]?.["future"], content.entries[2]?.["future"]);
  });

  test("reads missing lists and maps as empty and keeps blank texts", () => {
    const table = parseTable({ sourceLocale: "en", locales: ["en"], entries: [{ id: START, key: "a" }] });
    assert.deepEqual(strings(table.entries[0]), {});
    assert.deepEqual(parseTable({ sourceLocale: "en", locales: ["en"] }).entries, []);
    assert.equal(parseTable(fixture()).entries[1]?.texts["de"]?.text, " ");
  });

  test("drops empty texts and an empty note, sharing the canonical entries", () => {
    const content = fixture();
    const raw = {
      ...content,
      entries: [
        content.entries[0],
        { id: QUIT, key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "" }, ja: { text: "終了" } }, note: "", x: 1 },
      ],
    };
    const table = parseTable(raw);
    assert.notEqual(table, raw);
    assert.equal(table.entries[0], content.entries[0]);
    assert.deepEqual(table.entries[1], { id: QUIT, key: "menu.quit", texts: { en: { text: "Quit" }, ja: { text: "終了" } }, x: 1 });
    assert.deepEqual(Object.keys(table.entries[1]?.texts ?? {}), ["en", "ja"]);
    assert.equal(Object.hasOwn(table.entries[1] ?? {}, "note"), false);
    assert.deepEqual(table["glossary"], ["Mira"]);
  });

  test("keeps unknown properties on the table and on entries, even one named __proto__", () => {
    const content: unknown = JSON.parse(
      `{"sourceLocale":"en","locales":["en"],` +
        `"entries":[{"id":"${START}","key":"a","texts":{"en":{"text":""}},"__proto__":{"p":1}}],"__proto__":[2],"z":null}`,
    );
    const table = parseTable(content);
    assert.equal(Object.getPrototypeOf(table), Object.prototype);
    assert.deepEqual(Object.getOwnPropertyDescriptor(table, "__proto__")?.value, [2]);
    assert.equal(table["z"], null);
    const entry = table.entries[0] as TranslationEntry;
    assert.equal(Object.getPrototypeOf(entry), Object.prototype);
    assert.deepEqual(Object.getOwnPropertyDescriptor(entry, "__proto__")?.value, { p: 1 });
    const expected: unknown = JSON.parse(JSON.stringify(content).replace(`"en":{"text":""}`, ""));
    assert.deepEqual(JSON.parse(JSON.stringify(serializeTable(table))), expected);
  });

  test("rejects content without the shape of a table", () => {
    const valid = { sourceLocale: "en", locales: ["en"], entries: [{ id: START, key: "a", texts: { en: { text: "A" } } }] };
    const entry = valid.entries[0];
    for (const content of [
      null,
      [],
      "table",
      42,
      {},
      { ...valid, sourceLocale: 1 },
      { ...valid, locales: null },
      { ...valid, locales: "en" },
      { ...valid, locales: ["en", 1] },
      { ...valid, entries: null },
      { ...valid, entries: {} },
      { ...valid, entries: [null] },
      { ...valid, entries: [[]] },
      { ...valid, entries: [{ ...entry, id: 1 }] },
      { ...valid, entries: [{ id: START, texts: {} }] },
      { ...valid, entries: [{ ...entry, texts: null }] },
      { ...valid, entries: [{ ...entry, texts: ["A"] }] },
      { ...valid, entries: [{ ...entry, note: null }] },
      { ...valid, entries: [{ ...entry, note: 1 }] },
      { ...valid, entries: [{ ...entry, speaker: null }] },
      { ...valid, entries: [{ ...entry, speaker: ["Mira"] }] },
      { ...valid, entries: [{ ...entry, maxLength: "12" }] },
      { ...valid, entries: [{ ...entry, maxLength: null }] },
      { ...valid, entries: [{ ...entry, earlierSources: [] }] },
      { ...valid, entries: [{ ...entry, earlierSources: { [HASH_A]: 1 } }] },
      { ...valid, review: "yes" },
      { ...valid, review: null },
    ]) {
      throwsRule(() => parseTable(content), "malformed");
    }
    for (const text of [1, null, "A", [], {}, { text: 1 }, { text: null }, { text: "A", basis: 1 }, { text: "A", draft: "true" },
      { text: "A", draft: null }, { text: "A", approved: false }, { text: "A", dismissed: "tags" },
      { text: "A", dismissed: [1] }, { text: "A", returned: 2 }]) {
      throwsRule(() => parseTable({ ...valid, entries: [{ ...entry, texts: { en: text } }] }), "invalidTextObject");
    }
  });

  test("rejects lists with holes, which JSON cannot hold", () => {
    const holeyLocales: string[] = ["en"];
    holeyLocales.length = 3;
    const holeyEntries: TranslationEntry[] = [];
    holeyEntries.length = 2;
    const holeInside = new Array<string>(3);
    holeInside[0] = "en";
    holeInside[2] = "de";
    throwsRule(() => parseTable({ sourceLocale: "en", locales: holeyLocales, entries: [] }), "malformed");
    throwsRule(() => parseTable({ sourceLocale: "en", locales: holeInside, entries: [] }), "malformed");
    throwsRule(() => parseTable({ sourceLocale: "en", locales: ["en"], entries: holeyEntries }), "malformed");
  });

  test("checks the locales before the entries, in the server's order", () => {
    throwsRule(
      () => parseTable({ sourceLocale: "en", locales: ["EN", "en"], entries: [{ id: "bad", key: "a", texts: {} }] }),
      "invalidLocale",
    );
    throwsRule(
      () => parseTable({ sourceLocale: "en", locales: ["en", "en"], entries: [{ id: START, key: "a", texts: [] }] }),
      "duplicateLocale",
    );
    throwsRule(
      () => parseTable({ sourceLocale: "fr", locales: ["en"], entries: [{ id: START, key: "", texts: {} }] }),
      "unknownSourceLocale",
    );
  });

  test("rejects content that breaks a rule, naming it", () => {
    const entry = (n: number, key: string, texts: Record<string, TranslationText> = {}): TranslationEntry => ({
      id: id(n),
      key,
      texts,
    });
    const cases: ReadonlyArray<readonly [unknown, TableRule]> = [
      [{ sourceLocale: "en", locales: [] }, "noLocales"],
      [{ sourceLocale: "en" }, "noLocales"],
      [{ sourceLocale: "en", locales: ["en", "EN"] }, "invalidLocale"],
      [{ sourceLocale: "en", locales: ["en", "en"] }, "duplicateLocale"],
      [{ sourceLocale: "fr", locales: ["en"] }, "unknownSourceLocale"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "a"), entry(1, "b")] }, "duplicateId"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ id: "not-an-id", key: "a", texts: {} }] }, "invalidId"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "a"), entry(2, "a")] }, "duplicateKey"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "")] }, "invalidKey"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "k".repeat(201))] }, "invalidKey"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "a", { de: { text: "A" } })] }, "unknownTextLocale"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "a", { en: { text: "A", basis: HASH_A } })] }, "basisOnSource"],
      [{ sourceLocale: "en", locales: ["en", "de"], entries: [entry(1, "a", { de: { text: "A", basis: "x" } })] }, "invalidHash"],
      [{ sourceLocale: "en", locales: ["en"], entries: [entry(1, "a", { en: { text: "A", approved: HASH_A.toUpperCase() } })] }, "invalidHash"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), earlierSources: { A: "A" } }] }, "invalidHash"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), maxLength: 0 }] }, "invalidMaxLength"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), maxLength: 1.5 }] }, "invalidMaxLength"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), maxLength: Infinity }] }, "invalidMaxLength"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), speaker: "a\nb" }] }, "invalidSpeaker"],
      [{ sourceLocale: "en", locales: ["en"], entries: [{ ...entry(1, "a"), speaker: "s".repeat(101) }] }, "invalidSpeaker"],
    ];
    for (const [content, rule] of cases) {
      throwsRule(() => parseTable(content), rule);
    }
  });

  test("accepts a text in a locale only when the text is empty, as the server drops it first", () => {
    const content = { sourceLocale: "en", locales: ["en"], entries: [{ id: START, key: "a", texts: { de: { text: "" } } }] };
    const table = parseTable(content);
    assert.deepEqual(strings(table.entries[0]), {});
  });
});

describe("serializeTable", () => {
  test("writes the server's property order with unknown properties last", () => {
    const json = serializeTable({ glossary: 1, entries: [], locales: ["en"], sourceLocale: "en" } as TranslationTable);
    assert.deepEqual(Object.keys(json), ["sourceLocale", "locales", "entries", "glossary"]);
    const table = fixture();
    const shuffled = { ...table, entries: [{ future: 1, note: "n", texts: {}, key: "a", id: START }] };
    const entries = serializeTable(shuffled)["entries"] as Record<string, unknown>[];
    assert.deepEqual(Object.keys(entries[0] ?? {}), ["id", "key", "texts", "note", "future"]);
  });

  test("leaves out empty texts and an empty note", () => {
    const table = { ...fixture(), entries: [{ id: START, key: "a", texts: { en: { text: "" }, de: { text: "D" } }, note: "" }] };
    assert.deepEqual(serializeTable(table)["entries"], [{ id: START, key: "a", texts: { de: { text: "D" } } }]);
  });

  test("shares nothing with the table", () => {
    const table = fixture();
    const json = serializeTable(table);
    const entries = json["entries"] as Record<string, unknown>[];
    assert.notEqual(json["locales"], table.locales);
    assert.notEqual(entries[0], table.entries[0]);
    assert.notEqual(entries[0]?.["texts"], table.entries[0]?.texts);
    assert.notEqual(entries[2]?.["future"], table.entries[2]?.["future"]);
    assert.notEqual(json["glossary"], table["glossary"]);
    assert.deepEqual(json, fixture());
  });

  test("round-trips through JSON text", () => {
    const table = fixture();
    assert.deepEqual(parseTable(JSON.parse(JSON.stringify(serializeTable(table)))), table);
  });
});

describe("operations", () => {
  test("set a text, sharing every other entry", () => {
    const table = fixture();
    const next = setText(table, QUIT, "de", "Beenden");
    assert.equal(next.entries[1]?.texts["de"]?.text, "Beenden");
    assert.equal(next.entries[0], table.entries[0]);
    assert.equal(next.entries[2], table.entries[2]);
    assert.equal(next.locales, table.locales);
    assert.deepEqual(next["glossary"], ["Mira"]);
    assert.deepEqual(strings(table.entries[1]), { en: "Quit", de: " " });
    const added = setText(table, QUIT, "ja", "終了");
    assert.deepEqual(Object.keys(added.entries[1]?.texts ?? {}), ["en", "de", "ja"]);
  });

  test("remove a text with the empty string and keep blank texts", () => {
    const table = fixture();
    const removed = setText(table, START, "de", "");
    assert.equal(Object.hasOwn(removed.entries[0]?.texts ?? {}, "de"), false);
    assert.equal(setText(table, START, "de", " ").entries[0]?.texts["de"]?.text, " ");
  });

  test("return the table itself when nothing changes", () => {
    const table = fixture();
    assert.equal(setText(table, START, "de", "Starten"), table);
    assert.equal(setText(table, HELLO, "de", ""), table);
    assert.equal(setNote(table, START, "Main menu"), table);
    assert.equal(setNote(table, QUIT, ""), table);
    assert.equal(renameKey(table, START, "menu.start"), table);
    assert.equal(removeEntries(table, [id(99)]), table);
    assert.equal(removeEntries(table, []), table);
    assert.equal(setSourceLocale(table, "en"), table);
    assert.equal(renameLocale(table, "de", "de"), table);
  });

  test("set and remove notes, keeping unknown properties", () => {
    const table = fixture();
    const noted = setNote(table, HELLO, "Greeting");
    assert.equal(noted.entries[2]?.note, "Greeting");
    assert.deepEqual(noted.entries[2]?.["future"], { tone: "warm" });
    const cleared = setNote(table, START, "");
    assert.equal(Object.hasOwn(cleared.entries[0] ?? {}, "note"), false);
  });

  test("rename keys and reject bad ones", () => {
    const table = fixture();
    const renamed = renameKey(table, START, "menu.begin");
    assert.equal(renamed.entries[0]?.key, "menu.begin");
    assert.equal(renamed.entries[0]?.id, START);
    assert.equal(entryByKey(renamed, "menu.begin")?.id, START);
    assert.equal(entryByKey(renamed, "menu.start"), undefined);
    throwsRule(() => renameKey(table, START, "menu.quit"), "duplicateKey");
    throwsRule(() => renameKey(table, START, ""), "invalidKey");
    throwsRule(() => renameKey(table, START, "k".repeat(201)), "invalidKey");
    assert.equal(renameKey(table, START, "k".repeat(200)).entries[0]?.key.length, 200);
    throwsRule(() => renameKey(table, id(99), "x"), "unknownEntry");
  });

  test("insert entries after a given one or first", () => {
    const table = fixture();
    const after = insertEntry(table, START, "menu.options", id(10));
    assert.deepEqual(
      after.entries.map((entry) => entry.key),
      ["menu.start", "menu.options", "menu.quit", "dialog:mira/hello"],
    );
    assert.deepEqual(after.entries[1], { id: id(10), key: "menu.options", texts: {} });
    assert.equal(after.entries[0], table.entries[0]);
    const first = insertEntry(table, null, "a", id(11));
    assert.equal(first.entries[0]?.id, id(11));
    const last = insertEntry(table, HELLO, "z", id(12));
    assert.equal(last.entries[3]?.id, id(12));
    assert.equal(entryById(last, id(12))?.key, "z");
    assert.equal(table.entries.length, 3);
    throwsRule(() => insertEntry(table, START, "menu.quit", id(13)), "duplicateKey");
    throwsRule(() => insertEntry(table, START, "a b", id(13)), "invalidKey");
    throwsRule(() => insertEntry(table, START, "x", QUIT), "duplicateId");
    throwsRule(() => insertEntry(table, START, "x", "x"), "invalidId");
    throwsRule(() => insertEntry(table, id(99), "x", id(13)), "unknownEntry");
  });

  test("remove entries and ignore ids that are already gone", () => {
    const table = fixture();
    const next = removeEntries(table, [QUIT, id(99), START]);
    assert.deepEqual(next.entries, [table.entries[2]]);
    assert.equal(next.entries[0], table.entries[2]);
    assert.deepEqual(next["glossary"], ["Mira"]);
  });

  test("add locales at the end or at an index", () => {
    const table = fixture();
    assert.deepEqual(addLocale(table, "fr").locales, ["en", "de", "ja", "fr"]);
    assert.deepEqual(addLocale(table, "fr", 1).locales, ["en", "fr", "de", "ja"]);
    assert.deepEqual(addLocale(table, "fr", -5).locales, ["fr", "en", "de", "ja"]);
    assert.deepEqual(addLocale(table, "fr", 50).locales, ["en", "de", "ja", "fr"]);
    assert.deepEqual(addLocale(table, "fr", Number.NaN).locales, ["en", "de", "ja", "fr"]);
    assert.deepEqual(addLocale(table, "fr", 1.7).locales, ["en", "fr", "de", "ja"]);
    assert.deepEqual(addLocale(table, "fr", Number.NEGATIVE_INFINITY).locales, ["fr", "en", "de", "ja"]);
    assert.deepEqual(addLocale(table, "fr", Number.POSITIVE_INFINITY).locales, ["en", "de", "ja", "fr"]);
    assert.equal(addLocale(table, "zh-Hant-TW").entries, table.entries);
    throwsRule(() => addLocale(table, "de"), "duplicateLocale");
    throwsRule(() => addLocale(table, "DE"), "invalidLocale");
  });

  test("remove a locale with its texts, but never the source locale", () => {
    const table = fixture();
    const next = removeLocale(table, "de");
    assert.deepEqual(next.locales, ["en", "ja"]);
    assert.deepEqual(strings(next.entries[0]), { en: "Start", ja: "スタート" });
    assert.deepEqual(strings(next.entries[1]), { en: "Quit" });
    assert.equal(next.entries[2], table.entries[2]);
    assert.deepEqual(tableProblems(next), []);
    throwsRule(() => removeLocale(table, "en"), "removeSourceLocale");
    throwsRule(() => removeLocale(table, "fr"), "unknownLocale");
    const onlyLocales = { ...table, entries: [table.entries[2] as TranslationEntry] };
    assert.equal(removeLocale(onlyLocales, "ja").entries, onlyLocales.entries);
  });

  test("rename a locale with its texts, its place and its role as source", () => {
    const table = fixture();
    const de = renameLocale(table, "de", "de-AT");
    assert.deepEqual(de.locales, ["en", "de-AT", "ja"]);
    assert.deepEqual(Object.keys(de.entries[0]?.texts ?? {}), ["en", "de-AT", "ja"]);
    assert.equal(de.entries[0]?.texts["de-AT"]?.text, "Starten");
    assert.equal(de.entries[2], table.entries[2]);
    const en = renameLocale(table, "en", "en-GB");
    assert.equal(en.sourceLocale, "en-GB");
    assert.equal(en.entries[2]?.texts["en-GB"]?.text, "Hello 👋");
    assert.deepEqual(tableProblems(en), []);
    throwsRule(() => renameLocale(table, "fr", "fr-FR"), "unknownLocale");
    throwsRule(() => renameLocale(table, "de", "ja"), "duplicateLocale");
    throwsRule(() => renameLocale(table, "de", "German"), "invalidLocale");
  });

  test("rename a locale to correct its case, but not onto another locale in other case", () => {
    const table: TranslationTable = {
      sourceLocale: "pt-br",
      locales: ["en", "pt-br"],
      entries: [{ id: START, key: "a", texts: { "pt-br": { text: "Olá" } } }],
    };
    const corrected = renameLocale(table, "pt-br", "pt-BR");
    assert.equal(corrected.sourceLocale, "pt-BR");
    assert.deepEqual(corrected.locales, ["en", "pt-BR"]);
    assert.deepEqual(strings(corrected.entries[0]), { "pt-BR": "Olá" });
    assert.deepEqual(tableProblems(corrected), []);
    const two: TranslationTable = { sourceLocale: "en", locales: ["en", "pt-BR", "pt-PT"], entries: [] };
    throwsRule(() => renameLocale(two, "pt-PT", "pt-br"), "duplicateLocale");
  });

  test("change the source locale to one of the locales, rebasing the translations", () => {
    const table = fixture();
    const next = setSourceLocale(table, "ja");
    assert.equal(next.sourceLocale, "ja");
    assert.deepEqual(next.entries.map(strings), table.entries.map(strings));
    assert.deepEqual(tableProblems(next), []);
    assert.equal(next.entries[0]?.texts["de"]?.basis, textHash("スタート"));
    assert.equal(next.entries[0]?.texts["en"]?.basis, textHash("スタート"), "the old source becomes a current translation");
    assert.equal(next.entries[0]?.texts["ja"]?.basis, undefined);
    assert.equal(textState(next, next.entries[0] as TranslationEntry, "en"), "done");
    assert.equal(textState(next, next.entries[1] as TranslationEntry, "en"), "problem", "no source text in Japanese");
    throwsRule(() => setSourceLocale(table, "fr"), "unknownLocale");
  });

  test("keep an outdated translation outdated when the source locale changes, and drop earlier sources", () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de", "ja"],
      entries: [
        {
          id: START,
          key: "a",
          texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: FIRE }, ja: { text: "火", basis: OLD_FIRE } },
          earlierSources: { [OLD_FIRE]: "Fire" },
        },
      ],
    };
    const next = setSourceLocale(table, "de");
    const entry = next.entries[0] as TranslationEntry;
    assert.equal(entry.texts["ja"]?.basis, OLD_FIRE);
    assert.equal(textState(next, entry, "ja"), "outdated");
    assert.equal(entry.texts["en"]?.basis, textHash("Feuer"));
    assert.equal(entry.texts["de"]?.basis, undefined);
    assert.equal(Object.hasOwn(entry, "earlierSources"), false);
  });

  test("reject edits of unknown entries and locales", () => {
    const table = fixture();
    throwsRule(() => setText(table, id(99), "de", "x"), "unknownEntry");
    throwsRule(() => setText(table, START, "fr", "x"), "unknownLocale");
    throwsRule(() => setNote(table, id(99), "x"), "unknownEntry");
  });

  test("never modify their input", () => {
    const table = fixture();
    const frozen = deepFreeze(fixture());
    setText(frozen, START, "de", "x");
    setText(frozen, START, "de", "");
    setNote(frozen, START, "");
    renameKey(frozen, START, "b");
    insertEntry(frozen, START, "b", id(20));
    removeEntries(frozen, [START]);
    addLocale(frozen, "fr");
    removeLocale(frozen, "de");
    renameLocale(frozen, "en", "en-US");
    setSourceLocale(frozen, "ja");
    assert.deepEqual(frozen, table);
  });
});

describe("validateTable", () => {
  test("reports nothing for a valid table", () => {
    assert.deepEqual(validateTable(fixture()), []);
  });

  test("finds what a merge can produce, with paths into the content", () => {
    const table = fixture();
    const merged: TranslationTable = {
      ...table,
      locales: ["en", "de", "ja", "de", "EN"],
      sourceLocale: "fr",
      entries: [
        ...table.entries,
        { id: START, key: "menu.start", texts: { fr: { text: "Démarrer" } } },
        { id: "bad", key: "", texts: {} },
      ],
    };
    assert.deepEqual(tableProblems(merged), [
      { rule: "duplicateLocale", path: ["locales", 3], value: "de" },
      { rule: "invalidLocale", path: ["locales", 4], value: "EN" },
      { rule: "unknownSourceLocale", path: ["sourceLocale"], value: "fr" },
      { rule: "duplicateId", path: ["entries", 3, "id"], value: START },
      { rule: "duplicateKey", path: ["entries", { id: START }, "key"], value: "menu.start", keyProblem: "duplicate" },
      { rule: "unknownTextLocale", path: ["entries", { id: START }, "texts", "fr"], value: "fr" },
      { rule: "invalidId", path: ["entries", 4, "id"], value: "bad" },
      { rule: "invalidKey", path: ["entries", { id: "bad" }, "key"], value: "", keyProblem: "empty" },
    ]);
    const withoutLocales = tableProblems({ ...table, locales: [] }).map((problem) => problem.rule);
    const unknownTexts = Array.from({ length: 6 }, (): TableRule => "unknownTextLocale");
    assert.deepEqual(withoutLocales, ["noLocales", "unknownSourceLocale", ...unknownTexts]);
  });

  test("turns problems into messages, English by default", () => {
    const table = { ...fixture(), sourceLocale: "fr" };
    assert.deepEqual(validateTable(table), [
      { path: ["sourceLocale"], message: "The source locale fr is not one of the locales" },
    ]);
    assert.deepEqual(validateTable(table, (problem) => `${problem.rule}:${problem.value}`), [
      { path: ["sourceLocale"], message: "unknownSourceLocale:fr" },
    ]);
  });

  test("has an English message for every rule", () => {
    const rules: readonly TableRule[] = [
      "malformed", "noLocales", "invalidLocale", "duplicateLocale", "unknownSourceLocale", "invalidId", "duplicateId",
      "invalidKey", "duplicateKey", "unknownTextLocale", "invalidTextObject", "invalidHash", "basisOnSource",
      "invalidMaxLength", "invalidSpeaker", "unknownEntry", "unknownLocale", "removeSourceLocale", "ownedRow",
    ];
    const messages = rules.map((rule) => englishMessage({ rule, path: [], value: "x" }));
    assert.equal(new Set(messages).size, rules.length);
    for (const message of messages) {
      assert.match(message, /^[A-Z"]/);
    }
  });
});

describe("missing texts and progress", () => {
  test("count missing texts per locale and in all locales", () => {
    const table = fixture();
    assert.equal(missingCount(table, "en"), 0);
    assert.equal(missingCount(table, "de"), 2);
    assert.equal(missingCount(table, "ja"), 2);
    assert.equal(missingCount(table), 4);
    assert.equal(isMissing(table.entries[1] as TranslationEntry, "de"), true);
    assert.equal(isMissing(table.entries[0] as TranslationEntry, "de"), false);
    assert.equal(isMissing(table.entries[0] as TranslationEntry, "toString"), true);
  });

  test("list the entries with a missing text", () => {
    const table = fixture();
    assert.deepEqual(missingEntries(table, "de").map((entry) => entry.id), [QUIT, HELLO]);
    assert.deepEqual(missingEntries(table, "en"), []);
    assert.deepEqual(missingEntries(table).map((entry) => entry.id), [QUIT, HELLO]);
  });

  test("reject a locale the table does not have instead of counting every entry as missing", () => {
    const table = fixture();
    throwsRule(() => missingCount(table, "fr"), "unknownLocale");
    throwsRule(() => missingCount(table, "DE"), "unknownLocale");
    throwsRule(() => missingEntries(table, "fr"), "unknownLocale");
  });

  test("report progress like the server: per target locale, blank counted as missing", () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["de", "en", "ja"],
      entries: [
        { id: id(1), key: "a", texts: { en: { text: "A" }, de: { text: "A" }, ja: { text: "  " } } },
        { id: id(2), key: "b", texts: { en: { text: "B" }, de: { text: "B" } } },
        { id: id(3), key: "c", texts: { en: { text: "C" }, ja: { text: "シ" } } },
      ],
    };
    assert.deepEqual(progress(table), [
      { locale: "de", done: 2, total: 3, breakdown: { DONE: 2, MISSING: 1 } },
      { locale: "ja", done: 1, total: 3, breakdown: { DONE: 1, MISSING: 2 } },
    ]);
    assert.deepEqual(progress(emptyTable()), []);
    assert.deepEqual(progress({ sourceLocale: "en", locales: ["en", "fr"], entries: [] }), [
      { locale: "fr", done: 0, total: 0, breakdown: {} },
    ]);
  });
});

describe("text objects", () => {
  test("reads canonical text objects as they are, and drops false, empty and unreferenced values", () => {
    const content = statefulTable();
    assert.equal(parseTable(content), content);
    const raw = {
      sourceLocale: "en",
      locales: ["en", "de"],
      review: false,
      entries: [
        {
          id: START,
          key: "a",
          texts: {
            en: { text: "Fire!" },
            de: { text: "Feuer", basis: FIRE, draft: false, dismissed: [], returned: "", future: [1] },
          },
          speaker: "",
          earlierSources: { [OLD_FIRE]: "Fire" },
        },
        { id: QUIT, key: "b", texts: {}, earlierSources: {} },
      ],
    };
    const table = parseTable(raw);
    assert.equal(Object.hasOwn(table, "review"), false);
    assert.deepEqual(table.entries[0], {
      id: START,
      key: "a",
      texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: FIRE, future: [1] } },
    });
    assert.deepEqual(table.entries[1], { id: QUIT, key: "b", texts: {} });
    assert.deepEqual(parseTable({ ...raw, review: true }).review, true);
  });

  test("keeps unknown properties of a text, even one named __proto__", () => {
    const content: unknown = JSON.parse(
      `{"sourceLocale":"en","locales":["en"],"entries":[{"id":"${START}","key":"a",` +
        `"texts":{"en":{"text":"A","__proto__":{"p":1},"z":null}}}]}`,
    );
    const table = parseTable(content);
    const text = table.entries[0]?.texts["en"] as TranslationText;
    assert.equal(Object.getPrototypeOf(text), Object.prototype);
    assert.deepEqual(Object.getOwnPropertyDescriptor(text, "__proto__")?.value, { p: 1 });
    assert.equal(JSON.stringify(serializeTable(table)), JSON.stringify(content));
  });

  test("writes texts and entries in the server's property order", () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [
        {
          future: 1,
          earlierSources: { [OLD_FIRE]: "Fire" },
          maxLength: 12,
          speaker: "Mira",
          note: "n",
          texts: { de: { z: 1, returned: "r", dismissed: ["tags"], approved: FIRE, draft: true, basis: OLD_FIRE,
            text: "Feuer" }, en: { text: "Fire!" } },
          key: "a",
          id: START,
        },
      ],
      review: true,
    };
    const json = serializeTable(table);
    assert.deepEqual(Object.keys(json), ["sourceLocale", "locales", "entries", "review"]);
    const entry = (json["entries"] as Record<string, unknown>[])[0] ?? {};
    assert.deepEqual(Object.keys(entry), ["id", "key", "texts", "note", "speaker", "maxLength", "earlierSources",
      "future"]);
    const texts = entry["texts"] as Record<string, Record<string, unknown>>;
    assert.deepEqual(Object.keys(texts["de"] ?? {}), ["text", "basis", "draft", "approved", "dismissed", "returned",
      "z"]);
    assert.deepEqual(parseTable(JSON.parse(JSON.stringify(json))), parseTable(table));
  });

  test("validates hashes, speakers and maximum lengths", () => {
    assert.equal(isValidHash(FIRE), true);
    assert.equal(isValidHash(FIRE.toUpperCase()), false);
    assert.equal(isValidSpeaker("Mira"), true);
    assert.equal(isValidSpeaker("𠮷".repeat(100)), true);
    assert.equal(isValidSpeaker("𠮷".repeat(101)), false);
    assert.equal(isValidSpeaker(""), false);
    assert.equal(isValidSpeaker("a\u007fb"), false);
    for (const length of [1, 12, 10_000]) {
      assert.equal(isValidMaxLength(length), true, String(length));
    }
    for (const length of [0, -1, 10_001, 1.5, Number.NaN, Infinity]) {
      assert.equal(isValidMaxLength(length), false, String(length));
    }
  });
});

describe("states", () => {
  test("derives one state per text, in order of precedence", () => {
    const table = statefulTable();
    const [start, quit, fire] = table.entries as [TranslationEntry, TranslationEntry, TranslationEntry];
    assert.deepEqual(table.locales.map((locale) => textState(table, start, locale)), ["done", "done", "draft"]);
    assert.deepEqual(table.locales.map((locale) => textState(table, quit, locale)), ["done", "problem", "missing"]);
    assert.deepEqual(table.locales.map((locale) => textState(table, fire, locale)), ["done", "review", "outdated"]);
    assert.deepEqual(stateCounts(table, "de"), { missing: 0, outdated: 0, problem: 1, draft: 0, review: 1, done: 1 });
    assert.deepEqual(stateCounts(table, "ja"), { missing: 1, outdated: 1, problem: 0, draft: 1, review: 0, done: 0 });
    assert.equal(stateCounts(table, "de"), stateCounts(table, "de"), "remembered for the same table");
    assert.deepEqual(progress(table), [
      { locale: "de", done: 1, total: 3, breakdown: { PROBLEM: 1, IN_PROGRESS: 1, DONE: 1 } },
      { locale: "ja", done: 0, total: 3, breakdown: { MISSING: 1, ATTENTION: 1, IN_PROGRESS: 1 } },
    ]);
    assert.deepEqual(TEXT_STATES.map(progressState), ["MISSING", "ATTENTION", "PROBLEM", "IN_PROGRESS",
      "IN_PROGRESS", "DONE"]);
  });

  test("detects outdated translations by the hash of the source, and an unknown basis counts as current", () => {
    const state = (text: TranslationText, source = "Fire!"): string => {
      const table: TranslationTable = {
        sourceLocale: "en",
        locales: ["en", "de"],
        entries: [{ id: START, key: "a", texts: { en: { text: source }, de: text } }],
      };
      return textState(table, table.entries[0] as TranslationEntry, "de");
    };
    assert.equal(state({ text: "Feuer!", basis: FIRE }), "done");
    assert.equal(state({ text: "Feuer!", basis: OLD_FIRE }), "outdated");
    assert.equal(state({ text: "Feuer!", basis: FIRE }, "Fire! "), "outdated", "a trailing space is a change");
    assert.equal(state({ text: "Feuer!" }), "done");
    assert.equal(state({ text: "Feuer  ", basis: OLD_FIRE, draft: true }), "outdated", "before problem and draft");
    assert.equal(state({ text: "Feuer  ", basis: OLD_FIRE, draft: true }, "Fire"), "problem");
    assert.equal(state({ text: "Feuer", basis: FIRE }), "problem", "the exclamation mark is missing");
    assert.equal(state({ text: "Feuer", basis: FIRE, dismissed: ["punctuation"] }), "done");
    assert.equal(state({ text: "Feuer {x}", basis: FIRE, dismissed: ["placeholderExtra", "punctuation"] }), "problem",
      "an error cannot be dismissed");
    assert.equal(state({ text: "Feuer!" }, "\t"), "problem", "the source is blank");
  });

  test("checks a source text only for its length, as a warning", () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [{ id: START, key: "a", texts: { en: { text: "Too long" }, de: { text: "Zu" } }, maxLength: 3 }],
    };
    const entry = table.entries[0] as TranslationEntry;
    assert.deepEqual(textChecks(table, entry, "en"), [{ id: "maxLength", severity: "warning" }]);
    assert.equal(textState(table, entry, "en"), "problem");
    assert.equal(textState(table, entry, "de"), "done");
    const dismissed = dismissCheck(table, START, "en", "maxLength");
    assert.equal(textState(dismissed, dismissed.entries[0] as TranslationEntry, "en"), "done");
  });
});

describe("edits and their state", () => {
  test("an edited translation is written against the current source, unapproved and no longer sent back", () => {
    const table = statefulTable();
    const next = setText(table, START, "ja", "スタート！");
    const text = next.entries[0]?.texts["ja"];
    assert.deepEqual(text, { text: "スタート！", basis: START_HASH, origin: "vendor" });
    const edited = setText(table, START, "de", "Los");
    assert.deepEqual(edited.entries[0]?.texts["de"], { text: "Los", basis: START_HASH });
    assert.equal(textState(edited, edited.entries[0] as TranslationEntry, "de"), "review");
    const draft = setText(table, QUIT, "ja", "終", { draft: true });
    assert.deepEqual(draft.entries[1]?.texts["ja"], { text: "終", basis: textHash("Quit"), draft: true });
    assert.equal(setText(table, START, "ja", "スタート", { draft: false }), table, "the same text is no edit");
  });

  test("the next edit clears the reason a reviewer gave, and keeps dismissed warnings", () => {
    const table = returnText(statefulTable(), FIRE_ID, "de", "Mira shouts this");
    const returned = table.entries[2]?.texts["de"];
    assert.deepEqual(returned, { text: "Feuer", basis: FIRE, draft: true, dismissed: ["punctuation"],
      returned: "Mira shouts this" });
    assert.equal(textState(table, table.entries[2] as TranslationEntry, "de"), "draft");
    assert.equal(confirmText(table, FIRE_ID, "de").entries[2]?.texts["de"]?.returned, "Mira shouts this",
      "confirming is no edit");
    const edited = setText(table, FIRE_ID, "de", "Feuer frei", { draft: true });
    assert.deepEqual(edited.entries[2]?.texts["de"], { text: "Feuer frei", basis: FIRE, draft: true,
      dismissed: ["punctuation"] });
    assert.equal(returnText(table, FIRE_ID, "de", "Mira shouts this"), table);
    assert.equal(returnText(statefulTable(), START, "de", "").entries[0]?.texts["de"]?.returned, undefined);
  });

  test("an edited source outdates its translations, keeps the old source for them, and editing back restores", () => {
    const table = statefulTable();
    const changed = setText(table, QUIT, "en", "Leave");
    const quit = changed.entries[1] as TranslationEntry;
    assert.equal(quit.texts["de"]?.basis, textHash("Quit"), "an unknown basis counts as the old source");
    assert.equal(textState(changed, quit, "de"), "outdated");
    assert.deepEqual(quit.earlierSources, { [textHash("Quit")]: "Quit" });
    const back = setText(changed, QUIT, "en", "Quit");
    assert.equal(textState(back, back.entries[1] as TranslationEntry, "de"), "problem", "current again");
    assert.equal(Object.hasOwn(back.entries[1] ?? {}, "earlierSources"), false);
    const fire = setText(table, FIRE_ID, "en", "Fire!!");
    assert.deepEqual(fire.entries[2]?.earlierSources, { [OLD_FIRE]: "Fire", [FIRE]: "Fire!" });
    const removed = setText(table, START, "en", "");
    assert.equal(textState(removed, removed.entries[0] as TranslationEntry, "de"), "problem");
  });

  test("confirming makes a draft and an outdated translation current; approving also voids nothing else", () => {
    const table = statefulTable();
    const confirmed = confirmText(table, FIRE_ID, "ja");
    assert.deepEqual(confirmed.entries[2]?.texts["ja"], { text: "火を灯せ", basis: FIRE });
    assert.equal(Object.hasOwn(confirmed.entries[2] ?? {}, "earlierSources"), false, "no longer referenced");
    assert.equal(confirmText(confirmed, FIRE_ID, "ja"), confirmed);
    const fromDraft = confirmText(table, START, "ja");
    assert.equal(fromDraft.entries[0]?.texts["ja"]?.draft, undefined);
    const approved = approveText(table, FIRE_ID, "de");
    assert.deepEqual(approved.entries[2]?.texts["de"], { text: "Feuer", basis: FIRE,
      approved: textHash("Feuer"), dismissed: ["punctuation"] });
    assert.equal(textState(approved, approved.entries[2] as TranslationEntry, "de"), "done");
    assert.equal(approveText(approved, FIRE_ID, "de"), approved);
    assert.equal(confirmText(table, QUIT, "ja"), table, "nothing to confirm in a missing text");
  });

  test("dismisses warnings per text and takes a dismissal back", () => {
    const table = statefulTable();
    const dismissed = dismissCheck(table, QUIT, "de", "whitespace");
    assert.deepEqual(dismissed.entries[1]?.texts["de"]?.dismissed, ["whitespace"]);
    assert.equal(textState(dismissed, dismissed.entries[1] as TranslationEntry, "de"), "problem", "doubleSpace too");
    const both = dismissCheck(dismissed, QUIT, "de", "doubleSpace");
    assert.equal(textState(both, both.entries[1] as TranslationEntry, "de"), "review");
    assert.equal(dismissCheck(both, QUIT, "de", "doubleSpace"), both);
    const back = dismissCheck(dismissCheck(both, QUIT, "de", "doubleSpace", false), QUIT, "de", "whitespace", false);
    assert.deepEqual(back.entries[1]?.texts["de"], { text: "Beenden  " });
  });

  test("keeps the translations written against the previous source after a typo fix", () => {
    const table = statefulTable();
    const fixed = setText(table, START, "en", "Start ");
    assert.equal(textState(fixed, fixed.entries[0] as TranslationEntry, "de"), "outdated");
    const kept = keepTranslations(fixed, START, "Start");
    const entry = kept.entries[0] as TranslationEntry;
    assert.equal(entry.texts["de"]?.basis, textHash("Start "));
    assert.equal(textState(kept, entry, "de"), "problem", "the trailing space now differs");
    assert.equal(Object.hasOwn(entry, "earlierSources"), false);
    assert.equal(keepTranslations(kept, START, "Start"), kept);
    assert.equal(keepTranslations(table, START, "Start"), table);
  });

  test("set speakers, maximum lengths and reviews, and reject bad ones", () => {
    const table = statefulTable();
    assert.equal(setSpeaker(table, START, "Ansager").entries[0]?.speaker, "Ansager");
    assert.equal(Object.hasOwn(setSpeaker(table, FIRE_ID, "").entries[2] ?? {}, "speaker"), false);
    assert.equal(setSpeaker(table, FIRE_ID, "Mira"), table);
    throwsRule(() => setSpeaker(table, START, "a\nb"), "invalidSpeaker");
    assert.equal(setMaxLength(table, QUIT, 40).entries[1]?.maxLength, 40);
    assert.equal(Object.hasOwn(setMaxLength(table, START, undefined).entries[0] ?? {}, "maxLength"), false);
    assert.equal(setMaxLength(table, START, 12), table);
    throwsRule(() => setMaxLength(table, START, 0), "invalidMaxLength");
    throwsRule(() => setMaxLength(table, START, 2.5), "invalidMaxLength");
    assert.equal(Object.hasOwn(setReview(table, false), "review"), false);
    assert.equal(setReview(table, true), table);
    const reviewed = setReview(fixture(), true);
    assert.equal(reviewed.review, true);
    assert.equal(textState(reviewed, reviewed.entries[0] as TranslationEntry, "de"), "review");
  });

  test("removing a locale drops the earlier sources only its texts referred to", () => {
    const next = removeLocale(statefulTable(), "ja");
    assert.equal(Object.hasOwn(next.entries[2] ?? {}, "earlierSources"), false);
    assert.deepEqual(tableProblems(next), []);
  });

  test("never modify their input", () => {
    const table = statefulTable();
    const frozen = deepFreeze(statefulTable());
    setText(frozen, START, "en", "x");
    setText(frozen, QUIT, "ja", "x", { draft: true });
    confirmText(frozen, FIRE_ID, "ja");
    approveText(frozen, FIRE_ID, "de");
    returnText(frozen, START, "de", "why");
    dismissCheck(frozen, QUIT, "de", "whitespace");
    keepTranslations(setText(frozen, START, "en", "x"), START, "Start");
    setSpeaker(frozen, START, "x");
    setMaxLength(frozen, START, 3);
    setReview(frozen, false);
    setSourceLocale(frozen, "de");
    removeLocale(frozen, "ja");
    assert.deepEqual(frozen, table);
  });
});

describe("properties", () => {
  test("serializing and parsing random tables gives them back", () => {
    const random = prng(0x5eed);
    for (let round = 0; round < 300; round++) {
      const table = randomTable(random);
      assert.deepEqual(tableProblems(table), [], `round ${round}`);
      const json = serializeTable(table);
      const parsed = parseTable(JSON.parse(JSON.stringify(json)));
      assert.deepEqual(parsed, table, `round ${round}`);
      assert.deepEqual(serializeTable(parsed), json, `round ${round}`);
      assert.equal(JSON.stringify(serializeTable(parsed)), JSON.stringify(json), `round ${round}`);
    }
  });

  test("random edits keep every rule, the input and the agreement of progress and missing counts", () => {
    const random = prng(0xc0ffee);
    for (let round = 0; round < 60; round++) {
      let table = randomTable(random);
      let nextId = 10_000;
      for (let step = 0; step < 40; step++) {
        const before = JSON.stringify(serializeTable(table));
        const next = randomEdit(table, random, () => id(nextId++));
        assert.equal(JSON.stringify(serializeTable(table)), before, "the input changed");
        assert.deepEqual(tableProblems(next), [], `round ${round}, step ${step}`);
        assert.deepEqual(parseTable(JSON.parse(JSON.stringify(serializeTable(next)))), next);
        for (const item of progress(next)) {
          const counts = stateCounts(next, item.locale);
          assert.equal(Object.values(counts).reduce((sum, count) => sum + count, 0), item.total);
          assert.equal(Object.values(item.breakdown).reduce((sum, count) => sum + count, 0), item.total);
          assert.equal(counts.missing, missingCount(next, item.locale));
          assert.equal(counts.done, item.done);
        }
        for (const entry of next.entries) {
          assert.deepEqual(Object.keys(entry.earlierSources ?? {}).sort(), referencedEarlierSources(next, entry));
        }
        assert.equal(missingCount(next), next.locales.reduce((sum, locale) => sum + missingCount(next, locale), 0));
        table = next;
      }
    }
  });

  test("setting a text and then the old one gives the texts back, and every other entry unchanged", () => {
    const random = prng(7);
    for (let round = 0; round < 200; round++) {
      const table = randomTable(random);
      const entry = table.entries[Math.floor(random() * table.entries.length)];
      if (entry === undefined) {
        continue;
      }
      const locale = pick(random, table.locales);
      const old = textOf(entry, locale) ?? "";
      const back = setText(setText(table, entry.id, locale, randomText(random) + "x"), entry.id, locale, old);
      assert.deepEqual(back.entries.map(strings), table.entries.map(strings));
      assert.equal(back.entries.every((each, index) => each === table.entries[index] || each.id === entry.id), true);
    }
  });

  test("editing a source text and back gives every translation its state back", () => {
    const random = prng(11);
    for (let round = 0; round < 200; round++) {
      const table = randomTable(random);
      const entry = table.entries[Math.floor(random() * table.entries.length)];
      const old = entry === undefined ? undefined : textOf(entry, table.sourceLocale);
      if (entry === undefined || old === undefined) {
        continue;
      }
      const changed = setText(table, entry.id, table.sourceLocale, old + "!");
      const back = setText(changed, entry.id, table.sourceLocale, old);
      const states = (each: TranslationTable): string[] =>
        each.locales.map((locale) => textState(each, entryById(each, entry.id) as TranslationEntry, locale));
      assert.deepEqual(states(back), states(table), `round ${round}`);
      assert.deepEqual(referencedEarlierSources(back, entryById(back, entry.id) as TranslationEntry),
        Object.keys(entryById(back, entry.id)?.earlierSources ?? {}).sort());
      for (const locale of table.locales) {
        const before = textState(table, entry, locale);
        const after = textState(changed, entryById(changed, entry.id) as TranslationEntry, locale);
        if (locale !== table.sourceLocale && before !== "missing" && before !== "problem") {
          assert.equal(after, "outdated", `round ${round}, ${locale} was ${before}`);
        }
      }
    }
  });

  test("an approval holds only for the approved text, whatever changes it", () => {
    const random = prng(99);
    for (let round = 0; round < 200; round++) {
      const table = setReview(randomTable(random), true);
      const entry = table.entries[Math.floor(random() * table.entries.length)];
      const locale = pick(random, table.locales);
      if (entry === undefined || locale === table.sourceLocale || isMissing(entry, locale)) {
        continue;
      }
      const approved = approveText(table, entry.id, locale);
      const text = entryById(approved, entry.id)?.texts[locale] as TranslationText;
      assert.equal(isApproved(text), true);
      const merged: TranslationText = { ...text, text: text.text + randomText(random) + "x" };
      assert.equal(isApproved(merged), false, "a change from somewhere else voids it too");
      const edited = setText(approved, entry.id, locale, merged.text);
      assert.equal(entryById(edited, entry.id)?.texts[locale]?.approved, undefined);
      assert.notEqual(textState(edited, entryById(edited, entry.id) as TranslationEntry, locale), "done");
    }
  });
});

describe("speaker references", () => {
  test("reads the speaker document beside the typed speaker and keeps the stored field through a round trip", () => {
    const stored = {
      sourceLocale: "en",
      locales: ["en"],
      entries: [
        { id: id(1), key: "line.a", texts: { en: { text: "Hi" } }, speaker: "Mira", owner: { module: "acme" }, speakerRef: { speaker: { document: "char-mira" } }, later: 1 },
        { id: id(2), key: "line.b", texts: { en: { text: "Ho" } }, speaker: "Bram" },
        { id: id(3), key: "line.c", texts: { en: { text: "He" } }, speakerRef: "char-old" },
      ],
    };
    const [first, second, third] = parseTable(stored).entries;
    assert.ok(first !== undefined && second !== undefined && third !== undefined);

    assert.equal(speakerRefOf(first), "char-mira");
    assert.equal(first.speaker, "Mira");
    assert.equal(speakerRefOf(second), null);
    assert.equal(speakerRefOf(third), null);
    const [written] = serializeTable(parseTable(stored))["entries"] as Record<string, unknown>[];
    assert.deepEqual(Object.keys(written ?? {}), ["id", "key", "texts", "speaker", "owner", "speakerRef", "later"]);
  });
});

describe("timing", () => {
  /** The size the editor has to stay quick at. */
  const LARGE = 5000;
  /** How many times larger the large table is than the small one its cost is compared with. */
  const SCALE = 32;
  /** The size of the small table. */
  const SMALL = Math.round(LARGE / SCALE);
  /**
   * How much longer an operation may take on the large table than on the small one: five times the growth in size.
   * Linear work grows about 32-fold and `n log n` work about 50-fold; a heavily loaded machine, whose caches other
   * processes contend for, stretches the large side by up to about three times more. Quadratic work grows about
   * 1,000-fold and fails, and so does work that is quadratic only in part, such as a linear scan per entry that stops
   * halfway on average.
   */
  const MAX_GROWTH = 5 * SCALE;

  test("handles 5,000 entries in five locales without growing faster than the table", (context) => {
    const small = timingTable(SMALL);
    const large = timingTable(LARGE);
    const smallText = JSON.stringify(serializeTable(small));
    const largeText = JSON.stringify(serializeTable(large));
    type Operation = (table: TranslationTable, text: string, size: number) => unknown;
    const operations: readonly (readonly [string, Operation])[] = [
      ["parseTable (JSON.parse included)", (_table, text) => parseTable(JSON.parse(text))],
      ["serializeTable", (table) => serializeTable(table)],
      ["setText on the last entry", (table, _text, size) => setText(table, id(size), "de", "Neu")],
      ["renameKey with its duplicate check", (table, _text, size) => renameKey(table, id(size), "renamed.key")],
      ["insertEntry in the middle", (table, _text, size) =>
        insertEntry(table, id(Math.ceil(size / 2)), "new.key", id(99_999))],
      ["tableProblems", (table) => tableProblems(table)],
      ["missingCount over all locales", (table) => missingCount(table)],
      ["progress of a table not counted before", (table) => progress({ ...table })],
    ];
    const tooSteep: string[] = [];
    for (const [label, operation] of operations) {
      const { growth, fastest } = growthBetween(
        () => operation(small, smallText, SMALL),
        () => operation(large, largeText, LARGE),
      );
      context.diagnostic(`${label}: ${fastest.toFixed(3)} ms at ${LARGE}, ${growth.toFixed(1)}× the time at ${SMALL}`);
      if (growth > MAX_GROWTH) {
        tooSteep.push(`${label} grows ${growth.toFixed(1)}×`);
      }
    }
    context.diagnostic(`JSON size: ${(largeText.length / 1024).toFixed(0)} KiB`);
    assert.deepEqual(tooSteep, [], `${SCALE} times the entries may cost at most ${MAX_GROWTH} times the time`);
  });
});

/**
 * Builds the table of the timing test: five locales, about one text in seven missing, a note on every third entry,
 * and keys in fifty groups.
 *
 * @param size - the number of entries
 * @returns the table
 */
function timingTable(size: number): TranslationTable {
  const locales = ["en", "de", "ja", "fr", "pt-BR"];
  const entries: TranslationEntry[] = [];
  for (let index = 0; index < size; index++) {
    const texts: Record<string, TranslationText> = {};
    locales.forEach((locale, position) => {
      if ((index + position) % 7 !== 0) {
        texts[locale] = { text: `Text ${index} in ${locale} – ü 日本 👋` };
      }
    });
    const note = index % 3 === 0 ? { note: "n" } : {};
    entries.push({ id: id(index + 1), key: `group${index % 50}.key${index}`, texts, ...note });
  }
  return { sourceLocale: "en", locales, entries };
}

/**
 * Freezes an object and everything it holds.
 *
 * @typeParam T - the object's type
 * @param value - the object
 * @returns the object
 */
function deepFreeze<T>(value: T): T {
  if (typeof value === "object" && value !== null) {
    for (const each of Object.values(value)) {
      deepFreeze(each);
    }
    Object.freeze(value);
  }
  return value;
}

/**
 * Makes a seeded pseudo-random number generator (mulberry32), so every run tests the same cases.
 *
 * @param seed - the seed
 * @returns a function that returns numbers in [0, 1)
 */
function prng(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Picks an element of a non-empty list.
 *
 * @typeParam T - the element type
 * @param random - the generator
 * @param items - the list
 * @returns the element
 */
function pick<T>(random: () => number, items: readonly T[]): T {
  return items[Math.floor(random() * items.length)] as T;
}

/** Locales the generator picks from. */
const LOCALES = ["en", "de", "ja", "fr", "pt-BR", "zh-Hant-TW", "es-419", "yue"];

/** Text fragments the generator joins: ASCII, non-ASCII, surrogate pairs, white space and JSON's special characters. */
const FRAGMENTS = [
  "a", "Start", " ", "\u00A0", "\u3000", "ü", "日本語", "👋", "𝄞", "\n", "\t", '"', "\\", "{", "<b>", "\u2028",
];

/**
 * Makes a random text, possibly blank and rarely empty.
 *
 * @param random - the generator
 * @returns the text
 */
function randomText(random: () => number): string {
  let text = "";
  const length = Math.floor(random() * 5);
  for (let index = 0; index < length; index++) {
    text += pick(random, FRAGMENTS);
  }
  return text;
}

/**
 * Makes a random key that is valid, up to 200 characters.
 *
 * @param random - the generator
 * @param index - a number that makes the key unique
 * @returns the key
 */
function randomKey(random: () => number, index: number): string {
  const base = `${pick(random, ["menu", "dialog:mira", "ui/hud", "a_b-c"])}.${index}`;
  return random() < 0.05 ? base + "k".repeat(MAX_KEY_LENGTH - base.length) : base;
}

/**
 * Makes a random valid table in canonical form, with unknown properties now and then.
 *
 * @param random - the generator
 * @returns the table
 */
function randomTable(random: () => number): TranslationTable {
  const locales = LOCALES.filter(() => random() < 0.5);
  if (locales.length === 0) {
    locales.push("en");
  }
  const entries: TranslationEntry[] = [];
  const count = Math.floor(random() * 12);
  for (let index = 0; index < count; index++) {
    const texts: Record<string, TranslationText> = {};
    for (const locale of locales) {
      const text = randomText(random);
      if (text !== "" && random() < 0.7) {
        texts[locale] = { text };
      }
    }
    const sourceLocale = locales[0] as string;
    const source = texts[sourceLocale]?.text;
    for (const [locale, text] of Object.entries(texts)) {
      if (locale === sourceLocale) {
        continue;
      }
      const basis = source === undefined || random() < 0.2 ? undefined : random() < 0.8 ? textHash(source) : OLD_FIRE;
      texts[locale] = {
        ...text,
        ...(basis === undefined ? {} : { basis }),
        ...(random() < 0.2 ? { draft: true as const } : {}),
        ...(random() < 0.3 ? { approved: textHash(random() < 0.7 ? text.text : "other") } : {}),
        ...(random() < 0.2 ? { dismissed: [pick(random, ["punctuation", "whitespace", "future"])] } : {}),
        ...(random() < 0.1 ? { returned: "Please check" } : {}),
        ...(random() < 0.1 ? { origin: { tool: "memory" } } : {}),
      };
    }
    const outdated = Object.values(texts).some((text) => text.basis === OLD_FIRE);
    const note = randomText(random);
    entries.push({
      id: id(index + 1),
      key: randomKey(random, index),
      texts,
      ...(note !== "" && random() < 0.4 ? { note } : {}),
      ...(outdated ? { earlierSources: { [OLD_FIRE]: "Fire" } } : {}),
      ...(random() < 0.2 ? { speaker: "Mira" } : {}),
      ...(random() < 0.2 ? { maxLength: 1 + Math.floor(random() * 20) } : {}),
      ...(random() < 0.2 ? { future: { level: index, tags: ["x", null, true, 1.5] } } : {}),
    });
  }
  return {
    sourceLocale: locales[0] as string,
    locales,
    entries,
    ...(random() < 0.3 ? { review: true as const } : {}),
    ...(random() < 0.3 ? { glossary: [{ term: randomText(random) }] } : {}),
  };
}

/**
 * Applies one random valid edit.
 *
 * @param table - the table
 * @param random - the generator
 * @param nextId - makes a fresh entry id
 * @returns the edited table
 */
function randomEdit(table: TranslationTable, random: () => number, nextId: () => string): TranslationTable {
  const entry = table.entries.length === 0 ? undefined : pick(random, table.entries);
  const choice = Math.floor(random() * 17);
  if (entry === undefined || choice === 0) {
    const key = `new.${nextId()}`.replace(/[^A-Za-z0-9._:/-]/g, "");
    return insertEntry(table, entry === undefined ? null : entry.id, key, nextId());
  }
  switch (choice) {
    case 1:
      return setText(table, entry.id, pick(random, table.locales), randomText(random));
    case 2:
      return setNote(table, entry.id, randomText(random));
    case 3:
      return renameKey(table, entry.id, `renamed.${Math.floor(random() * 1e9)}`);
    case 4:
      return removeEntries(table, [entry.id]);
    case 5: {
      const free = LOCALES.filter((locale) => localeProblem(table, locale) === null);
      const index = Math.floor(random() * (table.locales.length + 1));
      return free.length === 0 ? table : addLocale(table, pick(random, free), index);
    }
    case 6: {
      const removable = table.locales.filter((locale) => locale !== table.sourceLocale);
      return removable.length === 0 ? table : removeLocale(table, pick(random, removable));
    }
    case 7:
      return setSourceLocale(table, pick(random, table.locales));
    case 9:
      return setText(table, entry.id, pick(random, table.locales), randomText(random), { draft: true });
    case 10:
      return confirmText(table, entry.id, pick(random, table.locales));
    case 11:
      return approveText(table, entry.id, pick(random, table.locales));
    case 12:
      return returnText(table, entry.id, pick(random, table.locales), random() < 0.5 ? "" : "Too long");
    case 13:
      return dismissCheck(table, entry.id, pick(random, table.locales), pick(random, ["punctuation", "whitespace"]),
        random() < 0.7);
    case 14:
      return keepTranslations(table, entry.id, "Fire");
    case 15:
      return setSpeaker(setMaxLength(table, entry.id, random() < 0.5 ? undefined : 5), entry.id,
        random() < 0.5 ? "" : "Mira");
    case 16:
      return setReview(table, random() < 0.5);
    default: {
      const free = LOCALES.filter((locale) => localeProblem(table, locale) === null);
      return free.length === 0 ? table : renameLocale(table, pick(random, table.locales), pick(random, free));
    }
  }
}
