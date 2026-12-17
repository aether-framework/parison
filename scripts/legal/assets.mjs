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
 * Finds media and data files in the shipped sources that neither a listed third-party asset nor Parison's own work
 * accounts for, so a foreign font, picture or word list cannot slip in without its license.
 *
 * @packageDocumentation
 */

import { existsSync, readdirSync } from "node:fs";
import { join } from "node:path";

/** The files looked for: fonts, pictures, sound, film, models, archives and plain data, but no source code. */
const MEDIA = new RegExp(`\\.(${[
    "woff2?", "ttf", "otf", "eot", "png", "jpe?g", "gif", "webp", "avif", "bmp", "tga", "ico", "svg", "psd", "hdr",
    "exr", "ktx2?", "mp3", "ogg", "opus", "wav", "flac", "m4a", "mp4", "webm", "mov", "glb", "gltf", "wasm", "bin",
    "dat", "txt", "csv", "tsv", "zip", "gz", "jar", "pdf",
].join("|")})$`, "i");

/**
 * Where third-party and own files lie, from `assets.json`.
 *
 * @typedef {object} AssetConfig
 * @property {string[]} searched the directories searched; a segment may be `*`, which stands for any one directory
 * @property {string[]} own the directories and files that hold Parison's own work, with the same `*`
 * @property {{directory: string, licenseFile: string, licenseComment?: object}[]} assets the listed third-party assets
 */

/**
 * Lists the media and data files nobody accounts for.
 *
 * @param {string} root the repository root
 * @param {AssetConfig} config where files lie
 * @returns {string[]} one error per file, naming it, and one per searched pattern that matches no directory
 */
export function findUnlistedFiles(root, config) {
    const errors = [];
    // An asset that carries its license inside is one file; its directory may hold other things.
    const accounted = [...config.own, ...config.assets.map((asset) => asset.licenseComment === undefined
        ? asset.directory : `${asset.directory}/${asset.licenseFile}`)].map((path) => path.split("/"));
    for (const pattern of config.searched) {
        const directories = expand(root, pattern);
        if (directories.length === 0) {
            errors.push(`assets.json: the searched directory ${pattern} does not exist`);
        }
        for (const directory of directories) {
            for (const file of mediaFiles(root, directory)) {
                const segments = file.split("/");
                if (!accounted.some((path) => path.every((segment, at) => segment === "*" ? segments[at] !== undefined
                    : segment === segments[at]))) {
                    errors.push(`assets.json: ${file} is shipped but not listed; add it with its license, or its `
                        + `directory to "own" if it is Parison's own work`);
                }
            }
        }
    }
    return errors;
}

/**
 * Resolves the `*` segments of a pattern to the directories that exist.
 *
 * @param {string} root the repository root
 * @param {string} pattern the pattern, relative to the root
 * @returns {string[]} the directories, relative to the root, sorted
 */
function expand(root, pattern) {
    let found = [""];
    for (const segment of pattern.split("/")) {
        found = found.flatMap((base) => segment !== "*" ? [join(base, segment)]
            : readdirSync(join(root, base), { withFileTypes: true }).filter((entry) => entry.isDirectory())
                .map((entry) => join(base, entry.name)))
            .filter((directory) => existsSync(join(root, directory)));
    }
    return found.map((directory) => directory.replaceAll("\\", "/")).sort();
}

/**
 * Lists the media and data files below a directory, without those of installed packages.
 *
 * @param {string} root the repository root
 * @param {string} directory the directory, relative to the root
 * @returns {string[]} the files, relative to the root, sorted
 */
function mediaFiles(root, directory) {
    const files = [];
    for (const entry of readdirSync(join(root, directory), { withFileTypes: true })) {
        const path = `${directory}/${entry.name}`;
        if (entry.isDirectory()) {
            if (entry.name !== "node_modules") {
                files.push(...mediaFiles(root, path));
            }
        } else if (MEDIA.test(entry.name)) {
            files.push(path);
        }
    }
    return files.sort();
}
