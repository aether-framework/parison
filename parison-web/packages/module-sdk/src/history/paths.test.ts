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
 * Tests of the history paths and the leaf diff against the cases the server passes too.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import type { JsonPath } from "../contracts/document.ts";
import { historyPath, isWithinPath, leafChanges, parseHistoryPath } from "./paths.ts";

/** The shared cases, as the server's contract test reads them. */
interface Fixture {
  readonly paths: readonly { readonly segments: JsonPath; readonly path: string }[];
  readonly invalid: readonly string[];
  readonly within: readonly { readonly path: string; readonly prefix: string; readonly within: boolean }[];
  readonly diffs: readonly {
    readonly name: string;
    readonly before?: unknown;
    readonly after?: unknown;
    readonly changes: readonly { readonly path: string; readonly before?: unknown; readonly after?: unknown }[];
  }[];
}

const fixture = JSON.parse(
  readFileSync(new URL("../../../../../parison-server/src/test/resources/contract/history-paths.json", import.meta.url), "utf8"),
) as Fixture;

describe("history paths", () => {
  test("format and parse every shared path", () => {
    assert.ok(fixture.paths.length > 0);
    for (const { segments, path } of fixture.paths) {
      assert.equal(historyPath(segments), path, JSON.stringify(segments));
      assert.deepEqual(parseHistoryPath(path), segments, path);
    }
  });

  test("refuse every shared malformed path", () => {
    for (const path of fixture.invalid) {
      assert.throws(() => parseHistoryPath(path), SyntaxError, path);
    }
  });

  test("tell containment as the server does", () => {
    for (const { path, prefix, within } of fixture.within) {
      assert.equal(isWithinPath(path, prefix), within, `${path} in ${prefix}`);
    }
  });

  test("refuse array indices", () => {
    assert.throws(() => historyPath(["entries", 0]), TypeError);
    assert.throws(() => historyPath(["entries", { id: 1, key: "tile id" }]), TypeError);
  });
});

describe("leaf changes", () => {
  for (const item of fixture.diffs) {
    test(item.name, () => {
      const actual = leafChanges(item.before, item.after).map((change) => ({
        path: change.path,
        ...(change.hadBefore ? { before: change.before } : {}),
        ...(change.hasAfter ? { after: change.after } : {}),
      }));
      assert.deepEqual(actual, item.changes);
    });
  }
});

describe("history paths of keyed elements", () => {
  test("a numeric id, a string id and another key name three different places, and read back as written", () => {
    const places = [
      ["tiles", { id: 12 }, "probability"],
      ["tiles", { id: "12" }, "probability"],
      ["marks", { id: 12, key: "tileId" }],
      ["properties", { id: "speed", key: "name" }],
    ] as const;
    const paths = places.map((place) => historyPath(place));
    assert.deepEqual(paths, ["/tiles/{=id:n12}/probability", "/tiles/{12}/probability", "/marks/{=tileId:n12}", "/properties/{=name:sspeed}"]);
    assert.equal(new Set(paths).size, paths.length);
    assert.deepEqual(paths.map((path) => parseHistoryPath(path)), places);
  });
});
