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
 * Tests of `scripts/check-shared.mjs`, run as the build runs it, against hand-made shell outputs.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { after, before, describe, test } from "node:test";
import { fileURLToPath } from "node:url";

import { patience } from "../packages/module-sdk/src/testing/patience.ts";

/** The script under test. */
const SCRIPT = join(dirname(dirname(fileURLToPath(import.meta.url))), "scripts", "check-shared.mjs");

/** A correct import map, as the build writes it. */
const IMPORTS: Record<string, string> = {
  react: "/assets/shared-react-A.js",
  "react/jsx-runtime": "/assets/shared-react-jsx-runtime-A.js",
  "react/jsx-dev-runtime": "/assets/shared-react-jsx-dev-runtime-A.js",
  "react/compiler-runtime": "/assets/shared-react-compiler-runtime-A.js",
  "react-dom": "/assets/shared-react-dom-A.js",
  "@parison/module-sdk": "/assets/shared-parison-module-sdk-A.js",
  "@parison/ui": "/assets/shared-parison-ui-A.js",
};

/** The parts of a shell output a case can change. */
interface Shell {
  /** The text of the inline import map. */
  readonly mapText: string;
  /** The HTML before the import map, inside `<head>`. */
  readonly beforeMap: string;
  /** The HTML after the import map, inside `<head>`. */
  readonly afterMap: string;
  /** The files below the output directory besides `index.html` and `parison-shell.json`, by path. */
  readonly files: Readonly<Record<string, string>>;
  /** The shell manifest, or `undefined` to leave it out. */
  readonly manifest: Record<string, unknown> | undefined;
}

/**
 * Builds a correct shell output: one copy of each implementation, a wrapper per shared specifier, and a script that
 * reads a boot id from the API.
 *
 * @returns the output
 */
function correctShell(): Shell {
  const mapText = JSON.stringify({ imports: IMPORTS });
  const files: Record<string, string> = {
    "assets/react-A.js": "var e={};e.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE=T,e.useState=u;",
    "assets/react-dom-A.js": "var e={};e.__DOM_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE=a;",
    "assets/jsx-runtime-A.js": "var e={};e.Fragment=n,e.jsx=r,e.jsxs=r;",
    "assets/index-A.js": "const s=await fetch(`/api/v1/system`);console.log(s.bootId);",
    "favicon.svg": "<svg xmlns=\"http://www.w3.org/2000/svg\"/>",
  };
  for (const url of Object.values(IMPORTS)) {
    files[url.slice(1)] = "var n=e.__CLIENT_INTERNALS_DO_NOT_USE_OR_WARN_USERS_THEY_CANNOT_UPGRADE,j=e.jsxs;export{n as a,j as b};";
  }
  return {
    mapText,
    beforeMap: '\n    <meta charset="UTF-8" />\n    <title>Parison</title>\n    <link rel="icon" href="/favicon.svg" />\n    ',
    afterMap: '\n    <script type="module" crossorigin src="/assets/index-A.js"></script>\n',
    files,
    manifest: {
      formatVersion: 1,
      sdk: "0.1.0",
      react: "19.3.1",
      radix: "1.8.1",
      tailwindcss: "4.3.5",
      imports: IMPORTS,
      importMapSha256: "",
    },
  };
}

/** The base directory of every case's output. */
let base = "";

/** The number of the next case directory. */
let next = 0;

/**
 * Writes a shell output and runs the script on it.
 *
 * @param shell - the output
 * @param hashOf - the text whose hash the manifest records; the map's text unless given
 * @returns the exit status and the error output
 */
function check(shell: Shell, hashOf?: string): { readonly status: number | null; readonly stderr: string } {
  const dir = join(base, String(next++));
  for (const [path, content] of Object.entries(shell.files)) {
    mkdirSync(dirname(join(dir, path)), { recursive: true });
    writeFileSync(join(dir, path), content);
  }
  mkdirSync(dir, { recursive: true });
  writeFileSync(
    join(dir, "index.html"),
    `<!doctype html>\n<html lang="en">\n  <head>${shell.beforeMap}<script type="importmap">${shell.mapText}</script>` +
      `${shell.afterMap}  </head>\n  <body><div id="root"></div></body>\n</html>\n`,
  );
  if (shell.manifest !== undefined) {
    const hash = createHash("sha256").update(hashOf ?? shell.mapText, "utf8").digest("base64");
    const manifest = { ...shell.manifest };
    if (manifest["importMapSha256"] === "") {
      manifest["importMapSha256"] = `sha256-${hash}`;
    }
    writeFileSync(join(dir, "parison-shell.json"), JSON.stringify(manifest, null, 2));
  }
  const result = spawnSync(process.execPath, [SCRIPT, dir], { encoding: "utf8", timeout: patience(30_000) });
  return { status: result.status, stderr: result.stderr };
}

/**
 * Asserts that the script rejects an output with a message containing the given text.
 *
 * @param result - the script's result
 * @param text - the expected part of the message
 */
function assertProblem(result: { readonly status: number | null; readonly stderr: string }, text: string): void {
  assert.equal(result.status, 1, result.stderr);
  assert.ok(result.stderr.includes(text), `expected "${text}" in:\n${result.stderr}`);
}

describe("check-shared.mjs", () => {
  before(() => {
    base = mkdtempSync(join(tmpdir(), "parison-check-shared-"));
  });

  after(() => {
    rmSync(base, { recursive: true, force: true });
  });

  test("accepts a correct shell, including a boot id read by a script", () => {
    const result = check(correctShell());
    assert.equal(result.status, 0, result.stderr);
  });

  test("rejects a second copy of React", () => {
    const shell = correctShell();
    const result = check({ ...shell, files: { ...shell.files, "assets/copy-B.js": shell.files["assets/react-A.js"] ?? "" } });
    assertProblem(result, "the implementation of react must be in exactly one file, found in assets/copy-B.js, assets/react-A.js");
  });

  test("rejects a build without react-dom or the JSX runtime", () => {
    const shell = correctShell();
    const files = { ...shell.files, "assets/react-dom-A.js": "", "assets/jsx-runtime-A.js": "" };
    const result = check({ ...shell, files });
    assertProblem(result, "the implementation of react-dom must be in exactly one file, found in no file");
    assertProblem(result, "the implementation of react/jsx-runtime must be in exactly one file, found in no file");
  });

  test("rejects a missing map target", () => {
    const shell = correctShell();
    const files = Object.fromEntries(Object.entries(shell.files).filter(([path]) => path !== "assets/shared-react-dom-A.js"));
    assertProblem(check({ ...shell, files }), "the import map target of react-dom does not exist: /assets/shared-react-dom-A.js");
  });

  test("rejects a target that is not an absolute path to a script", () => {
    const shell = correctShell();
    const imports = { ...IMPORTS, "@parison/ui": "assets/shared-parison-ui-A.js" };
    const result = check({ ...shell, mapText: JSON.stringify({ imports }), manifest: { ...shell.manifest, imports } });
    assertProblem(result, "the import map target of @parison/ui must be an absolute path to a script");
  });

  test("rejects a map that misses a shared specifier", () => {
    const shell = correctShell();
    const imports = Object.fromEntries(Object.entries(IMPORTS).filter(([specifier]) => specifier !== "@parison/ui"));
    const result = check({ ...shell, mapText: JSON.stringify({ imports }), manifest: { ...shell.manifest, imports } });
    assertProblem(result, "the import map must list exactly react, react/jsx-runtime");
  });

  test("rejects a map after a script", () => {
    const shell = correctShell();
    const result = check({ ...shell, beforeMap: `${shell.beforeMap}<script src="/early.js"></script>` });
    assertProblem(result, "the import map must come before every script and preload in <head>");
  });

  test("rejects a map after a module preload", () => {
    const shell = correctShell();
    const result = check({ ...shell, beforeMap: `${shell.beforeMap}<link rel="modulepreload" href="/assets/index-A.js">` });
    assertProblem(result, "the import map must come before every script and preload in <head>");
  });

  test("rejects a map outside <head>", () => {
    const shell = correctShell();
    const result = check({ ...shell, beforeMap: `${shell.beforeMap}</head><body>`, afterMap: "</body><head>" });
    assertProblem(result, "the import map must be inside <head>");
  });

  test("rejects two import maps", () => {
    const shell = correctShell();
    const result = check({ ...shell, afterMap: `<script type="importmap">{"imports":{}}</script>${shell.afterMap}` });
    assertProblem(result, "index.html must carry exactly one inline import map, found 2");
  });

  test("rejects a charset declared after the first 1024 bytes", () => {
    const shell = correctShell();
    const result = check({ ...shell, beforeMap: `<title>${"x".repeat(1100)}</title>${shell.beforeMap}` });
    assertProblem(result, "<meta charset> must lie within the first 1024 bytes of index.html");
  });

  test("rejects a manifest hash that differs from the inline map", () => {
    const result = check(correctShell(), '{"imports":{}}');
    assertProblem(result, "parison-shell.json has importMapSha256 sha256-");
    assertProblem(result, "the inline import map hashes to sha256-");
  });

  test("rejects a manifest whose imports differ from the inline map", () => {
    const shell = correctShell();
    const result = check({ ...shell, manifest: { ...shell.manifest, imports: { ...IMPORTS, react: "/assets/other.js" } } });
    assertProblem(result, "parison-shell.json lists other imports than the inline import map");
  });

  test("rejects a manifest without versions or with another format", () => {
    const shell = correctShell();
    const result = check({ ...shell, manifest: { ...shell.manifest, formatVersion: 2, radix: undefined } });
    assertProblem(result, "parison-shell.json has formatVersion 2, expected 1");
    assertProblem(result, "parison-shell.json has no version for radix");
  });

  test("rejects a missing manifest", () => {
    assertProblem(check({ ...correctShell(), manifest: undefined }), "parison-shell.json does not exist");
  });

  test("rejects a boot id in index.html", () => {
    const shell = correctShell();
    const result = check({ ...shell, beforeMap: `${shell.beforeMap}<meta name="parison-boot-id" content="1" />` });
    assertProblem(result, "index.html mentions a boot id");
  });

  test("rejects a boot id in a static JSON file", () => {
    const shell = correctShell();
    const result = check({ ...shell, files: { ...shell.files, "assets/boot.json": '{"bootId":"x"}' } });
    assertProblem(result, "assets/boot.json mentions a boot id");
  });

  test("rejects an output without index.html", () => {
    const dir = join(base, "empty");
    mkdirSync(dir);
    const result = spawnSync(process.execPath, [SCRIPT, dir], { encoding: "utf8", timeout: patience(30_000) });
    assertProblem({ status: result.status, stderr: result.stderr }, "index.html does not exist");
  });

  test("exits with status 2 without a directory", () => {
    const result = spawnSync(process.execPath, [SCRIPT], { encoding: "utf8", timeout: patience(30_000) });
    assert.equal(result.status, 2);
    assert.ok(result.stderr.includes("usage: node scripts/check-shared.mjs"));
  });
});
