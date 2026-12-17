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
 * The Java half of the license collection: the server's runtime class path as Maven resolved it, the POMs and jars
 * in the local repository.
 *
 * @packageDocumentation
 */

import { existsSync, readFileSync } from "node:fs";
import { join, sep } from "node:path";
import { child, children, parseXml, textAt } from "./xml.mjs";
import { readZipEntries } from "./zip.mjs";

/**
 * One resolved artifact of the class path.
 *
 * @typedef {object} MavenArtifact
 * @property {string} groupId the group id
 * @property {string} artifactId the artifact id
 * @property {string} type the packaging type, normally `jar`
 * @property {string | undefined} classifier the classifier, if any
 * @property {string} version the resolved version
 * @property {string} scope the scope it was resolved in
 * @property {string | undefined} file the absolute path of the artifact file, when the list carries it
 */

/** One line of `dependency:list`: `group:artifact:type[:classifier]:version:scope[:file]`, then an optional module note. */
const LINE = /^([^:\s]+):([^:\s]+):([^:\s]+):(?:([^:\s]+):)?([^:\s]+):(compile|runtime|provided|system|test)(?::(.+?))?(?: -- .*)?$/;

/**
 * Parses the output file of `maven-dependency-plugin:list`.
 *
 * @param {string} text the file's content
 * @returns {MavenArtifact[]} the artifacts in file order
 * @throws {Error} if an indented line is not an artifact line
 */
export function parseDependencyList(text) {
    const artifacts = [];
    for (const raw of text.replace(/\r\n?/g, "\n").split("\n")) {
        if (!/^\s+\S/.test(raw)) {
            continue;
        }
        const line = raw.trim();
        if (line === "none") {
            continue;
        }
        const match = LINE.exec(line);
        if (match === null) {
            throw new Error(`dependency list: cannot read the line "${line}"`);
        }
        const [, groupId, artifactId, type, classifier, version, scope, file] = match;
        artifacts.push({ groupId, artifactId, type, classifier, version, scope, file: file?.trim() });
    }
    return artifacts;
}

/**
 * The license-relevant facts of a POM and its parents.
 *
 * @typedef {object} PomFacts
 * @property {string | undefined} name the artifact's own display name
 * @property {string | undefined} url the project URL, from the nearest POM that has one
 * @property {{name?: string, url?: string}[]} licenses the licenses of the nearest POM that declares any
 * @property {string | undefined} organization the organization name of the nearest POM that has one
 * @property {string[]} developers the developer names of the nearest POM that lists any
 * @property {string | undefined} inceptionYear the inception year of the nearest POM that has one
 */

/**
 * Returns the path of an artifact file in a Maven repository.
 *
 * @param {string} repository the repository root
 * @param {string} groupId the group id
 * @param {string} artifactId the artifact id
 * @param {string} version the version
 * @param {string} extension the file extension, `pom` or `jar`
 * @returns {string} the path
 */
export function repositoryPath(repository, groupId, artifactId, version, extension) {
    return join(repository, ...groupId.split("."), artifactId, version, `${artifactId}-${version}.${extension}`);
}

/**
 * Derives the repository root from an artifact file path inside it.
 *
 * @param {MavenArtifact} artifact the artifact with its file
 * @returns {string | undefined} the root, or `undefined` when the path does not have the repository layout
 */
export function repositoryOf(artifact) {
    if (artifact.file === undefined) {
        return undefined;
    }
    const tail = [...artifact.groupId.split("."), artifact.artifactId, artifact.version].join(sep) + sep;
    const index = artifact.file.lastIndexOf(sep + tail);
    return index < 0 ? undefined : artifact.file.slice(0, index);
}

/**
 * Reads the license-relevant facts of a POM, walking up to eight parents.
 *
 * @param {string} repository the repository root
 * @param {string} groupId the group id
 * @param {string} artifactId the artifact id
 * @param {string} version the version
 * @returns {PomFacts} the facts
 * @throws {Error} if the POM or one of its parents is missing from the repository or malformed
 */
export function readPomFacts(repository, groupId, artifactId, version) {
    /** @type {PomFacts} */
    const facts = { name: undefined, url: undefined, licenses: [], organization: undefined, developers: [],
        inceptionYear: undefined };
    let coordinates = { groupId, artifactId, version };
    for (let depth = 0; depth < 9 && coordinates !== undefined; depth++) {
        const path = repositoryPath(repository, coordinates.groupId, coordinates.artifactId, coordinates.version,
            "pom");
        if (!existsSync(path)) {
            throw new Error(`${groupId}:${artifactId}:${version}: the POM ${path} is missing from the local repository`);
        }
        let pom;
        try {
            pom = parseXml(readFileSync(path, "utf8"));
        } catch (error) {
            throw new Error(`${path}: ${error.message}`);
        }
        if (depth === 0) {
            facts.name = clean(textAt(pom, "name"));
        }
        facts.url ??= clean(textAt(pom, "url"));
        if (facts.licenses.length === 0) {
            facts.licenses = children(child(pom, "licenses"), "license")
                .map(declaredLicense);
        }
        facts.organization ??= clean(textAt(pom, "organization", "name"));
        if (facts.developers.length === 0) {
            facts.developers = children(child(pom, "developers"), "developer")
                .map((developer) => clean(textAt(developer, "name")) ?? clean(textAt(developer, "organization")))
                .filter((name) => name !== undefined);
        }
        facts.inceptionYear ??= clean(textAt(pom, "inceptionYear"));
        const parent = child(pom, "parent");
        coordinates = parent === undefined ? undefined : {
            groupId: textAt(parent, "groupId"),
            artifactId: textAt(parent, "artifactId"),
            version: textAt(parent, "version"),
        };
        if (coordinates !== undefined
            && (coordinates.groupId === undefined || coordinates.artifactId === undefined
                || coordinates.version === undefined)) {
            coordinates = undefined;
        }
    }
    return facts;
}

/**
 * Reads one `<license>` entry. An entry whose name and URL both hold an unresolved property is kept as written, so
 * that it is refused as unmapped: dropping it would turn a choice of two licenses into one nobody reviewed.
 *
 * @param {import("./xml.mjs").XmlElement} license the entry
 * @returns {{name?: string, url?: string}} its name and URL
 */
function declaredLicense(license) {
    const name = textAt(license, "name");
    const url = textAt(license, "url");
    const resolved = { name: clean(name), url: clean(url) };
    return resolved.name === undefined && resolved.url === undefined ? { name, url } : resolved;
}

/**
 * Drops values that still contain an unresolved Maven property, which would show as `${...}` on the page.
 *
 * @param {string | undefined} value the value
 * @returns {string | undefined} the value, or `undefined` when it is absent or holds a property reference
 */
function clean(value) {
    return value === undefined || value.includes("${") ? undefined : value;
}

/**
 * Tells license files apart from notice files by entry name.
 *
 * @param {string} name the entry path
 * @returns {"license" | "notice" | null} the kind, or `null` for any other entry
 */
export function legalFileKind(name) {
    if (/\.(class|java|properties|js|css|json|xml|html?|png|svg|kotlin_module)$/i.test(name)) {
        return null;
    }
    const segments = name.split("/");
    const base = segments[segments.length - 1];
    if (/notice/i.test(base)) {
        return "notice";
    }
    if (/licen[cs]e|copying/i.test(base) || segments.slice(0, -1).some((segment) => /^licen[cs]es?$/i.test(segment))) {
        return "license";
    }
    return null;
}

/**
 * Reads the license and notice files of a jar.
 *
 * @param {string} file the jar's path
 * @returns {{licenses: {file: string, text: string, primary: boolean}[], notices: {file: string, text: string,
 *     primary: boolean}[]}} the files, each list ordered with the jar's own license first, then other `META-INF/`
 *     files, then by name; `primary` marks the jar's own license text
 * @throws {Error} if the jar cannot be read
 */
export function readJarLegalFiles(file) {
    const entries = readZipEntries(readFileSync(file), (name) => legalFileKind(name) !== null, file);
    const order = (left, right) => rank(left.file) - rank(right.file) || left.file.localeCompare(right.file);
    const licenses = [];
    const notices = [];
    for (const entry of entries) {
        const target = legalFileKind(entry.name) === "license" ? licenses : notices;
        if (entry.text.trim() !== "") {
            target.push({ file: entry.name, text: entry.text, primary: isPrimaryLicense(entry.name) });
        }
    }
    return { licenses: licenses.sort(order), notices: notices.sort(order) };
}

/**
 * Tells whether an entry is the jar's own license text rather than the text of code the jar bundles.
 *
 * @param {string} name the entry path
 * @returns {boolean} whether it is `LICENSE`, `LICENSE.txt` or `LICENSE.md` (any case, or `COPYING`) at the root or
 *     directly in `META-INF/`
 */
export function isPrimaryLicense(name) {
    return /^(META-INF\/)?(licen[cs]e|copying)(\.(txt|md))?$/i.test(name);
}

/**
 * Ranks entry names so that a jar's own `META-INF/LICENSE` comes before bundled third-party texts.
 *
 * @param {string} name the entry path
 * @returns {number} 0 for the jar's own license, 1 for another file directly in `META-INF/`, 2 for any other
 */
function rank(name) {
    if (isPrimaryLicense(name)) {
        return 0;
    }
    return /^META-INF\/[^/]+$/.test(name) ? 1 : 2;
}
