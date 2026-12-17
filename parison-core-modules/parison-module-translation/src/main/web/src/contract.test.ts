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
 * Tests of the contract between the UI and the Java side of the module, on the fixtures in
 * `src/test/resources/contract`: the golden `table.json` the Java codec writes, the key, locale, speaker, hash and
 * table rules of `rules.json`, the hashes of `hashes.json`, the checks of `checks.json` and the migrated version 1
 * table, which the Java tests check as well. Also checks the module definition the bundle's entry exports.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { ContentContext } from "@parison/module-sdk";

import { CHECKS, checkSource, checkTarget } from "./checks.ts";
import type { CheckFinding } from "./checks.ts";
import { isValidHash, textHash } from "./hash.ts";
import { ACTIVITIES, QUEUES, workCounts } from "./editor/work/queues.ts";
import definition from "./index.ts";
import { progress, textState } from "./states.ts";
import {
  TableRuleError,
  isValidKey,
  isValidLocale,
  isValidSpeaker,
  parseTable,
  serializeTable,
  tableProblems,
} from "./table.ts";
import type { TableRule, TranslationTable } from "./table.ts";

/** One key or locale of `rules.json`. */
interface ValueRule {
  /** The key or locale. */
  readonly value: string;
  /** Whether it is valid. */
  readonly valid: boolean;
}

/** One stored table of `rules.json`, which breaks exactly one rule. */
interface TableCase {
  /** The rule it breaks, the one reading reports. */
  readonly rule: TableRule;
  /**
   * The rules that breaking {@link TableCase.rule} breaks as well, whatever the content: a table without locales
   * cannot list its source locale.
   */
  readonly implies?: readonly TableRule[];
  /** What is wrong with it, for the test output. */
  readonly case: string;
  /** The stored content. */
  readonly content: unknown;
}

/** The content of `rules.json`. */
interface Rules {
  /** The key cases. */
  readonly keys: readonly ValueRule[];
  /** The locale cases. */
  readonly locales: readonly ValueRule[];
  /** The speaker cases. */
  readonly speakers: readonly ValueRule[];
  /** The hash cases. */
  readonly hashes: readonly ValueRule[];
  /** The table cases. */
  readonly tables: readonly TableCase[];
}

/** One case of `hashes.json`. */
interface HashCase {
  /** What the case is about, for the test output. */
  readonly case: string;
  /** The text. */
  readonly text: string;
  /** Its hash. */
  readonly hash: string;
}

/** One case of `checks.json`. */
interface CheckCase {
  /** What the case is about, for the test output. */
  readonly case: string;
  /** The source text, `null` when the entry has none. */
  readonly source: string | null;
  /** The text to check. */
  readonly text: string;
  /** The maximum length, if the entry has one. */
  readonly maxLength?: number;
  /** `true` when the text is itself the source text. */
  readonly isSource?: true;
  /** The findings in order. */
  readonly findings: readonly CheckFinding[];
}

/** The rules a stored table can break, the ones the Java side checks as well. */
const CONTENT_RULES: ReadonlySet<TableRule> = new Set<TableRule>([
  "malformed",
  "noLocales",
  "invalidLocale",
  "duplicateLocale",
  "unknownSourceLocale",
  "invalidId",
  "duplicateId",
  "invalidKey",
  "duplicateKey",
  "unknownTextLocale",
  "invalidTextObject",
  "invalidHash",
  "basisOnSource",
  "invalidMaxLength",
  "invalidSpeaker",
]);

/**
 * Reads a fixture of the contract directory.
 *
 * @param name - the file name
 * @returns the parsed JSON
 */
function fixture(name: string): unknown {
  return JSON.parse(readFileSync(new URL(`../../../test/resources/contract/${name}`, import.meta.url), "utf8"));
}

/** The golden table the Java codec writes. */
const TABLE_JSON = fixture("table.json") as Record<string, unknown>;

/** The shared rules. */
const RULES = fixture("rules.json") as Rules;

describe("golden table", () => {
  test("reads and writes back exactly what the Java codec writes, in its property order", () => {
    const written = serializeTable(parseTable(structuredClone(TABLE_JSON)));

    assert.deepStrictEqual(written, TABLE_JSON);
    assert.equal(JSON.stringify(written), JSON.stringify(TABLE_JSON));
  });

  test("keeps unknown fields injected into the table and into an entry", () => {
    const content = structuredClone(TABLE_JSON);
    content["futureTable"] = { level: [1, "two", null, { deep: true }] };
    const entries = content["entries"] as Record<string, unknown>[];
    const last = entries[entries.length - 1];
    assert.ok(last !== undefined);
    last["futureEntry"] = ["kept", 2.5];

    const written = serializeTable(parseTable(structuredClone(content)));

    assert.deepStrictEqual(written, content);
    assert.deepStrictEqual(written["futureTable"], { level: [1, "two", null, { deep: true }] });
  });

  test("has no empty text and no empty note, which reading would drop", () => {
    const table = parseTable(structuredClone(TABLE_JSON));

    for (const entry of table.entries) {
      assert.notEqual(entry.note, "");
      assert.ok(Object.values(entry.texts).every((text) => text.text !== ""), entry.key);
    }
  });
});

describe("golden table states", () => {
  test("derives the states and the progress the Java side derives", () => {
    const table = parseTable(structuredClone(TABLE_JSON));
    const [start, long, intro, blank] = table.entries;
    assert.ok(start !== undefined && long !== undefined && intro !== undefined && blank !== undefined);

    assert.deepEqual(
      table.locales.map((locale) => textState(table, start, locale)),
      ["done", "done", "draft", "review", "outdated"],
    );
    assert.deepEqual(
      table.locales.map((locale) => textState(table, long, locale)),
      ["done", "missing", "review", "missing", "missing"],
    );
    assert.ok(table.locales.every((locale) => textState(table, intro, locale) === "missing"));
    assert.deepEqual(
      table.locales.map((locale) => textState(table, blank, locale)),
      ["missing", "problem", "missing", "missing", "problem"],
    );
    assert.deepEqual(progress(table), [
      { locale: "de", done: 1, total: 4, breakdown: { MISSING: 2, PROBLEM: 1, DONE: 1 } },
      { locale: "ja", done: 0, total: 4, breakdown: { MISSING: 2, IN_PROGRESS: 2 } },
      { locale: "pt-BR", done: 0, total: 4, breakdown: { MISSING: 3, IN_PROGRESS: 1 } },
      { locale: "zh-Hant-TW", done: 0, total: 4, breakdown: { MISSING: 2, ATTENTION: 1, PROBLEM: 1 } },
    ]);
  });
});

describe("migrated version 1 table", () => {
  test("reads and writes back exactly what the Java fix makes of the version 1 table", () => {
    const migrated = fixture("table-v1-migrated.json") as Record<string, unknown>;
    const table = parseTable(structuredClone(migrated));

    assert.equal(table.entries.length, 7);
    assert.deepEqual(Object.keys(table.entries[4]?.texts ?? {}), ["en", "de"], "the empty pt-BR text is dropped");
    const written = serializeTable(table);
    const expected = structuredClone(migrated);
    const entries = expected["entries"] as { texts?: Record<string, unknown> }[];
    delete entries[4]?.texts?.["pt-BR"];
    const withoutTexts = entries[6] as Record<string, unknown>;
    withoutTexts["texts"] = {};
    assert.equal(JSON.stringify(written), JSON.stringify(expected));
  });
});

describe("shared hashes and checks", () => {
  test("every text of hashes.json has the hash the file says", () => {
    const cases = (fixture("hashes.json") as { hashes: readonly HashCase[] }).hashes;
    assert.ok(cases.length > 20);
    for (const each of cases) {
      assert.equal(textHash(each.text), each.hash, each.case);
    }
  });

  test("every case of checks.json has exactly the findings the file says, in order", () => {
    const cases = (fixture("checks.json") as { checks: readonly CheckCase[] }).checks;
    const seen = new Set<string>();
    for (const each of cases) {
      const findings =
        each.isSource === true
          ? checkSource(each.text, each.maxLength)
          : checkTarget(each.source ?? undefined, each.text, each.maxLength);
      assert.deepEqual(findings, each.findings, each.case);
      each.findings.forEach((finding) => seen.add(finding.id));
    }
    assert.deepEqual(seen, new Set(CHECKS.map((check) => check.id)));
  });
});

describe("shared rules", () => {
  test("every speaker is valid or invalid as the file says", () => {
    for (const rule of RULES.speakers) {
      assert.equal(isValidSpeaker(rule.value), rule.valid, `speaker ${JSON.stringify(rule.value)}`);
    }
  });

  test("every hash is valid or invalid as the file says", () => {
    for (const rule of RULES.hashes) {
      assert.equal(isValidHash(rule.value), rule.valid, `hash ${JSON.stringify(rule.value)}`);
    }
  });

  test("every key is valid or invalid as the file says", () => {
    for (const rule of RULES.keys) {
      assert.equal(isValidKey(rule.value), rule.valid, `key ${JSON.stringify(rule.value)}`);
    }
  });

  test("every locale is valid or invalid as the file says", () => {
    for (const rule of RULES.locales) {
      assert.equal(isValidLocale(rule.value), rule.valid, `locale ${JSON.stringify(rule.value)}`);
    }
  });

  test("every table fails to read with the one rule it breaks", () => {
    for (const rule of RULES.tables) {
      assert.throws(
        () => parseTable(structuredClone(rule.content)),
        (error: unknown) => error instanceof TableRuleError && error.rule === rule.rule,
        rule.case,
      );
    }
  });

  test("every well-formed table breaks exactly its one rule, whatever order the checks run in", () => {
    for (const rule of RULES.tables.filter((candidate) => candidate.rule !== "malformed")) {
      const found = new Set(tableProblems(rule.content as TranslationTable).map((problem) => problem.rule));

      assert.deepStrictEqual(found, new Set([rule.rule, ...(rule.implies ?? [])]), rule.case);
    }
  });

  test("the file has a case for every rule of a stored table, and for no other", () => {
    assert.deepStrictEqual(new Set(RULES.tables.map((rule) => rule.rule)), CONTENT_RULES);
  });
});

describe("module definition", () => {
  test("offers one view of the module's table type, which reads content with the contract's parser", () => {
    assert.equal(definition.id, "core.translation");
    assert.equal(definition.views.length, 1);
    const view = definition.views[0];
    assert.ok(view !== undefined);
    assert.equal(view.documentType.module, "core.translation");
    assert.equal(view.documentType.name, "table");
    const parse = view.documentType.options.parse;
    assert.ok(parse !== undefined);
    assert.deepStrictEqual(parse(structuredClone(TABLE_JSON)), parseTable(structuredClone(TABLE_JSON)));
    const context: ContentContext = { language: "en" };
    assert.deepStrictEqual(view.documentType.options.validate?.(parseTable(structuredClone(TABLE_JSON)), context), []);
  });
});

/** The work queues the Java module declares and the work it reports for the golden table. */
interface Work {
  readonly queues: readonly { readonly id: string; readonly state: string; readonly activities: readonly string[]; readonly exclusive?: boolean }[];
  readonly work: readonly { readonly queue: string; readonly scope?: { readonly kind: string; readonly id: string }; readonly count: number }[];
}

describe("work queues", () => {
  const work = fixture("work.json") as Work;

  test("the Work view knows exactly the queues the server declares, with their states, activities and who sees them", () => {
    assert.deepStrictEqual(
      QUEUES.map((queue) => ({ id: queue.id, state: queue.state, activities: [...queue.activities], exclusive: queue.exclusive === true })),
      work.queues.map((queue) => ({ id: queue.id, state: queue.state, activities: [...queue.activities], exclusive: queue.exclusive === true })),
    );
  });

  test("every activity a queue serves is one of the module's activities", () => {
    for (const queue of work.queues) {
      assert.ok(queue.activities.every((activity) => ACTIVITIES.includes(activity)), queue.id);
    }
  });

  test("counts the golden table's work exactly as the server reports it", () => {
    assert.deepStrictEqual(
      workCounts(parseTable(structuredClone(TABLE_JSON))).map((count) => ({ ...count, scope: { ...count.scope } })),
      work.work.map((count) => ({ ...count, scope: count.scope === undefined ? undefined : { ...count.scope } })),
    );
  });
});
