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
 * The question before closing tabs whose documents have unsaved changes.
 *
 * @packageDocumentation
 */

import { Button, cn, Dialog, type FocusTarget } from "@parison/ui";
import { useEffect, useRef, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { TabMark } from "@/editor/tabs/EditorTabs";

/**
 * A document the question lists.
 */
export interface UnsavedDocument {
  /** The document id. */
  readonly id: string;
  /** The document's name. */
  readonly name: string;
  /** Whether its changes wait for the next save, or its last save failed; `null` once they reached the server. */
  readonly mark: TabMark;
  /** How many of its places wait for the person to decide a conflict; absent for none. */
  readonly conflicts?: number;
  /**
   * Whether it has anything unsaved besides its conflicts, in whichever of its stores: changes of the content or of
   * its parts that a save would send, a save under way, or a save that failed; absent counts as `true`.
   */
  readonly pending?: boolean;
}

/**
 * Asks once, before tabs close, what happens to the unsaved changes of their documents.
 *
 * @remarks
 * Lists every document with unsaved changes, each with its mark's dot and word. "Save and close" saves them now and
 * closes the tabs whose save went through; a document whose save fails stays open with its changes, and the question
 * stays, saying how many could not be saved. "Discard changes" drops the changes and closes; a document that still
 * holds changes afterwards, because they were already on their way to the server, stays open, and the question stays
 * and says so. "Close and decide later" is offered only when conflicts are all that is left. "Cancel", Escape or the
 * close button leave every tab open. While a save or a discard runs, the actions wait and the question cannot be
 * dismissed, so nothing closes halfway. Saving goes on by itself while the question is open: once every listed
 * document's changes have reached the server, nothing is left to ask, and the question answers itself with "Save and
 * close", closing the tabs as the person asked.
 *
 * @param props - the documents, whether the question is open, whether an answer is under way, how many saves just
 *   failed, how many documents a discard left changes in, the three answers, and where the focus goes when the
 *   question closes
 * @returns the dialog
 */
export function UnsavedCloseDialog({
  documents,
  open,
  busy,
  failed,
  undiscarded = 0,
  onSave,
  onDiscard,
  onCancel,
  returnFocus,
}: {
  readonly documents: readonly UnsavedDocument[];
  readonly open: boolean;
  readonly busy: boolean;
  readonly failed: number;
  readonly undiscarded?: number;
  readonly onSave: () => void;
  readonly onDiscard: () => void;
  readonly onCancel: () => void;
  readonly returnFocus: FocusTarget;
}): ReactElement {
  const { t } = useTranslation();
  const count = documents.length;
  const first = documents[0]?.name ?? "";
  // Conflicts cannot be saved before the person decides them: closing keeps them in this browser.
  const conflicts = documents.reduce((sum, document) => sum + (document.conflicts ?? 0), 0);
  // When nothing but conflicts is left, there is nothing to save: the question is about the conflicts.
  const onlyConflicts = count > 0 && documents.every((document) => (document.conflicts ?? 0) > 0 && document.pending === false);
  const saveRef = useRef<HTMLButtonElement>(null);
  const allSaved = open && !busy && failed === 0 && count > 0 && documents.every((document) => document.mark === null);
  useEffect(() => {
    if (allSaved) {
      onSave();
    }
  }, [allSaved, onSave]);
  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next && !busy) {
          onCancel();
        }
      }}
      title={
        onlyConflicts
          ? count === 1 ? t("editor.unsavedClose.conflictTitleOne", { name: first }) : t("editor.unsavedClose.conflictTitleMany", { count })
          : count === 1 ? t("editor.unsavedClose.titleOne", { name: first }) : t("editor.unsavedClose.titleMany", { count })
      }
      description={[
        onlyConflicts ? null : count === 1 ? t("editor.unsavedClose.descriptionOne") : t("editor.unsavedClose.descriptionMany"),
        conflicts > 0 ? t("editor.unsavedClose.conflicts", { count: conflicts }) : null,
      ].filter((part) => part !== null).join(" ")}
      size="md"
      returnFocus={returnFocus}
      initialFocus={saveRef}
      footer={
        <>
          <Button variant="tertiary" disabled={busy} onClick={onCancel}>
            {t("editor.unsavedClose.cancel")}
          </Button>
          <Button variant="destructive-inline" disabled={busy} onClick={onDiscard}>
            {onlyConflicts ? t("editor.unsavedClose.conflictDiscard") : t("editor.unsavedClose.discard")}
          </Button>
          <Button ref={saveRef} disabled={busy} onClick={onSave}>
            {busy ? t("editor.unsavedClose.saving") : onlyConflicts ? t("editor.unsavedClose.conflictKeep") : t("editor.unsavedClose.save")}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-3">
        {failed > 0 ? (
          <p role="alert" className="text-ui text-state-problem-text text-pretty">
            {failed === 1 ? t("editor.unsavedClose.stillUnsavedOne", { name: first }) : t("editor.unsavedClose.stillUnsavedMany", { count: failed })}
          </p>
        ) : null}
        {undiscarded > 0 ? (
          <p role="alert" className="text-ui text-state-problem-text text-pretty">
            {undiscarded === 1 ? t("editor.unsavedClose.undiscardedOne", { name: first }) : t("editor.unsavedClose.undiscardedMany", { count: undiscarded })}
          </p>
        ) : null}
        <ul aria-label={t("editor.unsavedClose.list")} className="flex flex-col">
          {documents.map((document) => (
            <li key={document.id} className="flex min-h-8 items-center gap-2 border-b border-border/60 py-1 last:border-b-0">
              <span
                aria-hidden
                className={cn("size-2 shrink-0 rounded-full forced-colors:bg-[CanvasText]", document.mark === "failed" ? "bg-state-problem" : "bg-state-progress")}
              />
              <span className="min-w-0 flex-1 truncate text-ui text-foreground">{document.name}</span>
              <span className={cn("shrink-0 text-caption", document.mark === "failed" ? "text-state-problem-text" : "text-text-secondary")}>
                {document.mark === "failed"
                  ? t("editor.tabFailed")
                  : (document.conflicts ?? 0) > 0 && document.pending === false
                    ? t("save.conflicts", { count: document.conflicts })
                    : t("save.unsavedTab")}
              </span>
            </li>
          ))}
        </ul>
      </div>
    </Dialog>
  );
}
