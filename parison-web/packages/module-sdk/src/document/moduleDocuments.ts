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
 * Working with the calling module's own documents from code that is not their view: every document of one type, read
 * only, and one document, read and changed, for a contribution in another module's view or a place.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useEffect, useMemo, useState, useSyncExternalStore } from "react";

import type { DocumentHandle } from "../contracts/document.ts";
import type { DocumentStoreSnapshot, HostBridge } from "../contracts/host.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import type { DocumentSummaryView, ProblemKind } from "../contracts/protocol.ts";
import type { HostDocumentStore } from "./store/store.ts";
import { useActingModule, useBridgeValue, useHostBridge, SlotsContext, ViewScopeContext } from "../host/bridge-helpers.ts";
import { documentHolder, type HeldDocument } from "../host/documents.ts";
import { usePlaceProjectId } from "../define/places.ts";

/**
 * One document of a module's own type, as {@link useModuleDocuments} returns it.
 *
 * @typeParam T - the content type
 * @category Document
 */
export interface ModuleDocumentView<T> {
  /** The document id. */
  readonly id: string;
  /** The name users see. */
  readonly name: string;
  /** The stored version the content was read at. */
  readonly version: number;
  /** The data version the content is stored in. */
  readonly dataVersion: number;
  /**
   * The content, parsed with the type's `parse`. For a type stored in parts it is the head alone,
   * `{ head, parts: {} }`, and {@link ModuleDocumentView.headOnly} is `true`.
   */
  readonly content: T;
  /**
   * Whether the document is stored in parts and `content` holds its head alone, `{ head, parts: {} }`.
   *
   * @remarks
   * A document stored in parts is never read whole here: its parts can be far larger than a list should load. Read
   * its parts with `useDocumentParts`, `useGrid` or `useObjectSet` in a view of the document.
   */
  readonly headOnly: boolean;
  /**
   * Where the document sits in the project, for people: the names of its folders from the top down, joined by
   * ` › `, such as `Chapters › 01 Harbor`; empty at the top of the project.
   *
   * @remarks
   * Display only. Teams arrange documents of every module in folders of their own, so two documents of one type can
   * share a name in different folders; show the location beside the name where names repeat. Never parse it, never
   * store it and never decide anything by it: it changes whenever someone renames or moves a folder, and a module
   * may assume nothing about where its documents live. It names only folders the person may see.
   *
   * @example
   * ```tsx
   * const casts = useModuleDocuments(CAST);
   * const repeated = new Set(casts.documents.map((cast) => cast.name).filter((name, at, all) => all.indexOf(name) !== at));
   * return casts.documents.map((cast) => (
   *   <li key={cast.id}>
   *     {cast.name}
   *     {repeated.has(cast.name) && cast.location !== "" ? <small> {cast.location}</small> : null}
   *   </li>
   * ));
   * ```
   */
  readonly location: string;
}

/**
 * Every document of one type in the project, as far as it is read.
 *
 * @typeParam T - the content type
 * @category Document
 */
export interface ModuleDocumentsView<T> {
  /** `loading` until the project's documents are listed and each of the type is read once; then `ready`. */
  readonly status: "loading" | "ready";
  /** The documents that could be read, ordered by id. */
  readonly documents: readonly ModuleDocumentView<T>[];
  /**
   * The ids of the documents that could not be read or parsed; they are tried again when they change, and with
   * {@link ModuleDocumentsView.retry}.
   */
  readonly failed: readonly string[];
  /**
   * Reads the documents in `failed` again, for every component of the page that shows them; `status` is `loading`
   * meanwhile. Does nothing while none failed.
   *
   * @remarks
   * Offer it where the person cannot go on without the documents: a read that failed for a moment, such as a lost
   * connection, is not repeated by itself.
   *
   * @example
   * ```tsx
   * const casts = useModuleDocuments(CAST);
   * return casts.failed.length === 0 ? null : <Button onClick={casts.retry}>Try again</Button>;
   * ```
   */
  readonly retry: () => void;
}

/**
 * A read that finished, kept per bridge so that every component reading the same document shares it.
 */
export type SettledRead =
  | { readonly version: number; readonly ok: true; readonly content: unknown; readonly headOnly: boolean }
  | { readonly version: number; readonly ok: false; readonly problem?: ProblemKind; readonly status?: number };

/**
 * The reads of a bridge: the finished ones and those in flight, by project and document.
 */
interface ReadCache {
  /** The finished reads. */
  readonly settled: Map<string, SettledRead>;
  /** The reads in flight, with the version they were started for. */
  readonly pending: Map<string, { readonly version: number; readonly done: Promise<SettledRead> }>;
  /** Called when a failed read starts again and when it finishes, by the components that show the documents. */
  readonly retried: Set<() => void>;
}

/** The read caches by bridge; a bridge that is dropped takes its cache with it. */
const caches = new WeakMap<HostBridge, ReadCache>();

/**
 * Returns the read cache of a bridge.
 *
 * @param bridge - the bridge
 * @returns its cache
 */
function cacheOf(bridge: HostBridge): ReadCache {
  let cache = caches.get(bridge);
  if (cache === undefined) {
    cache = { settled: new Map(), pending: new Map(), retried: new Set() };
    caches.set(bridge, cache);
  }
  return cache;
}

/**
 * Reads one document at a version, or joins the read already in flight for it.
 *
 * @param bridge - the bridge
 * @param projectId - the project
 * @param summary - the document as listed
 * @returns the finished read
 */
export function readAt(bridge: HostBridge, projectId: string, summary: DocumentSummaryView): Promise<SettledRead> {
  const cache = cacheOf(bridge);
  const key = `${projectId}\u0000${summary.id}`;
  const pending = cache.pending.get(key);
  if (pending !== undefined && pending.version === summary.version) {
    return pending.done;
  }
  const done = bridge.readDocument(projectId, summary.id, null).then(
    (result): SettledRead =>
      result.kind === "read"
        ? { version: result.read.summary.version, ok: true, content: result.read.content, headOnly: result.read.parts === "head" }
        : { version: summary.version, ok: false, ...(result.kind === "problem" ? { problem: result.problem, status: result.status } : {}) },
    (): SettledRead => ({ version: summary.version, ok: false, problem: "network", status: 0 }),
  );
  cache.pending.set(key, { version: summary.version, done });
  void done.then((settled) => {
    if (cache.pending.get(key)?.done === done) {
      cache.pending.delete(key);
    }
    const before = cache.settled.get(key);
    if (before === undefined || before.version <= settled.version) {
      cache.settled.set(key, settled);
    }
  });
  return done;
}

/**
 * Returns every document of one of the calling module's own document types in the project, read only; the component
 * re-renders when one is added, changed or removed.
 *
 * @remarks
 * This is how module code that has no document of its own works with its data: a component the module contributes to
 * another module's slot, such as a column in another module's grid, or a place. It reads only the calling module's
 * own types; another module's data reaches a contribution only through what that module's slot passes, so a module
 * can change how it stores its documents without breaking anyone. Inside a contribution the calling module is the
 * contributor, not the view it is shown in.
 *
 * The documents follow the project's listing of documents: one is read when it appears and again when its version
 * changes, and every component of the page that reads it shares the read. A document opened for editing elsewhere
 * shows here as last saved. Content is parsed with the type's `parse`; a document that cannot be read or parsed is
 * left out and listed in `failed`. Content is handed out in the data version it is stored in, `dataVersion`; while
 * a module has only one data version, that is always it. A document of a type stored in parts is read with its head
 * alone: its `content` is `{ head, parts: {} }` and its `headOnly` is `true`, so never take the empty `parts` for
 * the document's parts.
 *
 * The project is the surrounding view's, else the surrounding place's, else the project the shell has open, which is
 * the one every contribution renders in; pass `projectId` only to read another project.
 *
 * To change one of the documents, use {@link useModuleDocument}.
 *
 * @example
 * ```tsx
 * // In a column NPC contributes to Translation's grid: the characters of every cast, by speaker.
 * const casts = useModuleDocuments(CAST);
 * const bySpeaker = useMemo(() => indexBySpeaker(casts.documents), [casts.documents]);
 * ```
 *
 * @typeParam T - the content type
 * @param type - one of the calling module's document types
 * @param projectId - the project, when it is not the one the code runs in
 * @returns the documents as far as they are read
 * @throws Error if called outside the host's provider, outside module code, for another module's type, or where no
 *   project is known and `projectId` is not given
 *
 * @category Document
 */
export function useModuleDocuments<T>(type: DocumentTypeRef<T>, projectId?: string): ModuleDocumentsView<T> {
  const bridge = useHostBridge("useModuleDocuments");
  const project = useOwnDocumentProject("useModuleDocuments", type, projectId);

  const subscribe = useCallback((listener: () => void) => bridge.subscribeProjectWork(project, listener), [bridge, project]);
  const read = useCallback(() => bridge.projectWork(project), [bridge, project]);
  const work = useBridgeValue(subscribe, read, Object.is);
  const listed = useMemo(
    () =>
      work.documents
        .filter((summary) => summary.module === type.module && summary.type === type.name)
        .slice()
        .sort((left, right) => (left.id < right.id ? -1 : left.id > right.id ? 1 : 0)),
    [work.documents, type.module, type.name],
  );
  const signature = listed.map((summary) => `${summary.id}@${summary.version}`).join(",");

  // Bumped whenever a read this component waits for settles, so the shared cache is looked at again.
  const [, setSettledCount] = useState(0);
  useEffect(() => {
    let live = true;
    const cache = cacheOf(bridge);
    for (const summary of listed) {
      const known = cache.settled.get(`${project}\u0000${summary.id}`);
      if (known === undefined || known.version < summary.version) {
        void readAt(bridge, project, summary).then(() => {
          if (live) {
            setSettledCount((count) => count + 1);
          }
        });
      }
    }
    return () => {
      live = false;
    };
    // The signature names every listed document and its version; the list itself is a new array on every listing.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bridge, project, signature]);

  useEffect(() => {
    const { retried } = cacheOf(bridge);
    const look = (): void => setSettledCount((count) => count + 1);
    retried.add(look);
    return () => {
      retried.delete(look);
    };
  }, [bridge]);

  const cache = cacheOf(bridge);
  const reads = listed.map((summary) => cache.settled.get(`${project}\u0000${summary.id}`));
  const readsKey = reads.map((each) => (each === undefined ? "-" : `${each.version}${each.ok ? "" : "!"}`)).join(",");
  const options = type.options;
  return useMemo((): ModuleDocumentsView<T> => {
    const documents: ModuleDocumentView<T>[] = [];
    const failed: string[] = [];
    let waiting = work.status === "loading";
    listed.forEach((summary, index) => {
      const settled = reads[index];
      if (settled === undefined) {
        waiting = true;
        return;
      }
      if (!settled.ok) {
        failed.push(summary.id);
        return;
      }
      try {
        const content = options.parse === undefined ? (settled.content as T) : options.parse(settled.content);
        documents.push(
          Object.freeze({
            id: summary.id,
            name: summary.name,
            version: settled.version,
            dataVersion: summary.dataVersion,
            content,
            headOnly: settled.headOnly,
            location: summary.location ?? "",
          }),
        );
      } catch {
        failed.push(summary.id);
      }
    });
    const retry = (): void => {
      const again = listed.filter((summary) => failed.includes(summary.id) && !cacheOf(bridge).pending.has(`${project}\u0000${summary.id}`));
      if (again.length === 0) {
        return;
      }
      const { settled, retried } = cacheOf(bridge);
      const tell = (): void => [...retried].forEach((look) => look());
      for (const summary of again) {
        settled.delete(`${project}\u0000${summary.id}`);
        void readAt(bridge, project, summary).then(tell);
      }
      tell();
    };
    return Object.freeze({
      status: waiting ? "loading" : "ready",
      documents: Object.freeze(documents),
      failed: Object.freeze(failed),
      retry,
    });
    // The reads are looked up from the shared cache on every render; their key says when they changed.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [bridge, project, listed, readsKey, work.status, options]);
}

/**
 * Checks that the calling code is module code asking for its own type, and finds the project it works in.
 *
 * @param hook - the hook's name, for the messages
 * @param type - the document type asked for
 * @param projectId - the project the caller named, if any
 * @returns the project id
 * @throws Error if called outside module code, for another module's type, or where no project is known
 */
export function useOwnDocumentProject(hook: string, type: DocumentTypeRef<unknown>, projectId: string | undefined): string {
  const acting = useActingModule();
  const view = useContext(ViewScopeContext);
  const place = usePlaceProjectId();
  const slots = useContext(SlotsContext);
  if (acting === null) {
    throw new Error(`${hook} only works in module code: call it in a module view, a place or a contributed component.`);
  }
  if (acting !== type.module) {
    throw new Error(
      `${hook} ${hook === "useModuleDocuments" || hook === "useModuleParts" || hook === "useObjectSearch" ? "reads only" : "reads and changes only"} the calling module's own documents: ${acting} asked for ${type.module}/${type.name}. Another module's data reaches you through what its slot passes.`,
    );
  }
  const project = projectId ?? view?.context.project.id ?? place ?? slots?.snapshot().projectId ?? null;
  if (project === null) {
    throw new Error(`${hook} needs a project: call it in a module view, a place or a contribution, or pass the project's id.`);
  }
  return project;
}

/**
 * One of the calling module's own documents, as {@link useModuleDocument} returns it.
 *
 * @remarks
 * - `loading`: the document is being read.
 * - `ready`: the document is open; `document` is its handle, the same a view gets from `useDocument`.
 * - `missing`: the project has no document of the type with the id, or it was deleted.
 * - `failed`: it could not be read, for example offline; `retry` reads it again.
 *
 * More states may follow in a minor release; treat one you do not know like `loading`.
 *
 * @typeParam T - the content type
 * @category Document
 */
export type ModuleDocumentState<T> =
  | {
      /** The document is being read. */
      readonly status: "loading";
    }
  | {
      /** The document is open. */
      readonly status: "ready";
      /** The document id. */
      readonly id: string;
      /** The name users see. */
      readonly name: string;
      /** The document's handle: its content, changes, saving and undo. */
      readonly document: DocumentHandle<T>;
      /**
       * Whether the document is stored in parts and was read with its head alone: `document.content` is
       * `{ head, parts: {} }`, `document.canEdit` is `false`, and `document.change` is refused with a console
       * warning, since a whole save would remove every part.
       */
      readonly headOnly: boolean;
    }
  | {
      /** There is no such document of the type in the project. */
      readonly status: "missing";
    }
  | {
      /** The document could not be read. */
      readonly status: "failed";
      /** Why, as the host reports it. */
      readonly message: string;
      /** Reads the document again. */
      readonly retry: () => void;
    };

/** Where the opening of one document stands, for the project, document, type and attempt in `key`. */
type HoldState =
  | { readonly key: string; readonly kind: "loading" }
  | { readonly key: string; readonly kind: "held"; readonly store: HostDocumentStore }
  | { readonly key: string; readonly kind: "missing" }
  | { readonly key: string; readonly kind: "failed"; readonly message: string };

/** The state while a document is read. */
const LOADING: ModuleDocumentState<never> = Object.freeze({ status: "loading" });

/** The state of a document that is not there. */
const MISSING: ModuleDocumentState<never> = Object.freeze({ status: "missing" });

/**
 * Does nothing; the unsubscribe function while no store is open.
 *
 * @returns nothing
 */
const NOTHING_TO_STOP = (): void => undefined;

/**
 * Reads and changes one of the calling module's own documents from anywhere in the module: a component it contributes
 * to another module's view, a place, or a part of its own view that works on a second document.
 *
 * @remarks
 * The document is opened in the same kind of store a view of it gets: content, undo history, automatic saving, merging
 * with other people's changes, the local backup and the read-only states all work as with {@link useDocument}. A
 * document that is open in a tab at the same time shares that tab's store, so both show every change at once. While
 * the component is mounted the store re-reads the document every 30 s and when the window regains focus; when the
 * last component using it unmounts and no tab has the document open, it is saved and closed.
 *
 * Only the calling module's own types are allowed. Inside a contribution the calling module is the contributor, not
 * the module whose view shows it: a contribution never writes another module's documents; it keeps what it knows in
 * its own and refers to the host's items by their ids.
 *
 * A document of a type stored in parts is opened with its head alone: `headOnly` is `true`, the content is
 * `{ head, parts: {} }`, and the handle takes no changes (`canEdit` is `false`); its head and parts are changed in a
 * view of it with `useDocumentParts`, `useGrid` and `useObjectSet`.
 *
 * The person's role applies as everywhere: without edit rights `document.canEdit` is `false` and changes are
 * ignored. A document whose module is turned off in the project can be read, but its saves are refused, so it turns
 * read only (`moduleUnavailable`) with the changes kept in the local backup. Offline, changes wait and saving
 * retries; a document that cannot be read at all is `failed`, with `retry`.
 *
 * The project is the one the code runs in, as for {@link useModuleDocuments}. An error thrown by the type's `parse`
 * or `validate` is thrown from this hook, as from `useDocument`, so the surrounding error boundary shows it; around a
 * contribution, its outlet shows the fallback.
 *
 * @example
 * ```tsx
 * // In NPC's popover inside Translation's grid: add the line's speaker to a cast, in NPC's own document.
 * const cast = useModuleDocument(CAST, castId);
 * if (cast.status !== "ready") return null;
 * return (
 *   <Button
 *     disabled={!cast.document.canEdit}
 *     onClick={() => cast.document.change((current) => addCharacter(current, entry.speaker), { label: t("cast.add") })}
 *   >
 *     {t("cast.addSpeaker", { speaker: entry.speaker })}
 *   </Button>
 * );
 * ```
 *
 * @typeParam T - the content type
 * @param type - one of the calling module's document types
 * @param id - the document id
 * @param projectId - the project, when it is not the one the code runs in
 * @returns the document's state, with its handle once it is open
 * @throws Error if called outside the host's provider, outside module code, for another module's type, or where no
 *   project is known and `projectId` is not given; and whatever the type's `parse` or `validate` throws
 *
 * @category Document
 */
export function useModuleDocument<T>(type: DocumentTypeRef<T>, id: string, projectId?: string): ModuleDocumentState<T> {
  const bridge = useHostBridge("useModuleDocument");
  const project = useOwnDocumentProject("useModuleDocument", type, projectId);
  const viewStore = useContext(ViewScopeContext)?.store ?? null;
  const holder = useMemo(() => documentHolder(bridge, viewStore), [bridge, viewStore]);
  const [attempt, setAttempt] = useState(0);
  const key = `${project}\u0000${id}\u0000${type.module}/${type.name}\u0000${String(attempt)}`;
  const [hold, setHold] = useState<HoldState>({ key, kind: "loading" });
  const current: HoldState | null = hold.key === key ? hold : null;
  const typeRef = type as DocumentTypeRef<unknown>;

  useEffect(() => {
    let live = true;
    let held: HeldDocument | null = null;
    const controller = new AbortController();
    const take = (taken: HeldDocument): void => {
      const summary = taken.store.getSnapshot().summary;
      if (summary.module !== typeRef.module || summary.type !== typeRef.name) {
        taken.release();
        setHold({ key, kind: "missing" });
        return;
      }
      held = taken;
      setHold({ key, kind: "held", store: taken.store });
    };
    const open = holder.hold(project, id, typeRef);
    if (open !== null) {
      take(open);
    } else {
      void bridge.readDocument(project, id, null, controller.signal).then(
        (result) => {
          if (!live) {
            return;
          }
          if (result.kind === "read") {
            const summary = result.read.summary;
            if (summary.module !== typeRef.module || summary.type !== typeRef.name) {
              setHold({ key, kind: "missing" });
              return;
            }
            const taken = holder.hold(project, result.read, typeRef);
            if (taken !== null) {
              take(taken);
            }
          } else if (result.kind === "problem") {
            setHold(result.problem === "gone" ? { key, kind: "missing" } : { key, kind: "failed", message: result.message });
          }
        },
        (error: unknown) => {
          if (live) {
            setHold({ key, kind: "failed", message: error instanceof Error ? error.message : String(error) });
          }
        },
      );
    }
    return () => {
      live = false;
      controller.abort();
      held?.release();
    };
    // The key names the project, the document, the type and the attempt.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [holder, key]);

  const store = current?.kind === "held" ? current.store : null;
  const subscribe = useCallback(
    (listener: () => void) =>
      store === null
        ? NOTHING_TO_STOP
        : store.subscribe(() => {
            if (store.isClosed()) {
              // Closed under the hook, as at sign-out: open it again.
              setAttempt((count) => count + 1);
            }
            listener();
          }),
    [store],
  );
  const getSnapshot = useCallback((): DocumentStoreSnapshot | null => (store === null ? null : store.getSnapshot()), [store]);
  const snapshot = useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
  useEffect(() => (store === null ? undefined : store.attachView()), [store]);
  const retry = useCallback(() => setAttempt((count) => count + 1), []);

  const state = useMemo((): ModuleDocumentState<T> => {
    if (current === null || current.kind === "loading" || (current.kind === "held" && snapshot === null)) {
      return LOADING;
    }
    if (current.kind === "missing") {
      return MISSING;
    }
    if (current.kind === "failed") {
      return Object.freeze({ status: "failed", message: current.message, retry });
    }
    return Object.freeze({
      status: "ready",
      id: snapshot?.summary.id ?? id,
      name: snapshot?.summary.name ?? "",
      // The store parsed the content with the type's options, so the handle holds content of the type.
      document: snapshot?.handle as DocumentHandle<T>,
      headOnly: current.store.headOnly,
    });
  }, [current, snapshot, retry, id]);
  const fault = store?.fault() ?? null;
  if (fault !== null) {
    throw fault.error;
  }
  return state;
}
