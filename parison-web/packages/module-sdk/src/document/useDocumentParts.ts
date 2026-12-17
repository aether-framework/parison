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
 * The hook through which a view works with a document stored in parts.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from "react";

import type { SaveState } from "../contracts/document.ts";
import type { DocumentOwnership, DocumentStore, HostBridge, PartsSaveSource } from "../contracts/host.ts";
import { useViewScope } from "../host/bridge-helpers.ts";
import { PartsStore, type PartReplaced, type PartsLayerKept, type PartsSnapshot } from "./parts/parts.ts";
import { storeText } from "./store/strings.ts";

export type { PartConflict, PartReplaced, PartsLayerKept, PartsSnapshot, PartsStatus } from "./parts/parts.ts";

/**
 * The options of {@link useDocumentParts}.
 *
 * @category Document
 */
export interface DocumentPartsOptions {
  /**
   * The keys this view wants loaded, such as the chunks in its viewport; replaced whenever the list changes.
   *
   * @defaultValue none; the view calls {@link DocumentParts.want} itself or works with the head alone
   */
  readonly keys?: readonly string[];
}

/**
 * A document stored in parts as a view sees it: the head, the parts it asked for, and the means to change them.
 *
 * @typeParam H - the head, as the module's head codec encodes it
 * @typeParam P - a part, as the module's part codecs encode it
 * @category Document
 */
export interface DocumentParts<H, P> extends PartsSnapshot<H, P> {
  /**
   * Which of the person's tabs writes the document.
   *
   * @remarks
   * - `here`: this tab writes.
   * - `otherTab`: another tab of the person writes; this one shows the document, follows that tab's saves and refuses
   *   every edit (`readOnly` is `otherTab`). Offer {@link DocumentParts.editHere}.
   * - `takingOver`: this tab is taking the document over and re-reads before it takes edits; edits are still refused.
   * - `opening`: no other tab writes, but the person just came back to a document they left a moment ago, and this tab
   *   first reads what others stored since; edits are still refused (`status` is `loading`, with the head shown).
   *
   * Offer editing only while it is `here`.
   */
  readonly writer: "here" | "otherTab" | "takingOver" | "opening";
  /**
   * Takes the document over from the person's tab that writes it, as the shell's "Edit here" does: that tab saves,
   * hands over what it could not save and reads from then on.
   *
   * @returns a promise that settles when this tab owns the document; it never rejects
   */
  editHere(): Promise<void>;
  /**
   * Replaces the keys this view wants loaded; parts not loaded yet are read in the background.
   *
   * @param keys - the keys, such as those of the chunks in the viewport; an empty list withdraws the wish
   */
  want(keys: readonly string[]): void;
  /**
   * Changes the head; the change is saved after a pause.
   *
   * @param update - computes the new head from the current one; never mutate the argument
   * @returns `true` when the change was taken, `false` while the head is not loaded or the document is read-only
   */
  editHead(update: (head: H) => H): boolean;
  /**
   * Changes, creates or removes a loaded part; the change is saved after a pause, with only the changed parts.
   *
   * @param key - the part's key; it must be in {@link PartsSnapshot.loadedKeys}
   * @param update - computes the new content from the current one, `undefined` when the part does not exist;
   *   returning `undefined` removes the part; never mutate the argument
   * @returns `true` when the change was taken, `false` while the part is not loaded or the document is read-only
   */
  editPart(key: string, update: (part: P | undefined) => P | undefined): boolean;
  /**
   * Removes a loaded part.
   *
   * @param key - the part's key
   * @returns `true` when the change was taken
   */
  removePart(key: string): boolean;
  /**
   * Saves every unsaved change now instead of after the pause.
   *
   * @returns a promise that settles when the save ended, successfully or not
   */
  flush(): Promise<void>;
  /**
   * Re-reads the head and the loaded parts that others changed since, where nothing local is unsaved.
   *
   * @returns a promise that settles when the reads ended
   */
  refresh(): Promise<void>;
  /**
   * Restores one part, the head alone, or the head and every part as they were at a time, on the server.
   *
   * @remarks
   * The restore is a new change in the history; the local unsaved changes of the restored parts are dropped.
   *
   * @param at - the time, an ISO 8601 instant within the history's retention
   * @param key - the part key, `@head` for the head alone, or absent for the head and every part
   * @returns a promise of `true` when the server restored, `false` when it refused; `message` says why
   */
  restore(at: string, key?: string): Promise<boolean>;
  /**
   * Forgets conflicts listed in `conflicts`, and the person's versions they held: the saved values stay.
   *
   * @param keys - the keys whose conflicts to dismiss; every conflict when absent
   */
  dismissConflicts(keys?: readonly string[]): void;
  /**
   * Saves the person's held version of a conflict after all, over the value that stands now.
   *
   * @param id - the conflict's id from `conflicts`
   * @returns `true` when the change was taken; `false` while the document cannot be edited, the part is not loaded,
   *   or no such conflict is listed
   */
  keepMine(id: string): boolean;
  /**
   * Drops the person's held version of a conflict; the saved value stays.
   *
   * @param id - the conflict's id from `conflicts`
   * @returns `true` when such a conflict was listed
   */
  takeTheirs(id: string): boolean;
  /**
   * Listens for values of the person that another person's decision replaced: someone kept their own version over
   * the person's saved value. Tell the person what was replaced and by whom, and offer {@link PartReplaced.undo}.
   *
   * @param listener - called once per replaced place
   * @returns a function that stops listening
   */
  onReplaced(listener: (replaced: PartReplaced) => void): () => void;
  /**
   * Listens for layers the person deleted from the head that stay, because documents still use the objects on them.
   *
   * @remarks
   * The server refuses to drop a layer of a guarded kind while a document refers to one of its objects. Whatever else
   * the person changed since, exactly the layers the server names come back, where they were and with what the person
   * had changed in them before; everything else is saved. Say which layers stayed and who uses them. A layer that
   * stayed while nobody listened, such as right after a reload, is told to the first listener.
   *
   * @example
   * ```ts
   * useEffect(
   *   () => parts.onLayersKept((layers) => {
   *     for (const { content, documents } of layers) {
   *       toast({ kind: "info", message: t("layerStays", { layer: nameOf(content), users: documents.map((each) => each.name).join(", ") }) });
   *     }
   *   }),
   *   [parts.onLayersKept],
   * );
   * ```
   *
   * @param listener - called with the layers of one refusal, in their order in the head
   * @returns a function that stops listening
   */
  onLayersKept(listener: (layers: readonly PartsLayerKept[]) => void): () => void;
}

/**
 * One store per document, shared by every hook in the views of that document.
 */
interface SharedStore {
  /** The store. */
  readonly store: PartsStore;
  /** How many hooks hold it. */
  holders: number;
  /** The store as it reports its save state to the document's store. */
  readonly source: PartsSaveSource;
  /** Stops following which tab of the person writes the document. */
  readonly unfollow: () => void;
  /** Stops reporting the save state to the document's store. */
  stopReporting: () => void;
}

/** Numbers the parts stores made in this page, so a closing store never overwrites a newer one's save state. */
let generations = 0;

/** The parts store of each document store the views of a document share. */
const shared = new WeakMap<DocumentStore, SharedStore>();

/**
 * Returns the shared parts store of a document, creating it on first use.
 *
 * @param documentStore - the view's document store
 * @param bridge - the bridge
 * @returns the shared entry
 */
function sharedStore(documentStore: DocumentStore, bridge: HostBridge): SharedStore {
  let entry = shared.get(documentStore);
  if (entry === undefined) {
    const store = PartsStore.open(bridge, documentStore.projectId, documentStore.documentId);
    generations += 1;
    const source: PartsSaveSource = { generation: generations, flush: () => store.flush() };
    store.settleDrafts = () => documentStore.flushDrafts?.();
    // Before the store has read anything: a tab that opens the document while another tab writes it never writes.
    const unfollow = followOwnership(documentStore, store);
    entry = { store, holders: 0, source, unfollow, stopReporting: () => undefined };
    shared.set(documentStore, entry);
    // The document's own store shows the parts store's saving in the shell's header, so "Saved" waits for the server.
    // Unsaved parts the backups do not hold are lost with the tab: the person is told at once, and the header says so
    // until they are saved.
    let isWarned = false;
    const report = (): void => {
      const snapshot = store.getSnapshot();
      const isUnsafe = snapshot.backupFull && snapshot.dirtyKeys.length > 0;
      const warning = isUnsafe ? storeText(bridge, "partsBackupFull", { document: documentStore.getSnapshot().summary.name }) : undefined;
      if (warning !== undefined && !isWarned) {
        bridge.toast({ kind: "error", message: warning });
      }
      isWarned = isUnsafe;
      documentStore.reportPartsSaveState?.(partsSaveState(snapshot, warning), source);
    };
    entry.stopReporting = store.subscribe(report);
    report();
  }
  return entry;
}

/**
 * Keeps a parts store reading while another tab of the person writes the document, and writing while this tab does.
 *
 * @remarks
 * The document's store holds this tab's seat in the tab coordination; its `ownership` decides for the parts as for a
 * whole document. A store that turns reading hands its unsaved changes over to the writing tab, and one that turns
 * writing takes them over ({@link PartsStore.setReading}). While the parts store reads, it re-reads whenever the
 * document's version moves, as when the writing tab saved.
 *
 * @param documentStore - the document's store
 * @param store - the parts store of the same document
 * @returns a function that stops following
 */
export function followOwnership(documentStore: Pick<DocumentStore, "getSnapshot" | "subscribe">, store: PartsStore): () => void {
  let reading: boolean | null = null;
  let version: number | null = null;
  const follow = (): void => {
    const snapshot = documentStore.getSnapshot() as Partial<ReturnType<DocumentStore["getSnapshot"]>> | undefined;
    const next = snapshot?.ownership === "otherTab";
    const now = snapshot?.summary?.version ?? null;
    if (next !== reading) {
      reading = next;
      void store.setReading(next);
    } else if (next && now !== version) {
      void store.refresh();
    }
    version = now;
  };
  follow();
  return documentStore.subscribe(follow);
}

/**
 * Tells which of the person's tabs writes the document, see {@link DocumentParts.writer}.
 *
 * @param snapshot - the parts store's snapshot
 * @param ownership - the part this tab has in the tab coordination, as the document's store says
 * @returns the writer
 */
function writerOf(snapshot: PartsSnapshot<unknown, unknown>, ownership: DocumentOwnership): DocumentParts<unknown, unknown>["writer"] {
  if (snapshot.readOnly === "otherTab") {
    return ownership === "otherTab" ? "otherTab" : "takingOver";
  }
  return snapshot.status === "loading" && snapshot.head !== undefined ? "opening" : "here";
}

/**
 * Turns a parts store's snapshot into the save state the document's header shows.
 *
 * @remarks
 * Unsaved work shows whatever else the store does: a store that still reads, or whose changes are refused, with
 * changes of the person it has not stored yet never counts as saved. Unsaved parts that did not fit into the backups
 * (`backupFull`) are not safe: they show as failed with the warning, as long as no refusal says more, until they are
 * saved, while the store goes on saving.
 *
 * @param snapshot - the parts store's snapshot
 * @param backupWarning - the translated text that names unsaved parts the backups do not hold; without it,
 *   `backupFull` does not change the state
 * @returns the state, or `null` when nothing is unsaved
 */
export function partsSaveState(snapshot: PartsSnapshot<unknown, unknown>, backupWarning?: string): SaveState | null {
  const state = changesState(snapshot);
  const isRefused = state?.status === "failed" && !state.retryable;
  if (backupWarning !== undefined && snapshot.backupFull && snapshot.dirtyKeys.length > 0 && !isRefused) {
    return { status: "failed", message: backupWarning, retryable: true };
  }
  return state;
}

/**
 * Turns a parts store's snapshot into the save state of its changes, backups aside.
 *
 * @param snapshot - the parts store's snapshot
 * @returns the state, or `null` when nothing is unsaved
 */
function changesState(snapshot: PartsSnapshot<unknown, unknown>): SaveState | null {
  switch (snapshot.status) {
    case "pending":
      return { status: "pending" };
    case "saving":
      return { status: "saving" };
    case "failed":
      return { status: "failed", message: snapshot.message ?? "", retryable: true };
    case "rejected":
      return { status: "failed", message: snapshot.message ?? [...snapshot.rejected.values()][0] ?? "", retryable: false };
    case "loading":
      if (snapshot.dirtyKeys.length > 0) {
        return snapshot.message === null ? { status: "pending" } : { status: "failed", message: snapshot.message, retryable: true };
      }
      return null;
    case "readOnly":
      if (snapshot.dirtyKeys.length > 0) {
        // Another tab takes the changes over; any other reason keeps them from being stored.
        return snapshot.readOnly === "otherTab" ? { status: "pending" } : { status: "failed", message: snapshot.message ?? "", retryable: false };
      }
      return null;
    default:
      return snapshot.rejected.size > 0 ? { status: "failed", message: [...snapshot.rejected.values()][0] ?? "", retryable: false } : null;
  }
}

/**
 * Counts one more holder of a document's shared parts store.
 *
 * @remarks
 * The last holder to let go closes the store, after the current commit, so a remount in the same commit (as under
 * StrictMode) keeps it.
 *
 * @param documentStore - the view's document store
 * @param store - the parts store the holder uses
 * @returns a function that lets go of the store
 */
function holdStore(documentStore: DocumentStore, store: PartsStore): () => void {
  const entry = shared.get(documentStore);
  if (entry === undefined || entry.store !== store) {
    return () => undefined;
  }
  entry.holders++;
  return () => {
    entry.holders--;
    void Promise.resolve().then(() => {
      if (entry.holders === 0 && shared.get(documentStore) === entry) {
        shared.delete(documentStore);
        entry.unfollow();
        void entry.store.close().then(() => {
          entry.stopReporting();
          documentStore.reportPartsSaveState?.(null, entry.source);
        });
      }
    });
  };
}

/**
 * Works with the view's document as a document stored in parts: loads the head and the parts in view, and saves
 * only the parts that changed.
 *
 * @remarks
 * Use it in a view of a document type the module declares as stored in parts, instead of `useDocument`, whenever the
 * document is too large to hold whole, such as a map with its grid chunks.
 *
 * - **Loading.** The head is read when the first hook of the document mounts. Parts are read when a view wants them,
 *   in requests of at most 2048 keys; while they load, they are missing from `parts` and `loadedKeys`. A part known
 *   not to exist is in `loadedKeys` but not in `parts`. Clean parts no view wants are dropped once more than 4096 are
 *   loaded.
 * - **Saving.** A change is saved after a pause of 800 ms, at the latest 4 s after the first unsaved change, and sends
 *   only the changed parts and the head if it changed, with the revision each was based on. Large changes are split
 *   into several requests.
 * - **The head goes last.** A save that needs several requests sends the parts first and the head with the last
 *   request, so a head never names parts that are not saved yet; other readers may see the saved parts beside the
 *   previous head until the last request is stored.
 * - **Conflicts.** When someone else saved a changed part in between, the store re-reads that part and merges it per
 *   property and saves again. Where both changed a place, or one removed what the other changed, the saved value
 *   stays and the person's version is held: listed in `conflicts` and kept in the browser until the person decides
 *   with `keepMine` or `takeTheirs`. Nothing someone else saved is replaced by a change made without seeing it.
 * - **Refused parts.** A part the server refuses, for example as invalid or too large, is listed in `rejected` with
 *   the server's explanation and kept unsaved and backed up until it changes; every other part is still saved.
 * - **Backups.** Unsaved parts are backed up in the browser per part, at most 256 parts and 2 MiB; `backupFull` says
 *   when more are unsaved. The person is then told at once, and the shell's header shows the document as not safe
 *   until those parts are saved: they are lost if the tab closes first. A backup is taken over by the person's writing tab once the tab that wrote it is gone or
 *   handed it over.
 * - **One writing tab.** Of the tabs in which one person has the document open, one writes; the others show it with
 *   `readOnly` `otherTab`, refuse every edit, save nothing and follow the writing tab's saves. The shell offers to
 *   edit here instead; the tab that wrote saves once and hands what is left over through its backup, and the tab that
 *   takes over re-reads before it takes edits.
 * - **Read-only.** For a viewer, a document whose module was updated or is missing, a deleted document, and a tab
 *   another tab of the person writes in, `readOnly` names the reason, and every edit returns `false`.
 *
 * Every view of one document shares one store, so two panels see the same unsaved changes.
 *
 * @example
 * ```tsx
 * interface Head { readonly title: string }
 * interface Cells { readonly values: readonly number[] }
 *
 * function BoardView(): ReactElement {
 *   const keys = useMemo(() => visibleChunks(viewport).map((chunk) => `cells/${chunk.x},${chunk.y}`), [viewport]);
 *   const board = useDocumentParts<Head, Cells>({ keys });
 *   const paint = (key: string, index: number, value: number): void => {
 *     board.editPart(key, (cells) => {
 *       const values = [...(cells?.values ?? new Array<number>(1024).fill(0))];
 *       values[index] = value;
 *       return { values };
 *     });
 *   };
 *   return <Grid parts={board.parts} loaded={board.loadedKeys} onPaint={paint} title={board.head?.title ?? ""} />;
 * }
 * ```
 *
 * @typeParam H - the head
 * @typeParam P - a part
 * @param options - the keys the view wants loaded
 * @returns the document's head, parts and state, with the functions that change them
 * @throws Error when called outside a module view
 * @category Document
 */
export function useDocumentParts<H, P>(options: DocumentPartsOptions = {}): DocumentParts<H, P> {
  const { scope, bridge } = useViewScope("useDocumentParts");
  const documentStore = scope.store;
  const store = useMemo(() => sharedStore(documentStore, bridge).store as PartsStore<H, P>, [documentStore, bridge]);
  const owner = useRef<symbol>(Symbol("useDocumentParts"));
  useEffect(() => {
    const release = holdStore(documentStore, store as PartsStore);
    const self = owner.current;
    return () => {
      store.want(self, []);
      release();
    };
  }, [store, documentStore]);
  const subscribe = useCallback((listener: () => void) => store.subscribe(listener), [store]);
  const getSnapshot = useCallback(() => store.getSnapshot(), [store]);
  const snapshot = useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
  const subscribeOwnership = useCallback((listener: () => void) => documentStore.subscribe(listener), [documentStore]);
  const readOwnership = useCallback(() => documentStore.getSnapshot().ownership, [documentStore]);
  const ownership = useSyncExternalStore(subscribeOwnership, readOwnership, readOwnership);
  const editHere = useCallback(() => documentStore.claimOwnership(), [documentStore]);
  const keyText = options.keys === undefined ? null : options.keys.join("\n");
  useEffect(() => {
    if (keyText !== null) {
      store.want(owner.current, keyText === "" ? [] : keyText.split("\n"));
    }
  }, [store, keyText]);
  return useMemo(
    () => ({
      ...snapshot,
      writer: writerOf(snapshot, ownership),
      editHere,
      want: (keys: readonly string[]) => store.want(owner.current, keys),
      editHead: (update: (head: H) => H) => store.editHead(update),
      editPart: (key: string, update: (part: P | undefined) => P | undefined) => store.editPart(key, update),
      removePart: (key: string) => store.editPart(key, () => undefined),
      flush: () => store.flush(),
      refresh: () => store.refresh(),
      restore: (at: string, key?: string) => store.restore(at, key),
      dismissConflicts: (keys?: readonly string[]) => store.dismissConflicts(keys),
      keepMine: (id: string) => store.keepMine(id),
      takeTheirs: (id: string) => store.takeTheirs(id),
      onReplaced: (listener: (replaced: PartReplaced) => void) => store.onReplaced(listener),
      onLayersKept: (listener: (layers: readonly PartsLayerKept[]) => void) => store.onLayersKept(listener),
    }),
    [snapshot, store, ownership, editHere],
  );
}
