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
 * The explorer's dialog for a deletion that would take a document others are built on, such as an archetype that
 * characters inherit from.
 *
 * @remarks
 * It names every such document the person sees. When documents they do not see are built on it too, it says so in one
 * sentence and never how many there are.
 *
 * @packageDocumentation
 */

import { Button, Dialog } from "@parison/ui";
import { useRef, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import type { DocumentHolder, HeldDocument } from "@/api/entries";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";
import { DocumentList } from "@/editor/explorer/FileUses";

/** What each outcome is called in the texts, in the order the dialog shows them. */
const OUTCOMES = [
  ["LOCKED", "locked"],
  ["KEEPS", "keeps"],
  ["LOSES", "loses"],
] as const satisfies readonly (readonly [DocumentHolder["outcome"], string])[];

/** What {@link HeldDocumentsDialog} shows and does. */
export interface HeldDocumentsDialogProps {
  /** The documents the deletion was refused for, each with the documents built on it. */
  readonly held: readonly HeldDocument[];
  /** Whether the person agreed to an earlier list that has changed since. */
  readonly changed: boolean;
  /** Deletes after the documents named here took over what they were given; receives their ids. */
  readonly onConfirm: (users: readonly string[]) => void;
  /** Opens a document the dialog names; the dialog closes first. */
  readonly onOpen: (documentId: string) => void;
  /** Called when the dialog closes without deleting. */
  readonly onClose: () => void;
}

/**
 * Asks what becomes of the documents built on one that is about to be deleted.
 *
 * @remarks
 * The documents are grouped by what would happen to them: those that keep what they have, those that would point at
 * something missing, and those the person may not change. The last group and hidden documents leave only the way back,
 * since nobody but their editors can decide for them. The focus starts on keeping everything.
 *
 * @param props - the documents, and what confirming, opening and closing do
 * @returns the dialog
 */
export function HeldDocumentsDialog({ held, changed, onConfirm, onOpen, onClose }: HeldDocumentsDialogProps): ReactElement {
  const { t } = useTranslation();
  const titleOf = useDocumentTitles();
  const closeRef = useRef<HTMLButtonElement>(null);
  const holders = [...new Map(held.flatMap((document) => document.holders).map((holder) => [holder.document.id, holder])).values()];
  const refused = held.some((document) => document.others) || holders.some((holder) => holder.outcome === "LOCKED");
  const keeps = holders.some((holder) => holder.outcome === "KEEPS");
  const single = held.length === 1;
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={single && held[0] !== undefined ? t("folders.held.titleOne", { name: titleOf(held[0]) }) : t("folders.held.titleMany", { count: held.length })}
      description={t(refused ? "folders.held.refused" : changed ? "folders.held.changed" : "folders.held.text")}
      initialFocus={closeRef}
      onSubmit={refused ? undefined : () => onConfirm(holders.map((holder) => holder.document.id))}
      footer={
        <>
          <Button ref={closeRef} type="button" variant="tertiary" onClick={onClose}>
            {t("folders.held.cancel")}
          </Button>
          {refused ? null : (
            <Button type="submit" variant="destructive">
              {t(keeps ? "folders.held.confirmKeeps" : "folders.held.confirm")}
            </Button>
          )}
        </>
      }
    >
      <div className="flex flex-col gap-4">
        {held.map((document) => (
          <section key={document.id} aria-label={titleOf(document)} className="flex flex-col gap-3">
            {single ? null : <h3 className="font-medium">{titleOf(document)}</h3>}
            {OUTCOMES.map(([outcome, key]) => {
              const group = document.holders.filter((holder) => holder.outcome === outcome).map((holder) => holder.document);
              return group.length === 0 ? null : (
                <div key={outcome} className="flex flex-col gap-1">
                  <p className="text-ui">{t(`folders.held.${key}`, { count: group.length })}</p>
                  <DocumentList
                    documents={group}
                    label={t(`folders.held.${key}`, { count: group.length })}
                    onOpen={(user) => {
                      onClose();
                      onOpen(user.id);
                    }}
                  />
                </div>
              );
            })}
            {document.others ? <p className="text-ui">{t(document.holders.length === 0 ? "folders.held.hiddenOnly" : "folders.held.hiddenToo")}</p> : null}
          </section>
        ))}
        {refused ? null : <p className="text-ui text-muted-foreground">{t("folders.held.undo")}</p>}
      </div>
    </Dialog>
  );
}
