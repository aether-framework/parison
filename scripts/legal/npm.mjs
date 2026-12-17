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
 * The browser half of the license collection: the production dependency closure of every workspace package, read
 * from the root `package-lock.json`, and the installed packages in `node_modules`.
 *
 * @packageDocumentation
 */

import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { stripByteOrderMark } from "./zip.mjs";

/**
 * One third-party package of the closure.
 *
 * @typedef {object} NpmPackage
 * @property {string} name the package name
 * @property {string} version the locked version
 * @property {string} location the lockfile key, for example `node_modules/react`
 * @property {string | undefined} license the license expression the lockfile records
 */

/**
 * Computes the third-party packages the workspace packages need at run time: their `dependencies` and
 * `optionalDependencies`, transitively, resolved the way Node resolves them
 * (from the requiring package's own `node_modules` up to the root). Workspace packages and linked local packages
 * are Parison's own: they are walked, never listed.
 *
 * @param {object} lock the parsed `package-lock.json` (lockfile version 2 or 3)
 * @param {string[]} [extra] names of further packages to list without their dependencies, such as development
 *     tools that emit code into the bundle
 * @returns {{packages: NpmPackage[], errors: string[]}} the packages sorted by name and version, and the
 *     dependencies that could not be resolved
 * @throws {Error} if the lockfile has no `packages` section
 */
export function npmClosure(lock, extra = []) {
    const entries = lock.packages;
    if (entries === undefined) {
        throw new Error("package-lock.json: no \"packages\" section; lockfile version 2 or newer is required");
    }
    const errors = [];
    const found = new Map();
    const visited = new Set();
    const queue = workspaceLocations(entries);
    while (queue.length > 0) {
        const location = queue.shift();
        if (visited.has(location)) {
            continue;
        }
        visited.add(location);
        const entry = entries[location];
        if (isThirdParty(location, entry)) {
            found.set(location, {
                name: packageName(location, entry), version: entry.version, location, license: licenseOf(entry),
            });
        }
        // Peer dependencies are left out: a peer is provided by whoever installs the package, so a shipped peer is
        // already a dependency of a workspace package, while a peer of a build helper (the SDK's Vite plugin
        // names Vite) never reaches the browser.
        const wanted = [
            ...Object.keys(entry.dependencies ?? {}).map((name) => [name, false]),
            ...Object.keys(entry.optionalDependencies ?? {}).map((name) => [name, true]),
        ];
        for (const [name, optional] of wanted) {
            const resolved = resolve(entries, location, name);
            if (resolved === undefined) {
                if (!optional) {
                    errors.push(`package-lock.json: ${name}, required by ${location || "the root"}, is not locked`);
                }
                continue;
            }
            queue.push(resolved);
        }
    }
    for (const name of extra) {
        const location = `node_modules/${name}`;
        const entry = entries[location];
        if (entry === undefined) {
            errors.push(`bundled-dev.json: ${name} is not in package-lock.json; remove it or install it`);
            continue;
        }
        found.set(location, { name, version: entry.version, location, license: licenseOf(entry) });
    }
    const packages = [...found.values()].sort((left, right) => left.name.localeCompare(right.name)
        || left.version.localeCompare(right.version) || left.location.localeCompare(right.location));
    return { packages, errors };
}

/**
 * Lists the lockfile keys of the workspace packages the root declares.
 *
 * @param {object} entries the lockfile's `packages` section
 * @returns {string[]} the keys, sorted
 */
function workspaceLocations(entries) {
    const patterns = entries[""]?.workspaces ?? [];
    const keys = Object.keys(entries).filter((key) => key !== "" && !key.includes("node_modules/"));
    const matches = keys.filter((key) => patterns.some((pattern) => pattern.endsWith("/*")
        ? key.startsWith(pattern.slice(0, -1)) && !key.slice(pattern.length - 1).includes("/")
        : key === pattern));
    return matches.sort();
}

/**
 * Tells whether a lockfile entry is a third-party package rather than a workspace or linked local package.
 *
 * @param {string} location the lockfile key
 * @param {object} entry the entry
 * @returns {boolean} whether it is installed from a registry into `node_modules`
 */
function isThirdParty(location, entry) {
    return location.includes("node_modules/") && entry.link !== true;
}

/**
 * Resolves a dependency the way Node does: from the requiring package's own `node_modules` up to the root.
 * A link entry resolves to its target.
 *
 * @param {object} entries the lockfile's `packages` section
 * @param {string} from the requiring package's key
 * @param {string} name the dependency's name
 * @returns {string | undefined} the resolved key, or `undefined`
 */
function resolve(entries, from, name) {
    let base = from;
    for (;;) {
        const candidate = base === "" ? `node_modules/${name}` : `${base}/node_modules/${name}`;
        const entry = entries[candidate];
        if (entry !== undefined) {
            return entry.link === true ? entry.resolved : candidate;
        }
        if (base === "") {
            return undefined;
        }
        const index = base.lastIndexOf("/node_modules/");
        base = index < 0 ? "" : base.slice(0, index);
    }
}

/**
 * Returns a package's name from its lockfile key.
 *
 * @param {string} location the key
 * @param {object} entry the entry, whose `name` wins for aliased packages
 * @returns {string} the name
 */
function packageName(location, entry) {
    if (typeof entry.name === "string") {
        return entry.name;
    }
    const index = location.lastIndexOf("node_modules/");
    return location.slice(index + "node_modules/".length);
}

/**
 * Returns the license expression of a lockfile entry.
 *
 * @param {object} entry the entry
 * @returns {string | undefined} the expression, or `undefined` when the entry records none
 */
function licenseOf(entry) {
    return typeof entry.license === "string" && entry.license.trim() !== "" ? entry.license.trim() : undefined;
}

/**
 * Reads what the installed copy of a package says about itself and the legal files it ships.
 *
 * @param {string} root the repository root
 * @param {NpmPackage} pkg the package
 * @returns {{installedVersion: string | undefined, license: string | undefined, homepage: string | undefined,
 *     author: string | undefined, licenses: {file: string, text: string, primary: boolean}[], notices: {file:
 *     string, text: string, primary: boolean}[]}} the facts; `installedVersion` is `undefined` when the package is
 *     not installed; every license file at a package's root is its own (`primary`)
 */
export function readInstalledPackage(root, pkg) {
    const directory = join(root, pkg.location);
    const manifestPath = join(directory, "package.json");
    if (!existsSync(manifestPath)) {
        return { installedVersion: undefined, license: undefined, homepage: undefined, author: undefined,
            licenses: [], notices: [] };
    }
    const manifest = JSON.parse(readFileSync(manifestPath, "utf8"));
    const licenses = [];
    const notices = [];
    for (const file of readdirSync(directory).sort()) {
        const target = /^(licen[cs]e|copying)([-_.].*)?$/i.test(file) ? licenses
            : /^notice([-_.].*)?$/i.test(file) ? notices : undefined;
        if (target === undefined) {
            continue;
        }
        const text = stripByteOrderMark(readFileSync(join(directory, file), "utf8"));
        if (text.trim() !== "") {
            target.push({ file, text, primary: true });
        }
    }
    return {
        installedVersion: manifest.version,
        license: typeof manifest.license === "string" ? manifest.license : undefined,
        homepage: urlOf(manifest),
        author: authorOf(manifest.author),
        licenses,
        notices,
    };
}

/**
 * Returns a package's web address: its homepage, else its repository.
 *
 * @param {object} manifest the package manifest
 * @returns {string | undefined} the address
 */
function urlOf(manifest) {
    if (typeof manifest.homepage === "string") {
        return manifest.homepage;
    }
    const repository = typeof manifest.repository === "string" ? manifest.repository : manifest.repository?.url;
    if (typeof repository !== "string") {
        return undefined;
    }
    return repository.replace(/^git\+/, "").replace(/\.git$/, "").replace(/^git:\/\//, "https://");
}

/**
 * Returns an author's name from the manifest's `author` field.
 *
 * @param {unknown} author the field
 * @returns {string | undefined} the name without email and URL
 */
function authorOf(author) {
    if (typeof author === "string") {
        return author.replace(/<[^>]*>|\([^)]*\)/g, "").trim() || undefined;
    }
    return typeof author?.name === "string" ? author.name : undefined;
}
