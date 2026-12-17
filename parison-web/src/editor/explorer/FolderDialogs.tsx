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
 * The dialogs of the folder tree: moving a folder or document with the keyboard, and deleting a folder.
 *
 * @packageDocumentation
 */

import { Button, cn, Dialog, ErrorMessage, Input, Label } from "@parison/ui";
import { Folder as FolderIcon, FolderRoot } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";

import { getFolderContents, type Folder, type FolderContents, type FolderDeleteMode } from "@/api/folders";
import type { NamedDocument } from "@/lib/moduleNames";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";
import { folderChain, locationOf, moveProblem, nameKey, selectionMove, subjectName, subjectPlace, type MoveSubject, type NamedEntry, type SelectionMove } from "@/editor/explorer/folderTree";

/** The value of the top of the project among the choices of {@link MoveToDialog}. */
const TOP = "";

/**
 * The properties of {@link MoveToDialog}.
 */
export interface MoveToDialogProps {
  /** What moves: one entry, or several, without what a moving folder already holds. */
  readonly subjects: readonly MoveSubject[];
  /** The project's name, for the top of the tree. */
  readonly projectName: string;
  /** The folders the person sees. */
  readonly folders: readonly Folder[];
  /** The documents and files the person sees, to tell where a name is taken. */
  readonly documents: readonly NamedEntry[];
  /** Whether the person may put things at the top of the project. */
  readonly canChangeTop: boolean;
  /** Called with the folder chosen, `null` for the top. */
  readonly onMove: (target: string | null) => void;
  /** Called when the dialog closes without a move. */
  readonly onClose: () => void;
}

/**
 * Asks where a folder or document goes: the keyboard's way to do what dragging does.
 *
 * @remarks
 * The choices are the top of the project and every folder the person sees, indented as in the tree and sorted the
 * same way, as one group of radio buttons the arrow keys move through; a field above narrows them by name, showing
 * each match with where it is. The thing's own place is marked "It is here now"; places it cannot go (into itself,
 * a folder it holds, a folder the person may not change, or one where its name is taken) are listed but cannot be
 * chosen, and say why. The move button is the dialog's one primary action.
 *
 * @param props - what moves, the tree, and what moving and closing do
 * @returns the dialog
 */
export function MoveToDialog({ subjects, projectName, folders, documents, canChangeTop, onMove, onClose }: MoveToDialogProps): ReactElement {
  const { t, i18n } = useTranslation();
  const subject = subjects[0] as MoveSubject;
  const single = subjects.length === 1;
  const titleOf = useDocumentTitles();
  const name = subjectName(subject, titleOf);
  const places = new Set(subjects.map(subjectPlace));
  // Several entries are "here" only where all of them already are.
  const current = places.size === 1 ? subjectPlace(subject) : undefined;
  const [filter, setFilter] = useState("");
  const [chosen, setChosen] = useState<string | null>(null);
  const field = useRef<HTMLInputElement>(null);
  const group = useId();

  const choices = useMemo(() => {
    const collator = new Intl.Collator(i18n.language, { numeric: true, sensitivity: "base" });
    const ordered: { folder: Folder; depth: number }[] = [];
    const walk = (parent: string | null, depth: number): void => {
      for (const folder of folders.filter((candidate) => candidate.parent === parent).sort((a, b) => collator.compare(a.name, b.name))) {
        ordered.push({ folder, depth });
        if (depth <= folders.length) {
          walk(folder.id, depth + 1);
        }
      }
    };
    walk(null, 1);
    return ordered;
  }, [folders, i18n.language]);

  const text = nameKey(filter);
  const shown = text === "" ? choices : choices.filter((choice) => nameKey(choice.folder.name).includes(text));
  const why = (target: string | null): string | null => {
    const targetName = target === null ? t("folders.top", { project: projectName }) : (folders.find((folder) => folder.id === target)?.name ?? "");
    if (!single) {
      const checked = selectionMove(subjects, target, folders, documents, canChangeTop);
      return checked.moving.length === 0 ? t("folders.move.here") : checked.problems.length === 0 ? null : selectionProblemText(checked, targetName, titleOf, t);
    }
    const problem = moveProblem(subject, target, folders, documents, canChangeTop);
    if (problem === null) {
      return null;
    }
    if (problem === "same") {
      return t("folders.move.here");
    }
    // The folder itself says why in full; each folder inside it only says where it lies, not the same sentence again.
    if (problem === "cycle" && subject.kind === "folder" && target !== subject.folder.id) {
      return t("folders.move.inside", { name });
    }
    return t(`folders.moveProblem.${problem}`, { name, target: targetName });
  };
  const blocked = chosen === null || why(chosen === TOP ? null : chosen) !== null;

  const option = (value: string, label: string, depth: number, secondary: string | null, top: boolean): ReactElement => {
    const target = value === TOP ? null : value;
    const reason = why(target);
    const disabled = reason !== null;
    const Icon = top ? FolderRoot : FolderIcon;
    return (
      <label
        key={value === TOP ? "top" : value}
        className={cn(
          "flex min-h-9 items-center gap-2 rounded-[8px] px-2 py-1 text-ui has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring",
          disabled ? "cursor-default text-muted-foreground" : "cursor-pointer hover:bg-glass-hover",
          chosen === value && !disabled && "bg-glass-selected font-medium",
        )}
        style={{ paddingInlineStart: 8 + (depth - 1) * 18 }}
      >
        <input
          type="radio"
          name={group}
          className="sr-only"
          value={value}
          checked={chosen === value}
          disabled={disabled}
          aria-describedby={reason === null ? undefined : `${group}-${value || "top"}`}
          onChange={() => setChosen(value)}
        />
        <Icon aria-hidden className="size-4 shrink-0 text-muted-foreground" />
        <span className="flex min-w-0 flex-1 flex-col">
          <span className="truncate">{label}</span>
          {secondary === null || secondary === "" ? null : <span className="truncate text-caption font-normal text-muted-foreground">{secondary}</span>}
        </span>
        {reason === null ? null : (
          <span id={`${group}-${value || "top"}`} className="max-w-[45%] shrink-0 text-end text-caption font-normal text-pretty text-muted-foreground">
            {target === current ? t("folders.move.here") : reason}
          </span>
        )}
      </label>
    );
  };

  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={single ? t("folders.move.title", { name }) : t("folders.selection.moveTitle", { count: subjects.length })}
      description={single ? t("folders.move.description") : t("folders.selection.moveDescription")}
      initialFocus={field}
      onSubmit={() => {
        if (!blocked) {
          onMove(chosen === TOP ? null : chosen);
        }
      }}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button type="submit" disabled={blocked}>
            {t("folders.move.confirm")}
          </Button>
        </>
      }
    >
      <div className="flex flex-col gap-3">
        <div className="flex flex-col gap-2">
          <Label htmlFor={`${group}-filter`}>{t("folders.move.filter")}</Label>
          <Input ref={field} id={`${group}-filter`} value={filter} onChange={(event) => setFilter(event.target.value)} autoComplete="off" />
        </div>
        <div role="radiogroup" aria-label={single ? t("folders.move.title", { name }) : t("folders.selection.moveTitle", { count: subjects.length })} className="-mx-2 flex max-h-72 flex-col gap-0.5 overflow-y-auto px-2 py-1">
          {text === "" ? option(TOP, t("folders.topShort"), 1, projectName, true) : null}
          {shown.map((choice) =>
            option(choice.folder.id, choice.folder.name, text === "" ? choice.depth + 1 : 1, text === "" ? null : locationOf(choice.folder.parent, folders), false),
          )}
          {shown.length === 0 && text !== "" ? <p className="px-2 py-2 text-ui text-text-secondary">{t("folders.move.none", { text: filter.trim() })}</p> : null}
        </div>
      </div>
    </Dialog>
  );
}

/**
 * Says in plain words why several entries cannot go to a folder: the first two reasons, and how many more there are.
 *
 * @example
 * ```ts
 * selectionProblemText(selectionMove(subjects, shared.id, folders, named, true), "Shared", titleOf, t);
 * // "Shared already has something called “Harbor”. And 2 more cannot go there."
 * ```
 *
 * @param checked - what {@link selectionMove} found
 * @param targetName - the folder's name, or the words for the top of the project
 * @param titleOf - the names people read for documents
 * @param t - translates
 * @returns the sentences, or `""` when nothing stands in the way
 */
export function selectionProblemText(checked: SelectionMove, targetName: string, titleOf: (document: NamedDocument) => string, t: TFunction): string {
  // Entries that meet under one name are one problem, said once.
  const byKey = new Map<string, string>();
  for (const entry of checked.problems) {
    const sentence = t(`folders.moveProblem.${entry.problem}`, { name: subjectName(entry.subject, titleOf), target: targetName });
    const key = entry.problem === "twin" ? `twin:${nameKey(subjectName(entry.subject))}` : sentence;
    if (!byKey.has(key)) {
      byKey.set(key, sentence);
    }
  }
  const sentences = [...byKey.values()];
  const shown = sentences.slice(0, 2);
  return [...shown, sentences.length > shown.length ? t("folders.selection.more", { count: sentences.length - shown.length }) : ""].filter((part) => part !== "").join(" ");
}

/**
 * The properties of {@link DeleteFolderDialog}.
 */
export interface DeleteFolderDialogProps {
  /** The project the folder is in. */
  readonly projectId: string;
  /** The project's name, for a folder at the top. */
  readonly projectName: string;
  /** The folder to delete. */
  readonly folder: Folder;
  /** The folders the person sees, to name where the contents go. */
  readonly folders: readonly Folder[];
  /** Called with what happens to the contents once the person confirms. */
  readonly onConfirm: (mode: FolderDeleteMode, contents: FolderContents | null) => void;
  /** Called when the dialog closes without deleting. */
  readonly onClose: () => void;
  /**
   * Called when the dialog hands the focus back; returns whether it placed the focus itself, so the dialog does not
   * move it to where it was opened from.
   */
  readonly onReturnFocus: () => boolean;
}

/**
 * Asks whether a folder is to be deleted, and what happens to what is inside it.
 *
 * @remarks
 * The dialog counts what the folder holds, as far as the person sees it, and names it ("3 documents and 1 folder").
 * An empty folder is simply confirmed. A folder with contents offers two answers: keeping what is inside, which moves
 * it to the folder above (named), preselected; or deleting everything, which says how many documents go. Both can be
 * undone from the notice that follows, which the description says, so no answer is final. The confirming button names the answer and
 * takes the destructive look only for deleting everything.
 *
 * @param props - the folder, the tree, and what confirming, closing and returning the focus do
 * @returns the dialog
 */
export function DeleteFolderDialog({ projectId, projectName, folder, folders, onConfirm, onClose, onReturnFocus }: DeleteFolderDialogProps): ReactElement {
  const { t, i18n } = useTranslation();
  const [contents, setContents] = useState<FolderContents | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const [mode, setMode] = useState<FolderDeleteMode>("KEEP");
  const keepRef = useRef<HTMLInputElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  const group = useId();

  useEffect(() => {
    const controller = new AbortController();
    getFolderContents(projectId, folder.id, controller.signal).then(setContents, (reason: unknown) => {
      if (!controller.signal.aborted) {
        setFailure(reason);
      }
    });
    return () => controller.abort();
  }, [projectId, folder.id]);

  const empty = contents !== null && contents.documents === 0 && contents.folders === 0 && contents.files === 0;
  const parent = folderChain(folder.parent, folders).length === 0 ? t("folders.top", { project: projectName }) : locationOf(folder.parent, folders);
  const what =
    contents === null
      ? ""
      : new Intl.ListFormat(i18n.language, { style: "long", type: "conjunction" }).format(
          [
            contents.documents > 0 ? t("folders.documents", { count: contents.documents }) : null,
            contents.folders > 0 ? t("folders.subfolders", { count: contents.folders }) : null,
            contents.files > 0 ? t("folders.deleteFolder.files", { count: contents.files }) : null,
          ].filter((part): part is string => part !== null),
        );
  /**
   * Names the documents and files that go with the folder.
   *
   * @param held - the folder's contents
   * @returns the list in words, such as "2 documents and 1 file"
   */
  const goes = (held: FolderContents): string =>
    new Intl.ListFormat(i18n.language, { style: "long", type: "conjunction" }).format(
      [
        held.documents > 0 ? t("folders.documents", { count: held.documents }) : null,
        t("folders.deleteFolder.files", { count: held.files }),
      ].filter((part): part is string => part !== null),
    );
  const description = contents === null ? t("folders.deleteFolder.counting") : empty ? t("folders.deleteFolder.empty") : t("folders.deleteFolder.holds", { what });
  const everything = mode === "EVERYTHING" && !empty;

  const choice = (selected: boolean): string =>
    cn(
      "flex cursor-pointer items-start gap-2.5 rounded-[9px] border px-3 py-2 text-ui has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring",
      selected ? "border-primary bg-glass-selected" : "border-border hover:bg-glass-hover",
    );

  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={t("folders.deleteFolder.title", { name: folder.name })}
      description={description}
      initialFocus={empty || contents === null ? cancelRef : keepRef}
      returnFocus={() => {
        if (onReturnFocus()) {
          const placed = window.document.activeElement;
          return placed instanceof HTMLElement && placed !== window.document.body ? placed : null;
        }
        return null;
      }}
      onSubmit={() => {
        if (contents !== null || failure !== null) {
          onConfirm(empty ? "KEEP" : mode, contents);
        }
      }}
      footer={
        <>
          <Button ref={cancelRef} type="button" variant="tertiary" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button type="submit" variant={everything ? "destructive" : "secondary"} disabled={contents === null && failure === null}>
            {everything ? t("folders.deleteFolder.confirmEverything") : t("folders.deleteFolder.confirmKeep")}
          </Button>
        </>
      }
    >
      {failure !== null ? <ErrorMessage error={failure} /> : null}
      {contents !== null && !empty ? (
        <fieldset className="flex flex-col gap-2">
          <legend className="sr-only">{t("folders.deleteFolder.title", { name: folder.name })}</legend>
          <label className={choice(mode === "KEEP")}>
            <input ref={keepRef} type="radio" name={group} className="mt-1 accent-[var(--primary)]" checked={mode === "KEEP"} onChange={() => setMode("KEEP")} />
            <span className="flex flex-col gap-0.5">
              <span className="font-medium">{t("folders.deleteFolder.keep")}</span>
              <span className="text-text-secondary text-pretty">{t("folders.deleteFolder.keepHint", { parent })}</span>
            </span>
          </label>
          <label className={choice(mode === "EVERYTHING")}>
            <input type="radio" name={group} className="mt-1 accent-[var(--primary)]" checked={mode === "EVERYTHING"} onChange={() => setMode("EVERYTHING")} />
            <span className="flex flex-col gap-0.5">
              <span className="font-medium">{t("folders.deleteFolder.everything")}</span>
              <span className="text-pretty text-state-problem-text">
                {contents.files > 0
                  ? t("folders.deleteFolder.everythingWhat", { what: goes(contents) })
                  : contents.documents > 0
                    ? t("folders.deleteFolder.everythingHint", { count: contents.documents })
                    : t("folders.deleteFolder.everythingFolders")}
              </span>
            </span>
          </label>
        </fieldset>
      ) : null}
    </Dialog>
  );
}

/**
 * How much a deletion of several entries takes: the folders with everything below them, the documents and the kept
 * files.
 */
export interface SelectionContents {
  /** The folders, those below the chosen ones included. */
  readonly folders: number;
  /** The documents, those inside the chosen folders included. */
  readonly documents: number;
  /** The files, those inside the chosen folders included. */
  readonly files: number;
}

/**
 * Names how much a deletion takes, such as "2 folders, 5 documents and 1 file".
 *
 * @param contents - the counts
 * @param t - translates
 * @param language - the interface language, for the list
 * @returns the words
 */
export function contentsText(contents: SelectionContents, t: TFunction, language: string): string {
  return new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(
    [
      contents.folders > 0 ? t("folders.subfolders", { count: contents.folders }) : null,
      contents.documents > 0 ? t("folders.documents", { count: contents.documents }) : null,
      contents.files > 0 ? t("folders.deleteFolder.files", { count: contents.files }) : null,
    ].filter((part): part is string => part !== null),
  );
}

/**
 * Names the entries a person chose, the first three by name and the rest as a count, such as "“Chapters”, “Items”
 * and “Credits”".
 *
 * @param subjects - the entries
 * @param titleOf - the names people read for documents
 * @param t - translates
 * @param language - the interface language, for the list
 * @returns the words
 */
export function chosenText(subjects: readonly MoveSubject[], titleOf: (document: NamedDocument) => string, t: TFunction, language: string): string {
  const shown = subjects.slice(0, 3).map((subject) => t("folders.deleteMany.name", { name: subjectName(subject, titleOf) }));
  const rest = subjects.length - shown.length;
  return new Intl.ListFormat(language, { style: "long", type: "conjunction" }).format(rest > 0 ? [...shown, t("folders.deleteMany.others", { count: rest })] : shown);
}

/**
 * The properties of {@link DeleteEntriesDialog}.
 */
export interface DeleteEntriesDialogProps {
  /** The project the entries are in. */
  readonly projectId: string;
  /** What to delete, without what a chosen folder already holds. */
  readonly subjects: readonly MoveSubject[];
  /** Called once the person confirms. */
  readonly onConfirm: () => void;
  /** Called when the dialog closes without deleting. */
  readonly onClose: () => void;
  /**
   * Called when the dialog hands the focus back; returns whether it placed the focus itself, so the dialog does not
   * move it to where it was opened from.
   */
  readonly onReturnFocus: () => boolean;
}

/**
 * Asks whether several folders, documents and files are to be deleted together.
 *
 * @remarks
 * The dialog counts everything that goes, the folders with what is below them as far as the person sees it, and names
 * it in one sentence ("2 folders, 5 documents and 1 file"); one undo from the notice that follows brings all of
 * it back, which the sentence says. Cancel takes the focus first, and the confirming button names how many entries go
 * and has the destructive look.
 *
 * @param props - the entries, and what confirming, closing and returning the focus do
 * @returns the dialog
 */
export function DeleteEntriesDialog({ projectId, subjects, onConfirm, onClose, onReturnFocus }: DeleteEntriesDialogProps): ReactElement {
  const { t, i18n } = useTranslation();
  const titleOf = useDocumentTitles();
  const [inside, setInside] = useState<FolderContents | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);
  const folderIds = useMemo(() => subjects.flatMap((subject) => (subject.kind === "folder" ? [subject.folder.id] : [])), [subjects]);

  useEffect(() => {
    const controller = new AbortController();
    Promise.all(folderIds.map((id) => getFolderContents(projectId, id, controller.signal))).then(
      (all) =>
        setInside(
          all.reduce<FolderContents>(
            (sum, each) => ({ documents: sum.documents + each.documents, folders: sum.folders + each.folders, files: sum.files + each.files }),
            { documents: 0, folders: 0, files: 0 },
          ),
        ),
      (reason: unknown) => {
        if (!controller.signal.aborted) {
          setFailure(reason);
        }
      },
    );
    return () => controller.abort();
  }, [projectId, folderIds]);

  const contents: SelectionContents | null =
    inside === null
      ? null
      : {
          folders: folderIds.length + inside.folders,
          documents: subjects.filter((subject) => subject.kind === "document").length + inside.documents,
          files: subjects.filter((subject) => subject.kind === "file").length + inside.files,
        };
  const description =
    contents === null
      ? failure === null
        ? t("folders.deleteMany.counting")
        : ""
      : t(folderIds.length > 0 ? "folders.deleteMany.holds" : "folders.deleteMany.holdsLoose", { chosen: chosenText(subjects, titleOf, t, i18n.language), what: contentsText(contents, t, i18n.language) });

  return (
    <Dialog
      open
      onOpenChange={(open) => (open ? null : onClose())}
      title={t("folders.deleteMany.title", { count: subjects.length })}
      description={description}
      initialFocus={cancelRef}
      returnFocus={() => {
        if (onReturnFocus()) {
          const placed = window.document.activeElement;
          return placed instanceof HTMLElement && placed !== window.document.body ? placed : null;
        }
        return null;
      }}
      onSubmit={() => {
        if (contents !== null || failure !== null) {
          onConfirm();
        }
      }}
      footer={
        <>
          <Button ref={cancelRef} type="button" variant="tertiary" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button type="submit" variant="destructive" disabled={contents === null && failure === null}>
            {t("folders.deleteMany.confirm", { count: subjects.length })}
          </Button>
        </>
      }
    >
      {failure !== null ? <ErrorMessage error={failure} /> : null}
    </Dialog>
  );
}
