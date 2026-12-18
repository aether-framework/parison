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
 * Tests what `structure.mjs` reports, on invented trees: each rule at its limit and one past it, the files a rule
 * leaves out, and that the script ends with 0 even where it cannot list the files.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { after, describe, test } from "node:test";

import {
  LIMITS, analyze, classifySource, concerns, format, lineCount, moduleSpecifiers, reachesIntoSource, scan,
} from "./structure.mjs";

/** The directories the tests created, removed after them. */
const created = [];

after(() => {
  for (const directory of created) {
    rmSync(directory, { recursive: true, force: true });
  }
});

/** A package map with the two npm packages of the shell. */
const PACKAGES = new Map([["@parison/module-sdk", "parison-web/packages/module-sdk"],
  ["@parison/ui", "parison-web/packages/ui"]]);

/**
 * Returns `count` invented Java sources of one package.
 *
 * @param artifact - the artifact directory
 * @param kind - `main` or `test`
 * @param count - how many
 * @returns the files
 */
function javaPackage(artifact, kind, count) {
  return Array.from({ length: count }, (_, index) => ({
    path: `${artifact}/src/${kind}/java/com/example/feature/Type${index}.java`,
    text: `package com.example.feature;\n\nfinal class Type${index} {\n}\n`,
  }));
}

/**
 * Returns a text of exactly `count` lines, ending with a line break.
 *
 * @param count - the number of lines
 * @returns the text
 */
function linesOf(count) {
  return "x\n".repeat(count);
}

describe("classifySource", () => {
  test("places Java sources by artifact, kind and package", () => {
    assert.deepEqual(classifySource("parison-server/src/main/java/de/example/a/B.java"),
      { language: "java", kind: "main", artifact: "parison-server", unit: "de.example.a" });
    assert.deepEqual(classifySource("x/y/src/test/java/de/example/BTest.java"),
      { language: "java", kind: "test", artifact: "x/y", unit: "de.example" });
  });

  test("places TypeScript sources by directory, tests and test support apart", () => {
    assert.equal(classifySource("parison-web/src/editor/Editor.tsx").kind, "main");
    assert.equal(classifySource("parison-web/src/editor/Editor.test.tsx").kind, "test");
    assert.equal(classifySource("parison-web/src/editor/fixture.chaos.test-support.ts").kind, "test");
    assert.equal(classifySource("parison-web/src/editor/Editor.tsx").unit, "parison-web/src/editor");
  });

  test("leaves out fixtures, node_modules, build output and other files", () => {
    assert.equal(classifySource("parison-web/packages/module-sdk/fixtures/good/src/module.ts"), null);
    assert.equal(classifySource("node_modules/x/index.ts"), null);
    assert.equal(classifySource("parison-web/target/dist/index.ts"), null);
    assert.equal(classifySource("README.md"), null);
    assert.deepEqual(classifySource("scripts/check-changed.mjs"), { language: "other" });
  });
});

describe("analyze", () => {
  test("names a Java package past the file limit, not one at it", () => {
    const at = analyze(javaPackage("a", "main", LIMITS.files), PACKAGES);
    const past = analyze(javaPackage("a", "main", LIMITS.files + 1), PACKAGES);

    assert.deepEqual(at.crowded, []);
    assert.deepEqual(past.crowded, [{ language: "java", kind: "main", artifact: "a", unit: "com.example.feature",
      count: LIMITS.files + 1 }]);
  });

  test("counts main and test sources apart and leaves out package-info.java", () => {
    const files = [...javaPackage("a", "main", LIMITS.files), ...javaPackage("a", "test", LIMITS.files),
      { path: "a/src/main/java/com/example/feature/package-info.java", text: "package com.example.feature;\n" }];

    assert.deepEqual(analyze(files, PACKAGES).crowded, []);
  });

  test("counts the same package in two artifacts apart", () => {
    const files = [...javaPackage("a", "main", 20), ...javaPackage("b", "main", 20)];

    assert.deepEqual(analyze(files, PACKAGES).crowded, []);
  });

  test("names a TypeScript directory past the limit, counting only what is not a test", () => {
    const sources = Array.from({ length: LIMITS.files }, (_, index) => ({ path: `w/src/view/f${index}.ts`, text: "" }));
    const tests = Array.from({ length: 10 }, (_, index) => ({ path: `w/src/view/f${index}.test.ts`, text: "" }));

    assert.deepEqual(analyze([...sources, ...tests], PACKAGES).crowded, []);
    assert.deepEqual(analyze([...sources, { path: "w/src/view/one-more.tsx", text: "" }], PACKAGES).crowded,
      [{ language: "ts", kind: "main", artifact: null, unit: "w/src/view", count: LIMITS.files + 1 }]);
  });

  test("names a file past the line limit, not one at it, in every language", () => {
    const files = [
      { path: "a/src/main/java/p/AtLimit.java", text: linesOf(LIMITS.lines) },
      { path: "a/src/main/java/p/Long.java", text: linesOf(LIMITS.lines + 1) },
      { path: "w/src/long.test.ts", text: linesOf(LIMITS.lines + 2) },
      { path: "scripts/long.mjs", text: linesOf(LIMITS.lines + 3) },
    ];

    assert.deepEqual(analyze(files, PACKAGES).long, [
      { path: "scripts/long.mjs", lines: LIMITS.lines + 3 },
      { path: "w/src/long.test.ts", lines: LIMITS.lines + 2 },
      { path: "a/src/main/java/p/Long.java", lines: LIMITS.lines + 1 },
    ]);
  });

  test("names a deep import from outside the package, not one inside it or from the build", () => {
    const deep = "import { x } from \"@parison/module-sdk/src/grid/model.ts\";\n";
    const files = [
      { path: "parison-web/src/editor/a.ts", text: deep },
      { path: "parison-web/packages/module-sdk/src/b.test.ts", text: deep },
      { path: "parison-web/build/c.ts", text: deep },
      { path: "parison-web/src/editor/d.ts", text: "import { x } from \"@parison/module-sdk\";\n" },
      { path: "parison-web/src/editor/e.ts", text: "await import('@parison/ui/src/lib/cn.ts');\n" },
    ];

    assert.deepEqual(analyze(files, PACKAGES).deepImports, [
      { path: "parison-web/src/editor/a.ts", specifier: "@parison/module-sdk/src/grid/model.ts" },
      { path: "parison-web/src/editor/e.ts", specifier: "@parison/ui/src/lib/cn.ts" },
    ]);
  });

  test("names a relative import that climbs into another package's src, not one that stays in its own package", () => {
    const files = [
      {
        path: "parison-web/src/editor/f.test.ts",
        text: "import { relativeTime } from \"../../packages/ui/src/lib/format.ts\";\n",
      },
      {
        path: "parison-web/src/modules/g.test.tsx",
        text: "import {\n  a,\n  b,\n} from \"../../packages/module-sdk/src/testing/fakeHost\";\n",
      },
      {
        path: "parison-web/src/editor/h.test.tsx",
        text: "vi.mock(\"../../packages/ui/src/lib/cn.ts\", () => ({}));\n",
      },
      { path: "parison-web/packages/ui/src/i.ts", text: "import { cn } from \"./lib/cn.ts\";\n" },
      {
        path: "parison-web/packages/ui/src/lib/j.ts",
        text: "import { x } from \"../../../module-sdk/src/grid/model.ts\";\n",
      },
      { path: "parison-web/src/editor/k.ts", text: "import { x } from \"../../test/chaos.test-support.ts\";\n" },
    ];

    assert.deepEqual(analyze(files, PACKAGES).deepImports, [
      { path: "parison-web/packages/ui/src/lib/j.ts", specifier: "../../../module-sdk/src/grid/model.ts" },
      { path: "parison-web/src/editor/f.test.ts", specifier: "../../packages/ui/src/lib/format.ts" },
      { path: "parison-web/src/editor/h.test.tsx", specifier: "../../packages/ui/src/lib/cn.ts" },
      { path: "parison-web/src/modules/g.test.tsx", specifier: "../../packages/module-sdk/src/testing/fakeHost" },
    ]);
  });

  test("counts module specifiers only, not a path a string or a comment mentions", () => {
    const text = [
      "/**",
      " * A specifier `@parison/<package>/src/...` bypasses the exports map, as in import(\"@parison/ui/src/a.ts\").",
      " */",
      "import { cn } from \"@parison/ui\";",
      "import \"./side-effect.css\";",
      "export { x } from './x.ts';",
      "const sample = \"import { y } from \\\"@parison/ui/src/lib/cn.ts\\\";\\n\";",
      "const call = \"await import('@parison/ui/src/lib/cn.ts');\";",
      "// await import(\"@parison/ui/src/lib/cn.ts\");",
      "const late = await import(\"./late.ts\");",
    ].join("\n");

    assert.deepEqual(moduleSpecifiers(text), ["@parison/ui", "./side-effect.css", "./x.ts", "./late.ts"]);
  });

  test("tells a reach into another package's src from an import of its entry or of the file's own package", () => {
    const from = "parison-web/src/editor/a.ts";
    assert.equal(reachesIntoSource(from, "@parison/ui/src/lib/cn.ts", PACKAGES), true);
    assert.equal(reachesIntoSource(from, "@parison/ui", PACKAGES), false);
    assert.equal(reachesIntoSource(from, "../../packages/ui/src/lib/cn.ts", PACKAGES), true);
    assert.equal(reachesIntoSource(from, "../../packages/ui/package.json", PACKAGES), false);
    assert.equal(reachesIntoSource("parison-web/packages/ui/src/a.ts", "@parison/ui/src/lib/cn.ts", PACKAGES), false);
    assert.equal(reachesIntoSource("parison-web/packages/ui/src/a.ts", "./lib/cn.ts", PACKAGES), false);
  });

  test("finds no deep import in its own sources, whose tests hold sample imports in strings", () => {
    const here = dirname(fileURLToPath(import.meta.url));
    const files = ["structure.mjs", "structure.test.mjs"].map((name) => ({
      path: `scripts/${name}`,
      text: readFileSync(join(here, name), "utf8"),
    }));

    assert.deepEqual(analyze(files, PACKAGES).deepImports, []);
  });

  test("names an internal import from another artifact, not from the owner, the server or a listed host", () => {
    const owner = "parison-core-modules/parison-module-map-api";
    const internal = { path: `${owner}/src/main/java/de/example/map/api/internal/Fields.java`,
      text: "package de.example.map.api.internal;\n" };
    const importing = "import de.example.map.api.internal.Fields;\nimport static de.example.map.api.internal"
      + ".Fields.read;\n";
    const files = [internal,
      { path: `${owner}/src/main/java/de/example/map/api/Property.java`, text: importing },
      { path: `${owner}/src/test/java/de/example/map/api/PropertyTest.java`, text: importing },
      { path: "parison-server/src/main/java/de/example/server/Uses.java", text: importing },
      { path: "parison-core-modules/parison-module-map/src/main/java/de/example/map/Uses.java", text: importing },
      { path: "parison-examples/src/main/java/de/example/examples/Uses.java", text: importing },
      { path: "parison-examples/src/main/java/de/example/examples/Own.java",
        text: "import de.example.examples.internal.Missing;\n" }];

    assert.deepEqual(analyze(files, PACKAGES).internalImports, [
      { path: "parison-examples/src/main/java/de/example/examples/Uses.java",
        imported: "de.example.map.api.internal.Fields", owner },
      { path: "parison-examples/src/main/java/de/example/examples/Uses.java",
        imported: "de.example.map.api.internal.Fields.read", owner },
    ]);
  });

  test("finds the owner of an internal package that holds only sub-packages", () => {
    const files = [
      { path: "lib/src/main/java/de/example/internal/codec/Codec.java", text: "package de.example.internal.codec;\n" },
      { path: "app/src/main/java/de/example/app/App.java", text: "import de.example.internal.codec.Codec;\n" },
    ];

    assert.deepEqual(analyze(files, PACKAGES).internalImports,
      [{ path: "app/src/main/java/de/example/app/App.java", imported: "de.example.internal.codec.Codec",
        owner: "lib" }]);
  });
});

describe("lineCount", () => {
  test("counts lines as an editor shows them", () => {
    assert.equal(lineCount(""), 0);
    assert.equal(lineCount("a"), 1);
    assert.equal(lineCount("a\n"), 1);
    assert.equal(lineCount("a\nb"), 2);
    assert.equal(lineCount("a\n\n"), 2);
  });
});

describe("format", () => {
  const findings = analyze([...javaPackage("a", "main", LIMITS.files + 1),
    { path: "w/src/big.ts", text: linesOf(LIMITS.lines + 1) }], PACKAGES);

  test("prints every rule with its count, and says it never fails the build", () => {
    const report = format(findings);

    assert.match(report, /a report; it never fails the build/);
    assert.match(report, /Packages and directories over 25 files: 1\n +26 {2}java main {2}a com\.example\.feature/);
    assert.match(report, /Files over 1,500 lines: 1\n +1,501 {2}w\/src\/big\.ts/);
    assert.match(report, /Deep imports into another package's src: 0/);
    assert.match(report, /Imports of internal packages from outside their artifact: 0/);
  });

  test("keeps only the findings that concern the given paths", () => {
    const report = format(findings, ["a/src/main/java/com/example/feature/New.java"]);

    assert.match(report, /of what changed/);
    assert.match(report, /over 25 files: 1/);
    assert.match(report, /over 1,500 lines: 0/);
    assert.equal(concerns(findings.long[0], ["w/src/big.ts"]), true);
    assert.equal(concerns(findings.crowded[0], ["a/src/test/java/com/example/feature/T.java"]), false);
  });
});

describe("scan and the command", () => {
  test("reads the tracked sources and the npm package names of a repository", () => {
    const root = mkdtempSync(join(tmpdir(), "parison-structure-"));
    created.push(root);
    const write = (path, text) => {
      mkdirSync(dirname(join(root, path)), { recursive: true });
      writeFileSync(join(root, path), text);
    };
    write("w/package.json", JSON.stringify({ name: "@parison/ui" }));
    write("w/src/a.ts", "export {};\n");
    write("w/src/untracked.ts", "export {};\n");
    write("notes.md", "# notes\n");
    execFileSync("git", ["init", "-q"], { cwd: root });
    execFileSync("git", ["add", "w/package.json", "w/src/a.ts", "notes.md"], { cwd: root });

    const { files, packages } = scan(root);

    assert.deepEqual(files.map((file) => file.path), ["w/src/a.ts"]);
    assert.deepEqual([...packages], [["@parison/ui", "w"]]);
  });

  test("ends with 0 and says why when it cannot list the files", () => {
    const root = mkdtempSync(join(tmpdir(), "parison-structure-"));
    created.push(root);
    mkdirSync(join(root, "scripts"));
    copyFileSync(join(dirname(fileURLToPath(import.meta.url)), "structure.mjs"), join(root, "scripts", "structure.mjs"));

    // On CI the limit only ends a script that hangs, as patience of the module SDK does for the web tests.
    const run = spawnSync(process.execPath, [join(root, "scripts", "structure.mjs")], {
      encoding: "utf8", timeout: ["true", "1"].includes(process.env.CI ?? "") ? 660_000 : 60_000,
      env: { ...process.env, GIT_CEILING_DIRECTORIES: tmpdir() },
    });

    assert.equal(run.status, 0);
    assert.match(run.stdout, /^Source layout: not reported/);
  });
});
