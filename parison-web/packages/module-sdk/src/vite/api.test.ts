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
 * Tests of extension API packages: the types-only check, the emitted package, a contributor that consumes it from the
 * workspace and from `npm pack` tarballs, and the refusal of a run-time import of another module's package.
 *
 * @remarks
 * The fixtures are not translation modules: `api-host` opens a slot and publishes its types, `api-contributor` fills
 * the slot. They load the preset from the SDK's built `target/dist`, so the package build runs before these tests.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { execFile, execFileSync } from "node:child_process";
import {
  cpSync, existsSync, lstatSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, realpathSync, rmSync, symlinkSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { join, relative } from "node:path";
import { after, before, describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import ts from "typescript";

import { installPackedModule } from "../../fixtures/support/packedModule.ts";
import { apiPackageName, checkTypesOnly, isApiPackageSpecifier } from "./api.ts";
import { parisonModule } from "./preset.ts";

/** The SDK package's directory. */
const SDK_ROOT = fileURLToPath(new URL("../../", import.meta.url));

/** The workspace root. */
const REPOSITORY = join(SDK_ROOT, "..", "..", "..");

/** The fixtures' directory. */
const FIXTURES = join(SDK_ROOT, "fixtures");

/** The workspace's Vite command line. */
const VITE = join(REPOSITORY, "node_modules", "vite", "bin", "vite.js");

/** The workspace's TypeScript command line. */
const TSC = join(REPOSITORY, "node_modules", "typescript", "bin", "tsc");

/** The longest a single command may take. */
const COMMAND_TIMEOUT = 60_000;

/** The outcome of a command. */
interface Run {
  /** The exit code, or `null` when a signal ended the process. */
  readonly code: number | null;
  /** Standard output and standard error together. */
  readonly output: string;
}

/**
 * Runs a Node script in a directory.
 *
 * @param cwd - the directory
 * @param script - the script, such as Vite's or TypeScript's command line
 * @param args - the arguments
 * @returns the outcome; a timeout ends the process and fails the run
 */
function run(cwd: string, script: string, args: readonly string[]): Promise<Run> {
  return new Promise((resolvePromise) => {
    const env: NodeJS.ProcessEnv = { ...process.env, NO_COLOR: "1" };
    delete env["VITEST"];
    execFile(process.execPath, [script, ...args], { cwd, timeout: COMMAND_TIMEOUT, env }, (error, stdout, stderr) => {
      const code = error === null ? 0 : typeof error.code === "number" ? error.code : null;
      resolvePromise({ code, output: `${stdout}${stderr}` });
    });
  });
}

/**
 * Lists the files below a directory, with `/` separators, sorted.
 *
 * @param directory - the directory
 * @returns the relative paths of the files
 */
function filesBelow(directory: string): string[] {
  return readdirSync(directory, { recursive: true, withFileTypes: true })
    .filter((entry) => entry.isFile())
    .map((entry) => relative(directory, join(entry.parentPath, entry.name)).replaceAll("\\", "/"))
    .sort();
}

/**
 * Checks a source text for types-only violations.
 *
 * @param text - the source
 * @returns the messages
 */
function violations(text: string): string[] {
  return checkTypesOnly(ts, ts.createSourceFile("/m/src/api.ts", text, ts.ScriptTarget.ES2023, true), "/m");
}

describe("checkTypesOnly", () => {
  test("accepts interfaces, type aliases, type imports and exports, and declare module blocks", () => {
    assert.deepEqual(violations([
      "import type { ComponentType } from \"react\";",
      "import { type A, type B } from \"./other.ts\";",
      "export interface Column { readonly load: () => Promise<ComponentType> }",
      "export type Id = string;",
      "export type { A, B };",
      "export type * from \"./more.ts\";",
      "declare module \"@parison/module-sdk\" { interface SlotTypes { \"a.b/c@1\": Column } }",
      "export {};",
    ].join("\n")), []);
  });

  test("names every kind of value with its line", () => {
    assert.deepEqual(violations([
      "export const LIMIT = 3;",
      "export function make(): void {}",
      "export class Box {}",
      "export enum Mode { A }",
      "export default {};",
      "import { Thing } from \"./thing.ts\";",
      "import \"./side-effect.ts\";",
      "export { Thing };",
      "export * from \"./more.ts\";",
    ].join("\n")).map((message) => message.split(";")[0]), [
      "src/api.ts:1 declares a value (const LIMIT)",
      "src/api.ts:2 declares a function (make)",
      "src/api.ts:3 declares a class (Box)",
      "src/api.ts:4 declares an enum (Mode), which is a value",
      "src/api.ts:5 has an export default or export =",
      "src/api.ts:6 imports a value",
      "src/api.ts:7 is a plain import, which runs the imported file",
      "src/api.ts:8 exports values",
      "src/api.ts:9 exports values",
    ]);
  });

  test("looks inside declare module blocks", () => {
    assert.equal(violations("declare module \"x\" { const a: number; }").length, 1);
  });

  test("explains why in the message", () => {
    assert.match(violations("export const A = 1;")[0] ?? "",
      /an extension API package carries types only, because no code of one module may run inside another's bundle\./);
  });
});

describe("extension API package names", () => {
  test("names the package after the module and recognizes it", () => {
    assert.equal(apiPackageName("core.translation"), "@parison-api/core.translation");
    assert.equal(isApiPackageSpecifier("@parison-api/core.translation"), true);
    assert.equal(isApiPackageSpecifier("@parison-api/core.translation/extra"), true);
    assert.equal(isApiPackageSpecifier("@parison/module-sdk"), false);
    assert.equal(isApiPackageSpecifier("@parison-apix/a"), false);
  });
});

describe("api option layout", () => {
  test("refuses an output directory that would delete the sources or the bundle", async () => {
    const root = join(FIXTURES, "api-host");
    const base = { id: "a.b", root, outDir: "target/ui", descriptor: "target/parison-ui/bundle.json", api: "src/api.ts" };
    await assert.rejects(parisonModule({ ...base, apiOutDir: "src" }),
      { message: "The API output directory src contains the sources; it is emptied before every build." });
    await assert.rejects(parisonModule({ ...base, apiOutDir: "." }),
      { message: "The API output directory . contains the sources; it is emptied before every build." });
    await assert.rejects(parisonModule({ ...base, apiOutDir: "target/ui/api" }),
      { message: "The API output directory target/ui/api and the bundle's output directory target/ui overlap; "
        + "each is emptied before every build." });
  });
});

describe("extension API packages in builds", () => {
  /** The host fixture's directory. */
  const host = join(FIXTURES, "api-host");

  /** The contributor fixture's directory. */
  const contributor = join(FIXTURES, "api-contributor");

  /** The temporary directory of the packed-install test. */
  let directory = "";

  before(() => {
    directory = realpathSync(mkdtempSync(join(tmpdir(), "parison-api-")));
    rmSync(join(host, "target"), { recursive: true, force: true });
    rmSync(join(contributor, "target"), { recursive: true, force: true });
    rmSync(join(contributor, "node_modules"), { recursive: true, force: true });
  });

  after(() => {
    rmSync(directory, { recursive: true, force: true });
    rmSync(join(contributor, "node_modules"), { recursive: true, force: true });
  });

  test("the host builds and publishes a package of declarations and a manifest, nothing else", { timeout: COMMAND_TIMEOUT }, async () => {
    const result = await run(host, VITE, ["build"]);
    assert.equal(result.code, 0, result.output);
    const out = join(host, "target", "dist-api");
    assert.deepEqual(filesBelow(out), ["index.d.ts", "package.json"]);
    const manifest = JSON.parse(readFileSync(join(out, "package.json"), "utf8")) as Record<string, unknown>;
    assert.equal(manifest["name"], "@parison-api/fixture.host");
    assert.equal(manifest["version"], "1.2.0");
    assert.deepEqual(manifest["exports"], { ".": { types: "./index.d.ts" }, "./package.json": "./package.json" });
    assert.deepEqual(manifest["peerDependencies"], { "@parison/module-sdk": "^0.1.0" });
    const declarations = readFileSync(join(out, "index.d.ts"), "utf8");
    assert.match(declarations, /declare module "@parison\/module-sdk" \{\s+interface SlotTypes \{\s+"fixture\.host\/badges@1": Badge;/);
    assert.doesNotMatch(declarations, /\bconst\b|\bfunction\b|\bclass\b/);
    // The bundle of the host holds no trace of its own API file.
    assert.deepEqual(filesBelow(join(host, "target", "ui")).filter((file) => file.endsWith(".js")).length, 1);
  });

  test("an API file with a value fails the build with a message that names each value", { timeout: COMMAND_TIMEOUT }, async () => {
    const result = await run(join(FIXTURES, "api-value"), VITE, ["build"]);
    assert.notEqual(result.code, 0, result.output);
    assert.match(result.output, /The extension API of fixture\.value cannot be published:/);
    assert.match(result.output, /src\/api\.ts:\d+ declares a value \(const DEFAULT_LIMIT\); an extension API package carries types only/);
    assert.match(result.output, /src\/api\.ts:\d+ declares a function \(limitOf\)/);
    assert.equal(existsSync(join(FIXTURES, "api-value", "target", "dist-api")), false);
  });

  test("the contributor consumes the types from the workspace: it checks, rejects a wrong shape and builds", { timeout: 3 * COMMAND_TIMEOUT }, async () => {
    mkdirSync(join(contributor, "node_modules", "@parison-api"), { recursive: true });
    symlinkSync(join(host, "target", "dist-api"), join(contributor, "node_modules", "@parison-api", "fixture.host"), "dir");

    const typecheck = await run(contributor, TSC, ["-p", "tsconfig.json", "--noEmit"]);
    assert.equal(typecheck.code, 0, typecheck.output);

    const wrong = await run(contributor, TSC, ["-p", "tsconfig.wrong.json", "--noEmit"]);
    assert.notEqual(wrong.code, 0, wrong.output);
    assert.match(wrong.output, /typetest\/wrong-shape\.ts\(\d+,\d+\): error TS2322: Type 'number' is not assignable to type 'string'\./);
    assert.match(wrong.output, /Type 'string' is not assignable to type '\(\) => Promise<ComponentType<BadgeProps>>'/);

    const build = await run(contributor, VITE, ["build"]);
    assert.equal(build.code, 0, build.output);
    assertBundleIsFree(join(contributor, "target", "ui"));
  });

  test("a bundle that imports another module's package at run time fails, in the build and in development", { timeout: 2 * COMMAND_TIMEOUT }, async () => {
    const runtime = join(FIXTURES, "api-runtime");
    mkdirSync(join(runtime, "node_modules", "@parison-api"), { recursive: true });
    symlinkSync(join(host, "target", "dist-api"), join(runtime, "node_modules", "@parison-api", "fixture.host"), "dir");
    try {
      const build = await run(runtime, VITE, ["build"]);
      assert.notEqual(build.code, 0, build.output);
      assert.match(build.output, /"@parison-api\/fixture\.host" cannot be imported at run time \(imported by \S+[\\/]api-runtime[\\/]src[\\/]index\.ts\); it is another module's types package/);
      assert.match(build.output, /Write `import type` for its types, and reach the module's behavior through a slot/);
    } finally {
      rmSync(join(runtime, "node_modules"), { recursive: true, force: true });
    }
  });

  test("the contributor consumes the types from an npm pack tarball, with its own tools", { timeout: 4 * COMMAND_TIMEOUT }, async () => {
    const web = join(directory, "contributor");
    const tarballs = join(web, "tarballs");
    cpSync(contributor, web, {
      recursive: true,
      filter: (source) => !/[\\/](node_modules|target)([\\/]|$)/.test(relative(contributor, source)),
    });
    mkdirSync(tarballs);
    installPackedModule(REPOSITORY, tarballs, web);
    const packed = JSON.parse(execFileSync("npm", ["pack", "--json", "--pack-destination", tarballs],
      { cwd: join(host, "target", "dist-api"), encoding: "utf8" })) as { readonly filename: string }[];
    const tarball = packed[0]?.filename ?? "";
    assert.match(tarball, /^parison-api-fixture\.host-1\.2\.0\.tgz$/);
    execFileSync("npm", ["install", "--offline", "--no-save", "--ignore-scripts", "--no-audit", "--no-fund",
      join(tarballs, tarball)], { cwd: web, stdio: "pipe" });
    const installed = join(web, "node_modules", "@parison-api", "fixture.host");
    assert.equal(lstatSync(installed).isSymbolicLink(), false);
    assert.deepEqual(filesBelow(installed), ["index.d.ts", "package.json"]);

    const typecheck = await run(web, join(web, "node_modules", "typescript", "bin", "tsc"), ["-p", "tsconfig.json", "--noEmit"]);
    assert.equal(typecheck.code, 0, typecheck.output);
    const wrong = await run(web, join(web, "node_modules", "typescript", "bin", "tsc"), ["-p", "tsconfig.wrong.json", "--noEmit"]);
    assert.notEqual(wrong.code, 0, wrong.output);
    assert.match(wrong.output, /TS2322/);
    const build = await run(web, join(web, "node_modules", "vite", "bin", "vite.js"), ["build"]);
    assert.equal(build.code, 0, build.output);
    assertBundleIsFree(join(web, "target", "ui"));
  });
});

/**
 * Asserts that a built bundle contains no trace of another module's package: no import, no inlined code.
 *
 * @param outDir - the bundle's output directory
 */
function assertBundleIsFree(outDir: string): void {
  const scripts = filesBelow(outDir).filter((file) => file.endsWith(".js"));
  assert.ok(scripts.length >= 2, scripts.join());
  for (const file of scripts) {
    const code = readFileSync(join(outDir, file), "utf8");
    assert.doesNotMatch(code, /parison-api/, file);
  }
  const entry = scripts.find((file) => file.startsWith("entry-")) ?? "";
  assert.match(readFileSync(join(outDir, entry), "utf8"), /fixture\.host\/badges@1/);
}
