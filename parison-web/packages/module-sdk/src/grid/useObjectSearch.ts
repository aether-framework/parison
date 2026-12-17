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
 * The search over every stored object of the view's document.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";

import type { ObjectSearchRequest, ObjectSearchResult } from "../contracts/parts.ts";
import type { DocumentTypeRef } from "../contracts/module.ts";
import { SlotsContext, useActingModule, useHostBridge, ViewScopeContext } from "../host/bridge-helpers.ts";
import { usePlaceProjectId } from "../define/places.ts";
import { useObjectChanges } from "./hooks.ts";

/**
 * How long {@link useObjectSearch} waits after the last change of its options before it asks the server, in ms.
 *
 * @category Grid
 */
export const OBJECT_SEARCH_DEBOUNCE_MS = 200;

/**
 * What {@link useObjectSearch} takes.
 *
 * @category Grid
 */
export interface ObjectSearchOptions {
  /** The object kind to search, as the module's declaration names it. */
  readonly part: string;
  /**
   * The text to find; surrounding white space is ignored, and an empty or blank query searches nothing. At most 100
   * characters.
   */
  readonly query: string;
  /**
   * The layers to search, at most 256; every layer of the kind when absent, however many there are; none when empty.
   * A view that shows only some layers may leave this out and filter the results by their `layer`.
   */
  readonly layers?: readonly string[];
  /**
   * One of the calling module's own documents to search instead of the view's: for module code outside a view of the
   * document, such as a component the module provides for other modules' views.
   *
   * @remarks
   * Give it on every render or on none. The results follow the document's version as the project's listing reports
   * it, so they are searched again after a change was saved.
   *
   * @defaultValue the document of the surrounding view
   */
  readonly document?: {
    /** The document's type, one of the calling module's, stored in parts. */
    readonly type: DocumentTypeRef<unknown>;
    /** The document's id. */
    readonly id: string;
  };
  /**
   * The most results, 1 to 200.
   *
   * @defaultValue 50
   */
  readonly limit?: number;
}

/**
 * One object {@link useObjectSearch} found: what a list of found objects shows.
 *
 * @category Grid
 */
export type ObjectSearchHit = ObjectSearchResult;

/**
 * What {@link useObjectSearch} returns.
 *
 * @category Grid
 */
export interface ObjectSearchView {
  /**
   * Where the search stands: `idle` for an empty or blank query, `loading` while the pause runs or the server answers
   * a new query, `ready` with the answer, `failed` when the server refused or could not be reached.
   */
  readonly status: "idle" | "loading" | "ready" | "failed";
  /**
   * The objects found for {@link ObjectSearchView.query}, by layer id and then by object id; the last answer's stay
   * while a newer query loads or fails, and none are shown while idle.
   */
  readonly results: readonly ObjectSearchHit[];
  /** Whether more objects matched than the limit let through. */
  readonly truncated: boolean;
  /** The query the results answer, without surrounding white space; empty before the first answer and while idle. */
  readonly query: string;
  /** The document version the results were computed at; `null` before the first answer and while idle. */
  readonly version: number | null;
  /**
   * How many stored buckets of the searched layers the server could not read, wholly or in part; their objects are
   * never found, so a view can say that the search may miss some. 0 before the first answer and while idle.
   */
  readonly skipped: number;
}

/** The state before any search. */
const IDLE: ObjectSearchView = Object.freeze({ status: "idle", results: Object.freeze([]), truncated: false, query: "", version: null, skipped: 0 });

/** The state while the first search after idle loads. */
const LOADING: ObjectSearchView = Object.freeze({ ...IDLE, status: "loading" });

/**
 * Searches every stored object of one object kind of the view's document on the server by name, not only the objects
 * a view loaded.
 *
 * @remarks
 * An object matches when its name, its class (`type`), its name in words (`chimney_market_inn` as
 * `chimney market inn`) or its display name (the text property `displayName`, `display_name`, `title` or `label`)
 * contains the query, compared in Unicode normalization form NFC with case folded, so `STRASSE` finds `Straße`. Each
 * hit carries what a list shows: `layer`, `id`, `name`, `type`, `displayName` and the anchor `x` and `y`; a view that
 * needs the whole object reads its bucket. The server searches what it stores: an edit still on its way to the server
 * is found once it is stored.
 *
 * The hook waits {@link OBJECT_SEARCH_DEBOUNCE_MS} after the last change of the query, the part, the layers or the
 * limit, then asks the server; a change in between starts the wait again, and a newer search aborts the older one,
 * whose answer is never shown. While a search loads, the last results stay, so a list does not flicker as the person
 * types. An empty or blank query is `idle`, with no results and no request.
 *
 * The results follow the document: when the store's document version rises, or the view's live object layers hear of
 * a change to stored objects (someone's object edit, the person's own acknowledged one, a change made outside the
 * live channel), the hook searches again after the same pause, keeping the shown results and the `ready` status
 * meanwhile. {@link ObjectSearchView.version} names the document version the shown results were computed at. The
 * server allows a person a few searches a second; a refused one is `failed` and the next change searches again.
 *
 * It works inside a module view, on the view's document, which must be of a type stored in parts; anywhere else in
 * module code, such as a provided component, it searches the module's own document named in `document`.
 *
 * @example
 * ```tsx
 * function FindObject(): ReactElement {
 *   const [query, setQuery] = useState("");
 *   const search = useObjectSearch({ part: "objects", query });
 *   const shown = search.results.filter((hit) => visibleLayers.has(hit.layer));
 *   return (
 *     <>
 *       <Input value={query} onChange={(event) => setQuery(event.target.value)} />
 *       {shown.map((hit) => <li key={`${hit.layer}/${hit.id}`}>{hit.displayName ?? hit.name ?? hit.id}</li>)}
 *       {search.truncated ? <p>{t("search.more")}</p> : null}
 *     </>
 *   );
 * }
 * ```
 *
 * @param options - the object kind, the query, the layers and the limit
 * @returns where the search stands, what it found and at which document version
 * @throws Error if called outside a module view without `document`, or with `document` of another module's type or
 *   where no project is known
 *
 * @category Grid
 */
export function useObjectSearch(options: ObjectSearchOptions): ObjectSearchView {
  const bridge = useHostBridge("useObjectSearch");
  const scope = useContext(ViewScopeContext);
  const acting = useActingModule();
  const place = usePlaceProjectId();
  const slots = useContext(SlotsContext);
  const external = options.document;
  let projectId: string;
  let documentId: string;
  if (external === undefined) {
    if (scope === null) {
      throw new Error("useObjectSearch searches the document of the module view it is called in; elsewhere, name one of the module's own documents in `document`.");
    }
    projectId = scope.context.project.id;
    documentId = scope.store.documentId;
  } else {
    if (acting === null || acting !== external.type.module) {
      throw new Error(`useObjectSearch searches only the calling module's own documents: ${acting ?? "code outside a module"} asked for ${external.type.module}/${external.type.name}.`);
    }
    const project = scope?.context.project.id ?? place ?? slots?.snapshot().projectId ?? null;
    if (project === null) {
      throw new Error("useObjectSearch needs a project: call it in a module view, a place or a contribution.");
    }
    projectId = project;
    documentId = external.id;
  }
  const store = external === undefined ? (scope?.store ?? null) : null;
  const query = options.query.trim();
  const { part, limit } = options;
  const layersKey = options.layers === undefined ? null : JSON.stringify(options.layers);
  // Names the search the options ask for; an answer counts only for the search it answers.
  const key = JSON.stringify([documentId, part, query, layersKey, limit ?? null]);
  const subscribeStore = useCallback(
    (listener: () => void) => (store === null ? bridge.subscribeProjectWork(projectId, listener) : store.subscribe(listener)),
    [store, bridge, projectId],
  );
  const readVersion = useCallback(
    () => (store === null ? (bridge.projectWork(projectId).documents.find((summary) => summary.id === documentId)?.version ?? -1) : store.getSnapshot().summary.version),
    [store, bridge, projectId, documentId],
  );
  const storeVersion = useSyncExternalStore(subscribeStore, readVersion, readVersion);
  const objectChanges = useObjectChanges(store);
  const [answer, setAnswer] = useState<Answer | null>(null);
  // The latest answer, for the effect to tell whether a refresh would only ask again for what it shows.
  const latest = useRef<Answer | null>(null);
  useEffect(() => {
    latest.current = answer;
  }, [answer]);
  if (query === "" && answer !== null) {
    // Going idle forgets the last answer, so the next query does not show results of one typed long before.
    setAnswer(null);
  }

  useEffect(() => {
    if (query === "") {
      return undefined;
    }
    const shown = latest.current;
    if (shown !== null && shown.key === key && shown.view.status === "ready" && shown.objectChanges === objectChanges
      && shown.view.version !== null && shown.view.version >= storeVersion) {
      // The shown answer is for this search and no older than the document; asking again would answer the same.
      return undefined;
    }
    const controller = new AbortController();
    const request: ObjectSearchRequest = {
      kind: part,
      query,
      ...(layersKey === null ? {} : { layers: JSON.parse(layersKey) as readonly string[] }),
      ...(limit === undefined ? {} : { limit }),
    };
    const fail = (): void =>
      setAnswer((current) => ({ key, objectChanges, view: { ...(current?.view ?? IDLE), status: "failed" } }));
    const cancel = bridge.clock.schedule(() => {
      void bridge.searchObjects(projectId, documentId, request, controller.signal).then(
        (outcome) => {
          if (controller.signal.aborted) {
            return;
          }
          if (outcome.kind !== "found") {
            fail();
            return;
          }
          const { found } = outcome;
          const results = found.results.map((hit) => Object.freeze({ ...hit }));
          setAnswer({
            key,
            objectChanges,
            view: Object.freeze({ status: "ready", results: Object.freeze(results), truncated: found.truncated, query, version: found.version, skipped: found.skipped }),
          });
        },
        () => {
          if (!controller.signal.aborted) {
            fail();
          }
        },
      );
    }, OBJECT_SEARCH_DEBOUNCE_MS);
    return () => {
      cancel();
      controller.abort();
    };
  }, [bridge, projectId, documentId, part, query, layersKey, limit, key, storeVersion, objectChanges]);

  return useMemo((): ObjectSearchView => {
    if (query === "") {
      return IDLE;
    }
    if (answer === null) {
      return LOADING;
    }
    return answer.key === key ? answer.view : Object.freeze({ ...answer.view, status: "loading" });
  }, [query, answer, key]);
}

/** An answer of the server, with the search it answers. */
interface Answer {
  /** The search the answer is for, as {@link useObjectSearch} names it. */
  readonly key: string;
  /** The count of changes to stored objects the view had heard of when the search was asked. */
  readonly objectChanges: number;
  /** What the hook shows for it. */
  readonly view: ObjectSearchView;
}
