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
 * A document's name wherever documents are listed, with where it is when the name alone does not tell it apart.
 *
 * @remarks
 * Names are unique per folder, not per project, so two "Harbor" tables can sit in different folders. Every list of
 * documents (the start view's queues and changes, the recent documents, the languages and modules places, onboarding)
 * shows the name, and beside it the folders it sits in when another document the person sees has the same name.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import type { TFunction } from "i18next";
import { createContext, useCallback, useContext, useMemo, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { getDocuments, getModules, keys } from "@/api/parison";
import type { DocumentSummary } from "@/api/types";
import { useResource } from "@/data/resource";
import { disambiguation, repeatedNames } from "@/editor/explorer/folderTree";
import { documentTitle, type NamedDocument } from "@/lib/moduleNames";

/** No repeated names, while the documents load. */
const NONE: ReadonlySet<string> = new Set();

/**
 * The repeated names of the project a part of the page lists documents of, for the {@link DocumentName}s inside it
 * that are given none; without a provider no name repeats.
 *
 * @example
 * ```tsx
 * <RepeatedNames.Provider value={useRepeatedNames(project.id)}>…</RepeatedNames.Provider>
 * ```
 */
export const RepeatedNames = createContext<ReadonlySet<string>>(NONE);

/**
 * Returns the repeated names of the closest {@link RepeatedNames} provider.
 *
 * @returns the repeated names
 */
export function useRepeated(): ReadonlySet<string> {
  return useContext(RepeatedNames);
}

/**
 * Returns the names that repeat among the documents of a project the person sees, read through the shell's cached
 * document list, so lists of that project's documents can say where each repeated one is.
 *
 * @param projectId - the project, or `null` for none
 * @returns the repeated names as {@link nameKey} keys; empty while they load
 */
export function useRepeatedNames(projectId: string | null): ReadonlySet<string> {
  const documents = useResource(projectId === null ? null : keys.documents(projectId), () => getDocuments(projectId ?? ""));
  return useMemo(() => (documents.data === undefined ? NONE : repeatedNames(documents.data)), [documents.data]);
}

/**
 * Returns where each document of a project the person sees is, for lists whose entries carry no location of their own,
 * read through the shell's cached document list.
 *
 * @param projectId - the project
 * @returns the locations by document id; empty while they load
 */
export function useDocumentLocations(projectId: string): ReadonlyMap<string, string> {
  const documents = useResource(keys.documents(projectId), () => getDocuments(projectId));
  return useMemo(() => new Map((documents.data ?? []).map((document) => [document.id, document.location ?? ""])), [documents.data]);
}

/**
 * Returns what turns a document into the name people read for it ({@link documentTitle}), in the interface language and
 * with the installed modules read through the shell's cache.
 *
 * @example
 * ```tsx
 * const titleOf = useDocumentTitles();
 * titleOf(document); // "Welt" for the world the server created
 * ```
 *
 * @returns the function, the same while the language and the modules stay
 */
export function useDocumentTitles(): (document: NamedDocument) => string {
  const { i18n } = useTranslation();
  const language = i18n.language;
  const modules = useResource(keys.modules, getModules).data;
  return useCallback((document: NamedDocument) => documentTitle(document, modules, language), [modules, language]);
}

/**
 * Returns what names a project's document that an answer carries only by id and stored name: the name people read for
 * it ({@link documentTitle}), its type read through the shell's cached document list.
 *
 * @example
 * ```tsx
 * const nameOf = useNamesById(project.id);
 * nameOf(problem.documentId, problem.documentName);
 * ```
 *
 * @param projectId - the project, or `null` for none
 * @returns the function, the same while the language, the documents and the modules stay; it gives the stored name back
 *   for a document it does not know
 */
export function useNamesById(projectId: string | null): (id: string, name: string) => string {
  const documents = useResource(projectId === null ? null : keys.documents(projectId), () => getDocuments(projectId ?? "")).data;
  const titleOf = useDocumentTitles();
  return useCallback(
    (id: string, name: string) => {
      const document = documents?.find((each) => each.id === id);
      return document === undefined ? name : titleOf({ module: document.module, type: document.type, name });
    },
    [documents, titleOf],
  );
}

/**
 * Names a document in one line of text, for an accessible name or a sentence: its name, and where it is in
 * parentheses when the name repeats.
 *
 * @example
 * ```ts
 * documentLabel(harbor, repeated, titleOf, t); // "Harbor (Chapters › 01 Harbor)"
 * ```
 *
 * @param document - the document, with its location
 * @param repeated - the repeated names from {@link useRepeatedNames}
 * @param titleOf - the names people read, from {@link useDocumentTitles}
 * @param t - the translate function
 * @returns the text
 */
export function documentLabel(document: NamedDocument & Pick<DocumentSummary, "location">, repeated: ReadonlySet<string>, titleOf: (document: NamedDocument) => string, t: TFunction): string {
  const place = disambiguation(document, repeated);
  return place === null ? titleOf(document) : `${titleOf(document)} (${place === "" ? t("folders.atTop") : place})`;
}

/**
 * A document's name, with where it is beside it in quiet caption text when the name repeats.
 *
 * @example
 * ```tsx
 * <DocumentName document={entry.document} repeated={repeated} className="font-medium" />
 * ```
 *
 * @param props - the document, the repeated names (by default those of the closest {@link RepeatedNames}), and classes
 *   for the name
 * @returns the name
 */
export function DocumentName({
  document,
  repeated,
  className,
}: {
  document: NamedDocument & Pick<DocumentSummary, "location">;
  repeated?: ReadonlySet<string>;
  className?: string;
}): ReactElement {
  const { t } = useTranslation();
  const titleOf = useDocumentTitles();
  const provided = useContext(RepeatedNames);
  const place = disambiguation(document, repeated ?? provided);
  return (
    <span className="inline-flex min-w-0 items-baseline gap-1.5">
      <span className={cn("min-w-0 shrink truncate", className)}>{titleOf(document)}</span>
      {place === null ? null : <span className="min-w-0 shrink-[2] truncate text-caption font-normal text-muted-foreground">{place === "" ? t("folders.atTop") : place}</span>}
    </span>
  );
}
