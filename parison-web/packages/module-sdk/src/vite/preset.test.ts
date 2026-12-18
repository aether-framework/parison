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
 * Tests of the Vite preset: its options, real builds of the fixtures, the development server, and a module built
 * outside the workspace from packed tarballs.
 *
 * @remarks
 * The fixtures load the preset as a module author does, from the SDK's built `target/dist`, so the package build runs
 * before these tests.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { execFile, spawn } from "node:child_process";
import { cpSync, existsSync, lstatSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import * as nodePath from "node:path";
import { dirname, join } from "node:path";
import { after, before, describe, test } from "node:test";
import { fileURLToPath, pathToFileURL } from "node:url";

import { evaluateInPage, findChromium } from "../../fixtures/support/browser.ts";
import { installPackedModule } from "../../fixtures/support/packedModule.ts";
import type { BundleDescriptor } from "../contracts/bundle.ts";
import { DEV_DESCRIPTOR_PATH } from "../contracts/bundle.ts";
import { patience } from "../testing/patience.ts";
import { checkStylesheet } from "./cssGuard.ts";
import { scopeCondition, unscopedSelectors } from "./cssScope.ts";
import { listFiles } from "./descriptor.ts";
import { allowedOrigins, devEntryPath, isEntryId, parisonModule } from "./preset.ts";

/** The SDK package's directory. */
const SDK_ROOT = fileURLToPath(new URL("../../", import.meta.url));

/** The workspace root. */
const REPOSITORY = join(SDK_ROOT, "..", "..", "..");

/** The fixtures' directory. */
const FIXTURES = join(SDK_ROOT, "fixtures");

/** The workspace's Vite command line. */
const VITE = join(REPOSITORY, "node_modules", "vite", "bin", "vite.js");

/** The workspace's Vitest command line. */
const VITEST = join(REPOSITORY, "node_modules", "vitest", "vitest.mjs");

/** The port of the development server test. */
const DEV_PORT = 5220;

/** The scope condition of the "good" fixture. */
const GOOD_SCOPE = scopeCondition("fixture.good");

/** The longest a single build may take. */
const BUILD_TIMEOUT = patience(60_000);

/** The versions every fixture is built against: the workspace's. */
const VERSIONS = { sdk: "0.1.0", react: "19.3.1", radix: "1.8.1", tailwindcss: "4.3.5" };

/** The outcome of a command. */
interface Run {
  /** The exit code, or `null` when a signal ended the process. */
  readonly code: number | null;
  /** Standard output and standard error together. */
  readonly output: string;
}

/**
 * Runs Vite's command line in a directory.
 *
 * @param cwd - the directory
 * @param args - the arguments
 * @param vite - the Vite command line to run
 * @returns the outcome; a timeout ends the process and fails the run
 */
function runVite(cwd: string, args: readonly string[], vite = VITE): Promise<Run> {
  return new Promise((resolvePromise) => {
    const env: NodeJS.ProcessEnv = { ...process.env, NO_COLOR: "1" };
    delete env["VITEST"];
    execFile(process.execPath, [vite, ...args], { cwd, timeout: BUILD_TIMEOUT, env },
      (error, stdout, stderr) => {
        const code = error === null ? 0 : typeof error.code === "number" ? error.code : null;
        resolvePromise({ code, output: `${stdout}${stderr}` });
      });
  });
}

/**
 * Builds a fixture after removing its earlier output.
 *
 * @param name - the fixture's directory name
 * @returns the outcome
 */
function buildFixture(name: string): Promise<Run> {
  return runVite(join(FIXTURES, name), ["build"]);
}

/**
 * Reads a fixture's descriptor.
 *
 * @param path - the descriptor file
 * @returns the descriptor
 */
function readDescriptor(path: string): BundleDescriptor {
  return JSON.parse(readFileSync(path, "utf8")) as BundleDescriptor;
}

/**
 * Asserts that a descriptor lists exactly the files of its output directory, with a hashed entry.
 *
 * @param descriptor - the descriptor
 * @param outDir - the output directory
 * @param module - the expected module id
 */
function assertDescribesOutput(descriptor: BundleDescriptor, outDir: string, module: string): void {
  assert.equal(descriptor.formatVersion, 1);
  assert.equal(descriptor.module, module);
  assert.deepEqual(descriptor.files, listFiles(outDir));
  assert.match(descriptor.entry, /^entry-[A-Za-z0-9_-]{8}\.js$/);
  assert.equal(descriptor.styles.length, 1);
  assert.match(descriptor.styles[0] ?? "", /^style-[A-Za-z0-9_-]{8}\.css$/);
  assert.deepEqual(descriptor.files.filter((file) => file.startsWith("chunks/")).map((file) => file.replace(/-[^-]+$/, "")),
    ["chunks/NoteEditor"]);
  assert.equal(descriptor.files.length, 3);
  assert.deepEqual({ sdk: descriptor.sdk, react: descriptor.react, radix: descriptor.radix, tailwindcss: descriptor.tailwindcss },
    VERSIONS);
}

/**
 * Lists the problems of a fixture build's output, one per `- ` line.
 *
 * @param output - the build's output
 * @returns the lines without their `- `
 */
function problemLines(output: string): string[] {
  return output.split("\n").filter((line) => line.startsWith("- ")).map((line) => line.slice(2));
}

before(() => {
  assert.ok(existsSync(join(SDK_ROOT, "target", "dist", "vite", "index.js")),
    "the SDK is not built; run `npm run build:packages` in parison-web first");
  // The "good" fixture depends on a CommonJS hook library, installed here as npm would.
  const hooks = join(FIXTURES, "good", "node_modules", "cjs-hooks");
  rmSync(hooks, { recursive: true, force: true });
  cpSync(join(FIXTURES, "support", "cjs-hooks"), hooks, { recursive: true });
});

describe("parisonModule options", () => {
  test("rejects an invalid module id", async () => {
    await assert.rejects(parisonModule({ id: "translation" }), {
      message: "\"translation\" is not a module id: lower-case segments separated by dots, such as \"core.translation\".",
    });
  });

  test("rejects a descriptor inside the output directory", async () => {
    await assert.rejects(parisonModule({ id: "a.b", outDir: "target/ui", descriptor: "target/ui/bundle.json" }),
      /The descriptor target\/ui\/bundle\.json lies inside the output directory target\/ui/);
    await assert.rejects(parisonModule({ id: "a.b", outDir: "target/ui", descriptor: "target/ui" }), /lies inside/);
  });

  test("rejects a descriptor among the sources, which every build would delete", async () => {
    for (const descriptor of ["src/bundle.json", "src/index.ts", "src/deep/bundle.json"]) {
      await assert.rejects(parisonModule({ id: "a.b", outDir: "target/ui", descriptor }), {
        message: `The descriptor ${descriptor} lies among the sources; it is deleted before every build, so it must lie `
          + "outside them, for example in target/.",
      }, descriptor);
    }
    await assert.rejects(parisonModule({ id: "a.b", entry: "web/index.ts", outDir: "target/ui", descriptor: "web/b.json" }),
      /lies among the sources/);
  });

  test("rejects an output directory that holds the root or the entry", async () => {
    for (const outDir of [".", "..", "src"]) {
      await assert.rejects(parisonModule({ id: "a.b", outDir }), {
        message: `The output directory ${outDir} contains the sources; it is emptied before every build.`,
      }, outDir);
    }
  });

  test("checks the layout against root and loads the tools from root's package when root is given", async () => {
    const root = join(FIXTURES, "good");
    // Relative to root, this output directory holds the fixtures and so the sources; relative to the working
    // directory it does not.
    await assert.rejects(parisonModule({ id: "a.b", root, outDir: "../../fixtures" }), {
      message: "The output directory ../../fixtures contains the sources; it is emptied before every build.",
    });
    const plugins = (await parisonModule({ id: "a.b", root })).flat();
    assert.ok(plugins.length > 0);
  });

  test("rejects a shell origin that is not an http URL", async () => {
    await assert.rejects(parisonModule({ id: "a.b", shellOrigin: "localhost:5173" }), /must be an http or https URL/);
    await assert.rejects(parisonModule({ id: "a.b", shellOrigin: "not a url" }), /is not a URL/);
  });

  test("returns the preset's plugins around React's and Tailwind's", async () => {
    const flatten = (option: unknown): unknown[] => (Array.isArray(option) ? option.flatMap(flatten) : [option]);
    const names = flatten(await parisonModule({ id: "a.b" }))
      .map((plugin) => (plugin as { readonly name?: string } | null)?.name ?? "");
    assert.equal(names[0], "parison-module:tailwind-import");
    assert.ok(names.some((name) => name.startsWith("vite:react")), names.join());
    assert.ok(names.some((name) => name.startsWith("@tailwindcss/vite")), names.join());
    assert.deepEqual(names.filter((name) => name.startsWith("parison-module:")), ["parison-module:tailwind-import",
      "parison-module:stylesheet", "parison-module:probe", "parison-module:build-shared", "parison-module:build",
      "parison-module:serve"]);
  });
});

describe("paths and origins", () => {
  test("matches the entry's module id with any separators and a query", () => {
    assert.equal(isEntryId("/m/src/index.ts?t=1", "/m/src/index.ts"), true);
    assert.equal(isEntryId("C:/m/src/index.ts", "C:\\m\\src\\index.ts"), true);
    assert.equal(isEntryId("C:/m/src/index.tsx", "C:\\m\\src\\index.ts"), false);
  });

  test("describes the development entry inside and outside the root, on POSIX and Windows", () => {
    assert.equal(devEntryPath("/m", "src/index.ts", nodePath.posix), "src/index.ts");
    assert.equal(devEntryPath("/m", "../shared/index.ts", nodePath.posix), "@fs/shared/index.ts");
    assert.equal(devEntryPath("C:\\m", "src\\index.ts", nodePath.win32), "src/index.ts");
    assert.equal(devEntryPath("C:\\m", "..\\x\\index.ts", nodePath.win32), "@fs/C:/x/index.ts");
    assert.equal(devEntryPath("C:\\m", "D:\\x\\index.ts", nodePath.win32), "@fs/D:/x/index.ts");
  });

  test("allows every loopback name of a local shell, and only the shell otherwise", () => {
    assert.deepEqual(allowedOrigins("http://localhost:5173"),
      ["http://localhost:5173", "http://127.0.0.1:5173", "http://[::1]:5173"]);
    assert.deepEqual(allowedOrigins("http://127.0.0.1:5173"),
      ["http://127.0.0.1:5173", "http://localhost:5173", "http://[::1]:5173"]);
    assert.deepEqual(allowedOrigins("https://shell.example"), ["https://shell.example"]);
  });
});

describe("build", { concurrency: false }, () => {
  test("builds the good fixture, empties stale output and describes exactly the output", { timeout: BUILD_TIMEOUT }, async () => {
    const outDir = join(FIXTURES, "good", "target", "ui");
    const descriptorPath = join(FIXTURES, "good", "target", "parison-ui", "bundle.json");
    mkdirSync(join(outDir, "chunks"), { recursive: true });
    writeFileSync(join(outDir, "entry-stale000.js"), "");
    writeFileSync(join(outDir, "chunks", "Old-stale000.js"), "");

    const run = await buildFixture("good");
    assert.equal(run.code, 0, run.output);

    assert.equal(existsSync(join(outDir, "entry-stale000.js")), false);
    assert.equal(existsSync(join(outDir, "chunks", "Old-stale000.js")), false);
    const descriptor = readDescriptor(descriptorPath);
    assertDescribesOutput(descriptor, outDir, "fixture.good");

    const entry = readFileSync(join(outDir, descriptor.entry), "utf8");
    assert.match(entry, /__parisonProbe/);
    assert.match(entry, /sdk:`0\.1\.0`,contracts:Object\.freeze\(\{documentView:1,onboarding:1,places:1,demo:1,background:1\}\)/);
    for (const file of descriptor.files.filter((name) => name.endsWith(".js"))) {
      const code = readFileSync(join(outDir, file), "utf8");
      assert.doesNotMatch(code, /react\.transitional\.element/, file);
      assert.doesNotMatch(code, /process\.env/, file);
      assert.doesNotMatch(code, /Calling `require`/, file);
      for (const specifier of code.matchAll(/from\s*"([^".][^"]*)"/g)) {
        assert.ok(["react", "react/jsx-runtime", "react-dom", "@parison/module-sdk", "@parison/ui"].includes(specifier[1] ?? ""),
          `${file} imports ${specifier[1]}`);
      }
    }
    const css = readFileSync(join(outDir, descriptor.styles[0] ?? ""), "utf8");
    assert.deepEqual(unscopedSelectors(css, "fixture.good"), []);
    assert.deepEqual(checkStylesheet(css, "fixture.good", { scoped: true }), []);
    assert.ok(css.includes(`.flex${GOOD_SCOPE}{display:flex}`), css);
    assert.ok(css.includes(`.good-note td${GOOD_SCOPE}{padding:0}`), css);
    assert.doesNotMatch(css, /box-sizing|:root|--color-/);
  });

  test("rebuilds into exactly the new output", { timeout: BUILD_TIMEOUT }, async () => {
    const outDir = join(FIXTURES, "good", "target", "ui");
    writeFileSync(join(outDir, "leftover.txt"), "");
    const run = await buildFixture("good");
    assert.equal(run.code, 0, run.output);
    const descriptor = readDescriptor(join(FIXTURES, "good", "target", "parison-ui", "bundle.json"));
    assert.equal(descriptor.files.includes("leftover.txt"), false);
    assertDescribesOutput(descriptor, outDir, "fixture.good");
  });

  test("fails a bundle that contains React and leaves no descriptor", { timeout: BUILD_TIMEOUT }, async () => {
    const descriptorPath = join(FIXTURES, "bad-react", "target", "parison-ui", "bundle.json");
    mkdirSync(dirname(descriptorPath), { recursive: true });
    writeFileSync(descriptorPath, "{}");
    mkdirSync(join(FIXTURES, "bad-react", "target", "ui"), { recursive: true });
    writeFileSync(join(FIXTURES, "bad-react", "target", "ui", "entry-stale000.js"), "");
    const run = await buildFixture("bad-react");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /The module bundle of fixture\.bad-react cannot run in the shell:/);
    assert.match(run.output, /entry-[A-Za-z0-9_-]{8}\.js contains React itself \(react\/cjs\/react\.production\.js, /);
    assert.equal(existsSync(descriptorPath), false);
    const outDir = join(FIXTURES, "bad-react", "target", "ui");
    assert.deepEqual(existsSync(outDir) ? listFiles(outDir) : [], []);
  });

  test("fails a stylesheet with global rules and names each", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("global-css");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /src\/module\.css cannot run in the shell:/);
    assert.deepEqual(problemLines(run.output), [
      "the rule for \":root\" selects elements outside the module",
      "the rule for \"body\" selects elements outside the module",
      "the rule for \"button\" selects elements outside the module",
    ]);
    assert.equal(existsSync(join(FIXTURES, "global-css", "target", "parison-ui", "bundle.json")), false);
  });

  test("passes Tailwind's @property, @keyframes and @layer properties", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("tailwind-only");
    assert.equal(run.code, 0, run.output);
    const outDir = join(FIXTURES, "tailwind-only", "target", "ui");
    const descriptor = readDescriptor(join(FIXTURES, "tailwind-only", "target", "parison-ui", "bundle.json"));
    assert.deepEqual(descriptor.files, listFiles(outDir));
    const css = readFileSync(join(outDir, descriptor.styles[0] ?? ""), "utf8");
    assert.match(css, /@layer properties\{@supports/);
    assert.match(css, /@property --tw-translate-x\{/);
    assert.match(css, /@keyframes spin\{/);
    assert.ok(css.includes(`@media (width>=48rem){.md\\:hidden${scopeCondition("fixture.tailwind-only")}{display:none}}`),
      css);
    assert.deepEqual(unscopedSelectors(css, "fixture.tailwind-only"), []);
  });

  test("refuses an import of the test kit while resolving, and leaves no descriptor", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("forbidden");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /"@parison\/module-sdk\/testing" cannot be imported by a module UI \(imported by \S+[\\/]fixtures[\\/]forbidden[\\/]src[\\/]index\.ts\); it belongs to the shell\./);
    assert.equal(existsSync(join(FIXTURES, "forbidden", "target", "parison-ui", "bundle.json")), false);
  });

  test("refuses a live demo that brings its own demo host, and leaves no descriptor", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("demo-host");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /"@parison\/module-sdk\/host" cannot be imported by a module UI \(imported by \S+[\\/]fixtures[\\/]demo-host[\\/]src[\\/]Demo\.ts\); it belongs to the shell\./);
    assert.equal(existsSync(join(FIXTURES, "demo-host", "target", "parison-ui", "bundle.json")), false);
  });

  test("refuses the development JSX runtime in a production bundle", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("dev-runtime");
    assert.notEqual(run.code, 0, run.output);
    assert.deepEqual(problemLines(run.output).map((line) => line.replace(/^entry-[A-Za-z0-9_-]{8}\.js /, "")), [
      "imports \"react/jsx-dev-runtime\", whose jsxDEV is undefined in the production shell; compile JSX for production, "
        + "or import \"react/jsx-runtime\"",
    ]);
  });

  test("refuses a stylesheet imported with ?inline", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("css-inline");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /src\/global\.css is imported with \?inline; a module's stylesheets reach the page only as plain imports/);
  });

  test("checks a stylesheet imported with ?url like any other", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await buildFixture("css-url");
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /src\/global\.css cannot run in the shell:/);
    assert.deepEqual(problemLines(run.output), ["the rule for \"body\" selects elements outside the module"]);
    assert.equal(existsSync(join(FIXTURES, "css-url", "target", "parison-ui", "bundle.json")), false);
  });

  test("refuses a Vite root that belongs to another package than the one Vite runs in", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await runVite(FIXTURES, ["build", "good"]);
    assert.notEqual(run.code, 0, run.output);
    assert.match(run.output, /The Vite root \S+[\\/]fixtures[\\/]good belongs to the package \S+[\\/]fixtures[\\/]good, but Vite was started in \S+[\\/]module-sdk, whose build tools the preset loaded\. Run Vite from /);
  });
});

describe("module tests", () => {
  test("run under Vitest with the module's own vite.config.ts, React and test kit", { timeout: BUILD_TIMEOUT }, async () => {
    const run = await runVite(join(FIXTURES, "good"), ["run"], VITEST);
    assert.equal(run.code, 0, run.output);
    assert.match(run.output, /1 passed/);
  });
});

describe("scoping in the browser", () => {
  /** The browser, or `undefined` when none is installed. */
  const chromium = findChromium();

  test("keeps a module's utilities off the shell's elements and on the module's own", {
    timeout: patience(120_000),
    skip: chromium === undefined ? "no Chromium: set CHROMIUM to run the cascade test in a browser" : false,
  }, async () => {
    const fixture = join(FIXTURES, "scope-leak");
    const shell = await runVite(fixture, ["build", "--config", "shell.vite.config.ts"]);
    assert.equal(shell.code, 0, shell.output);
    const module = await runVite(fixture, ["build"]);
    assert.equal(module.code, 0, module.output);
    const descriptor = readDescriptor(join(fixture, "target", "parison-ui", "bundle.json"));
    const moduleCss = readFileSync(join(fixture, "target", "ui", descriptor.styles[0] ?? ""), "utf8");
    const shellCss = readFileSync(join(fixture, "target", "shell", "shell.css"), "utf8");
    assert.match(shellCss, /\.hidden\{display:none\}/);
    assert.match(moduleCss, /\.hidden:where\(/);

    const condition = scopeCondition("fixture.scope-leak");
    const page = (css: string): string => "<!doctype html><html><head><style>" + shellCss + "</style><style>" + css
      + "</style></head><body><nav id=\"shell\" class=\"hidden md:flex\">shell</nav>"
      + "<div class=\"pm-fixture--scope-leak\"><p id=\"module\" class=\"block md:hidden\">module</p>"
      + "<p id=\"module-small\" class=\"hidden\">hidden</p></div></body></html>";
    const pages = join(fixture, "target", "pages");
    mkdirSync(pages, { recursive: true });
    writeFileSync(join(pages, "scoped.html"), page(moduleCss));
    writeFileSync(join(pages, "unscoped.html"), page(moduleCss.replaceAll(condition, "")));
    const measure = "({ width: innerWidth, shell: getComputedStyle(document.getElementById(\"shell\")).display, "
      + "module: getComputedStyle(document.getElementById(\"module\")).display, "
      + "small: getComputedStyle(document.getElementById(\"module-small\")).display })";

    const scoped = await evaluateInPage(chromium ?? "", pathToFileURL(join(pages, "scoped.html")).href, 1280, 800, measure);
    assert.deepEqual(scoped, { width: 1280, shell: "flex", module: "none", small: "none" });
    // The control: without the scope condition the module's later `.hidden` beats the shell's `md:flex`.
    const unscoped = await evaluateInPage(chromium ?? "", pathToFileURL(join(pages, "unscoped.html")).href, 1280, 800,
      measure);
    assert.deepEqual(unscoped, { width: 1280, shell: "none", module: "none", small: "none" });
  });
});

describe("development server", () => {
  /** The server process. */
  let server: ReturnType<typeof spawn> | undefined;
  /** The server's output, for failure messages. */
  let output = "";
  /**
   * The address the test fetches from. The server listens on 127.0.0.1, because Node resolves `localhost` to IPv4
   * while Vite may bind it to IPv6 only; the URLs inside the served code keep the preset's `localhost` origin.
   */
  const origin = `http://127.0.0.1:${DEV_PORT}`;

  before(async () => {
    rmSync(join(FIXTURES, "good", "target", "vite"), { recursive: true, force: true });
    const env: NodeJS.ProcessEnv = { ...process.env, NO_COLOR: "1" };
    delete env["VITEST"];
    server = spawn(process.execPath, [VITE, "--host", "127.0.0.1", "--port", String(DEV_PORT), "--strictPort"],
      { cwd: join(FIXTURES, "good"), env });
    server.stdout?.on("data", (chunk: Buffer) => { output += chunk.toString(); });
    server.stderr?.on("data", (chunk: Buffer) => { output += chunk.toString(); });
    await poll(async () => (await get(`${origin}${DEV_DESCRIPTOR_PATH}`)).ok, patience(30_000), () => output);
  }, { timeout: patience(40_000) });

  after(() => {
    server?.kill();
  });

  test("describes the module with its entry and versions", { timeout: patience(30_000) }, async () => {
    const response = await get(`${origin}${DEV_DESCRIPTOR_PATH}`);
    assert.equal(response.headers.get("access-control-allow-origin"), "http://localhost:5173");
    const fromLoopback = await get(`${origin}${DEV_DESCRIPTOR_PATH}`, { Origin: "http://127.0.0.1:5173" });
    assert.equal(fromLoopback.headers.get("access-control-allow-origin"), "http://127.0.0.1:5173");
    const foreign = await get(`${origin}${DEV_DESCRIPTOR_PATH}`, { Origin: "http://evil.example" });
    assert.equal(foreign.headers.get("access-control-allow-origin"), "http://localhost:5173");
    assert.deepEqual(await response.json(), {
      formatVersion: 1, module: "fixture.good", entry: "src/index.ts", styles: [], files: [], ...VERSIONS,
    });
  });

  test("serves shims of the shell's shared modules, readable by the shell", { timeout: patience(30_000) }, async () => {
    const react = await get(`${origin}/@parison-shim/react.js`);
    assert.equal(react.headers.get("content-type"), "text/javascript; charset=utf-8");
    assert.equal(react.headers.get("access-control-allow-origin"), "http://localhost:5173");
    assert.equal(await react.text(), "export * from \"react\";\nexport { default } from \"react\";\n");
    assert.equal(await (await get(`${origin}/@parison-shim/parison-ui.js`)).text(), "export * from \"@parison/ui\";\n");
  });

  test("rewrites shared imports to the shims and adds the probe", { timeout: patience(30_000) }, async () => {
    const entry = await (await get(`${origin}/src/index.ts`)).text();
    assert.match(entry, /from "http:\/\/localhost:5220\/@parison-shim\/parison-module-sdk\.js"/);
    assert.match(entry, /import \{ useState as __parisonProbeUseState \} from "http:\/\/localhost:5220\/@parison-shim\/react\.js"/);
    assert.match(entry, /export const __parisonProbe = /);
    const view = await (await get(`${origin}/src/NoteEditor.tsx`)).text();
    assert.match(view, /from "http:\/\/localhost:5220\/@parison-shim\/react-jsx-dev-runtime\.js"/);
    assert.match(view, /from "http:\/\/localhost:5220\/@parison-shim\/react-dom\.js"/);
    assert.match(view, /from "http:\/\/localhost:5173\/@react-refresh"/);
  });

  test("checks and scopes the module's stylesheets", { timeout: patience(30_000) }, async () => {
    const css = await (await get(`${origin}/src/module.css?direct`)).text();
    assert.ok(css.includes(`.good-note td${GOOD_SCOPE}`), css);
    assert.deepEqual(unscopedSelectors(css, "fixture.good"), []);
  });

  test("pre-bundles lucide-react and a hook library against the shell's React", { timeout: patience(60_000) }, async () => {
    const bodies = new Map<string, string>();
    await poll(async () => {
      bodies.clear();
      const view = await (await get(`${origin}/src/NoteEditor.tsx`)).text();
      for (const [, url] of view.matchAll(/from "(\/target\/vite\/deps\/(?:lucide-react|@radix-ui_react-use-callback-ref|cjs-hooks)\.js\?v=\w+)"/g)) {
        const response = await get(`${origin}${url}`);
        const body = await response.text();
        if (!response.ok || body.length === 0) {
          return false;
        }
        bodies.set(url ?? "", body);
      }
      return bodies.size === 3;
    }, patience(45_000), () => output);
    for (const [url, body] of bodies) {
      assert.doesNotMatch(body, /react\.transitional\.element|__CLIENT_INTERNALS|__require\(/, url);
      if (!url.includes("cjs-hooks")) {
        assert.match(body, /from "http:\/\/localhost:5220\/@parison-shim\/react\.js"/, url);
      }
    }
    // The CommonJS library's require("react") becomes a virtual module that re-exports the shell's React.
    const hooks = [...bodies].find(([url]) => url.includes("cjs-hooks"))?.[1] ?? "";
    const required = /from "(\/target\/vite\/deps\/_parison-required_react-[\w-]+\.js\?v=\w+)"/.exec(hooks)?.[1];
    assert.ok(required !== undefined, hooks);
    const virtual = await (await get(`${origin}${required}`)).text();
    assert.match(virtual, /from "http:\/\/localhost:5220\/@parison-shim\/react\.js"/);
  });
});

describe("module outside the workspace", () => {
  /** The temporary directory of the test. */
  let directory = "";

  before(() => {
    // The native call also expands the short names Windows may give the temporary directory, as Vite does in its ids.
    directory = realpathSync.native(mkdtempSync(join(tmpdir(), "parison-outside-")));
  });

  after(() => {
    rmSync(directory, { recursive: true, force: true });
  });

  test("builds from packed tarballs with its own tools and the default layout", { timeout: patience(180_000) }, async () => {
    const project = join(directory, "acme-notes");
    const web = join(project, "src", "main", "web");
    const tarballs = join(web, "tarballs");
    cpSync(join(FIXTURES, "outside"), project, { recursive: true });
    mkdirSync(tarballs);
    installPackedModule(REPOSITORY, tarballs, web);
    assert.equal(lstatSync(join(web, "node_modules", "@parison", "module-sdk")).isSymbolicLink(), false);
    assert.ok(existsSync(join(web, "node_modules", "@vitejs", "plugin-react", "package.json")));

    const run = await runVite(web, ["build"], join(web, "node_modules", "vite", "bin", "vite.js"));
    assert.equal(run.code, 0, run.output);
    const outDir = join(project, "target", "classes", "META-INF", "parison", "ui");
    assertDescribesOutput(readDescriptor(join(project, "target", "parison-ui", "bundle.json")), outDir, "acme.notes");
  });
});

/**
 * Fetches a URL with a bounded wait.
 *
 * @param url - the URL
 * @param headers - extra request headers
 * @returns the response
 * @throws Error if no response arrives within ten seconds
 */
function get(url: string, headers: Readonly<Record<string, string>> = {}): Promise<Response> {
  return fetch(url, { headers, signal: AbortSignal.timeout(patience(10_000)) });
}

/**
 * Polls a condition until it holds.
 *
 * @param condition - the condition; a rejection counts as not yet
 * @param timeout - the longest wait in milliseconds
 * @param describe - what to report when the time runs out
 * @throws Error when the condition does not hold in time
 */
async function poll(condition: () => Promise<boolean>, timeout: number, describe: () => string): Promise<void> {
  const deadline = Date.now() + timeout;
  while (Date.now() < deadline) {
    if (await condition().catch(() => false)) {
      return;
    }
    await new Promise((resolveWait) => setTimeout(resolveWait, 100));
  }
  throw new Error(`The condition did not hold within ${timeout} ms.\n${describe()}`);
}
