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

import type { ModuleUiDefinition } from "@parison/module-sdk";
import { useState } from "react";
import { jsx } from "react/jsx-runtime";

import { compareVersions, createModuleLoader, isFetchError, isLinkError, ModuleLoadError, type LoaderDependencies, type ModuleSource } from "./loader.ts";

/** The source of the module in the tests. */
const SOURCE: ModuleSource = Object.freeze({
  id: "core.translation",
  entry: "/modules/core.translation/0.1.0-1a2b3c4d/entry-1.js",
  styles: ["/modules/core.translation/0.1.0-1a2b3c4d/style-1.css"],
  sdk: "0.1.0",
  documents: { table: 1 },
  development: false,
});

/** The definition the good bundle exports. */
const DEFINITION: ModuleUiDefinition = Object.freeze({
  id: "core.translation",
  messages: { catalogs: { en: { title: "Translations" } }, namespace: null },
  views: [],
});

/**
 * The namespace of a well-built bundle, with changes.
 *
 * @param changes - exports to replace
 * @param probe - probe fields to replace
 * @returns the namespace
 */
function bundle(changes: Record<string, unknown> = {}, probe: Record<string, unknown> = {}): Record<string, unknown> {
  return { default: DEFINITION, __parisonProbe: { useState, jsx, sdk: "0.1.0", contracts: { documentView: 1 }, ...probe }, ...changes };
}

/**
 * Creates a loader whose imports answer from a function.
 *
 * @param importModule - answers an import
 * @param overrides - dependencies to replace
 * @returns the loader and what it did
 */
function loaderWith(importModule: (url: string) => Promise<unknown>, overrides: Partial<LoaderDependencies> = {}) {
  const steps: string[] = [];
  let unreachable = 0;
  const loader = createModuleLoader({
    importModule: (url) => {
      steps.push(`import ${url}`);
      return importModule(url);
    },
    loadStyles: async (id, urls) => {
      steps.push(`styles ${id} ${urls.join(",")}`);
    },
    shell: { useState, jsx },
    sdkVersion: "0.1.0",
    documentViews: [1],
    registerMessages: (namespace) => steps.push(`messages ${namespace}`),
    onUnreachable: () => {
      unreachable += 1;
    },
    ...overrides,
  });
  return { loader, steps, unreachable: () => unreachable };
}

/**
 * Loads and expects a refusal.
 *
 * @param promise - the load
 * @returns the error
 */
async function refused(promise: Promise<unknown>): Promise<ModuleLoadError> {
  const error: unknown = await promise.then(() => null, (reason: unknown) => reason);
  if (!(error instanceof ModuleLoadError)) {
    assert.fail(`expected a ModuleLoadError, got ${String(error)}`);
  }
  return error;
}

describe("loading", () => {
  it("inserts the styles, imports the entry, checks it and registers its strings, in that order", async () => {
    const { loader, steps } = loaderWith(async () => bundle());
    const loaded = await loader.load(SOURCE);
    assert.equal(loaded.definition, DEFINITION);
    assert.equal(loaded.documentView, 1);
    assert.equal(loaded.source, SOURCE);
    assert.deepEqual(steps, [
      `styles core.translation ${SOURCE.styles[0]}`,
      `import ${SOURCE.entry}`,
      "messages core.translation",
    ]);
  });

  it("loads each entry once and retries a failed load", async () => {
    let attempts = 0;
    const { loader } = loaderWith(async () => {
      attempts += 1;
      if (attempts === 1) {
        throw new Error("boom");
      }
      return bundle();
    });
    await refused(loader.load(SOURCE));
    const first = loader.load(SOURCE);
    assert.equal(loader.load(SOURCE), first);
    await first;
    assert.equal(attempts, 2);
    await loader.load({ ...SOURCE, entry: "/modules/core.translation/dev-2/entry-2.js" });
    assert.equal(attempts, 3, "a new stamp loads anew");
  });

  it("forgets a module's earlier entries once another one is loaded", async () => {
    let attempts = 0;
    const { loader } = loaderWith(async () => {
      attempts += 1;
      return bundle();
    });
    const first = loader.load(SOURCE);
    await first;
    await loader.load({ ...SOURCE, entry: "/modules/core.translation/dev-2/entry.js" });
    const again = loader.load(SOURCE);
    assert.notEqual(again, first, "the old entry is not cached any more");
    await again;
    assert.equal(attempts, 3);
  });
});

describe("refusals", () => {
  it("refuses a bundle the server says was built with a newer SDK, before fetching anything", async () => {
    const { loader, steps } = loaderWith(async () => bundle());
    const error = await refused(loader.load({ ...SOURCE, sdk: "0.2.0" }));
    assert.equal(error.reason, "newerParison");
    assert.deepEqual(steps, []);
  });

  it("refuses a bundle whose probe names a newer SDK", async () => {
    const { loader } = loaderWith(async () => bundle({}, { sdk: "1.0.0" }));
    assert.equal((await refused(loader.load(SOURCE))).reason, "newerParison");
  });

  it("refuses a bundle written for a document view contract the shell cannot mount", async () => {
    const { loader } = loaderWith(async () => bundle({}, { contracts: { documentView: 2 } }));
    assert.equal((await refused(loader.load(SOURCE))).reason, "newerParison");
    const missing = loaderWith(async () => bundle({}, { contracts: {} }));
    assert.equal((await refused(missing.loader.load(SOURCE))).reason, "newerParison");
  });

  it("calls a probe without contracts invalid, not built for a newer Parison", async () => {
    const { loader } = loaderWith(async () => bundle({}, { contracts: undefined }));
    assert.equal((await refused(loader.load(SOURCE))).reason, "invalid");
  });

  it("does not take a TypeError the entry throws for a failed fetch", async () => {
    const { loader, unreachable } = loaderWith(async () => {
      throw new TypeError("Cannot read properties of undefined (reading 'load')");
    });
    assert.equal((await refused(loader.load(SOURCE))).reason, "invalid");
    assert.equal(unreachable(), 0);
  });

  it("maps a link error to a bundle built for a newer Parison", async () => {
    const { loader } = loaderWith(async () => {
      throw new SyntaxError("The requested module '@parison/ui' does not provide an export named 'Sparkle'");
    });
    const error = await refused(loader.load(SOURCE));
    assert.equal(error.reason, "newerParison");
    assert.match(error.message, /Sparkle/);
  });

  it("refuses a bundle with its own React", async () => {
    const { loader, steps } = loaderWith(async () => bundle({}, { useState: () => undefined }));
    assert.equal((await refused(loader.load(SOURCE))).reason, "ownReact");
    assert.ok(!steps.includes("messages core.translation"), "a refused bundle registers no strings");
    const otherJsx = loaderWith(async () => bundle({}, { jsx: () => null }));
    assert.equal((await refused(otherJsx.loader.load(SOURCE))).reason, "ownReact");
  });

  it("refuses an entry without a probe, without a definition, or with another module's", async () => {
    for (const namespace of [
      { default: DEFINITION },
      bundle({ default: undefined }),
      bundle({ default: { id: "core.translation" } }),
      bundle({ default: { ...DEFINITION, id: "acme.other" } }),
    ]) {
      const { loader } = loaderWith(async () => namespace);
      assert.equal((await refused(loader.load(SOURCE))).reason, "invalid");
    }
  });

  it("tells the shell when the entry or a stylesheet could not be fetched", async () => {
    const entry = loaderWith(async () => {
      throw new TypeError("Failed to fetch dynamically imported module: /modules/core.translation/0.1.0/entry-1.js");
    });
    assert.equal((await refused(entry.loader.load(SOURCE))).reason, "unreachable");
    assert.equal(entry.unreachable(), 1);
    const styles = loaderWith(async () => bundle(), {
      loadStyles: () => Promise.reject(new Error("404")),
    });
    assert.equal((await refused(styles.loader.load(SOURCE))).reason, "unreachable");
    assert.equal(styles.unreachable(), 1);
  });

  it("calls an entry that throws while it is evaluated invalid", async () => {
    const { loader } = loaderWith(async () => {
      throw new ReferenceError("window is not defined");
    });
    assert.equal((await refused(loader.load(SOURCE))).reason, "invalid");
  });
});

describe("helpers", () => {
  it("compares versions by number and ignores suffixes", () => {
    assert.ok(compareVersions("0.2.0", "0.10.0") < 0);
    assert.ok(compareVersions("1.0.0", "0.99.99") > 0);
    assert.equal(compareVersions("0.1.0-SNAPSHOT", "0.1.0"), 0);
    assert.ok(Number.isNaN(compareVersions("latest", "0.1.0")));
  });

  it("recognizes the failed fetches of the browsers and nothing else", () => {
    assert.ok(isFetchError(new TypeError("Failed to fetch dynamically imported module: https://x/entry.js")));
    assert.ok(isFetchError(new TypeError("error loading dynamically imported module: https://x/entry.js")));
    assert.ok(isFetchError(new TypeError("Importing a module script failed.")));
    assert.ok(isFetchError(new TypeError("NetworkError when attempting to fetch resource.")));
    assert.ok(!isFetchError(new TypeError("loader.load is not a function")));
    assert.ok(!isFetchError(new TypeError("Cannot import x")));
    assert.ok(!isFetchError(new Error("Failed to fetch dynamically imported module")));
  });

  it("recognizes the link errors of the browsers", () => {
    assert.ok(isLinkError(new SyntaxError("The requested module 'react' does not provide an export named 'use'")));
    assert.ok(isLinkError(new SyntaxError("Importing binding name 'use' is not found.")));
    assert.ok(!isLinkError(new SyntaxError("Unexpected token '<'")));
    assert.ok(!isLinkError(new Error("does not provide an export named")));
  });
});
