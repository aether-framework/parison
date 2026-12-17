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
 * The data behind the start page: the visit and the changes since the last one, and how the page opens a document
 * on a piece of work.
 *
 * @packageDocumentation
 */

import type { MessageRefValue } from "@parison/module-sdk";
import { useEffect, useState } from "react";

import { changesPath, getChangesSince, recordVisit, type ProjectChanges } from "@/api/visits";
import { invalidate, useResource } from "@/data/resource";
import { labelValues } from "@/editor/start/work";
import { moduleRuntime } from "@/modules/runtime/runtime";

/**
 * Reads what other people changed in a project since the person's previous visit.
 *
 * @remarks
 * The visit is recorded first, so the changes count from the end of the previous visit and not from the one before
 * it; the explorer records the same visit and reads the same resource, so both agree and the request is made once.
 * A failed visit still reads the changes, counted from the last visit the server knows.
 *
 * @param projectId - the project
 * @returns the changes, `undefined` while they load or when they could not be read, and whether reading them failed
 */
export function useVisitChanges(projectId: string): { readonly data: ProjectChanges | undefined; readonly failed: boolean } {
  const [visited, setVisited] = useState<string | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    recordVisit(projectId, controller.signal).then(
      () => setVisited(projectId),
      () => setVisited(projectId),
    );
    return () => controller.abort();
  }, [projectId]);
  const changes = useResource(visited === projectId ? changesPath(projectId) : null, () => getChangesSince(projectId));
  return { data: changes.data, failed: changes.status === "error" };
}

/**
 * Reads the changes of a project afresh, after reading them failed.
 *
 * @param projectId - the project
 */
export function retryVisitChanges(projectId: string): void {
  invalidate(changesPath(projectId));
}

/**
 * Opens a document of the project on screen, optionally on a piece of work, through the host the module views use.
 *
 * @remarks
 * The intent reaches the document's view through its `useViewIntent`, whether the document was open already or not.
 *
 * @param documentId - the document
 * @param intent - what to open it on, such as `{ queue: "empty-regions" }`, or `null` to open it plainly
 */
export function openOn(documentId: string, intent: Readonly<Record<string, string>> | null): void {
  moduleRuntime().bridge.openDocument(documentId, intent);
}

/**
 * Puts a module's words for a resume point into the interface language.
 *
 * @param module - the module whose strings hold the key
 * @param label - the key and its values
 * @param language - the interface language
 * @returns the text, or `null` while the module's strings are not registered or lack the key
 */
export function resumeText(
  module: string,
  label: { readonly key: string; readonly values?: Readonly<Record<string, MessageRefValue>> },
  language: string,
): string | null {
  if (label.key.length === 0) {
    return null;
  }
  const text = moduleRuntime().bridge.translate(module, label.key, label.values === undefined ? undefined : labelValues(label.values, language), language);
  return text === label.key ? null : text;
}
