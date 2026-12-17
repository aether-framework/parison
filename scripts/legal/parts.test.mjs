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
 * Tests the license collector's parts on their own: the zip reader, the XML reader, SPDX expressions, the
 * `dependency:list` parser, the legal file names in jars, text keys and copyright lines.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { after, describe, test } from "node:test";

import { writeZip } from "./fixture.mjs";
import { legalFileKind, parseDependencyList, readJarLegalFiles } from "./maven.mjs";
import { alternatives, alternativeText } from "./spdx.mjs";
import { copyrightLines, normalizeText, textKey } from "./texts.mjs";
import { parseXml, textAt } from "./xml.mjs";
import { readZipEntries } from "./zip.mjs";

/** The temporary directory of this file's tests. */
const directory = mkdtempSync(join(tmpdir(), "parison-legal-parts-"));

after(() => rmSync(directory, { recursive: true, force: true }));

describe("zip", () => {
    test("reads stored and deflated entries and skips the rest", () => {
        const file = join(directory, "a.jar");
        writeZip(file, [{ name: "META-INF/LICENSE", text: "﻿stored text" },
            { name: "META-INF/NOTICE.txt", text: "deflated ".repeat(50), deflate: true },
            { name: "Example.class", text: "binary" }]);
        const entries = readZipEntries(readFileSync(file), (name) => !name.endsWith(".class"), file);
        assert.deepEqual(entries.map((entry) => entry.name), ["META-INF/LICENSE", "META-INF/NOTICE.txt"]);
        assert.equal(entries[1].text, "deflated ".repeat(50));
    });

    test("refuses a file that is not a zip, naming it", () => {
        const file = join(directory, "broken.jar");
        writeFileSync(file, "not a zip at all");
        assert.throws(() => readZipEntries(readFileSync(file), () => true, file), /broken\.jar/);
    });

    test("orders a jar's own license first and keeps bundled ones", () => {
        const file = join(directory, "b.jar");
        writeZip(file, [{ name: "META-INF/licenses/ASM", text: "asm text" },
            { name: "META-INF/LICENSE.txt", text: "own text" }, { name: "META-INF/NOTICE", text: "notice" },
            { name: "META-INF/maven/x/pom.xml", text: "<project/>" }]);
        const files = readJarLegalFiles(file);
        assert.deepEqual(files.licenses.map((entry) => [entry.file, entry.primary]),
            [["META-INF/LICENSE.txt", true], ["META-INF/licenses/ASM", false]]);
        assert.deepEqual(files.notices.map((entry) => entry.file), ["META-INF/NOTICE"]);
    });

    test("names legal files by kind", () => {
        assert.equal(legalFileKind("META-INF/LICENSE"), "license");
        assert.equal(legalFileKind("license.txt"), "license");
        assert.equal(legalFileKind("META-INF/NOTICE.md"), "notice");
        assert.equal(legalFileKind("META-INF/FastDoubleParser-LICENSE"), "license");
        assert.equal(legalFileKind("org/example/License.class"), null);
        assert.equal(legalFileKind("META-INF/MANIFEST.MF"), null);
    });
});

describe("xml", () => {
    test("reads nested text, entities and CDATA and skips comments", () => {
        const root = parseXml("<?xml version='1.0'?><!-- c --><project a='1'><licenses><license>"
            + "<name>A &amp; B</name><url><![CDATA[https://x]]></url></license></licenses></project>");
        assert.equal(textAt(root, "licenses", "license", "name"), "A & B");
        assert.equal(textAt(root, "licenses", "license", "url"), "https://x");
        assert.equal(textAt(root, "missing"), undefined);
    });
});

describe("spdx", () => {
    test("splits a choice into alternatives and keeps conjunctions and exceptions", () => {
        assert.deepEqual(alternatives("MIT"), [["MIT"]]);
        assert.deepEqual(alternatives("(MIT OR Apache-2.0)").map(alternativeText), ["MIT", "Apache-2.0"]);
        assert.deepEqual(alternatives("EPL-2.0 OR GPL-2.0-only WITH Classpath-exception-2.0").map(alternativeText),
            ["EPL-2.0", "GPL-2.0-only WITH Classpath-exception-2.0"]);
        assert.deepEqual(alternatives("MIT AND (BSD-3-Clause OR ISC)").map(alternativeText),
            ["BSD-3-Clause AND MIT", "ISC AND MIT"]);
    });

    test("refuses a broken expression", () => {
        assert.throws(() => alternatives("(MIT OR"));
    });
});

describe("dependency list", () => {
    test("parses artifacts with and without classifier and module notes", () => {
        const artifacts = parseDependencyList("\nThe following files have been resolved:\n"
            + "   org.example:core:jar:1.0:compile:/m2/core.jar -- module core\n"
            + "   org.example:native:jar:linux-x86_64:2.0:runtime:/m2/native.jar -- module native [auto]\n"
            + "   none\n");
        assert.deepEqual(artifacts.map((artifact) => [artifact.artifactId, artifact.classifier, artifact.version,
            artifact.file]), [["core", undefined, "1.0", "/m2/core.jar"],
            ["native", "linux-x86_64", "2.0", "/m2/native.jar"]]);
    });

    test("refuses an indented line that is no artifact", () => {
        assert.throws(() => parseDependencyList("   this is not an artifact\n"));
    });
});

describe("texts", () => {
    test("keys ignore whitespace and line endings but not words", () => {
        assert.equal(textKey("license", "A  b\r\nc\n"), textKey("license", "A b c"));
        assert.notEqual(textKey("license", "A b c"), textKey("license", "A b d"));
        assert.match(textKey("notice", "x"), /^notice-[0-9a-f]{16}$/);
    });

    test("normalizes line endings and trailing blanks", () => {
        assert.equal(normalizeText("\n\na  \r\nb\t\n\n"), "a\nb");
    });

    test("finds copyright lines and skips template placeholders", () => {
        assert.deepEqual(copyrightLines("MIT\nCopyright (c) 2020 Someone\n(c) 2021 Other\n"
            + "Copyright (c) <year> <copyright holders>\nCopyright [yyyy] [name of copyright owner]\n"
            + "Copyright {yyyy} {name of copyright owner}\n"), ["Copyright (c) 2020 Someone", "(c) 2021 Other"]);
    });

    test("takes a lettered list item for no copyright line", () => {
        // Section 4 of the Apache License 2.0 lists its conditions as (a) to (d); item (c) is no copyright.
        assert.deepEqual(copyrightLines("(b) You must cause any modified files to carry notices\n"
            + "(c) You must retain, in the Source form of any Derivative Works\n"
            + "(c) Copyright 2019 Someone\n(C) 2018 Other\n(c) The Foo Authors 2017\n"),
            ["(c) Copyright 2019 Someone", "(C) 2018 Other", "(c) The Foo Authors 2017"]);
    });
});
