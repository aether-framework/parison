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
 * The hook through which a field tells its document about typing that has not reached it yet.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useLayoutEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import type { RefObject } from "react";

import type { DocumentStore, KeptDraft } from "../contracts/host.ts";
import { ViewScopeContext } from "../host/bridge-helpers.ts";
import { EntryDraftsContext, isLetGo } from "./keptRows.ts";

/**
 * Typing a field holds, as given to {@link useDraft}.
 *
 * @category Document
 */
export interface FieldDraft {
  /**
   * Stores the typing now, through the field's normal edit path: the same function blur and Enter call.
   *
   * @remarks
   * Called when the page is hidden or about to unload, before every save (Ctrl/⌘+S included), when the view or the
   * field unmounts and when the field's key changes. It runs synchronously and must not ask the person anything.
   *
   * @returns `false` when the typing is no value and stays a draft, such as a half-typed time "1"; the field then
   *   keeps showing it with its error. A promise when the answer comes later: the typing counts as unsaved until the
   *   field passes `null`, so a field passes its draft until the promise has answered, and on when it answers `false`.
   *   Anything else when it was stored. When the field unmounts with a `text` before a promise has answered, the text
   *   stays with the document, counted as unsaved, until the promise answers, and for good when it answers `false`.
   */
  readonly flush: () => unknown;
  /**
   * The typed text. Given, a draft whose flush returned `false` when the field unmounted stays with the document, and
   * the field mounted again at the same key gets it back from {@link useLeftDraft}. Read again once a promise of the
   * flush has answered, so a getter can name only what was not taken.
   *
   * @defaultValue absent: the draft lives elsewhere, such as in a store of the module, and only its flush matters
   */
  readonly text?: string;
}

/** The drafts left behind by a field that unmounted with typing that is no value. */
const LEFT_BEHIND = new WeakSet<KeptDraft>();

/** The places at which a field left a draft behind, by the document's store. */
const LEFT_PLACES = new WeakMap<DocumentStore, Set<string>>();

/** Who shows the places text waits at, by the document's store. */
const LEFT_LISTENERS = new WeakMap<DocumentStore, Set<() => void>>();

/**
 * Tells whoever shows them that the places text waits at may have changed.
 *
 * @param store - the document's store
 */
function leftChanged(store: DocumentStore): void {
  for (const listener of LEFT_LISTENERS.get(store) ?? []) {
    listener();
  }
}

/**
 * Finds the places at which text waits that no field has taken back.
 *
 * @param store - the document's store
 * @param prefix - what their keys start with
 * @returns the rest of each key
 */
function leftPlaces(store: DocumentStore, prefix: string): readonly string[] {
  return [...(LEFT_PLACES.get(store) ?? [])]
    .filter((key) => {
      const draft = key.startsWith(prefix) ? store.keptDraft?.(key) : undefined;
      return draft !== undefined && LEFT_BEHIND.has(draft);
    })
    .map((key) => key.slice(prefix.length));
}

/**
 * Tells the document that a field holds typing it does not have yet, so that nothing typed is lost to a reload, a
 * closed tab or a switch to another document.
 *
 * @remarks
 * A field that keeps a draft of its own (it stores on blur or Enter, or keeps text that is no value yet) passes its
 * draft while one exists and `null` otherwise. While any field of the view passes a draft:
 *
 * - the document's save state is `pending`, never `saved`, so the header does not claim the work is stored;
 * - the shell asks before the page is reloaded or closed;
 * - the draft's flush runs when the page is hidden or unloads, before every save, when the field unmounts (a switch of
 *   section, tab or document) and when `key` changes.
 *
 * A field that writes through `DocumentHandle.change` while the person types, with a
 * `ChangeOptions.coalesce` key, needs no draft for valid text: the document has it at once. It still passes one
 * while the text is no value, so that text stays visible and counted rather than vanishing.
 *
 * Outside a module view (a shell page, a dialog of a test without a view) the hook does nothing and returns
 * `undefined`.
 *
 * @example
 * ```tsx
 * function NameField({ stored, onStore }: { stored: string; onStore: (name: string) => void }): ReactElement {
 *   const [draft, setDraft] = useState<string | null>(null);
 *   const commit = (): void => {
 *     if (draft !== null && draft !== stored) onStore(draft);
 *     setDraft(null);
 *   };
 *   useDraft("plan:name", draft === null || draft === stored ? null : { flush: commit });
 *   return <Input value={draft ?? stored} onChange={(event) => setDraft(event.target.value)} onBlur={commit} />;
 * }
 * ```
 *
 * @param key - the place the field edits, unique within the document, such as `stop:<id>:time`
 * @param draft - the field's draft, or `null` while it holds nothing the document does not have
 * @see useLeftDraft
 * @category Document
 */
export function useDraft(key: string, draft: FieldDraft | null): void {
  const scope = useContext(ViewScopeContext);
  // The entries of lists the field is in, which are kept on the page while it has typing the document does not have.
  const entryDrafts = useContext(EntryDraftsContext);
  const store = scope?.store ?? null;
  // The field's latest draft, which the kept draft reads whenever the document asks.
  const latest = useRef<FieldDraft | null>(draft);
  // The draft kept with the document for this place, made when the field arrives at it.
  const placed = useRef<KeptDraft | null>(null);
  // The drafts of the entries around as last rendered, which the field asks when it goes.
  const scopes = useRef(entryDrafts);
  useLayoutEffect(() => {
    latest.current = draft;
    scopes.current = entryDrafts;
  });
  useLayoutEffect(() => {
    if (store === null) {
      return;
    }
    // One kept draft per field and place, so a later render's draft replaces nothing in the store, and its flush
    // always reaches the field's latest typing. A new key is a new place: the old one's draft never answers for it.
    const kept = proxyOf(latest);
    placed.current = kept;
    return () => {
      placed.current = null;
      const current = latest.current;
      if (current === null || isLetGo(scopes.current)) {
        store.dropDraft?.(key, kept);
        return;
      }
      let stored: boolean;
      let answer: Promise<unknown> | null = null;
      try {
        const flushed = current.flush();
        stored = flushed !== false;
        if (flushed instanceof Promise && current.text !== undefined) {
          answer = flushed;
          stored = false;
        }
      } catch (error: unknown) {
        console.error(`A draft at ${key} could not be stored`, error);
        stored = false;
      }
      if (!stored && current.text !== undefined) {
        // The field is gone but its typing is no value yet, or not known to be stored: the document keeps the text,
        // still counted as unsaved, until the field comes back for it or the answer says it was taken.
        const left: KeptDraft = { flush: () => false, text: current.text };
        void answer?.then(
          (taken) => {
            // A field that came back, or a place let go meanwhile, has settled it already.
            if (store.keptDraft?.(key) !== left) {
              return;
            }
            if (taken !== false) {
              LEFT_PLACES.get(store)?.delete(key);
              store.dropDraft?.(key, left);
              leftChanged(store);
              return;
            }
            const refused: KeptDraft = { flush: () => false, text: current.text };
            LEFT_BEHIND.add(refused);
            store.keepDraft?.(key, refused);
          },
          (error: unknown) => console.error(`A draft at ${key} could not be stored`, error),
        );
        LEFT_BEHIND.add(left);
        const places = LEFT_PLACES.get(store) ?? new Set<string>();
        LEFT_PLACES.set(store, places.add(key));
        store.keepDraft?.(key, left);
        leftChanged(store);
        return;
      }
      store.dropDraft?.(key, kept);
    };
  }, [store, key]);
  const holding = draft !== null;
  useLayoutEffect(() => {
    if (!holding) {
      return;
    }
    const open = {};
    for (const drafts of entryDrafts) {
      drafts.add(open);
    }
    return () => {
      for (const drafts of entryDrafts) {
        drafts.delete(open);
      }
    };
  }, [entryDrafts, holding]);
  useLayoutEffect(() => {
    const kept = placed.current;
    if (store === null || kept === null) {
      return;
    }
    if (holding) {
      store.keepDraft?.(key, kept);
      leftChanged(store);
      return;
    }
    const current = store.keptDraft?.(key);
    if (current === kept || (current !== undefined && LEFT_BEHIND.has(current))) {
      store.dropDraft?.(key, current);
      leftChanged(store);
    }
  }, [store, key, holding]);
}

/**
 * Makes the draft a field keeps with the document: it answers with whatever the field holds at the moment it is asked.
 * Typing whose flush is not answered yet is not stored, so it stays kept until the field holds nothing anymore.
 * It is also not handed over a second time before the answer: hiding the page asks twice before the field can render.
 *
 * @param latest - the field's latest draft
 * @returns the kept draft
 */
function proxyOf(latest: RefObject<FieldDraft | null>): KeptDraft {
  // The draft whose flush is not answered yet.
  let open: FieldDraft | null = null;
  return {
    flush: () => {
      const draft = latest.current;
      if (draft !== null && draft === open) return false;
      const answer = draft?.flush();
      if (!(answer instanceof Promise)) return answer !== false;
      open = draft;
      const settled = (): void => {
        if (open === draft) open = null;
      };
      void answer.then(settled, settled);
      return false;
    },
    get text() {
      return latest.current?.text;
    },
  };
}

/**
 * Returns the text a field left at a place when it last unmounted with typing that was no value, so the field mounted
 * again starts with it instead of losing it.
 *
 * @remarks
 * Read once, when the field mounts; give the result to the field's draft state as its first value. The draft passed
 * to {@link useDraft} at the same key then takes the left text's place in the document.
 *
 * @example
 * ```tsx
 * const left = useLeftDraft(`stop:${stop.id}:time`);
 * const [typed, setTyped] = useState<string | null>(left ?? null);
 * useDraft(`stop:${stop.id}:time`, typed === null ? null : { flush: commit, text: typed });
 * ```
 *
 * @param key - the place, as given to {@link useDraft}
 * @returns the text, or `undefined` when the field left none or the component is not inside a module view
 * @category Document
 */
export function useLeftDraft(key: string): string | undefined {
  const store = useContext(ViewScopeContext)?.store ?? null;
  const [left] = useState<string | undefined>(() => {
    const kept = store?.keptDraft?.(key);
    return kept !== undefined && LEFT_BEHIND.has(kept) ? kept.text : undefined;
  });
  return left;
}

/**
 * Tells the document which places of a list still have a field, so that text left behind at a place that is gone for
 * good, such as the name of a removed entry, is let go. Without it the document would count that text as unsaved with
 * nowhere left to correct it.
 *
 * @remarks
 * Only text a field left behind when it unmounted is let go, never the draft of a field on the page. Called by the
 * component that shows the list, also while the list is empty.
 *
 * @example
 * ```tsx
 * useDraftPlaces("gift:", loaded ? gifts.map((gift) => `${gift.id}:item`) : null);
 * ```
 *
 * @param prefix - what the keys of the list's fields start with, as given to {@link useDraft}
 * @param places - the rest of the key of every field the list has, or `null` while the list is not known or its
 *   fields are only hidden for now; nothing is let go then
 * @see useLeftDraft
 * @category Document
 */
export function useDraftPlaces(prefix: string, places: readonly string[] | null): void {
  const store = useContext(ViewScopeContext)?.store ?? null;
  const known = places === null ? null : JSON.stringify(places);
  useLayoutEffect(() => {
    const left = store === null ? undefined : LEFT_PLACES.get(store);
    if (store === null || left === undefined || known === null) {
      return;
    }
    const kept = new Set((JSON.parse(known) as readonly string[]).map((place) => prefix + place));
    for (const key of [...left]) {
      if (!key.startsWith(prefix) || kept.has(key)) {
        continue;
      }
      left.delete(key);
      const draft = store.keptDraft?.(key);
      if (draft !== undefined && LEFT_BEHIND.has(draft)) {
        store.dropDraft?.(key, draft);
      }
    }
    leftChanged(store);
  }, [store, prefix, known]);
}

/**
 * Returns the places at which a field left text behind that still waits with the document, so the component that shows
 * the list can say so where the entry itself is gone, such as an entry someone else removed while the person typed.
 *
 * @remarks
 * The component renders again when a place comes or goes. Let the text go with {@link useDraftPlaces} once the person
 * said so.
 *
 * @example
 * ```tsx
 * const waiting = useLeftPlaces("gift:").filter((id) => !gifts.some((gift) => gift.id === id));
 * ```
 *
 * @param prefix - what the keys of the fields start with, as given to {@link useDraft}
 * @returns the rest of the key of every such place; empty when none waits or the component is not inside a module view
 * @see useDraftPlaces
 * @category Document
 */
export function useLeftPlaces(prefix: string): readonly string[] {
  const store = useContext(ViewScopeContext)?.store ?? null;
  const subscribe = useCallback(
    (listener: () => void) => {
      if (store === null) {
        return () => undefined;
      }
      const listeners = LEFT_LISTENERS.get(store) ?? new Set<() => void>();
      LEFT_LISTENERS.set(store, listeners.add(listener));
      return () => {
        listeners.delete(listener);
      };
    },
    [store],
  );
  const places = useSyncExternalStore(subscribe, () => JSON.stringify(store === null ? [] : leftPlaces(store, prefix)));
  return useMemo(() => JSON.parse(places) as readonly string[], [places]);
}
