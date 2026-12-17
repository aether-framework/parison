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
 * The registry of the shell's document stores.
 *
 * @packageDocumentation
 */

import type { DocumentCloseOptions, DocumentStore, DocumentStoreRegistry, HostBridge, HostLocks } from "../contracts/host.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import { DOCUMENT_CHANNEL, DOCUMENT_TIMING, type BackupReason, type DocumentRead } from "../contracts/protocol.ts";
import { clearPartBackups } from "../document/parts/parts.ts";
import { clearUserBackups } from "../document/store/backup.ts";
import { HostDocumentStore } from "../document/store/store.ts";
import { DOCUMENT_STRINGS, DOCUMENT_STRINGS_NAMESPACE } from "../document/store/strings.ts";
import { DocumentTabs } from "../document/store/tabs.ts";
import { releaseViewStates } from "./bridge-helpers.ts";

/**
 * Creates the registry that keeps one document store per open document.
 *
 * @remarks
 * The shell creates one registry for its lifetime. Every store it opens reads, saves, migrates and backs up through
 * the given bridge and takes its time from the bridge's clock. Creating the registry registers the stores' own
 * notices under the namespace `parison.documents`, unless the shell registered that namespace itself, and opens the
 * tab channel `DOCUMENT_CHANNEL` through the bridge.
 *
 * Each store applies the options of its document type: `parse` on every content from the server, `describe` in the
 * notices about replaced and skipped changes, and `validate` after every merge. Saving follows `DOCUMENT_TIMING`:
 * 800 ms after the last change, at the latest 4 s after the first, one save in flight at a time. A refused save is
 * handled by its problem kind:
 *
 * - `version-conflict`: re-read, merge per property with the local change winning, save again;
 * - `data-version`: back up, read-only `moduleUpdated`; nothing is merged across data versions;
 * - `migration-failed`, `module-missing`: back up, read-only `moduleUnavailable` with the server's detail;
 * - `rejected`: after a merge, the review with the server's reason; otherwise `failed`, not retried;
 * - `unauthenticated`: `signedOut`, backed up, the shell told through `sessionExpired`; {@link DocumentStoreRegistry.resume}
 *   continues;
 * - `forbidden`: back up, `failed` with the changes still editable, permissions refreshed, and a retry with growing
 *   pauses, since an expired XSRF token answers 403 too; read-only `role` only once the refreshed permissions no
 *   longer allow editing;
 * - `gone`: read-only `gone` with the local content kept visible, and the document's backups removed;
 * - `network`, `server`: `failed`, retried after 1, 2, 4 … 30 s, and never sooner than a `Retry-After` asks.
 *
 * Tabs agree on the owner of a document with the bridge's Web Locks when it has them, and with leases over the
 * channel otherwise; the registry follows the window's visibility for that.
 *
 * @example
 * ```ts
 * const registry = createDocumentStoreRegistry(bridge);
 * const store = registry.open(projectId, read, view?.documentType ?? null);
 * window.addEventListener("beforeunload", (event) => {
 *   if (registry.dirtyStores().length > 0) event.preventDefault();
 * });
 * ```
 *
 * @param bridge - the shell's bridge
 * @returns the registry
 */
export function createDocumentStoreRegistry(bridge: HostBridge): DocumentStoreRegistry {
  if (!bridge.hasMessages(DOCUMENT_STRINGS_NAMESPACE)) {
    bridge.registerMessages(DOCUMENT_STRINGS_NAMESPACE, DOCUMENT_STRINGS);
  }
  const channel = bridge.channel(DOCUMENT_CHANNEL);
  let locks: HostLocks | null = null;
  try {
    locks = bridge.locks?.() ?? null;
  } catch {
    // A browser that refuses the locks, as some do in private windows, leaves the leases.
  }
  const tabs = new DocumentTabs(channel, bridge.clock, undefined, DOCUMENT_TIMING, locks);
  bridge.subscribeActivity((activity) => {
    if (activity !== "focus") {
      tabs.setVisible(activity === "visible");
    }
  });
  const services = {
    bridge,
    tabs,
    hasChannel: channel !== null,
    timing: DOCUMENT_TIMING,
  };
  const stores = new Map<string, HostDocumentStore>();
  // The documents the shell opened and has not closed since, and how many holders in module code keep each open.
  const openedByShell = new Set<string>();
  const holds = new Map<string, number>();

  /**
   * Opens a document's store, or returns the open one; see {@link DocumentStoreRegistry.open}.
   *
   * @param projectId - the project
   * @param seed - a read of the document
   * @param documentType - the type whose options the store applies, or `null`
   * @returns the store
   * @throws Error if the type differs from the seed's, or the type's `parse` throws on the seed
   */
  const openStore = (projectId: string, seed: DocumentRead, documentType: DocumentTypeRef<unknown> | null): HostDocumentStore => {
    if (documentType !== null && (documentType.module !== seed.summary.module || documentType.name !== seed.summary.type)) {
      throw new Error(
        `The document ${seed.summary.id} is of type ${seed.summary.module}/${seed.summary.type}, not ${documentType.module}/${documentType.name}.`,
      );
    }
    const open = stores.get(seed.summary.id);
    if (open !== undefined) {
      // A close that is still saving is overtaken: the store stays open with everything typed into it.
      open.cancelClose();
      if (documentType !== null) {
        open.adoptType(documentType);
      }
      open.acceptSeed(seed);
      return open;
    }
    const store = new HostDocumentStore(projectId, seed, documentType, services);
    stores.set(seed.summary.id, store);
    storeRegistries.set(store, registry);
    return store;
  };

  /**
   * Closes a store and forgets it, unless it was opened again meanwhile.
   *
   * @param store - the store
   * @param save - whether to make one save attempt first
   * @returns a promise that settles when the store is closed or was opened again
   */
  const closeStore = async (store: HostDocumentStore, save: boolean): Promise<void> => {
    await store.close(save);
    if (stores.get(store.documentId) === store && store.isClosed()) {
      stores.delete(store.documentId);
      releaseViewStates(bridge, store.projectId, store.documentId);
    }
  };

  const registry: DocumentStoreRegistry = {
    open(projectId: string, seed: DocumentRead, documentType: DocumentTypeRef<unknown> | null): DocumentStore {
      const store = openStore(projectId, seed, documentType);
      openedByShell.add(seed.summary.id);
      return store;
    },
    find(documentId: string): DocumentStore | null {
      return stores.get(documentId) ?? null;
    },
    async close(documentId: string, options?: DocumentCloseOptions): Promise<void> {
      openedByShell.delete(documentId);
      const store = stores.get(documentId);
      if (store === undefined) {
        return;
      }
      const save = options?.save ?? true;
      if (save && (holds.get(documentId) ?? 0) > 0) {
        // Module code still works with the document: save, and keep the store open for it.
        await store.getSnapshot().handle.flush();
        return;
      }
      holds.delete(documentId);
      await closeStore(store, save);
    },
    dirtyStores(): readonly DocumentStore[] {
      // Typing a view still holds counts as unsaved as well: the page must not go away over it unasked.
      return [...stores.values()].filter((store) => store.isDirty() || store.hasDrafts());
    },
    backupAll(reason?: BackupReason): void {
      for (const store of stores.values()) {
        store.backup(reason);
      }
    },
    resume(): void {
      for (const store of stores.values()) {
        store.resume();
      }
    },
    clearBackups(username: string): void {
      clearUserBackups(bridge.storage(), username);
      clearPartBackups(bridge.storage(), username);
    },
  };

  holders.set(registry, {
    hold: (projectId, seed, documentType) => {
      const store = typeof seed === "string" ? stores.get(seed) : openStore(projectId, seed, documentType);
      if (store === undefined || store.isClosed()) {
        return null;
      }
      const summary = store.getSnapshot().summary;
      if (summary.module !== documentType.module || summary.type !== documentType.name) {
        return null;
      }
      store.cancelClose();
      store.adoptType(documentType);
      const id = store.documentId;
      holds.set(id, (holds.get(id) ?? 0) + 1);
      let held = true;
      return {
        store,
        release: () => {
          if (!held) {
            return;
          }
          held = false;
          const left = (holds.get(id) ?? 1) - 1;
          if (left > 0) {
            holds.set(id, left);
            return;
          }
          holds.delete(id);
          if (!openedByShell.has(id) && stores.get(id) === store) {
            void closeStore(store, true);
          }
        },
      };
    },
  });
  registries.set(bridge, registry);
  return registry;
}

/**
 * A document store that module code holds open without a view of the document, such as a contribution.
 */
export interface HeldDocument {
  /** The store. */
  readonly store: HostDocumentStore;
  /**
   * Lets go of the store. The last holder closes it, after one save, unless the shell has the document open; a
   * second call does nothing.
   */
  readonly release: () => void;
}

/**
 * The side of a registry that module code holds stores through, beside the shell's tabs.
 */
export interface DocumentHolder {
  /**
   * Holds a document's store open: the open one when `seed` is the document's id, else the one opened from the read,
   * or the open one when there is one already.
   *
   * @remarks
   * A held store stays open when the shell closes the document's tab: the close then only saves. A close without
   * saving, as at sign-out, closes it anyway, and the holder sees a closed store.
   *
   * @param projectId - the project
   * @param seed - a read of the document, or its id to hold only a store that is open already
   * @param documentType - the type whose options the store applies; a store opened without one adopts it
   * @returns the held store, or `null` when an id names no open store, or an open store of another type
   * @throws Error if the type differs from the read's, or the type's `parse` throws on it
   */
  readonly hold: (projectId: string, seed: DocumentRead | string, documentType: DocumentTypeRef<unknown>) => HeldDocument | null;
}

/** The holder side of every registry. */
const holders = new WeakMap<DocumentStoreRegistry, DocumentHolder>();

/** The registry made for each bridge; the shell makes one for its bridge, other hosts get one on first use. */
const registries = new WeakMap<HostBridge, DocumentStoreRegistry>();

/** The registry each store belongs to, for code inside a view, whose bridge may be a copy of the shell's. */
const storeRegistries = new WeakMap<DocumentStore, DocumentStoreRegistry>();

/**
 * Returns the side of the document stores through which module code without a view of a document holds its store.
 *
 * @remarks
 * Internal to the SDK. Inside a view, the registry is the one the view's store belongs to, since the shell may hand
 * a view a copy of its bridge; elsewhere it is the registry made for the bridge, made on first use when the host has
 * none, as in a test that renders a contribution alone. Holding through the shell's registry means a document open in
 * a tab and the same document used by a contribution share one store: one content, one undo history, one save.
 *
 * @param bridge - the bridge of the calling code
 * @param viewStore - the store of the surrounding view, or `null` outside a view
 * @returns the holder side of the registry
 */
export function documentHolder(bridge: HostBridge, viewStore: DocumentStore | null): DocumentHolder {
  const registry =
    (viewStore === null ? undefined : storeRegistries.get(viewStore)) ?? registries.get(bridge) ?? createDocumentStoreRegistry(bridge);
  // Every registry is made by createDocumentStoreRegistry, which records its holder side.
  return holders.get(registry) as DocumentHolder;
}
