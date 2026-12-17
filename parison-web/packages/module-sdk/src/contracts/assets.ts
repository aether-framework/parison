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
 * The shapes of a project's files as modules see them: references, what a file is, the states a view shows, and the
 * part of the host that reads, picks, uploads and replaces them.
 *
 * @remarks
 * A file is everything in a project's tree that is not a document: a tileset sheet, a portrait, a sound, an Aseprite
 * source. A module never fetches a file's address itself; it holds an {@link AssetRef} in its records and asks the
 * SDK's hooks for what it needs, which go through the host so that access, caching and the person's view of the tree
 * stay the shell's.
 *
 * @packageDocumentation
 */

import type { Loadable } from "./loadable.ts";

/**
 * A reference to a file of the project, as a module keeps it in its records.
 *
 * @remarks
 * It points at the file, not at its bytes: when someone replaces the file, every reference shows the new content.
 * Pin a {@link AssetRef.revision} only where a document must keep showing one revision whatever happens to the file.
 *
 * The shape is the one the server's reference index reads, `{"asset": "<id>"}` or `{"asset": "<id>", "revision": 2}`,
 * so a module stores it in its content as it is, and the server finds it, lists the document under "used in", and
 * refuses to delete a file a document still uses.
 *
 * @example
 * ```ts
 * interface Tileset { readonly name: string; readonly image: AssetRef | null }
 * const tileset: Tileset = { name: "Forest", image: { asset: "0f8c…" } };
 * ```
 *
 * @category Assets
 */
export interface AssetRef {
  /** The file id; it never changes, also not when the file is renamed, moved or replaced. */
  readonly asset: string;
  /**
   * The revision the reference is pinned to, from 1; absent to follow the file's current revision.
   *
   * @defaultValue the current revision
   */
  readonly revision?: number;
}

/**
 * The sizes the host makes previews in, as the longest side in pixels.
 *
 * @category Assets
 */
export type AssetPreviewSize = 64 | 256;

/**
 * A file of the project, as the signed-in person sees it.
 *
 * @category Assets
 */
export interface AssetInfo {
  /** The file id. */
  readonly id: string;
  /** Its name with its extension, such as `forest.png`. */
  readonly name: string;
  /** The folder it sits in, or `null` at the top of the project. */
  readonly folder: string | null;
  /** The folder names from the top down, joined by " › "; empty at the top. */
  readonly location: string;
  /** The number of the revision it shows now, from 1. */
  readonly revision: number;
  /** How many revisions it has. */
  readonly revisions: number;
  /** The size of the current revision in bytes. */
  readonly size: number;
  /**
   * What the current revision's bytes are, read from the bytes themselves: `image/png`, `image/jpeg`, `image/gif`,
   * `image/webp`, `audio/wav`, `audio/ogg`, `audio/mpeg`, or `application/octet-stream` for everything Parison
   * neither shows nor plays.
   */
  readonly mediaType: string;
  /** Whether the current revision is an image Parison shows; only then are the sizes and bitmaps there. */
  readonly image: boolean;
  /** The image's width in pixels, or `null` for a file that is no image. */
  readonly width: number | null;
  /** The image's height in pixels, or `null`. */
  readonly height: number | null;
  /** The image's frames, `1` for a still image, or `null`. */
  readonly frames: number | null;
  /** Whether the current revision is a sound Parison plays; only then is the length there. */
  readonly sound: boolean;
  /** The sound's length in milliseconds, or `null` for a file that is no sound. */
  readonly durationMs: number | null;
  /** When it was added, last replaced, renamed or moved, as an ISO 8601 instant. */
  readonly updatedAt: string;
  /** Whether the person may replace, rename, move and delete it. */
  readonly canChange: boolean;
}

/**
 * What the host knows about the files of a project.
 *
 * @remarks
 * The host returns the same object as long as nothing changed, so it can be read in a render.
 */
export interface AssetList {
  /** `loading` before the first answer, `ready` after it, `failed` when it could not be read. */
  readonly status: "loading" | "ready" | "failed";
  /** The files the person sees, by id; empty while loading or failed. */
  readonly assets: ReadonlyMap<string, AssetInfo>;
}

/**
 * Where a referenced file stands, as `useAsset` returns it.
 *
 * @remarks
 * - `loading`: the host has not read the project's files yet.
 * - `available`: the file exists and the person sees it; `revision` is the one the reference shows, the pinned one or
 *   the file's current one.
 * - `not-available`: the file does not exist, the person does not see its folder, or the reference is pinned to a
 *   revision it does not have. The three are one state on purpose: a reference never tells whether a hidden file
 *   exists. Show it as a placeholder that says the file is not available, never as an error of the view.
 * - `failed`: the project's files could not be read, as on a lost connection; nothing is known about the reference.
 *   Never treat it as `not-available`: a module that cleans up references to missing files must leave this one alone.
 *   It is read again when the files are.
 *
 * @category Assets
 */
export type AssetState =
  | {
      /** The files are not read yet. */
      readonly status: "loading";
      /** Nothing yet. */
      readonly asset: null;
      /** Nothing yet. */
      readonly revision: null;
    }
  | {
      /** The file is there. */
      readonly status: "available";
      /** The file. */
      readonly asset: AssetInfo;
      /** The revision the reference shows. */
      readonly revision: number;
    }
  | {
      /** Missing, hidden or pinned to a revision it does not have. */
      readonly status: "not-available";
      /** Nothing. */
      readonly asset: null;
      /** Nothing. */
      readonly revision: null;
    }
  | {
      /** The files could not be read. */
      readonly status: "failed";
      /** Nothing. */
      readonly asset: null;
      /** Nothing. */
      readonly revision: null;
    };

/**
 * Why a file has no bitmap although it is available.
 *
 * - `not-image`: it is no image Parison shows, such as an Aseprite file or an SVG.
 * - `no-preview`: the host cannot decode it, or it is beyond the bounds the host decodes.
 * - `error`: reading or decoding failed; it is tried again when a component asks for it anew.
 *
 * @category Assets
 */
export type AssetBitmapFailure = "not-image" | "no-preview" | "error";

/**
 * A referenced image as `useAssetBitmap` returns it: decoded, ready to draw on a canvas.
 *
 * @category Assets
 */
export type AssetBitmapState =
  | {
      /** The file or its bytes are on their way. */
      readonly status: "loading";
      /** Nothing yet. */
      readonly bitmap: null;
    }
  | {
      /** The bitmap is there. */
      readonly status: "available";
      /**
       * The decoded image; for a preview it fits the preview's size, otherwise it has the image's own size.
       *
       * @remarks
       * The SDK owns it and closes it once no component uses it and the cache needs the room. Draw it; never close it
       * or keep it beyond the component that asked for it.
       */
      readonly bitmap: ImageBitmap;
      /** The file. */
      readonly asset: AssetInfo;
      /** The revision the bitmap shows. */
      readonly revision: number;
    }
  | {
      /** Missing, hidden or pinned to a revision it does not have; see {@link AssetState}. */
      readonly status: "not-available";
      /** Nothing. */
      readonly bitmap: null;
    }
  | {
      /** The file is there, but has no bitmap. */
      readonly status: "failed";
      /** Nothing. */
      readonly bitmap: null;
      /** Why. */
      readonly reason: AssetBitmapFailure;
    };

/**
 * The bitmaps of many referenced images, as `useAssetBitmaps` returns them.
 *
 * @remarks
 * The object stays the same as long as none of its states changes, so it can be a dependency of an effect that draws.
 *
 * @category Assets
 */
export interface AssetBitmaps {
  /** `loading` while any of the references is still loading, `ready` once each has its final state. */
  readonly status: "loading" | "ready";
  /**
   * Returns the state of one reference.
   *
   * @param ref - one of the references the hook was given; another one reads as `loading`
   * @returns its state
   */
  get(ref: AssetRef): AssetBitmapState;
}

/**
 * A document that uses a file, one the person sees.
 *
 * @category Assets
 */
export interface AssetUser {
  /** The document id; open it with `openDocument` from the editor context. */
  readonly id: string;
  /** Its module id. */
  readonly module: string;
  /** Its document type. */
  readonly type: string;
  /** Its name. */
  readonly name: string;
  /** The folder names from the top down, joined by " › "; empty at the top. */
  readonly location: string;
}

/**
 * Where a file is used, as `useAssetUses` returns it.
 *
 * @remarks
 * When documents the person does not see use the file, `inUse` is `true` and nothing more is said about them, not even
 * how many there are. Word it as "documents you cannot see use it", never with a number.
 *
 * @category Assets
 */
export type AssetUses =
  | {
      /** The uses are on their way. */
      readonly status: "loading";
    }
  | {
      /** The answer is there. */
      readonly status: "ready";
      /** Whether any document uses the file, seen by the person or not. */
      readonly inUse: boolean;
      /** The documents the person sees that use it, each once, by name. */
      readonly documents: readonly AssetUser[];
      /** Whether a deleted document that an undo may still bring back uses it. */
      readonly inTrash: boolean;
    }
  | {
      /** The file is missing or hidden, as for {@link AssetState}. */
      readonly status: "not-available";
    }
  | {
      /** The uses could not be read; they are read again when the reference changes or the component mounts anew. */
      readonly status: "failed";
    };

/** The answer the host gives about one file's uses. */
export interface AssetUsesAnswer {
  /** Whether any document uses the file, seen by the person or not. */
  readonly inUse: boolean;
  /** The documents the person sees that use it. */
  readonly documents: readonly AssetUser[];
  /** Whether a deleted document that an undo may still bring back uses it. */
  readonly inTrash: boolean;
}

/**
 * What the shell's file picker shows and lets the person choose.
 *
 * @category Assets
 */
export interface PickAssetOptions {
  /**
   * Which files may be picked: `image` for images Parison shows (PNG, JPEG, GIF, WebP), `sound` for sounds Parison
   * plays (WAV, Ogg Vorbis and Opus, MP3), `any` for every file.
   *
   * @defaultValue `"image"`
   */
  readonly kind?: "image" | "sound" | "any";
  /**
   * Narrows the pick to these media types, such as `["image/png"]`; files of other types are shown but cannot be
   * picked, with the reason.
   *
   * @defaultValue every type the kind allows
   */
  readonly mediaTypes?: readonly string[];
  /**
   * The picker's title, already translated, such as "Choose the tileset's image".
   *
   * @defaultValue the shell's "Choose a file", "Choose an image" or "Choose a sound"
   */
  readonly title?: string;
  /**
   * The folder the picker opens in; the person may leave it.
   *
   * @defaultValue the folder of the current pick, else the top of the project
   */
  readonly folder?: string | null;
  /**
   * The file the reference shows now, marked as the current choice.
   *
   * @defaultValue none
   */
  readonly current?: AssetRef | null;
  /**
   * Whether the picker offers to upload files into the folder it shows, when the person may change it.
   *
   * @defaultValue `true`
   */
  readonly upload?: boolean;
}

/**
 * Where uploaded files go.
 *
 * @category Assets
 */
export interface UploadAssetOptions {
  /**
   * The folder to add them to, or `null` for the top of the project.
   *
   * @defaultValue the top of the project
   */
  readonly folder?: string | null;
  /**
   * The name to give a single file instead of its own; ignored for several files.
   *
   * @defaultValue the file's own name
   */
  readonly name?: string;
}

/**
 * How a replacement treats a change of the image's size.
 *
 * @category Assets
 */
export interface ReplaceAssetOptions {
  /**
   * Whether the shell warns, when the new image has another width or height and documents use the file, with the
   * documents and a way to take the replacement back.
   *
   * @defaultValue `true`
   */
  readonly warnOnSizeChange?: boolean;
}

/**
 * How a replacement changed the size of an image that documents use.
 *
 * @category Assets
 */
export interface AssetSizeChange {
  /** The width before, or `null` if it was no image. */
  readonly width: number | null;
  /** The height before, or `null`. */
  readonly height: number | null;
  /** The width now, or `null` if it is no image now. */
  readonly newWidth: number | null;
  /** The height now, or `null`. */
  readonly newHeight: number | null;
  /** The documents the person sees that show the file's current revision. */
  readonly documents: readonly AssetUser[];
}

/**
 * What a replacement did.
 *
 * @category Assets
 */
export interface AssetReplacement {
  /** The file as it is now: after the replacement, or after taking it back. */
  readonly asset: AssetInfo;
  /** How the size changed while documents use the file, or `null` when it did not or none does. */
  readonly sizeChange: AssetSizeChange | null;
  /** Whether the person took the replacement back from the size warning; the earlier image is current again then. */
  readonly undone: boolean;
}

/**
 * Why the host refused an upload or a replacement.
 *
 * - `too-large`: the file is larger than the server takes for one file.
 * - `image-too-large`: the image has more pixels, or longer sides, than the server takes.
 * - `image-invalid`: the image cannot be read.
 * - `image-polyglot`: the image carries more than an image.
 * - `sound-too-long`: the sound is longer than the server takes.
 * - `name-taken`: something in the folder already has the name.
 * - `invalid-name`: the name breaks the rules of names in the tree.
 * - `path-limit`: the place would break the project's limits on paths.
 * - `forbidden`: the person may not change the folder or the file.
 * - `not-available`: the folder or the file is missing or hidden.
 * - `conflict`: the file changed meanwhile; read it again and retry.
 * - `failed`: anything else, such as a lost connection.
 *
 * More reasons may follow in a minor release; treat one you do not know like `failed`.
 *
 * @category Assets
 */
export type AssetErrorReason =
  | "too-large"
  | "image-too-large"
  | "image-invalid"
  | "image-polyglot"
  | "sound-too-long"
  | "name-taken"
  | "invalid-name"
  | "path-limit"
  | "forbidden"
  | "not-available"
  | "conflict"
  | "failed";

/**
 * The error an upload or a replacement rejects with.
 *
 * @remarks
 * The shell has already told the person, naming the file; a module catches it only to change its own state, such as
 * leaving a field empty.
 *
 * @category Assets
 */
export class AssetError extends Error {
  /** Why the host refused. */
  readonly reason: AssetErrorReason;
  /** The name of the file the refusal is about, or `null` when it names none. */
  readonly file: string | null;

  /**
   * Creates the error.
   *
   * @param reason - why the host refused
   * @param file - the name of the file it is about, or `null`
   * @param message - the message for logs; a generic one when left out
   */
  constructor(reason: AssetErrorReason, file: string | null = null, message?: string) {
    super(message ?? (file === null ? `The file was refused: ${reason}` : `"${file}" was refused: ${reason}`));
    this.name = "AssetError";
    this.reason = reason;
    this.file = file;
  }
}

/**
 * A sound of the project, ready to play.
 *
 * @category Assets
 */
export interface AssetSound {
  /**
   * The address an `<audio>` element plays it from; it belongs to one revision, so a replaced file has a new one. The
   * browser reads the sound in pieces as it plays.
   */
  readonly url: string;
  /** Its length in milliseconds, or `null` for a pinned earlier revision, whose length only playing it tells. */
  readonly durationMs: number | null;
  /** The file, as it is now. */
  readonly asset: AssetInfo;
  /** The revision the address is of. */
  readonly revision: number;
}

/**
 * An image of the project, decoded and ready to draw.
 *
 * @category Assets
 */
export interface AssetBitmap {
  /** The bitmap; it belongs to the SDK, so never close it. */
  readonly bitmap: ImageBitmap;
  /** The file, as it is now. */
  readonly asset: AssetInfo;
  /** The revision the bitmap is of. */
  readonly revision: number;
}

/**
 * The project's images and sounds for code outside a component, such as a service: read at once, with a listener that
 * says when to read again.
 *
 * @remarks
 * While someone listens, the same reference gives the same object until something changed, so the answers can be
 * handed on to `useSyncExternalStore`, and the bitmaps read stay decoded. Without a listener they are kept only as
 * long as the cache has room. In a component, use `useAssetBitmap` and `useAssetSound`.
 *
 * @example
 * ```ts
 * const sheet = context.assets.bitmap(look.image);
 * if (sheet.state === "ready") pen.drawImage(sheet.value.bitmap, 0, 0);
 * ```
 *
 * @category Assets
 */
export interface AssetReader {
  /**
   * Reads an image, loading it when nobody has yet.
   *
   * @param ref - the reference, or `null`, which reads as missing
   * @returns where it stands; `unreadable` for a file that is no image or cannot be decoded
   */
  bitmap(ref: AssetRef | null): Loadable<AssetBitmap>;
  /**
   * Reads a sound's address and length; its bytes are read when it plays.
   *
   * @param ref - the reference, or `null`, which reads as missing
   * @returns where it stands; `unreadable` for a file that is no sound Parison plays
   */
  sound(ref: AssetRef | null): Loadable<AssetSound>;
  /**
   * Listens for changes of the project's files and of the images read.
   *
   * @param listener - called when a reference may read differently than before
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
}

/** A file and revision a batch read asks for. */
export interface AssetBatchItem {
  /** The file id. */
  readonly id: string;
  /** The revision. */
  readonly revision: number;
}

/**
 * Why a batch read left a visible file out.
 *
 * - `not-image`: it is no image Parison shows.
 * - `too-large`: its original is larger than a batch carries; read it on its own.
 * - `no-preview`: it cannot be decoded.
 * - `pending`: its preview is not made yet; read it on its own, which makes it.
 */
export type AssetSkipReason = "not-image" | "too-large" | "no-preview" | "pending";

/** What a batch read answered. */
export interface AssetBatchAnswer {
  /** The files whose bytes came. */
  readonly files: readonly {
    /** The file id. */
    readonly id: string;
    /** The revision the bytes are of. */
    readonly revision: number;
    /** The bytes, with their media type. */
    readonly blob: Blob;
  }[];
  /** The visible files left out, and why; a missing or hidden file is in neither list. */
  readonly skipped: readonly {
    /** The file id. */
    readonly id: string;
    /** Why. */
    readonly reason: AssetSkipReason;
  }[];
}

/**
 * The part of the host that knows the project's files: the SDK's file hooks go through it.
 *
 * @remarks
 * Only the shell and the SDK's test host implement it. A module never sees it; it uses `useAsset`,
 * `useAssetBitmap`, `useAssetBitmaps`, `useAssetSound`, `useAssetUses` and `useAssetActions`.
 */
export interface HostAssets {
  /**
   * Returns the files the person sees in a project.
   *
   * @param projectId - the project
   * @returns the list; the same object until it changes
   */
  list(projectId: string): AssetList;
  /**
   * Listens for changes of the list; the first listener starts the first read.
   *
   * @param projectId - the project
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(projectId: string, listener: () => void): () => void;
  /**
   * Reads the list again after it could not be read; its status is `loading` until the answer.
   *
   * @param projectId - the project
   */
  refresh(projectId: string): void;
  /**
   * Returns the address of one revision's content, for an element that reads it by itself, such as `<audio>`.
   *
   * @param projectId - the project
   * @param item - the file and revision
   * @returns the address, of the host's own origin
   */
  contentUrl(projectId: string, item: AssetBatchItem): string;
  /**
   * Reads many images at once, at most 500.
   *
   * @param projectId - the project
   * @param items - the files and revisions
   * @param preview - the preview size, or `null` for the originals
   * @param signal - aborts the read
   * @returns the bytes that came and the files left out
   */
  readBatch(projectId: string, items: readonly AssetBatchItem[], preview: AssetPreviewSize | null, signal?: AbortSignal): Promise<AssetBatchAnswer>;
  /**
   * Reads one revision's content or preview on its own.
   *
   * @param projectId - the project
   * @param item - the file and revision
   * @param preview - the preview size, or `null` for the original
   * @param signal - aborts the read
   * @returns the bytes
   */
  readContent(projectId: string, item: AssetBatchItem, preview: AssetPreviewSize | null, signal?: AbortSignal): Promise<Blob>;
  /**
   * Decodes an image's bytes.
   *
   * @param blob - the bytes
   * @returns the bitmap
   */
  decode(blob: Blob): Promise<ImageBitmap>;
  /**
   * Reads where a file is used.
   *
   * @param projectId - the project
   * @param id - the file id
   * @param signal - aborts the read
   * @returns the uses, or `null` when the file is missing or hidden
   */
  uses(projectId: string, id: string, signal?: AbortSignal): Promise<AssetUsesAnswer | null>;
  /**
   * Shows the shell's file picker.
   *
   * @remarks
   * A module has at most one pick open: a second one while the first waits answers `null` at once. A pick answers
   * `null` as well when its signal aborts, as when the view that asked unmounts, and when the person leaves the project.
   *
   * @param projectId - the project
   * @param options - what the picker offers
   * @param module - the module that asks
   * @param signal - withdraws the pick
   * @returns the picked file, or `null` when the person canceled or the pick was withdrawn
   */
  pick(projectId: string, options: PickAssetOptions, module: string, signal?: AbortSignal): Promise<AssetRef | null>;
  /**
   * Uploads files into one folder, all of them or none, showing the progress.
   *
   * @param projectId - the project
   * @param files - the files, at least one
   * @param options - where they go
   * @param module - the module that asks
   * @returns the new files, in the order given
   * @throws {@link AssetError} when the server refuses, after the shell told the person
   */
  upload(projectId: string, files: readonly File[], options: UploadAssetOptions, module: string): Promise<readonly AssetInfo[]>;
  /**
   * Replaces a file's content with a new revision.
   *
   * @param projectId - the project
   * @param id - the file id
   * @param file - the new content
   * @param options - whether to warn about a size change
   * @param module - the module that asks
   * @returns what the replacement did
   * @throws {@link AssetError} when the server refuses, after the shell told the person
   */
  replace(projectId: string, id: string, file: File, options: ReplaceAssetOptions, module: string): Promise<AssetReplacement>;
}
