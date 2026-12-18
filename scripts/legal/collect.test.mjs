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
 * Tests the license collector on invented repositories: every way a component can keep the bundle from being
 * written (unmapped, ambiguous or missing license, a license that is not allowed, GPL-only, a choice without an
 * election, a stale election, no text at all, an unlisted asset, a stale `node_modules`), and the invariants of a
 * written bundle (every component has a license text, equal texts are grouped, notices are kept, the canonical
 * fallback is marked, the output is the same bytes twice).
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { readFileSync, rmSync } from "node:fs";
import { join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, test } from "node:test";

import { collect, componentId, embeddedLicense, FORMAT_VERSION, parseArguments } from "./collect.mjs";
import { APACHE_TEXT, createFixture, MIT_TEXT, writeJson, writeText } from "./fixture.mjs";

/** The fixtures created by the running test, removed after it. */
const fixtures = [];

afterEach(() => {
    while (fixtures.length > 0) {
        fixtures.pop().dispose();
    }
});

/**
 * Creates a fixture that is removed after the test.
 *
 * @returns {import("./fixture.mjs").Fixture} the fixture
 */
function fixture() {
    const created = createFixture();
    fixtures.push(created);
    return created;
}

/**
 * Runs the collector and expects it to refuse.
 *
 * @param {import("./fixture.mjs").Fixture} repo the fixture
 * @param {RegExp} pattern a pattern one of the errors must match
 * @param {object} [overrides] options to change
 */
function expectRefused(repo, pattern, overrides = {}) {
    const result = collect({ ...repo.options(), ...overrides });
    assert.equal(result.bundle, null, "the bundle must not be written");
    assert.ok(result.errors.some((error) => pattern.test(error)),
        `expected an error matching ${pattern}, got:\n${result.errors.join("\n")}`);
}

/**
 * Runs the collector and expects a bundle.
 *
 * @param {import("./fixture.mjs").Fixture} repo the fixture
 * @param {object} [overrides] options to change
 * @returns {any} the bundle
 */
function expectBundle(repo, overrides = {}) {
    const result = collect({ ...repo.options(), ...overrides });
    assert.deepEqual(result.errors, []);
    assert.notEqual(result.bundle, null);
    return result.bundle;
}

/**
 * Checks the invariants every written bundle keeps.
 *
 * @param {any} bundle the bundle
 * @param {number} [packaged] how many Java components the build packages beside the class path
 */
function assertInvariants(bundle, packaged = 0) {
    const licenses = new Map(bundle.licenses.map((license) => [license.key, license]));
    const notices = new Map(bundle.notices.map((notice) => [notice.key, notice]));
    const ids = new Set();
    for (const component of bundle.components) {
        assert.ok(!ids.has(component.id), `duplicate id ${component.id}`);
        ids.add(component.id);
        assert.match(component.id, /^[a-z0-9][a-zA-Z0-9._-]*$/);
        assert.ok(component.licenses.length > 0, `${component.id} has no license`);
        const own = component.licenseTexts.filter((text) => !text.bundled);
        assert.ok(own.length > 0, `${component.id} has no license text of its own`);
        for (const text of component.licenseTexts) {
            const license = licenses.get(text.key);
            assert.ok(license !== undefined, `${component.id} names a missing license text`);
            assert.ok(license.text.trim().length > 0);
            assert.ok(license.components.includes(component.id));
        }
        for (const notice of component.notices) {
            assert.ok(notices.get(notice.key)?.components.includes(component.id));
        }
    }
    for (const license of bundle.licenses) {
        for (const id of license.components) {
            assert.ok(ids.has(id) || id === null, `license ${license.key} names an unknown component ${id}`);
        }
    }
    assert.equal(new Set(bundle.licenses.map((license) => license.text)).size, bundle.licenses.length,
        "every distinct text is listed once");
    assert.equal(bundle.counts.components, bundle.components.length);
    assert.equal(bundle.counts.maven - packaged + bundle.counts.ownArtifacts, bundle.counts.classpathArtifacts);
}

describe("a valid repository", () => {
    test("produces a bundle that keeps the invariants", () => {
        const bundle = expectBundle(fixture());
        assertInvariants(bundle);
        assert.equal(bundle.formatVersion, FORMAT_VERSION);
        assert.equal(bundle.partial, false);
        assert.deepEqual(bundle.components.map((component) => component.id),
            ["maven-org.example-example-core", "npm-left-pad", "asset-example-font"]);
        assert.equal(bundle.counts.ownArtifacts, 1);
        assert.equal(bundle.parison.publisher, "Splatgames.de Software");
        assert.equal(bundle.parison.version, "1.2.3");
        assert.match(bundle.parison.notice, /Splatgames\.de Software/);
    });

    test("lists a part the build packages with the license, notice and version of its library", () => {
        const repo = fixture();
        writeJson(join(repo.policy, "packaged.json"), { components: [{ group: "org.example", name: "loader",
            displayName: "Example Loader", partOf: "org.example:example-core" }] });
        const bundle = expectBundle(repo);
        assertInvariants(bundle, 1);
        const [core, loader] = ["maven-org.example-example-core", "maven-org.example-loader"]
            .map((id) => bundle.components.find((component) => component.id === id));
        assert.equal(loader.displayName, "Example Loader");
        assert.equal(loader.version, "1.0");
        assert.deepEqual(loader.licenseTexts, core.licenseTexts);
        assert.deepEqual(loader.notices, core.notices);
    });

    test("keeps NOTICE files and copyright lines", () => {
        const bundle = expectBundle(fixture());
        const core = bundle.components.find((component) => component.name === "example-core");
        assert.equal(core.notices.length, 1);
        assert.match(bundle.notices.find((notice) => notice.key === core.notices[0].key).text, /Example Org/);
        assert.deepEqual(core.copyright, ["Copyright 2024 Example Org"]);
        const pad = bundle.components.find((component) => component.name === "left-pad");
        assert.deepEqual(pad.copyright, ["Copyright (c) 2024 Example Authors"]);
    });

    test("groups texts that differ only in whitespace under one key", () => {
        const repo = fixture();
        repo.addJar("org.example", "example-extra", "2.0", [{ name: "Apache License, Version 2.0" }],
            [{ name: "META-INF/LICENSE.txt", text: APACHE_TEXT.replace(/\n/g, "\r\n  ") }]);
        const bundle = expectBundle(repo);
        assertInvariants(bundle);
        const keys = bundle.components.filter((component) => component.ecosystem === "maven")
            .map((component) => component.licenseTexts[0].key);
        assert.equal(new Set(keys).size, 1);
    });

    test("fills a missing text from the canonical text and marks its source", () => {
        const repo = fixture();
        repo.addJar("org.example", "textless", "1.0", [{ name: "MIT License" }]);
        const bundle = expectBundle(repo);
        assertInvariants(bundle);
        const textless = bundle.components.find((component) => component.name === "textless");
        assert.equal(textless.licenseTexts[0].source, "canonical");
        const license = bundle.licenses.find((entry) => entry.key === textless.licenseTexts[0].key);
        assert.equal(license.source, "canonical");
        assert.equal(license.canonicalSource, "https://example.org/spdx/MIT.txt");
        assert.equal(bundle.counts.canonicalTexts, 1);
    });

    test("marks texts of bundled code without filing them under the component's license", () => {
        const repo = fixture();
        repo.addJar("org.example", "shaded", "1.0", [{ name: "Apache License, Version 2.0" }],
            [{ name: "META-INF/licenses/LICENSE-other.txt", text: MIT_TEXT }]);
        const bundle = expectBundle(repo);
        assertInvariants(bundle);
        const shaded = bundle.components.find((component) => component.name === "shaded");
        assert.deepEqual(shaded.licenseTexts.map((text) => [text.source, text.bundled]),
            [["component", true], ["canonical", false]]);
    });

    test("records an election for a choice of licenses", () => {
        const repo = fixture();
        repo.addJar("org.example", "dual", "1.0", [{ name: "EPL 2.0" }, { name: "LGPL-2.1-only" }]);
        writeJson(join(repo.policy, "elections.json"), { elections: [{ match: "maven:org.example:*",
            offered: "LGPL-2.1-only OR EPL-2.0", elected: "EPL-2.0", reason: "Used under the EPL 2.0." }] });
        const bundle = expectBundle(repo);
        const dual = bundle.components.find((component) => component.name === "dual");
        assert.equal(dual.declaredLicense, "(EPL-2.0) OR (LGPL-2.1-only)");
        assert.deepEqual(dual.licenses, ["EPL-2.0"]);
        assert.equal(dual.elected, "EPL-2.0");
        assert.equal(dual.electionReason, "Used under the EPL 2.0.");
    });

    test("maps an ambiguous name by its URL", () => {
        const repo = fixture();
        repo.addJar("org.example", "bsd", "1.0", [{ name: "The BSD License", url: "https://www.example.org/bsd-license/" }]);
        assert.deepEqual(expectBundle(repo).components.find((component) => component.name === "bsd").licenses,
            ["BSD-3-Clause"]);
    });

    test("writes the same bytes twice", () => {
        const repo = fixture();
        const script = fileURLToPath(new URL("./collect.mjs", import.meta.url));
        const outputs = [];
        for (const name of ["first.json", "second.json"]) {
            const output = join(repo.directory, name);
            const run = spawnSync(process.execPath, [script, "--root", repo.root, "--dependency-list", repo.list,
                "--output", output, "--version", "1.2.3", "--repository", repo.repository], { encoding: "utf8" });
            assert.equal(run.status, 0, run.stderr);
            outputs.push(readFileSync(output, "utf8"));
        }
        assert.equal(outputs[0], outputs[1]);
        assertInvariants(JSON.parse(outputs[0]));
    });

    test("resolves nested and linked npm packages and skips missing optional ones", () => {
        const repo = fixture();
        repo.addNpm("outer", "1.0.0", { dependencies: { inner: "^2.0.0", gone: "1.0.0" } });
        repo.addNpm("inner", "1.0.0");
        repo.addNpm("inner", "2.0.0", { location: "node_modules/outer/node_modules/inner" });
        repo.dependOn("outer", "^1.0.0");
        repo.writeLock();
        const lock = JSON.parse(readFileSync(join(repo.root, "package-lock.json"), "utf8"));
        lock.packages["node_modules/outer"].optionalDependencies = { gone: "1.0.0" };
        delete lock.packages["node_modules/outer"].dependencies.gone;
        writeJson(join(repo.root, "package-lock.json"), lock);
        const bundle = expectBundle(repo);
        assertInvariants(bundle);
        const npm = bundle.components.filter((component) => component.ecosystem === "npm")
            .map((component) => `${component.name}@${component.version}`);
        assert.deepEqual(npm.sort(), ["inner@2.0.0", "left-pad@1.3.0", "outer@1.0.0"]);
    });
});

describe("the collector refuses", () => {
    test("an unmapped license name", () => {
        const repo = fixture();
        repo.addJar("org.example", "odd", "1.0", [{ name: "Some Custom License" }]);
        expectRefused(repo, /maven:org\.example:odd: the license name "Some Custom License".* is not mapped/);
    });

    test("an ambiguous license name without a URL mapping", () => {
        const repo = fixture();
        repo.addJar("org.example", "vague", "1.0", [{ name: "The BSD License" }]);
        expectRefused(repo, /maven:org\.example:vague: .* is ambiguous/);
    });

    test("a component that declares no license", () => {
        const repo = fixture();
        repo.addJar("org.example", "silent", "1.0", []);
        expectRefused(repo, /maven:org\.example:silent: declares no license/);
    });

    test("a license that is not allowed", () => {
        const repo = fixture();
        repo.addNpm("weird", "1.0.0", { license: "WTFPL" });
        repo.dependOn("weird", "1.0.0");
        repo.writeLock();
        expectRefused(repo, /npm:weird: the license WTFPL is not allowed/);
    });

    test("a GPL-only component", () => {
        const repo = fixture();
        repo.addJar("org.example", "copyleft", "1.0", [{ name: "GPL-2.0-only" }]);
        expectRefused(repo, /maven:org\.example:copyleft: available only under GPL-2\.0-only, a GPL-family license/);
    });

    test("an LGPL-only npm package", () => {
        const repo = fixture();
        repo.addNpm("lesser", "1.0.0", { license: "LGPL-3.0-or-later" });
        repo.dependOn("lesser", "1.0.0");
        repo.writeLock();
        expectRefused(repo, /npm:lesser: available only under LGPL-3\.0-or-later/);
    });

    test("a choice of licenses without an election", () => {
        const repo = fixture();
        repo.addJar("org.example", "dual", "1.0", [{ name: "EPL 2.0" }, { name: "MPL 2.0" }]);
        expectRefused(repo, /maven:org\.example:dual: offered under a choice .* no election is recorded/);
    });

    test("an election made for a different offer", () => {
        const repo = fixture();
        repo.addJar("org.example", "dual", "1.0", [{ name: "EPL 2.0" }, { name: "MPL 2.0" }]);
        writeJson(join(repo.policy, "elections.json"), { elections: [{ match: "maven:org.example:dual",
            offered: "EPL-2.0 OR LGPL-2.1-only", elected: "EPL-2.0", reason: "r" }] });
        expectRefused(repo, /was made for "EPL-2\.0 OR LGPL-2\.1-only"; review the election/);
    });

    test("an election that is not one of the alternatives", () => {
        const repo = fixture();
        repo.addJar("org.example", "dual", "1.0", [{ name: "EPL 2.0" }, { name: "MPL 2.0" }]);
        writeJson(join(repo.policy, "elections.json"), { elections: [{ match: "maven:org.example:dual",
            offered: "EPL-2.0 OR MPL-2.0", elected: "MIT", reason: "r" }] });
        expectRefused(repo, /the election "MIT" is not one of the alternatives/);
    });

    test("an election that matches nothing", () => {
        const repo = fixture();
        writeJson(join(repo.policy, "elections.json"), { elections: [{ match: "maven:org.gone:*",
            offered: "EPL-2.0 OR MPL-2.0", elected: "EPL-2.0", reason: "r" }] });
        expectRefused(repo, /elections\.json: "maven:org\.gone:\*" matches no shipped component/);
    });

    test("an override that matches nothing", () => {
        const repo = fixture();
        writeJson(join(repo.policy, "overrides.json"), { overrides: [{ match: "npm:gone", license: "MIT",
            reason: "r" }] });
        expectRefused(repo, /overrides\.json: "npm:gone" matches no shipped component/);
    });

    test("a component without a text when no canonical text exists", () => {
        const repo = fixture();
        repo.addJar("org.example", "lonely", "1.0", [{ name: "MPL 2.0" }]);
        expectRefused(repo, /maven:org\.example:lonely: .*MPL-2\.0/);
    });

    test("a license name whose URL names another license", () => {
        const repo = fixture();
        repo.addJar("org.example", "two-faced", "1.0", [{ name: "MIT License",
            url: "https://www.gnu.org/licenses/gpl-3.0.html" }], [{ name: "LICENSE", text: MIT_TEXT }]);
        repo.addJar("org.example", "mapped", "1.0", [{ name: "MIT License", url: "http://example.org/bsd-license" }]);
        expectRefused(repo, /two-faced: the license name "MIT License" says MIT, but its URL .* a GPL-family license/);
        expectRefused(repo, /mapped: the license name "MIT License" says MIT, but its URL .* says BSD-3-Clause/);
    });

    test("no license whose URL merely contains the letters", () => {
        const repo = fixture();
        repo.addJar("org.example", "plain", "1.0", [{ name: "MIT License", url: "https://example.org/gplot/license" }]);
        assertInvariants(expectBundle(repo));
    });

    test("a license entry that is an unresolved property, instead of shortening the choice", () => {
        const repo = fixture();
        repo.addJar("org.example", "half-read", "1.0", [{ name: "MIT License" },
            { name: "${other.license}", url: "${other.url}" }]);
        expectRefused(repo, /half-read: the license name "\$\{other\.license}".* is not mapped/);
    });

    test("a license entry that says nothing", () => {
        const repo = fixture();
        repo.addJar("org.example", "silent", "1.0", [{ name: "MIT License" }, {}]);
        expectRefused(repo, /silent: the license name "" and URL "" is not mapped/);
    });

    test("a permissive component that carries a GPL text", () => {
        const gpl = "GNU LESSER GENERAL PUBLIC LICENSE\n   Version 3, 29 June 2007\n\nCopyright (C) 2007 Free Software "
            + "Foundation, Inc.\nEveryone is permitted to copy and distribute verbatim copies\n";
        const repo = fixture();
        repo.addJar("org.example", "shaded", "1.0", [{ name: "MIT License" }], [{ name: "LICENSE", text: MIT_TEXT },
            { name: "META-INF/licenses/inner/LICENSE", text: gpl }]);
        repo.addNpm("gpl-inside", "1.0.0", { files: { LICENSE: "SPDX-License-Identifier: GPL-3.0-or-later\n" } });
        repo.dependOn("gpl-inside", "1.0.0");
        repo.writeLock();
        expectRefused(repo, /maven:org\.example:shaded: declared as MIT, but its file META-INF\/licenses\/inner/);
        expectRefused(repo, /npm:gpl-inside: declared as MIT, but its file LICENSE holds a license of the GPL/);
        writeJson(join(repo.policy, "overrides.json"), { overrides: [
            { match: "maven:org.example:shaded", license: "MIT", reason: "Read: the inner code is not shipped." },
            { match: "npm:gpl-inside", license: "MIT", reason: "Read." }] });
        assertInvariants(expectBundle(repo));
    });

    test("no component whose license only mentions the GPL or offers a choice", () => {
        const repo = fixture();
        repo.addJar("org.example", "mentions", "1.0", [{ name: "EPL 2.0" }], [{ name: "META-INF/LICENSE.md",
            text: "Eclipse Public License - v 2.0\nSecondary License: GNU General Public License, Version 2.0\n" },
        { name: "META-INF/licenses/inner", text: "SPDX-License-Identifier: EPL-2.0 OR GPL-2.0-only\n" }]);
        assertInvariants(expectBundle(repo));
    });

    test("a picture, font or data file outside the listed places", () => {
        for (const path of ["web/icons/found.svg", "modules/one/src/words.txt", "modules/two/src/deep/down/a.WOFF2"]) {
            const repo = fixture();
            writeText(join(repo.root, path), "someone else's");
            expectRefused(repo, new RegExp(`assets\\.json: ${path} is shipped but not listed`));
        }
    });

    test("an empty license file of an asset, and an empty canonical text", () => {
        const asset = fixture();
        writeText(join(asset.root, "web", "fonts", "example", "OFL.txt"), " \n");
        expectRefused(asset, /asset:example-font: the license file web\/fonts\/example\/OFL\.txt is empty/);
        const canonical = fixture();
        writeText(join(canonical.policy, "texts", "MIT.txt"), "\n");
        expectRefused(canonical, /MIT\.txt: is empty/);
    });

    test("a packaged part whose library is gone", () => {
        const repo = fixture();
        writeJson(join(repo.policy, "packaged.json"), { components: [{ group: "org.example", name: "loader",
            displayName: "Loader", partOf: "org.example:gone" }] });
        expectRefused(repo, /packaged\.json: org\.example:loader is part of org\.example:gone, which is not on/);
    });

    test("an asset directory that is not listed", () => {
        const repo = fixture();
        writeText(join(repo.root, "web", "fonts", "stray", "font.woff2"), "x");
        expectRefused(repo, /stray/);
    });

    test("a missing node_modules unless the web build is skipped", () => {
        const repo = fixture();
        rmSync(join(repo.root, "node_modules"), { recursive: true, force: true });
        expectRefused(repo, /node_modules: missing; run the web build/);
        const bundle = expectBundle(repo, { webSkip: true });
        assert.equal(bundle.partial, true);
        assert.equal(bundle.counts.npm, 0);
        assert.ok(bundle.partialReasons.length > 0);
    });

    test("a node_modules older than the lockfile", () => {
        const repo = fixture();
        repo.addNpm("drifted", "2.0.0", { installedVersion: "1.0.0" });
        repo.dependOn("drifted", "^2.0.0");
        repo.writeLock();
        expectRefused(repo, /npm:drifted: installed 1\.0\.0, locked 2\.0\.0/);
    });

    test("a locked dependency that is missing from the lockfile", () => {
        const repo = fixture();
        repo.dependOn("phantom", "1.0.0");
        repo.writeLock();
        expectRefused(repo, /phantom/);
    });

    test("an artifact whose POM is missing", () => {
        const repo = fixture();
        writeText(repo.list, `${readFileSync(repo.list, "utf8")}   org.gone:nothing:jar:1.0:compile:`
            + `${join(repo.repository, "nothing.jar")}\n`);
        expectRefused(repo, /org\.gone|nothing/);
    });

    test("a missing or empty dependency list", () => {
        const repo = fixture();
        expectRefused(repo, /the dependency list is missing/, { dependencyList: join(repo.directory, "none.txt") });
        writeText(repo.list, "\nThe following files have been resolved:\n   none\n");
        expectRefused(repo, /lists no artifacts/);
    });

    test("a fixed notice that lacks a language", () => {
        const repo = fixture();
        const fixed = JSON.parse(readFileSync(join(repo.policy, "parison.json"), "utf8"));
        delete fixed.texts.scope.ja;
        writeJson(join(repo.policy, "parison.json"), fixed);
        expectRefused(repo, /parison\.json texts\.scope: the ja text is missing/);
    });

    test("a fixed notice section the server shows that is missing", () => {
        const repo = fixture();
        const fixed = JSON.parse(readFileSync(join(repo.policy, "parison.json"), "utf8"));
        delete fixed.texts.artwork;
        writeJson(join(repo.policy, "parison.json"), fixed);
        expectRefused(repo, /parison\.json texts\.artwork: missing/);
    });

    test("and exits non-zero from the command line", () => {
        const repo = fixture();
        repo.addJar("org.example", "copyleft", "1.0", [{ name: "GPL-2.0-only" }]);
        const script = fileURLToPath(new URL("./collect.mjs", import.meta.url));
        const output = join(repo.directory, "out.json");
        const run = spawnSync(process.execPath, [script, "--root", repo.root, "--dependency-list", repo.list,
            "--output", output, "--version", "1.2.3", "--repository", repo.repository], { encoding: "utf8" });
        assert.equal(run.status, 1);
        assert.match(run.stderr, /GPL-family/);
        assert.equal(spawnSync(process.execPath, [script, "--output"], { encoding: "utf8" }).status, 2);
    });
});

describe("helpers", () => {
    test("a license in a data file's comment block is cut out without the data", () => {
        const text = "# Data drawn from somewhere, under the MIT License:\n#\n# MIT License\n#\n# Copyright (c) 2018 A\n"
            + "# Permission is granted.\nsecret-data\n# later comment\n";
        assert.equal(embeddedLicense(text, { prefix: "# ", start: "MIT License" }),
            "MIT License\n\nCopyright (c) 2018 A\nPermission is granted.");
        assert.equal(embeddedLicense(text, { prefix: "# ", start: "ISC License" }), null);
    });

    test("an asset whose comment block is missing is refused", () => {
        const repo = fixture();
        writeText(join(repo.root, "data", "list.txt"), "# no license here\nvalue\n");
        const config = JSON.parse(readFileSync(join(repo.policy, "assets.json"), "utf8"));
        config.assets.push({ id: "list", kind: "data", name: "List", directory: "data", license: "MIT",
            licenseFile: "list.txt", licenseComment: { prefix: "# ", start: "MIT License" }, copyright: [] });
        writeJson(join(repo.policy, "assets.json"), config);
        expectRefused(repo, /asset:list: data\/list\.txt has no comment block/);
        writeText(join(repo.root, "data", "list.txt"), "# MIT License\n# Copyright (c) 2018 A\nvalue\n");
        const bundle = expectBundle(repo);
        assertInvariants(bundle);
        const list = bundle.components.find((component) => component.id === "asset-list");
        assert.deepEqual(list.copyright, ["Copyright (c) 2018 A"]);
        assert.ok(!bundle.licenses.some((license) => license.text.includes("value")));
    });

    test("component ids are safe in a URL path", () => {
        assert.equal(componentId("npm", null, "@radix-ui/react-dialog"), "npm-radix-ui.react-dialog");
        assert.equal(componentId("maven", "org.example", "core"), "maven-org.example-core");
    });

    test("arguments resolve against the root and reject unknown options", () => {
        const options = parseArguments(["--root", "/r", "--dependency-list", "l.txt", "--output", "o.json",
            "--version", "1", "--web-skip", "true"]);
        assert.equal(options.dependencyList, resolve("/r", "l.txt"));
        assert.equal(options.policyDirectory, resolve("/r", "build-config", "legal"));
        assert.equal(options.webSkip, true);
        assert.throws(() => parseArguments(["--bogus", "x"]), /unknown option --bogus/);
        assert.throws(() => parseArguments(["--output", "o"]), /--dependency-list is required/);
    });
});
