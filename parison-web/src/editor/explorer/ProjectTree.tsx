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
 * The explorer's content of a project: the team's folder tree with the documents of every module mixed inside, seen
 * through the person's lens, each document marked with its most urgent open work, the person's pinned documents, and
 * the project's places.
 *
 * @packageDocumentation
 */

import { useWorkingLanguage, type LivePerson } from "@parison/module-sdk";
import { Avatar, cn, DropdownMenu, ErrorMessage, languageName, MENU_CONTENT, MENU_ITEM, ProgressMini, SideChevron, StateIcon, StateLabel, StateMarker, Tooltip, useStateWord } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Ban, ChevronRight, CircleAlert, ChevronsDownUp, Download, File as FileIcon, FilePlus2, Folder as FolderClosed, FolderOpen, FolderPlus, Inbox, Languages, ListChecks, Pin, Plus, Puzzle, SlidersHorizontal, Upload, Users, X, type LucideIcon } from "lucide-react";
import type { TFunction } from "i18next";
import { ContextMenu } from "radix-ui";
import { useCallback, useEffect, useId, useMemo, useRef, useState, type DragEvent, type KeyboardEvent, type PointerEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useLocation, useMatch, useNavigate } from "react-router";

import {
  changeDocument,
  changeFolder,
  createFolder,
  deleteFolder,
  folderKeys,
  getFolders,
  pathLimitRefusal,
  undoFolderDeletion,
  type Folder,
  type FolderDeleteMode,
} from "@/api/folders";
import { deleteEntries, documentsInUse, moveEntries, refusedEntry, undoEntryDeletion, type EntriesRestored, type EntryReference, type HeldDocument } from "@/api/entries";
import { changeFile, fileContent, filePreview, filesInUse, filesKey, getFiles, isImage, replaceFile, restoreFileRevision, type FileInUse, type ProjectFile, type SizeChange } from "@/api/files";
import { getDocuments, getModules, keys } from "@/api/parison";
import { hasRole, type DocumentSummary, type Project } from "@/api/types";
import { changesByDocument, changesPath, getChangesSince, recordVisit, VISIT_HEARTBEAT_MS, type DocumentChanges } from "@/api/visits";
import { PathLimitProblem } from "@/components/pathProblems";
import { invalidate, useResource } from "@/data/resource";
import { DeleteDocument } from "@/editor/explorer/DeleteDocument";
import { useDocumentTitles } from "@/editor/explorer/DocumentName";
import { documentsChanged, neighborTab } from "@/editor/tabs/documentChanges";
import { areaMarker, buildTree, collapsedFor, documentMarker, donePercent, orderedFacets, parseCollapse, progressMarker, setupSignature, type Marker, type TreeNode } from "@/editor/explorer/explorer";
import { FolderAccessDialog } from "@/editor/explorer/FolderAccessDialog";
import { FileInUseDialog, FileUsesDialog, SizeChangeDialog } from "@/editor/explorer/FileUses";
import { HeldDocumentsDialog } from "@/editor/explorer/HeldDocuments";
import { contentsText, DeleteEntriesDialog, DeleteFolderDialog, MoveToDialog, selectionProblemText } from "@/editor/explorer/FolderDialogs";
import { FolderLock, ownAccessLines } from "@/editor/explorer/FolderLock";
import { PresenceAvatars, presenceSentence, useProjectPresence } from "@/editor/presence";
import {
  ancestorsOf,
  buildFolderTree,
  changeProblem,
  chooseLens,
  collapsedForFolders,
  fileSize,
  folderChain,
  isMyWork,
  isWithin,
  LENSES,
  moveProblem,
  nameTakenIn,
  narrowsWork,
  selectionMove,
  subjectKey,
  subjectName,
  subjectPlace,
  type Lens,
  type MoveSubject,
  type NamedEntry,
} from "@/editor/explorer/folderTree";
import { ModuleMark } from "@/editor/explorer/ModuleMark";
import { canCreateIn, NewDocument } from "@/editor/explorer/NewDocument";
import { usePersonSetup } from "@/editor/personSetup";
import { RenameField } from "@/editor/explorer/RenameField";
import { subscribeReveal, takeReveal, type RevealTarget } from "@/editor/reveal";
import { clickIntent, isSelectable, NO_SELECTION, pruneSelection, selectAll, selectOnly, selectRange, toggleKey, topmost, type TreeSelection } from "@/editor/explorer/treeSelection";
import { idList, LENS_KEY, PINS_KEY, useShellPreference } from "@/editor/shellPreference";
import { useSuggestionCounts } from "@/editor/suggestions/useInbox";
import { ProblemMark } from "@/editor/problems/ProblemList";
import { useProblemCounts } from "@/editor/problems/useProblems";
import { filePath } from "@/files/filePlaces";
import { droppedFiles, startUpload } from "@/files/fileTasks";
import { UploadStatus } from "@/files/UploadStatus";
import { moduleLooks } from "@/lib/modules";
import { useDirtyDocuments } from "@/modules/bridge/host";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { useModulePlaces } from "@/routes/project/places/ModulePlace";

/** Where the collapsed nodes of a project are remembered in this browser. */
const COLLAPSED_KEY = "parison.tree.collapsed.";

/** How long typed letters keep adding to one search before a new one starts, in milliseconds. */
const TYPE_AHEAD_MS = 600;

/** How long a row waits to take the focus after it was asked to, in milliseconds, before the request is dropped. */
const PENDING_FOCUS_MS = 5000;

/** How long something dragged rests on a closed folder before the folder opens, in milliseconds. */
const DRAG_OPEN_MS = 700;

/** How far each level of the tree is indented, in pixels: one expander, its gap and half a module tile. */
const INDENT = 26;

/** The key of the row that names a new folder while it is being created. */
const DRAFT_KEY = "draft:folder";

/** The drop target that stands for the top of the project. */
const TOP_TARGET = "top";

/** No changes by others, while they load or when there are none. */
const NO_CHANGES: ReadonlyMap<string, readonly DocumentChanges[]> = new Map();

/** No folders, while they load. */
const NO_FOLDERS: readonly Folder[] = [];

/** No documents, while they load. */
const NO_DOCUMENTS: readonly DocumentSummary[] = [];

/** No files, while they load or when the project keeps none. */
const NO_FILES: readonly ProjectFile[] = [];

/** Nobody else on a document. */
const NO_ONE: readonly LivePerson[] = Object.freeze([]);

/**
 * Reads the collapsed branches of a project that this browser remembers.
 *
 * @param projectId - the project id
 * @returns what is stored, or `null`
 */
function readCollapsed(projectId: string): ReturnType<typeof parseCollapse> {
  try {
    return parseCollapse(window.localStorage.getItem(COLLAPSED_KEY + projectId));
  } catch {
    return null;
  }
}

/**
 * Shows the full name of a row as its tooltip, but only while the name is cut off.
 *
 * @param event - the pointer entering the row
 * @param full - the full name
 */
function titleWhenCut(event: PointerEvent<HTMLElement>, full: string): void {
  const name = event.currentTarget.querySelector<HTMLElement>("[data-name]");
  event.currentTarget.title = name !== null && name.scrollWidth > name.clientWidth ? full : "";
}

/**
 * Tells the server that the person is in the project, now and every few minutes while the page is visible, and reads
 * what other people changed since the person's previous visit.
 *
 * @param projectId - the project
 * @returns the changes of others by document, the person who changed it last first
 */
function useChangesSinceVisit(projectId: string): ReadonlyMap<string, readonly DocumentChanges[]> {
  const [visited, setVisited] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    const visit = (): void => {
      if (document.visibilityState === "visible") {
        recordVisit(projectId, controller.signal).then(
          () => setVisited(true),
          // Without a visit the changes are counted from the last one the server knows; nothing breaks.
          () => setVisited(true),
        );
      }
    };
    visit();
    const timer = window.setInterval(visit, VISIT_HEARTBEAT_MS);
    return () => {
      controller.abort();
      window.clearInterval(timer);
    };
  }, [projectId]);
  const changes = useResource(visited ? changesPath(projectId) : null, () => getChangesSince(projectId));
  return useMemo(() => (changes.data === undefined ? NO_CHANGES : changesByDocument(changes.data)), [changes.data]);
}

/**
 * Tells whether a key press asks for the platform's cut, paste or select all: Ctrl with the letter, or Command on a
 * Mac.
 *
 * @param event - the key press
 * @param letter - `x`, `v`, `a` or `z`
 * @returns `true` for the shortcut
 */
function isShortcut(event: KeyboardEvent<HTMLElement>, letter: "x" | "v" | "a" | "z"): boolean {
  return (event.ctrlKey || event.metaKey) && !event.altKey && !event.shiftKey && event.key.toLowerCase() === letter;
}

/**
 * The name of the platform's main modifier key, for the hints in menus.
 *
 * @param control - the Control key's name as the keyboards of the person's language print it, such as `Strg` in German
 * @returns `⌘` on a Mac, else the Control key's name
 */
function modifierKey(control: string): string {
  return typeof navigator !== "undefined" && /Mac|iPhone|iPad/u.test(navigator.platform) ? "⌘" : control;
}

/**
 * The content of a project in the explorer: the team's folder tree seen through the person's lens, the pinned
 * documents above it, and below it the project's places.
 *
 * @remarks
 * **The tree** is the team's: folders and subfolders anyone who may change the project creates, with documents of any
 * module mixed inside, folders first and then documents, each sorted by name with numbers in order. It follows the tree
 * pattern of WAI-ARIA: one row is in the tab order at a time; the up and down arrows move between visible rows, right
 * opens a folder or steps into it, left closes it or steps out, Home and End jump to the ends, `*` opens every folder
 * beside the current one, and typing letters jumps to the next row whose name starts with them. Enter opens a document,
 * F2 renames the row, Delete deletes it. A click opens a document; a right click (or the context menu key) offers what
 * can be done with the row.
 *
 * **Moving** works by dragging a row onto a folder (or onto the tree's free space for the top), and without dragging:
 * Ctrl+X (⌘X) marks the row to move and Ctrl+V (⌘V) on a folder or on a row inside it moves it there, Escape keeps it
 * where it is; "Move to…" in the row's menu asks for the folder in a dialog. A closed folder opens when something
 * dragged rests on it. A move happens at once and a toast offers to undo it; a move that cannot work (a folder into
 * itself, a name taken there, a folder the person may not change) is refused before the server is asked, with the
 * reason. A refused change is named in plain words: a taken name, a move into itself, a change someone made meanwhile
 * (moves are tried once more on the latest version), the limits on exported paths, something gone.
 *
 * **Selecting several rows** works as in a file manager: folders, documents and files can be selected (the tree is
 * `aria-multiselectable` and each such row carries `aria-selected`). A click or a plain arrow key selects one row, the
 * focus and the selection moving together; Ctrl+click (⌘+click) and Ctrl+Space toggle a row, Shift+click and
 * Shift+Arrow select the range from the anchor in the order shown, Ctrl+A (⌘A) selects every row shown, Ctrl+Arrow
 * moves the focus and leaves the selection, and Escape clears it. The count is said to assistive technology as the
 * selection is built up and shown above the tree with a way to clear it. The document open in the editor becomes the
 * selection when it comes to the front. A selected row's menu, Delete, Ctrl+X and dragging act on the whole selection,
 * without what a selected folder already holds: moving (by dragging, cut and paste, or "Move to…") checks every entry
 * first and names each problem, and moves all of them as one change or none; deleting asks once, naming how many
 * folders, documents and files go, and one undo brings all of them back; pinning pins every selected document, or
 * unpins them when all are pinned. A menu opened on a row outside the selection makes that row the selection.
 *
 * **A folder's lock** says who has access in a hint: on hover, on a tap (touch screens have no hover), and while the
 * folder's row holds the keyboard focus; it stays while the pointer is on it and Escape closes it. Owners and
 * administrators read the teams and people who may see and change the folder, and those of the folders above that
 * limit it too; everyone else learns only that access is limited, that they are among those who see it, whether they
 * may change it and which folders above limit it as well, which their row's description says too.
 *
 * **New folders** are named in place in the folder they go into; **new documents** go into the folder of the row
 * they are asked for from, through the dialog that asks what to create. **Deleting a folder** asks first and offers to
 * keep what is inside (preselected) or delete everything, both undoable from the toast that follows.
 *
 * **The lens** at the head of the tree decides what the tree shows: "My work" (the real folders, only the documents
 * of the person's activities and the folders that lead to them, with a quiet line counting what a folder leaves out,
 * which switches to "Everything" with that folder open), "Everything", or "By type" (content areas and document types,
 * each document with where it is beside its name). "My work" is offered and is where the person starts only when their
 * activities leave out some document type of the project; the lens chosen is kept for the person in the project, on the
 * server. In "Everything" the folders on the way to the person's work start open and the rest closed.
 *
 * In the folders each document carries its module's tile, since documents of every module sit side by side; in "By
 * type" the content area's row carries it. Documents never carry a type suffix.
 *
 * **Markers** count only the person's work: a document outside their activities has none and adds nothing to its
 * folder. At the end of each document's row sits one marker: the most urgent state of its open work within the
 * person's language focus and their chosen queues, with the count and the module's name for it; its tooltip shows the
 * progress per facet. A collapsed folder carries the sum of what it holds. A document someone else changed since the
 * person's last visit shows that person's avatar, one with unsaved changes in this browser a dot in the progress hue.
 * A folder whose access is narrowed carries a lock, and its name says so to assistive technology.
 *
 * **Pinned** documents, the ones onboarding pinned and those the person pins from a row's menu, sit above the tree with
 * where they are; a pin's menu unpins it.
 *
 * The document open in the editor is marked, its folders open and it scrolls into view. After renaming, moving,
 * deleting or creating the focus stays in the tree. Changes are offered only to editors, only where the person may
 * change the folder, and access to folders only to the project's owners and administrators.
 *
 * The places sit apart under their own heading: the project's own (modules, members, languages, export, settings),
 * then those the project's modules add, for the person's role.
 *
 * @param props - the project
 * @returns the tree with its toolbar, the pinned documents and the places
 */
export function ProjectTree({ project }: { project: Project }): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const stateWord = useStateWord();
  const documentId = useMatch("/projects/:projectId/documents/:documentId")?.params.documentId;
  const openFileId = useMatch("/projects/:projectId/files/:fileId")?.params.fileId;
  const documents = useResource(keys.documents(project.id), () => getDocuments(project.id));
  const folderTree = useResource(folderKeys.tree(project.id), () => getFolders(project.id));
  const fileList = useResource(filesKey(project.id), () => getFiles(project.id));
  const modules = useResource(keys.modules, getModules);
  const setup = usePersonSetup(project);
  const [languageFocus] = useWorkingLanguage(project.id);
  const changes = useChangesSinceVisit(project.id);
  const presence = useProjectPresence(project.id);
  const look = moduleLooks(modules.data, i18n.language);
  const titleOf = useDocumentTitles();
  const canEdit = hasRole(project.role, "EDITOR");
  const canManage = hasRole(project.role, "ADMIN");
  const describedBy = useId();
  const mod = modifierKey(t("folders.keyControl"));
  const folders = folderTree.data?.folders ?? NO_FOLDERS;
  const docs = documents.data ?? NO_DOCUMENTS;
  const files = fileList.data ?? NO_FILES;
  // Files share their folder's names with documents and folders.
  const named = useMemo<readonly NamedEntry[]>(() => [...docs, ...files], [docs, files]);
  const canChangeTop = canEdit && folderTree.data?.canChange === true;
  const folderById = useMemo(() => new Map(folders.map((folder) => [folder.id, folder])), [folders]);

  const narrows = narrowsWork(setup, project.modules, modules.data);
  const [storedLens, storeLens] = useShellPreference(project.id, LENS_KEY);
  const lens = chooseLens(storedLens, narrows);
  const [storedPins, storePins] = useShellPreference(project.id, PINS_KEY);
  const pins = useMemo(() => idList(storedPins), [storedPins]);

  const stored = useMemo(() => readCollapsed(project.id), [project.id]);
  const [collapsed, setCollapsed] = useState<Set<string>>(() => new Set(stored?.collapsed ?? []));
  const [appliedSetup, setAppliedSetup] = useState<string | null>(stored?.setup ?? null);
  const [focused, setFocused] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<string | null>(null);
  const [drafting, setDrafting] = useState<{ parent: string | null } | null>(null);
  /** The name typed in the field of a row so far, empty while nothing was changed. */
  const typedName = useRef("");
  const hearName = useCallback((name: string) => {
    typedName.current = name;
  }, []);
  const [kept, setKept] = useState<ReadonlySet<string>>(() => new Set());
  // The replacement's file picker, and the file it replaces while the picker is open.
  const replacePicker = useRef<HTMLInputElement>(null);
  /** The row that takes the focus back when a dialog opened for it closes without changing it. */
  const returnFocusTo = useRef<string | null>(null);
  /** The hidden file input of "Upload files…". */
  const uploadPicker = useRef<HTMLInputElement>(null);
  /** The folder the files picked for an upload go to, and the row that keeps the focus. */
  const uploadingInto = useRef<{ readonly folder: string | null; readonly key: string | null } | null>(null);
  const replacing = useRef<{ readonly file: ProjectFile; readonly key: string } | null>(null);
  const [deleting, setDeleting] = useState<DocumentSummary | null>(null);
  const [deletingFolder, setDeletingFolder] = useState<Folder | null>(null);
  const [moving, setMoving] = useState<{ subjects: readonly MoveSubject[]; from: string } | null>(null);
  /** The entries a deletion of several asks about, without what a chosen folder holds. */
  const [deletingMany, setDeletingMany] = useState<readonly MoveSubject[] | null>(null);
  // The file whose uses the person asked for.
  const [usesOf, setUsesOf] = useState<ProjectFile | null>(null);
  // A deletion refused because documents use its files, with how to delete anyway.
  const [inUse, setInUse] = useState<{ readonly files: readonly FileInUse[]; readonly force: () => void } | null>(null);
  const [held, setHeld] = useState<{ readonly documents: readonly HeldDocument[]; readonly changed: boolean; readonly confirm: (users: readonly string[]) => void } | null>(null);
  // A replacement that changed the size of an image documents show, with the revision it replaced.
  const [resized, setResized] = useState<{ readonly file: ProjectFile; readonly change: SizeChange; readonly previous: number } | null>(null);
  /** The rows selected, and where a range starts. */
  const [selectionState, setSelection] = useState<TreeSelection>(NO_SELECTION);
  /** The folder whose lock shows its hint, and what opened it: the keyboard focus, the pointer resting, or a tap. */
  const [accessTip, setAccessTip] = useState<{ key: string; by: "focus" | "pointer" | "tap" } | null>(null);
  /** Whether the last input was a key rather than a pointer, so a folder's hint opens on keyboard focus only. */
  const keyboardInput = useRef(false);
  const [accessOf, setAccessOf] = useState<Folder | null>(null);
  const [cut, setCut] = useState<{ subjects: readonly MoveSubject[]; keys: readonly string[] } | null>(null);
  const [announcement, setAnnouncement] = useState("");
  const [dragging, setDragging] = useState<{ subjects: readonly MoveSubject[]; keys: readonly string[] } | null>(null);
  const [dropTarget, setDropTarget] = useState<string | null>(null);
  /** The place the dragged row rests on that cannot take it, and why. */
  const [refusedDrop, setRefusedDrop] = useState<{ key: string; reason: string } | null>(null);
  const [creating, setCreating] = useState<{ module: string; type?: string; folder: string | null } | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  /** The folders to open once the lens a folder's "other documents" line asked for applies. */
  const [openAfterLens, setOpenAfterLens] = useState<readonly string[] | null>(null);
  /** A folder or document another part of the page asked the tree to show, until the tree knows its folders. */
  const [revealing, setRevealing] = useState<RevealTarget | null>(null);
  useEffect(() => {
    const take = (): void => {
      const target = takeReveal(project.id);
      if (target !== null) {
        setRevealing(target);
      }
    };
    take();
    return subscribeReveal((request) => {
      if (request.projectId === project.id) {
        take();
      }
    });
  }, [project.id]);
  const rows = useRef(new Map<string, HTMLDivElement>());
  /** A row that takes the focus as soon as it is on screen, and since when it waits, once it had to. */
  const pendingFocus = useRef<{ key: string; since: number | null } | null>(null);
  /** The row the focus returns to when a dialog closes. */
  const afterDialog = useRef<string | null>(null);
  /** The row last scrolled into view for being open in the editor. */
  const scrolledTo = useRef<string | null>(null);
  /** The letters typed so far and when the last one came. */
  const typed = useRef({ text: "", at: 0 });
  /** The folder something dragged rests on, and the timer that opens it. */
  const dragRest = useRef<{ key: string; timer: number } | null>(null);
  /**
   * Where the focus goes when a row's menu closes, if a menu entry decided it: the rename field it opened, for
   * example. The menu would otherwise hand the focus back to its row after the field had taken it.
   */
  const afterMenu = useRef<(() => void) | null>(null);
  /** The row a new document was asked for from, by its menu or its "+"; the focus returns there if none is created. */
  const createFrom = useRef<string | null>(null);

  const all = useMemo(
    () =>
      lens === "type"
        ? buildTree(project.modules, docs, modules.data, i18n.language)
        : buildFolderTree({
            folders,
            documents: docs,
            files,
            language: i18n.language,
            modules: modules.data,
            // The document open in the editor always shows, so a document reached another way is found where it is.
            ...(lens === "mine" ? { shows: (document: DocumentSummary) => isMyWork(document, setup) || document.id === documentId, keep: kept } : {}),
          }),
    [lens, project.modules, docs, files, modules.data, i18n.language, folders, setup, kept, documentId],
  );
  const dirty = useDirtyDocuments(useMemo(() => docs.map((document) => document.id), [docs]));
  // What needs attention in each document, from the project's problems; a document the person cannot see is never listed.
  const problemCounts = useProblemCounts(project.id).byDocument;

  const markers = useMemo(() => {
    const context = { focus: languageFocus, setup, modules: modules.data, language: i18n.language, enabled: project.modules };
    const byKey = new Map<string, Marker | null>();
    for (const node of all) {
      if (node.document !== undefined) {
        // Only the person's work counts; a reader works on nothing and sees how far each document is.
        const marker = !isMyWork(node.document, setup)
          ? null
          : hasRole(project.role, "EDITOR")
            ? documentMarker(node.document, context)
            : progressMarker(node.document, languageFocus, project.modules);
        byKey.set(node.key, marker);
      }
    }
    // Branches sum what they hold, deepest first, so a folder sums its subfolders too.
    for (const node of [...all].reverse()) {
      if (node.branch) {
        const children = all.filter((child) => child.parent === node.key && child.kind !== "others").map((child) => byKey.get(child.key) ?? null);
        byKey.set(node.key, areaMarker(children));
      }
    }
    return byKey;
  }, [all, languageFocus, setup, modules.data, i18n.language, project.modules, project.role]);

  // The person's setup and lens decide which folders start open: once both are known, and again when either changes.
  const signature = `${lens}|${setupSignature(setup)}`;
  const settled = documents.status === "ready" && (lens === "type" || folderTree.status === "ready") && setup !== null;
  if (settled && signature !== appliedSetup) {
    setAppliedSetup(signature);
    const start = lens === "type" ? collapsedFor(all, setup) : lens === "everything" ? collapsedForFolders(all, setup) : new Set<string>();
    // A switch asked for from a folder's "other documents" line opens that folder with everything in it.
    setCollapsed(openAfterLens === null ? start : new Set([...start].filter((key) => !openAfterLens.includes(key))));
    setOpenAfterLens(null);
  }

  useEffect(() => {
    try {
      window.localStorage.setItem(COLLAPSED_KEY + project.id, JSON.stringify({ setup: appliedSetup ?? "all", collapsed: [...collapsed] }));
    } catch {
      // Without storage the tree forgets what was collapsed; it still works.
    }
  }, [collapsed, appliedSetup, project.id]);

  // Views that count the project's work learn of new and deleted documents with the explorer.
  useEffect(() => {
    if (documents.data !== undefined) {
      moduleRuntime().bridge.refreshProjectWork(project.id);
    }
  }, [documents.data, project.id]);

  // The document open in the editor is always visible in the tree.
  const activeKey = documentId !== undefined ? `d:${documentId}` : openFileId !== undefined ? `k:${openFileId}` : null;
  // Reveal the folders of a document when it comes to the front, once; closing them afterwards is the user's choice.
  const [revealed, setRevealed] = useState<string | null>(null);
  const revealKey = `${lens}|${activeKey ?? ""}`;
  if (revealKey !== revealed && all.some((node) => node.key === activeKey)) {
    setRevealed(revealKey);
    const chain = ancestorsOf(activeKey ?? "", all);
    if (chain.some((key) => collapsed.has(key))) {
      setCollapsed(new Set([...collapsed].filter((key) => !chain.includes(key))));
    }
  }

  // After every render: move the focus to a row that asked for it once it exists, and scroll the document that came
  // to the front into view once.
  useEffect(() => {
    const pending = pendingFocus.current;
    if (pending !== null) {
      const element = rows.current.get(pending.key);
      if (element !== undefined) {
        pendingFocus.current = null;
        element.focus();
      } else if (pending.since === null) {
        pending.since = Date.now();
      } else if (Date.now() - pending.since > PENDING_FOCUS_MS) {
        pendingFocus.current = null;
      }
    }
    if (activeKey !== null && activeKey !== scrolledTo.current) {
      const element = rows.current.get(activeKey);
      if (element !== undefined) {
        scrolledTo.current = activeKey;
        element.scrollIntoView({ block: "nearest" });
      }
    }
  });

  useEffect(
    () => () => {
      if (dragRest.current !== null) {
        window.clearTimeout(dragRest.current.timer);
      }
    },
    [],
  );

  // Whether the person works with keys or with a pointer, so a folder's hint opens on keyboard focus only.
  useEffect(() => {
    const keys = (): void => {
      keyboardInput.current = true;
    };
    const pointer = (): void => {
      keyboardInput.current = false;
    };
    window.addEventListener("keydown", keys, true);
    window.addEventListener("pointerdown", pointer, true);
    return () => {
      window.removeEventListener("keydown", keys, true);
      window.removeEventListener("pointerdown", pointer, true);
    };
  }, []);

  // The document that comes to the front in the editor becomes the selection, unless several rows are selected.
  const [selectedFor, setSelectedFor] = useState<string | null>(null);
  if (activeKey !== null && activeKey !== selectedFor && all.some((node) => node.key === activeKey)) {
    setSelectedFor(activeKey);
    if (selectionState.keys.size <= 1) {
      setSelection(selectOnly(activeKey));
    }
  }

  const visible: TreeNode[] = [];
  const hidden = new Set<string>();
  for (const node of all) {
    if (node.parent !== undefined && (hidden.has(node.parent) || collapsed.has(node.parent))) {
      hidden.add(node.key);
      continue;
    }
    visible.push(node);
  }
  if (drafting !== null) {
    // The new folder is named in place, first in the folder it goes into.
    const parentKey = drafting.parent === null ? undefined : `f:${drafting.parent}`;
    const at = parentKey === undefined ? 0 : visible.findIndex((node) => node.key === parentKey) + 1;
    const level = parentKey === undefined ? 1 : (visible[at - 1]?.level ?? 0) + 1;
    if (parentKey === undefined || at > 0) {
      visible.splice(at, 0, { key: DRAFT_KEY, kind: "folder", label: "", level, ...(parentKey === undefined ? {} : { parent: parentKey }), branch: false });
    }
  }
  const current = visible.find((node) => node.key === focused) ?? visible.find((node) => node.key === activeKey) ?? visible[0];
  // What is selected, as far as it is still in the tree; a row inside a closed folder stays selected.
  const nodeByKey = useMemo(() => new Map(all.map((node) => [node.key, node])), [all]);
  const selection = pruneSelection(selectionState, useMemo(() => new Set(nodeByKey.keys()), [nodeByKey]));
  const order = visible.filter((node) => isSelectable(node.key)).map((node) => node.key);

  // Someone else deleted the entry whose name is typed, or the folder a new one goes into: its row and the field are
  // gone, so the name is given back in a message.
  const loaded = documents.data !== undefined && folderTree.data !== undefined && fileList.data !== undefined;
  const fieldGone =
    loaded &&
    ((renaming !== null &&
      !folders.some((folder) => renaming === `f:${folder.id}`) &&
      !docs.some((document) => renaming === `d:${document.id}`) &&
      !files.some((file) => renaming === `k:${file.id}`)) ||
      (drafting !== null && drafting.parent !== null && !folders.some((folder) => folder.id === drafting.parent)));
  const giveBackName = useCallback(
    (name: string): void => {
      toastStore.show({ kind: "error", message: t("folders.nameGivenBack", { name }) });
    },
    [t],
  );
  const [fieldsLost, setFieldsLost] = useState(0);
  if (fieldGone) {
    setRenaming(null);
    setDrafting(null);
    setFieldsLost((count) => count + 1);
  }
  useEffect(() => {
    if (fieldsLost > 0 && typedName.current !== "") {
      giveBackName(typedName.current);
      typedName.current = "";
    }
  }, [fieldsLost, giveBackName]);

  const focus = (key: string | undefined): void => {
    if (key === undefined) {
      return;
    }
    setFocused(key);
    rows.current.get(key)?.focus();
  };
  const focusSoon = (key: string): void => {
    setFocused(key);
    pendingFocus.current = { key, since: null };
  };
  // A picker closed without a choice fires only the element's own cancel event, which React has no prop for; the
  // focus goes back to the file's row.
  useEffect(() => {
    const input = replacePicker.current;
    if (input === null) {
      return undefined;
    }
    const cancel = (): void => {
      const target = replacing.current;
      replacing.current = null;
      if (target !== null) {
        setFocused(target.key);
        pendingFocus.current = { key: target.key, since: null };
      }
    };
    input.addEventListener("cancel", cancel);
    return () => input.removeEventListener("cancel", cancel);
  }, []);
  const toggle = (key: string, open?: boolean): void => {
    setCollapsed((previous) => {
      const next = new Set(previous);
      const shouldOpen = open ?? next.has(key);
      if (shouldOpen) {
        next.delete(key);
      } else {
        next.add(key);
      }
      return next;
    });
  };
  const openFolders = (keysToOpen: readonly string[]): void => {
    setCollapsed((previous) => (keysToOpen.some((key) => previous.has(key)) ? new Set([...previous].filter((key) => !keysToOpen.includes(key))) : previous));
  };
  const openDocument = (document: DocumentSummary): void => {
    void navigate(`/projects/${project.id}/documents/${document.id}`);
  };
  /**
   * Opens a file in its tab: an image with its revisions and uses, any other file with its download.
   *
   * @param file - the file
   * @param section - the part of the file's tab to show first
   */
  const openFile = (file: ProjectFile, section?: "revisions"): void => {
    void navigate(filePath(project.id, file.id, section));
  };
  /**
   * Asks for files to upload into a folder, through the browser's file chooser.
   *
   * @param folder - the folder, `null` for the top
   * @param key - the row that keeps the focus, if any
   */
  const askUpload = (folder: string | null, key: string | null): void => {
    uploadingInto.current = { folder, key };
    const input = uploadPicker.current;
    if (input !== null) {
      input.value = "";
      input.click();
    }
  };
  /**
   * Uploads files into a folder; the explorer shows the progress, and a refusal names the file.
   *
   * @param files - the files
   * @param folder - the folder, `null` for the top
   */
  const upload = (files: readonly File[], folder: string | null): void => {
    if (files.length === 0) {
      return;
    }
    setFailure(null);
    if (folder !== null) {
      openFolders([`f:${folder}`]);
    }
    startUpload(project.id, files, folder, placeName(folder)).then(
      () => treeChanged(),
      () => undefined,
    );
  };
  /**
   * Downloads a file as it was brought in.
   *
   * @param file - the file
   */
  const download = (file: ProjectFile): void => {
    const link = window.document.createElement("a");
    link.href = fileContent(project.id, file);
    link.download = file.name;
    link.rel = "noopener";
    link.click();
  };

  /**
   * Says why a change of the tree failed in plain words, or keeps the error for the generic message.
   *
   * @param reason - what the request failed with
   */
  const fail = (reason: unknown): void => {
    const problem = changeProblem(reason);
    // A refusal beyond the path limits keeps its places, so the message can list them.
    const keep = problem === null || (problem === "path-limit" && (pathLimitRefusal(reason)?.places.length ?? 0) > 0);
    setFailure(keep ? reason : new Error(t(`folders.problem.${problem}`)));
    if (problem === "version-conflict" || problem === "gone") {
      treeChanged();
    }
  };
  const treeChanged = (): void => {
    invalidate(folderKeys.tree(project.id));
    invalidate(filesKey(project.id));
    documentsChanged(project.id);
  };

  /**
   * Finds the folder a row stands in: a folder's own, a document's folder, the top for areas and types.
   *
   * @param node - the row
   * @returns the folder, `null` for the top
   */
  const hereOf = (node: TreeNode | undefined): string | null => {
    if (node === undefined) {
      return null;
    }
    if (node.kind === "folder") {
      return node.folder?.id ?? null;
    }
    if (node.kind === "others") {
      return node.key === "o:" ? null : node.key.slice(2);
    }
    if (node.file !== undefined) {
      return node.file.folder;
    }
    return node.document?.folder ?? null;
  };
  const canChangeIn = (folderId: string | null): boolean => canEdit && (folderId === null ? canChangeTop : folderById.get(folderId)?.canChange === true);
  const subjectOf = (node: TreeNode): MoveSubject | null =>
    node.folder !== undefined
      ? { kind: "folder", folder: node.folder }
      : node.document !== undefined
        ? { kind: "document", document: node.document }
        : node.file !== undefined
          ? { kind: "file", file: node.file }
          : null;
  const changeable = (node: TreeNode): boolean =>
    node.folder !== undefined
      ? canChangeIn(node.folder.parent) && node.folder.canChange
      : node.document !== undefined
        ? canChangeIn(node.document.folder ?? null)
        : node.file !== undefined
          ? canChangeIn(node.file.folder) && node.file.canChange
          : false;
  const placeName = (folderId: string | null): string => (folderId === null ? t("folders.top", { project: project.name }) : (folderById.get(folderId)?.name ?? ""));
  const nameOf = (subject: MoveSubject): string => subjectName(subject, titleOf);
  const keyOf = subjectKey;

  /**
   * Tells whether an action on a row is about the whole selection: the row is selected together with others.
   *
   * @param node - the row
   * @returns `true` when several rows are selected and this is one of them
   */
  const isMulti = (node: TreeNode): boolean => selection.keys.size > 1 && selection.keys.has(node.key);
  /**
   * Finds what an action on a row is about: the selection when the row is part of one, without what a selected folder
   * holds, else the row alone.
   *
   * @param node - the row
   * @returns the entries
   */
  const subjectsFor = (node: TreeNode): MoveSubject[] => {
    const keys = isMulti(node) ? topmost(selection.keys, (key) => ancestorsOf(key, all)) : [node.key];
    return keys.flatMap((key) => {
      const found = nodeByKey.get(key) ?? (key === node.key ? node : undefined);
      const subject = found === undefined ? null : subjectOf(found);
      return subject === null ? [] : [subject];
    });
  };
  /**
   * Tells whether the person may change everything an action on a row is about.
   *
   * @param node - the row
   * @returns `true` when the row, or every selected row with it, can be changed
   */
  const changeableAll = (node: TreeNode): boolean =>
    isMulti(node) ? [...selection.keys].every((key) => { const found = nodeByKey.get(key); return found !== undefined && changeable(found); }) : changeable(node);
  /**
   * Changes the selection, and says the count to assistive technology when the person built it up.
   *
   * @param next - the selection
   * @param announce - whether to say how many are selected now
   */
  const select = (next: TreeSelection, announce: boolean): void => {
    setSelection(next);
    if (announce) {
      setAnnouncement(next.keys.size === 0 ? t("folders.selection.cleared") : t("folders.selection.count", { count: next.keys.size }));
    }
  };
  /**
   * Names an entry for a request about several.
   *
   * @param subject - the entry
   * @param versions - the latest versions by id, after someone changed something meanwhile
   * @returns the reference
   */
  const referenceOf = (subject: MoveSubject, versions?: ReadonlyMap<string, number>): EntryReference => {
    const [entry, id, version] =
      subject.kind === "folder"
        ? (["folder", subject.folder.id, subject.folder.version] as const)
        : subject.kind === "document"
          ? (["document", subject.document.id, subject.document.version] as const)
          : (["file", subject.file.id, subject.file.version] as const);
    return { entry, id, version: versions?.get(id) ?? version };
  };
  /**
   * Reads the latest version of every folder, document and file, for a change of several sent once more.
   *
   * @returns the versions by id
   */
  const latestVersions = async (): Promise<Map<string, number>> => {
    const [tree, fresh, kept] = await Promise.all([getFolders(project.id), getDocuments(project.id), getFiles(project.id)]);
    return new Map<string, number>([...tree.folders, ...fresh, ...kept].map((entry) => [entry.id, entry.version]));
  };
  /**
   * Finds the name of a folder, document or file the person sees.
   *
   * @param id - its id
   * @returns the name, or `null`
   */
  const nameById = (id: string): string | null => folderById.get(id)?.name ?? docs.find((document) => document.id === id)?.name ?? files.find((file) => file.id === id)?.name ?? null;
  /**
   * Says why a change of several failed, naming the entry the server refused when it names one.
   *
   * @param reason - what the request failed with
   */
  const failMany = (reason: unknown): void => {
    const id = refusedEntry(reason);
    const name = id === null ? null : nameById(id);
    const problem = changeProblem(reason);
    if (name === null || problem === null || (problem === "path-limit" && (pathLimitRefusal(reason)?.places.length ?? 0) > 0)) {
      fail(reason);
      return;
    }
    setFailure(new Error(t("folders.selection.problemFor", { name, problem: t(`folders.problem.${problem}`) })));
    if (problem === "version-conflict" || problem === "gone") {
      treeChanged();
    }
  };

  /**
   * Moves several entries into one folder as one change, after checking every one of them, and offers to undo all of
   * it at once. One entry goes the way a single move goes.
   *
   * @param subjects - what moves, without what a moving folder already holds
   * @param target - the folder, `null` for the top
   */
  const moveSubjects = (subjects: readonly MoveSubject[], target: string | null): void => {
    if (subjects.length === 1 && subjects[0] !== undefined) {
      move(subjects[0], target);
      return;
    }
    const checked = selectionMove(subjects, target, folders, named, canChangeTop);
    if (checked.problems.length > 0) {
      const reason = selectionProblemText(checked, placeName(target), titleOf, t);
      setFailure(new Error(reason));
      setAnnouncement(reason);
      return;
    }
    if (checked.moving.length === 0) {
      return;
    }
    setFailure(null);
    const send = (versions?: ReadonlyMap<string, number>): ReturnType<typeof moveEntries> =>
      moveEntries(project.id, checked.moving.map((subject) => ({ ...referenceOf(subject, versions), folder: target })));
    send()
      .catch(async (reason: unknown) => {
        if (changeProblem(reason) !== "version-conflict") {
          throw reason;
        }
        // A move has nothing to merge: on the latest versions it means the same.
        return send(await latestVersions());
      })
      .then(({ moved }) => {
        treeChanged();
        if (target !== null) {
          openFolders([`f:${target}`, ...ancestorsOf(`f:${target}`, all)]);
        }
        const keys = moved.map((entry) => `${entry.entry === "folder" ? "f" : entry.entry === "document" ? "d" : "k"}:${entry.id}`);
        if (keys[0] !== undefined) {
          focusSoon(keys[0]);
          setSelection({ keys: new Set(keys), anchor: keys[0] });
        }
        toastStore.show({
          kind: "info",
          message: t("folders.selection.moved", { count: moved.length, target: placeName(target) }),
          action: {
            label: t("folders.undo"),
            run: () => {
              moveEntries(project.id, moved.map((entry) => ({ entry: entry.entry, id: entry.id, version: entry.version, folder: entry.from })))
                .then(() => {
                  treeChanged();
                  toastStore.show({ kind: "info", message: t("folders.selection.movedBack", { count: moved.length }) });
                })
                .catch(failMany);
            },
          },
        });
      })
      .catch(failMany);
  };

  /**
   * Moves a folder or document into a folder, once more on the latest version when someone changed it meanwhile, and
   * offers to undo it.
   *
   * @param subject - what moves
   * @param target - the folder, `null` for the top
   * @param back - whether this move undoes an earlier one
   */
  const move = (subject: MoveSubject, target: string | null, back = false): void => {
    const problem = moveProblem(subject, target, folders, named, canChangeTop);
    if (problem === "same") {
      return;
    }
    if (problem !== null) {
      setFailure(new Error(t(`folders.moveProblem.${problem}`, { name: nameOf(subject), target: placeName(target) })));
      return;
    }
    setFailure(null);
    const from = subjectPlace(subject);
    const send = (version: number): Promise<MoveSubject> =>
      subject.kind === "folder"
        ? changeFolder(project.id, subject.folder.id, { parent: target }, version).then((folder) => ({ kind: "folder", folder }))
        : subject.kind === "document"
          ? changeDocument(project.id, subject.document.id, { folder: target }, version).then((document) => ({ kind: "document", document }))
          : changeFile(project.id, subject.file.id, { folder: target }, version).then((file) => ({ kind: "file", file }));
    const latest = async (): Promise<number | null> => {
      if (subject.kind === "folder") {
        return (await getFolders(project.id)).folders.find((folder) => folder.id === subject.folder.id)?.version ?? null;
      }
      if (subject.kind === "file") {
        return (await getFiles(project.id)).find((file) => file.id === subject.file.id)?.version ?? null;
      }
      return (await getDocuments(project.id)).find((document) => document.id === subject.document.id)?.version ?? null;
    };
    const version = subject.kind === "folder" ? subject.folder.version : subject.kind === "document" ? subject.document.version : subject.file.version;
    send(version)
      .catch(async (reason: unknown) => {
        if (changeProblem(reason) !== "version-conflict") {
          throw reason;
        }
        // A move has nothing to merge: on the latest version it means the same.
        const fresh = await latest();
        if (fresh === null) {
          throw reason;
        }
        return send(fresh);
      })
      .then((moved) => {
        treeChanged();
        if (target !== null) {
          openFolders([`f:${target}`, ...ancestorsOf(`f:${target}`, all)]);
        }
        focusSoon(keyOf(moved));
        toastStore.show({
          kind: "info",
          message: back ? t("folders.movedBack", { name: nameOf(moved) }) : t("folders.moved", { name: nameOf(moved), target: placeName(target) }),
          ...(back ? {} : { action: { label: t("folders.undo"), run: () => move(moved, from, true) } }),
        });
      })
      .catch(fail);
  };

  const askDelete = (node: TreeNode): void => {
    afterDialog.current = node.key;
    if (isMulti(node)) {
      setDeletingMany(subjectsFor(node));
    } else if (node.document !== undefined) {
      setDeleting(node.document);
    } else if (node.folder !== undefined) {
      setDeletingFolder(node.folder);
    } else if (node.file !== undefined) {
      removeFile(node.file, node.key);
    }
  };
  const askMove = (node: TreeNode): void => {
    const subjects = subjectsFor(node);
    if (subjects.length > 0) {
      afterMenu.current = () => undefined;
      setMoving({ subjects, from: node.key });
    }
  };
  const startCut = (node: TreeNode): void => {
    const subjects = subjectsFor(node);
    if (subjects.length > 0) {
      setCut({ subjects, keys: subjects.map(keyOf) });
      setAnnouncement(cutWords(subjects));
    }
  };
  /**
   * Says what was cut and what comes next.
   *
   * @param subjects - what was cut
   * @returns the sentence
   */
  const cutWords = (subjects: readonly MoveSubject[]): string =>
    subjects.length === 1 && subjects[0] !== undefined
      ? t("folders.cutReady", { name: nameOf(subjects[0]), keys: t("folders.keyPaste", { mod }) })
      : t("folders.selection.cutReady", { count: subjects.length, keys: t("folders.keyPaste", { mod }) });
  /**
   * Says in plain words why entries cannot go to a folder, or nothing when they can or are there already.
   *
   * @param subjects - what moves
   * @param target - the folder, `null` for the top
   * @returns the reason, `"same"` when everything is there already, or `null` when the move may go ahead
   */
  const refusal = (subjects: readonly MoveSubject[], target: string | null): string | null => {
    if (subjects.length === 1 && subjects[0] !== undefined) {
      const problem = moveProblem(subjects[0], target, folders, named, canChangeTop);
      return problem === null || problem === "same" ? problem : t(`folders.moveProblem.${problem}`, { name: nameOf(subjects[0]), target: placeName(target) });
    }
    const checked = selectionMove(subjects, target, folders, named, canChangeTop);
    return checked.moving.length === 0 ? "same" : checked.problems.length === 0 ? null : selectionProblemText(checked, placeName(target), titleOf, t);
  };
  const paste = (node: TreeNode | undefined): void => {
    if (cut === null) {
      return;
    }
    const target = hereOf(node);
    const reason = refusal(cut.subjects, target);
    if (reason !== null && reason !== "same") {
      // A place that cannot take it says why, and what was cut stays cut for another place.
      setFailure(new Error(reason));
      setAnnouncement(reason);
      return;
    }
    const subjects = cut.subjects;
    setCut(null);
    setAnnouncement("");
    moveSubjects(subjects, target);
  };
  const startDraft = (parent: string | null): void => {
    if (parent !== null) {
      openFolders([`f:${parent}`]);
    }
    setDrafting({ parent });
    setRenaming(null);
    afterMenu.current = () => rows.current.get(DRAFT_KEY)?.querySelector<HTMLInputElement>("input[data-rename]")?.focus();
  };
  const finishDraft = (name: string, refocus: boolean): void => {
    const parent = drafting?.parent ?? null;
    setDrafting(null);
    const trimmed = name.trim();
    if (trimmed === "") {
      if (refocus && parent !== null) {
        focusSoon(`f:${parent}`);
      }
      return;
    }
    setFailure(null);
    createFolder(project.id, parent, trimmed)
      .then((created) => {
        setKept((previous) => new Set([...previous, created.id]));
        invalidate(folderKeys.tree(project.id));
        if (refocus) {
          focusSoon(`f:${created.id}`);
        }
      })
      .catch(fail);
  };

  /**
   * Finds the next visible row whose name starts with the letters typed so far, starting after the current row for a
   * new search and at it while a search goes on, so that typing "ab" stays on "Abilities" when "a" found it.
   *
   * @param letter - the letter just typed
   * @param index - where the current row sits among the visible rows
   * @param now - when the letter was typed, in milliseconds
   */
  const typeAhead = (letter: string, index: number, now: number): void => {
    const previous = now - typed.current.at > TYPE_AHEAD_MS ? "" : typed.current.text;
    const text = (previous + letter).toLocaleLowerCase();
    typed.current = { text, at: now };
    // Repeating one letter cycles through the rows that start with it.
    const repeated = [...text].every((character) => character === text[0]);
    const search = repeated ? text.charAt(0) : text;
    const start = repeated || previous === "" ? index + 1 : index;
    for (let offset = 0; offset < visible.length; offset++) {
      const candidate = visible[(start + offset) % visible.length];
      if (candidate !== undefined && candidate.label.toLocaleLowerCase().startsWith(search)) {
        focus(candidate.key);
        return;
      }
    }
  };

  /**
   * Shows everything, with the folder a quiet "other documents" line stood for open, and says so with a toast that
   * goes back to "My work".
   *
   * @param node - the line
   */
  /**
   * Shows a folder or a document another part of the page asked for: the folders on the way open, and the folder's or
   * the document's row takes the focus and, for a document, the selection. In My work a folder without the person's
   * documents shows for the moment; By type has no folders, so the tree turns to Everything.
   *
   * @param target - the folder, or the document in its folder
   */
  const reveal = (target: RevealTarget): void => {
    setRevealing(null);
    const { folderId, documentId } = target;
    if (folderId !== null && !folderById.has(folderId)) {
      return;
    }
    const keysToOpen = folderChain(folderId, folders).map((folder) => `f:${folder.id}`);
    if (folderId !== null && documentId === undefined) {
      setKept((previous) => (previous.has(folderId) ? previous : new Set([...previous, folderId])));
    }
    // A folder itself stays as it is; the way to a document opens up to its own folder.
    const opening = documentId === undefined ? keysToOpen.slice(0, -1) : keysToOpen;
    if (lens === "type") {
      setOpenAfterLens(keysToOpen);
      storeLens("everything");
    } else {
      openFolders(opening);
    }
    if (documentId === undefined) {
      focusSoon(`f:${folderId ?? ""}`);
    } else {
      focusSoon(`d:${documentId}`);
      setSelection(selectOnly(`d:${documentId}`));
    }
  };
  // A request that came before the tree knew its folders is carried out once it does.
  const revealReady = folderTree.status === "ready" ? revealing : null;
  const revealLatest = useRef(reveal);
  useEffect(() => {
    revealLatest.current = reveal;
  });
  useEffect(() => {
    if (revealReady !== null) {
      revealLatest.current(revealReady);
    }
  }, [revealReady]);
  const showOthers = (node: TreeNode): void => {
    const folder = hereOf(node);
    const inside = folders.filter((candidate) => folder === null || isWithin(candidate.id, folder, folders)).map((candidate) => `f:${candidate.id}`);
    const above = folder === null ? [] : ancestorsOf(`f:${folder}`, all);
    setOpenAfterLens([...inside, ...above]);
    storeLens("everything");
    toastStore.show({ kind: "info", message: t("folders.showingEverything"), action: { label: t("folders.backToMine"), run: () => storeLens("mine") } });
    if (folder !== null) {
      focusSoon(`f:${folder}`);
    }
  };

  const onKey = (event: KeyboardEvent<HTMLDivElement>, node: TreeNode): void => {
    if (renaming !== null || node.key === DRAFT_KEY || event.nativeEvent.isComposing) {
      return;
    }
    const index = visible.indexOf(node);
    const expanded = node.branch && !collapsed.has(node.key);
    let handled = true;
    const toggling = event.ctrlKey || event.metaKey;
    /**
     * Moves the focus to a row: with Shift the selection runs from the anchor to it, with Ctrl (Command) it stays as it
     * is, and otherwise the row alone is selected, as the focus moves.
     *
     * @param key - the row, or `undefined` at either end
     */
    const go = (key: string | undefined): void => {
      if (key === undefined) {
        return;
      }
      focus(key);
      if (event.shiftKey) {
        select(selectRange({ keys: selection.keys, anchor: selection.anchor ?? node.key }, key, order), true);
      } else if (!toggling) {
        select(selectOnly(key), false);
      }
    };
    if (event.key === "ContextMenu" || (event.key === "F10" && event.shiftKey)) {
      // The row's menu from the keyboard, the same in every browser: at the row, as a right click would open it.
      const row = event.currentTarget;
      const box = row.getBoundingClientRect();
      row.dispatchEvent(new MouseEvent("contextmenu", { bubbles: true, cancelable: true, button: 2, clientX: box.left + 24, clientY: box.top + box.height / 2 }));
    } else if (isShortcut(event, "z")) {
      // Ctrl+Z (Command+Z) in the tree takes back its last deletion or move, as the Undo of its notice does, while that
      // notice is still there; otherwise it says nothing is there to undo.
      const offered = [...toastStore.getSnapshot()].reverse().find((toast) => toast.action?.label === t("folders.undo"));
      if (offered?.action === undefined) {
        toastStore.show({ kind: "info", message: t("folders.nothingToUndo", { keys: `${mod}+Z` }) });
      } else {
        toastStore.dismiss(offered.id);
        offered.action.run();
      }
    } else if (isShortcut(event, "a")) {
      select(selectAll(order, node.key), true);
    } else if (event.key === " " && toggling && !event.altKey) {
      select(toggleKey(selection, node.key), true);
    } else if (isShortcut(event, "x")) {
      if (lens !== "type" && changeableAll(node)) {
        startCut(node);
      }
    } else if (isShortcut(event, "v")) {
      if (lens !== "type") {
        paste(node);
      }
    } else {
      switch (event.key) {
        case "ArrowDown":
          go(visible[index + 1]?.key);
          break;
        case "ArrowUp":
          go(visible[index - 1]?.key);
          break;
        case "Home":
          go(visible[0]?.key);
          break;
        case "End":
          go(visible.at(-1)?.key);
          break;
        case "ArrowRight":
          if (node.branch && !expanded) {
            toggle(node.key, true);
          } else if (node.branch) {
            focus(visible[index + 1]?.key);
          }
          break;
        case "ArrowLeft":
          if (expanded) {
            toggle(node.key, false);
          } else {
            focus(node.parent);
          }
          break;
        case "Enter":
        case " ":
          if (node.document !== undefined) {
            openDocument(node.document);
          } else if (node.file !== undefined) {
            openFile(node.file);
          } else if (node.kind === "others") {
            showOthers(node);
          } else {
            toggle(node.key);
          }
          break;
        case "*": {
          const siblings = all.filter((other) => other.parent === node.parent && other.branch).map((other) => other.key);
          setCollapsed((previous) => new Set([...previous].filter((key) => !siblings.includes(key))));
          break;
        }
        case "F2":
          if (changeable(node)) {
            setRenaming(node.key);
          }
          break;
        case "Delete":
          if (changeableAll(node)) {
            askDelete(node);
          }
          break;
        case "Escape":
          // Escape closes a folder's hint first, then lets go of what was cut, then of the selection and of the last
          // refusal's message.
          handled = accessTip !== null || cut !== null || failure !== null || selection.keys.size > 0;
          if (accessTip !== null) {
            setAccessTip(null);
          } else if (cut !== null) {
            const only = cut.subjects.length === 1 ? cut.subjects[0] : undefined;
            setAnnouncement(only === undefined ? t("folders.selection.cutDropped", { count: cut.subjects.length }) : t("folders.cutDropped", { name: nameOf(only) }));
            setCut(null);
            setFailure(null);
          } else {
            if (selection.keys.size > 0) {
              select(NO_SELECTION, true);
            }
            setFailure(null);
          }
          break;
        default:
          // Type-ahead takes printable keys, except "?", which opens the key sheet everywhere, the tree included.
          handled = event.key.length === 1 && event.key.trim() !== "" && event.key !== "?" && !event.ctrlKey && !event.metaKey && !event.altKey;
          if (handled) {
            typeAhead(event.key, index, event.timeStamp);
          }
      }
    }
    if (handled) {
      event.preventDefault();
    }
  };

  const startRename = (key: string): void => {
    setRenaming(key);
    afterMenu.current = () => rows.current.get(key)?.querySelector<HTMLInputElement>("input[data-rename]")?.focus();
  };
  const rename = (node: TreeNode, name: string, refocus: boolean): void => {
    setRenaming(null);
    if (refocus) {
      focusSoon(node.key);
    }
    const trimmed = name.trim();
    if (trimmed === "" || trimmed === node.label) {
      return;
    }
    setFailure(null);
    const request =
      node.folder !== undefined
        ? changeFolder(project.id, node.folder.id, { name: trimmed }, node.folder.version)
        : node.document !== undefined
          ? changeDocument(project.id, node.document.id, { name: trimmed }, node.document.version)
          : node.file !== undefined
            ? changeFile(project.id, node.file.id, { name: trimmed }, node.file.version)
            : null;
    request?.then(treeChanged).catch((reason: unknown) => {
      if (changeProblem(reason) === "gone") {
        giveBackName(trimmed);
      }
      fail(reason);
    });
  };
  /**
   * Deletes a file into the trash, with undo, as every other entry: when documents use it, the dialog that lists them
   * comes first, and only an owner or administrator may go on from there; otherwise a question names what happens.
   *
   * @param file - the file
   * @param key - its row, which takes the focus back when the person keeps the file
   */
  const removeFile = (file: ProjectFile, key: string): void => {
    const subject: MoveSubject = { kind: "file", file };
    // The list of users comes first only when every one is known; otherwise the server's refusal names them.
    const known = documents.status === "ready" && file.usedBy.every((id) => docs.some((candidate) => candidate.id === id));
    if (file.usedBy.length > 0 && !known) {
      removeMany([subject]);
      return;
    }
    if (file.usedBy.length > 0) {
      const documents = file.usedBy.flatMap((id) => {
        const document = docs.find((candidate) => candidate.id === id);
        return document === undefined
          ? []
          : [{ id, module: document.module, type: document.type, name: document.name, folder: document.folder ?? null, location: document.location ?? "" }];
      });
      returnFocusTo.current = key;
      setInUse({ files: [{ id: file.id, name: file.name, documents, inTrash: false }], force: () => removeMany([subject], true) });
      return;
    }
    void moduleRuntime()
      .bridge.confirm({
        title: t("folders.file.deleteTitle", { name: file.name }),
        description: t("folders.file.deleteTrashText"),
        confirmLabel: t("folders.file.deleteConfirm"),
        destructive: true,
      })
      .then((confirmed) => {
        if (!confirmed) {
          focusSoon(key);
          return;
        }
        removeMany([subject]);
      });
  };
  /**
   * Shows a deletion refused because documents use its files, or hands any other failure on.
   *
   * @param reason - what the deletion failed with
   * @param force - deletes anyway
   * @param otherwise - handles any other failure
   */
  const refusedInUse = (reason: unknown, force: () => void, otherwise: (reason: unknown) => void): void => {
    const files = filesInUse(reason);
    if (files === null) {
      otherwise(reason);
      return;
    }
    setInUse({ files, force });
  };
  /**
   * Shows a deletion refused because other documents are built on one it would take, or hands any other failure on.
   *
   * @param reason - what the deletion failed with
   * @param changed - whether the person agreed to an earlier list
   * @param confirm - deletes once the named documents took over what they were given
   * @param otherwise - handles any other failure
   */
  const refusedHeld = (reason: unknown, changed: boolean, confirm: (users: readonly string[]) => void, otherwise: (reason: unknown) => void): void => {
    const documents = documentsInUse(reason);
    if (documents === null) {
      otherwise(reason);
      return;
    }
    setHeld({ documents, changed, confirm });
  };
  /**
   * Says what an undo brought back beside the entries themselves: new numbers in names, and values taken over.
   *
   * @param restored - the undo's answer
   * @returns the sentences, without the empty ones
   */
  const restoredNotes = (restored: EntriesRestored): readonly string[] => [
    ...(restored.renamed === 0 ? [] : [t("folders.deleteFolder.renamed", { count: restored.renamed })]),
    ...(restored.kept === 0 ? [] : [t("folders.held.kept", { count: restored.kept })]),
  ];
  /**
   * Opens a document a dialog names, in the editor.
   *
   * @param id - the document's id
   */
  const openById = (id: string): void => {
    const document = docs.find((candidate) => candidate.id === id);
    if (document !== undefined) {
      openDocument(document);
      return;
    }
    void navigate(`/projects/${project.id}/documents/${id}`);
  };
  /**
   * Brings back the revision a replacement replaced, as a new revision.
   *
   * @param file - the file as the replacement left it
   * @param previous - the revision it showed before
   */
  const undoReplacement = (file: ProjectFile, previous: number): void => {
    setResized(null);
    restoreFileRevision(project.id, file.id, previous, file.version)
      .then((restored) => {
        treeChanged();
        toastStore.show({ kind: "success", message: t("folders.file.undone", { name: restored.name }) });
      })
      .catch(fail);
  };
  /**
   * Replaces a file's content with one the person picks; the file keeps its name and place, and the earlier revision
   * stays on the server.
   *
   * @param file - the file
   * @param key - its row, which keeps the focus
   */
  const replace = (file: ProjectFile, key: string): void => {
    replacing.current = { file, key };
    const input = replacePicker.current;
    if (input !== null) {
      input.value = "";
      input.click();
    }
  };
  /**
   * Sends the content picked for a replacement.
   *
   * @param picked - the picked content, or none when the person canceled
   */
  const replacePicked = (picked: File | undefined): void => {
    const target = replacing.current;
    replacing.current = null;
    if (target === null) {
      return;
    }
    focusSoon(target.key);
    if (picked === undefined) {
      return;
    }
    setFailure(null);
    replaceFile(project.id, target.file.id, picked, target.file.version)
      .then((replaced) => {
        treeChanged();
        const change = replaced.sizeChange ?? null;
        if (change !== null) {
          // Documents draw from this image; the person checks them, or takes the replacement back.
          setResized({ file: replaced, change, previous: target.file.revision });
          return;
        }
        toastStore.show({ kind: "info", message: t("folders.file.replaced", { name: replaced.name }) });
      })
      .catch(fail);
  };
  const remove = (document: DocumentSummary): void => {
    // The focus goes to the row that takes the deleted one's place: the next one in its folder, else the one above.
    const index = visible.findIndex((node) => node.key === `d:${document.id}`);
    const below = visible[index + 1];
    afterDialog.current = (below?.parent === visible[index]?.parent ? below?.key : visible[index - 1]?.key) ?? null;
    setDeleting(null);
    setFailure(null);
    // The version read goes along, so a save someone else made meanwhile refuses the deletion, and it can be undone.
    const back = afterDialog.current;
    const run = (confirmed?: readonly string[]): void => {
      const entry = { entry: "document", id: document.id, version: document.version } as const;
      (confirmed === undefined ? deleteEntries(project.id, [entry]) : deleteEntries(project.id, [entry], false, confirmed))
        .then((deleted) => {
          if (documentId === document.id) {
            // The editor shows the neighboring tab, as closing the document's tab would.
            const existing = new Set(docs.map((other) => other.id).filter((id) => id !== document.id));
            const next = neighborTab(project.id, document.id, existing);
            void navigate(next === null ? `/projects/${project.id}` : `/projects/${project.id}/documents/${next}`);
          }
          // The rows are drawn anew once the deletion is through; the focus stays on the row that took the deleted one's
          // place, so the next key, Ctrl+Z among them, reaches the tree and not the page.
          if (back !== null) {
            focusSoon(back);
          }
          documentsChanged(project.id);
          moduleRuntime().bridge.refreshProjectLanguages(project.id);
          toastStore.show({
            kind: "info",
            // One document is named, so the person reads which one went.
            message: t("folders.deletedDocument", { name: titleOf(document) }),
            action: {
              label: t("folders.undo"),
              run: () => {
                undoEntryDeletion(project.id, deleted.deletion)
                  .then((restored) => {
                    treeChanged();
                    moduleRuntime().bridge.refreshProjectLanguages(project.id);
                    focusSoon(`d:${document.id}`);
                    toastStore.show({
                      kind: "success",
                      message: [t("folders.restoredDocument", { name: titleOf(document) }), ...restoredNotes(restored)].join(" "),
                    });
                  })
                  .catch(fail);
              },
            },
          });
        })
        .catch((reason: unknown) => {
          returnFocusTo.current = `d:${document.id}`;
          refusedHeld(reason, confirmed !== undefined, run, fail);
        });
    };
    run();
  };
  const removeFolder = (folder: Folder, mode: FolderDeleteMode): void => {
    const key = `f:${folder.id}`;
    const index = visible.findIndex((node) => node.key === key);
    afterDialog.current = mode === "KEEP" ? (folder.parent === null ? (visible[index + 1]?.key ?? visible[index - 1]?.key ?? null) : `f:${folder.parent}`) : (visible[index - 1]?.key ?? null);
    setDeletingFolder(null);
    setFailure(null);
    const parent = folder.parent === null ? t("folders.top", { project: project.name }) : (folderById.get(folder.parent)?.name ?? "");
    const openInside = documentId !== undefined && docs.some((document) => document.id === documentId && isWithin(document.folder ?? null, folder.id, folders));
    const run = (force: boolean): void => {
      deleteFolder(project.id, folder.id, mode, folder.version, force)
        .then((deleted) => {
          if (mode === "EVERYTHING" && openInside) {
            void navigate(`/projects/${project.id}`);
          }
          treeChanged();
          moduleRuntime().bridge.refreshProjectLanguages(project.id);
          const emptied = deleted.documents === 0 && deleted.folders === 0;
          const message = emptied
            ? t("folders.deleteFolder.deletedEmpty", { name: folder.name })
            : mode === "KEEP"
              ? [t("folders.deleteFolder.deleted", { name: folder.name, parent }), deleted.renamed.length === 0 ? "" : t("folders.deleteFolder.renamed", { count: deleted.renamed.length })].join(" ").trim()
              : t("folders.deleteFolder.deletedAll", { name: folder.name });
          toastStore.show({
            kind: "info",
            message,
            action: {
              label: t("folders.undo"),
              run: () => {
                undoFolderDeletion(project.id, deleted.deletion)
                  .then((restored) => {
                    treeChanged();
                    focusSoon(`f:${restored.folder.id}`);
                    const keptRenamed = restored.kept.filter((entry) => entry.why === "RENAMED").length;
                    const keptMoved = restored.kept.length - keptRenamed;
                    toastStore.show({
                      kind: "success",
                      message: [
                        restored.renamed ? t("folders.deleteFolder.restoredRenamed", { name: restored.folder.name }) : t("folders.deleteFolder.restored", { name: restored.folder.name }),
                        keptRenamed === 0 ? "" : t("folders.deleteFolder.keptRenamed", { count: keptRenamed }),
                        keptMoved === 0 ? "" : t("folders.deleteFolder.keptMoved", { count: keptMoved }),
                        restored.notListed === 0 ? "" : t("folders.deleteFolder.notListed", { count: restored.notListed }),
                      ].join(" ").trim(),
                    });
                  })
                  .catch(fail);
              },
            },
          });
        })
        .catch((reason: unknown) =>
          refusedInUse(reason, () => run(true), (other) =>
            refusedHeld(other, false, (confirmed) => removeMany([{ kind: "folder", folder }], force, confirmed), fail)));
    };
    run(false);
  };

  const pinned = pins.map((id) => docs.find((document) => document.id === id)).filter((document): document is DocumentSummary => document !== undefined);
  const togglePin = (document: DocumentSummary): void => {
    storePins(pins.includes(document.id) ? pins.filter((id) => id !== document.id) : [...pins, document.id]);
  };
  /**
   * Pins several documents, or unpins them when every one of them is pinned already.
   *
   * @param documents - the documents
   */
  const pinAll = (documents: readonly DocumentSummary[]): void => {
    const ids = documents.map((document) => document.id);
    storePins(ids.every((id) => pins.includes(id)) ? pins.filter((id) => !ids.includes(id)) : [...pins, ...ids.filter((id) => !pins.includes(id))]);
  };

  /**
   * Deletes several entries as one deletion after the person confirmed, and offers to undo all of it at once.
   *
   * @param subjects - what goes, without what a chosen folder holds
   * @param forced - deletes files that documents use, as an owner or administrator chose to
   * @param agreed - the documents built on what goes that the person agreed to, once they were asked
   */
  const removeMany = (subjects: readonly MoveSubject[], forced: boolean = false, agreed?: readonly string[]): void => {
    setDeletingMany(null);
    setFailure(null);
    const keys = new Set(subjects.map(keyOf));
    const first = visible.findIndex((node) => keys.has(node.key));
    afterDialog.current = visible.slice(0, Math.max(first, 0)).reverse().find((node) => !keys.has(node.key) && !ancestorsOf(node.key, all).some((key) => keys.has(key)))?.key
      ?? visible.find((node, index) => index > first && !keys.has(node.key) && !ancestorsOf(node.key, all).some((key) => keys.has(key)))?.key
      ?? null;
    // The open tab, a document's or a file's, goes when what it shows goes, alone or with a folder.
    const openFile = openFileId === undefined ? undefined : fileList.data?.find((file) => file.id === openFileId);
    const openGone = subjects.some((subject) => {
      if (subject.kind === "document") {
        return subject.document.id === documentId;
      }
      if (subject.kind === "file") {
        return subject.file.id === openFileId;
      }
      return (
        (documentId !== undefined && docs.some((document) => document.id === documentId && isWithin(document.folder ?? null, subject.folder.id, folders)))
        || (openFile !== undefined && isWithin(openFile.folder, subject.folder.id, folders))
      );
    });
    // Both answers of the person go along, whichever question came first, so the second one never asks the first again.
    const run = (force: boolean, confirmed?: readonly string[]): void => {
      const entries = subjects.map((subject) => referenceOf(subject));
      (confirmed === undefined ? deleteEntries(project.id, entries, force) : deleteEntries(project.id, entries, force, confirmed))
        .then((deleted) => {
          if (openGone) {
            void navigate(`/projects/${project.id}`);
          }
          setSelection(NO_SELECTION);
          treeChanged();
          moduleRuntime().bridge.refreshProjectLanguages(project.id);
          const what = contentsText(deleted, t, i18n.language);
          toastStore.show({
            kind: "info",
            message: t("folders.deleteMany.deleted", { what }),
            action: {
              label: t("folders.undo"),
              run: () => {
                undoEntryDeletion(project.id, deleted.deletion)
                  .then((restored) => {
                    treeChanged();
                    moduleRuntime().bridge.refreshProjectLanguages(project.id);
                    toastStore.show({
                      kind: "success",
                      message: [t("folders.deleteMany.restored", { what: contentsText(restored, t, i18n.language) }), ...restoredNotes(restored)].join(" "),
                    });
                  })
                  .catch(failMany);
              },
            },
          });
        })
        .catch((reason: unknown) =>
          refusedInUse(reason, () => run(true, confirmed), (other) =>
            refusedHeld(other, confirmed !== undefined, (users) => run(force, users), failMany)));
    };
    run(forced, agreed);
  };

  // Dragging: a row onto a folder, or onto the tree's free space for the top.
  const dropTargetOf = (node: TreeNode | null): string | null => (node === null ? null : node.kind === "folder" ? (node.folder?.id ?? null) : hereOf(node));
  const targetKey = (folderId: string | null): string => (folderId === null ? TOP_TARGET : `f:${folderId}`);
  const onDragOver = (event: DragEvent<HTMLElement>, node: TreeNode | null): void => {
    if (dragging === null) {
      filesOver(event, node);
      return;
    }
    event.stopPropagation();
    const target = dropTargetOf(node);
    const key = targetKey(target);
    const reason = refusal(dragging.subjects, target);
    if (reason !== null) {
      event.dataTransfer.dropEffect = "none";
      setDropTarget(null);
      // A place that cannot take it says why, on the row and once to assistive technology. Where it already is, it
      // simply stays: that is no refusal worth a word.
      if (reason === "same") {
        if (refusedDrop !== null) {
          setRefusedDrop(null);
        }
      } else if (refusedDrop?.key !== key) {
        setRefusedDrop({ key, reason });
        setAnnouncement(reason);
      }
      return;
    }
    event.preventDefault();
    event.dataTransfer.dropEffect = "move";
    if (refusedDrop !== null) {
      setRefusedDrop(null);
    }
    setDropTarget(key);
    // A closed folder opens when something rests on it.
    if (node?.kind === "folder" && node.branch && collapsed.has(node.key) && dragRest.current?.key !== node.key) {
      if (dragRest.current !== null) {
        window.clearTimeout(dragRest.current.timer);
      }
      const opening = node.key;
      dragRest.current = { key: opening, timer: window.setTimeout(() => toggle(opening, true), DRAG_OPEN_MS) };
    }
  };
  /**
   * Marks the folder that files dragged in from the system would go to, or says why they cannot go there.
   *
   * @param event - the drag event
   * @param node - the row under the pointer, `null` for the free space
   */
  const filesOver = (event: DragEvent<HTMLElement>, node: TreeNode | null): void => {
    if (!event.dataTransfer.types.includes("Files")) {
      return;
    }
    // Always taken here, also where refused: a drop the page does not take makes the browser open the file instead.
    event.preventDefault();
    event.stopPropagation();
    const target = dropTargetOf(node);
    const key = targetKey(target);
    if (lens === "type" || !canChangeIn(target)) {
      event.dataTransfer.dropEffect = "none";
      setDropTarget(null);
      if (refusedDrop?.key !== key) {
        const sentence = lens === "type" ? t("files.upload.notInTypes") : t("files.upload.cannotHere", { folder: placeName(target) });
        setRefusedDrop({ key, reason: sentence });
        setAnnouncement(sentence);
      }
      return;
    }
    event.dataTransfer.dropEffect = "copy";
    if (refusedDrop !== null) {
      setRefusedDrop(null);
    }
    if (dropTarget !== key) {
      setDropTarget(key);
      setAnnouncement(t("files.upload.dropHere", { folder: placeName(target) }));
    }
    if (node?.kind === "folder" && node.branch && collapsed.has(node.key) && dragRest.current?.key !== node.key) {
      if (dragRest.current !== null) {
        window.clearTimeout(dragRest.current.timer);
      }
      const opening = node.key;
      dragRest.current = { key: opening, timer: window.setTimeout(() => toggle(opening, true), DRAG_OPEN_MS) };
    }
  };
  const onDrop = (event: DragEvent<HTMLElement>, node: TreeNode | null): void => {
    event.preventDefault();
    event.stopPropagation();
    if (dragging === null && event.dataTransfer.types.includes("Files")) {
      const target = dropTargetOf(node);
      endDrag();
      setAnnouncement("");
      if (lens !== "type" && canChangeIn(target)) {
        const { files, folders: skipped } = droppedFiles(event.dataTransfer);
        if (skipped > 0) {
          toastStore.show({ kind: "info", message: t("files.upload.foldersSkipped", { count: skipped }) });
        }
        upload(files, target);
      }
      return;
    }
    const subjects = dragging?.subjects;
    endDrag();
    if (subjects !== undefined) {
      moveSubjects(subjects, dropTargetOf(node));
    }
  };
  const endDrag = (): void => {
    // A drag that ends anywhere leaves nothing behind it: no mark, and no sentence about a drop that is over.
    if (dragging !== null) {
      setAnnouncement("");
    }
    setDragging(null);
    setDropTarget(null);
    setRefusedDrop(null);
    if (dragRest.current !== null) {
      window.clearTimeout(dragRest.current.timer);
      dragRest.current = null;
    }
  };

  const loadedModule = (project.modules.find((id) => canCreateIn(project, modules.data, id)) ?? null);
  const empty = documents.status === "ready" && project.modules.length === 0 && docs.length === 0 && folders.length === 0;
  // The toolbar creates in the folder of the row the person last worked on, else at the top.
  const anchor = visible.find((node) => node.key === focused) ?? visible.find((node) => node.key === activeKey);
  const currentFolder = lens === "type" ? null : hereOf(anchor);
  const newDocumentFolder = canChangeIn(currentFolder) ? currentFolder : null;
  const newFolderParent = lens === "type" ? null : canChangeIn(currentFolder) ? currentFolder : canChangeTop ? null : undefined;
  // An upload from the toolbar goes where the open tab is, the place the person looks at, else where new folders go.
  const openNode = visible.find((node) => node.key === activeKey) ?? all.find((node) => node.key === activeKey);
  const openFolder = openNode === undefined ? undefined : hereOf(openNode);
  const uploadFolder = openFolder !== undefined && canChangeIn(openFolder) ? openFolder : (newFolderParent ?? null);
  const loading = documents.status === "loading" || (lens !== "type" && folderTree.status === "loading");

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex h-8 shrink-0 items-center justify-between gap-1 pr-1.5 pl-1.5">
        <h2 className="sr-only">{t("editor.contentHeading")}</h2>
        <LensMenu lens={lens} narrows={narrows} onChange={(next) => storeLens(next)} />
        <div className="flex shrink-0">
          {canEdit && loadedModule !== null ? (
            <ToolButton
              icon={FilePlus2}
              label={newDocumentFolder === null ? t("editor.newDocument") : t("editor.newDocumentIn", { folder: placeName(newDocumentFolder) })}
              onClick={() => {
                createFrom.current = anchor?.key ?? null;
                setCreating({ module: loadedModule, folder: newDocumentFolder });
              }}
            />
          ) : null}
          {canEdit && newFolderParent !== undefined ? (
            <ToolButton
              icon={Upload}
              label={uploadFolder === null ? t("files.upload.command") : t("files.upload.commandIn", { folder: placeName(uploadFolder) })}
              onClick={() => askUpload(uploadFolder, anchor?.key ?? null)}
            />
          ) : null}
          {canEdit && newFolderParent !== undefined ? (
            <ToolButton
              icon={FolderPlus}
              label={newFolderParent === null ? t("folders.newFolder") : t("folders.newFolderIn", { folder: placeName(newFolderParent) })}
              onClick={() => startDraft(newFolderParent)}
            />
          ) : null}
          {all.some((node) => node.branch) ? (
            <ToolButton
              icon={ChevronsDownUp}
              label={t("editor.collapseAll")}
              onClick={() => {
                setCollapsed(new Set(all.filter((node) => node.branch).map((node) => node.key)));
                setFocused(all[0]?.key ?? null);
              }}
            />
          ) : null}
        </div>
      </div>
      <p aria-live="polite" className="sr-only">
        {announcement}
      </p>
      {selection.keys.size < 2 ? null : (
        // How many are selected, and a way out that needs no key; the live region says the count as it changes.
        <div data-selection-bar="" className="mx-3 mb-1.5 flex h-7 items-center justify-between gap-2 border-b border-border/70 text-caption">
          <span className="flex min-w-0 items-center gap-1.5 text-text-secondary">
            <ListChecks aria-hidden className="size-3.5 shrink-0" />
            <span className="figures truncate">{t("folders.selection.count", { count: selection.keys.size })}</span>
          </span>
          <Tooltip content={t("folders.selection.clear")} side="bottom">
            <button
              type="button"
              aria-label={t("folders.selection.clear")}
              onClick={() => {
                select(NO_SELECTION, true);
                rows.current.get(current?.key ?? "")?.focus();
              }}
              className="inline-flex size-6 items-center justify-center rounded-[6px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
            >
              <X aria-hidden className="size-3.5" />
            </button>
          </Tooltip>
        </div>
      )}
      {cut === null ? null : (
        // What was cut and what comes next, for everyone who sees the screen; the live region has said it already.
        <p aria-hidden data-cut-note="" className="mx-3 mb-2 text-caption text-pretty text-text-secondary">
          {cutWords(cut.subjects)}
        </p>
      )}
      <UploadStatus projectId={project.id} className="mx-3 mb-2" />
      {failure === null ? null : (
        <div className="px-3 pb-2">
          <TreeFailure error={failure} />
        </div>
      )}
      {documents.status === "error" ? (
        <div className="px-3 pb-2">
          <ErrorMessage error={documents.error} onRetry={() => invalidate(keys.documents(project.id))} />
        </div>
      ) : null}
      {folderTree.status === "error" && lens !== "type" ? (
        <div className="px-3 pb-2">
          <ErrorMessage error={folderTree.error} onRetry={() => invalidate(folderKeys.tree(project.id))} />
        </div>
      ) : null}
      <div className="min-h-0 flex-1 overflow-y-auto pb-3">
        {pinned.length === 0 ? null : (
          <PinnedGroup
            documents={pinned}
            activeId={documentId}
            onOpen={openDocument}
            onUnpin={togglePin}
            topWord={t("folders.atTop")}
          />
        )}
        {empty ? (
          <p className="mx-3 mb-1.5 text-ui text-text-secondary">
            {t("editor.emptyTree")}
            {/* Only admins and owners choose modules; everyone else would land on a page they can only read. */}
            {canManage ? (
              <>
                {" "}
                <Link
                  to={`/projects/${project.id}/modules`}
                  className="rounded-[4px] font-medium whitespace-nowrap text-accent-text underline-offset-2 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {t("editor.emptyTreeAction")}
                </Link>
              </>
            ) : null}
          </p>
        ) : null}
        <input
          ref={uploadPicker}
          type="file"
          multiple
          hidden
          tabIndex={-1}
          aria-hidden
          data-upload-picker=""
          onChange={(event) => {
            const target = uploadingInto.current;
            uploadingInto.current = null;
            const picked = [...(event.currentTarget.files ?? [])];
            if (target !== null) {
              if (target.key !== null) {
                focusSoon(target.key);
              }
              upload(picked, target.folder);
            }
          }}
        />
        <input
          ref={replacePicker}
          type="file"
          hidden
          tabIndex={-1}
          aria-hidden
          data-replace-picker=""
          onChange={(event) => replacePicked(event.currentTarget.files?.[0])}
        />
        {loading ? (
          <TreeSkeleton label={t("editor.loadingTree")} />
        ) : (
          <div
            role="tree"
            aria-multiselectable="true"
            aria-label={t("editor.contentsOf", { project: project.name })}
            onDragOver={(event) => onDragOver(event, null)}
            onDragLeave={(event) => {
              // Files from the system leave no drag end behind them; leaving the tree ends their mark.
              const outside = dragging === null && !event.currentTarget.contains(event.relatedTarget as Node | null);
              if (event.currentTarget === event.target || outside) {
                setDropTarget(null);
                setRefusedDrop(null);
              }
            }}
            onDrop={(event) => onDrop(event, null)}
            className={cn("min-h-12 rounded-[9px]", dropTarget === TOP_TARGET && "ring-2 ring-ring ring-inset")}
          >
            {visible.map((node) => {
              if (node.key === DRAFT_KEY) {
                return (
                  <div
                    key={node.key}
                    ref={(element) => {
                      if (element === null) {
                        rows.current.delete(node.key);
                      } else {
                        rows.current.set(node.key, element);
                      }
                    }}
                    role="treeitem"
                    aria-level={node.level}
                    aria-selected={false}
                    tabIndex={-1}
                    className="relative mx-1.5 flex h-7 items-center gap-1.5 rounded-[7px] pr-2 text-ui"
                    style={{ paddingInlineStart: 4 + (node.level - 1) * INDENT }}
                  >
                    <span aria-hidden className="w-3.5 shrink-0" />
                    <FolderClosed aria-hidden className="size-4 shrink-0 text-muted-foreground" />
                    <RenameField
                      id={DRAFT_KEY}
                      initial=""
                      label={drafting?.parent === null || drafting === null ? t("folders.folderName") : t("folders.newFolderIn", { folder: placeName(drafting.parent) })}
                      taken={(name) => nameTakenIn(name, drafting?.parent ?? null, folders, named)}
                      onDone={finishDraft}
                      onCancel={(refocus) => finishDraft("", refocus)}
                      onTyped={hearName}
                    />
                  </div>
                );
              }
              const moduleLook = look(node.module ?? "", node.document?.type);
              const expanded = node.branch ? !collapsed.has(node.key) : undefined;
              const active = node.key === activeKey;
              const isFolder = node.kind === "folder" || node.kind === "module" || node.kind === "type";
              const marker = node.kind === "document" || expanded !== true ? (markers.get(node.key) ?? null) : null;
              const changedBy = node.document === undefined ? undefined : (changes.get(node.document.id)?.[0]?.user ?? undefined);
              const entryId = node.document?.id ?? node.file?.id;
              const peopleHere = entryId === undefined ? NO_ONE : (presence.get(entryId) ?? NO_ONE);
              const hereSentence = presenceSentence(t, i18n.language, peopleHere);
              const unsaved = node.document !== undefined && dirty.has(node.document.id);
              const facets = node.document === undefined ? [] : orderedFacets(node.document.progress, languageFocus);
              const restricted = node.folder !== undefined && (node.folder.viewRestricted || node.folder.changeRestricted);
              const locked = node.folder !== undefined && canEdit && !node.folder.canChange;
              const canChange = changeable(node);
              const here = hereOf(node);
              const canCreateHere = canEdit && lens !== "type" && canChangeIn(here);
              const createModule = lens === "type" ? (node.module !== undefined && canEdit && canChangeTop && canCreateIn(project, modules.data, node.module) ? node.module : null) : canCreateHere ? loadedModule : null;
              const location = lens === "type" && node.document !== undefined ? (node.document.location ?? "") : "";
              // A turned-off module's documents stay where the team put them, readable but not changeable.
              const moduleOff = node.document !== undefined && !project.modules.includes(node.document.module);
              const breakdown = facets
                .map((facet) =>
                  t("editor.facetProgress", {
                    name: facet.kind === "LANGUAGE" ? languageName(facet.id, i18n.language) : facet.id,
                    done: facet.done,
                    total: facet.total,
                  }),
                )
                .join(t("common.listSeparator"));
              const selected = selection.keys.has(node.key);
              // Someone who may not read the rules hears what the lock's hint says; owners and administrators hear the
              // short form and find the names in the hint and in the access dialog.
              const accessWords =
                !restricted || node.folder === undefined
                  ? ""
                  : canManage
                    ? node.folder.viewRestricted
                      ? t("folders.viewRestricted")
                      : t("folders.changeRestricted")
                    : [t("folders.tip.heading"), ...ownAccessLines(node.folder, folders, t)].join(t("common.listSeparator"));
              const description = [
                hereSentence,
                breakdown,
                accessWords,
                locked ? t("folders.readOnlyFolder") : "",
                moduleOff ? t("folders.moduleOff", { name: moduleLook.name }) : "",
                node.file === undefined ? "" : fileDescription(node.file, t, i18n.language),
                location,
              ]
                .filter((part) => part !== "")
                .join(t("common.listSeparator"));
              const siblings = visible.filter((other) => other.parent === node.parent && other.key !== DRAFT_KEY);
              const draggable = lens !== "type" && changeableAll(node) && renaming === null;
              const row = (
                <div
                  ref={(element) => {
                    if (element === null) {
                      rows.current.delete(node.key);
                    } else {
                      rows.current.set(node.key, element);
                    }
                  }}
                  role="treeitem"
                  aria-level={node.level}
                  aria-expanded={expanded}
                  aria-selected={isSelectable(node.key) ? selected : undefined}
                  aria-current={active ? "page" : undefined}
                  aria-describedby={description === "" ? undefined : `${describedBy}-${node.key}`}
                  aria-setsize={siblings.length}
                  aria-posinset={siblings.indexOf(node) + 1}
                  aria-keyshortcuts={canChange && lens !== "type" ? "F2 Delete Control+X" : undefined}
                  tabIndex={node.key === current?.key ? 0 : -1}
                  draggable={draggable}
                  onDragStart={(event) => {
                    // A selected row drags the whole selection with it.
                    const subjects = subjectsFor(node);
                    if (subjects.length === 0 || !draggable) {
                      event.preventDefault();
                      return;
                    }
                    event.dataTransfer.effectAllowed = "move";
                    event.dataTransfer.setData("text/plain", subjects.map(nameOf).join("\n"));
                    setFailure(null);
                    setAccessTip(null);
                    setDragging({ subjects, keys: subjects.map(keyOf) });
                    setAnnouncement(subjects.length === 1 ? t("folders.dragging", { name: node.label }) : t("folders.selection.dragging", { count: subjects.length }));
                  }}
                  onDragEnd={endDrag}
                  onDragOver={(event) => onDragOver(event, node)}
                  onDrop={(event) => onDrop(event, node)}
                  onFocus={() => {
                    setFocused(node.key);
                    // A folder whose access is limited says who has access while the keyboard is on it.
                    if (keyboardInput.current && restricted) {
                      setAccessTip({ key: node.key, by: "focus" });
                    } else if (accessTip?.by === "focus") {
                      setAccessTip(null);
                    }
                  }}
                  onBlur={() => {
                    if (accessTip?.by === "focus" && accessTip.key === node.key) {
                      setAccessTip(null);
                    }
                  }}
                  onContextMenu={() => {
                    // A menu on a row outside the selection is about that row alone, so it becomes the selection.
                    if (isSelectable(node.key) && !selection.keys.has(node.key)) {
                      select(selectOnly(node.key), false);
                    }
                  }}
                  onKeyDown={(event) => onKey(event, node)}
                  onPointerEnter={(event) => titleWhenCut(event, node.label)}
                  onClick={(event) => {
                    setFocused(node.key);
                    setFailure(null);
                    const intent = isSelectable(node.key) ? clickIntent(event) : "only";
                    if (intent === "range") {
                      select(selectRange({ keys: selection.keys, anchor: selection.anchor ?? current?.key ?? node.key }, node.key, order), true);
                      return;
                    }
                    if (intent === "toggle") {
                      select(toggleKey(selection, node.key), true);
                      return;
                    }
                    if (isSelectable(node.key)) {
                      select(selectOnly(node.key), selection.keys.size > 1);
                    }
                    if (node.document !== undefined) {
                      openDocument(node.document);
                    } else if (node.file !== undefined) {
                      openFile(node.file);
                    } else if (node.kind === "others") {
                      showOthers(node);
                    } else {
                      toggle(node.key);
                    }
                  }}
                  className={cn(
                    "group relative mx-1.5 flex h-7 cursor-default items-center gap-1.5 rounded-[7px] pr-2 text-ui outline-none select-none",
                    "focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset",
                    selected ? "bg-glass-selected text-foreground" : "text-foreground hover:bg-glass-hover",
                    active && "font-medium",
                    node.kind === "module" && "font-medium",
                    node.kind === "module" && node.key !== all[0]?.key && "mt-1",
                    (node.kind === "others" || moduleOff) && "text-text-secondary",
                    createModule !== null && isFolder && "pr-1",
                    cut?.keys.includes(node.key) === true && "opacity-55",
                    dragging?.keys.includes(node.key) === true && "opacity-55",
                    dropTarget !== null && dropTarget === node.key && "bg-glass-selected ring-2 ring-ring ring-inset",
                  )}
                  style={{ paddingInlineStart: 4 + (node.level - 1) * INDENT }}
                >
                  {Array.from({ length: Math.max(0, node.level - 1) }, (_, depth) => (
                    <span key={depth} aria-hidden className="absolute inset-y-0 w-px bg-border/70" style={{ insetInlineStart: 4 + 14 + 6 + 10 + depth * INDENT }} />
                  ))}
                  {node.branch ? (
                    <ChevronRight
                      aria-hidden
                      className={cn("size-3.5 shrink-0 text-muted-foreground transition-transform motion-reduce:transition-none rtl:-scale-x-100", expanded && "rotate-90 rtl:-rotate-90")}
                    />
                  ) : (
                    <span aria-hidden className="w-3.5 shrink-0" />
                  )}
                  {/* In the folders, documents of every module sit side by side; the tile says which kind each one is. */}
                  {node.kind === "module" || (node.kind === "document" && lens !== "type") ? <ModuleMark icon={moduleLook.icon} color={moduleLook.color} /> : null}
                  {node.kind === "type" || node.kind === "folder" ? <TypeFolder open={expanded === true} /> : null}
                  {node.file !== undefined ? <FileThumb projectId={project.id} file={node.file} /> : null}
                  {renaming === node.key && (node.document !== undefined || node.folder !== undefined || node.file !== undefined) ? (
                    <RenameField
                      id={node.key}
                      initial={node.label}
                      taken={(name) => nameTakenIn(name, node.folder !== undefined ? node.folder.parent : hereOf(node), folders, named, node.folder?.id ?? node.document?.id ?? node.file?.id)}
                      onDone={(name, refocus) => rename(node, name, refocus)}
                      onCancel={(refocus) => {
                        setRenaming(null);
                        if (refocus) {
                          focusSoon(node.key);
                        }
                      }}
                      onTyped={hearName}
                    />
                  ) : node.kind === "others" ? (
                    <span data-name className="min-w-0 flex-1 truncate text-caption">
                      {[
                        (node.others ?? 0) > 0 ? t("folders.others", { count: node.others ?? 0 }) : "",
                        (node.otherFiles ?? 0) > 0 ? t("folders.otherFiles", { count: node.otherFiles ?? 0 }) : "",
                      ]
                        .filter((part) => part !== "")
                        .join(t("common.listSeparator"))}
                    </span>
                  ) : (
                    <span data-name className="flex min-w-0 flex-1 items-baseline gap-1.5">
                      <span className="min-w-0 shrink truncate">{node.label}</span>
                      {location === "" ? null : (
                        <span aria-hidden className="min-w-0 flex-1 truncate text-caption font-normal text-muted-foreground">
                          {location}
                        </span>
                      )}
                    </span>
                  )}
                  {node.file !== undefined && node.file.revisions > 1 ? (
                    <span aria-hidden data-revisions="" className="hidden shrink-0 text-caption tabular-nums text-muted-foreground group-hover:inline group-focus:inline">
                      {t("folders.file.revisions", { count: node.file.revisions })}
                    </span>
                  ) : null}
                  {moduleOff ? (
                    <span aria-hidden title={t("folders.moduleOff", { name: moduleLook.name })} className="shrink-0 text-caption text-muted-foreground">
                      {t("folders.readOnly")}
                    </span>
                  ) : null}
                  {refusedDrop?.key === node.key ? (
                    // The live region says the reason; the row shows it with a mark and a word.
                    <span aria-hidden title={refusedDrop.reason} data-refused-drop="" className="flex shrink-0 items-center gap-1 text-caption text-state-problem-text">
                      <Ban className="size-3.5" />
                      {t("folders.dropRefused")}
                    </span>
                  ) : null}
                  {description === "" ? null : (
                    <span id={`${describedBy}-${node.key}`} className="sr-only">
                      {description}
                    </span>
                  )}
                  {restricted && node.folder !== undefined ? (
                    <FolderLock
                      projectId={project.id}
                      folder={node.folder}
                      folders={folders}
                      exempt={canManage}
                      open={accessTip?.key === node.key && dragging === null}
                      onOpenChange={(open) => setAccessTip(open ? { key: node.key, by: accessTip?.key === node.key ? accessTip.by : "pointer" } : null)}
                    />
                  ) : null}
                  {createModule !== null && isFolder && renaming === null ? (
                    // A pointer shortcut only: inside a tree row a button would be a control nested in a control, so
                    // assistive technology does not see it; the row's menu and the toolbar offer the same.
                    <button
                      type="button"
                      tabIndex={-1}
                      aria-hidden
                      aria-label={t("editor.newDocumentIn", { folder: node.label })}
                      title={t("editor.newDocumentIn", { folder: node.label })}
                      onClick={(event) => {
                        event.stopPropagation();
                        createFrom.current = node.key;
                        setCreating({ module: createModule, ...(node.type === undefined ? {} : { type: node.type }), folder: lens === "type" ? null : here });
                      }}
                      className={
                        "inline-flex size-6 shrink-0 items-center justify-center rounded-[6px] text-muted-foreground opacity-0 outline-none "
                        + "group-hover:opacity-100 group-focus-visible:opacity-100 hover:bg-glass-hover hover:text-foreground"
                      }
                    >
                      <Plus aria-hidden className="size-4" />
                    </button>
                  ) : null}
                  <PresenceAvatars people={peopleHere} title={hereSentence} />
                  {changedBy === undefined || changedBy === null ? null : (
                    <span role="img" aria-label={t("editor.changedSince", { name: changedBy.displayName })} title={t("editor.changedSince", { name: changedBy.displayName })} className="shrink-0">
                      <Avatar person={changedBy} className="size-6 text-caption" />
                    </span>
                  )}
                  <ProblemMark counts={node.document === undefined ? undefined : problemCounts.get(node.document.id)} />
                  {unsaved ? (
                    <span role="img" aria-label={t("editor.unsavedHere")} title={t("editor.unsavedHere")} className="inline-flex size-4 shrink-0 items-center justify-center">
                      <span aria-hidden className="size-2 rounded-full bg-state-progress forced-colors:bg-[CanvasText]" />
                    </span>
                  ) : null}
                  {marker === null ? null : (
                    <MarkerWithBreakdown
                      marker={marker}
                      facets={facets.map((facet) => ({
                        key: `${facet.kind}:${facet.id}`,
                        name: facet.kind === "LANGUAGE" ? languageName(facet.id, i18n.language) : facet.id,
                        done: facet.done,
                        total: facet.total,
                        breakdown: facet.breakdown,
                      }))}
                      doneWord={stateWord("DONE")}
                    />
                  )}
                </div>
              );
              const folderLens = lens !== "type";
              const pinnedHere = node.document !== undefined && pins.includes(node.document.id);
              const entries: ReactElement[] = [];
              const multi = isMulti(node);
              if (multi) {
                // A menu on a selected row is about the whole selection.
                const chosen = subjectsFor(node);
                const chosenDocuments = [...selection.keys].flatMap((key) => {
                  const found = nodeByKey.get(key)?.document;
                  return found === undefined ? [] : [found];
                });
                const allChangeable = changeableAll(node);
                if (chosenDocuments.length > 0) {
                  const allPinned = chosenDocuments.every((document) => pins.includes(document.id));
                  entries.push(
                    <MenuItem key="pin" onSelect={() => pinAll(chosenDocuments)}>
                      {allPinned ? t("folders.selection.unpin", { count: chosenDocuments.length }) : t("folders.selection.pin", { count: chosenDocuments.length })}
                    </MenuItem>,
                  );
                }
                if (allChangeable && folderLens) {
                  entries.push(<ContextMenu.Separator key="sep-change" className="my-1 h-px bg-border" />);
                  entries.push(<MenuItem key="move" onSelect={() => askMove(node)}>{t("folders.moveTo")}</MenuItem>);
                  entries.push(
                    <MenuItem key="cut" onSelect={() => startCut(node)} hint={t("folders.keyCut", { mod })}>
                      {t("folders.cut")}
                    </MenuItem>,
                  );
                }
                if (allChangeable) {
                  entries.push(<ContextMenu.Separator key="sep-delete" className="my-1 h-px bg-border" />);
                  entries.push(
                    <MenuItem key="delete" onSelect={() => askDelete(node)} hint={t("editor.keyDelete")} danger>
                      {t("folders.selection.delete", { count: chosen.length })}
                    </MenuItem>,
                  );
                }
              } else {
                if (node.document !== undefined) {
                  const document = node.document;
                  entries.push(<MenuItem key="open" onSelect={() => openDocument(document)}>{t("editor.open")}</MenuItem>);
                  entries.push(<MenuItem key="pin" onSelect={() => togglePin(document)}>{pinnedHere ? t("folders.unpin") : t("folders.pin")}</MenuItem>);
                  entries.push(<ContextMenu.Separator key="sep-new" className="my-1 h-px bg-border" />);
                }
                if (node.file !== undefined) {
                  const file = node.file;
                  entries.push(<MenuItem key="open" onSelect={() => openFile(file)}>{t("editor.open")}</MenuItem>);
                  if (file.revisions > 1) {
                    entries.push(<MenuItem key="revisions" onSelect={() => openFile(file, "revisions")}>{t("files.view.revisionsCommand")}</MenuItem>);
                  }
                  entries.push(<MenuItem key="download" onSelect={() => download(file)}>{t("folders.file.download")}</MenuItem>);
                  const usesKey = node.key;
                  entries.push(
                    <MenuItem
                      key="uses"
                      onSelect={() => {
                        afterMenu.current = () => undefined;
                        returnFocusTo.current = usesKey;
                        setUsesOf(file);
                      }}
                    >
                      {t("folders.file.usedIn")}
                    </MenuItem>,
                  );
                  if (file.canChange) {
                    const key = node.key;
                    entries.push(<MenuItem key="replace" onSelect={() => replace(file, key)}>{t("folders.file.replace")}</MenuItem>);
                  }
                  // What is done to the file stands apart from what is added beside it.
                  entries.push(<ContextMenu.Separator key="sep-file" className="my-1 h-px bg-border" />);
                }
                if (createModule !== null && node.kind !== "others") {
                  entries.push(
                    <MenuItem
                      key="new-document"
                      onSelect={() => {
                        createFrom.current = node.key;
                        afterMenu.current = () => undefined;
                        setCreating({ module: createModule, ...(node.type === undefined ? {} : { type: node.type }), folder: folderLens ? here : null });
                      }}
                    >
                      {folderLens ? (node.document === undefined ? t("folders.newDocumentHere") : here === null ? t("folders.newDocumentAtTop") : t("editor.newDocumentIn", { folder: placeName(here) })) : t("editor.newDocument")}
                    </MenuItem>,
                  );
                }
                if (folderLens && canCreateHere && node.kind !== "others" && node.document === undefined) {
                  const key = node.key;
                  entries.push(
                    <MenuItem key="upload" onSelect={() => askUpload(here, key)}>
                      {here === null ? t("files.upload.commandMenuTop") : t("files.upload.commandMenu")}
                    </MenuItem>,
                  );
                }
                if (folderLens && canCreateHere && node.kind !== "others") {
                  entries.push(<MenuItem key="new-folder" onSelect={() => startDraft(here)}>{node.document === undefined ? t("folders.newFolderHere") : here === null ? t("folders.newFolderAtTop") : t("folders.newFolderIn", { folder: placeName(here) })}</MenuItem>);
                }
                if (canChange) {
                  entries.push(<ContextMenu.Separator key="sep-change" className="my-1 h-px bg-border" />);
                  entries.push(
                    <MenuItem key="rename" onSelect={() => startRename(node.key)} hint="F2">
                      {t("editor.rename")}
                    </MenuItem>,
                  );
                  if (folderLens) {
                    entries.push(<MenuItem key="move" onSelect={() => askMove(node)}>{t("folders.moveTo")}</MenuItem>);
                    entries.push(
                      <MenuItem key="cut" onSelect={() => startCut(node)} hint={t("folders.keyCut", { mod })}>
                        {t("folders.cut")}
                      </MenuItem>,
                    );
                  }
                }
                if (folderLens && cut !== null && !cut.keys.includes(node.key) && canChangeIn(here) && node.kind !== "others") {
                  entries.push(
                    <MenuItem key="paste" onSelect={() => paste(node)} hint={t("folders.keyPaste", { mod })}>
                      {cut.subjects.length === 1 && cut.subjects[0] !== undefined ? t("folders.pasteInto", { name: nameOf(cut.subjects[0]) }) : t("folders.selection.pasteInto", { count: cut.subjects.length })}
                    </MenuItem>,
                  );
                }
                if (canManage && node.folder !== undefined) {
                  const folder = node.folder;
                  entries.push(<ContextMenu.Separator key="sep-access" className="my-1 h-px bg-border" />);
                  entries.push(
                    <MenuItem
                      key="access"
                      onSelect={() => {
                        afterMenu.current = () => undefined;
                        afterDialog.current = node.key;
                        setAccessOf(folder);
                      }}
                    >
                      {t("folders.access")}
                    </MenuItem>,
                  );
                }
                if (canChange) {
                  entries.push(<ContextMenu.Separator key="sep-delete" className="my-1 h-px bg-border" />);
                  entries.push(
                    <MenuItem key="delete" onSelect={() => askDelete(node)} hint={t("editor.keyDelete")} danger>
                      {t("editor.delete")}
                    </MenuItem>,
                  );
                }
              }
              // A menu never starts or ends with a line, nor has two in a row.
              const line = (entry: ReactElement | undefined): boolean => entry?.key?.toString().startsWith("sep") === true;
              const menu = entries.filter((entry, index) => !line(entry) || (index > 0 && !line(entries[index - 1]) && entries.slice(index + 1).some((after) => !line(after))));
              entries.splice(0, entries.length, ...menu.filter((entry, index) => !(line(entry) && index === 0)));
              if (entries.length === 0) {
                return <div key={node.key}>{row}</div>;
              }
              return (
                <ContextMenu.Root key={node.key}>
                  <ContextMenu.Trigger asChild>{row}</ContextMenu.Trigger>
                  <ContextMenu.Portal>
                    <ContextMenu.Content
                      className={cn(MENU_CONTENT, "min-w-48")}
                      onCloseAutoFocus={(event) => {
                        const next = afterMenu.current;
                        afterMenu.current = null;
                        if (next !== null) {
                          event.preventDefault();
                          next();
                        }
                      }}
                    >
                      {entries}
                    </ContextMenu.Content>
                  </ContextMenu.Portal>
                </ContextMenu.Root>
              );
            })}
          </div>
        )}
        <ProjectPlaces project={project} />
      </div>

      {creating === null ? null : (
        <NewDocument
          project={project}
          modules={modules.data}
          documents={docs as DocumentSummary[]}
          folder={creating.folder}
          folders={folders}
          initialModule={creating.module}
          {...(creating.type === undefined ? {} : { initialType: creating.type })}
          onClose={() => setCreating(null)}
          onReturnFocus={() => {
            const from = createFrom.current;
            createFrom.current = null;
            // A new document takes the focus once its row is there; otherwise the row the dialog came from does.
            if (pendingFocus.current !== null) {
              return true;
            }
            if (from !== null && rows.current.has(from)) {
              focus(from);
              return true;
            }
            return false;
          }}
          onCreated={(id) => {
            const folder = creating.folder;
            setCreating(null);
            if (folder !== null) {
              openFolders([`f:${folder}`, ...ancestorsOf(`f:${folder}`, all)]);
            }
            focusSoon(`d:${id}`);
            moduleRuntime().bridge.refreshProjectLanguages(project.id);
            void navigate(`/projects/${project.id}/documents/${id}`);
          }}
          onOpen={(id) => {
            // The document the project holds once is already in the tree: open it where it is.
            setCreating(null);
            openFolders(ancestorsOf(`d:${id}`, all));
            focusSoon(`d:${id}`);
            void navigate(`/projects/${project.id}/documents/${id}`);
          }}
        />
      )}

      {moving === null ? null : (
        <MoveToDialog
          subjects={moving.subjects}
          projectName={project.name}
          folders={folders}
          documents={named}
          canChangeTop={canChangeTop}
          onClose={() => {
            const from = moving.from;
            setMoving(null);
            focusSoon(from);
          }}
          onMove={(target) => {
            const subjects = moving.subjects;
            setMoving(null);
            moveSubjects(subjects, target);
          }}
        />
      )}

      {deletingMany === null ? null : (
        <DeleteEntriesDialog
          projectId={project.id}
          subjects={deletingMany}
          onConfirm={() => removeMany(deletingMany)}
          onClose={() => setDeletingMany(null)}
          onReturnFocus={() => {
            const key = afterDialog.current;
            afterDialog.current = null;
            if (key !== null) {
              focusSoon(key);
              return rows.current.has(key);
            }
            return false;
          }}
        />
      )}

      {usesOf === null ? null : <FileUsesDialog
          projectId={project.id}
          file={usesOf}
          onOpen={(id) => {
            returnFocusTo.current = null;
            openById(id);
          }}
          onClose={() => {
            setUsesOf(null);
            const back = returnFocusTo.current;
            returnFocusTo.current = null;
            if (back !== null) {
              focusSoon(back);
            }
          }}
        />}

      {inUse === null ? null : (
        <FileInUseDialog
          files={inUse.files}
          canForce={canManage}
          onForce={() => {
            const force = inUse.force;
            setInUse(null);
            force();
          }}
          onOpen={openById}
          onClose={() => {
            setInUse(null);
            const back = returnFocusTo.current;
            returnFocusTo.current = null;
            if (back !== null) {
              focusSoon(back);
            }
          }}
        />
      )}

      {held === null ? null : (
        <HeldDocumentsDialog
          held={held.documents}
          changed={held.changed}
          onConfirm={(users) => {
            const { confirm } = held;
            setHeld(null);
            confirm(users);
          }}
          onOpen={openById}
          onClose={() => {
            setHeld(null);
            const back = returnFocusTo.current;
            returnFocusTo.current = null;
            if (back !== null) {
              focusSoon(back);
            }
          }}
        />
      )}

      {resized === null ? null : (
        <SizeChangeDialog
          projectId={project.id}
          file={resized.file}
          change={resized.change}
          previous={resized.previous}
          restoredFrom={null}
          onUndo={() => undoReplacement(resized.file, resized.previous)}
          onOpen={openById}
          onClose={() => setResized(null)}
        />
      )}

      {deletingFolder === null ? null : (
        <DeleteFolderDialog
          projectId={project.id}
          projectName={project.name}
          folder={deletingFolder}
          folders={folders}
          onConfirm={(mode) => removeFolder(deletingFolder, mode)}
          onClose={() => setDeletingFolder(null)}
          onReturnFocus={() => {
            const key = afterDialog.current;
            afterDialog.current = null;
            if (key !== null) {
              focusSoon(key);
              return rows.current.has(key);
            }
            return false;
          }}
        />
      )}

      {accessOf === null ? null : (
        <FolderAccessDialog
          projectId={project.id}
          folder={accessOf}
          onClose={() => {
            setAccessOf(null);
            const key = afterDialog.current;
            afterDialog.current = null;
            if (key !== null) {
              focusSoon(key);
            }
          }}
        />
      )}

      <DeleteDocument
        document={deleting}
        modules={modules.data}
        onConfirm={remove}
        onClose={() => setDeleting(null)}
        onReturnFocus={() => {
          const key = afterDialog.current;
          afterDialog.current = null;
          if (key !== null && rows.current.has(key)) {
            focus(key);
            return true;
          }
          return false;
        }}
      />
    </div>
  );
}

/**
 * The lens at the head of the tree: what it shows, as a menu of the lenses with what each one is for.
 *
 * @remarks
 * The button names the lens in use, so the head of the tree says what the person is looking at. "My work" is listed
 * only when it narrows something for the person.
 *
 * @param props - the lens in use, whether "My work" narrows anything, and what choosing does
 * @returns the menu
 */
function LensMenu({ lens, narrows, onChange }: { lens: Lens; narrows: boolean; onChange: (lens: Lens) => void }): ReactElement {
  const { t } = useTranslation();
  const name = t(`folders.lens.${lens}`);
  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger
        aria-label={t("folders.lens.button", { lens: name })}
        className={
          "flex h-7 min-w-0 items-center gap-1 rounded-[7px] px-1.5 text-caption text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground "
          + "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover"
        }
      >
        <span className="truncate">{name}</span>
        <SideChevron side="bottom" className="size-3.5 shrink-0" />
      </DropdownMenu.Trigger>
      <DropdownMenu.Content side="bottom" align="start" className="min-w-64">
        <DropdownMenu.Label>{t("folders.lens.heading")}</DropdownMenu.Label>
        <DropdownMenu.RadioGroup value={lens} onValueChange={(value) => onChange(value as Lens)}>
          {LENSES.filter((candidate) => candidate !== "mine" || narrows).map((candidate) => (
            <DropdownMenu.RadioItem key={candidate} value={candidate} textValue={t(`folders.lens.${candidate}`)} className="h-auto min-h-7 py-1.5">
              <span className="flex flex-col">
                <span>{t(`folders.lens.${candidate}`)}</span>
                <span className="text-caption text-muted-foreground">{t(`folders.lens.${candidate}Hint`)}</span>
              </span>
            </DropdownMenu.RadioItem>
          ))}
        </DropdownMenu.RadioGroup>
      </DropdownMenu.Content>
    </DropdownMenu.Root>
  );
}

/**
 * The person's pinned documents above the tree, each with where it is, a document four folders deep at hand.
 *
 * @remarks
 * Plain buttons in a labeled list rather than tree rows: a pin is a shortcut to a document, not part of the tree's
 * structure. The document open in the editor is marked as the current page. A pin's menu unpins it.
 *
 * @param props - the pinned documents, the open document, what opening and unpinning do, and the words for the top
 * @returns the group
 */
function PinnedGroup({
  documents,
  activeId,
  onOpen,
  onUnpin,
  topWord,
}: {
  documents: readonly DocumentSummary[];
  activeId: string | undefined;
  onOpen: (document: DocumentSummary) => void;
  onUnpin: (document: DocumentSummary) => void;
  topWord: string;
}): ReactElement {
  const { t } = useTranslation();
  const titleOf = useDocumentTitles();
  const heading = useId();
  return (
    <section aria-labelledby={heading} className="mb-2">
      <h3 id={heading} className="flex h-7 items-center gap-1.5 px-3 text-caption text-muted-foreground">
        <Pin aria-hidden className="size-3.5" />
        {t("folders.pinned")}
      </h3>
      <ul>
        {documents.map((document) => {
          const active = document.id === activeId;
          return (
            <li key={document.id}>
              <ContextMenu.Root>
                <ContextMenu.Trigger asChild>
                  <button
                    type="button"
                    aria-current={active ? "page" : undefined}
                    onClick={() => onOpen(document)}
                    className={cn(
                      "mx-1.5 flex h-7 w-[calc(100%-0.75rem)] min-w-0 items-baseline gap-1.5 rounded-[7px] px-2 pt-[5px] text-start text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset",
                      active ? "bg-glass-selected font-medium text-foreground" : "text-foreground hover:bg-glass-hover",
                    )}
                  >
                    <span className="min-w-0 shrink truncate">{titleOf(document)}</span>
                    <span className="min-w-0 flex-1 truncate text-caption font-normal text-muted-foreground">{document.location === undefined || document.location === "" ? topWord : document.location}</span>
                  </button>
                </ContextMenu.Trigger>
                <ContextMenu.Portal>
                  <ContextMenu.Content className={cn(MENU_CONTENT, "min-w-40")}>
                    <MenuItem onSelect={() => onOpen(document)}>{t("editor.open")}</MenuItem>
                    <MenuItem onSelect={() => onUnpin(document)}>{t("folders.unpin")}</MenuItem>
                  </ContextMenu.Content>
                </ContextMenu.Portal>
              </ContextMenu.Root>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * One progress facet as the marker's tooltip shows it.
 */
interface FacetLine {
  /** Identifies the facet. */
  readonly key: string;
  /** The facet's name: a language in the interface language, or the module's name for it. */
  readonly name: string;
  /** How many pieces are done. */
  readonly done: number;
  /** How many pieces there are. */
  readonly total: number;
  /** How many are in each state, when the module reports it. */
  readonly breakdown?: Partial<Record<"MISSING" | "IN_PROGRESS" | "ATTENTION" | "PROBLEM" | "DONE", number>>;
}

/**
 * A row's marker, with the document's progress per facet as its tooltip: a small stacked bar per facet, the person's
 * language first.
 *
 * @remarks
 * The marker is the icon and count in its state's text color and names its state and count for assistive
 * technology; the tooltip repeats the facets that the row's description already gives in words. A reader's marker
 * is the share done in quiet figures, or the done check once complete, and the tooltip leads with the share.
 *
 * @param props - the marker, the facets and the kit's word for done
 * @returns the marker
 */
function MarkerWithBreakdown({ marker, facets, doneWord }: { marker: Marker; facets: readonly FacetLine[]; doneWord: string }): ReactElement {
  const { t, i18n } = useTranslation();
  const complete = marker.kind === "done" || (marker.kind === "progress" && marker.done >= marker.total);
  const share = marker.kind === "progress" ? t("editor.shareDone", { percent: donePercent(marker.done, marker.total, i18n.language) }) : null;
  const mark =
    complete ? (
      <span role="img" aria-label={doneWord} className="inline-flex shrink-0 text-state-done-text">
        <StateIcon state="DONE" />
      </span>
    ) : marker.kind === "progress" ? (
      // A reader's share done: quiet figures, as the start page's status overview gives them.
      <span role="img" aria-label={share ?? undefined} title={facets.length === 0 ? (share ?? undefined) : undefined} className="figures shrink-0 text-caption text-text-secondary">
        {donePercent(marker.done, marker.total, i18n.language)}
      </span>
    ) : (
      // Beside this tooltip the browser's own would show a second one.
      <StateMarker state={marker.state} count={marker.count} label={marker.label ?? undefined} nativeTitle={facets.length === 0} />
    );
  if (facets.length === 0) {
    return mark;
  }
  return (
    <Tooltip
      side="right"
      content={
        <ul className="flex min-w-48 flex-col gap-2 py-0.5">
          {marker.kind === "open" ? (
            <li>
              <StateLabel state={marker.state} count={marker.count} label={marker.label ?? undefined} />
            </li>
          ) : null}
          {share !== null && !complete ? <li className="font-medium">{share}</li> : null}
          {facets.map((facet) => (
            <li key={facet.key} className="flex flex-col gap-1">
              <span className="flex items-baseline justify-between gap-4">
                <span className="font-medium">{facet.name}</span>
                <span className="figures text-muted-foreground">
                  {t("editor.facetShare", { done: facet.done, total: facet.total })}
                </span>
              </span>
              <ProgressMini
                className="w-full"
                total={facet.total}
                segments={
                  facet.breakdown === undefined
                    ? [{ state: "DONE", count: facet.done }]
                    : Object.entries(facet.breakdown).map(([state, count]) => ({ state: state as "DONE", count: count ?? 0 }))
                }
              />
            </li>
          ))}
        </ul>
      }
    >
      <span className="inline-flex shrink-0">
        {mark}
      </span>
    </Tooltip>
  );
}

/**
 * The project's places under their own heading, apart from its content: the shell's own places, then the places the
 * project's modules add for the person's role.
 *
 * @remarks
 * Plain links, not tree rows: a place is somewhere to go, not content to open, rename or delete. The place shown in
 * the editor is marked as the current page. The project's settings page, which holds the limits on exported paths for
 * owners and administrators and the settings pages modules add, is listed last for owners and administrators and for
 * anyone while a module adds a page there; it stays marked while one of the modules' pages is open.
 *
 * @param props - the project
 * @returns the section
 */
function ProjectPlaces({ project }: { project: Project }): ReactElement {
  const { t } = useTranslation();
  const location = useLocation();
  const contributed = useModulePlaces(project);
  const waiting = useSuggestionCounts(project.id);
  const suggestionsTo = `/projects/${project.id}/suggestions`;
  // The inbox is listed while something waits in it, or while it is open; a project without agents never shows it.
  const showsSuggestions = waiting.open + waiting.stale > 0 || location.pathname === suggestionsTo;
  const problems = useProblemCounts(project.id).total;
  const problemsTo = `/projects/${project.id}/problems`;
  // What needs attention is listed while errors or warnings wait, or while it is open; notes alone ask nothing urgent.
  const showsProblems = problems.error + problems.warning > 0 || location.pathname === problemsTo;
  const places: { key: string; label: string; to: string; icon: LucideIcon; count?: number; countLabel?: string; countTone?: string }[] = [
    ...(showsProblems
      ? [{
          key: "problems",
          label: t("attention.title"),
          to: problemsTo,
          icon: CircleAlert,
          count: problems.error + problems.warning,
          countLabel: t("attention.count", { count: problems.error + problems.warning }),
          countTone: problems.error > 0 ? "text-state-problem-text" : "text-state-outdated-text",
        }]
      : []),
    ...(showsSuggestions ? [{ key: "suggestions", label: t("suggestions.title"), to: suggestionsTo, icon: Inbox, count: waiting.open }] : []),
    { key: "modules", label: t("project.modules"), to: `/projects/${project.id}/modules`, icon: Puzzle },
    { key: "members", label: t("project.members"), to: `/projects/${project.id}/members`, icon: Users },
    { key: "languages", label: t("project.languages"), to: `/projects/${project.id}/languages`, icon: Languages },
    { key: "export", label: t("project.export"), to: `/projects/${project.id}/export`, icon: Download },
    ...contributed.project,
    ...(contributed.settings.length === 0 && !hasRole(project.role, "ADMIN")
      ? []
      : [{ key: "settings", label: t("project.settings"), to: `/projects/${project.id}/settings`, icon: SlidersHorizontal }]),
  ];
  const settingsPages = new Set(contributed.settings.map((page) => page.to));
  const headingId = useId();
  return (
    <section aria-labelledby={headingId} className="mt-4">
      <h2 id={headingId} className="flex h-8 items-center px-3 text-caption text-muted-foreground">
        {t("editor.placesHeading")}
      </h2>
      <ul>
        {places.map((place) => {
          const current = location.pathname === place.to || (place.key === "settings" && settingsPages.has(location.pathname));
          const Icon = place.icon;
          return (
            <li key={place.key}>
              <Link
                to={place.to}
                aria-current={current ? "page" : undefined}
                className={cn(
                  "mx-1.5 flex h-7 items-center gap-2 rounded-[7px] px-2 text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset",
                  current ? "bg-glass-selected font-medium text-foreground" : "text-text-secondary hover:bg-glass-hover hover:text-foreground",
                )}
              >
                <Icon aria-hidden className="size-4 shrink-0" />
                <span className="min-w-0 flex-1 truncate">{place.label}</span>
                {place.count === undefined || place.count === 0 ? null : (
                  <>
                    <span aria-hidden className={cn("figures shrink-0 text-caption font-medium", place.countTone ?? "text-accent-text")}>{place.count}</span>
                    <span className="sr-only">{place.countLabel ?? t("suggestions.agent.waiting", { count: place.count })}</span>
                  </>
                )}
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/**
 * The icon of a folder, or of a document type inside a content area that has several.
 *
 * @param props - whether it is open
 * @returns the icon
 */
function TypeFolder({ open }: { open: boolean }): ReactElement {
  const Icon = open ? FolderOpen : FolderClosed;
  return <Icon aria-hidden className="size-4 shrink-0 text-muted-foreground" />;
}

/**
 * The largest side, in pixels, at which an image is drawn with hard pixel edges: pixel art up to this size shows its
 * pixels when the row scales it, while larger images, which reach the row as a smooth preview, are scaled smoothly.
 */
const PIXEL_ART_SIDE = 64;

/**
 * Shows a file in its row: a small preview for an image, the file icon for anything else or while the preview cannot
 * be loaded.
 *
 * @remarks
 * The preview comes from the server at 64 pixels, cached by revision, so a replaced file shows its new content at
 * once. Pixel art no larger than that is the server's original and is drawn with hard pixel edges; anything larger
 * arrives as a smooth preview and is scaled smoothly. The preview is decoration: the row's name and description say
 * what the file is.
 *
 * @param props - the project and the file
 * @returns the preview or the icon
 */
function FileThumb({ projectId, file }: { readonly projectId: string; readonly file: ProjectFile }): ReactElement {
  const [broken, setBroken] = useState<string | null>(null);
  const source = filePreview(projectId, file, 64);
  if (!isImage(file) || broken === source) {
    return <FileIcon aria-hidden className="size-4 shrink-0 text-muted-foreground" />;
  }
  const pixelArt = Math.max(file.width ?? 0, file.height ?? 0) <= PIXEL_ART_SIDE;
  return (
    <img
      src={source}
      alt=""
      aria-hidden
      width={16}
      height={16}
      loading="lazy"
      decoding="async"
      draggable={false}
      data-thumb=""
      onError={() => setBroken(source)}
      className={cn("size-4 shrink-0 rounded-[3px] object-contain", pixelArt ? "[image-rendering:pixelated]" : "")}
    />
  );
}

/**
 * Describes a file for assistive technology and the row's hint: an image by its size in pixels, every file by its size
 * in bytes and how many revisions it has.
 *
 * @param file - the file
 * @param t - the translation function
 * @param language - the interface language, for the numbers
 * @returns the description
 */
function fileDescription(file: ProjectFile, t: TFunction, language: string): string {
  const size = fileSize(file.size, language);
  const what =
    file.width !== null && file.height !== null
      ? t("folders.file.imageDescription", { width: file.width.toLocaleString(language), height: file.height.toLocaleString(language), size })
      : t("folders.file.description", { size });
  return file.revisions > 1 ? `${what}${t("common.listSeparator")}${t("folders.file.revisions", { count: file.revisions })}` : what;
}

/**
 * Stands in for the tree while the project's documents load: the outline of a few areas with documents, so the pane
 * keeps its shape and the tree does not jump in.
 *
 * @param props - what a screen reader announces meanwhile
 * @returns the placeholder
 */
function TreeSkeleton({ label }: { label: string }): ReactElement {
  const widths = [44, 62, 48, 70, 40, 56];
  return (
    <div role="status" className="overflow-hidden">
      <span className="sr-only">{label}</span>
      {widths.map((width, index) => (
        <div key={index} aria-hidden className="mx-1.5 flex h-7 items-center gap-1.5" style={{ paddingInlineStart: index === 0 ? 4 : 4 + INDENT }}>
          <span className="w-3.5 shrink-0" />
          {index === 0 ? <span className="size-5 shrink-0 rounded-[6px] bg-foreground/8" /> : null}
          <span className="h-2 rounded-full bg-foreground/8 motion-safe:animate-pulse" style={{ width: `${width}%` }} />
        </div>
      ))}
    </div>
  );
}

/**
 * A small icon button in the explorer's toolbar: a 16 px icon on a 28 px target, its label as tooltip and name.
 *
 * @param props - the icon, its label and what it does
 * @returns the button
 */
function ToolButton({ icon: Icon, label, onClick }: { icon: LucideIcon; label: string; onClick: () => void }): ReactElement {
  return (
    <Tooltip content={label} side="bottom">
      <button
        type="button"
        aria-label={label}
        onClick={onClick}
        className="inline-flex size-7 items-center justify-center rounded-[7px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
      >
        <Icon aria-hidden className="size-4" />
      </button>
    </Tooltip>
  );
}

/**
 * One entry of a tree row's menu.
 *
 * @param props - what choosing it does, its key hint, whether it destroys something, and its label
 * @returns the entry
 */
function MenuItem({ onSelect, hint, danger = false, children }: { onSelect: () => void; hint?: string; danger?: boolean; children: string }): ReactElement {
  return (
    <ContextMenu.Item onSelect={onSelect} className={cn(MENU_ITEM, "justify-between gap-6", danger && "text-state-problem-text")}>
      {children}
      {hint === undefined ? null : <kbd className="font-mono text-caption text-muted-foreground">{hint}</kbd>}
    </ContextMenu.Item>
  );
}

/**
 * Says why a change of the tree failed: a refusal beyond the path limits with the places it lists and what to do,
 * anything else as the kit's error message.
 *
 * @param props - what the change failed with
 * @returns the message
 */
function TreeFailure({ error }: { readonly error: unknown }): ReactElement {
  const { t } = useTranslation();
  const refusal = pathLimitRefusal(error);
  return refusal === null ? <ErrorMessage error={error} /> : <PathLimitProblem refusal={refusal} advice={t("folders.problem.path-limit")} />;
}
