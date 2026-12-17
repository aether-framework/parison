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
 * Builds invented repositories for the license collector's tests: a repository root with `LICENSE`, `NOTICE`, a
 * lockfile and `node_modules`, a policy directory, a local Maven repository with POMs and jars, and the
 * `dependency:list` output that names them. Each test starts from {@link createFixture} and changes one thing.
 *
 * @packageDocumentation
 */

import { crc32, deflateRawSync } from "node:zlib";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";

/** A short MIT text with a holder, as a library ships it. */
export const MIT_TEXT = "MIT License\n\nCopyright (c) 2024 Example Authors\n\nPermission is hereby granted, free of "
    + "charge, to any person obtaining a copy of this software.\n";

/** A short Apache text as a jar ships it. */
export const APACHE_TEXT = "Apache License\nVersion 2.0, January 2004\n\nTERMS AND CONDITIONS FOR USE.\n";

/**
 * Writes a zip archive.
 *
 * @param {string} file the archive path
 * @param {{name: string, text: string, deflate?: boolean}[]} entries the entries, stored unless `deflate`
 */
export function writeZip(file, entries) {
    const locals = [];
    const centrals = [];
    let offset = 0;
    for (const entry of entries) {
        const name = Buffer.from(entry.name, "utf8");
        const raw = Buffer.from(entry.text, "utf8");
        const data = entry.deflate ? deflateRawSync(raw) : raw;
        const method = entry.deflate ? 8 : 0;
        const local = Buffer.alloc(30);
        local.writeUInt32LE(0x04034b50, 0);
        local.writeUInt16LE(20, 4);
        local.writeUInt16LE(0x0800, 6);
        local.writeUInt16LE(method, 8);
        local.writeUInt32LE(crc32(raw), 14);
        local.writeUInt32LE(data.length, 18);
        local.writeUInt32LE(raw.length, 22);
        local.writeUInt16LE(name.length, 26);
        const central = Buffer.alloc(46);
        central.writeUInt32LE(0x02014b50, 0);
        central.writeUInt16LE(20, 4);
        central.writeUInt16LE(20, 6);
        central.writeUInt16LE(0x0800, 8);
        central.writeUInt16LE(method, 10);
        central.writeUInt32LE(crc32(raw), 16);
        central.writeUInt32LE(data.length, 20);
        central.writeUInt32LE(raw.length, 24);
        central.writeUInt16LE(name.length, 28);
        central.writeUInt32LE(offset, 42);
        locals.push(local, name, data);
        centrals.push(central, name);
        offset += local.length + name.length + data.length;
    }
    const directory = Buffer.concat(centrals);
    const end = Buffer.alloc(22);
    end.writeUInt32LE(0x06054b50, 0);
    end.writeUInt16LE(entries.length, 8);
    end.writeUInt16LE(entries.length, 10);
    end.writeUInt32LE(directory.length, 12);
    end.writeUInt32LE(offset, 16);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, Buffer.concat([...locals, directory, end]));
}

/**
 * Writes a JSON file.
 *
 * @param {string} file the path
 * @param {unknown} value the value
 */
export function writeJson(file, value) {
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, `${JSON.stringify(value, null, 2)}\n`, "utf8");
}

/**
 * Writes a text file, creating its directory.
 *
 * @param {string} file the path
 * @param {string} text the content
 */
export function writeText(file, text) {
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, text, "utf8");
}

/**
 * An invented repository for one test.
 *
 * @typedef {object} Fixture
 * @property {string} directory the temporary directory holding everything; removed by `dispose`
 * @property {string} root the repository root
 * @property {string} policy the policy directory
 * @property {string} repository the local Maven repository
 * @property {string} list the `dependency:list` output file
 * @property {(groupId: string, artifactId: string, version: string, licenses: {name?: string, url?: string}[],
 *     jarEntries?: {name: string, text: string, deflate?: boolean}[], extra?: string) => void} addJar adds an
 *     artifact: its POM, its jar and its line in the dependency list
 * @property {(name: string, version: string, options?: {license?: string, files?: Record<string, string>,
 *     dependencies?: Record<string, string>, location?: string, installedVersion?: string}) => void} addNpm adds a
 *     locked and installed npm package; `location` defaults to `node_modules/<name>`
 * @property {(name: string, range: string) => void} dependOn makes the shell workspace depend on a package
 * @property {() => import("./collect.mjs").CollectOptions} options the collector options for this fixture
 * @property {() => void} writeLock writes `package-lock.json` from the packages added so far
 * @property {() => void} dispose removes the temporary directory
 */

/**
 * Creates a valid invented repository with one Java library, one npm package and one font, and a policy that admits
 * them. Tests add or break one thing and call `writeLock` after changing npm packages.
 *
 * @returns {Fixture} the fixture
 */
export function createFixture() {
    const directory = mkdtempSync(join(tmpdir(), "parison-legal-"));
    const root = join(directory, "repo");
    const policy = join(root, "build-config", "legal");
    const repository = join(directory, "m2");
    const list = join(directory, "java-runtime.txt");
    const lines = ["", "The following files have been resolved:"];
    const lock = {
        name: "parison",
        lockfileVersion: 3,
        packages: {
            "": { name: "parison", workspaces: ["parison-web"] },
            "parison-web": { name: "parison-web", version: "0.1.0", dependencies: {} },
            "node_modules/parison-web": { resolved: "parison-web", link: true },
        },
    };

    writeText(join(root, "LICENSE"), `${APACHE_TEXT}\nFull text of Parison's license.\n`);
    writeText(join(root, "NOTICE"), "Parison\nCopyright 2026 Splatgames.de Software and Contributors\n");
    writeJson(join(policy, "allowed.json"), {
        allowed: ["Apache-2.0", "MIT", "BSD-3-Clause", "EPL-2.0", "MPL-2.0", "OFL-1.1"],
    });
    writeJson(join(policy, "license-names.json"), {
        names: {
            "apache license, version 2.0": "Apache-2.0",
            "mit license": "MIT",
            "epl 2.0": "EPL-2.0",
            "mpl 2.0": "MPL-2.0",
            "lgpl-2.1-only": "LGPL-2.1-only",
            "gpl-2.0-only": "GPL-2.0-only",
            "the bsd license": null,
            "edl 1.0": "BSD-3-Clause",
        },
        urls: { "example.org/bsd-license": "BSD-3-Clause" },
    });
    writeJson(join(policy, "elections.json"), { elections: [] });
    writeJson(join(policy, "overrides.json"), { overrides: [] });
    writeJson(join(policy, "bundled-dev.json"), { packages: [] });
    writeJson(join(policy, "packaged.json"), { components: [] });
    writeJson(join(policy, "assets.json"), {
        roots: ["web/fonts"],
        searched: ["web", "modules/*/src"],
        own: ["web/brand", "modules/*/src/pictures"],
        assets: [{
            id: "example-font", kind: "font", name: "Example Font", directory: "web/fonts/example",
            license: "OFL-1.1", licenseFile: "OFL.txt", copyright: ["Copyright 2020 The Example Font Authors"],
        }],
    });
    writeText(join(root, "web", "brand", "logo.svg"), "<svg/>");
    writeText(join(root, "modules", "one", "src", "pictures", "screen.png"), "own");
    writeText(join(root, "web", "fonts", "example", "OFL.txt"), "Copyright 2020 The Example Font Authors\n\n"
        + "SIL OPEN FONT LICENSE Version 1.1\n");
    const fixed = (text) => ({ en: `${text} (en)`, de: `${text} (de)`, ja: `${text} (ja)` });
    writeJson(join(policy, "parison.json"), {
        name: "Parison",
        publisher: "Splatgames.de Software",
        license: "Apache-2.0",
        copyright: "Copyright 2026 Splatgames.de Software and Contributors",
        securityContact: "security@splatgames.de",
        texts: {
            about: fixed("About"), scope: fixed("Scope"), thirdParty: fixed("Third party"), artwork: fixed("Artwork"),
            security: fixed("Security"),
        },
        trademarks: [fixed("Marks")],
    });
    const canonical = { "Apache-2.0": APACHE_TEXT, MIT: "MIT License\n\nCopyright (c) <year> <copyright holders>\n",
        "BSD-3-Clause": "Copyright (c) <year> <owner>.\n\nRedistribution and use in source and binary forms.\n",
        "EPL-2.0": "Eclipse Public License - v 2.0\n", "OFL-1.1": "SIL OPEN FONT LICENSE Version 1.1\n" };
    const sources = {};
    for (const [id, text] of Object.entries(canonical)) {
        writeText(join(policy, "texts", `${id}.txt`), text);
        sources[id] = `https://example.org/spdx/${id}.txt`;
    }
    writeJson(join(policy, "texts", "sources.json"), { texts: sources });

    const fixture = {
        directory, root, policy, repository, list,
        addJar(groupId, artifactId, version, licenses, jarEntries = [], extra = "") {
            const base = join(repository, ...groupId.split("."), artifactId, version);
            const licenseXml = licenses.map((license) => `<license>${license.name === undefined ? ""
                : `<name>${license.name}</name>`}${license.url === undefined ? "" : `<url>${license.url}</url>`}`
                + `</license>`).join("");
            writeText(join(base, `${artifactId}-${version}.pom`), `<?xml version="1.0"?>\n<project>`
                + `<groupId>${groupId}</groupId><artifactId>${artifactId}</artifactId><version>${version}</version>`
                + `<name>${artifactId} library</name><url>https://example.org/${artifactId}</url>`
                + `<licenses>${licenseXml}</licenses>${extra}</project>\n`);
            const jar = join(base, `${artifactId}-${version}.jar`);
            writeZip(jar, [{ name: "META-INF/MANIFEST.MF", text: "Manifest-Version: 1.0\n" }, ...jarEntries]);
            lines.push(`   ${groupId}:${artifactId}:jar:${version}:compile:${jar} -- module ${artifactId}`);
            writeText(list, `${lines.join("\n")}\n`);
        },
        addNpm(name, version, npmOptions = {}) {
            const location = npmOptions.location ?? `node_modules/${name}`;
            lock.packages[location] = {
                version, license: npmOptions.license ?? "MIT",
                ...(npmOptions.dependencies === undefined ? {} : { dependencies: npmOptions.dependencies }),
            };
            writeJson(join(root, location, "package.json"), {
                name, version: npmOptions.installedVersion ?? version, license: npmOptions.license ?? "MIT",
            });
            for (const [file, text] of Object.entries(npmOptions.files ?? { LICENSE: MIT_TEXT })) {
                writeText(join(root, location, file), text);
            }
        },
        dependOn(name, range) {
            lock.packages["parison-web"].dependencies[name] = range;
        },
        writeLock() {
            writeJson(join(root, "package-lock.json"), lock);
        },
        options() {
            return { root, dependencyList: list, policyDirectory: policy, version: "1.2.3", repository,
                webSkip: false };
        },
        dispose() {
            rmSync(directory, { recursive: true, force: true });
        },
    };
    fixture.addJar("org.example", "example-core", "1.0", [{ name: "Apache License, Version 2.0" }],
        [{ name: "META-INF/LICENSE", text: APACHE_TEXT, deflate: true },
            { name: "META-INF/NOTICE", text: "Example Core\nCopyright 2024 Example Org\n" }]);
    lines.push("   de.splatgames.parison:parison-module-api:jar:1.2.3:compile:/nowhere/api.jar -- module api");
    writeText(list, `${lines.join("\n")}\n`);
    fixture.addNpm("left-pad", "1.3.0");
    fixture.dependOn("left-pad", "^1.3.0");
    fixture.writeLock();
    return fixture;
}
