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
 * The project's files in the fake host: held in memory, with stand-in bitmaps, a scripted picker and recorded uploads.
 *
 * @packageDocumentation
 */

import {
  AssetError,
  type AssetBatchAnswer,
  type AssetBatchItem,
  type AssetErrorReason,
  type AssetInfo,
  type AssetList,
  type AssetPreviewSize,
  type AssetRef,
  type AssetReplacement,
  type AssetUser,
  type AssetUsesAnswer,
  type HostAssets,
  type PickAssetOptions,
  type ReplaceAssetOptions,
  type UploadAssetOptions,
} from "../contracts/assets.ts";
import type { FakeAssets, FakeAssetSeed, FakeAssetUpload } from "../contracts/testing.ts";

/** The largest original a batch carries, as on the server: 1 MiB. */
const BATCH_ORIGINAL_LIMIT = 1024 * 1024;

/** The instant every fake file was last changed at. */
const UPDATED_AT = "2026-01-01T00:00:00Z";

/**
 * One revision of a fake file.
 */
interface FakeRevision {
  /** What the bytes are. */
  readonly mediaType: string;
  /** The width, or `null` for no image. */
  readonly width: number | null;
  /** The height, or `null`. */
  readonly height: number | null;
  /** The sound's length in milliseconds, or `null` for no sound. */
  readonly durationMs: number | null;
  /** The bytes. */
  readonly bytes: Uint8Array;
  /** Whether the bytes are a real image the browser decodes, where it can. */
  readonly decodes: boolean;
}

/**
 * One fake file with its revisions.
 */
interface FakeFile {
  /** The id. */
  readonly id: string;
  /** The name. */
  name: string;
  /** The folder. */
  readonly folder: string | null;
  /** The folder path. */
  readonly location: string;
  /** The revisions, the first at index 0. */
  readonly revisions: FakeRevision[];
  /** The revision shown now, from 1. */
  current: number;
  /** Whether the person may change it, or `null` to follow the role. */
  readonly canChange: boolean | null;
  /** The documents the person sees that use it. */
  uses: readonly AssetUser[];
  /** Whether hidden documents use it. */
  hiddenUses: boolean;
  /** Whether deleted documents use it. */
  inTrash: boolean;
}

/**
 * Creates a revision from a seed's fields.
 *
 * @param seed - the fields
 * @returns the revision
 */
function revisionOf(seed: Pick<FakeAssetSeed, "width" | "height" | "durationMs" | "mediaType" | "bytes" | "decode">): FakeRevision {
  const image = seed.width !== undefined && seed.height !== undefined;
  const width = image ? (seed.width ?? null) : null;
  const height = image ? (seed.height ?? null) : null;
  const bytes = seed.bytes ?? new Uint8Array(width !== null && height !== null ? Math.max(1, width * height) : 0);
  const durationMs = image ? null : (seed.durationMs ?? null);
  const mediaType = seed.mediaType ?? (image ? "image/png" : durationMs === null ? "application/octet-stream" : "audio/ogg");
  return { mediaType, width, height, durationMs, bytes, decodes: image && seed.decode === true && seed.bytes !== undefined };
}

/**
 * The fake host's files: the host's side and the test's side in one.
 */
export class MemoryAssets implements HostAssets {
  /** The files by id, in the order they were added. */
  private readonly files = new Map<string, FakeFile>();
  /** The list handed out, until something changes. */
  private snapshot: AssetList | null = null;
  /** The listeners of the list. */
  private readonly listeners = new Set<() => void>();
  /** How the picker answers. */
  private pickAnswer: AssetRef | null | ((options: PickAssetOptions) => AssetRef | null);
  /** The reason the next upload or replacement fails with, if any. */
  private refusal: AssetErrorReason | null = null;
  /** Whether the size warning takes the replacement back. */
  private undoOnSizeWarning = false;
  /** The files whose reads fail. */
  private readonly failing = new Set<string>();
  /** The sizes of the blobs handed out, so the stand-in bitmaps get them. */
  private readonly sizes = new WeakMap<Blob, { readonly width: number; readonly height: number }>();
  /** The blobs handed out of files whose bytes are a real image, decoded for real where the browser can. */
  private readonly real = new WeakSet<Blob>();
  /** Counts new ids. */
  private counter = 0;
  /** Whether the person's role lets them change files. */
  private readonly canEdit: () => boolean;
  /** The picks asked for. */
  private readonly pickLog: { readonly options: PickAssetOptions; readonly module: string }[] = [];
  /** The uploads. */
  private readonly uploadLog: FakeAssetUpload[] = [];
  /** The batch reads. */
  private readonly batchLog: { readonly count: number; readonly preview: number | null }[] = [];
  /** The single reads. */
  private singles = 0;
  /** The closed bitmaps. */
  private closed = 0;
  /** The previews made so far, as `id@revision:size`; a batch answers the others as `pending`. */
  private readonly madePreviews = new Set<string>();
  /** The files whose size warning was shown, in order. */
  private readonly sizeWarningLog: string[] = [];
  /** The lengths of files made with `soundFile`. */
  private readonly soundLengths = new WeakMap<File, number>();
  /** Whether the list cannot be read. */
  private listFailed = false;
  /** How often the list was asked for again. */
  private refreshCount = 0;
  /** The image sizes of files made with `imageFile`. */
  private readonly imageSizes = new WeakMap<File, { readonly width: number; readonly height: number }>();

  /**
   * Creates the files.
   *
   * @param seeds - the files to start with
   * @param pick - how the picker answers
   * @param canEdit - whether the person's role lets them change files
   */
  constructor(seeds: readonly FakeAssetSeed[], pick: AssetRef | null | ((options: PickAssetOptions) => AssetRef | null), canEdit: () => boolean) {
    this.pickAnswer = pick;
    this.canEdit = canEdit;
    for (const seed of seeds) {
      this.put(seed);
    }
  }

  /**
   * Stores a seed as a file.
   *
   * @param seed - the seed
   * @returns the file
   */
  private put(seed: FakeAssetSeed): FakeFile {
    this.counter += 1;
    const count = Math.max(1, seed.revisions ?? 1);
    const revision = revisionOf(seed);
    const file: FakeFile = {
      id: seed.id ?? `asset-${String(this.counter)}`,
      name: seed.name,
      folder: seed.folder ?? null,
      location: seed.location ?? "",
      revisions: Array.from({ length: count }, () => revision),
      current: count,
      canChange: seed.canChange ?? null,
      uses: seed.usedBy ?? [],
      hiddenUses: false,
      inTrash: false,
    };
    this.files.set(file.id, file);
    this.changed();
    return file;
  }

  /**
   * Forgets the list handed out and tells the listeners.
   */
  private changed(): void {
    this.snapshot = null;
    for (const listener of [...this.listeners]) {
      listener();
    }
  }

  /**
   * Returns a file as views see it.
   *
   * @param file - the file
   * @returns the view
   */
  private infoOf(file: FakeFile): AssetInfo {
    const revision = file.revisions[file.current - 1] ?? revisionOf({});
    return Object.freeze({
      id: file.id,
      name: file.name,
      folder: file.folder,
      location: file.location,
      revision: file.current,
      revisions: file.revisions.length,
      size: revision.bytes.length,
      mediaType: revision.mediaType,
      image: revision.width !== null,
      width: revision.width,
      height: revision.height,
      frames: revision.width === null ? null : 1,
      sound: revision.durationMs !== null,
      durationMs: revision.durationMs,
      updatedAt: UPDATED_AT,
      canChange: file.canChange ?? this.canEdit(),
    });
  }

  /**
   * Returns a file or fails.
   *
   * @param id - the file id
   * @returns the file
   * @throws Error if it does not exist
   */
  private require(id: string): FakeFile {
    const file = this.files.get(id);
    if (file === undefined) {
      throw new Error(`The fake host has no file "${id}"`);
    }
    return file;
  }

  /**
   * Takes the scripted refusal, if any.
   *
   * @param name - the file the refusal names
   * @param log - records the refusal in the upload log, if given
   * @throws AssetError when a refusal was scripted
   */
  private takeRefusal(name: string | null, log?: Omit<FakeAssetUpload, "refused">): void {
    const reason = this.refusal;
    if (reason === null) {
      return;
    }
    this.refusal = null;
    if (log !== undefined) {
      this.uploadLog.push({ ...log, refused: reason });
    }
    throw new AssetError(reason, name);
  }

  /**
   * Returns the files, the same object until one changes.
   *
   * @returns the list
   */
  list(): AssetList {
    if (this.snapshot === null && this.listFailed) {
      this.snapshot = Object.freeze({ status: "failed", assets: new Map<string, AssetInfo>() });
    }
    if (this.snapshot === null) {
      this.snapshot = Object.freeze({
        status: "ready",
        assets: new Map([...this.files.values()].map((file) => [file.id, this.infoOf(file)])),
      });
    }
    return this.snapshot;
  }

  /**
   * Listens for changes of the files.
   *
   * @param _projectId - the project; the fake has one
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(_projectId: string, listener: () => void): () => void {
    const own = (): void => listener();
    this.listeners.add(own);
    return () => {
      this.listeners.delete(own);
    };
  }

  /**
   * Counts that the list was asked for again; it answers once the test lets it.
   */
  refresh(): void {
    this.refreshCount += 1;
  }

  /**
   * Returns a stand-in address of a revision's content, which nothing serves.
   *
   * @param projectId - the project
   * @param item - the file and revision
   * @returns the address
   */
  contentUrl(projectId: string, item: AssetBatchItem): string {
    return `/fake/${projectId}/${item.id}/${String(item.revision)}`;
  }

  /**
   * Returns the blob of a revision, or of its preview.
   *
   * @param file - the file
   * @param number - the revision
   * @param preview - the preview size, or `null`
   * @returns the blob, or `null` when the revision does not exist
   */
  private blobOf(file: FakeFile, number: number, preview: AssetPreviewSize | null): Blob | null {
    const revision = file.revisions[number - 1];
    if (revision === undefined || revision.width === null || revision.height === null) {
      return null;
    }
    const scale = preview === null ? 1 : Math.min(1, preview / Math.max(revision.width, revision.height));
    const blob = new Blob([revision.bytes.slice()], { type: preview === null || scale === 1 ? revision.mediaType : "image/png" });
    if (revision.decodes) {
      this.real.add(blob);
    }
    this.sizes.set(blob, { width: Math.max(1, Math.round(revision.width * scale)), height: Math.max(1, Math.round(revision.height * scale)) });
    return blob;
  }

  /**
   * Answers a batch read with stand-in bytes, recording it, as the server does: a file named twice is answered once,
   * a file that is no image is skipped as `not-image`, an original over 1 MiB as `too-large`, and a preview larger
   * than its size that no single read made yet as `pending`.
   *
   * @param _projectId - the project; the fake has one
   * @param items - the files and revisions
   * @param preview - the preview size, or `null`
   * @returns the bytes and the skipped files
   * @throws Error when a file's reads were made to fail
   */
  readBatch(_projectId: string, items: readonly AssetBatchItem[], preview: AssetPreviewSize | null): Promise<AssetBatchAnswer> {
    this.batchLog.push({ count: items.length, preview });
    const files: { id: string; revision: number; blob: Blob }[] = [];
    const skipped: AssetBatchAnswer["skipped"][number][] = [];
    const seen = new Set<string>();
    for (const item of items) {
      if (this.failing.has(item.id)) {
        return Promise.reject(new Error(`The fake host failed to read "${item.id}"`));
      }
      // As the server: a file named twice is answered once, at the first revision asked for.
      if (seen.has(item.id)) {
        continue;
      }
      seen.add(item.id);
      const file = this.files.get(item.id);
      const revision = file?.revisions[item.revision - 1];
      if (file === undefined || revision === undefined) {
        continue;
      }
      const blob = this.blobOf(file, item.revision, preview);
      if (blob === null) {
        skipped.push({ id: item.id, reason: "not-image" });
      } else if (preview === null && revision.bytes.length > BATCH_ORIGINAL_LIMIT) {
        skipped.push({ id: item.id, reason: "too-large" });
      } else if (preview !== null && Math.max(revision.width ?? 0, revision.height ?? 0) > preview && !this.madePreviews.has(`${item.id}@${String(item.revision)}:${String(preview)}`)) {
        skipped.push({ id: item.id, reason: "pending" });
      } else {
        files.push({ id: item.id, revision: item.revision, blob });
      }
    }
    return Promise.resolve({ files, skipped });
  }

  /**
   * Answers a single read with stand-in bytes, counting it.
   *
   * @param _projectId - the project; the fake has one
   * @param item - the file and revision
   * @param preview - the preview size, or `null`
   * @returns the bytes
   * @throws Error when the file is gone, no image, or its reads were made to fail
   */
  readContent(_projectId: string, item: AssetBatchItem, preview: AssetPreviewSize | null): Promise<Blob> {
    this.singles += 1;
    if (preview !== null) {
      // Reading a preview on its own makes it, so later batches carry it.
      this.madePreviews.add(`${item.id}@${String(item.revision)}:${String(preview)}`);
    }
    const file = this.files.get(item.id);
    const blob = file === undefined || this.failing.has(item.id) ? null : this.blobOf(file, item.revision, preview);
    return blob === null ? Promise.reject(new Error(`The fake host has no image "${item.id}"`)) : Promise.resolve(blob);
  }

  /**
   * Makes a stand-in bitmap with the size of the bytes handed out, whose `close` is counted.
   *
   * @param blob - bytes this fake handed out
   * @returns the bitmap
   * @throws Error for bytes the fake did not hand out
   */
  decode(blob: Blob): Promise<ImageBitmap> {
    const size = this.sizes.get(blob);
    if (size === undefined) {
      return Promise.reject(new Error("The fake host did not hand out these bytes"));
    }
    if (this.real.has(blob) && typeof createImageBitmap === "function") {
      // A real image, as a live demo shows its tiles: the browser decodes it, and its close is counted all the same.
      return createImageBitmap(blob).then((decoded) => {
        const close = decoded.close.bind(decoded);
        let open = true;
        decoded.close = () => {
          if (open) {
            open = false;
            this.closed += 1;
          }
          close();
        };
        return decoded;
      });
    }
    let open = true;
    const bitmap = {
      width: size.width,
      height: size.height,
      close: () => {
        if (open) {
          open = false;
          this.closed += 1;
        }
      },
    };
    return Promise.resolve(bitmap as unknown as ImageBitmap);
  }

  /**
   * Answers where a file is used, as set with `setUses`.
   *
   * @param _projectId - the project; the fake has one
   * @param id - the file id
   * @returns the uses, or `null` for a missing file
   */
  uses(_projectId: string, id: string): Promise<AssetUsesAnswer | null> {
    const file = this.files.get(id);
    if (file === undefined) {
      return Promise.resolve(null);
    }
    return Promise.resolve({ inUse: file.uses.length > 0 || file.hiddenUses || file.inTrash, documents: file.uses, inTrash: file.inTrash });
  }

  /**
   * Answers a pick as scripted, recording it.
   *
   * @param _projectId - the project; the fake has one
   * @param options - what the view asked for
   * @param module - the module that asked
   * @returns the scripted answer
   */
  pick(_projectId: string, options: PickAssetOptions, module: string): Promise<AssetRef | null> {
    // The fake answers at once, so a pick never waits and none can be withdrawn.
    this.pickLog.push({ options, module });
    const answer = typeof this.pickAnswer === "function" ? this.pickAnswer(options) : this.pickAnswer;
    return Promise.resolve(answer);
  }

  /**
   * Adds the files, unless a refusal was scripted or the role forbids it, recording the upload.
   *
   * @param _projectId - the project; the fake has one
   * @param files - the files
   * @param options - the folder and the name
   * @param module - the module that asked
   * @returns the new files
   * @throws AssetError when a refusal was scripted, or `forbidden` for a viewer
   */
  async upload(_projectId: string, files: readonly File[], options: UploadAssetOptions, module: string): Promise<readonly AssetInfo[]> {
    const folder = options.folder ?? null;
    const names = files.map((file, index) => (index === 0 && files.length === 1 && options.name !== undefined ? options.name : file.name));
    this.takeRefusal(names[0] ?? null, { names, folder, module });
    if (!this.canEdit()) {
      this.uploadLog.push({ names, folder, module, refused: "forbidden" });
      throw new AssetError("forbidden", names[0] ?? null);
    }
    const added: AssetInfo[] = [];
    for (const [index, file] of files.entries()) {
      const bytes = new Uint8Array(await file.arrayBuffer());
      added.push(this.infoOf(this.put({ name: names[index] ?? file.name, folder, bytes, mediaType: file.type === "" ? undefined : file.type, durationMs: this.soundLengths.get(file) })));
    }
    this.uploadLog.push({ names, folder, module, refused: null });
    return added;
  }

  /**
   * Adds a revision, warning about a size change as scripted when documents use the file.
   *
   * @param _projectId - the project; the fake has one
   * @param id - the file id
   * @param upload - the new content; one made with `imageFile` brings its size
   * @param options - whether to warn about a size change
   * @returns what the replacement did
   * @throws AssetError when a refusal was scripted, the file is gone, or the person may not change it
   */
  async replace(_projectId: string, id: string, upload: File, options: ReplaceAssetOptions): Promise<AssetReplacement> {
    this.takeRefusal(upload.name);
    const file = this.files.get(id);
    if (file === undefined) {
      throw new AssetError("not-available", upload.name);
    }
    if (!(file.canChange ?? this.canEdit())) {
      throw new AssetError("forbidden", upload.name);
    }
    const before = file.revisions[file.current - 1] ?? revisionOf({});
    const bytes = new Uint8Array(await upload.arrayBuffer());
    const size = this.imageSizes.get(upload);
    const durationMs = this.soundLengths.get(upload);
    const next: FakeRevision =
      durationMs !== undefined
        ? revisionOf({ durationMs, bytes, mediaType: upload.type })
        : size === undefined
          ? { ...before, bytes, mediaType: upload.type === "" ? before.mediaType : upload.type }
          : { width: size.width, height: size.height, durationMs: null, bytes, mediaType: upload.type === "" ? "image/png" : upload.type, decodes: false };
    file.revisions.push(next);
    file.current = file.revisions.length;
    this.changed();
    const resized = (next.width !== before.width || next.height !== before.height) && (file.uses.length > 0 || file.hiddenUses);
    const sizeChange = resized
      ? { width: before.width, height: before.height, newWidth: next.width, newHeight: next.height, documents: file.uses }
      : null;
    if (sizeChange !== null && options.warnOnSizeChange !== false) {
      this.sizeWarningLog.push(file.id);
      if (this.undoOnSizeWarning) {
        file.revisions.push(before);
        file.current = file.revisions.length;
        this.changed();
        return { asset: this.infoOf(file), sizeChange, undone: true };
      }
    }
    return { asset: this.infoOf(file), sizeChange, undone: false };
  }

  /**
   * Returns the test's side of the files.
   *
   * @returns the controls and records
   */
  controls(): FakeAssets {
    const pickLog = this.pickLog;
    const uploadLog = this.uploadLog;
    const batchLog = this.batchLog;
    const sizeWarningLog = this.sizeWarningLog;
    const counts = (): { readonly singles: number; readonly closed: number; readonly refreshes: number } => ({ singles: this.singles, closed: this.closed, refreshes: this.refreshCount });
    return {
      picks: pickLog,
      uploads: uploadLog,
      batches: batchLog,
      sizeWarnings: sizeWarningLog,
      get singleReads() {
        return counts().singles;
      },
      get closedBitmaps() {
        return counts().closed;
      },
      get refreshes() {
        return counts().refreshes;
      },
      failList: (failed) => {
        this.listFailed = failed;
        this.changed();
      },
      soundFile: (name, durationMs, type = "audio/ogg") => {
        const made = new File([new Uint8Array(1)], name, { type });
        this.soundLengths.set(made, durationMs);
        return made;
      },
      add: (seed) => this.infoOf(this.put(seed)),
      replace: (id, change) => {
        const file = this.require(id);
        const before = file.revisions[file.current - 1];
        file.revisions.push(
          revisionOf({
            width: change.width ?? before?.width ?? undefined,
            height: change.height ?? before?.height ?? undefined,
            durationMs: change.durationMs ?? before?.durationMs ?? undefined,
            mediaType: change.mediaType ?? before?.mediaType,
            bytes: change.bytes,
          }),
        );
        file.current = file.revisions.length;
        this.changed();
        return this.infoOf(file);
      },
      remove: (id) => {
        if (this.files.delete(id)) {
          this.changed();
        }
      },
      setUses: (id, documents, hidden = false, inTrash = false) => {
        const file = this.require(id);
        file.uses = documents;
        file.hiddenUses = hidden;
        file.inTrash = inTrash;
      },
      answerPicks: (answer) => {
        this.pickAnswer = answer;
      },
      refuseNext: (reason) => {
        this.refusal = reason;
      },
      answerSizeWarnings: (undo) => {
        this.undoOnSizeWarning = undo;
      },
      failReads: (id) => {
        this.failing.add(id);
      },
      imageFile: (name, width, height, type = "image/png") => {
        const made = new File([new Uint8Array(Math.max(1, width * height))], name, { type });
        this.imageSizes.set(made, { width, height });
        return made;
      },
    };
  }
}
