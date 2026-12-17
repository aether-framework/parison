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
 * The editor area of a project: the tabs of the open documents and the document in front.
 *
 * @packageDocumentation
 */

import { historyToUse } from "@parison/module-sdk/host";
import { Loading, PaneError } from "@parison/ui";
import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore, type KeyboardEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Outlet, useLocation, useNavigate, useOutletContext, useParams } from "react-router";

import { ApiError } from "@/api/client";
import { filesKey, getFiles, type ProjectFile } from "@/api/files";
import { folderKeys, getFolders } from "@/api/folders";
import { getDocuments, getModules, getProject, keys } from "@/api/parison";
import type { Project } from "@/api/types";
import { PaneNotFound } from "@/components/PaneNotFound";
import { invalidate, useResource } from "@/data/resource";
import { EditorTabs, PANEL_ID, type OpenTab, type TabMark } from "@/editor/tabs/EditorTabs";
import { folderChain } from "@/editor/explorer/folderTree";
import { bringToFront, isPlaceKey, PLACE_PREFIX, placeKeyOf, tabPath, usePlaceInfo } from "@/editor/places";
import { useProjectPresence } from "@/editor/presence";
import { requestReveal } from "@/editor/reveal";
import { ShortcutSheet } from "@/editor/ShortcutSheet";
import { nextInFront, pinTab } from "@/editor/tabs/tabRow";
import { UnsavedCloseDialog } from "@/editor/tabs/UnsavedCloseDialog";
import { registerFileOpener } from "@/files/fileOpener";
import { fileIdOf } from "@/files/filePlaces";
import { PaneDrop, type PaneDropTarget } from "@/files/PaneDrop";
import { moduleLooks } from "@/lib/modules";
import { holdsUnsavedChanges } from "@/editor/tabs/unsavedWork";
import { useDirtyDocuments } from "@/modules/bridge/host";
import { closeDocument, findDocument, flushDocuments, moduleRuntime, registerDocumentOpener, registerPlaceOpener } from "@/modules/runtime/runtime";
import { documentTitle } from "@/lib/moduleNames";

/** Where the open tabs of a project are remembered in this browser. */
const TABS_KEY = "parison.tabs.";

/**
 * Removes a tab without changing the document in front, for a screen that finds its document gone.
 */
const ForgetTabContext = createContext<(id: string) => void>(() => undefined);

/**
 * The documents open as tabs in a project, remembered per project in this browser.
 *
 * @remarks
 * The tabs are read from storage once, when the editor of the project mounts; the editor is mounted afresh for each
 * project, so the tabs of one project never reach another's.
 *
 * @param projectId - the project id
 * @returns the ids of the open documents and a way to change them
 */
function useTabs(projectId: string): [string[], (update: (tabs: string[]) => string[]) => void] {
  const [tabs, setTabs] = useState<string[]>(() => {
    try {
      const stored = window.localStorage.getItem(TABS_KEY + projectId);
      const parsed: unknown = stored === null ? [] : JSON.parse(stored);
      return Array.isArray(parsed) ? [...new Set(parsed.filter((id): id is string => typeof id === "string"))] : [];
    } catch {
      return [];
    }
  });
  const change = (update: (tabs: string[]) => string[]): void => {
    setTabs((current) => {
      const next = update(current);
      if (next.length === current.length && next.every((id, index) => id === current[index])) {
        return current;
      }
      try {
        window.localStorage.setItem(TABS_KEY + projectId, JSON.stringify(next));
      } catch {
        // Without storage the tabs are forgotten on the next load.
      }
      return next;
    });
  };
  return [tabs, change];
}

/**
 * Tabs whose closing waits for the person's answer about their unsaved changes.
 */
interface CloseQuestion {
  /** Every tab to close, in the row's order. */
  readonly ids: readonly string[];
  /** The tabs among them whose documents have unsaved changes. */
  readonly unsaved: readonly string[];
  /**
   * How many conflicts each document had when the question was put, by tab: the ones the question names and the
   * person answers for. A conflict that opens while the question is open is not among them.
   */
  readonly conflicts: ReadonlyMap<string, number>;
  /** Whether the close came from the keyboard, so the focus has to land somewhere afterwards. */
  readonly fromKeyboard: boolean;
  /** Whether a save or a discard is under way. */
  readonly busy: boolean;
  /** How many documents a save just failed for, which stay open; `0` before any attempt. */
  readonly failed: number;
  /**
   * How many documents still hold changes after "Discard changes", which stay open; `0` before any attempt.
   *
   * @remarks
   * A discard drops what the document's store can drop. Changes it cannot take back, such as parts of a map that are
   * already on their way to the server, are left, and a tab never closes over them unasked.
   */
  readonly undiscarded: number;
}

/**
 * Counts the open conflicts of documents as their stores report them now.
 *
 * @param ids - the documents
 * @returns the number of conflicts by document id
 */
function conflictCounts(ids: readonly string[]): ReadonlyMap<string, number> {
  return new Map(ids.map((id) => [id, findDocument(id)?.getSnapshot().handle.conflicts.length ?? 0]));
}

/**
 * The folder path of a document as it is copied: its folders from the top down, joined by `/`.
 *
 * @remarks
 * Folder names never contain `/`, so the path is unambiguous. Until the folders are read, the server's own place line
 * stands in.
 *
 * @param folderId - the document's folder, `null` at the top
 * @param shown - the server's line for the document's place, empty at the top
 * @param folders - the project's folders, once read
 * @returns the path, or `null` at the top of the project
 */
function folderPath(folderId: string | null, shown: string, folders: Parameters<typeof folderChain>[1] | undefined): string | null {
  if (folderId !== null && folders !== undefined) {
    const chain = folderChain(folderId, folders);
    if (chain.length > 0) {
      return chain.map((folder) => folder.name).join("/");
    }
  }
  return shown === "" ? null : shown;
}

/** Where the pinned tabs of a project are remembered in this browser. */
const PINNED_KEY = "parison.pinnedTabs.";

/**
 * The pinned tabs of a project, in the order they were pinned, remembered per project in this browser.
 *
 * @param projectId - the project id
 * @returns the keys of the pinned tabs and a way to change them
 */
function usePinnedTabs(projectId: string): [readonly string[], (pinned: readonly string[]) => void] {
  const [pinned, setPinned] = useState<readonly string[]>(() => {
    try {
      const stored = window.localStorage.getItem(PINNED_KEY + projectId);
      const parsed: unknown = stored === null ? [] : JSON.parse(stored);
      return Array.isArray(parsed) ? [...new Set(parsed.filter((id): id is string => typeof id === "string"))] : [];
    } catch {
      return [];
    }
  });
  const change = useCallback(
    (next: readonly string[]): void => {
      setPinned(next);
      try {
        if (next.length === 0) {
          window.localStorage.removeItem(PINNED_KEY + projectId);
        } else {
          window.localStorage.setItem(PINNED_KEY + projectId, JSON.stringify(next));
        }
      } catch {
        // Without storage the pins are forgotten on the next load.
      }
    },
    [projectId],
  );
  return [pinned, change];
}

/** Where the place shown in the preview tab of a project is remembered in this browser. */
const PREVIEW_KEY = "parison.previewTab.";

/**
 * The place a project shows in its preview tab, remembered per project in this browser.
 *
 * @remarks
 * Places are looked at more than they are worked in: one tab is enough for them, and the next place replaces it, so
 * documents keep their room in the row. A place the person keeps leaves the preview and keeps its own tab.
 *
 * @param projectId - the project id
 * @returns the key of the place in the preview tab, or `null`, and a way to change it
 */
function usePreviewTab(projectId: string): [string | null, (key: string | null) => void] {
  const [preview, setPreview] = useState<string | null>(() => {
    try {
      const stored = window.localStorage.getItem(PREVIEW_KEY + projectId);
      return stored !== null && isPlaceKey(stored) ? stored : null;
    } catch {
      return null;
    }
  });
  const change = useCallback(
    (key: string | null): void => {
      setPreview(key);
      try {
        if (key === null) {
          window.localStorage.removeItem(PREVIEW_KEY + projectId);
        } else {
          window.localStorage.setItem(PREVIEW_KEY + projectId, key);
        }
      } catch {
        // Without storage the preview is forgotten on the next load, and the place keeps its tab.
      }
    },
    [projectId],
  );
  return [preview, change];
}

/**
 * Returns what each open document's tab says about saving: unsaved changes in this browser, or a save that failed.
 *
 * @remarks
 * Follows the stores of the documents as they open, close and change. A failed save outranks unsaved changes, since
 * a failed save always leaves changes unsaved.
 *
 * @param documentIds - the documents of the open tabs
 * @returns the mark of each document that has one
 */
function useTabMarks(documentIds: readonly string[]): ReadonlyMap<string, TabMark> {
  // Also renders again when stores open or close.
  const dirty = useDirtyDocuments(documentIds);
  const stores = documentIds.map((id) => findDocument(id)).filter((store) => store !== null);
  const key = stores.map((store) => store.documentId).join("\n");
  const subscribe = useCallback(
    (listener: () => void) => {
      const stops = stores.map((store) => store.subscribe(listener));
      return () => stops.forEach((stop) => stop());
    },
    // The stores are found anew on every render; the key names the same set.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [key],
  );
  const failed = useSyncExternalStore(subscribe, () =>
    stores.filter((store) => store.getSnapshot().handle.saveState.status === "failed").map((store) => store.documentId).join("\n"));
  const marks = new Map<string, TabMark>();
  for (const id of dirty) {
    marks.set(id, "unsaved");
  }
  for (const id of failed === "" ? [] : failed.split("\n")) {
    marks.set(id, "failed");
  }
  return marks;
}

/**
 * Tells whether a key event comes from a field that edits text, where the editor's undo keys belong to the field.
 *
 * @param target - the event's target
 * @returns `true` inside an input, a text area, a select or editable content
 */
function inTextField(target: EventTarget | null): boolean {
  return target instanceof HTMLElement
    && (target.isContentEditable || target.closest("input, textarea, select, [contenteditable='true']") !== null);
}

/**
 * Handles the editor's document keys on its panel: Ctrl/⌘+S saves the document in front now, and outside text fields
 * Ctrl/⌘+Z undoes, Shift+Ctrl/⌘+Z and Ctrl+Y redo its last change.
 *
 * @remarks
 * A key a module's view already handled (its default prevented) is left alone. When a view registered its own history
 * for the document, such as the shared history of live grids, the undo keys act on that while it has a step to undo or
 * redo, and on the store's history otherwise.
 *
 * @param event - the key event
 * @param documentId - the document in front, if any
 * @param announce - says what an undo or a redo took back or brought back, by the change's label
 */
function documentKeys(event: KeyboardEvent<HTMLElement>, documentId: string | undefined, announce: (done: "undone" | "redone", label: string | null) => void): void {
  const store = documentId === undefined ? null : findDocument(documentId);
  if (store === null || event.defaultPrevented || event.altKey) {
    return;
  }
  const mod = event.metaKey || event.ctrlKey;
  const key = event.key.toLowerCase();
  const handle = store.getSnapshot().handle;
  if (mod && key === "s") {
    event.preventDefault();
    void handle.flush();
    return;
  }
  if (inTextField(event.target)) {
    return;
  }
  // The label is read before the step and said only once the step did something.
  const redo = (): void => {
    const history = historyToUse(store, handle.history, true);
    const label = history.redoLabel ?? null;
    if (history.canRedo && (history.redo() as unknown) !== false) {
      announce("redone", label);
    }
  };
  if (mod && key === "z") {
    event.preventDefault();
    if (event.shiftKey) {
      redo();
    } else {
      const history = historyToUse(store, handle.history, false);
      const label = history.undoLabel ?? null;
      if (history.canUndo && (history.undo() as unknown) !== false) {
        announce("undone", label);
      }
    }
  } else if (event.ctrlKey && !event.metaKey && key === "y") {
    event.preventDefault();
    redo();
  }
}

/**
 * Returns the project of the current editor screen.
 *
 * @returns the project the surrounding {@link ProjectEditor} loaded
 */
export function useEditorProject(): Project {
  return useOutletContext<Project>();
}

/**
 * Returns a way to remove a document's tab without changing the document in front.
 *
 * @remarks
 * For a screen that finds its document gone: it keeps saying so, and the tab of the missing document disappears.
 *
 * @returns a function that removes the tab of a document id, if it is open
 */
export function useForgetTab(): (id: string) => void {
  return useContext(ForgetTabContext);
}

/**
 * The editor of a project: a tab per open document above the document in front, like the editor area of an IDE.
 *
 * @remarks
 * Opening a document from the tree adds its tab, so the row is never inert. Places share one preview tab, its name in
 * italics: the next place replaces it, so documents keep their room, unless the person keeps it by double clicking
 * the tab, pressing Enter on it in front, or changing something in the place. Closing the tab in front shows its
 * neighbor, or the empty editor when it was the last. A tab whose document has unsaved changes carries a mark. Closing a tab saves its document and
 * closes its store; bringing another document to the front, or leaving the project, starts saving the documents left
 * behind. On the panel, Ctrl/⌘+S saves the document in front, and outside text fields Ctrl/⌘+Z, Shift+Ctrl/⌘+Z and
 * Ctrl+Y undo and redo its changes; `?` lists every shortcut, and Alt+Shift+C continues where the person left off.
 * Tabs of deleted documents disappear, also from storage, once the project's documents are
 * loaded. The open tabs are remembered per project in this browser: the editor is mounted afresh for every project,
 * so switching projects shows that project's tabs.
 *
 * @returns the editor of the project in the path
 */
export function ProjectEditor(): ReactElement {
  const { projectId = "" } = useParams();
  return <ProjectEditorOf key={projectId} projectId={projectId} />;
}

/**
 * The editor of one project; see {@link ProjectEditor}.
 *
 * @param props - the project id
 * @returns the editor, a loading line, or the message that the project does not exist
 */
function ProjectEditorOf({ projectId }: { projectId: string }): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const { documentId } = useParams();
  const project = useResource(keys.project(projectId), () => getProject(projectId));
  const documents = useResource(keys.documents(projectId), () => getDocuments(projectId));
  const modules = useResource(keys.modules, getModules);
  const look = moduleLooks(modules.data, i18n.language);
  const folderTree = useResource(folderKeys.tree(projectId), () => getFolders(projectId));
  const files = useResource<ProjectFile[]>(filesKey(projectId), () => getFiles(projectId));
  const presence = useProjectPresence(projectId);
  const [tabs, setTabs] = useTabs(projectId);
  const [storedPreview, setPreview] = usePreviewTab(projectId);
  // A preview whose tab was closed elsewhere, or never made it into storage, previews nothing.
  const preview = storedPreview !== null && tabs.includes(storedPreview) ? storedPreview : null;
  const [storedPinned, setPinned] = usePinnedTabs(projectId);
  const pinned = storedPinned.filter((id) => tabs.includes(id));
  // Pinned tabs stand at the start of the row.
  const ordered = [...pinned, ...tabs.filter((id) => !pinned.includes(id))];
  /** The tabs whose closing waits for the person's answer about their unsaved changes. */
  const [asking, setAsking] = useState<CloseQuestion | null>(null);
  /** What the latest undo or redo acted on, for screen readers. */
  const [historyNote, setHistoryNote] = useState("");
  /** Where the focus goes when the question closes: the element that had it, or the tab that comes to the front. */
  const focusAfterAsking = useRef<() => HTMLElement | null>(() => null);
  const panelRef = useRef<HTMLDivElement>(null);
  /** Where the focus goes once the last tab closed from the keyboard, and the tab in front that is leaving, if any. */
  const focusAfterLastTab = useRef<{ readonly target: "heading" | "panel"; readonly leaving: string | undefined } | null>(null);
  const marks = useTabMarks(tabs.filter((id) => !isPlaceKey(id)));
  const placeOf = usePlaceInfo({ id: projectId, role: project.data?.role ?? "VIEWER" });
  const placeKey = placeKeyOf(projectId, location.pathname);
  // The tab in front: the document shown, or the place shown.
  const activeKey = documentId ?? placeKey ?? undefined;
  const openTabs = useRef(tabs);
  useEffect(() => {
    openTabs.current = tabs;
  });
  const previousDocument = useRef(documentId);

  // The stores take their permissions from the role the shell read with the project. The first time it is known it
  // is set at once, so a document view that opens in this render starts with the right permissions; later changes
  // follow after the render.
  const role = project.data?.role;
  const { bridge } = moduleRuntime();
  if (role !== undefined && !bridge.knowsProject(projectId)) {
    bridge.setRole(projectId, role);
  }
  useLayoutEffect(() => {
    if (role !== undefined) {
      bridge.setRole(projectId, role);
    }
  }, [bridge, projectId, role]);

  // Before another document comes to the front, the one leaving starts saving.
  useEffect(() => {
    const previous = previousDocument.current;
    if (previous !== undefined && previous !== documentId) {
      flushDocuments([previous]);
    }
    previousDocument.current = documentId;
  }, [documentId]);

  // Leaving the project saves its open documents.
  useEffect(() => () => flushDocuments(openTabs.current.filter((id) => !isPlaceKey(id))), []);

  // A module view's link to another document opens it in this project.
  useEffect(
    () => registerDocumentOpener((id) => void navigate(`/projects/${projectId}/documents/${id}`)),
    [navigate, projectId],
  );
  // A module view's link to a page of the shell, such as the Languages page, opens it in this project.
  useEffect(() => registerPlaceOpener((place) => void navigate(`/projects/${projectId}/${place}`)), [navigate, projectId]);
  // A toast about an uploaded file opens the file in its project.
  useEffect(() => registerFileOpener((project, file) => void navigate(`/projects/${project}/files/${file}`)), [navigate]);

  // A document that comes to the front gets a tab of its own. A place without a tab takes the preview tab: it
  // replaces the place previewed before, unless the person kept that one.
  useEffect(() => {
    if (activeKey === undefined || openTabs.current.includes(activeKey)) {
      return;
    }
    const next = bringToFront({ tabs: openTabs.current, preview }, activeKey);
    setTabs((current) => [...bringToFront({ tabs: current, preview }, activeKey).tabs]);
    if (next.preview !== preview) {
      setPreview(next.preview);
    }
    // Only when another document or place comes to the front.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeKey]);

  // Forgets the tabs of documents that no longer exist, so they do not stay in storage forever.
  useEffect(() => {
    const list = documents.data;
    if (list !== undefined) {
      const known = new Set(list.map((document) => document.id));
      setTabs((current) => current.filter((id) => isPlaceKey(id) || known.has(id) || id === documentId));
    }
    // Only when a new list of documents arrives.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [documents.data]);

  // After the last tab was closed from the keyboard, the focus goes to what took the row's place.
  useEffect(() => {
    const wanted = focusAfterLastTab.current;
    const panel = panelRef.current;
    // The screen of the tab that closed may still show for a render while the navigation away from it runs.
    if (wanted === null || panel === null || asking !== null || (wanted.leaving !== undefined && wanted.leaving === activeKey)) {
      return;
    }
    const heading = panel.querySelector<HTMLElement>("h1[tabindex='-1']");
    if (heading !== null) {
      heading.focus();
      focusAfterLastTab.current = null;
    } else if (wanted.target === "panel") {
      panel.focus();
      focusAfterLastTab.current = null;
    }
  });

  if (project.status === "loading") {
    return <Loading pane />;
  }
  if (project.data === undefined) {
    const missing = project.error instanceof ApiError && project.error.status === 404;
    return missing ? (
      <PaneNotFound message={t("project.notFound")} to="/" linkLabel={t("common.toProjects")} />
    ) : (
      <PaneError error={project.error} onRetry={() => invalidate(keys.project(projectId))} />
    );
  }

  const byId = new Map((documents.data ?? []).map((document) => [document.id, document]));
  const folders = folderTree.data?.folders;
  const views: OpenTab[] = [];
  for (const id of ordered) {
    if (isPlaceKey(id)) {
      const place = placeOf(id);
      if (place !== null) {
        views.push({
          id,
          to: place.to,
          label: place.label,
          icon: place.icon,
          path: `${project.data.name} › ${place.label}`,
          mark: null,
          preview: id === preview,
          pinned: pinned.includes(id),
        });
      }
      continue;
    }
    const document = byId.get(id);
    if (document === undefined && documents.data !== undefined) {
      continue;
    }
    const documentLook = look(document?.module ?? "", document?.type);
    const title = document === undefined ? undefined : documentTitle(document, modules.data, i18n.language);
    // The tab's path follows the team's folders, as the path bar does.
    const shownFolders = document?.location ?? "";
    views.push({
      id,
      to: tabPath(projectId, id),
      label: title,
      icon: documentLook.icon,
      color: documentLook.color,
      path: [project.data.name, shownFolders, title ?? "…"].filter((part) => part !== "").join(" › "),
      mark: marks.get(id) ?? null,
      pinned: pinned.includes(id),
      ...(document === undefined ? {} : { location: folderPath(document.folder ?? null, shownFolders, folders) }),
    });
  }
  // When every open document is of one module and shows one icon, its tile on each tab tells nothing and costs the
  // names room; a module's kinds of document with icons of their own keep theirs.
  const tiled = views.filter((view) => view.color !== undefined);
  if (new Set(tiled.map((view) => byId.get(view.id)?.module)).size <= 1 && new Set(tiled.map((view) => view.icon)).size <= 1) {
    for (const [index, view] of views.entries()) {
      if (view.color !== undefined) {
        views[index] = { ...view, icon: undefined, color: undefined };
      }
    }
  }
  const open = views.map((view) => view.id);
  const showsTab = activeKey !== undefined && open.includes(activeKey);

  /**
   * Closes tabs now: their documents save one last time and close, and the nearest open tab comes to the front when
   * the one in front closed.
   *
   * @param ids - the tabs
   * @param fromKeyboard - whether the close came from the keyboard
   * @returns the tab in front afterwards, if any
   */
  const closeNow = (ids: readonly string[], fromKeyboard: boolean): string | undefined => {
    const gone = new Set(ids.filter((id) => open.includes(id)));
    if (gone.size === 0) {
      return activeKey;
    }
    const rest = open.filter((tab) => !gone.has(tab));
    setTabs((current) => current.filter((tab) => !gone.has(tab)));
    if (preview !== null && gone.has(preview)) {
      setPreview(null);
    }
    if (storedPinned.some((id) => gone.has(id))) {
      setPinned(storedPinned.filter((id) => !gone.has(id)));
    }
    for (const id of gone) {
      if (!isPlaceKey(id)) {
        void closeDocument(id);
      }
    }
    const activeCloses = activeKey !== undefined && gone.has(activeKey);
    if (fromKeyboard && rest.length === 0) {
      focusAfterLastTab.current = activeCloses ? { target: "heading", leaving: activeKey } : { target: "panel", leaving: undefined };
    }
    if (!activeCloses) {
      return activeKey;
    }
    const next = nextInFront(open, gone, activeKey);
    void navigate(next === undefined ? `/projects/${projectId}` : tabPath(projectId, next));
    return next;
  };
  /**
   * Closes tabs, asking first when any of their documents has unsaved changes.
   *
   * @param ids - the tabs
   * @param fromKeyboard - whether the close came from the keyboard
   */
  const close = (ids: readonly string[], fromKeyboard: boolean): void => {
    const unsaved = ids.filter((id) => marks.has(id));
    if (unsaved.length === 0) {
      closeNow(ids, fromKeyboard);
      return;
    }
    // A menu's entry is gone once the question opens; the tab in front takes the focus back instead.
    const from = globalThis.document.activeElement;
    const back = from instanceof HTMLElement && from.closest("[role=menu]") === null && from !== globalThis.document.body
      ? from
      : globalThis.document.getElementById(`editor-tab-${activeKey ?? ""}`);
    focusAfterAsking.current = () => back;
    setAsking({ ids: [...ids], unsaved, conflicts: conflictCounts(unsaved), fromKeyboard, busy: false, failed: 0, undiscarded: 0 });
  };
  /**
   * Tells why a tab must not close yet after a question was answered, if it must not.
   *
   * @param id - the tab
   * @param question - the question that was answered
   * @returns `changes` while its document holds changes that have not reached the server, `conflicts` when it has
   *   more conflicts than the question named, or `null` when the tab may close
   */
  const keptOpenBy = (id: string, question: CloseQuestion): "changes" | "conflicts" | null => {
    const snapshot = findDocument(id)?.getSnapshot();
    if (snapshot === undefined) {
      return null;
    }
    if (holdsUnsavedChanges(snapshot)) {
      return "changes";
    }
    return snapshot.handle.conflicts.length > (question.conflicts.get(id) ?? 0) ? "conflicts" : null;
  };
  /**
   * Finishes the question: closes the tabs that may close, and points the focus at what comes to the front.
   *
   * @remarks
   * Whatever the answer was, a tab closes only when its document holds nothing unsaved any more, conflicts the
   * question named aside. A document that still does, because its save failed, because a discard could not take
   * something back, or because something changed while the question was open, stays open and stays in the question.
   *
   * @param question - the question
   * @param answer - what the person chose
   */
  const settle = (question: CloseQuestion, answer: "save" | "discard"): void => {
    const staying = question.ids.filter((id) => keptOpenBy(id, question) !== null);
    const withChanges = staying.filter((id) => keptOpenBy(id, question) === "changes").length;
    const closing = question.ids.filter((id) => !staying.includes(id));
    const front = closeNow(closing, question.fromKeyboard);
    // Looked up when the question closes, once the tab or the screen that comes to the front is shown.
    focusAfterAsking.current = () => {
      // With no tab left, the panel holds the focus until the screen that takes the row's place is shown; once it is,
      // its heading has the focus.
      const panel = panelRef.current;
      const shown = focusAfterLastTab.current === null ? panel?.querySelector<HTMLElement>("h1[tabindex='-1']") : null;
      return (front === undefined ? null : globalThis.document.getElementById(`editor-tab-${front}`)) ?? shown ?? panel;
    };
    setAsking(
      staying.length === 0
        ? null
        : {
            ...question,
            ids: [...staying],
            unsaved: [...staying],
            conflicts: conflictCounts(staying),
            busy: false,
            failed: answer === "save" ? withChanges : 0,
            undiscarded: answer === "discard" ? withChanges : 0,
          },
    );
  };
  const saveAndClose = async (question: CloseQuestion): Promise<void> => {
    setAsking({ ...question, busy: true });
    await Promise.all(question.unsaved.map((id) => findDocument(id)?.getSnapshot().handle.flush()));
    settle(question, "save");
  };
  const discardAndClose = async (question: CloseQuestion): Promise<void> => {
    setAsking({ ...question, busy: true });
    await Promise.all(question.unsaved.map((id) => findDocument(id)?.getSnapshot().handle.revert()));
    settle(question, "discard");
  };
  const forget = (id: string): void => setTabs((current) => current.filter((tab) => tab !== id));
  const keep = (id: string): void => {
    if (id === preview) {
      setPreview(null);
    }
  };
  /**
   * Pins a tab or unpins it; a pinned preview is kept too.
   *
   * @param id - the tab
   * @param on - `true` to pin
   */
  const pin = (id: string, on: boolean): void => {
    const next = pinTab({ tabs: ordered, pinned }, id, on);
    if (next.tabs !== ordered) {
      setTabs(() => [...next.tabs]);
      setPinned(next.pinned);
    }
    if (on && id === preview) {
      setPreview(null);
    }
  };
  /**
   * Shows a tab's document in the explorer: the document comes to the front, and the explorer opens the folders on the
   * way to it and focuses its row, also in "By type", which turns to "Everything" for it.
   *
   * @param id - the tab
   */
  const reveal = (id: string): void => {
    const document = byId.get(id);
    if (document === undefined) {
      return;
    }
    if (id !== activeKey) {
      void navigate(tabPath(projectId, id));
    }
    requestReveal(projectId, document.folder ?? null, document.id);
  };
  const names = new Map(views.map((view) => [view.id, view.label ?? "…"]));
  // A file's tab shows who else has the file open, as a document's tab does.
  const tabPresence = new Map(presence);
  for (const view of views) {
    const fileId = isPlaceKey(view.id) ? fileIdOf(view.id.slice(PLACE_PREFIX.length)) : null;
    const people = fileId === null ? undefined : presence.get(fileId);
    if (people !== undefined) {
      tabPresence.set(view.id, people);
    }
  }
  // Files dropped on the pane: a file's tab takes one as its new content, anything else puts them into its folder.
  const shownFile = placeKey === null ? null : fileIdOf(placeKey.slice(PLACE_PREFIX.length));
  const topName = t("files.upload.top");
  const folderName = (folder: string | null): string => (folder === null ? topName : (folders?.find((candidate) => candidate.id === folder)?.name ?? topName));
  const mayAddTo = (folder: string | null): boolean =>
    folder === null ? folderTree.data?.canChange === true : folders?.find((candidate) => candidate.id === folder)?.canChange === true;
  // Only a document or a file has a folder a drop is meant for; a settings page, a module's place or the empty
  // editor says where files go instead of putting them at the top unasked.
  let dropTarget: PaneDropTarget;
  if (shownFile !== null) {
    const file = files.data?.find((candidate) => candidate.id === shownFile);
    dropTarget =
      file === undefined
        ? { kind: "none" }
        : file.canChange
          ? { kind: "replace", file }
          : { kind: "refused", reason: t("files.drop.cannotReplace", { name: file.name }) };
  } else if (documentId !== undefined) {
    const document = byId.get(documentId);
    const folder = document?.folder ?? null;
    dropTarget =
      document === undefined
        ? { kind: "none" }
        : mayAddTo(folder)
          ? { kind: "upload", folder, where: folderName(folder) }
          : { kind: "refused", reason: t("files.upload.cannotHere", { folder: folderName(folder) }) };
  } else {
    dropTarget = { kind: "refused", reason: t("files.drop.notHere") };
  }
  /**
   * Says what an undo or a redo acted on; the same sentence twice in a row is changed a little, so it is read again.
   *
   * @param done - whether it was undone or redone
   * @param label - the change's label, or `null` for a change without one
   */
  const announceHistory = (done: "undone" | "redone", label: string | null): void => {
    const sentence = label === null ? t(`editor.history.${done}`) : t(`editor.history.${done}Label`, { label });
    setHistoryNote((previous) => (previous === sentence ? `${sentence}\u00a0` : sentence));
  };
  // Changing something in the place previewed in front keeps it: the person is working there now.
  const keepEdited = (): void => {
    if (preview !== null && preview === activeKey) {
      setPreview(null);
    }
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      {views.length > 0 ? <EditorTabs tabs={views} activeId={activeKey} onClose={close} onKeep={keep} onPin={pin} onReveal={reveal} presence={tabPresence} /> : null}
      <UnsavedCloseDialog
        documents={(asking?.unsaved ?? []).map((id) => ({
          id,
          name: names.get(id) ?? "…",
          mark: marks.get(id) ?? null,
          conflicts: asking?.conflicts.get(id) ?? 0,
          pending: ((snapshot) => (snapshot === undefined ? true : holdsUnsavedChanges(snapshot)))(findDocument(id)?.getSnapshot()),
        }))}
        open={asking !== null}
        busy={asking?.busy === true}
        failed={asking?.failed ?? 0}
        undiscarded={asking?.undiscarded ?? 0}
        onSave={() => (asking === null ? undefined : void saveAndClose(asking))}
        onDiscard={() => (asking === null ? undefined : void discardAndClose(asking))}
        onCancel={() => setAsking(null)}
        returnFocus={() => focusAfterAsking.current()}
      />
      <div
        ref={panelRef}
        id={PANEL_ID}
        tabIndex={-1}
        role={showsTab ? "tabpanel" : undefined}
        aria-labelledby={showsTab ? `editor-tab-${activeKey}` : undefined}
        onInput={keepEdited}
        onChange={keepEdited}
        onSubmit={keepEdited}
        onKeyDown={(event) => documentKeys(event, documentId, announceHistory)}
        className="flex min-h-0 flex-1 flex-col overflow-auto outline-none"
      >
        <PaneDrop projectId={projectId} target={dropTarget} className="flex min-h-0 flex-1 flex-col">
          <ForgetTabContext value={forget}>
            <Outlet context={project.data} />
          </ForgetTabContext>
        </PaneDrop>
      </div>
      <ShortcutSheet projectId={projectId} documentId={documentId} />
      <p aria-live="polite" className="sr-only">
        {historyNote}
      </p>
    </div>
  );
}
