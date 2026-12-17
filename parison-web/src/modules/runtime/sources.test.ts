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

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { ModuleInfo } from "../../api/types.ts";
import { isModuleAsset, parseDevEvent, readDevSources, sourceOf, stampOf } from "./sources.ts";

/** An active module with a UI. */
const INFO: ModuleInfo = {
  file: "parison-module-translation.jar",
  state: "ACTIVE",
  id: "core.translation",
  version: "0.1.0",
  displayName: "Translation",
  problems: [],
  icon: "languages",
  documents: [{ name: "table", dataVersion: 1, formats: [] }],
  warnings: [],
  ui: {
    entry: "/modules/core.translation/0.1.0-1a2b3c4d/entry-abc.js",
    styles: ["/modules/core.translation/0.1.0-1a2b3c4d/style.css"],
    sdk: "0.1.0",
    development: false,
    documents: { table: 1 },
  },
  sha256: null,
  installedAt: null,
};

describe("sourceOf", () => {
  it("takes the UI from the server's info as it is", () => {
    assert.deepEqual(sourceOf(INFO), {
      id: "core.translation",
      entry: INFO.ui?.entry,
      styles: INFO.ui?.styles,
      sdk: "0.1.0",
      documents: { table: 1 },
      development: false,
    });
  });

  it("has no source for a module without UI or one that is not active", () => {
    assert.equal(sourceOf({ ...INFO, ui: null }), null);
    assert.equal(sourceOf({ ...INFO, state: "FAILED" }), null);
    assert.equal(sourceOf({ ...INFO, id: null }), null);
  });

  it("has no source for a UI whose files are not the module's own on this server", () => {
    const ui = INFO.ui ?? assert.fail("the test module has a UI");
    for (const entry of [
      "https://elsewhere.example/modules/core.translation/0.1.0/entry.js",
      "//elsewhere.example/modules/core.translation/0.1.0/entry.js",
      "/modules/acme.other/1.0.0/entry.js",
      "/modules/core.translation/../acme.other/1.0.0/entry.js",
      "/api/v1/entry.js",
    ]) {
      assert.equal(sourceOf({ ...INFO, ui: { ...ui, entry } }), null, entry);
    }
    assert.equal(sourceOf({ ...INFO, ui: { ...ui, styles: [...ui.styles, "https://elsewhere.example/x.css"] } }), null);
    assert.equal(isModuleAsset("core.translation", "/modules/core.translation/0.1.0-1a2b3c4d/entry.js"), true);
  });

  it("lets a development override replace the entry, keeping the server's data versions", () => {
    const source = sourceOf({ ...INFO, ui: null }, { id: "core.translation", entry: "http://localhost:5174/src/index.ts", sdk: "0.1.0" });
    assert.deepEqual(source, {
      id: "core.translation",
      entry: "http://localhost:5174/src/index.ts",
      styles: [],
      sdk: "0.1.0",
      documents: { table: 1 },
      development: true,
    });
  });
});

describe("development", () => {
  it("reads the stamp from a module URL", () => {
    assert.equal(stampOf("core.translation", "/modules/core.translation/dev-1764150000000/entry.js"), "dev-1764150000000");
    assert.equal(stampOf("core.translation", "/modules/other/dev-1/entry.js"), null);
    assert.equal(stampOf("core.translation", "/modules/core.translation/entry.js"), null);
  });

  it("parses development events and ignores anything else", () => {
    assert.deepEqual(parseDevEvent('{"id":"core.translation","stamp":"dev-2"}'), { id: "core.translation", stamp: "dev-2" });
    assert.equal(parseDevEvent("not json"), null);
    assert.equal(parseDevEvent('{"id":1}'), null);
    assert.equal(parseDevEvent(undefined), null);
  });

  it("reads the overrides and asks each module server for its entry", async () => {
    const asked: string[] = [];
    const sources = await readDevSources(async (url) => {
      asked.push(url);
      if (url === "/@parison-dev/modules.json") {
        return Response.json({
          formatVersion: 1,
          modules: [
            { id: "core.translation", origin: "http://127.0.0.1:5174", entry: "http://127.0.0.1:5174/src/index.ts" },
            { id: "acme.maps", origin: "http://127.0.0.1:5175", entry: "http://127.0.0.1:5175/src/index.ts" },
            { id: "acme.down", origin: "http://127.0.0.1:5176", entry: "http://127.0.0.1:5176/src/index.ts" },
          ],
        });
      }
      if (url === "http://127.0.0.1:5174/@parison-module.json") {
        return Response.json({ formatVersion: 1, module: "core.translation", entry: "src/index.ts", styles: [], files: [], sdk: "0.1.0" });
      }
      if (url === "http://127.0.0.1:5175/@parison-module.json") {
        return Response.json({ formatVersion: 1, module: "acme.wrong", entry: "src/index.ts", styles: [], files: [], sdk: "0.1.0" });
      }
      throw new TypeError("Failed to fetch");
    });
    assert.deepEqual([...sources.values()], [{ id: "core.translation", entry: "http://127.0.0.1:5174/src/index.ts", sdk: "0.1.0" }]);
    assert.equal(asked.length, 4);
  });

  it("has no overrides when the shell's server serves none", async () => {
    assert.equal((await readDevSources(async () => new Response("", { status: 404 }))).size, 0);
    assert.equal((await readDevSources(async () => {
      throw new TypeError("offline");
    })).size, 0);
  });
});
