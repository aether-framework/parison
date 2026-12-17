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
 * Where the legal editor keeps unsaved texts in the browser, and how a saved draft gets into the loaded documents.
 *
 * @packageDocumentation
 */

import { LEGAL_DRAFT_STALE_TYPE } from "@parison/module-sdk/host";

import { ApiError } from "@/api/client";
import { legalKeys, type AdminDocument, type AdminVersion } from "@/api/legal";
import { invalidate, peekResource, setResource } from "@/data/resource";
import { changes, parseEditing, type Editing } from "@/routes/server/legal/draftEditing";
import { forgetText, keepText, keptNames, keptText, reminderName } from "@/session/keptText";

/**
 * The beginning of the names a document's unsaved texts are kept under.
 *
 * @param slug - the document's slug
 * @returns the prefix
 */
function prefixOf(slug: string): string {
  return `legal-draft/${encodeURIComponent(slug)}/`;
}

/**
 * The name a draft's unsaved text is kept under.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @returns the name
 */
function nameOf(slug: string, label: string): string {
  return prefixOf(slug) + encodeURIComponent(label);
}

/**
 * Tells whether an editing holds something that only this browser has: a typed text, or an open decision between two.
 *
 * @param editing - the editing
 * @returns `true` when losing it would lose text or a question
 */
export function unsaved(editing: Editing): boolean {
  return changes(editing).length > 0 || editing.conflicts.length > 0;
}

/**
 * Reads what is kept of a draft: its unsaved text, or what others changed in it and the person has not seen.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @returns the editing, or `null` when nothing is kept
 */
export function keptEditing(slug: string, label: string): Editing | null {
  const name = nameOf(slug, label);
  return parseEditing(keptText(name)) ?? parseEditing(keptText(reminderName(name)));
}

/**
 * Keeps the unsaved text of a draft, or what the person has not seen of it yet, and forgets it when there is neither.
 * Where the browser's storage is full, it is kept without the copies that only help to recognize a late answer.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 * @param editing - the editing
 * @returns `false` when a reload would lose unsaved text, because the browser did not take it
 */
export function keepEditing(slug: string, label: string, editing: Editing): boolean {
  const name = nameOf(slug, label);
  if (unsaved(editing)) {
    forgetText(reminderName(name));
    return keepText(name, JSON.stringify(editing)) || keepText(name, JSON.stringify({ ...editing, sent: [], past: [] }));
  }
  forgetText(name);
  if (editing.news.length > 0) {
    keepText(reminderName(name), JSON.stringify(editing));
  } else {
    forgetText(reminderName(name));
  }
  return true;
}

/**
 * Forgets what is kept of a draft.
 *
 * @param slug - the document's slug
 * @param label - the draft's label
 */
export function forgetEditing(slug: string, label: string): void {
  const name = nameOf(slug, label);
  forgetText(name);
  forgetText(reminderName(name));
}

/**
 * Lists the labels of a document that unsaved text is kept for.
 *
 * @param slug - the document's slug
 * @returns the labels
 */
export function keptLabels(slug: string): string[] {
  const prefix = prefixOf(slug);
  return keptNames(prefix).map((name) => decodeURIComponent(name.slice(prefix.length)));
}

/**
 * Tells whether the server refused because the drafts are not the ones the person saw.
 *
 * @param error - the failure
 * @returns `true` for that refusal
 */
export function isStale(error: unknown): error is ApiError {
  return error instanceof ApiError && error.status === 409 && error.type === LEGAL_DRAFT_STALE_TYPE;
}

/**
 * Reads the version as it is now from a refusal because somebody else saved or published it.
 *
 * @param error - the failure
 * @returns the version, or `null` for any other failure
 */
export function staleVersionOf(error: unknown): AdminVersion | null {
  if (!isStale(error)) {
    return null;
  }
  const current = (error.body as { current?: Partial<AdminVersion> } | undefined)?.current;
  return typeof current?.label === "string" && Array.isArray(current.texts) ? (current as AdminVersion) : null;
}

/**
 * Puts a version into the loaded documents at once, so nothing opens the text it replaced, and loads them again.
 *
 * @param slug - the document's slug
 * @param version - the version as the server answered it
 */
export function putVersion(slug: string, version: AdminVersion): void {
  const loaded = peekResource<AdminDocument[]>(legalKeys.adminDocuments).data;
  if (loaded !== undefined) {
    setResource<AdminDocument[]>(legalKeys.adminDocuments, loaded.map((document) => (document.slug === slug
      ? { ...document, versions: document.versions.map((one) => (one.label === version.label ? version : one)) }
      : document)));
  }
  invalidate(legalKeys.admin);
}
