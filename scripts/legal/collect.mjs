#!/usr/bin/env node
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
 * Collects the licenses and notices of everything Parison ships into one JSON bundle, and fails the build when a
 * component cannot be shipped with a known, allowed license and its text.
 *
 * @remarks
 * ```
 * node scripts/legal/collect.mjs --dependency-list parison-server/target/legal/java-runtime.txt \
 *     --output parison-server/target/classes/META-INF/parison/legal/notices.json --version 0.1.0
 * ```
 *
 * Inputs: the server's runtime class path as `maven-dependency-plugin:list` wrote it (with absolute file names), the
 * POMs and jars of the local Maven repository, the root `package-lock.json` with the installed `node_modules`, the
 * fonts and other third-party files listed in `build-config/legal/assets.json`, the parts the build adds to the
 * executable jar (`build-config/legal/packaged.json`), Parison's own `LICENSE` and `NOTICE`, its fixed notices in
 * `build-config/legal/parison.json`, and the reviewed policy in `build-config/legal/` (see `policy.mjs`).
 *
 * Options: `--root <dir>` the repository root (default: the working directory), `--dependency-list <file>`,
 * `--output <file>`, `--version <version>` Parison's version, `--policy <dir>` (default `build-config/legal`),
 * `--repository <dir>` the local Maven repository (default: derived from the artifact paths, else
 * `$MAVEN_REPO_LOCAL`, else `~/.m2/repository`), `--web-skip <true|false>`: with `true` (the build's
 * `parison.web.skip`) a missing `node_modules` leaves the browser half out and marks the bundle partial instead of
 * failing.
 *
 * The exit code is 0 when the bundle was written, 1 with one line per problem otherwise, each naming the component
 * and the policy file to edit. Equal license texts are stored once and grouped; notice files are kept verbatim and
 * grouped the same way. The output is deterministic: the same inputs give the same bytes.
 *
 * @packageDocumentation
 */

import { existsSync, mkdirSync, readdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parseDependencyList, readJarLegalFiles, readPomFacts, repositoryOf } from "./maven.mjs";
import { npmClosure, readInstalledPackage } from "./npm.mjs";
import { findUnlistedFiles } from "./assets.mjs";
import {
    decideLicense, findEntry, loadPolicy, mapDeclaredLicenses, undeclaredGplTexts, unusedEntries,
} from "./policy.mjs";
import { copyrightLines, normalizeText, textKey } from "./texts.mjs";

/** The version of the bundle's JSON shape; the server refuses another. */
export const FORMAT_VERSION = 1;

/** Group ids whose artifacts are Parison itself rather than third-party components. */
const OWN_GROUPS = new Set(["de.splatgames.parison"]);

/** The sections of Parison's fixed notices the server shows; each must be present in every language. */
const FIXED_SECTIONS = ["about", "scope", "thirdParty", "artwork", "security"];

/** The languages Parison's fixed notices are written in. */
const LANGUAGES = ["en", "de", "ja"];

/**
 * The options of one collection run.
 *
 * @typedef {object} CollectOptions
 * @property {string} root the repository root
 * @property {string} dependencyList the path of the `dependency:list` output
 * @property {string} policyDirectory the policy directory
 * @property {string} version Parison's version
 * @property {string | undefined} repository the local Maven repository, `undefined` to derive it
 * @property {boolean} webSkip whether a missing `node_modules` is allowed
 */

/**
 * Collects the bundle.
 *
 * @param {CollectOptions} options the options
 * @returns {{bundle: object | null, errors: string[]}} the bundle, or `null` with the problems that keep it from
 *     being written
 */
export function collect(options) {
    const errors = [];
    let policy;
    try {
        policy = loadPolicy(options.policyDirectory);
    } catch (error) {
        return { bundle: null, errors: [`policy: ${error.message}`] };
    }
    const builder = new BundleBuilder(policy);
    const partialReasons = [];

    const java = collectJava(options, policy, builder, errors);
    const npm = collectNpm(options, policy, builder, errors, partialReasons);
    collectAssets(options, policy, builder, errors);
    const parison = collectParison(options, builder, errors);

    errors.push(...unusedEntries(policy, (match) => npm.checked || !match.startsWith("npm:")));
    errors.push(...builder.duplicateIds());
    if (errors.length > 0) {
        return { bundle: null, errors };
    }
    const bundle = builder.build({
        parison,
        partialReasons,
        classpathArtifacts: java.artifacts,
        ownArtifacts: java.own,
    });
    return { bundle, errors: [] };
}

/**
 * Collects the Java components of the server's runtime class path.
 *
 * @param {CollectOptions} options the options
 * @param {import("./policy.mjs").Policy} policy the policy
 * @param {BundleBuilder} builder the bundle being built
 * @param {string[]} errors where problems are added
 * @returns {{artifacts: number, own: number}} how many artifacts the class path holds and how many are Parison's
 */
function collectJava(options, policy, builder, errors) {
    if (!existsSync(options.dependencyList)) {
        errors.push(`${options.dependencyList}: the dependency list is missing; it is written by the `
            + `maven-dependency-plugin "legal-runtime-list" execution of parison-server`);
        return { artifacts: 0, own: 0 };
    }
    let artifacts;
    try {
        artifacts = parseDependencyList(readFileSync(options.dependencyList, "utf8"));
    } catch (error) {
        errors.push(error.message);
        return { artifacts: 0, own: 0 };
    }
    if (artifacts.length === 0) {
        errors.push(`${options.dependencyList}: lists no artifacts`);
    }
    let own = 0;
    const packaged = JSON.parse(readFileSync(join(options.policyDirectory, "packaged.json"), "utf8")).components;
    for (const part of packaged) {
        if (!artifacts.some((artifact) => `${artifact.groupId}:${artifact.artifactId}` === part.partOf)) {
            errors.push(`packaged.json: ${part.group}:${part.name} is part of ${part.partOf}, which is not on the `
                + `class path; correct or remove it`);
        }
    }
    for (const artifact of artifacts) {
        if (OWN_GROUPS.has(artifact.groupId)) {
            own++;
            continue;
        }
        const key = `maven:${artifact.groupId}:${artifact.artifactId}`;
        const repository = options.repository ?? repositoryOf(artifact) ?? defaultRepository();
        let facts;
        try {
            facts = readPomFacts(repository, artifact.groupId, artifact.artifactId, artifact.version);
        } catch (error) {
            errors.push(error.message);
            continue;
        }
        const mapped = mapDeclaredLicenses(facts.licenses, policy, key);
        const decision = decideLicense(key, mapped.expression, mapped.errors, policy);
        if (decision.errors.length > 0) {
            errors.push(...decision.errors);
            continue;
        }
        const jar = artifact.file;
        if (jar === undefined || !existsSync(jar) || !statSync(jar).isFile()) {
            errors.push(`${key}: the artifact file "${jar ?? ""}" is missing; the dependency list must be written `
                + `with outputAbsoluteArtifactFilename`);
            continue;
        }
        let files;
        try {
            files = readJarLegalFiles(jar);
        } catch (error) {
            errors.push(error.message);
            continue;
        }
        const pomCopyright = [];
        if (facts.organization !== undefined || facts.developers.length > 0) {
            const holder = facts.organization ?? facts.developers.join(", ");
            pomCopyright.push(`Copyright ${facts.inceptionYear === undefined ? "" : `${facts.inceptionYear} `}`
                + holder);
        }
        const component = {
            key,
            ecosystem: "maven",
            kind: "library",
            group: artifact.groupId,
            name: artifact.artifactId,
            displayName: facts.name ?? artifact.artifactId,
            version: artifact.version,
            url: facts.url ?? null,
            decision,
            licenseFiles: files.licenses,
            noticeFiles: files.notices,
            fallbackCopyright: pomCopyright,
        };
        builder.addComponent(component, errors);
        for (const part of packaged.filter((entry) => entry.partOf === `${artifact.groupId}:${artifact.artifactId}`)) {
            builder.addComponent({
                ...component,
                key: `maven:${part.group}:${part.name}`,
                group: part.group,
                name: part.name,
                displayName: part.displayName,
            }, errors);
        }
    }
    return { artifacts: artifacts.length, own };
}

/**
 * Collects the npm packages the browser bundles.
 *
 * @param {CollectOptions} options the options
 * @param {import("./policy.mjs").Policy} policy the policy
 * @param {BundleBuilder} builder the bundle being built
 * @param {string[]} errors where problems are added
 * @param {string[]} partialReasons where the reason is added when the npm half is left out
 * @returns {{checked: boolean}} whether the npm half was collected
 */
function collectNpm(options, policy, builder, errors, partialReasons) {
    const lockPath = join(options.root, "package-lock.json");
    if (!existsSync(lockPath)) {
        errors.push(`${lockPath}: missing`);
        return { checked: false };
    }
    if (!existsSync(join(options.root, "node_modules"))) {
        if (options.webSkip) {
            partialReasons.push("npm packages left out: the web build was skipped and node_modules is not installed");
            return { checked: false };
        }
        errors.push(`${join(options.root, "node_modules")}: missing; run the web build (npm ci) first`);
        return { checked: false };
    }
    const lock = JSON.parse(readFileSync(lockPath, "utf8"));
    const bundledDev = JSON.parse(readFileSync(join(options.policyDirectory, "bundled-dev.json"), "utf8")).packages
        .map((entry) => entry.name);
    const closure = npmClosure(lock, bundledDev);
    errors.push(...closure.errors);
    const seen = new Set();
    for (const pkg of closure.packages) {
        const identity = `${pkg.name}@${pkg.version}`;
        if (seen.has(identity)) {
            continue;
        }
        seen.add(identity);
        const key = `npm:${pkg.name}`;
        const installed = readInstalledPackage(options.root, pkg);
        if (installed.installedVersion === undefined) {
            errors.push(`${key}: ${pkg.location} is not installed; node_modules does not match package-lock.json, `
                + `run npm ci`);
            continue;
        }
        if (installed.installedVersion !== pkg.version) {
            errors.push(`${key}: installed ${installed.installedVersion}, locked ${pkg.version}; node_modules is `
                + `older than package-lock.json, run npm ci`);
            continue;
        }
        const declared = pkg.license ?? installed.license ?? null;
        const decision = decideLicense(key, declared, declared === null
            ? [`${key}: declares no license; add an override with the license in overrides.json`]
            : [], policy);
        if (decision.errors.length > 0) {
            errors.push(...decision.errors);
            continue;
        }
        builder.addComponent({
            key,
            ecosystem: "npm",
            kind: "library",
            group: null,
            name: pkg.name,
            displayName: pkg.name,
            version: pkg.version,
            url: installed.homepage ?? null,
            decision,
            licenseFiles: installed.licenses,
            noticeFiles: installed.notices,
            fallbackCopyright: installed.author === undefined ? [] : [`Copyright ${installed.author}`],
        }, errors);
    }
    return { checked: true };
}

/**
 * Collects the fonts and other third-party assets listed in `assets.json`, and fails on an asset directory that is
 * not listed.
 *
 * @param {CollectOptions} options the options
 * @param {import("./policy.mjs").Policy} policy the policy
 * @param {BundleBuilder} builder the bundle being built
 * @param {string[]} errors where problems are added
 */
function collectAssets(options, policy, builder, errors) {
    const config = JSON.parse(readFileSync(join(options.policyDirectory, "assets.json"), "utf8"));
    const listed = new Set(config.assets.map((asset) => asset.directory));
    for (const rootDirectory of config.roots) {
        const absolute = join(options.root, rootDirectory);
        if (!existsSync(absolute)) {
            errors.push(`assets.json: the asset root ${rootDirectory} does not exist`);
            continue;
        }
        for (const entry of readdirSync(absolute, { withFileTypes: true })) {
            const directory = `${rootDirectory}/${entry.name}`;
            if (entry.isDirectory() && !listed.has(directory)) {
                errors.push(`assets.json: ${directory} is shipped but not listed; add it with its license`);
            }
        }
    }
    errors.push(...findUnlistedFiles(options.root, config));
    for (const asset of config.assets) {
        const key = `asset:${asset.id}`;
        const licensePath = join(options.root, asset.directory, asset.licenseFile);
        if (!existsSync(licensePath)) {
            errors.push(`${key}: the license file ${asset.directory}/${asset.licenseFile} is missing`);
            continue;
        }
        let licenseText = readFileSync(licensePath, "utf8");
        if (asset.licenseComment !== undefined) {
            licenseText = embeddedLicense(licenseText, asset.licenseComment);
            if (licenseText === null) {
                errors.push(`${key}: ${asset.directory}/${asset.licenseFile} has no comment block starting with `
                    + `"${asset.licenseComment.prefix}${asset.licenseComment.start}"`);
                continue;
            }
        }
        if (licenseText.trim() === "") {
            errors.push(`${key}: the license file ${asset.directory}/${asset.licenseFile} is empty`);
            continue;
        }
        const decision = decideLicense(key, asset.license, [], policy);
        if (decision.errors.length > 0) {
            errors.push(...decision.errors);
            continue;
        }
        builder.addComponent({
            key,
            ecosystem: "asset",
            kind: asset.kind,
            group: null,
            name: asset.id,
            displayName: asset.name,
            version: asset.version ?? null,
            url: asset.url ?? null,
            decision,
            licenseFiles: [{ file: asset.licenseFile, text: licenseText, primary: true }],
            noticeFiles: [],
            fallbackCopyright: [],
            copyright: asset.copyright,
        }, errors);
    }
}

/**
 * Cuts a license text out of the comment block at the top of a data file that carries its license inside.
 *
 * @param {string} text the file's content
 * @param {{prefix: string, start: string}} comment the comment prefix, for example `# `, and the first line of the
 *     license text after it
 * @returns {string | null} the license text from its first line to the end of the comment block, the prefix
 *     removed, or `null` if no comment line holds the first line
 */
export function embeddedLicense(text, comment) {
    const lines = text.replace(/\r\n?/g, "\n").split("\n");
    const marker = comment.prefix.trimEnd();
    const begin = lines.findIndex((line) => line === `${comment.prefix}${comment.start}`);
    if (begin < 0) {
        return null;
    }
    const license = [];
    for (const line of lines.slice(begin)) {
        if (line.startsWith(comment.prefix)) {
            license.push(line.slice(comment.prefix.length));
        } else if (line === marker) {
            license.push("");
        } else {
            break;
        }
    }
    return license.join("\n");
}

/**
 * Reads Parison's own license, notice and fixed notices.
 *
 * @param {CollectOptions} options the options
 * @param {BundleBuilder} builder the bundle being built
 * @param {string[]} errors where problems are added
 * @returns {object | null} the bundle's `parison` section, or `null` after an error
 */
function collectParison(options, builder, errors) {
    const licensePath = join(options.root, "LICENSE");
    const noticePath = join(options.root, "NOTICE");
    const fixedPath = join(options.policyDirectory, "parison.json");
    for (const path of [licensePath, noticePath, fixedPath]) {
        if (!existsSync(path)) {
            errors.push(`${path}: missing`);
        }
    }
    if (errors.some((error) => error.endsWith(": missing") && [licensePath, noticePath, fixedPath]
        .some((path) => error.startsWith(path)))) {
        return null;
    }
    const fixed = JSON.parse(readFileSync(fixedPath, "utf8"));
    for (const section of FIXED_SECTIONS) {
        if (fixed.texts?.[section] === undefined) {
            errors.push(`parison.json texts.${section}: missing; the server shows it`);
        }
    }
    for (const [section, value] of Object.entries(fixed.texts ?? {})) {
        checkLanguages(`parison.json texts.${section}`, value, errors);
    }
    fixed.trademarks.forEach((mark, index) => checkLanguages(`parison.json trademarks[${index}]`, mark, errors));
    const licenseKey = builder.addLicenseText(readFileSync(licensePath, "utf8"), "component", null, [fixed.license],
        null);
    return {
        name: fixed.name,
        publisher: fixed.publisher,
        version: options.version,
        license: fixed.license,
        licenseKey,
        copyright: fixed.copyright,
        notice: normalizeText(readFileSync(noticePath, "utf8")),
        securityContact: fixed.securityContact,
        texts: fixed.texts,
        trademarks: fixed.trademarks,
    };
}

/**
 * Checks that a fixed text is written in every language.
 *
 * @param {string} where the text's place, for messages
 * @param {Record<string, string>} value the text per language
 * @param {string[]} errors where problems are added
 */
function checkLanguages(where, value, errors) {
    for (const language of LANGUAGES) {
        if (typeof value?.[language] !== "string" || value[language].trim() === "") {
            errors.push(`${where}: the ${language} text is missing`);
        }
    }
}

/**
 * Returns the local Maven repository when the artifact paths do not tell.
 *
 * @returns {string} `$MAVEN_REPO_LOCAL`, else `~/.m2/repository`
 */
function defaultRepository() {
    return process.env.MAVEN_REPO_LOCAL ?? join(homedir(), ".m2", "repository");
}

/**
 * Builds the bundle: components, and license and notice texts stored once per distinct text.
 */
class BundleBuilder {
    /**
     * Creates an empty builder.
     *
     * @param {import("./policy.mjs").Policy} policy the policy, for canonical texts and copyright overrides
     */
    constructor(policy) {
        /** The policy. */
        this.policy = policy;
        /** The components added so far. */
        this.components = [];
        /** License texts by key. */
        this.licenses = new Map();
        /** Notice texts by key. */
        this.notices = new Map();
    }

    /**
     * Adds a license text, or the component's use of a text already added.
     *
     * @param {string} raw the text as read
     * @param {"component" | "canonical"} source where the text came from
     * @param {string | null} canonicalSource the URL of a canonical text, else `null`
     * @param {string[]} ids the SPDX ids the text is used under
     * @param {string | null} componentId the id of the component that ships it, `null` for Parison's own
     * @returns {string} the text's key
     */
    addLicenseText(raw, source, canonicalSource, ids, componentId) {
        const text = normalizeText(raw);
        const key = textKey("license", text);
        let entry = this.licenses.get(key);
        if (entry === undefined) {
            entry = { key, ids: new Set(), source, canonicalSource, text, components: new Set() };
            this.licenses.set(key, entry);
        }
        if (source === "canonical" && entry.source !== "canonical") {
            entry.canonicalSource ??= canonicalSource;
        }
        ids.forEach((id) => entry.ids.add(id));
        if (componentId !== null) {
            entry.components.add(componentId);
        }
        return key;
    }

    /**
     * Adds a component with its texts.
     *
     * @param {object} input the component's facts, license decision and legal files
     * @param {string[]} errors where problems are added
     */
    addComponent(input, errors) {
        const id = componentId(input.ecosystem, input.group, input.name);
        errors.push(...undeclaredGplTexts(input.key, input.decision.expression, input.licenseFiles, this.policy));
        const licenseTexts = [];
        for (const file of input.licenseFiles) {
            // Only the component's own license file is filed under its license ids; other files are the texts of
            // code it bundles, whose licenses are not known here.
            const key = this.addLicenseText(file.text, "component", null, file.primary ? input.decision.chosen : [],
                id);
            if (!licenseTexts.some((text) => text.key === key)) {
                licenseTexts.push({ key, file: file.file, source: "component", bundled: !file.primary });
            }
        }
        if (!input.licenseFiles.some((file) => file.primary)) {
            for (const spdx of input.decision.chosen) {
                const canonical = this.policy.texts.get(spdx);
                if (canonical === undefined) {
                    errors.push(`${input.key}: ships no license text and there is no canonical text for ${spdx}; add `
                        + `texts/${spdx}.txt and its source to texts/sources.json`);
                    return;
                }
                const key = this.addLicenseText(canonical, "canonical", this.policy.textSources.get(spdx), [spdx], id);
                licenseTexts.push({ key, file: null, source: "canonical", bundled: false });
            }
        }
        const noticeKeys = [];
        for (const file of input.noticeFiles) {
            const text = normalizeText(file.text);
            const key = textKey("notice", text);
            let entry = this.notices.get(key);
            if (entry === undefined) {
                entry = { key, text, components: new Set() };
                this.notices.set(key, entry);
            }
            entry.components.add(id);
            if (!noticeKeys.some((notice) => notice.key === key)) {
                noticeKeys.push({ key, file: file.file });
            }
        }
        const override = findEntry(this.policy.overrides, input.key);
        // An empty list given for an asset or in an override says nothing; the texts are read instead.
        const given = [input.copyright, override?.copyright].find((lines) => lines !== undefined && lines.length > 0);
        let copyright = given;
        if (copyright === undefined) {
            const fromTexts = [];
            for (const file of [...input.licenseFiles, ...input.noticeFiles]) {
                for (const line of copyrightLines(file.text)) {
                    if (!fromTexts.includes(line) && fromTexts.length < 8) {
                        fromTexts.push(line);
                    }
                }
            }
            copyright = fromTexts.length > 0 ? fromTexts : input.fallbackCopyright;
        }
        this.components.push({
            id,
            key: input.key,
            ecosystem: input.ecosystem,
            kind: input.kind,
            group: input.group,
            name: input.name,
            displayName: input.displayName,
            version: input.version,
            url: input.url,
            declaredLicense: input.decision.expression,
            licenses: input.decision.chosen,
            elected: input.decision.elected,
            electionReason: input.decision.electionReason,
            licenseTexts,
            notices: noticeKeys,
            copyright,
        });
    }

    /**
     * Gives components that share a name a version suffix, and reports ids that still collide.
     *
     * @returns {string[]} one error per colliding id
     */
    duplicateIds() {
        const byId = new Map();
        for (const component of this.components) {
            byId.set(component.id, [...(byId.get(component.id) ?? []), component]);
        }
        const errors = [];
        for (const [id, list] of byId) {
            if (list.length < 2) {
                continue;
            }
            for (const component of list) {
                const suffixed = `${id}-${component.version}`;
                this.renameComponent(component, suffixed);
            }
            const ids = list.map((component) => component.id);
            if (new Set(ids).size !== ids.length) {
                errors.push(`component id ${id} is not unique: ${list.map((component) => component.key).join(", ")}`);
            }
        }
        return errors;
    }

    /**
     * Renames a component in its texts' component lists.
     *
     * @param {object} component the component
     * @param {string} id the new id
     */
    renameComponent(component, id) {
        for (const entry of [...this.licenses.values(), ...this.notices.values()]) {
            if (entry.components.delete(component.id)) {
                entry.components.add(id);
            }
        }
        component.id = id;
    }

    /**
     * Builds the bundle with sorted, deterministic content.
     *
     * @param {{parison: object, partialReasons: string[], classpathArtifacts: number, ownArtifacts: number}} extra
     *     the bundle's remaining sections
     * @returns {object} the bundle
     */
    build(extra) {
        const ecosystemOrder = { maven: 0, npm: 1, asset: 2 };
        const components = [...this.components].sort((left, right) =>
            ecosystemOrder[left.ecosystem] - ecosystemOrder[right.ecosystem] || left.id.localeCompare(right.id));
        const licenses = [...this.licenses.values()]
            .map((entry) => ({
                key: entry.key,
                ids: [...entry.ids].sort(),
                source: entry.source,
                canonicalSource: entry.canonicalSource,
                components: [...entry.components].sort(),
                text: entry.text,
            }))
            .sort((left, right) => left.ids.join(",").localeCompare(right.ids.join(","))
                || right.components.length - left.components.length || left.key.localeCompare(right.key));
        const notices = [...this.notices.values()]
            .map((entry) => ({ key: entry.key, components: [...entry.components].sort(), text: entry.text }))
            .sort((left, right) => left.key.localeCompare(right.key));
        const count = (ecosystem) => components.filter((component) => component.ecosystem === ecosystem).length;
        return {
            formatVersion: FORMAT_VERSION,
            partial: extra.partialReasons.length > 0,
            partialReasons: extra.partialReasons,
            parison: extra.parison,
            counts: {
                components: components.length,
                maven: count("maven"),
                npm: count("npm"),
                assets: count("asset"),
                classpathArtifacts: extra.classpathArtifacts,
                ownArtifacts: extra.ownArtifacts,
                licenses: licenses.length,
                notices: notices.length,
                canonicalTexts: components.filter((component) =>
                    component.licenseTexts.some((text) => text.source === "canonical")).length,
            },
            components,
            licenses,
            notices,
        };
    }
}

/**
 * Builds a component id that is safe in a URL path segment.
 *
 * @param {string} ecosystem `maven`, `npm` or `asset`
 * @param {string | null} group the Maven group id, else `null`
 * @param {string} name the artifact, package or asset name
 * @returns {string} the id, for example `maven-org.springframework-spring-core` or `npm-radix-ui.react-slot`
 */
export function componentId(ecosystem, group, name) {
    const raw = group === null ? name : `${group}-${name}`;
    return `${ecosystem}-${raw.replace(/^@/, "").replace(/\//g, ".").replace(/[^A-Za-z0-9._-]/g, "_")}`;
}

/**
 * Parses the command line.
 *
 * @param {string[]} argv the arguments after the script name
 * @returns {CollectOptions & {output: string}} the options
 * @throws {Error} if an option is unknown or lacks its value, or a required option is missing
 */
export function parseArguments(argv) {
    const values = {};
    for (let index = 0; index < argv.length; index += 2) {
        const name = argv[index];
        const value = argv[index + 1];
        if (!name.startsWith("--") || value === undefined) {
            throw new Error(`usage: collect.mjs --dependency-list <file> --output <file> --version <version> `
                + `[--root <dir>] [--policy <dir>] [--repository <dir>] [--web-skip <true|false>]`);
        }
        values[name.slice(2)] = value;
    }
    const known = ["root", "dependency-list", "output", "version", "policy", "repository", "web-skip"];
    for (const name of Object.keys(values)) {
        if (!known.includes(name)) {
            throw new Error(`unknown option --${name}`);
        }
    }
    for (const name of ["dependency-list", "output", "version"]) {
        if (values[name] === undefined) {
            throw new Error(`the option --${name} is required`);
        }
    }
    const root = resolve(values.root ?? ".");
    return {
        root,
        dependencyList: resolve(root, values["dependency-list"]),
        output: resolve(root, values.output),
        version: values.version,
        policyDirectory: resolve(root, values.policy ?? "build-config/legal"),
        repository: values.repository === undefined ? undefined : resolve(values.repository),
        webSkip: values["web-skip"] === "true",
    };
}

/**
 * Runs the collector from the command line.
 *
 * @param {string[]} argv the arguments after the script name
 * @returns {number} the exit code
 */
export function main(argv) {
    let options;
    try {
        options = parseArguments(argv);
    } catch (error) {
        process.stderr.write(`${error.message}\n`);
        return 2;
    }
    const { bundle, errors } = collect(options);
    if (bundle === null) {
        process.stderr.write(`License collection failed (${errors.length} problem${errors.length === 1 ? "" : "s"}; `
            + `the policy lives in ${options.policyDirectory}):\n`);
        for (const error of errors) {
            process.stderr.write(`  - ${error}\n`);
        }
        return 1;
    }
    mkdirSync(dirname(options.output), { recursive: true });
    writeFileSync(options.output, `${JSON.stringify(bundle, null, 1)}\n`, "utf8");
    const counts = bundle.counts;
    process.stdout.write(`Licenses: ${counts.components} components (${counts.maven} Java, ${counts.npm} npm, `
        + `${counts.assets} assets) under ${counts.licenses} distinct license texts, ${counts.notices} notices`
        + `${bundle.partial ? `; partial: ${bundle.partialReasons.join("; ")}` : ""}\n`);
    return 0;
}

if (process.argv[1] !== undefined && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    process.exitCode = main(process.argv.slice(2));
}
