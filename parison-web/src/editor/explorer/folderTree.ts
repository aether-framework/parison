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
 * The project's folder tree as the explorer shows it, worked out without React: the rows of the tree in each lens,
 * the rules a name follows, where a move may go, and which documents are a person's work.
 *
 * @remarks
 * The tree is the team's: one structure for everyone, folders first, then documents, each sorted by name. What
 * differs per person is the lens on it:
 * - **My work** keeps the real folders but shows only the person's documents (those of the document types their
 *   activities name) and the folders that lead to them; what a folder leaves out is said once, quietly.
 * - **Everything** shows the whole tree.
 * - **By type** is the grouping by content area and document type, built by {@link buildTree}.
 *
 * Everything here treats every module alike; it reads document types only as the person's setup names them.
 *
 * @packageDocumentation
 */

import type { Folder } from "../../api/folders.ts";
import type { ProjectFile } from "../../api/files.ts";
import type { DocumentSummary, ModuleInfo } from "../../api/types.ts";
import type { Setup } from "../../modules/runtime/setup.ts";
import { documentTitle, type NamedDocument } from "../../lib/moduleNames.ts";
import type { TreeNode } from "./explorer.ts";

/** The lenses the explorer offers on the one shared tree. */
export type Lens = "mine" | "everything" | "type";

/** Every lens, in the order the lens menu lists them. */
export const LENSES: readonly Lens[] = Object.freeze(["mine", "everything", "type"] as const);

/** How long a name may be, as the server allows. */
export const MAX_NAME_LENGTH = 100;

/**
 * Why a name cannot be taken, before the server is asked.
 *
 * - `empty`: nothing but white space.
 * - `long`: more than {@link MAX_NAME_LENGTH} characters.
 * - `separator`: it contains `/` or `\`, which separate folders.
 * - `control`: it contains a control character such as a line break.
 * - `dots`: it is made only of dots, which file systems read as a folder itself or its parent.
 */
export type NameProblem = "empty" | "long" | "separator" | "control" | "dots";

/**
 * Checks a name against the rules the server holds every folder and document name to, so a field can say what is
 * wrong while the person types. White space at either end is cut before, as the fields do.
 *
 * @example
 * ```ts
 * nameProblem("Harbor/Dock"); // "separator"
 * nameProblem("Fragen?");     // null: only the export escapes it
 * ```
 *
 * @param name - the name as typed
 * @returns the problem, or `null` when the name is fine
 */
export function nameProblem(name: string): NameProblem | null {
  const trimmed = name.trim();
  if (trimmed === "") {
    return "empty";
  }
  if (trimmed.length > MAX_NAME_LENGTH) {
    return "long";
  }
  if (trimmed.includes("/") || trimmed.includes("\\")) {
    return "separator";
  }
  // eslint-disable-next-line no-control-regex -- control characters are exactly what is refused
  if (/[\u0000-\u001f\u007f-\u009f]/u.test(trimmed)) {
    return "control";
  }
  if (/^\.+$/u.test(trimmed)) {
    return "dots";
  }
  return null;
}

/**
 * The form of a name in which two names count as the same: composed, and folded so case does not matter.
 *
 * @remarks
 * The same folding as the server's: upper case and then lower case, so that `ß` and `SS`, or `ǅ` and `ǆ`, meet.
 *
 * @example
 * ```ts
 * nameKey("Harbor") === nameKey("HARBOR"); // true
 * ```
 *
 * @param name - the name
 * @returns the key
 */
export function nameKey(name: string): string {
  return name.trim().normalize("NFC").toUpperCase().toLowerCase().normalize("NFC");
}

/**
 * A document or a file as far as names in a folder go: its id, its folder and its name.
 */
export type NamedEntry = Pick<DocumentSummary, "id" | "name"> & { readonly folder?: string | null };

/**
 * Tells whether a name is taken in a folder: by a folder, a document of any type or a file there, ignoring case,
 * as far as the person sees them.
 *
 * @param name - the name
 * @param parent - the folder, `null` for the top of the project
 * @param folders - the folders the person sees
 * @param documents - the documents the person sees, and the files, which share their folder's names
 * @param except - the id of the folder, document or file being renamed, which may keep its own name
 * @returns `true` when something else there has the name
 */
export function nameTakenIn(
  name: string,
  parent: string | null,
  folders: readonly Folder[],
  documents: readonly NamedEntry[],
  except?: string,
): boolean {
  const key = nameKey(name);
  return (
    folders.some((folder) => folder.id !== except && folder.parent === parent && nameKey(folder.name) === key)
    || documents.some((document) => document.id !== except && (document.folder ?? null) === parent && nameKey(document.name) === key)
  );
}

/**
 * The folders from the top down to a folder, the folder itself last.
 *
 * @param folderId - the folder, `null` for the top
 * @param folders - the folders the person sees
 * @returns the chain; empty for the top or a folder the person does not see
 */
export function folderChain(folderId: string | null, folders: readonly Folder[]): Folder[] {
  const byId = new Map(folders.map((folder) => [folder.id, folder]));
  const chain: Folder[] = [];
  let current = folderId === null ? undefined : byId.get(folderId);
  // A cycle cannot come from the server; the bound keeps a broken list from looping.
  while (current !== undefined && chain.length <= folders.length) {
    chain.unshift(current);
    current = current.parent === null ? undefined : byId.get(current.parent);
  }
  return chain;
}

/**
 * Says where a folder is for people: its chain of names joined by ` › `, as the server writes a location.
 *
 * @param folderId - the folder, `null` for the top
 * @param folders - the folders the person sees
 * @returns the location; empty for the top
 */
export function locationOf(folderId: string | null, folders: readonly Folder[]): string {
  return folderChain(folderId, folders).map((folder) => folder.name).join(" › ");
}

/**
 * Tells whether a folder sits inside another one, at any depth, or is that one.
 *
 * @param folderId - the folder
 * @param ancestorId - the folder that may hold it
 * @param folders - the folders the person sees
 * @returns `true` when moving `ancestorId` into `folderId` would make a cycle
 */
export function isWithin(folderId: string | null, ancestorId: string, folders: readonly Folder[]): boolean {
  return folderChain(folderId, folders).some((folder) => folder.id === ancestorId);
}

/**
 * What a move is about: a folder, a document or a file, with what the move needs to say.
 */
export type MoveSubject =
  | {
      /** A folder. */
      readonly kind: "folder";
      /** The folder. */
      readonly folder: Folder;
    }
  | {
      /** A document. */
      readonly kind: "document";
      /** The document. */
      readonly document: DocumentSummary;
    }
  | {
      /** A file the project keeps as it was brought in. */
      readonly kind: "file";
      /** The file. */
      readonly file: ProjectFile;
    };

/**
 * Returns what a move subject is called.
 *
 * @param subject - the folder, document or file
 * @param titleOf - how a document is named, for a name people read; by default its stored name, which the checks of
 *   taken names compare
 * @returns its name
 */
export function subjectName(subject: MoveSubject, titleOf: (document: NamedDocument) => string = (document) => document.name): string {
  return subject.kind === "folder" ? subject.folder.name : subject.kind === "document" ? titleOf(subject.document) : subject.file.name;
}

/**
 * Returns the folder a move subject sits in.
 *
 * @param subject - the folder, document or file
 * @returns the folder it is in, `null` at the top
 */
export function subjectPlace(subject: MoveSubject): string | null {
  return subject.kind === "folder" ? subject.folder.parent : subject.kind === "document" ? (subject.document.folder ?? null) : subject.file.folder;
}

/**
 * Returns the tree key of a move subject.
 *
 * @param subject - the folder, document or file
 * @returns `f:`, `d:` or `k:` and its id
 */
export function subjectKey(subject: MoveSubject): string {
  return subject.kind === "folder" ? `f:${subject.folder.id}` : subject.kind === "document" ? `d:${subject.document.id}` : `k:${subject.file.id}`;
}

/**
 * Why a move cannot go to a folder, before the server is asked.
 *
 * - `same`: the thing is already there.
 * - `cycle`: a folder would go into itself or a folder inside it.
 * - `taken`: something there already has the name.
 * - `locked`: the person may not change the folder it would go into.
 */
export type MoveProblem = "same" | "cycle" | "taken" | "locked";

/**
 * Checks whether a folder, document or file can move into a folder, as far as the client can tell.
 *
 * @param subject - what moves
 * @param target - the folder it goes into, `null` for the top
 * @param folders - the folders the person sees
 * @param documents - the documents and files the person sees
 * @param canChangeTop - whether the person may change things at the top of the project
 * @returns the problem, or `null` when the move may go ahead
 */
export function moveProblem(
  subject: MoveSubject,
  target: string | null,
  folders: readonly Folder[],
  documents: readonly NamedEntry[],
  canChangeTop: boolean,
): MoveProblem | null {
  const from = subjectPlace(subject);
  if (from === target) {
    return "same";
  }
  if (subject.kind === "folder" && target !== null && isWithin(target, subject.folder.id, folders)) {
    return "cycle";
  }
  const targetFolder = target === null ? undefined : folders.find((folder) => folder.id === target);
  if (target === null ? !canChangeTop : targetFolder?.canChange !== true) {
    return "locked";
  }
  const id = subject.kind === "folder" ? subject.folder.id : subject.kind === "document" ? subject.document.id : subject.file.id;
  if (nameTakenIn(subjectName(subject), target, folders, documents, id)) {
    return "taken";
  }
  return null;
}

/**
 * Why one entry of several cannot go to a folder: a reason a single move has, or `twin` when another entry moving
 * there with it has the same name.
 */
export type SelectionMoveProblem = Exclude<MoveProblem, "same"> | "twin";

/**
 * What a move of several entries into one folder comes to, before the server is asked.
 */
export interface SelectionMove {
  /** The entries that move: those not already there. */
  readonly moving: readonly MoveSubject[];
  /** Every entry that cannot go there, with why; empty when the move may go ahead. */
  readonly problems: readonly { readonly subject: MoveSubject; readonly problem: SelectionMoveProblem }[];
}

/**
 * Checks a move of several folders, documents and files into one folder, entry by entry, as one change: the move
 * goes ahead only when no entry has a problem.
 *
 * @remarks
 * Each entry is checked as a single move would be ({@link moveProblem}); an entry already there stays and is no
 * problem. Two entries that would meet there under the same name, ignoring case, are both a `twin` problem.
 *
 * @example
 * ```ts
 * selectionMove([harbor, harborTwin], shared.id, folders, named, true).problems;
 * // [{ subject: harbor, problem: "twin" }, { subject: harborTwin, problem: "twin" }]
 * ```
 *
 * @param subjects - what moves, without what a moving folder already holds
 * @param target - the folder they go into, `null` for the top
 * @param folders - the folders the person sees
 * @param documents - the documents and files the person sees
 * @param canChangeTop - whether the person may change things at the top of the project
 * @returns the entries that move and the problems
 */
export function selectionMove(
  subjects: readonly MoveSubject[],
  target: string | null,
  folders: readonly Folder[],
  documents: readonly NamedEntry[],
  canChangeTop: boolean,
): SelectionMove {
  const moving: MoveSubject[] = [];
  const problems: { subject: MoveSubject; problem: SelectionMoveProblem }[] = [];
  for (const subject of subjects) {
    const problem = moveProblem(subject, target, folders, documents, canChangeTop);
    if (problem === "same") {
      continue;
    }
    moving.push(subject);
    if (problem !== null) {
      problems.push({ subject, problem });
    }
  }
  const byName = new Map<string, MoveSubject[]>();
  for (const subject of moving) {
    const key = nameKey(subjectName(subject));
    byName.set(key, [...(byName.get(key) ?? []), subject]);
  }
  for (const twins of byName.values()) {
    for (const subject of twins.length > 1 ? twins : []) {
      if (!problems.some((entry) => entry.subject === subject)) {
        problems.push({ subject, problem: "twin" });
      }
    }
  }
  return { moving, problems };
}

/**
 * Tells whether a document is part of a person's work: its type is one of the areas their activities name. Without a
 * choice of activities everything is their work.
 *
 * @param document - the document
 * @param setup - the setup, or `null` while it is not known
 * @returns `true` when it is their work
 */
export function isMyWork(document: Pick<DocumentSummary, "module" | "type">, setup: Setup | null): boolean {
  const open = setup?.openAreas;
  if (open === null || open === undefined) {
    return true;
  }
  return open.some((area) => area.module === document.module && area.type === document.type);
}

/**
 * Tells whether "My work" means anything for a person: they chose activities, and those leave out some document type
 * of the project's modules.
 *
 * @param setup - the setup, or `null`
 * @param projectModules - the modules the project turned on
 * @param modules - the installed modules, if known
 * @returns `true` when the lens narrows something
 */
export function narrowsWork(setup: Setup | null, projectModules: readonly string[], modules: readonly ModuleInfo[] | undefined): boolean {
  const open = setup?.openAreas;
  if (open === null || open === undefined) {
    return false;
  }
  const types = (modules ?? []).filter((module) => module.id !== null && projectModules.includes(module.id)).flatMap((module) => module.documents.map((type) => ({ module: module.id ?? "", type: type.name })));
  return types.some((type) => !isMyWork(type, setup));
}

/**
 * Picks the lens the explorer opens with: the one the person chose last in the project if it still means something,
 * else "My work" for a person whose activities cover only some document types, else "Everything".
 *
 * @example
 * ```ts
 * chooseLens(undefined, true);  // "mine": a translator in a project with maps
 * chooseLens("type", true);     // "type": chosen before
 * chooseLens("mine", false);    // "everything": their work is everything now
 * ```
 *
 * @param stored - the lens stored for the person in the project, if any
 * @param narrows - whether "My work" narrows anything for them ({@link narrowsWork})
 * @returns the lens
 */
export function chooseLens(stored: unknown, narrows: boolean): Lens {
  if (stored === "everything" || stored === "type" || (stored === "mine" && narrows)) {
    return stored;
  }
  return narrows ? "mine" : "everything";
}

/**
 * What {@link buildFolderTree} works from.
 */
export interface FolderTreeInput {
  /** The folders the person sees. */
  readonly folders: readonly Folder[];
  /** The documents the person sees. */
  readonly documents: readonly DocumentSummary[];
  /** The interface language, for the names the server gave documents and the order of names. */
  readonly language: string;
  /** The installed modules, once known, whose words name the documents the server created ({@link documentTitle}). */
  readonly modules?: readonly ModuleInfo[] | undefined;
  /**
   * Which documents the lens shows; absent for every one. A folder shows when something below it shows, or when it is
   * in {@link FolderTreeInput.keep}.
   */
  readonly shows?: (document: DocumentSummary) => boolean;
  /** Folders that show even without anything shown below them, such as one the person just created. */
  readonly keep?: ReadonlySet<string>;
  /**
   * The files the project keeps as they are, which the person sees; absent for none. They sit among the documents,
   * sorted with them by name; a lens shows the files the documents it shows use, and counts the others apart.
   */
  readonly files?: readonly ProjectFile[];
}

/**
 * Builds the rows of the folder tree: folders first, then documents, each sorted by name with numbers in order, at
 * every level, in the order a tree shows them regardless of what is collapsed.
 *
 * @remarks
 * Keys are `f:<folder id>`, `d:<document id>` and `k:<file id>`; files sit among the documents. A folder is a branch when anything shows inside it; an empty folder
 * has no expander. When {@link FolderTreeInput.shows} leaves documents out, each folder that holds left-out documents,
 * directly or in subfolders that do not show, ends with one row of kind `others` keyed `o:<folder id>` (`o:` at the
 * top) that counts them, so nothing disappears without a word.
 *
 * @example
 * ```ts
 * buildFolderTree({ folders, documents, language: "en", shows: (document) => isMyWork(document, setup) });
 * // f:Sonnenbach, d:Dialogue, d:Signposts, o:Sonnenbach (1: the NPC cast), …
 * ```
 *
 * @param input - the folders, the documents, the language and what the lens shows
 * @returns the rows
 */
export function buildFolderTree(input: FolderTreeInput): TreeNode[] {
  const collator = new Intl.Collator(input.language, { numeric: true, sensitivity: "base" });
  const titleOf = (document: DocumentSummary): string => documentTitle(document, input.modules, input.language);
  const shows = input.shows ?? ((): boolean => true);
  const known = new Set(input.folders.map((folder) => folder.id));
  // A folder whose parent the person does not see would be lost; it cannot come from the server, so it sits at the top.
  const parentOf = (folder: Folder): string | null => (folder.parent !== null && known.has(folder.parent) ? folder.parent : null);
  const folderOf = (document: DocumentSummary): string | null => {
    const folder = document.folder ?? null;
    return folder !== null && known.has(folder) ? folder : null;
  };
  const childFolders = new Map<string | null, Folder[]>();
  for (const folder of input.folders) {
    const parent = parentOf(folder);
    childFolders.set(parent, [...(childFolders.get(parent) ?? []), folder]);
  }
  const childDocuments = new Map<string | null, DocumentSummary[]>();
  for (const document of input.documents) {
    const folder = folderOf(document);
    childDocuments.set(folder, [...(childDocuments.get(folder) ?? []), document]);
  }
  const childFiles = new Map<string | null, ProjectFile[]>();
  for (const file of input.files ?? []) {
    const folder = file.folder !== null && known.has(file.folder) ? file.folder : null;
    childFiles.set(folder, [...(childFiles.get(folder) ?? []), file]);
  }
  // A file is part of a lens's work when a document the lens shows uses it; without a lens every file shows.
  const shownDocuments = new Set(input.documents.filter(shows).map((document) => document.id));
  const fileShows = (file: ProjectFile): boolean => input.shows === undefined || file.usedBy.some((id) => shownDocuments.has(id));
  // What shows below each folder, and what it leaves out that no shown subfolder accounts for.
  const visibleBelow = new Map<string, boolean>();
  const hiddenBelow = new Map<string, number>();
  const hiddenFilesBelow = new Map<string, number>();
  const measure = (folderId: string, depth: number): { visible: boolean; hidden: number; files: number } => {
    const documents = childDocuments.get(folderId) ?? [];
    let visible = documents.some(shows) || (childFiles.get(folderId) ?? []).some(fileShows) || input.keep?.has(folderId) === true || input.shows === undefined;
    let hidden = documents.filter((document) => !shows(document)).length;
    let files = (childFiles.get(folderId) ?? []).filter((file) => !fileShows(file)).length;
    for (const child of depth > input.folders.length ? [] : (childFolders.get(folderId) ?? [])) {
      const below = measure(child.id, depth + 1);
      visible ||= below.visible;
      if (!below.visible) {
        hidden += below.hidden;
        files += below.files;
      }
    }
    visibleBelow.set(folderId, visible);
    hiddenBelow.set(folderId, hidden);
    hiddenFilesBelow.set(folderId, files);
    return { visible, hidden, files };
  };
  let hiddenAtTop = (childDocuments.get(null) ?? []).filter((document) => !shows(document)).length;
  let hiddenFilesAtTop = (childFiles.get(null) ?? []).filter((file) => !fileShows(file)).length;
  for (const folder of childFolders.get(null) ?? []) {
    const below = measure(folder.id, 1);
    if (!below.visible) {
      hiddenAtTop += below.hidden;
      hiddenFilesAtTop += below.files;
    }
  }
  const nodes: TreeNode[] = [];
  const add = (parent: string | null, level: number): void => {
    const parentKey = parent === null ? undefined : `f:${parent}`;
    const folders = (childFolders.get(parent) ?? []).filter((folder) => visibleBelow.get(folder.id) === true).sort((a, b) => collator.compare(a.name, b.name));
    for (const folder of folders) {
      const key = `f:${folder.id}`;
      const hasShownChildren =
        (childFolders.get(folder.id) ?? []).some((child) => visibleBelow.get(child.id) === true)
        || (childDocuments.get(folder.id) ?? []).some(shows)
        || (childFiles.get(folder.id) ?? []).some(fileShows)
        || (hiddenBelow.get(folder.id) ?? 0) > 0
        || (hiddenFilesBelow.get(folder.id) ?? 0) > 0;
      nodes.push({ key, kind: "folder", label: folder.name, level, ...(parentKey === undefined ? {} : { parent: parentKey }), branch: hasShownChildren, folder });
      if (level <= input.folders.length) {
        add(folder.id, level + 1);
      }
    }
    const entries: ({ readonly document: DocumentSummary } | { readonly file: ProjectFile })[] = [
      ...(childDocuments.get(parent) ?? []).filter(shows).map((document) => ({ document })),
      ...(childFiles.get(parent) ?? []).filter(fileShows).map((file) => ({ file })),
    ].sort((a, b) => collator.compare("document" in a ? titleOf(a.document) : a.file.name, "document" in b ? titleOf(b.document) : b.file.name));
    for (const entry of entries) {
      if ("file" in entry) {
        nodes.push({
          key: `k:${entry.file.id}`,
          kind: "file",
          label: entry.file.name,
          level,
          ...(parentKey === undefined ? {} : { parent: parentKey }),
          branch: false,
          file: entry.file,
        });
        continue;
      }
      const document = entry.document;
      nodes.push({
        key: `d:${document.id}`,
        kind: "document",
        label: titleOf(document),
        level,
        ...(parentKey === undefined ? {} : { parent: parentKey }),
        branch: false,
        module: document.module,
        type: document.type,
        document,
      });
    }
    const hidden = parent === null ? hiddenAtTop : (hiddenBelow.get(parent) ?? 0);
    const hiddenFiles = parent === null ? hiddenFilesAtTop : (hiddenFilesBelow.get(parent) ?? 0);
    if (input.shows !== undefined && hidden + hiddenFiles > 0) {
      nodes.push({
        key: parent === null ? "o:" : `o:${parent}`,
        kind: "others",
        label: "",
        level,
        ...(parentKey === undefined ? {} : { parent: parentKey }),
        branch: false,
        others: hidden,
        ...(hiddenFiles > 0 ? { otherFiles: hiddenFiles } : {}),
      });
    }
  };
  add(null, 1);
  return nodes;
}

/**
 * Works out which folders start collapsed for a person: those that hold none of their work, so the folders on the way
 * to their documents start open. Without a choice of activities everything starts open.
 *
 * @param nodes - the folder tree
 * @param setup - the setup, or `null`
 * @returns the keys of the folders to collapse
 */
export function collapsedForFolders(nodes: readonly TreeNode[], setup: Setup | null): Set<string> {
  const collapsed = new Set<string>();
  if (setup?.openAreas === null || setup?.openAreas === undefined) {
    return collapsed;
  }
  const holdsWork = new Set<string>();
  for (const node of nodes) {
    if (node.document !== undefined && isMyWork(node.document, setup)) {
      for (const key of ancestorsOf(node.key, nodes)) {
        holdsWork.add(key);
      }
    }
  }
  for (const node of nodes) {
    if (node.kind === "folder" && node.branch && !holdsWork.has(node.key)) {
      collapsed.add(node.key);
    }
  }
  return collapsed;
}

/**
 * Where a person's work sits in the project: the folders that hold documents of their open areas, as people read them.
 *
 * @remarks
 * These are the folders the explorer opens first for the person ({@link collapsedForFolders}) that hold their
 * documents directly; the folders on the way to them open too but say nothing of their own. A person who has not said
 * what they do works on everything, and so does the answer here.
 *
 * @example
 * ```ts
 * workPlaces(documents, translator, "en"); // { places: ["Chapters › 01 Harbor", "Sonnenbach"], top: false }
 * ```
 *
 * @param documents - the documents the person sees, with their locations
 * @param setup - the person's setup
 * @param language - the interface language, for the order
 * @returns the locations in name order, and whether some of the work sits at the top of the project
 */
export function workPlaces(
  documents: readonly Pick<DocumentSummary, "module" | "type" | "location">[],
  setup: Setup | null,
  language: string,
): { readonly places: readonly string[]; readonly top: boolean } {
  const collator = new Intl.Collator(language, { numeric: true, sensitivity: "base" });
  const mine = documents.filter((document) => isMyWork(document, setup));
  const places = [...new Set(mine.map((document) => document.location ?? "").filter((location) => location !== ""))].sort((a, b) => collator.compare(a, b));
  return { places, top: mine.some((document) => (document.location ?? "") === "") };
}

/**
 * The keys of the branches above a row, nearest first.
 *
 * @param key - the row's key
 * @param nodes - the tree
 * @returns the keys of its folders
 */
export function ancestorsOf(key: string, nodes: readonly TreeNode[]): string[] {
  const byKey = new Map(nodes.map((node) => [node.key, node]));
  const chain: string[] = [];
  let node = byKey.get(key);
  while (node?.parent !== undefined && chain.length <= nodes.length) {
    chain.push(node.parent);
    node = byKey.get(node.parent);
  }
  return chain;
}

/**
 * Finds the names that more than one document of a list shares, ignoring case, so a list can say where each of them
 * is.
 *
 * @example
 * ```ts
 * const repeated = repeatedNames(documents);
 * repeated.has(nameKey(document.name)); // true for the two "Harbor" tables
 * ```
 *
 * @param documents - the documents, usually all the person sees in the project
 * @returns the {@link nameKey}s of the names that repeat
 */
export function repeatedNames(documents: readonly Pick<DocumentSummary, "name">[]): Set<string> {
  const seen = new Set<string>();
  const repeated = new Set<string>();
  for (const document of documents) {
    const key = nameKey(document.name);
    if (seen.has(key)) {
      repeated.add(key);
    }
    seen.add(key);
  }
  return repeated;
}

/**
 * Says where a document is when its name alone does not tell it apart: its location when the name repeats among the
 * documents given.
 *
 * @param document - the document, with the location the server sent
 * @param repeated - the repeated names from {@link repeatedNames}
 * @returns the location to show beside the name, `""` for a repeated name at the top of the project (the caller words
 *   it), or `null` when the name is enough
 */
export function disambiguation(document: Pick<DocumentSummary, "name" | "location">, repeated: ReadonlySet<string>): string | null {
  return repeated.has(nameKey(document.name)) ? (document.location ?? "") : null;
}

/**
 * The problem types of folder and document changes the explorer words for people.
 */
export const FOLDER_PROBLEMS = Object.freeze({
  /** Something there already has the name. */
  nameTaken: "urn:parison:problem:name-taken",
  /** A folder would go into itself or a folder inside it. */
  moveCycle: "urn:parison:problem:move-cycle",
  /** Someone changed it meanwhile. */
  versionConflict: "urn:parison:problem:version-conflict",
  /** Too deep or too long for an export that works on Windows. */
  pathLimit: "urn:parison:problem:path-limit",
  /** A file larger than the server's limit for one file. */
  fileTooLarge: "urn:parison:problem:file-too-large",
  /** An image beyond the server's limits of pixels, sides or frames. */
  imageTooLarge: "urn:parison:problem:image-too-large",
  /** An image whose header cannot be read. */
  imageInvalid: "urn:parison:problem:image-invalid",
  /** An image that carries something else besides. */
  imagePolyglot: "urn:parison:problem:image-polyglot",
  /** A sound longer than the server's limit. */
  soundTooLong: "urn:parison:problem:sound-too-long",
  /** Other documents are built on it; the body's `reason` says why they cannot go on without it. */
  documentInUse: "urn:parison:problem:document-in-use",
  /** The person has to agree to the server's legal documents first, which the agreement step asks for. */
  legalAgreement: "urn:parison:problem:legal-agreement-required",
});

/**
 * Which plain sentence fits a failed change of the tree.
 */
export type ChangeProblem =
  | "name-taken"
  | "move-cycle"
  | "version-conflict"
  | "path-limit"
  | "gone"
  | "not-allowed"
  | "file-too-large"
  | "image-too-large"
  | "image-invalid"
  | "image-polyglot"
  | "sound-too-long"
  | "texts-in-trash"
  | "cannot-take-over";

/**
 * Reads which plain sentence fits a failed change of the tree from the error the server answered with.
 *
 * @param error - what the request failed with
 * @returns the problem, or `null` when it is none of these and the generic message fits
 */
export function changeProblem(error: unknown): ChangeProblem | null {
  if (typeof error !== "object" || error === null) {
    return null;
  }
  const { type, status, body } = error as { type?: unknown; status?: unknown; body?: { readonly reason?: unknown } | null };
  switch (type) {
    case FOLDER_PROBLEMS.nameTaken:
      return "name-taken";
    case FOLDER_PROBLEMS.moveCycle:
      return "move-cycle";
    case FOLDER_PROBLEMS.versionConflict:
      return "version-conflict";
    case FOLDER_PROBLEMS.pathLimit:
      return "path-limit";
    case FOLDER_PROBLEMS.fileTooLarge:
      return "file-too-large";
    case FOLDER_PROBLEMS.imageTooLarge:
      return "image-too-large";
    case FOLDER_PROBLEMS.imageInvalid:
      return "image-invalid";
    case FOLDER_PROBLEMS.imagePolyglot:
      return "image-polyglot";
    case FOLDER_PROBLEMS.soundTooLong:
      return "sound-too-long";
    case FOLDER_PROBLEMS.documentInUse:
      return body?.reason === "texts-in-trash" || body?.reason === "cannot-take-over" ? body.reason : null;
    default:
      // Asked to agree to the server's legal documents first, the person is allowed as before: the step says so.
      return status === 404 ? "gone" : status === 403 && type !== FOLDER_PROBLEMS.legalAgreement ? "not-allowed" : null;
  }
}

/**
 * Says how large a file is, for people: bytes below a kilobyte, else kilobytes or megabytes (of 1,000) with at most one
 * decimal.
 *
 * @example
 * ```ts
 * fileSize(18311, "en"); // "18.3 kB"
 * fileSize(18311, "de"); // "18,3 kB"
 * ```
 *
 * @param bytes - the size in bytes
 * @param language - the interface language
 * @returns the size with its unit
 */
export function fileSize(bytes: number, language: string): string {
  const [value, unit] = bytes < 1000 ? [bytes, "byte"] : bytes < 1000 * 1000 ? [bytes / 1000, "kilobyte"] : [bytes / (1000 * 1000), "megabyte"];
  // Bytes take the long unit, "514 bytes" and "514 バイト", where the short one reads "514 byte" and "514 byte".
  return new Intl.NumberFormat(language, { style: "unit", unit, unitDisplay: unit === "byte" ? "long" : "short", maximumFractionDigits: unit === "byte" ? 0 : 1 }).format(value);
}
