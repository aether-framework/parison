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
 * What changed in Parison and its modules: the news for the signed-in person, the changelog, the switch for the page
 * of news, and the administrators' view of the server's modules.
 *
 * @packageDocumentation
 */

import { request } from "./client.ts";
import type {
  News,
  NewsOwner,
  ReleaseClip,
  ReleaseClipVariant,
  ReleaseOwner,
  ReleaseScreenshot,
  ReleaseScreenshotVariant,
  ServerModules,
  WhatsNewSetting,
} from "./types.ts";

/** The path every screenshot file is served under; a listed path elsewhere is not followed. */
const SCREENSHOTS = /^\/api\/v1\/releases\/[^/?#]+\/screenshots\/[^/?#]+(\?v=[0-9a-f]+)?$/;

/** The addresses a clip file or its poster may have; anything else listed is never followed. */
const CLIPS = /^\/api\/v1\/releases\/[^/?#]+\/clips\/[^/?#]+(\?v=[0-9a-f]+)?$/;

/**
 * Reads what the signed-in person should hear about now in a project.
 *
 * @param projectId - the project the person is in
 * @param signal - aborts the request
 * @returns the news; empty for anyone new, whose history starts now
 * @throws {@link ApiError} with status 404 if the project does not exist or the person cannot reach it
 */
export function getNews(projectId: string, signal?: AbortSignal): Promise<News> {
  return request("GET", `/api/v1/projects/${encodeURIComponent(projectId)}/news`, undefined, signal);
}

/**
 * Records that the signed-in person heard the news of owners in a project, on every device.
 *
 * @remarks
 * Call it once the page of news was shown, with `highlights` set, or once the changelog was shown for the project.
 * The server records each entry by itself, so news that concerns the person only in another project still waits
 * there; with `highlights`, only the highlights on the page's cards count as heard.
 *
 * @example
 * ```ts
 * const news = await getNews(projectId);
 * if (news.owners.length > 0) {
 *   await markReleasesSeen(projectId, news.owners, true);
 * }
 * ```
 *
 * @param projectId - the project the news was heard in
 * @param owners - the owners of the news, each with the version to record
 * @param highlights - whether only the page of news was shown
 * @returns nothing
 * @throws {@link ApiError} with status 404 for a project the person cannot reach, 422 for no owner, more than 100,
 *   or a version above the running one
 */
export function markReleasesSeen(projectId: string, owners: readonly Pick<NewsOwner, "owner" | "upTo">[], highlights: boolean): Promise<void> {
  return request("PUT", "/api/v1/me/releases/seen", {
    project: projectId,
    owners: owners.map((owner) => ({ owner: owner.owner, version: owner.upTo })),
    highlights,
  });
}

/**
 * Reads the changelog of Parison and every active module.
 *
 * @param projectId - a project the person is in, to mark in each entry whether it concerns them there; omitted for none
 * @param signal - aborts the request
 * @returns Parison first, then the modules by id, each with its releases newest first
 */
export function getChangelog(projectId?: string, signal?: AbortSignal): Promise<ReleaseOwner[]> {
  const query = projectId === undefined ? "" : `?project=${encodeURIComponent(projectId)}`;
  return request("GET", `/api/v1/releases${query}`, undefined, signal);
}

/**
 * Reads the changelog of Parison (`shell`) or of one module.
 *
 * @param owner - `shell` or a module id
 * @param projectId - a project the person is in, to mark what concerns them there; omitted for none
 * @param signal - aborts the request
 * @returns the owner's changelog
 */
export function getOwnerChangelog(owner: string, projectId?: string, signal?: AbortSignal): Promise<ReleaseOwner> {
  const query = projectId === undefined ? "" : `?project=${encodeURIComponent(projectId)}`;
  return request("GET", `/api/v1/releases/${encodeURIComponent(owner)}${query}`, undefined, signal);
}

/**
 * Reads the signed-in person's switch for the page of news.
 *
 * @param signal - aborts the request
 * @returns the switch, on unless the person turned it off
 */
export function getWhatsNewSetting(signal?: AbortSignal): Promise<WhatsNewSetting> {
  return request("GET", "/api/v1/me/whats-new", undefined, signal);
}

/**
 * Changes the signed-in person's switch for the page of news.
 *
 * @param showPage - whether the page of news opens
 * @returns the switch after the change
 */
export function setWhatsNewSetting(showPage: boolean): Promise<WhatsNewSetting> {
  return request("PUT", "/api/v1/me/whats-new", { showPage });
}

/**
 * Reads what is installed on the server and what changed; for administrators.
 *
 * @param signal - aborts the request
 * @returns the view
 * @throws {@link ApiError} with status 403 for anyone but an administrator
 */
export function getServerModules(signal?: AbortSignal): Promise<ServerModules> {
  return request("GET", "/api/v1/server/modules", undefined, signal);
}

/**
 * Marks an entry that needs action done, for the whole server; for administrators.
 *
 * @param owner - `shell` or a module id
 * @param version - the release version
 * @param entry - the entry id
 * @returns nothing
 * @throws {@link ApiError} with status 404 if the server runs no such entry that needs action
 */
export function markActionDone(owner: string, version: string, entry: string): Promise<void> {
  return request("PUT", `/api/v1/server/modules/actions/${encodeURIComponent(owner)}/${encodeURIComponent(version)}/`
    + encodeURIComponent(entry));
}

/**
 * Picks the variant of a screenshot to show a person.
 *
 * @remarks
 * The language comes first: the person's, trying the tag with its last subtags removed (`de-AT`, then `de`), else
 * the owner's own (a `null` language). Within that language the person's theme, else the light variant. A listed path
 * outside the screenshot endpoint is never followed.
 *
 * @example
 * ```ts
 * const variant = pickScreenshot(entry.screenshot, "de", "dark");
 * // null: show entry.illustration instead
 * ```
 *
 * @param screenshot - the screenshot, or `undefined` when the highlight has none
 * @param languageTag - the person's interface language, for example `de`
 * @param theme - the person's current theme
 * @returns the variant, or `null` when there is no screenshot to show
 */
export function pickScreenshot(
  screenshot: ReleaseScreenshot | undefined,
  languageTag: string,
  theme: "light" | "dark",
): ReleaseScreenshotVariant | null {
  if (screenshot === undefined) {
    return null;
  }
  return pickVariant(screenshot.variants.filter((variant) => SCREENSHOTS.test(variant.url)), languageTag, theme);
}

/**
 * Picks the variant of a clip to show a person, by the rule of {@link pickScreenshot}.
 *
 * @remarks
 * A variant whose video or poster lies outside the clip endpoint is never followed.
 *
 * @example
 * ```ts
 * const variant = pickClip(entry.clip, "ja", "light");
 * // null: show the frames, the screenshot or the illustration instead
 * ```
 *
 * @param clip - the clip, or `undefined` when the entry has none
 * @param languageTag - the person's interface language, for example `de`
 * @param theme - the person's current theme
 * @returns the variant, or `null` when there is no clip to show
 */
export function pickClip(clip: ReleaseClip | undefined, languageTag: string, theme: "light" | "dark"): ReleaseClipVariant | null {
  if (clip === undefined) {
    return null;
  }
  return pickVariant(clip.variants.filter((variant) => CLIPS.test(variant.url) && CLIPS.test(variant.poster)), languageTag, theme);
}

/**
 * Picks the variant of a picture in the person's language, else the owner's own, and in their theme, else the light
 * one.
 *
 * @param variants - the usable variants
 * @param languageTag - the person's interface language
 * @param theme - the person's current theme
 * @returns the variant, or `null` when none fits
 */
function pickVariant<V extends { readonly language: string | null; readonly theme: "light" | "dark" }>(
  variants: readonly V[],
  languageTag: string,
  theme: "light" | "dark",
): V | null {
  const languages = new Set(variants.map((variant) => variant.language?.toLowerCase() ?? null));
  let candidate = languageTag.toLowerCase();
  let language: string | null = null;
  while (candidate !== "") {
    if (languages.has(candidate)) {
      language = candidate;
      break;
    }
    const cut = candidate.lastIndexOf("-");
    candidate = cut < 0 ? "" : candidate.slice(0, cut);
  }
  const inLanguage = variants.filter((variant) => (variant.language?.toLowerCase() ?? null) === language);
  return inLanguage.find((variant) => variant.theme === theme) ?? inLanguage.find((variant) => variant.theme === "light")
    ?? null;
}
