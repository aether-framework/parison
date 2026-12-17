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
 * The rules behind what changed, as the shell shows it: texts in the person's language or marked as the owner's own,
 * the order of the kinds, the entries grouped by kind, and where "Show me" leads.
 *
 * @packageDocumentation
 */

import { pickLocalized, type DocumentSummary, type LocalizedText, type Release, type ReleaseArea, type ReleaseEntry, type ReleaseKind, type ReleaseTarget } from "../api/types.ts";
import { compareVersions } from "../modules/runtime/loader.ts";

/** The owner of Parison's own releases. */
export const SHELL_OWNER = "shell";

/**
 * The address of a project's page of what's new.
 *
 * @param projectId - the project
 * @returns the path
 */
export function whatsNewPath(projectId: string): string {
  return `/projects/${projectId}/whats-new`;
}

/**
 * The address of the changelog.
 *
 * @param projectId - the project whose people's work marks what concerns the reader, or `undefined` for none
 * @param owner - `shell` or a module id to open the changelog at, or `undefined` for every owner
 * @returns the path
 */
export function changelogPath(projectId?: string, owner?: string): string {
  const base = owner === undefined ? "/whats-new" : `/whats-new/${encodeURIComponent(owner)}`;
  return projectId === undefined ? base : `${base}?project=${encodeURIComponent(projectId)}`;
}

/**
 * The project a changelog address was read for: the changelog of a project is one of the project's pages, so the frame
 * shows the project's explorer and path beside it, as on every other page of the project.
 *
 * @param pathname - the path of the address
 * @param search - the query of the address, with or without its `?`
 * @returns the project's id, or `undefined` when the address is no changelog or names no project
 */
export function changelogProjectOf(pathname: string, search: string): string | undefined {
  if (pathname !== "/whats-new" && !pathname.startsWith("/whats-new/")) {
    return undefined;
  }
  const projectId = new URLSearchParams(search).get("project");
  return projectId === null || projectId === "" ? undefined : projectId;
}

/** The language owners write their own texts in when they have no translation; the server names no other. */
const OWN_LANGUAGE = "en";

/**
 * A text as the page shows it, with the language to mark when it is not the page's.
 */
export interface ShownText {
  /** The text. */
  readonly text: string;
  /** `en` when the text is the owner's own because no translation fits the page's language; otherwise absent. */
  readonly lang: string | undefined;
}

/**
 * Picks the text for the page's language and tells whether it is untranslated.
 *
 * @remarks
 * A text without a translation for the person's language is the owner's own, usually English; it is marked with
 * `lang="en"` so a screen reader pronounces it right. On an English page nothing is marked.
 *
 * @example
 * ```ts
 * shownText({ text: "Bulk review", translations: {} }, "de"); // { text: "Bulk review", lang: "en" }
 * shownText({ text: "Bulk review", translations: { de: "Sammelprüfung" } }, "de"); // { text: "Sammelprüfung", lang: undefined }
 * ```
 *
 * @param text - the text with its translations
 * @param language - the page's language, a BCP 47 tag
 * @returns the text and the language to mark
 */
export function shownText(text: LocalizedText, language: string): ShownText {
  const tags = new Set(Object.keys(text.translations).map((tag) => tag.toLowerCase()));
  let candidate = language.toLowerCase();
  let translated = false;
  while (candidate !== "" && !translated) {
    translated = tags.has(candidate);
    const cut = candidate.lastIndexOf("-");
    candidate = cut < 0 ? "" : candidate.slice(0, cut);
  }
  const english = language.toLowerCase() === OWN_LANGUAGE || language.toLowerCase().startsWith(`${OWN_LANGUAGE}-`);
  return { text: pickLocalized(text, language), lang: translated || english ? undefined : OWN_LANGUAGE };
}

/**
 * Returns what stands between two sentences in a language: a space, or nothing where sentences run on without one, as
 * in Japanese and Chinese.
 *
 * @param language - the page's language, a BCP 47 tag
 * @returns the gap
 */
export function sentenceGap(language: string): string {
  const lowered = language.toLowerCase();
  return lowered.startsWith("ja") || lowered.startsWith("zh") ? "" : " ";
}

/**
 * A version as people read it: without the snapshot marker of a build in development, which only Server, Modules
 * shows.
 *
 * @param version - the version as the server runs it
 * @returns the version without `-SNAPSHOT`
 */
export function releasedVersion(version: string): string {
  return version.replace(/-SNAPSHOT$/u, "");
}

/**
 * The kinds of change in the order the changelog lists them: what someone must do and what keeps the server safe
 * first, then what is new, better, different and fixed.
 */
export const KIND_ORDER: readonly ReleaseKind[] = ["ACTION_NEEDED", "SECURITY", "NEW", "IMPROVED", "CHANGED", "FIXED"];

/**
 * Who reads the changelog, for what it counts as theirs beyond what the server says.
 */
export interface ChangelogReader {
  /** Whether the person administers the server. */
  readonly administrator: boolean;
  /** Whether the person manages the project the changelog was read for (its administrator or owner). */
  readonly manages: boolean;
}

/**
 * The entries of one kind in a release.
 */
export interface KindGroup {
  /** The kind. */
  readonly kind: ReleaseKind;
  /** Its entries, highlights first, in the owner's order. */
  readonly entries: readonly ReleaseEntry[];
}

/**
 * Groups a release's highlights and entries by kind, in {@link KIND_ORDER}, and splits off those that do not concern
 * the person.
 *
 * @remarks
 * An entry concerns the person unless the server said it does not (`concernsYou: false`); a changelog read without a
 * project says nothing, and with `split` off everything is the person's. The server never counts entries for
 * administrators as anyone's work in a project, so the reader adds them: an administrator's own entries are theirs,
 * and what needs action or keeps the server safe is never folded away from whoever runs the server or manages the
 * project. Everyone else finds those under the rest, where they are not theirs to act on.
 *
 * @param release - the release
 * @param split - whether to keep what does not concern the person apart
 * @param reader - whether the person administers the server and whether they manage the project
 * @returns the groups that concern the person and the groups of everything else; kinds without entries are left out
 */
export function groupByKind(
  release: Pick<Release, "highlights" | "entries">,
  split = true,
  reader: ChangelogReader = { administrator: false, manages: false },
): { readonly yours: readonly KindGroup[]; readonly also: readonly KindGroup[] } {
  const theirs = (entry: ReleaseEntry): boolean =>
    !split
    || entry.concernsYou !== false
    || (entry.audience.administrators && reader.administrator)
    || ((entry.kind === "ACTION_NEEDED" || entry.kind === "SECURITY") && (reader.administrator || reader.manages));
  const all = [...release.highlights, ...release.entries].map((entry) => ({ ...entry, concernsYou: theirs(entry) }));
  const groups = (entries: readonly ReleaseEntry[]): KindGroup[] =>
    KIND_ORDER.map((kind) => ({ kind, entries: entries.filter((entry) => entry.kind === kind) })).filter((group) => group.entries.length > 0);
  return {
    yours: groups(all.filter((entry) => entry.concernsYou !== false)),
    also: groups(all.filter((entry) => entry.concernsYou === false)),
  };
}

/**
 * A group of the smaller changes of a release: one area of the owner's work, or one kind where no change names an
 * area.
 */
export interface GridGroup {
  /** A stable key for the group. */
  readonly key: string;
  /** The area, or `null` when the group is a kind or holds the changes without an area. */
  readonly area: ReleaseArea | null;
  /** The kind, when the release's smaller changes name no area at all. */
  readonly kind: ReleaseKind | null;
  /** The changes, in the owner's order. */
  readonly entries: readonly ReleaseEntry[];
}

/**
 * A release told as a story: what someone must act on, the sections with their pictures, the grid of smaller
 * changes, the compact lists, and what concerns others.
 */
export interface ReleaseStory {
  /** What needs action and what keeps the server safe, when it concerns the reader: shown right after the lead. */
  readonly urgent: readonly ReleaseEntry[];
  /** The highlights, then the features, that concern the reader, in the owner's order. */
  readonly sections: readonly ReleaseEntry[];
  /** The smaller changes with a title, by area, or by kind where none names an area. */
  readonly grid: readonly GridGroup[];
  /** The smaller changes without a title, by kind, such as the fixes. */
  readonly lists: readonly KindGroup[];
  /** Everything that does not concern the reader, by kind. */
  readonly also: readonly KindGroup[];
}

/**
 * Splits a release into the parts of its story, by the same rule of whom an entry concerns as {@link groupByKind}.
 *
 * @remarks
 * The urgent kinds (action needed, security) always come first, whatever their tier, since a step someone must take
 * never waits below the pictures. The grid groups titled entries by the owner's areas in the owner's order, the
 * entries without an area last; when no titled entry names an area, it groups them by kind instead.
 *
 * @example
 * ```ts
 * const story = storyOf(release, owner.areas, inProject, reader);
 * const hero = story.sections[0]; // shown at the full width of the page
 * ```
 *
 * @param release - the release
 * @param areas - the owner's areas
 * @param split - whether to keep what does not concern the person apart
 * @param reader - whether the person administers the server and whether they manage the project
 * @returns the story
 */
export function storyOf(
  release: Pick<Release, "highlights" | "entries">,
  areas: readonly ReleaseArea[],
  split = true,
  reader: ChangelogReader = { administrator: false, manages: false },
): ReleaseStory {
  const { yours, also } = groupByKind(release, split, reader);
  const mine = new Set(yours.flatMap((group) => group.entries.map((entry) => entry.id)));
  const ordered = [...release.highlights, ...release.entries].filter((entry) => mine.has(entry.id));
  const urgent = ordered.filter((entry) => entry.kind === "ACTION_NEEDED" || entry.kind === "SECURITY");
  const calm = ordered.filter((entry) => entry.kind !== "ACTION_NEEDED" && entry.kind !== "SECURITY");
  const sections = [...calm.filter((entry) => entry.tier === "HIGHLIGHT"), ...calm.filter((entry) => entry.tier === "FEATURE")];
  const titled = calm.filter((entry) => entry.tier === "ENTRY" && entry.title !== undefined);
  const untitled = calm.filter((entry) => entry.tier === "ENTRY" && entry.title === undefined);
  const known = new Map(areas.map((area) => [area.id, area]));
  let grid: GridGroup[];
  if (titled.some((entry) => entry.area !== undefined && known.has(entry.area))) {
    grid = areas
      .map((area) => ({ key: `area:${area.id}`, area, kind: null, entries: titled.filter((entry) => entry.area === area.id) }))
      .filter((group) => group.entries.length > 0);
    const loose = titled.filter((entry) => entry.area === undefined || !known.has(entry.area));
    if (loose.length > 0) {
      grid.push({ key: "area:", area: null, kind: null, entries: loose });
    }
  } else {
    grid = KIND_ORDER.map((kind) => ({ key: `kind:${kind}`, area: null, kind, entries: titled.filter((entry) => entry.kind === kind) }))
      .filter((group) => group.entries.length > 0);
  }
  const lists = KIND_ORDER.map((kind) => ({ kind, entries: untitled.filter((entry) => entry.kind === kind) }))
    .filter((group) => group.entries.length > 0);
  return { urgent, sections, grid, lists, also };
}

/**
 * The versions of an owner in which nothing concerns the person, so the changelog says so once for all of them rather
 * than under every version.
 *
 * @param releases - the owner's releases, newest first
 * @param reader - whether the person administers the server and whether they manage the project
 * @returns the versions, in the order given
 */
export function versionsWithNothingForYou(releases: readonly Release[], reader: ChangelogReader): readonly string[] {
  return releases.filter((release) => groupByKind(release, true, reader).yours.length === 0).map((release) => release.version);
}

/**
 * Tells whether a release is newer than what the person had heard of its owner when they opened the page.
 *
 * @param version - the release's version
 * @param heard - the version the person had heard up to, or `undefined` when they had heard all of it
 * @returns `true` when the release came after it; never for a version that cannot be compared
 */
export function newSinceVisit(version: string, heard: string | undefined): boolean {
  return heard !== undefined && compareVersions(version, heard) > 0;
}

/** The paths of Parison's own places that "Show me" may lead to, below a project or alone. */
const PARISON_PLACES: Readonly<Record<string, { readonly path: string; readonly project: boolean; readonly administrator: boolean }>> = {
  "project-start": { path: "", project: true, administrator: false },
  "project-modules": { path: "/modules", project: true, administrator: false },
  "project-members": { path: "/members", project: true, administrator: false },
  "project-languages": { path: "/languages", project: true, administrator: false },
  "project-export": { path: "/export", project: true, administrator: false },
  "project-settings": { path: "/settings", project: true, administrator: false },
  "how-i-work": { path: "/how-i-work", project: true, administrator: false },
  account: { path: "/account", project: false, administrator: false },
  organizations: { path: "/organizations", project: false, administrator: false },
  "server-modules": { path: "/server/modules", project: false, administrator: true },
  "server-people": { path: "/server/people", project: false, administrator: true },
  "server-sign-in": { path: "/server/sign-in", project: false, administrator: true },
  "server-security-log": { path: "/server/security-log", project: false, administrator: true },
  "server-settings": { path: "/server/settings", project: false, administrator: true },
};

/**
 * What decides where "Show me" can lead for one person.
 */
export interface TargetContext {
  /** The project the person is in, or `null` outside one. */
  readonly projectId: string | null;
  /** Whether the person administers the server. */
  readonly administrator: boolean;
  /** The places modules add that the person can open in the project, as `module/place`. */
  readonly modulePlaces: ReadonlySet<string>;
  /** The project's documents, once known. */
  readonly documents: readonly DocumentSummary[] | undefined;
}

/**
 * Finds where "Show me" of an entry leads.
 *
 * @remarks
 * Parison's places lead to their page, whoever's entry names them; those of a project need a project and those of
 * the server an administrator. A module's place leads to its page in the project when the module's interface declares
 * it for the person's role. A document type leads to the document of that type changed last in the project. Anything
 * else leads nowhere, and the card offers no "Show me": a place the person cannot open is never offered.
 *
 * @example
 * ```ts
 * showMePath("shell", { kind: "parisonPlace", name: "project-members" }, context); // "/projects/p1/members"
 * showMePath("acme.tilemap", { kind: "parisonPlace", name: "project-languages" }, context); // "/projects/p1/languages"
 * showMePath("acme.tilemap", { kind: "place", name: "palettes" }, context); // "/projects/p1/places/acme.tilemap/palettes"
 * ```
 *
 * @param owner - `shell` or the module id
 * @param target - where the entry says it opens, or `undefined`
 * @param context - the project, the person and what the project holds
 * @returns the path, or `null` for nowhere
 */
export function showMePath(owner: string, target: ReleaseTarget | undefined, context: TargetContext): string | null {
  if (target === undefined) {
    return null;
  }
  const project = context.projectId === null ? null : `/projects/${encodeURIComponent(context.projectId)}`;
  if (target.kind === "parisonPlace") {
    const place = Object.hasOwn(PARISON_PLACES, target.name) ? PARISON_PLACES[target.name] : undefined;
    if (place === undefined || (place.administrator && !context.administrator)) {
      return null;
    }
    if (place.project) {
      return project === null ? null : project + place.path;
    }
    return place.path;
  }
  if (owner === SHELL_OWNER || project === null) {
    return null;
  }
  if (target.kind === "place") {
    return context.modulePlaces.has(`${owner}/${target.name}`) ? `${project}/places/${owner}/${target.name}` : null;
  }
  const latest = (context.documents ?? [])
    .filter((document) => document.module === owner && document.type === target.name)
    .sort((one, other) => other.updatedAt.localeCompare(one.updatedAt))[0];
  return latest === undefined ? null : `${project}/documents/${encodeURIComponent(latest.id)}`;
}
