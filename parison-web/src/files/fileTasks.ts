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
 * What the shell does with files on behalf of the explorer, its file view and module views: uploads with their
 * progress, the picker a module asked for, and the warning after a replacement changed an image's size.
 *
 * @remarks
 * One store for the page, outside React: the explorer, a dialog in the picker and a module's `uploadAsset` start the
 * same uploads, and the dialogs are shown by one host component, whoever asked.
 *
 * @packageDocumentation
 */

import type { AssetErrorReason, AssetRef, PickAssetOptions } from "@parison/module-sdk/host";
import { toastStore } from "@parison/ui/shell";
import i18next from "i18next";

import { requestWriter, type Writer } from "@/api/client";
import { filesKey, refusedFileName, uploadFiles, type ProjectFile, type SizeChange } from "@/api/files";
import { invalidate, whenResourcesClear } from "@/data/resource";
import { changeProblem, type ChangeProblem } from "@/editor/explorer/folderTree";
import { fileOpening } from "@/files/fileOpener";

/** An upload as the explorer shows it. */
export interface UploadTask {
  /** A key for the list. */
  readonly id: number;
  /** The project. */
  readonly projectId: string;
  /** The folder the files go to, or `null` for the top. */
  readonly folder: string | null;
  /** The folder's name, or the project's top, as people read it. */
  readonly where: string;
  /** Stops the upload; nothing is added. */
  readonly cancel: () => void;
  /** The names of the files, in order. */
  readonly names: readonly string[];
  /** The bytes sent so far. */
  readonly sent: number;
  /** The bytes to send, or `null` while unknown. */
  readonly total: number | null;
}

/** A pick a module asked for, waiting for the person. */
export interface PickRequest {
  /** A key, new for every request. */
  readonly id: number;
  /** The project. */
  readonly projectId: string;
  /** What the picker offers. */
  readonly options: PickAssetOptions;
  /** The module that asked. */
  readonly module: string;
  /**
   * Answers the request; answering twice does nothing.
   *
   * @param picked - the picked file, or `null` when the person canceled
   */
  readonly resolve: (picked: AssetRef | null) => void;
}

/** A size warning waiting for the person, after a replacement a module asked for. */
export interface SizeWarning {
  /** A key, new for every warning. */
  readonly id: number;
  /** The project. */
  readonly projectId: string;
  /** The file as the replacement left it. */
  readonly file: ProjectFile;
  /** How its size changed. */
  readonly change: SizeChange;
  /** The revision the file showed before. */
  readonly previous: number;
  /** The revision a restore made current again, or `null` for a replacement. */
  readonly restoredFrom: number | null;
  /**
   * Answers the warning; answering twice does nothing.
   *
   * @param undo - `true` to take the replacement back
   */
  readonly resolve: (undo: boolean) => void;
}

/** What the store holds. */
export interface FileTasksSnapshot {
  /** The uploads under way, oldest first. */
  readonly uploads: readonly UploadTask[];
  /** The picks waiting, oldest first; the picker shows the first. */
  readonly picks: readonly PickRequest[];
  /** The size warnings waiting, oldest first; the first is shown. */
  readonly warnings: readonly SizeWarning[];
}

/** The current state. */
let snapshot: FileTasksSnapshot = Object.freeze({ uploads: [], picks: [], warnings: [] });

/** The listeners. */
const listeners = new Set<() => void>();

/** Counts the keys. */
let counter = 0;

/**
 * Replaces the state and tells the listeners.
 *
 * @param next - the new state
 */
function set(next: Partial<FileTasksSnapshot>): void {
  snapshot = Object.freeze({ ...snapshot, ...next });
  for (const listener of [...listeners]) {
    listener();
  }
}

/**
 * Returns the current state.
 *
 * @returns the state; the same object until it changes
 */
export function fileTasks(): FileTasksSnapshot {
  return snapshot;
}

/**
 * Listens for changes.
 *
 * @param listener - called after each change
 * @returns a function that stops listening
 */
export function subscribeFileTasks(listener: () => void): () => void {
  const own = (): void => listener();
  listeners.add(own);
  return () => {
    listeners.delete(own);
  };
}

/**
 * Turns a refusal of the server into the reason a module reads.
 *
 * @param problem - the explorer's name for the problem, or `null`
 * @param reason - what the request failed with
 * @returns the reason
 */
export function assetErrorReason(problem: ChangeProblem | null, reason: unknown): AssetErrorReason {
  switch (problem) {
    case "file-too-large":
      return "too-large";
    case "image-too-large":
    case "image-invalid":
    case "image-polyglot":
    case "sound-too-long":
    case "name-taken":
    case "path-limit":
      return problem;
    case "version-conflict":
      return "conflict";
    case "gone":
      return "not-available";
    case "not-allowed":
      return "forbidden";
    default:
      return (reason as { status?: unknown } | null)?.status === 422 ? "invalid-name" : "failed";
  }
}

/**
 * Says in one sentence why the server refused a file, naming it.
 *
 * @param name - the file's name, or `null` when the refusal names none
 * @param reason - what the request failed with
 * @returns the sentence
 */
export function refusalSentence(name: string | null, reason: unknown): string {
  const problem = changeProblem(reason);
  const why = problem === null ? i18next.t("files.upload.failed") : i18next.t(`folders.problem.${problem}`);
  return name === null ? why : i18next.t("files.upload.refused", { name, why });
}

/** The most files one upload takes, as the server does. */
export const MAX_FILES_PER_UPLOAD = 2000;

/** The most bytes one upload sends, as the server's request limit: 1 GB. */
export const MAX_UPLOAD_BYTES = 1024 * 1024 * 1024;

/** The image types a name's extension claims, by extension. */
const IMAGE_EXTENSIONS: Readonly<Record<string, string>> = { png: "PNG", jpg: "JPEG", jpeg: "JPEG", gif: "GIF", webp: "WebP" };

/**
 * Tells whether a file was named as an image but did not read as one, so the server kept it as a plain file.
 *
 * @example
 * ```ts
 * unreadableImage("broken.png", { width: null }); // "PNG"
 * unreadableImage("hero.aseprite", { width: null }); // null
 * ```
 *
 * @param name - the name the file was uploaded with
 * @param file - the file as the server answered
 * @returns the image type the name claims, or `null` when the name claims none or the file is an image
 */
export function unreadableImage(name: string, file: Pick<ProjectFile, "width">): string | null {
  if (file.width !== null) {
    return null;
  }
  const dot = name.lastIndexOf(".");
  return dot < 0 ? null : (IMAGE_EXTENSIONS[name.slice(dot + 1).toLowerCase()] ?? null);
}

/**
 * Takes the files of a drop from the system, leaving out folders, which a browser hands over as unreadable entries.
 *
 * @param transfer - the drop's data
 * @returns the files, and how many folders were left out
 */
export function droppedFiles(transfer: Pick<DataTransfer, "files" | "items">): { readonly files: File[]; readonly folders: number } {
  const files: File[] = [];
  let folders = 0;
  const items = [...(transfer.items ?? [])].filter((item) => item.kind === "file");
  if (items.length > 0 && typeof items[0]?.webkitGetAsEntry === "function") {
    for (const item of items) {
      const entry = item.webkitGetAsEntry();
      const file = item.getAsFile();
      if (entry?.isDirectory === true || file === null) {
        folders += 1;
      } else {
        files.push(file);
      }
    }
    return { files, folders };
  }
  return { files: [...transfer.files], folders };
}

/**
 * Uploads files into a folder, all or none, showing the progress with the destination and a way to cancel, and a
 * toast when it ends.
 *
 * @remarks
 * More files or bytes than the server takes are refused before anything is sent. A refusal names the file it is
 * about, and nothing is added. A file named as an image that the server kept as a plain file is pointed out. The
 * project's file list is read again either way, so every view of it, the SDK's references included, follows. Once the
 * person left, the upload goes on for them, but nobody else sees it or hears of its end.
 *
 * @param projectId - the project
 * @param files - the files, at least one
 * @param folder - the folder, or `null` for the top
 * @param where - the folder's name for the progress and the toast
 * @param name - the name to give a single file
 * @returns the new files, in the order given
 * @throws the request's error after the toast said what went wrong, or an `AbortError` when the person canceled
 */
export async function startUpload(projectId: string, files: readonly File[], folder: string | null, where: string, name?: string): Promise<ProjectFile[]> {
  const bytes = files.reduce((sum, file) => sum + file.size, 0);
  if (files.length > MAX_FILES_PER_UPLOAD || bytes > MAX_UPLOAD_BYTES) {
    const message = files.length > MAX_FILES_PER_UPLOAD ? i18next.t("files.upload.tooMany", { count: files.length, max: MAX_FILES_PER_UPLOAD }) : i18next.t("files.upload.tooMuch");
    toastStore.show({ kind: "error", message });
    throw new Error(message);
  }
  counter += 1;
  const id = counter;
  const sender = requestWriter();
  const controller = new AbortController();
  const names = files.map((file, index) => (index === 0 && files.length === 1 && name !== undefined ? name : file.name));
  set({ uploads: [...snapshot.uploads, { id, projectId, folder, where, names, sent: 0, total: bytes, cancel: () => controller.abort() }] });
  const update = (sent: number, total: number | null): void => {
    set({ uploads: snapshot.uploads.map((task) => (task.id === id ? { ...task, sent, total: total ?? task.total } : task)) });
  };
  try {
    const added = await uploadFiles(projectId, files, folder, (progress) => update(progress.sent, progress.total), name, controller.signal);
    if (!sender.here()) {
      return added;
    }
    const unreadable = added.flatMap((file, index) => {
      const kind = unreadableImage(names[index] ?? file.name, file);
      return kind === null ? [] : [{ name: file.name, kind }];
    });
    const done = added.length === 1 ? i18next.t("files.upload.doneOne", { name: added[0]?.name ?? "", where }) : i18next.t("files.upload.doneMany", { count: added.length, where });
    const first = unreadable[0];
    // A single file can be opened from the toast, so the person sees where it went and can move it from there.
    const only = added.length === 1 ? added[0] : undefined;
    const open = only === undefined ? null : fileOpening(projectId, only.id);
    const action = open === null ? {} : { action: { label: i18next.t("files.upload.show"), run: open } };
    toastStore.show(
      first === undefined
        ? { kind: "success", message: done, ...action }
        : { kind: "info", message: `${done} ${unreadable.length === 1 ? i18next.t("files.upload.unreadable", first) : i18next.t("files.upload.unreadableMany", { count: unreadable.length })}`, ...action },
    );
    return added;
  } catch (reason) {
    if (sender.followed()) {
      throw reason;
    }
    if (controller.signal.aborted) {
      toastStore.show({ kind: "info", message: i18next.t("files.upload.canceled", { where }) });
    } else {
      const refused = files.length === 1 ? (names[0] ?? null) : refusedFileName(reason);
      toastStore.show({ kind: "error", message: refusalSentence(refused, reason) });
    }
    throw reason;
  } finally {
    set({ uploads: snapshot.uploads.filter((task) => task.id !== id) });
    invalidate(filesKey(projectId));
  }
}

/**
 * Asks the person to pick a file in the shell's picker.
 *
 * @remarks
 * A module has one pick waiting at a time: a second request while its first waits answers `null` at once, so a module
 * that asks in a loop cannot pile dialogs onto the person. A request answers `null` when its signal aborts.
 *
 * @param projectId - the project
 * @param options - what the picker offers
 * @param module - the module that asks
 * @param signal - withdraws the request
 * @returns the picked file, or `null` when the person canceled or the request was refused or withdrawn
 */
export function requestPick(projectId: string, options: PickAssetOptions, module: string, signal?: AbortSignal): Promise<AssetRef | null> {
  if (signal?.aborted === true || snapshot.picks.some((pick) => pick.module === module)) {
    return Promise.resolve(null);
  }
  return new Promise((resolve) => {
    counter += 1;
    const id = counter;
    let open = true;
    const request: PickRequest = {
      id,
      projectId,
      options,
      module,
      resolve: (picked) => {
        if (!open) {
          return;
        }
        open = false;
        set({ picks: snapshot.picks.filter((pick) => pick.id !== id) });
        resolve(picked);
      },
    };
    signal?.addEventListener("abort", () => request.resolve(null), { once: true });
    set({ picks: [...snapshot.picks, request] });
  });
}

/**
 * Shows the warning that a replacement or a restore changed the size of an image documents use, and waits for the
 * answer.
 *
 * @param projectId - the project
 * @param file - the file as the change left it
 * @param change - how its size changed
 * @param previous - the revision the file showed before
 * @param writer - who made the change; nobody else is asked
 * @param restoredFrom - the revision a restore made current again, or `null` for a replacement
 * @returns `true` when the person takes the change back; `false` at once when they are not at the browser any more
 */
export function requestSizeWarning(projectId: string, file: ProjectFile, change: SizeChange, previous: number, writer: Writer, restoredFrom: number | null = null): Promise<boolean> {
  if (!writer.here()) {
    return Promise.resolve(false);
  }
  return new Promise((resolve) => {
    counter += 1;
    const id = counter;
    let open = true;
    const warning: SizeWarning = {
      id,
      projectId,
      file,
      change,
      previous,
      restoredFrom,
      resolve: (undo) => {
        if (!open) {
          return;
        }
        open = false;
        set({ warnings: snapshot.warnings.filter((entry) => entry.id !== id) });
        resolve(undo);
      },
    };
    set({ warnings: [...snapshot.warnings, warning] });
  });
}

/**
 * Answers every waiting pick and warning as canceled, as when the person signs out, and shows no upload any more.
 */
export function cancelFileTasks(): void {
  for (const pick of snapshot.picks) {
    pick.resolve(null);
  }
  for (const warning of snapshot.warnings) {
    warning.resolve(false);
  }
  set({ uploads: [] });
}

// A question belongs to the person who caused it: whoever signs in next never gets it.
whenResourcesClear(cancelFileTasks);
