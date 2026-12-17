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
 * The explorer's dialogs about where files are used: the list of documents that use a file, the refusal of a deletion
 * of files that documents use, and the warning after a replacement changed the size of an image documents show.
 *
 * @remarks
 * Every list names only documents the person sees. When documents they do not see use a file, the dialogs say so in one
 * sentence and never how many there are.
 *
 * @packageDocumentation
 */

import { Button, Dialog, ErrorMessage } from "@parison/ui";
import { FileText } from "lucide-react";
import { useEffect, useRef, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { getFileUses, revisionPreview, type FileInUse, type FileUses, type ProjectFile, type ReferencingDocument, type SizeChange } from "@/api/files";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";

/**
 * Lists documents as buttons that open them.
 *
 * @param props - the documents, the list's name for assistive technology, and what opening one does
 * @returns the list
 */
export function DocumentList({ documents, label, onOpen }: { readonly documents: readonly ReferencingDocument[]; readonly label: string; readonly onOpen: (document: ReferencingDocument) => void }): ReactElement {
  const { t } = useTranslation();
  const titleOf = useDocumentTitles();
  return (
    <ul className="flex max-h-64 flex-col gap-0.5 overflow-y-auto" aria-label={label}>
      {documents.map((document) => (
        <li key={document.id}>
          <button
            type="button"
            className="flex min-h-9 w-full items-start gap-2 rounded-[8px] px-2 py-1.5 text-left text-ui outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
            onClick={() => onOpen(document)}
          >
            <FileText aria-hidden="true" className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
            <span className="flex min-w-0 flex-col">
              <span className="truncate font-medium">{titleOf(document)}</span>
              <span className="truncate text-caption text-muted-foreground">{document.location === "" ? t("folders.uses.top") : document.location}</span>
            </span>
          </button>
        </li>
      ))}
    </ul>
  );
}

/** What {@link FileUsesDialog} shows and does. */
export interface FileUsesDialogProps {
  /** The project. */
  readonly projectId: string;
  /** The file. */
  readonly file: ProjectFile;
  /** Opens a document the list names; the dialog closes first. */
  readonly onOpen: (documentId: string) => void;
  /** Called when the dialog closes. */
  readonly onClose: () => void;
}

/**
 * Shows where a file is used: the documents the person sees, each opening on a click.
 *
 * @remarks
 * The list loads when the dialog opens. When only documents the person does not see use the file, it says that the
 * file is in use by documents they cannot see; when none does, that no document uses it, so it can go.
 *
 * @param props - the file, and what opening a document and closing do
 * @returns the dialog
 */
export function FileUsesDialog({ projectId, file, onOpen, onClose }: FileUsesDialogProps): ReactElement {
  const { t } = useTranslation();
  const [uses, setUses] = useState<FileUses | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const closeRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    const controller = new AbortController();
    getFileUses(projectId, file.id, controller.signal).then(setUses, (reason: unknown) => {
      if (!controller.signal.aborted) {
        setFailure(reason);
      }
    });
    return () => controller.abort();
  }, [projectId, file.id]);

  const description =
    uses === null
      ? failure === null
        ? t("folders.uses.loading")
        : ""
      : !uses.inUse
        ? t("folders.uses.none")
        : uses.documents.length === 0
          ? t(uses.inTrash ? "folders.uses.trashOnly" : "folders.uses.hiddenOnly")
          : t("folders.uses.some", { count: uses.documents.length });
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={t("folders.uses.title", { name: file.name })}
      description={description}
      initialFocus={closeRef}
      footer={
        <Button ref={closeRef} type="button" variant="tertiary" onClick={onClose}>
          {t("folders.uses.close")}
        </Button>
      }
    >
      {failure !== null ? <ErrorMessage error={failure} /> : null}
      {uses !== null && uses.documents.length > 0 ? (
        <DocumentList
          documents={uses.documents}
          label={t("folders.uses.listLabel", { name: file.name })}
          onOpen={(document) => {
            onClose();
            onOpen(document.id);
          }}
        />
      ) : null}
    </Dialog>
  );
}

/** What {@link FileInUseDialog} shows and does. */
export interface FileInUseDialogProps {
  /** The files the deletion was refused for, each with the documents the person sees that use it. */
  readonly files: readonly FileInUse[];
  /** Whether the person may delete anyway: an owner or administrator of the project. */
  readonly canForce: boolean;
  /** Deletes anyway. */
  readonly onForce: () => void;
  /** Opens a document the list names; the dialog closes first. */
  readonly onOpen: (documentId: string) => void;
  /** Called when the dialog closes without deleting. */
  readonly onClose: () => void;
}

/**
 * Explains why files were not deleted: documents use them.
 *
 * @remarks
 * Each file is named with the documents the person sees that use it, which open on a click, so the person can take the
 * file out of them first. A file only hidden documents use gets the sentence that documents they cannot see use it.
 * Owners and administrators also get "Delete anyway", with the consequence said beforehand: those documents then show
 * the file as not available. Everyone else is told to ask an owner or administrator. Closing keeps everything.
 *
 * @param props - the files, whether forcing is allowed, and what forcing, opening and closing do
 * @returns the dialog
 */
export function FileInUseDialog({ files, canForce, onForce, onOpen, onClose }: FileInUseDialogProps): ReactElement {
  const { t } = useTranslation();
  const closeRef = useRef<HTMLButtonElement>(null);
  const single = files.length === 1;
  // When only documents the person cannot see use the files and they cannot delete anyway, one sentence says all:
  // asking them to take the files out of documents they cannot reach would contradict the next sentence.
  const hiddenOnly = !canForce && files.every((file) => file.documents.length === 0 && !file.inTrash);
  const title = single ? t("folders.inUse.titleOne", { name: files[0]?.name ?? "" }) : t("folders.inUse.titleMany", { count: files.length });
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={title}
      description={
        hiddenOnly ? t("folders.inUse.hiddenAlone", { count: files.length }) : t(canForce ? "folders.inUse.textOwner" : "folders.inUse.text", { count: files.length })
      }
      initialFocus={closeRef}
      onSubmit={canForce ? onForce : undefined}
      footer={
        <>
          <Button ref={closeRef} type="button" variant="tertiary" onClick={onClose}>
            {t("folders.inUse.keep")}
          </Button>
          {canForce ? (
            <Button type="submit" variant="destructive">
              {t("folders.inUse.force", { count: files.length })}
            </Button>
          ) : null}
        </>
      }
    >
      <div className="flex flex-col gap-3">
        {files.map((file) => (
          <section key={file.id} aria-label={file.name} className="flex flex-col gap-1">
            {single ? null : <h3 className="font-medium">{file.name}</h3>}
            {file.documents.length === 0 && hiddenOnly ? null : file.documents.length === 0 ? (
              <p className="text-ui text-muted-foreground">{t(file.inTrash ? "folders.inUse.trashOnly" : "folders.inUse.hiddenOnly")}</p>
            ) : (
              <DocumentList
                documents={file.documents}
                label={t("folders.uses.listLabel", { name: file.name })}
                onOpen={(document) => {
                  onClose();
                  onOpen(document.id);
                }}
              />
            )}
            {file.documents.length > 0 && file.inTrash ? <p className="text-ui text-muted-foreground">{t("folders.inUse.alsoTrash")}</p> : null}
          </section>
        ))}
        {canForce ? <p className="text-ui text-muted-foreground">{t("folders.inUse.consequence", { count: files.length })}</p> : null}
      </div>
    </Dialog>
  );
}

/**
 * Words how a replacement changed a file's image: its old and new size, or that it became or stopped being an image.
 *
 * @example
 * ```ts
 * sizeText({ width: 256, height: 256, newWidth: 512, newHeight: 256, documents: [] }, t);
 * // "It was 256 × 256 pixels and is 512 × 256 pixels now."
 * ```
 *
 * @param change - the change
 * @param t - the translation function
 * @returns one sentence
 */
export function sizeText(change: Pick<SizeChange, "width" | "height" | "newWidth" | "newHeight">, t: TFunction): string {
  const pixels = (width: number | null, height: number | null): string | null => (width === null || height === null ? null : t("folders.sizeChange.pixels", { width, height }));
  const before = pixels(change.width, change.height);
  const after = pixels(change.newWidth, change.newHeight);
  if (before === null) {
    return t("folders.sizeChange.toImage", { after: after ?? "" });
  }
  if (after === null) {
    return t("folders.sizeChange.fromImage", { before });
  }
  return t("folders.sizeChange.sizes", { before, after });
}

/** What {@link SizeChangeDialog} shows and does. */
export interface SizeChangeDialogProps {
  /** The project. */
  readonly projectId: string;
  /** The file as the replacement or restore left it. */
  readonly file: ProjectFile;
  /** How its size changed, with the documents the person sees that show it. */
  readonly change: SizeChange;
  /** The revision the file showed before. */
  readonly previous: number;
  /** The revision a restore made current again, or `null` for a replacement. */
  readonly restoredFrom: number | null;
  /** Brings back the revision before the replacement or restore. */
  readonly onUndo: () => void;
  /** Opens a document the list names; the dialog closes first. */
  readonly onOpen: (documentId: string) => void;
  /** Called when the person keeps the new content. */
  readonly onClose: () => void;
}

/**
 * Warns after a replacement or a restore that the image's size changed while documents show it, so what they cut from
 * it may no longer fit.
 *
 * @remarks
 * The change has happened; the dialog shows the image before and after, names both sizes and the documents the person
 * sees, which open on a click to check them. Keeping takes the focus; going back brings the earlier revision back as a
 * new one, so nothing is lost either way. A restore is worded as one: "Keep revision 1", "Go back to revision 3".
 *
 * @param props - the file, the change, the revisions, and what undoing, opening and closing do
 * @returns the dialog
 */
export function SizeChangeDialog({ projectId, file, change, previous, restoredFrom, onUndo, onOpen, onClose }: SizeChangeDialogProps): ReactElement {
  const { t, i18n } = useTranslation();
  const keepRef = useRef<HTMLButtonElement>(null);
  const check = change.documents.length === 0 ? t("folders.sizeChange.checkHidden") : t("folders.sizeChange.check", { count: change.documents.length });
  const restore = restoredFrom !== null;
  // What had the focus when the warning came up takes it back, since no control of the warning's own opened it.
  const [opener] = useState(() => (typeof document === "undefined" ? null : (document.activeElement as HTMLElement | null)));
  const pictures = [
    { number: previous, label: t("folders.sizeChange.before") },
    { number: file.revision, label: t("folders.sizeChange.after") },
  ];
  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={restore ? t("folders.sizeChange.titleRestore", { number: restoredFrom }) : t("folders.sizeChange.title", { name: file.name })}
      description={`${sizeText(change, t)}${i18n.language.startsWith("ja") ? "" : " "}${check}`}
      initialFocus={keepRef}
      returnFocus={() => (opener?.isConnected === true && opener !== document.body ? opener : null)}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={onUndo}>
            {restore ? t("folders.sizeChange.backTo", { number: previous }) : t("folders.sizeChange.undo")}
          </Button>
          <Button ref={keepRef} type="button" variant="secondary" onClick={onClose}>
            {restore ? t("folders.sizeChange.keepRestored", { number: restoredFrom }) : t("folders.sizeChange.keep")}
          </Button>
        </>
      }
    >
      <div className="flex gap-3">
        {pictures.map((picture) => (
          <figure key={picture.label} className="flex min-w-0 flex-1 flex-col gap-1">
            <span className="checkered flex h-24 items-center justify-center overflow-hidden rounded-[8px] border border-border">
              <img src={revisionPreview(projectId, file.id, picture.number, 256)} alt="" draggable={false} className="max-h-full max-w-full object-contain [image-rendering:pixelated]" />
            </span>
            <figcaption className="text-caption text-text-secondary">{picture.label}</figcaption>
          </figure>
        ))}
      </div>
      {change.documents.length > 0 ? (
        <DocumentList
          documents={change.documents}
          label={t("folders.uses.listLabel", { name: file.name })}
          onOpen={(document) => {
            onClose();
            onOpen(document.id);
          }}
        />
      ) : null}
    </Dialog>
  );
}
