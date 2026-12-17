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
 * Tests of the values the contracts define: the SDK version, the id patterns, the problem types and the definition
 * error, and that every entry point loads.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, test } from "node:test";

import {
  DOCUMENT_TYPE_NAME_PATTERN,
  isStableId,
  ModuleDefinitionError,
  MODULE_ID_PATTERN,
  NO_HOST_CODE,
  SDK_VERSION,
  stableId,
  VIEW_ID_PATTERN,
  type Catalog,
  type DocumentTypeRef,
  type Messages,
  type MessageCatalogs,
  type MessageKey,
  type Translate,
} from "@parison/module-sdk";
import {
  BACKUP_KEY_PREFIX,
  CONTRIBUTION_CONTRACTS,
  DEV_MODULES_FORMAT_VERSION,
  DEV_MODULES_PATH,
  DOCUMENT_CHANNEL,
  DOCUMENT_TIMING,
  PROBLEM_TYPES,
  PROBE_EXPORT,
  type HostLocks,
} from "@parison/module-sdk/host";
import { DOCUMENT_TIMING as TESTING_TIMING } from "@parison/module-sdk/testing";
import {
  BUNDLE_DESCRIPTOR_FORMAT_VERSION,
  CONTRIBUTION_CONTRACTS as VITE_CONTRACTS,
  DEFAULT_OUT_DIR,
  SHELL_MANIFEST_FORMAT_VERSION,
} from "@parison/module-sdk/vite";

describe("entry points", () => {
  test("load without running any implementation", async () => {
    for (const entry of ["@parison/module-sdk", "@parison/module-sdk/host", "@parison/module-sdk/testing",
      "@parison/module-sdk/vite"]) {
      const exports = (await import(entry)) as Record<string, unknown>;
      assert.ok(Object.keys(exports).length > 0, entry);
    }
  });

  test("export the no-host code and the stable id check for the UI kit and modules", () => {
    assert.equal(NO_HOST_CODE, "PARISON_NO_HOST");
    assert.equal(isStableId(stableId()), true);
  });

  test("let the shell hand navigator.locks over as the bridge's locks", () => {
    // Compiles only while the browser's LockManager fits the contract.
    const fromBrowser = (manager: LockManager): HostLocks => manager;
    assert.equal(typeof fromBrowser, "function");
  });
});

describe("SDK_VERSION", () => {
  test("equals the package version", () => {
    const manifest = JSON.parse(readFileSync(new URL("../../package.json", import.meta.url), "utf8")) as { version: string };
    assert.equal(SDK_VERSION, manifest.version);
  });
});

describe("MODULE_ID_PATTERN", () => {
  test("accepts ids with a namespace", () => {
    for (const id of ["core.translation", "acme.dialogue-trees", "a.b", "acme.tools.v2"]) {
      assert.equal(MODULE_ID_PATTERN.test(id), true, id);
    }
  });

  test("accepts 64 characters and refuses 65", () => {
    const at = `acme.${"a".repeat(59)}`;
    assert.equal(at.length, 64);
    assert.equal(MODULE_ID_PATTERN.test(at), true);
    assert.equal(MODULE_ID_PATTERN.test(`${at}a`), false);
  });

  test("refuses what the server refuses", () => {
    for (const id of ["translation", "Core.translation", "core..translation", "core.-x", "core.x-", "core.x--y",
      "core.1x", "1core.x", "core.x_y", ".core.x", "core.x.", "", "core.tränslation"]) {
      assert.equal(MODULE_ID_PATTERN.test(id), false, id);
    }
  });
});

describe("DOCUMENT_TYPE_NAME_PATTERN", () => {
  test("accepts one segment and refuses dots", () => {
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("table"), true);
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("dialogue-tree2"), true);
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("a.b"), false);
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("Table"), false);
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("a".repeat(64)), true);
    assert.equal(DOCUMENT_TYPE_NAME_PATTERN.test("a".repeat(65)), false);
  });
});

describe("VIEW_ID_PATTERN", () => {
  test("accepts 48 characters and refuses 49", () => {
    assert.equal(VIEW_ID_PATTERN.test("table-editor"), true);
    assert.equal(VIEW_ID_PATTERN.test(`a${"b".repeat(47)}`), true);
    assert.equal(VIEW_ID_PATTERN.test(`a${"b".repeat(48)}`), false);
    assert.equal(VIEW_ID_PATTERN.test("1table"), false);
    assert.equal(VIEW_ID_PATTERN.test("Table"), false);
  });
});

describe("PROBLEM_TYPES", () => {
  test("names the server's problem types as URNs", () => {
    assert.deepEqual(PROBLEM_TYPES, {
      "version-conflict": "urn:parison:problem:version-conflict",
      "data-version": "urn:parison:problem:data-version",
      "migration-failed": "urn:parison:problem:migration-failed",
      "module-missing": "urn:parison:problem:module-missing",
    });
    assert.equal(Object.isFrozen(PROBLEM_TYPES), true);
  });
});

describe("constants", () => {
  test("have their documented values", () => {
    assert.equal(BACKUP_KEY_PREFIX, "parison.backup.v1");
    assert.equal(PROBE_EXPORT, "__parisonProbe");
    assert.equal(BUNDLE_DESCRIPTOR_FORMAT_VERSION, 1);
    assert.equal(SHELL_MANIFEST_FORMAT_VERSION, 1);
    assert.equal(DEFAULT_OUT_DIR, "../../../target/classes/META-INF/parison/ui");
    assert.equal(DOCUMENT_CHANNEL, "parison-documents");
    assert.equal(DEV_MODULES_PATH, "/@parison-dev/modules.json");
    assert.equal(DEV_MODULES_FORMAT_VERSION, 1);
  });
});

describe("DOCUMENT_TIMING", () => {
  test("has the documented values, frozen, the same object from /host and /testing", () => {
    assert.deepEqual(DOCUMENT_TIMING, {
      quietMs: 800,
      maxDelayMs: 4_000,
      backupMs: 500,
      refreshMs: 30_000,
      retryFirstMs: 1_000,
      retryMaxMs: 30_000,
      heartbeatMs: 2_000,
      leaseMs: 6_000,
    });
    assert.equal(Object.isFrozen(DOCUMENT_TIMING), true);
    assert.equal(TESTING_TIMING, DOCUMENT_TIMING);
  });

  test("lets a lease survive missed heartbeats", () => {
    assert.ok(DOCUMENT_TIMING.leaseMs >= 2 * DOCUMENT_TIMING.heartbeatMs);
    assert.ok(DOCUMENT_TIMING.quietMs < DOCUMENT_TIMING.maxDelayMs);
  });
});

describe("CONTRIBUTION_CONTRACTS", () => {
  test("names version 1 of the document view contract, frozen", () => {
    assert.deepEqual(CONTRIBUTION_CONTRACTS, { documentView: 1, onboarding: 1, places: 1, demo: 1, background: 1 });
    assert.equal(Object.isFrozen(CONTRIBUTION_CONTRACTS), true);
    assert.equal(VITE_CONTRACTS, CONTRIBUTION_CONTRACTS);
  });
});

/**
 * Compile-time checks of the message and document type contracts; never called, the type check of the build runs
 * them.
 *
 * @param catalogs - stands in for catalogs a module passes to `defineMessages`
 */
function typeChecks(catalogs: <const C extends Catalog>(c: MessageCatalogs<C>) => Messages<C>): void {
  // Japanese has only the "other" plural category.
  catalogs({ en: { n_one: "{{count}} item", n_other: "{{count}} items" }, ja: { n_other: "{{count}}件" } });
  // Russian adds few and many.
  catalogs({ en: { n_one: "1", n_other: "n" }, ru: { n_one: "1", n_few: "f", n_many: "m", n_other: "n" } });
  // @ts-expect-error a family needs its other form
  catalogs({ en: { n_one: "1", n_other: "n" }, ja: { n_one: "1" } });
  // @ts-expect-error a key with a dot
  catalogs({ en: { "a.b": "x" } });
  // @ts-expect-error a missing key
  catalogs({ en: { a: "A", b: "B" }, de: { a: "A" } });

  type En = { readonly title: "T"; readonly grid: { readonly entries_one: "1"; readonly entries_other: "n" } };
  const keys: readonly MessageKey<En>[] = ["title", "grid.entries", "grid.entries_one"];
  void keys;
  const t = undefined as unknown as Translate<En>;
  t("grid.entries", { count: 2 });
  t("title");
  // @ts-expect-error a plural key needs a count
  t("grid.entries");

  interface A { readonly a: string }
  interface B { readonly b: number }
  const typeA = undefined as unknown as DocumentTypeRef<A>;
  const widened: DocumentTypeRef<unknown> = typeA;
  // @ts-expect-error a reference to another content type
  const narrowed: DocumentTypeRef<B> = typeA;
  void widened;
  void narrowed;
}

describe("type checks", () => {
  test("are compiled, not run", () => {
    assert.equal(typeof typeChecks, "function");
  });
});

describe("ModuleDefinitionError", () => {
  test("lists every problem in its message and keeps them frozen", () => {
    const error = new ModuleDefinitionError("core.translation", ["first", "second"]);
    assert.equal(error.name, "ModuleDefinitionError");
    assert.equal(error.message, 'The module UI definition of "core.translation" is invalid:\n- first\n- second');
    assert.deepEqual(error.problems, ["first", "second"]);
    assert.equal(Object.isFrozen(error.problems), true);
    assert.ok(error instanceof Error);
  });

  test("copies the problems", () => {
    const problems = ["only"];
    const error = new ModuleDefinitionError("core.translation", problems);
    problems.push("later");
    assert.deepEqual(error.problems, ["only"]);
  });
});
