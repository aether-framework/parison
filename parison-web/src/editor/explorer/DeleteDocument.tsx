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
 * The dialog that confirms deleting a document from the project tree.
 *
 * @packageDocumentation
 */

import { ConfirmDialog, languageName, type ConfirmDialogRequest } from "@parison/ui";
import type { TFunction } from "i18next";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { DocumentSummary, ModuleInfo } from "@/api/types";
import { moduleTitle, typeTitle } from "@/editor/explorer/NewDocument";
import { documentTitle } from "@/lib/moduleNames";

/**
 * The properties of {@link DeleteDocument}.
 */
export interface DeleteDocumentProps {
  /** The document to delete, or `null` while the dialog is closed. */
  document: DocumentSummary | null;
  /**
   * The installed modules, if known, so the dialog can name the kind of document and its content area as the modules
   * declare them.
   *
   * @defaultValue unknown: the dialog then says only what is lost
   */
  modules?: ModuleInfo[] | undefined;
  /** Called when the user confirms. */
  onConfirm: (document: DocumentSummary) => void;
  /** Called when the dialog closes, confirmed or not. */
  onClose: () => void;
  /**
   * Called when the dialog hands the focus back; returns whether it placed the focus itself, so the dialog does not
   * move it to where it was opened from.
   */
  onReturnFocus: () => boolean;
}

/** How many characters of a document's name the confirming button shows before it cuts the name. */
const BUTTON_NAME_LENGTH = 28;

/**
 * Says what deleting a document loses, in one sentence, from the progress its module reports: the number of entries,
 * and the languages they are in when the module counts by language.
 *
 * @param document - the document
 * @param language - the interface language's BCP 47 tag
 * @param t - the translate function
 * @returns the sentence
 */
function consequenceOf(document: DocumentSummary, language: string, t: TFunction): string {
  const entries = document.progress.reduce((most, facet) => Math.max(most, facet.total), 0);
  if (entries === 0) {
    return t("editor.deleteLostAll");
  }
  const languages = document.progress.filter((facet) => facet.kind === "LANGUAGE").map((facet) => languageName(facet.id, language));
  if (languages.length === 0) {
    return t("editor.deleteLostItems", { count: entries });
  }
  return t("editor.deleteLostIn", { count: entries, languages: new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(languages) });
}

/**
 * Asks whether a document is to be deleted, and says what is lost with it.
 *
 * @remarks
 * A confirmation of the kit: the focus starts on Cancel, Escape and Cancel keep the document. The title names the
 * document; the description names its kind and content area as the module declares them and says that the notice
 * after deleting undoes it, as it does; the consequence line, in the problem color, counts what goes with it. The confirming button names what it
 * deletes. No file path or module id appears, because people do not know the document by them.
 *
 * @example
 * ```tsx
 * <DeleteDocument document={deleting} modules={modules} onConfirm={remove} onClose={() => setDeleting(null)} onReturnFocus={() => false} />
 * ```
 *
 * @param props - the document, the installed modules, and what confirming, closing and returning the focus do
 * @returns the dialog
 */
export function DeleteDocument({ document, modules, onConfirm, onClose, onReturnFocus }: DeleteDocumentProps): ReactElement {
  const { t, i18n } = useTranslation();
  let request: ConfirmDialogRequest | null = null;
  if (document !== null) {
    const module = modules?.find((candidate) => candidate.id === document.module);
    const type = typeTitle(
      module?.documents.find((candidate) => candidate.name === document.type),
      i18n.language,
    );
    const title = documentTitle(document, modules, i18n.language);
    const name = title.length > BUTTON_NAME_LENGTH ? `${title.slice(0, BUTTON_NAME_LENGTH - 1)}…` : title;
    request = {
      title: t("editor.deleteTitle", { name: title }),
      description:
        type === null || module === undefined
          ? t("editor.deleteKindOnly")
          : t("editor.deleteKind", { type, area: moduleTitle(module, document.module, i18n.language) }),
      consequence: consequenceOf(document, i18n.language, t),
      confirmLabel: t("editor.deleteAction", { name }),
      destructive: true,
    };
  }
  return (
    <ConfirmDialog
      request={request}
      onResolve={(confirmed) => {
        if (confirmed && document !== null) {
          onConfirm(document);
        }
        onClose();
      }}
      returnFocus={() => {
        // The caller places the focus itself (on the row that takes the deleted one's place) and says whether it did.
        if (onReturnFocus()) {
          const placed = window.document.activeElement;
          return placed instanceof HTMLElement && placed !== window.document.body ? placed : null;
        }
        return null;
      }}
    />
  );
}
