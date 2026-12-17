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
 * Runs the shared cases of inheritance resolution, which the server's resolution runs as well, so both resolve a
 * character the same way.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { misfits, resolve } from "./inheritance.ts";
import type { CharacterJson, JsonValue, Misfit } from "./inheritance.ts";

/** One shared case. */
interface InheritanceCase {
  readonly name: string;
  readonly documents: Readonly<Record<string, CharacterJson>>;
  readonly characters: readonly string[];
  readonly subject: string;
  readonly cast?: { readonly roles: readonly string[]; readonly expressions: readonly string[]; readonly fields: readonly string[] };
  readonly expect: {
    readonly values: Readonly<Record<string, JsonValue>>;
    readonly valueFrom: Readonly<Record<string, string>>;
    readonly aspects: readonly unknown[];
    readonly aspectFrom: Readonly<Record<string, string>>;
    readonly fields: Readonly<Record<string, JsonValue>>;
    readonly fieldFrom: Readonly<Record<string, string>>;
    readonly chain: readonly string[];
    readonly broken: { readonly kind: string; readonly archetype: string } | null;
    readonly misfits: readonly Pick<Misfit, "kind" | "path">[];
  };
}

const CASES = (
  JSON.parse(
    readFileSync(new URL("../../../../../../test/resources/inherit/inheritance-cases.json", import.meta.url), "utf8"),
  ) as { readonly cases: readonly InheritanceCase[] }
).cases;

test("the shared cases are there", () => {
  assert.ok(CASES.length >= 10, `only ${String(CASES.length)} cases`);
});

for (const testCase of CASES) {
  test(`the browser resolves: ${testCase.name}`, () => {
    const subject = testCase.documents[testCase.subject];
    assert.ok(subject !== undefined, "the subject is one of the documents");
    const before = structuredClone(subject);
    const archetypes = (id: string): CharacterJson | undefined =>
      testCase.characters.includes(id) ? undefined : testCase.documents[id];
    const resolution = resolve(testCase.subject, subject, archetypes);
    const expect = testCase.expect;
    assert.deepEqual(resolution.values, expect.values, "values");
    assert.deepEqual(resolution.valueFrom, expect.valueFrom, "valueFrom");
    assert.deepEqual(resolution.aspects, expect.aspects, "aspects");
    assert.deepEqual(resolution.aspectFrom, expect.aspectFrom, "aspectFrom");
    assert.deepEqual(resolution.fields, expect.fields, "fields");
    assert.deepEqual(resolution.fieldFrom, expect.fieldFrom, "fieldFrom");
    assert.deepEqual(resolution.chain, expect.chain, "chain");
    assert.deepEqual(resolution.broken, expect.broken, "broken");
    const found =
      testCase.cast === undefined
        ? []
        : misfits(subject, {
            roles: new Set(testCase.cast.roles),
            expressions: new Set(testCase.cast.expressions),
            fields: new Set(testCase.cast.fields),
          });
    assert.deepEqual(
      found.map((misfit) => ({ kind: misfit.kind, path: misfit.path })),
      expect.misfits,
      "misfits",
    );
    assert.deepEqual(subject, before, "resolution leaves the content alone");
  });
}
