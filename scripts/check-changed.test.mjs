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
 * Tests how `check-changed.mjs` finds changes, maps them to modules and packages, and plans the steps, on a small
 * repository written for each run.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { after, before, describe, test } from "node:test";

import {
  checkerOf,
  changedFiles,
  classPatterns,
  classify,
  lanesOf,
  mavenDependents,
  mavenUpstream,
  parseArguments,
  plan,
  producerOf,
  readModel,
  touchesSql,
  webDependents,
} from "./check-changed.mjs";

/** The fixture repository's root, created before the tests and removed after them. */
let root;

/** The fixture's model, read once. */
let model;

/**
 * Writes a file of the fixture, creating its directories.
 *
 * @param path - the path relative to the fixture's root
 * @param text - the content
 */
function write(path, text) {
  const absolute = join(root, ...path.split("/"));
  mkdirSync(dirname(absolute), { recursive: true });
  writeFileSync(absolute, text);
}

/**
 * Writes a pom.
 *
 * @param directory - the module's directory, `""` for the root
 * @param artifactId - the artifact id
 * @param body - the rest of the project element
 */
function pom(directory, artifactId, body = "") {
  write(directory === "" ? "pom.xml" : `${directory}/pom.xml`, `<?xml version="1.0"?>
<project>
    <!-- <dependency><artifactId>commented-out</artifactId></dependency> -->
    <parent><artifactId>fixture-parent</artifactId></parent>
    <artifactId>${artifactId}</artifactId>
${body}
</project>
`);
}

/**
 * Writes a dependency list.
 *
 * @param ids - the artifact ids, each optionally with a scope after a colon
 * @returns the XML
 */
function dependencies(...ids) {
  return `    <dependencies>\n${ids.map((entry) => {
    const [id, scope] = entry.split(":");
    return `        <dependency><groupId>g</groupId><artifactId>${id}</artifactId>${
      scope === undefined ? "" : `<scope>${scope}</scope>`}</dependency>`;
  }).join("\n")}\n    </dependencies>`;
}

/**
 * Writes a package.json.
 *
 * @param directory - the package's directory
 * @param manifest - the manifest
 */
function manifest(directory, manifest) {
  write(`${directory}/package.json`, JSON.stringify(manifest, null, 2));
}

/** Reads no file: every changed file counts as deleted, so only the path rules apply. */
const nothing = () => undefined;

/** Every build output counts as up to date. */
const fresh = { stale: () => false };

/** Every build output counts as missing. */
const missing = { stale: () => true };

before(() => {
  root = mkdtempSync(join(tmpdir(), "check-changed-"));
  pom("", "root", `    <packaging>pom</packaging>
    <modules>
        <module>api</module>
        <module>web</module>
        <module>mods</module>
        <module>parison-server</module>
        <module>parison-server-tests</module>
        <module>docs-tool</module>
    </modules>
    <dependencyManagement>${dependencies("app-api", "app-web", "parison-server")}</dependencyManagement>
    <build><plugins><plugin><dependencies>${dependencies("app-api")}</dependencies></plugin></plugins></build>`);
  pom("api", "app-api");
  pom("docs-tool", "docs-tool");
  pom("web", "app-web", `    <packaging>jar</packaging>
    <properties><parison.web.shell.script>verify</parison.web.shell.script></properties>`);
  pom("mods", "mods", `    <packaging>pom</packaging>
    <modules><module>a</module><module>b</module></modules>`);
  pom("mods/a", "app-a", `    <properties><parison.web.a.script>verify</parison.web.a.script></properties>
${dependencies("app-api", "app-web:provided", "junit-jupiter:test")}`);
  pom("mods/b", "app-b", `    <properties><parison.web.b.script>verify</parison.web.b.script></properties>
${dependencies("app-api", "app-a:test")}`);
  pom("parison-server", "parison-server", dependencies("app-api", "app-web:runtime"));
  pom("parison-server-tests", "server-tests", `    <packaging>pom</packaging>
    <modules><module>h2</module><module>postgresql</module></modules>
    <properties>
        <parison.test.sql.tests>de/x/store/**/*Test,**/SpecialTest</parison.test.sql.tests>
    </properties>
${dependencies("parison-server:test", "app-a:test")}`);
  pom("parison-server-tests/h2", "server-tests-h2", "    <packaging>pom</packaging>");
  pom("parison-server-tests/postgresql", "server-tests-postgresql", "    <packaging>pom</packaging>");

  manifest("", {
    name: "workspace",
    private: true,
    workspaces: ["web", "web/packages/*", "mods/a/src/main/web", "mods/b/src/main/web", "missing/*"],
  });
  manifest("web", {
    name: "@x/web",
    scripts: {
      verify: "node scripts/run-lanes.mjs check:headers lint build:packages,test:node build",
      build: "vite build",
    },
    dependencies: { "@x/sdk": "0.1.0", "@x/ui": "0.1.0", react: "19.0.0" },
  });
  manifest("web/packages/sdk", { name: "@x/sdk", scripts: { build: "tsc" } });
  manifest("web/packages/ui", { name: "@x/ui", scripts: { build: "tsc" }, dependencies: { "@x/sdk": "0.1.0" } });
  manifest("mods/a/src/main/web", {
    name: "@x/a-web",
    scripts: { verify: "npm run check:sdk && node ../../../../../web/scripts/run-lanes.mjs lint build", build: "vite" },
    dependencies: { "@x/sdk": "0.1.0", "@x/ui": "0.1.0" },
  });
  manifest("mods/b/src/main/web", {
    name: "@x/b-web",
    scripts: { verify: "npm run check:sdk && node ../../../../../web/scripts/run-lanes.mjs lint build", build: "vite" },
    devDependencies: { "@x/sdk": "0.1.0", "@api/a": "file:../../../../a/target/dist-api" },
  });
  model = readModel(root);
});

after(() => {
  rmSync(root, { recursive: true, force: true });
});

describe("the command line", () => {
  test("compares against main and runs by default", () => {
    assert.deepEqual(parseArguments([]), { base: "main", list: false, help: false });
  });

  test("takes --base in both forms, --list and --help", () => {
    assert.deepEqual(parseArguments(["--base", "feature", "--list"]), { base: "feature", list: true, help: false });
    assert.deepEqual(parseArguments(["--base=v1.0"]), { base: "v1.0", list: false, help: false });
    assert.equal(parseArguments(["-h"]).help, true);
  });

  test("refuses a missing base and unknown arguments", () => {
    assert.throws(() => parseArguments(["--base"]), /--base needs/);
    assert.throws(() => parseArguments(["--base", "--list"]), /--base needs/);
    assert.throws(() => parseArguments(["--base="]), /--base needs/);
    assert.throws(() => parseArguments(["--fast"]), /unknown argument: --fast/);
  });
});

describe("the Maven reactor", () => {
  test("reads modules, aggregators and the web switch from the poms", () => {
    assert.deepEqual([...model.modules.keys()].sort(), [
      "", "api", "docs-tool", "mods", "mods/a", "mods/b", "parison-server", "parison-server-tests",
      "parison-server-tests/h2", "parison-server-tests/postgresql", "web",
    ]);
    assert.deepEqual(model.modules.get("mods").children, ["mods/a", "mods/b"]);
    assert.equal(model.modules.get("web").webSwitch, "shell");
    assert.equal(model.modules.get("mods/a").webSwitch, "a");
    assert.equal(model.modules.get("api").webSwitch, undefined);
  });

  test("counts dependencies of any scope on reactor modules, a parent's for its children, and nothing else", () => {
    assert.deepEqual(model.modules.get("mods/a").dependencies, ["app-api", "app-web"]);
    assert.deepEqual(model.modules.get("mods/b").dependencies, ["app-a", "app-api"]);
    assert.deepEqual(model.modules.get("parison-server-tests/h2").dependencies, ["app-a", "parison-server"]);
    assert.deepEqual(model.modules.get("").dependencies, []);
  });

  test("finds every module that depends on a changed one, and what -am builds for a selection", () => {
    assert.deepEqual(mavenDependents(model.modules, ["mods/a"]), [
      "mods/a", "mods/b", "parison-server-tests", "parison-server-tests/h2", "parison-server-tests/postgresql",
    ]);
    assert.deepEqual(mavenDependents(model.modules, ["docs-tool"]), ["docs-tool"]);
    assert.deepEqual(mavenUpstream(model.modules, ["parison-server-tests/h2"]), [
      "", "api", "mods", "mods/a", "parison-server", "parison-server-tests", "parison-server-tests/h2", "web",
    ]);
  });
});

describe("the npm workspace", () => {
  test("a package without verify is checked by the package around it", () => {
    assert.equal(checkerOf(model.packages, "@x/sdk"), "@x/web");
    assert.equal(checkerOf(model.packages, "@x/ui"), "@x/web");
    assert.equal(checkerOf(model.packages, "@x/a-web"), "@x/a-web");
  });

  test("a file: dependency on a module's target is built by that module's package", () => {
    assert.equal(producerOf(model.packages, model.modules, "mods/a/target/dist-api"), "@x/a-web");
    assert.equal(producerOf(model.packages, model.modules, "elsewhere/dist"), undefined);
  });

  test("the SDK reaches every package; a module UI reaches the UIs built against it", () => {
    assert.deepEqual(webDependents(model.packages, model.modules, ["@x/sdk"]),
      ["@x/a-web", "@x/b-web", "@x/sdk", "@x/ui", "@x/web"]);
    assert.deepEqual(webDependents(model.packages, model.modules, ["@x/a-web"]), ["@x/a-web", "@x/b-web"]);
    assert.deepEqual(webDependents(model.packages, model.modules, ["@x/b-web"]), ["@x/b-web"]);
  });
});

describe("classifying files", () => {
  test("places each file in its package, its module, the scripts, or nowhere", () => {
    const result = classify([
      "docs/guide.md",
      "notes/todo.md",
      "README.md",
      "scripts/tool.mjs",
      "web/src/app.ts",
      "web/packages/sdk/src/index.ts",
      "web/pom.xml",
      "mods/a/src/main/java/A.java",
      "mods/a/src/main/web/src/view.tsx",
    ], model, nothing);
    assert.deepEqual(result.files.map((file) => file.place), [
      "outside any module", "outside any module", "outside any module", "repository scripts", "web @x/web",
      "web @x/sdk", "maven web", "maven mods/a", "web @x/a-web",
    ]);
    assert.deepEqual(result.maven, ["mods/a", "web"]);
    assert.deepEqual(result.web, ["@x/a-web", "@x/sdk", "@x/web"]);
    assert.equal(result.scripts, true);
    assert.equal(result.sql, false);
    assert.equal(result.everything, false);
  });

  test("the root pom and the build configuration reach everything", () => {
    for (const path of ["pom.xml", ".mvn/maven.config", "build-config/checkstyle.xml"]) {
      const result = classify([path], model, nothing);
      assert.equal(result.everything, true, path);
      assert.equal(result.sql, true, path);
      assert.equal(result.maven.length, 10, path);
      assert.equal(result.web.length, 5, path);
    }
  });

  test("the lock file and the shell's scripts reach every package, and no module", () => {
    for (const path of ["package-lock.json", "package.json", ".npmrc", "parison-web/scripts/run-lanes.mjs"]) {
      const result = classify([path], model, nothing);
      assert.deepEqual(result.web, ["@x/a-web", "@x/b-web", "@x/sdk", "@x/ui", "@x/web"], path);
      assert.deepEqual(result.maven, [], path);
    }
  });

  test("an aggregator's pom reaches every module below it", () => {
    assert.deepEqual(classify(["mods/pom.xml"], model, nothing).maven, ["mods", "mods/a", "mods/b"]);
  });
});

describe("what counts as SQL", () => {
  const sqlTests = classPatterns("de/x/store/**/*Test,**/SpecialTest");

  test("migrations, configuration, persistence packages, poms and the PostgreSQL selection's tests", () => {
    for (const path of [
      "parison-server/src/main/resources/db/migration/V1__init.sql",
      "parison-server/src/main/resources/application.properties",
      "parison-server/src/main/java/de/x/account/persistence/Accounts.java",
      "parison-server/src/test/java/de/x/store/deep/StoreApiTest.java",
      "parison-server/src/test/java/de/x/other/SpecialTest.java",
      "parison-server/pom.xml",
      "parison-server-tests/h2/pom.xml",
    ]) {
      assert.equal(touchesSql(path, undefined, sqlTests), true, path);
    }
  });

  test("a Java file of the server that uses JDBC or JPA", () => {
    const path = "parison-server/src/main/java/de/x/Service.java";
    assert.equal(touchesSql(path, "class S { private final JdbcClient jdbc; }", sqlTests), true);
    assert.equal(touchesSql(path, "@Entity class S {}", sqlTests), true);
    assert.equal(touchesSql(path, "class S { /* no database */ }", sqlTests), false);
    assert.equal(touchesSql(path, undefined, sqlTests), false);
  });

  test("other files of the server, and SQL-looking files elsewhere, do not", () => {
    for (const path of [
      "parison-server/src/main/java/de/x/web/Controller.java",
      "parison-server/src/test/java/de/x/account/AccountTest.java",
      "parison-server/src/test/java/de/x/store/StoreFixture.java",
      "parison-server/src/main/resources/static/db/logo.svg",
    ]) {
      assert.equal(touchesSql(path, "class Plain {}", sqlTests), false, path);
    }
    for (const path of ["mods/a/src/main/java/persistence/Store.java", "docs/schema.sql", "api/pom.xml"]) {
      assert.equal(touchesSql(path, "class S { JdbcTemplate jdbc; }", sqlTests), false, path);
    }
  });

  test("class patterns read ** for directories, * within one and ? for one character", () => {
    const [tree, single, question] = classPatterns("de/x/**/*Test, **/OneTest.java,a/?/B");
    assert.equal(tree.test("de/x/AnyTest"), true);
    assert.equal(tree.test("de/x/y/z/AnyTest"), true);
    assert.equal(tree.test("de/xy/AnyTest"), false);
    assert.equal(tree.test("de/x/AnyTestHelper"), false);
    assert.equal(single.test("OneTest"), true);
    assert.equal(single.test("p/q/OneTest"), true);
    assert.equal(single.test("p/NoOneTest"), false);
    assert.equal(question.test("a/b/B"), true);
    assert.equal(question.test("a/bc/B"), false);
  });
});

describe("the plan", () => {
  const ids = (planned) => planned.steps.map((step) => step.id);
  const step = (planned, id) => planned.steps.find((candidate) => candidate.id === id);

  test("files outside every module run nothing", () => {
    const planned = plan(classify(["docs/a.md", "notes/b.md", ".github/c.md"], model, nothing), model, missing);
    assert.deepEqual(planned.steps, []);
    assert.deepEqual(planned.maven, []);
    assert.equal(planned.serverTests, "not affected");
  });

  test("one module UI checks that UI and those built against it, after the libraries, and no Maven", () => {
    const planned = plan(classify(["mods/a/src/main/web/src/view.tsx"], model, nothing), model, missing);
    assert.deepEqual(ids(planned), ["install", "libraries", "web:@x/a-web", "web:@x/b-web"]);
    assert.deepEqual(step(planned, "libraries").args,
      ["run", "--silent", "build", "--workspace", "@x/sdk", "--workspace", "@x/ui"]);
    assert.deepEqual(step(planned, "web:@x/a-web").args, ["run", "--silent", "verify", "--workspace", "@x/a-web"]);
    assert.deepEqual(step(planned, "web:@x/b-web").after, ["install", "libraries", "web:@x/a-web"]);
  });

  test("built libraries are not built again unless they changed", () => {
    const planned = plan(classify(["mods/b/src/main/web/src/view.tsx"], model, nothing), model, fresh);
    assert.deepEqual(ids(planned), ["install", "web:@x/b-web"]);
  });

  test("a UI built against another module's output that is missing builds it first", () => {
    const planned = plan(classify(["mods/b/src/main/web/src/view.tsx"], model, nothing), model, missing);
    assert.deepEqual(ids(planned), ["install", "libraries", "build:@x/a-web", "web:@x/b-web"]);
    assert.deepEqual(step(planned, "web:@x/b-web").after, ["install", "libraries", "build:@x/a-web"]);
  });

  test("the SDK checks the shell without building the libraries twice, and every module UI", () => {
    const planned = plan(classify(["web/packages/sdk/src/index.ts"], model, nothing), model, fresh);
    assert.deepEqual(planned.web, ["@x/a-web", "@x/b-web", "@x/web"]);
    assert.deepEqual(ids(planned), ["install", "libraries", "web:@x/a-web", "web:@x/b-web", "web:@x/web"]);
    const shell = step(planned, "web:@x/web");
    assert.equal(shell.cwd, "web");
    assert.deepEqual(shell.args, ["scripts/run-lanes.mjs", "check:headers", "lint", "test:node", "build"]);
    assert.deepEqual(planned.maven, []);
  });

  test("the shell beside a module UI never rebuilds the libraries the UI loads, built or up to date", () => {
    for (const state of [fresh, missing]) {
      const planned = plan(classify(["web/src/app.ts", "mods/a/src/main/web/src/view.tsx"], model, nothing), model,
        state);
      const shell = step(planned, "web:@x/web");
      assert.deepEqual(shell.args, ["scripts/run-lanes.mjs", "check:headers", "lint", "test:node", "build"]);
      for (const id of ["web:@x/a-web", "web:@x/web"]) {
        const built = state === missing ? ["install", "libraries"] : ["install"];
        assert.deepEqual(step(planned, id).after.slice(0, built.length), built);
      }
      assert.equal(ids(planned).includes("libraries"), state === missing);
      assert.equal(planned.steps.filter((candidate) => candidate.args.includes("build:packages")
        || candidate.args.some((arg) => arg.split(",").includes("build:packages"))).length, 0);
    }
  });

  test("a shell whose verify has no lanes builds the libraries itself, and the UIs that load them wait for it", () => {
    const packages = new Map([...model.packages].map(([name, pkg]) => [name, name === "@x/web"
      ? { ...pkg, scripts: { ...pkg.scripts, verify: "npm run build:packages && vite build" } } : pkg]));
    const changed = { ...model, packages };
    const planned = plan(classify(["web/src/app.ts", "mods/a/src/main/web/src/view.tsx"], changed, nothing), changed,
      fresh);
    assert.deepEqual(step(planned, "web:@x/web").args, ["run", "--silent", "verify", "--workspace", "@x/web"]);
    assert.deepEqual(step(planned, "web:@x/a-web").after, ["install", "web:@x/web"]);
  });

  test("a shell change alone runs the shell's own verify", () => {
    const planned = plan(classify(["web/src/app.ts"], model, nothing), model, fresh);
    assert.deepEqual(ids(planned), ["install", "web:@x/web"]);
    assert.deepEqual(step(planned, "web:@x/web").args, ["run", "--silent", "verify", "--workspace", "@x/web"]);
  });

  test("a server change without SQL runs Maven with the H2 run only, the UIs only built", () => {
    const planned = plan(classify(["parison-server/src/main/java/de/x/web/Controller.java"], model, nothing), model,
      fresh);
    assert.deepEqual(planned.maven, ["parison-server", "parison-server-tests/h2"]);
    assert.match(planned.serverTests, /^H2 only/);
    assert.deepEqual(ids(planned), ["install", "maven"]);
    assert.deepEqual(step(planned, "maven").args, [
      "-B", "-ntp", "verify", "-pl", "parison-server,parison-server-tests/h2", "-am",
      "-Dparison.test.postgres.skip=true", "-Dparison.web.a.script=build", "-Dparison.web.shell.script=build",
    ]);
    assert.equal(step(planned, "maven").stream, true);
  });

  test("a server change that touches SQL runs both server test runs as in the gate", () => {
    const planned = plan(classify(["parison-server/src/main/resources/db/migration/V2__x.sql"], model, nothing),
      model, missing);
    assert.deepEqual(planned.maven, ["parison-server", "parison-server-tests/h2", "parison-server-tests/postgresql"]);
    assert.match(planned.serverTests, /^H2 and PostgreSQL/);
    assert.deepEqual(ids(planned), ["install", "libraries", "maven"]);
    assert.equal(step(planned, "maven").args.includes("-Dparison.test.postgres.skip=true"), false);
  });

  test("a module whose pom changed runs its full web verify in Maven; a checked UI is skipped there", () => {
    const planned = plan(classify(["mods/a/pom.xml", "web/src/app.ts"], model, nothing), model, fresh);
    const maven = step(planned, "maven");
    assert.equal(maven.args.includes("-Dparison.web.a.script=build"), false);
    assert.equal(maven.args.includes("-Dparison.web.shell.skip=true"), true);
    assert.equal(maven.args.includes("-Dparison.web.b.script=build"), true);
    assert.deepEqual(maven.after, ["install", "web:@x/web"]);
  });

  test("a module without UI or dependents builds alone", () => {
    const planned = plan(classify(["docs-tool/src/main/java/D.java"], model, nothing), model, missing);
    assert.deepEqual(ids(planned), ["maven"]);
    assert.deepEqual(step(planned, "maven").args, ["-B", "-ntp", "verify", "-pl", "docs-tool", "-am"]);
  });

  test("changed scripts run their tests", () => {
    const planned = plan(classify(["scripts/check-changed.mjs"], model, nothing), model, missing);
    assert.deepEqual(ids(planned), ["scripts"]);
    assert.deepEqual(step(planned, "scripts").args, ["--test", "scripts/"]);
  });

  test("lanes are read from a verify script that runs them", () => {
    assert.deepEqual(lanesOf("node scripts/run-lanes.mjs a b,c"),
      { runner: "scripts/run-lanes.mjs", lanes: ["a", "b,c"] });
    assert.deepEqual(lanesOf("npm run x && node ../w/scripts/run-lanes.mjs lint build"),
      { runner: "../w/scripts/run-lanes.mjs", lanes: ["lint", "build"] });
    assert.equal(lanesOf("vitest run"), undefined);
  });
});

describe("finding changes", () => {
  test("lists committed, staged, unstaged and untracked files since the merge base, never ignored ones", () => {
    const repository = mkdtempSync(join(tmpdir(), "check-changed-git-"));
    try {
      const git = (...args) => execFileSync("git", ["-c", "user.name=t", "-c", "user.email=t@example.com",
        "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false", ...args], { cwd: repository, stdio: "pipe" });
      const put = (path, text) => {
        mkdirSync(dirname(join(repository, path)), { recursive: true });
        writeFileSync(join(repository, path), text);
      };
      git("init", "-q");
      put(".gitignore", "ignored/\n");
      put("kept.txt", "1");
      put("renamed.txt", "r");
      put("removed.txt", "x");
      git("add", ".");
      git("commit", "-q", "-m", "base");
      git("checkout", "-q", "-b", "work");
      put("committed.txt", "c");
      git("mv", "renamed.txt", "moved.txt");
      git("add", ".");
      git("commit", "-q", "-m", "work");
      git("checkout", "-q", "main");
      put("on-main.txt", "m");
      git("add", ".");
      git("commit", "-q", "-m", "main moves on");
      git("checkout", "-q", "work");
      put("staged.txt", "s");
      git("add", "staged.txt");
      put("kept.txt", "2");
      rmSync(join(repository, "removed.txt"));
      put("dir/untracked.txt", "u");
      put("ignored/file.txt", "i");

      const result = changedFiles(repository, "main");
      assert.deepEqual(result.files,
        ["committed.txt", "dir/untracked.txt", "kept.txt", "moved.txt", "removed.txt", "renamed.txt", "staged.txt"]);
      assert.match(result.mergeBase, /^[0-9a-f]{40}$/);
      assert.throws(() => changedFiles(repository, "no-such-branch"), /cannot find the merge base of no-such-branch/);
    } finally {
      rmSync(repository, { recursive: true, force: true });
    }
  });
});
