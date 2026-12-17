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
 * The project's images and sounds for code outside a component, and how a reference resolves against the files the
 * person sees.
 *
 * @packageDocumentation
 */

import { bitmapCacheOf, bitmapKey, type CachedBitmap } from "./assetCache.ts";
import type { AssetBitmap, AssetInfo, AssetList, AssetReader, AssetRef, AssetSound, AssetState, HostAssets } from "../contracts/assets.ts";
import type { Loadable } from "../contracts/loadable.ts";

/** The state of a reference while the files are read. */
const LOADING: AssetState = Object.freeze({ status: "loading", asset: null, revision: null });

/** The state of every reference while the files cannot be read. */
const LIST_FAILED: AssetState = Object.freeze({ status: "failed", asset: null, revision: null });

/** The state of a missing or hidden file. */
const NOT_AVAILABLE: AssetState = Object.freeze({ status: "not-available", asset: null, revision: null });

/** On its way. */
const WAITING = Object.freeze({ state: "loading" });

/** Not there, or hidden. */
const MISSING = Object.freeze({ state: "missing" });

/** There, but of another kind or damaged. */
const UNREADABLE = Object.freeze({ state: "unreadable" });

/**
 * Resolves a reference against the list.
 *
 * @param list - the files the person sees
 * @param ref - the reference, or `null`
 * @returns the state
 */
export function resolveAsset(list: AssetList, ref: AssetRef | null): AssetState {
  if (ref === null || typeof ref.asset !== "string") {
    return NOT_AVAILABLE;
  }
  if (list.status === "loading") {
    return LOADING;
  }
  if (list.status === "failed") {
    return LIST_FAILED;
  }
  const asset = list.assets.get(ref.asset);
  if (asset === undefined) {
    return NOT_AVAILABLE;
  }
  const pinned = ref.revision;
  if (pinned !== undefined && (!Number.isInteger(pinned) || pinned < 1 || pinned > asset.revisions)) {
    return NOT_AVAILABLE;
  }
  return { status: "available", asset, revision: pinned ?? asset.revision };
}

/**
 * Tells where a reference stands while it is not available.
 *
 * @param host - the host's files, or `null`
 * @param projectId - the project
 * @param state - the resolved reference
 * @returns the state
 */
function unavailable(host: HostAssets | null, projectId: string, state: Exclude<AssetState, { readonly status: "available" }>): Loadable<never> {
  switch (state.status) {
    case "loading":
      return WAITING;
    case "not-available":
      return MISSING;
    case "failed":
      return Object.freeze({ state: "failed", retry: () => host?.refresh(projectId) });
  }
}

/**
 * Returns a sound of the files the person sees.
 *
 * @param host - the host's files, or `null`
 * @param projectId - the project
 * @param list - the files
 * @param ref - the reference, or `null`
 * @returns where the sound stands
 */
export function soundOf(host: HostAssets | null, projectId: string, list: AssetList, ref: AssetRef | null): Loadable<AssetSound> {
  const state = resolveAsset(list, ref);
  if (state.status !== "available") {
    return unavailable(host, projectId, state);
  }
  const { asset, revision } = state;
  const current = revision === asset.revision;
  // What an earlier revision was, the list does not tell; playing it does.
  if (host === null || (current && !asset.sound)) {
    return host === null ? MISSING : UNREADABLE;
  }
  return Object.freeze({
    state: "ready",
    value: Object.freeze({ url: host.contentUrl(projectId, { id: asset.id, revision }), durationMs: current ? asset.durationMs : null, asset, revision }),
  });
}

/** An image the reader uses, and what it last answered for it. */
interface HeldBitmap {
  /** The key in the cache. */
  readonly key: string;
  /** Stops using it. */
  readonly release: () => void;
  /** The cache's state the answer was made of. */
  readonly from: CachedBitmap | null;
  /** The file the answer was made of. */
  readonly asset: AssetInfo | null;
  /** The answer. */
  readonly answer: Loadable<AssetBitmap>;
}

/**
 * Creates the reader of one project's images and sounds.
 *
 * @remarks
 * It follows the files' list from its first read on. While someone listens, it uses every bitmap it answered, so none
 * is closed under a picture that shows it; without a listener it gives each back to the cache once it is loaded.
 *
 * @param host - the host's files, or `null` when it has none, where everything reads as missing
 * @param projectId - the project
 * @returns the reader
 */
export function createAssetReader(host: HostAssets | null, projectId: string): AssetReader {
  if (host === null) {
    return Object.freeze({ bitmap: () => MISSING, sound: () => MISSING, subscribe: () => () => undefined });
  }
  const cache = bitmapCacheOf(host);
  const listeners = new Set<() => void>();
  const bitmaps = new Map<string, HeldBitmap>();
  const sounds = new Map<string, Loadable<AssetSound>>();
  const listFailed = Object.freeze({ state: "failed" as const, retry: () => host.refresh(projectId) });
  let soundList: AssetList | null = null;
  let stopList: (() => void) | null = null;

  /** Gives back what is loaded and stops following the files, once nobody listens. */
  const rest = (): void => {
    if (listeners.size > 0) {
      return;
    }
    for (const [name, held] of bitmaps) {
      if (cache.peek(held.key).status !== "loading") {
        bitmaps.delete(name);
        held.release();
      }
    }
    if (stopList !== null && bitmaps.size === 0 && host.list(projectId).status !== "loading") {
      stopList();
      stopList = null;
    }
  };
  const changed = (): void => {
    for (const listener of [...listeners]) {
      listener();
    }
    rest();
  };
  const files = (): AssetList => {
    stopList ??= host.subscribe(projectId, changed);
    return host.list(projectId);
  };
  const answerOf = (key: string, cached: CachedBitmap, asset: AssetInfo, revision: number): Loadable<AssetBitmap> => {
    switch (cached.status) {
      case "loading":
        return WAITING;
      case "absent":
        return MISSING;
      case "ready":
        return Object.freeze({ state: "ready", value: Object.freeze({ bitmap: cached.bitmap, asset, revision }) });
      case "failed":
        return cached.reason === "error" ? Object.freeze({ state: "failed", retry: () => cache.retry(key) }) : UNREADABLE;
    }
  };

  return Object.freeze({
    bitmap: (ref: AssetRef | null): Loadable<AssetBitmap> => {
      const state = resolveAsset(files(), ref);
      if (state.status !== "available" || ref === null) {
        return state.status === "failed" ? listFailed : state.status === "loading" ? WAITING : MISSING;
      }
      const { asset, revision } = state;
      if (revision === asset.revision && !asset.image) {
        return UNREADABLE;
      }
      const name = nameOf(ref);
      const item = { id: asset.id, revision };
      const key = bitmapKey(projectId, item, null);
      let held = bitmaps.get(name);
      if (held?.key !== key) {
        // The new revision is taken before the one it replaces is given back.
        const taken = cache.acquire(projectId, item, null, changed);
        held?.release();
        held = { key, release: taken.release, from: null, asset: null, answer: WAITING };
      }
      const from = cache.peek(key);
      if (held.from !== from || held.asset !== asset) {
        held = { ...held, from, asset, answer: answerOf(key, from, asset, revision) };
      }
      bitmaps.set(name, held);
      rest();
      return held.answer;
    },
    sound: (ref: AssetRef | null): Loadable<AssetSound> => {
      const list = files();
      if (list.status === "failed" && ref !== null) {
        return listFailed;
      }
      if (soundList !== list) {
        soundList = list;
        sounds.clear();
      }
      const name = ref === null ? "" : nameOf(ref);
      const answer = sounds.get(name) ?? soundOf(host, projectId, list, ref);
      sounds.set(name, answer);
      return answer;
    },
    subscribe: (listener: () => void): (() => void) => {
      const own = (): void => listener();
      listeners.add(own);
      files();
      return () => {
        if (listeners.delete(own)) {
          rest();
        }
      };
    },
  });
}

/**
 * Names a reference, the same for two references to the same revision.
 *
 * @param ref - the reference
 * @returns the name
 */
function nameOf(ref: AssetRef): string {
  return `${ref.asset}@${ref.revision === undefined ? "" : String(ref.revision)}`;
}
