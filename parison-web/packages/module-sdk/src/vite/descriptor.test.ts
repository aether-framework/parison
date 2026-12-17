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
 * Tests of the bundle descriptor.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { describe, test } from "node:test";

import { createDescriptor, listFiles, MAX_PATH_LENGTH, pathProblem } from "./descriptor.ts";

/** The versions used by every descriptor of these tests. */
const VERSIONS = { sdk: "0.1.0", react: "19.3.1", radix: "1.8.1", tailwindcss: "4.3.5" };

describe("pathProblem", () => {
  test("accepts paths of the allowed segments", () => {
    for (const path of ["entry-3f2a1b9c.js", "chunks/TableEditor-1a2b_3c4d.js", "assets/a.b.c-D.png", "a/b/c/d.js"]) {
      assert.equal(pathProblem(path), undefined, path);
    }
  });

  test("accepts a path at the limit and rejects one over it", () => {
    assert.equal(MAX_PATH_LENGTH, 200);
    assert.equal(pathProblem("a".repeat(197) + ".js"), undefined);
    assert.equal(pathProblem("a".repeat(198) + ".js"), `"${"a".repeat(198)}.js" must have 1 to 200 characters`);
  });

  test("rejects empty, dot, empty and foreign segments", () => {
    for (const path of ["", ".", "..", "a/../b.js", "./a.js", "a//b.js", "/a.js", "a/", "a b.js", "a\\b.js", "ä.js",
      "a+b.js", "a?.js"]) {
      assert.notEqual(pathProblem(path), undefined, path);
    }
  });

  test("accepts what the module manifest accepts", () => {
    for (const path of ["chunks/TableEditor-1a2b3c4d.js", "a_b/C.d-e/f.css", ".vite/manifest.json", "console.js",
      "com10.js"]) {
      assert.equal(pathProblem(path), undefined, path);
    }
  });

  test("rejects what the module manifest rejects", () => {
    for (const path of ["...", "a./b.js", "chunks/a.js.", ".", "", "/entry.js", "chunks/", "chunks//a.js", "./a.js",
      "chunks/../a.js", "..", "chunks\\a.js", "a b.js", "ä.js", "a%2e.js"]) {
      assert.notEqual(pathProblem(path), undefined, path);
    }
  });

  test("rejects a segment that ends in a dot", () => {
    assert.equal(pathProblem("chunks/a.js."), "\"chunks/a.js.\" has a segment that ends in \".\"");
    assert.equal(pathProblem("a./b.js"), "\"a./b.js\" has a segment that ends in \".\"");
  });

  test("rejects device names Windows reserves, in any case and with any extension", () => {
    for (const path of ["CON", "con.js", "Prn.css", "aux", "NUL.txt.js", "chunks/com1.js", "COM0", "lpt9.css",
      "LPT5/a.js"]) {
      assert.notEqual(pathProblem(path), undefined, path);
    }
    assert.equal(pathProblem("chunks/com1.js"), "\"chunks/com1.js\" has the segment \"com1.js\", a name Windows "
      + "reserves for a device");
  });
});

describe("createDescriptor", () => {
  test("sorts the files by code units and keeps the styles in order", () => {
    const descriptor = createDescriptor("core.translation", "entry-a.js", ["style-b.css"],
      ["style-b.css", "entry-a.js", "chunks/Z-1.js", "chunks/a-2.js", "assets/B-3.png"], VERSIONS);
    assert.deepEqual(descriptor, {
      formatVersion: 1,
      module: "core.translation",
      entry: "entry-a.js",
      styles: ["style-b.css"],
      files: ["assets/B-3.png", "chunks/Z-1.js", "chunks/a-2.js", "entry-a.js", "style-b.css"],
      sdk: "0.1.0",
      react: "19.3.1",
      radix: "1.8.1",
      tailwindcss: "4.3.5",
    });
  });

  test("lists a file only once", () => {
    assert.deepEqual(createDescriptor("a.b", "entry-a.js", [], ["entry-a.js", "entry-a.js"], VERSIONS).files, ["entry-a.js"]);
  });

  test("rejects a reserved device name among the files", () => {
    assert.throws(() => createDescriptor("a.b", "entry-3f2a1b9c.js", ["nul.css"], ["entry-3f2a1b9c.js", "nul.css"],
      VERSIONS), /^Error: The module bundle cannot be described:\n- "nul\.css" has the segment "nul\.css"/);
  });

  test("rejects two files whose paths differ only in case", () => {
    assert.throws(() => createDescriptor("a.b", "entry-3f2a1b9c.js", [], ["entry-3f2a1b9c.js", "Entry-3f2a1b9c.js"],
      VERSIONS), {
      message: "The module bundle cannot be described:\n"
        + "- the file paths Entry-3f2a1b9c.js and entry-3f2a1b9c.js differ only in case; a file system that ignores "
        + "case cannot hold both",
    });
    assert.throws(() => createDescriptor("a.b", "entry-3f2a1b9c.js", [], ["entry-3f2a1b9c.js", "chunks/a.js",
      "Chunks/b.js", "CHUNKS/a.js"], VERSIONS), {
      message: "The module bundle cannot be described:\n"
        + "- the file paths CHUNKS/a.js and chunks/a.js differ only in case; a file system that ignores case cannot "
        + "hold both",
    });
  });

  test("reports every problem at once", () => {
    assert.throws(() => createDescriptor("a.b", "entry-a.mjs", ["style.txt", "gone.css"], ["entry-a.mjs", "style.txt",
      "bad name.js"], VERSIONS), {
      message: "The module bundle cannot be described:\n"
        + "- \"bad name.js\" may only consist of segments of letters, digits, \".\", \"_\" and \"-\" separated by \"/\"\n"
        + "- the entry \"entry-a.mjs\" must be a .js file\n"
        + "- the stylesheet \"style.txt\" must be a .css file\n"
        + "- \"gone.css\" is not among the output files",
    });
  });
});

describe("listFiles", () => {
  test("lists nested files with slashes, sorted, without directories", () => {
    const directory = mkdtempSync(join(tmpdir(), "parison-descriptor-"));
    try {
      mkdirSync(join(directory, "chunks", "deep"), { recursive: true });
      mkdirSync(join(directory, "empty"));
      for (const file of ["style-a.css", "entry-b.js", "chunks/X-c.js", "chunks/deep/y.js"]) {
        writeFileSync(join(directory, file), "");
      }
      assert.deepEqual(listFiles(directory), ["chunks/X-c.js", "chunks/deep/y.js", "entry-b.js", "style-a.css"]);
    } finally {
      rmSync(directory, { recursive: true, force: true });
    }
  });
});
