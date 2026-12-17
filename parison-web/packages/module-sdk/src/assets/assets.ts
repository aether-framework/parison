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
 * The hooks a module uses for the project's files: what a reference points at, its decoded image, where it is used,
 * and the shell's picker, upload and replacement.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState, useSyncExternalStore } from "react";

import { bitmapCacheOf, bitmapKey } from "./assetCache.ts";
import { resolveAsset, soundOf } from "./reader.ts";
import {
  AssetError,
  type AssetBitmaps,
  type AssetBitmapState,
  type AssetInfo,
  type AssetList,
  type AssetPreviewSize,
  type AssetRef,
  type AssetReplacement,
  type AssetSound,
  type AssetState,
  type AssetUses,
  type HostAssets,
  type PickAssetOptions,
  type ReplaceAssetOptions,
  type UploadAssetOptions,
} from "../contracts/assets.ts";
import type { HostBridge } from "../contracts/host.ts";
import type { Loadable } from "../contracts/loadable.ts";
import { HostContext, SlotsContext, useActingModule, useHostBridge, ViewScopeContext } from "../host/bridge-helpers.ts";

/** The list of a host without files. */
const NO_LIST: AssetList = Object.freeze({ status: "ready", assets: new Map<string, AssetInfo>() });

/** The bitmap state while loading. */
const BITMAP_LOADING: AssetBitmapState = Object.freeze({ status: "loading", bitmap: null });

/** The bitmap state of a missing or hidden file. */
const BITMAP_NOT_AVAILABLE: AssetBitmapState = Object.freeze({ status: "not-available", bitmap: null });

/** The bitmap state while the files cannot be read. */
const BITMAP_LIST_FAILED: AssetBitmapState = Object.freeze({ status: "failed", bitmap: null, reason: "error" });

/** The bitmap state of a file that is no image. */
const BITMAP_NOT_IMAGE: AssetBitmapState = Object.freeze({ status: "failed", bitmap: null, reason: "not-image" });

/**
 * Returns the project the calling component works in, and the host's files.
 *
 * @param hook - the calling hook, for the error message
 * @returns the bridge, the project and the host's files, `null` when the host has none
 * @throws Error if the component is neither in a module view nor in a project's contribution
 */
function useAssetScope(hook: string): { readonly bridge: HostBridge; readonly projectId: string; readonly host: HostAssets | null } {
  const bridge = useHostBridge(hook);
  const view = useContext(ViewScopeContext);
  const registry = useContext(SlotsContext);
  const subscribe = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const readProject = useCallback(() => (registry === null ? null : registry.snapshot().projectId), [registry]);
  const registryProject = useSyncExternalStore(subscribe, readProject, readProject);
  const projectId = view?.context.project.id ?? registryProject;
  if (projectId === null) {
    throw new Error(`${hook} works only in a project: call it in a module view, a contribution or a component rendered below one.`);
  }
  const host = useMemo(() => bridge.assets?.() ?? null, [bridge]);
  return { bridge, projectId, host };
}

/**
 * Returns the files the person sees, re-rendering when they change.
 *
 * @param host - the host's files, or `null`
 * @param projectId - the project
 * @returns the list
 */
function useAssetList(host: HostAssets | null, projectId: string): AssetList {
  const subscribe = useCallback(
    (listener: () => void) => (host === null ? () => undefined : host.subscribe(projectId, listener)),
    [host, projectId],
  );
  const read = useCallback(() => (host === null ? NO_LIST : host.list(projectId)), [host, projectId]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Returns the file a reference points at, re-rendering when it changes: renamed, moved, replaced, deleted or hidden.
 *
 * @remarks
 * A reference to a file that does not exist, that the person does not see, or that is pinned to a revision the file
 * does not have reads as `not-available`; show a placeholder that says so. A `null` reference reads as
 * `not-available` too, so an empty field needs no branch of its own.
 *
 * Works in a module view, in a contribution, and below either.
 *
 * @example
 * ```tsx
 * const image = useAsset(tileset.image);
 * if (image.status === "not-available") return <p>{t("imageMissing")}</p>;
 * if (image.status === "loading") return null;
 * return <p>{image.asset.name}, {image.asset.width} × {image.asset.height}</p>;
 * ```
 *
 * @param ref - the reference, or `null`
 * @returns the state; the same object as long as it does not change
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAsset(ref: AssetRef | null): AssetState {
  const { projectId, host } = useAssetScope("useAsset");
  const list = useAssetList(host, projectId);
  const id = ref?.asset ?? null;
  const pinned = ref?.revision;
  return useMemo(() => resolveAsset(list, id === null ? null : { asset: id, ...(pinned === undefined ? {} : { revision: pinned }) }), [list, id, pinned]);
}

/**
 * How a bitmap hook reads images.
 *
 * @category Assets
 */
export interface AssetBitmapOptions {
  /**
   * Reads the host's preview of this size instead of the original: a PNG whose longest side fits the size, or the
   * original where it is no larger. Use 64 for icons and rows, 256 for thumbnails and pickers.
   *
   * @defaultValue the original, at its own size
   */
  readonly preview?: AssetPreviewSize;
}

/**
 * Returns the decoded images of many references at once, loading what is missing in as few requests as possible.
 *
 * @remarks
 * Use it wherever a view draws many images, such as the sheets of a map's tilesets: references made in the same
 * render, and by every other component in the same task, are read together, up to 500 per request. Each image is
 * decoded once per revision and page; when a file is replaced, its references follow the new revision and the new
 * image loads, unless a reference is pinned.
 *
 * The SDK keeps the bitmaps: those in use always, those no component uses any more up to a budget of decoded bytes,
 * the oldest closed first. Never close a bitmap you were given, and never keep one beyond the component.
 *
 * The references may be a new array on every render; only what they point at counts.
 *
 * @example
 * ```tsx
 * const refs = useMemo(() => tilesets.map((tileset) => tileset.image), [tilesets]);
 * const sheets = useAssetBitmaps(refs);
 * useEffect(() => {
 *   for (const tileset of tilesets) {
 *     const sheet = sheets.get(tileset.image);
 *     if (sheet.status === "available") context.drawImage(sheet.bitmap, 0, 0);
 *   }
 * }, [sheets, tilesets]);
 * ```
 *
 * @param refs - the references; `null` entries are skipped
 * @param options - whether to read previews
 * @returns the bitmaps; the same object as long as none of their states changes
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAssetBitmaps(refs: readonly (AssetRef | null)[], options?: AssetBitmapOptions): AssetBitmaps {
  const { projectId, host } = useAssetScope("useAssetBitmaps");
  const list = useAssetList(host, projectId);
  const preview = options?.preview ?? null;
  const [tick, bump] = useReducer((count: number) => count + 1, 0);
  // Each reference resolves to a revision, or to a final state that needs no bytes.
  const resolved = refs.map((ref) => resolveAsset(list, ref));
  const wanted = new Map<string, { readonly id: string; readonly revision: number }>();
  for (const state of resolved) {
    if (state.status === "available" && state.asset.image) {
      wanted.set(bitmapKey(projectId, { id: state.asset.id, revision: state.revision }, preview), { id: state.asset.id, revision: state.revision });
    }
  }
  const signature = [...wanted.keys()].sort().join("\u0000");
  // Taken in the layout phase, before any passive effect of the commit runs, so a draw effect of this component or of
  // a child it hands a bitmap to never meets one that a decode finishing in between had the cache close.
  useLayoutEffect(() => {
    if (host === null) {
      return undefined;
    }
    const cache = bitmapCacheOf(host);
    const releases = [...wanted.values()].map((item) => cache.acquire(projectId, item, preview, bump).release);
    // The first read may have settled before the listener was added; a render shows what is there now.
    bump();
    return () => {
      for (const release of releases) {
        release();
      }
    };
    // The signature names exactly the images in `wanted`.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [host, projectId, preview, signature]);
  const refKey = refs.map((ref) => (ref === null ? "" : `${ref.asset}@${String(ref.revision ?? "")}`)).join("\u0000");
  return useMemo<AssetBitmaps>(() => {
    const cache = host === null ? null : bitmapCacheOf(host);
    const states = new Map<string, AssetBitmapState>();
    let loading = false;
    for (const ref of refs) {
      if (ref === null) {
        continue;
      }
      const state = bitmapState(cache, projectId, list, ref, preview);
      states.set(refName(ref), state);
      loading ||= state.status === "loading";
    }
    return Object.freeze({
      status: loading ? "loading" : "ready",
      get: (ref: AssetRef) => states.get(refName(ref)) ?? BITMAP_LOADING,
    });
    // The tick changes whenever an image the hook uses changes; the key names exactly the references.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [host, projectId, list, preview, tick, refKey]);
}

/**
 * Returns the name a reference is looked up by.
 *
 * @param ref - the reference
 * @returns the name
 */
function refName(ref: AssetRef): string {
  return `${ref.asset}@${String(ref.revision ?? "")}`;
}

/**
 * Reads the bitmap state of one reference.
 *
 * @param cache - the cache, or `null` without host files
 * @param projectId - the project
 * @param list - the files the person sees
 * @param ref - the reference
 * @param preview - the preview size, or `null`
 * @returns the state
 */
function bitmapState(cache: ReturnType<typeof bitmapCacheOf> | null, projectId: string, list: AssetList, ref: AssetRef, preview: AssetPreviewSize | null): AssetBitmapState {
  const state = resolveAsset(list, ref);
  if (state.status === "loading") {
    return BITMAP_LOADING;
  }
  if (state.status === "failed") {
    return BITMAP_LIST_FAILED;
  }
  if (state.status === "not-available" || cache === null) {
    return BITMAP_NOT_AVAILABLE;
  }
  if (!state.asset.image) {
    return BITMAP_NOT_IMAGE;
  }
  const cached = cache.peek(bitmapKey(projectId, { id: state.asset.id, revision: state.revision }, preview));
  switch (cached.status) {
    case "loading":
      return BITMAP_LOADING;
    case "absent":
      return BITMAP_NOT_AVAILABLE;
    case "failed":
      return { status: "failed", bitmap: null, reason: cached.reason };
    case "ready":
      return { status: "available", bitmap: cached.bitmap, asset: state.asset, revision: state.revision };
  }
}

/**
 * Returns the decoded image of one reference, ready to draw on a canvas.
 *
 * @remarks
 * The same as {@link useAssetBitmaps} with one reference; several components asking in the same task share one
 * request. A file that is no image reads as `failed` with `not-image`.
 *
 * @example
 * ```tsx
 * const sheet = useAssetBitmap(tileset.image, { preview: 256 });
 * useEffect(() => {
 *   if (sheet.status === "available") canvas.current?.getContext("2d")?.drawImage(sheet.bitmap, 0, 0);
 * }, [sheet]);
 * ```
 *
 * @param ref - the reference, or `null`
 * @param options - whether to read a preview
 * @returns the state
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAssetBitmap(ref: AssetRef | null, options?: AssetBitmapOptions): AssetBitmapState {
  const id = ref?.asset ?? null;
  const pinned = ref?.revision;
  const refs = useMemo(() => [id === null ? null : { asset: id, ...(pinned === undefined ? {} : { revision: pinned }) }], [id, pinned]);
  const bitmaps = useAssetBitmaps(refs, options);
  const first = refs[0] ?? null;
  return first === null ? BITMAP_NOT_AVAILABLE : bitmaps.get(first);
}

/**
 * Returns a sound of the project, ready to play, re-rendering when it changes: replaced, deleted or hidden.
 *
 * @remarks
 * A replaced file gives a new address, so an `<audio>` element that plays `value.url` follows it. The length comes
 * with the project's files, so it is there before a byte of the sound is read.
 *
 * @example
 * ```tsx
 * const sound = useAssetSound(step.file);
 * if (sound.state === "ready") return <audio controls src={sound.value.url} />;
 * ```
 *
 * @param ref - the reference, or `null`, which reads as missing
 * @returns where it stands; `unreadable` for a file that is no sound Parison plays
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAssetSound(ref: AssetRef | null): Loadable<AssetSound> {
  const { projectId, host } = useAssetScope("useAssetSound");
  const list = useAssetList(host, projectId);
  const id = ref?.asset ?? null;
  const pinned = ref?.revision;
  return useMemo(() => soundOf(host, projectId, list, id === null ? null : { asset: id, ...(pinned === undefined ? {} : { revision: pinned }) }), [host, projectId, list, id, pinned]);
}

/**
 * Tells whether the calling component can reach the files of a project: it is in a module view or a contribution, and
 * the host has files.
 *
 * @remarks
 * The other file hooks throw outside a project. A component that also works there, such as a form, asks this first and
 * renders the part that uses them only when they are available.
 *
 * @returns whether the file hooks work here
 * @category Assets
 */
export function useAssetsAvailable(): boolean {
  const bridge = useContext(HostContext);
  const view = useContext(ViewScopeContext);
  const registry = useContext(SlotsContext);
  return (view !== null || (registry?.snapshot().projectId ?? null) !== null) && (bridge?.assets?.() ?? null) !== null;
}

/** The uses while they are on their way. */
const USES_LOADING: AssetUses = Object.freeze({ status: "loading" });

/** The uses of a missing or hidden file. */
const USES_NOT_AVAILABLE: AssetUses = Object.freeze({ status: "not-available" });

/** The uses that could not be read. */
const USES_FAILED: AssetUses = Object.freeze({ status: "failed" });

/**
 * Returns where a file is used: the documents the person sees, and whether others they do not see use it too.
 *
 * @remarks
 * Read when the component mounts and again when the file gets a new revision. When `inUse` is `true` but `documents`
 * is empty, only documents the person cannot see use it; say so without a number.
 *
 * @example
 * ```tsx
 * const uses = useAssetUses(tileset.image);
 * if (uses.status === "ready" && uses.documents.length > 1) return <p>{t("sharedSheet", { count: uses.documents.length })}</p>;
 * ```
 *
 * @param ref - the reference, or `null`
 * @returns the uses
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAssetUses(ref: AssetRef | null): AssetUses {
  const { projectId, host } = useAssetScope("useAssetUses");
  const list = useAssetList(host, projectId);
  const id = ref?.asset ?? null;
  const known = id === null ? undefined : list.assets.get(id);
  const revision = known?.revision ?? null;
  const [answer, setAnswer] = useState<{ readonly key: string; readonly uses: AssetUses } | null>(null);
  const key = `${String(id)}@${String(revision)}`;
  useEffect(() => {
    if (host === null || id === null || revision === null) {
      return undefined;
    }
    const controller = new AbortController();
    host.uses(projectId, id, controller.signal).then(
      (uses) => {
        if (!controller.signal.aborted) {
          setAnswer({ key, uses: uses === null ? USES_NOT_AVAILABLE : Object.freeze({ status: "ready", ...uses }) });
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setAnswer({ key, uses: USES_FAILED });
        }
      },
    );
    return () => controller.abort();
  }, [host, projectId, id, revision, key]);
  if (id === null || host === null) {
    return USES_NOT_AVAILABLE;
  }
  if (list.status === "loading") {
    return USES_LOADING;
  }
  if (list.status === "failed") {
    return USES_FAILED;
  }
  if (known === undefined) {
    return USES_NOT_AVAILABLE;
  }
  return answer?.key === key ? answer.uses : USES_LOADING;
}

/**
 * What a module may do with the project's files, through the shell.
 *
 * @category Assets
 */
export interface AssetActions {
  /**
   * Shows the shell's file picker: the person's visible files, filtered to the kind, with previews, search, folders,
   * and an upload into the folder it shows.
   *
   * @remarks
   * Call it from the person's action, such as a click. A module has one pick open at a time: a second call while the
   * first waits answers `null` at once. A pick is withdrawn, answering `null`, when the component that asked unmounts or
   * the person leaves the project.
   *
   * @param options - what may be picked, the title, the starting folder and the current choice
   * @returns the picked file, unpinned, or `null` when the person canceled
   */
  pickAsset(options?: PickAssetOptions): Promise<AssetRef | null>;
  /**
   * Uploads one file, with the shell's progress, and returns a reference to it.
   *
   * @param file - the file, such as one the person dropped on the view
   * @param options - the folder and the name
   * @returns the reference
   * @throws {@link AssetError} when the server refuses it, after the shell told the person why
   */
  uploadAsset(file: File, options?: UploadAssetOptions): Promise<AssetRef>;
  /**
   * Uploads several files into one folder, all of them or none, with the shell's progress.
   *
   * @param files - the files, at least one
   * @param options - the folder
   * @returns the references, in the order given
   * @throws {@link AssetError} when the server refuses one of them, naming it, after the shell told the person
   */
  uploadAssets(files: readonly File[], options?: UploadAssetOptions): Promise<readonly AssetRef[]>;
  /**
   * Replaces a file's content with a new revision; every reference that is not pinned shows it.
   *
   * @remarks
   * When the image's width or height changes while documents use the file, the shell warns with the documents and
   * offers to take the replacement back, unless `warnOnSizeChange` is `false`.
   *
   * @param ref - the file
   * @param file - the new content
   * @param options - whether to warn about a size change
   * @returns what the replacement did
   * @throws {@link AssetError} when the server refuses it, after the shell told the person why
   */
  replaceAsset(ref: AssetRef, file: File, options?: ReplaceAssetOptions): Promise<AssetReplacement>;
}

/**
 * Returns the actions on the project's files: the shell's picker, upload and replacement.
 *
 * @remarks
 * Each goes through the shell, which shows its own dialogs and progress and tells the person about refusals; the
 * module receives the outcome. The person's role and folder access apply as everywhere: a viewer can pick but not
 * upload, and the picker shows only what the person sees. The object keeps its identity for the component's life.
 *
 * @example
 * ```tsx
 * const { pickAsset } = useAssetActions();
 * const choose = async () => {
 *   const picked = await pickAsset({ kind: "image", title: t("chooseSheet"), current: tileset.image });
 *   if (picked !== null) document.change((current) => ({ ...current, image: picked }), { label: t("sheetChanged") });
 * };
 * ```
 *
 * @returns the actions
 * @throws Error if called outside a project's view or contribution
 * @category Assets
 */
export function useAssetActions(): AssetActions {
  const { projectId, host } = useAssetScope("useAssetActions");
  const acting = useActingModule();
  const module = acting ?? "unknown";
  // Picks this component asked for are withdrawn when it unmounts, so no dialog outlives the view that wanted it.
  // A new controller per mount: strict mode's second mount must not inherit the first one's withdrawal.
  const withdraw = useRef<AbortController | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    withdraw.current = controller;
    return () => controller.abort();
  }, []);
  return useMemo<AssetActions>(
    () => ({
      pickAsset: (options = {}) => {
        if (host === null) {
          return Promise.resolve(null);
        }
        if (acting === null) {
          // A pick belongs to a module: without one, callers could not be told apart and would share one place in line.
          console.error("pickAsset needs a module: call it in a module view or a contribution.");
          return Promise.resolve(null);
        }
        return host.pick(projectId, options, acting, withdraw.current?.signal);
      },
      uploadAsset: async (file, options = {}) => {
        if (host === null) {
          throw new AssetError("failed", file.name);
        }
        const [added] = await host.upload(projectId, [file], options, module);
        if (added === undefined) {
          throw new AssetError("failed", file.name);
        }
        return { asset: added.id };
      },
      uploadAssets: async (files, options = {}) => {
        if (files.length === 0) {
          return [];
        }
        if (host === null) {
          throw new AssetError("failed");
        }
        // A name belongs to a single file; several files keep their own.
        const added = await host.upload(projectId, files, options.folder === undefined ? {} : { folder: options.folder }, module);
        return added.map((asset) => ({ asset: asset.id }));
      },
      replaceAsset: (ref, file, options = {}) =>
        host === null ? Promise.reject(new AssetError("failed", file.name)) : host.replace(projectId, ref.asset, file, options, module),
    }),
    [host, projectId, module, acting],
  );
}
