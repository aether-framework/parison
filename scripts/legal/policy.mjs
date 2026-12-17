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
 * The reviewed license policy and the decision it makes for each component.
 *
 * @remarks
 * The policy lives in `build-config/legal/`:
 * - `allowed.json`: the SPDX ids a shipped component may be used under;
 * - `license-names.json`: free-text license names (as POMs write them) and license URLs mapped to SPDX expressions.
 *   A name mapped to `null` is ambiguous ("The BSD License"): only the license URL decides it;
 * - `elections.json`: for components offered under a choice of licenses, the one Parison uses, with the expression
 *   it was chosen from and the reason. A component whose offer differs from the recorded one fails, so a license
 *   change in a new version is reviewed again;
 * - `overrides.json`: corrections per component (a license the POM does not declare, copyright lines);
 * - `packaged.json`: parts the build adds to the executable jar that are on no dependency list, such as Spring Boot's
 *   loader, each with the class path library of the same release whose license, notice and version it has;
 * - `assets.json`: the third-party files Parison ships, and where its own files lie;
 * - `texts/`: the canonical SPDX license texts, used where a component ships no text of its own, and
 *   `texts/sources.json`, where each text came from.
 *
 * Every decision that cannot be made safely is an error naming the component and the file to edit; nothing is
 * guessed.
 *
 * @packageDocumentation
 */

import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { alternatives, alternativeText } from "./spdx.mjs";

/**
 * The loaded policy.
 *
 * @typedef {object} Policy
 * @property {string} directory the policy directory, for error messages
 * @property {Set<string>} allowed the allowed SPDX ids
 * @property {Map<string, string | null>} names normalized license names to SPDX expressions, `null` for ambiguous
 * @property {Map<string, string>} urls normalized license URLs to SPDX expressions
 * @property {Election[]} elections the recorded elections
 * @property {Override[]} overrides the recorded overrides
 * @property {Map<string, string>} texts SPDX id to canonical license text
 * @property {Map<string, string>} textSources SPDX id to the URL the canonical text was taken from
 */

/**
 * A recorded license election.
 *
 * @typedef {object} Election
 * @property {string} match a component key, or a prefix ending in `*`
 * @property {string} offered the expression the component offers
 * @property {string} elected the alternative Parison uses
 * @property {string} reason why this alternative
 * @property {boolean} used whether a component matched it in this run
 */

/**
 * A recorded override.
 *
 * @typedef {object} Override
 * @property {string} match a component key, or a prefix ending in `*`
 * @property {string} [license] the license expression to use instead of the declared one
 * @property {string[]} [copyright] copyright lines to use when the component's texts carry none
 * @property {string} reason why the override exists
 * @property {boolean} used whether a component matched it in this run
 */

/**
 * The license decision for one component.
 *
 * @typedef {object} LicenseDecision
 * @property {string | null} expression the SPDX expression the component is offered under, `null` if unknown
 * @property {string[]} chosen the SPDX ids Parison uses the component under
 * @property {string | null} elected the elected alternative when the component offers a choice, else `null`
 * @property {string | null} electionReason the recorded reason of the election, else `null`
 * @property {string[]} errors what keeps the component from shipping, empty when it may ship
 */

/** Ids whose licenses are copyleft and not allowed unless the author decides otherwise. */
const GPL_FAMILY = /^(A|L)?GPL-/i;

/** License URLs that name the GPL, AGPL or LGPL in a path segment of their own, such as `gnu.org/licenses/gpl-3.0`. */
const GPL_URL = /(^|[^a-z])[al]?gpl([^a-z]|v\d|$)|^gnu\.org\/(licenses|copyleft)(\/|$)/;

/**
 * Loads the policy from a directory.
 *
 * @param {string} directory the policy directory, normally `build-config/legal`
 * @returns {Policy} the policy
 * @throws {Error} if a policy file is missing or malformed
 */
export function loadPolicy(directory) {
    const read = (name) => JSON.parse(readFileSync(join(directory, name), "utf8"));
    const allowed = new Set(read("allowed.json").allowed);
    const names = read("license-names.json");
    const textSources = new Map(Object.entries(read("texts/sources.json").texts));
    const texts = new Map();
    for (const id of textSources.keys()) {
        const path = join(directory, "texts", `${id}.txt`);
        if (!existsSync(path)) {
            throw new Error(`${path}: listed in texts/sources.json but missing`);
        }
        const text = readFileSync(path, "utf8");
        if (text.trim() === "") {
            throw new Error(`${path}: is empty`);
        }
        texts.set(id, text);
    }
    return {
        directory,
        allowed,
        names: new Map(Object.entries(names.names).map(([name, id]) => [normalizeName(name), id])),
        urls: new Map(Object.entries(names.urls).map(([url, id]) => [normalizeUrl(url), id])),
        elections: read("elections.json").elections.map((entry) => ({ ...entry, used: false })),
        overrides: read("overrides.json").overrides.map((entry) => ({ ...entry, used: false })),
        texts,
        textSources,
    };
}

/**
 * Normalizes a license name for lookup: lower case, whitespace runs collapsed, trimmed.
 *
 * @param {string} name the name as written
 * @returns {string} the lookup key
 */
export function normalizeName(name) {
    return name.toLowerCase().replace(/\s+/g, " ").trim();
}

/**
 * Normalizes a license URL for lookup: no scheme, no `www.`, no trailing slash or `.txt`/`.html`/`.php`, lower case.
 *
 * @param {string} url the URL as written
 * @returns {string} the lookup key
 */
export function normalizeUrl(url) {
    return url.trim().toLowerCase()
        .replace(/^https?:\/\//, "")
        .replace(/^www\./, "")
        .replace(/\/+$/, "")
        .replace(/\.(txt|html|php)$/, "")
        .replace(/\/+$/, "");
}

/**
 * Finds the first entry of a list whose `match` fits the key, and marks it used.
 *
 * @template {{match: string, used: boolean}} T
 * @param {T[]} entries the entries
 * @param {string} key the component key
 * @returns {T | undefined} the entry, or `undefined`
 */
export function findEntry(entries, key) {
    const entry = entries.find((candidate) => candidate.match.endsWith("*")
        ? key.startsWith(candidate.match.slice(0, -1))
        : key === candidate.match);
    if (entry !== undefined) {
        entry.used = true;
    }
    return entry;
}

/**
 * Maps the licenses a POM declares to one SPDX expression.
 *
 * @param {{name?: string, url?: string}[]} declared the POM's `<license>` entries
 * @param {Policy} policy the policy
 * @param {string} key the component key, for messages
 * @returns {{expression: string | null, errors: string[]}} the expression (several licenses are a choice, joined
 *     with `OR`), or `null` with the reasons
 */
export function mapDeclaredLicenses(declared, policy, key) {
    const errors = [];
    const ids = [];
    for (const license of declared) {
        const byName = license.name === undefined ? undefined : policy.names.get(normalizeName(license.name));
        const byUrl = license.url === undefined ? undefined : policy.urls.get(normalizeUrl(license.url));
        const id = byName ?? byUrl;
        if (id === undefined || id === null) {
            const what = `name "${license.name ?? ""}" and URL "${license.url ?? ""}"`;
            errors.push(byName === null
                ? `${key}: the license ${what} is ambiguous; map the URL in license-names.json "urls" or add an `
                    + `override in overrides.json`
                : `${key}: the license ${what} is not mapped; add it to license-names.json`);
        } else if (!ids.includes(id)) {
            ids.push(id);
        }
        const otherwise = id === undefined || id === null || license.url === undefined
            ? undefined : contradiction(id, byUrl, license.url);
        if (otherwise !== undefined) {
            errors.push(`${key}: the license name "${license.name}" says ${id}, but its URL "${license.url}" says `
                + `${otherwise}; read the license and add an override in overrides.json`);
        }
    }
    if (errors.length > 0) {
        return { expression: null, errors };
    }
    if (ids.length === 0) {
        return {
            expression: null,
            errors: [`${key}: declares no license; add an override with the license in overrides.json`],
        };
    }
    return { expression: ids.length === 1 ? ids[0] : ids.map((id) => `(${id})`).join(" OR "), errors };
}

/**
 * Tells what a license URL says when it names another license than the one read from the name.
 *
 * @param {string} id the SPDX expression read from the name
 * @param {string | undefined} byUrl the SPDX expression the URL is mapped to, `undefined` if it is not mapped
 * @param {string} url the URL as written
 * @returns {string | undefined} the other license, or `undefined` when the URL agrees or names none
 */
function contradiction(id, byUrl, url) {
    if (byUrl !== undefined && byUrl !== null) {
        return byUrl === id ? undefined : byUrl;
    }
    // A GPL-family URL is recognized without a mapping, so a new spelling of one cannot pass as a permissive license.
    return GPL_URL.test(normalizeUrl(url)) && !namesGpl(id) ? "a GPL-family license" : undefined;
}

/**
 * Tells whether an SPDX expression names a license of the GPL family anywhere.
 *
 * @param {string} expression the expression
 * @returns {boolean} whether one of its licenses is the GPL, AGPL or LGPL
 */
function namesGpl(expression) {
    return expression.split(/[\s()]+/).some((token) => GPL_FAMILY.test(token));
}

/**
 * Finds a text of the GPL family among the legal files of a component that is not offered under such a license, as
 * when a jar declared MIT bundles GPL code.
 *
 * @remarks
 * Only the license itself counts: its preamble or an SPDX identifier that offers nothing else. Other licenses
 * mention the GPL as well; the EPL 2.0, for example, names it as a possible secondary license.
 *
 * @param {string} key the component key, for messages
 * @param {string} expression the expression the component is offered under
 * @param {{file: string, text: string}[]} files the component's license files
 * @param {Policy} policy the policy; an override that states the license says the files were reviewed
 * @returns {string[]} one error per file
 */
export function undeclaredGplTexts(key, expression, files, policy) {
    if (namesGpl(expression) || findEntry(policy.overrides, key)?.license !== undefined) {
        return [];
    }
    return files.filter((file) => isGplText(file.text))
        .map((file) => `${key}: declared as ${expression}, but its file ${file.file} holds a license of the GPL `
            + `family; read what it covers and add an override with the license in overrides.json`);
}

/**
 * Tells whether a text is a license of the GPL family, or places its code under one without a choice.
 *
 * @param {string} text the text
 * @returns {boolean} whether it is
 */
function isGplText(text) {
    const words = text.replace(/\s+/g, " ");
    if (/GNU (LESSER |AFFERO |LIBRARY )?GENERAL PUBLIC LICENSE,? Version \d.{0,200}Everyone is permitted to copy/i
        .test(words)) {
        return true;
    }
    return [...text.matchAll(/SPDX-License-Identifier:[ \t]*([^\r\n]+)/gi)].some((match) => {
        const expression = match[1].replace(/\*\/.*$/, "").trim();
        try {
            return alternatives(expression).every((alternative) => alternative.some((id) => GPL_FAMILY.test(id)));
        } catch {
            return namesGpl(expression);
        }
    });
}

/**
 * Decides under which license a component ships.
 *
 * @param {string} key the component key, for example `maven:ch.qos.logback:logback-core` or `npm:react`
 * @param {string | null} declaredExpression the expression from the component's metadata, `null` if none
 * @param {string[]} declaredErrors errors found while reading the declaration, reported unless an override applies
 * @param {Policy} policy the policy
 * @returns {LicenseDecision} the decision
 */
export function decideLicense(key, declaredExpression, declaredErrors, policy) {
    const override = findEntry(policy.overrides, key);
    const expression = override?.license ?? declaredExpression;
    if (expression === null || expression === undefined) {
        return { expression: null, chosen: [], elected: null, electionReason: null, errors: declaredErrors };
    }
    let offered;
    try {
        offered = alternatives(expression);
    } catch (error) {
        return {
            expression, chosen: [], elected: null, electionReason: null,
            errors: [`${key}: ${error.message}`],
        };
    }
    let chosen = offered[0];
    let elected = null;
    let electionReason = null;
    if (offered.length > 1) {
        const election = findEntry(policy.elections, key);
        if (election === undefined) {
            return {
                expression, chosen: [], elected: null, electionReason: null,
                errors: [`${key}: offered under a choice of licenses (${expression}) and no election is recorded; `
                    + `add one to elections.json`],
            };
        }
        if (!sameAlternatives(alternatives(election.offered), offered)) {
            return {
                expression, chosen: [], elected: null, electionReason: null,
                errors: [`${key}: offered as "${expression}", but the election in elections.json was made for `
                    + `"${election.offered}"; review the election`],
            };
        }
        const electedAlternatives = alternatives(election.elected);
        const match = electedAlternatives.length === 1
            ? offered.find((alternative) => alternativeText(alternative) === alternativeText(electedAlternatives[0]))
            : undefined;
        if (match === undefined) {
            return {
                expression, chosen: [], elected: null, electionReason: null,
                errors: [`${key}: the election "${election.elected}" is not one of the alternatives of "${expression}"`],
            };
        }
        chosen = match;
        elected = alternativeText(match);
        electionReason = election.reason;
    }
    const errors = [];
    for (const id of chosen) {
        if (policy.allowed.has(id)) {
            continue;
        }
        errors.push(GPL_FAMILY.test(id)
            ? `${key}: available only under ${id}, a GPL-family license with no electable alternative; the author `
                + `decides before it ships`
            : `${key}: the license ${id} is not allowed; the author decides before it is added to allowed.json`);
    }
    return { expression, chosen: errors.length > 0 ? [] : chosen, elected, electionReason, errors };
}

/**
 * Compares two alternative lists as sets.
 *
 * @param {string[][]} left one list
 * @param {string[][]} right the other list
 * @returns {boolean} whether both offer the same alternatives
 */
function sameAlternatives(left, right) {
    const text = (list) => list.map(alternativeText).sort().join(" | ");
    return text(left) === text(right);
}

/**
 * Lists the elections and overrides no component used, so the reviewed files stay free of stale entries.
 *
 * @param {Policy} policy the policy after a run
 * @param {(match: string) => boolean} relevant decides which entries were checkable in this run
 * @returns {string[]} one error per unused entry
 */
export function unusedEntries(policy, relevant) {
    const errors = [];
    for (const election of policy.elections.filter((entry) => !entry.used && relevant(entry.match))) {
        errors.push(`elections.json: "${election.match}" matches no shipped component offered under a choice; `
            + `remove it`);
    }
    for (const override of policy.overrides.filter((entry) => !entry.used && relevant(entry.match))) {
        errors.push(`overrides.json: "${override.match}" matches no shipped component; remove it`);
    }
    return errors;
}
