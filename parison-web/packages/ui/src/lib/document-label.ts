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
 * A document's name for a view's lists, with its place where the name repeats, in the interface language.
 *
 * @packageDocumentation
 */

import { useDocumentPlaces } from "@parison/module-sdk";
import { useCallback } from "react";

import { useUiT } from "./messages.ts";

/**
 * Returns a function that names a document the way the shell names it in its lists: its name alone while the name is
 * unique among the documents the person sees in the project, else its name with its place, such as
 * "Harbor (Chapters › 01 Harbor)" or "Harbor (at the top)".
 *
 * @remarks
 * Use it wherever a view lists or names other documents of the project: a list of what to do next, a reference to the
 * cast a character comes from. The place comes from the SDK's `useDocumentPlaces`, so it is display only and follows
 * every rename and move. It needs a module view (or the project's id) for the project's documents.
 *
 * @example
 * ```tsx
 * const label = useDocumentLabel();
 * return <span>{t("next.open", { document: label(document) })}</span>;
 * ```
 *
 * @param projectId - the project; by default the view's
 * @returns a function from a document's name and location to its label
 */
export function useDocumentLabel(projectId?: string): (document: { readonly name: string; readonly location?: string }) => string {
  const placeOf = useDocumentPlaces(projectId);
  const t = useUiT();
  return useCallback(
    (document) => {
      const place = placeOf(document);
      return place === null ? document.name : t("documentPlace", { name: document.name, place: place === "" ? t("documentAtTop") : place });
    },
    [placeOf, t],
  );
}
