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
 * The project's files as module views reach them through the SDK: the list the explorer reads, the batch and single
 * reads of image bytes, the uses, and the shell's picker, upload and replacement.
 *
 * @packageDocumentation
 */

import {
  AssetError,
  clearAssetBitmaps,
  type AssetInfo,
  type AssetList,
  type AssetReplacement,
  type AssetUsesAnswer,
  type HostAssets,
} from "@parison/module-sdk/host";
import { toastStore } from "@parison/ui/shell";
import i18next from "i18next";

import { ApiError, requestWriter } from "@/api/client";
import { fileContent, filesKey, getFiles, getFileUses, readFileBatch, replaceFile, restoreFileRevision, revisionPreview, type ProjectFile } from "@/api/files";
import { folderKeys, getFolders, type FolderTree } from "@/api/folders";
import { invalidate, peekResource, setResource, watchResource, whenResourcesClear } from "@/data/resource";
import { changeProblem, locationOf } from "@/editor/explorer/folderTree";
import { assetErrorReason, refusalSentence, requestPick, requestSizeWarning, startUpload } from "@/files/fileTasks";

/** The list while nothing is read. */
const LOADING: AssetList = Object.freeze({ status: "loading", assets: new Map<string, AssetInfo>() });

/** The list when it could not be read. */
const FAILED: AssetList = Object.freeze({ status: "failed", assets: new Map<string, AssetInfo>() });

/**
 * Turns a file of the REST answer into what a module sees.
 *
 * @param file - the file
 * @param tree - the folders the person sees, for its location
 * @returns the module's view of it
 */
export function assetInfoOf(file: ProjectFile, tree: FolderTree | undefined): AssetInfo {
  return Object.freeze({
    id: file.id,
    name: file.name,
    folder: file.folder,
    location: tree === undefined ? "" : locationOf(file.folder, tree.folders),
    revision: file.revision,
    revisions: file.revisions,
    size: file.size,
    mediaType: file.mediaType,
    image: file.width !== null,
    width: file.width,
    height: file.height,
    frames: file.frames,
    sound: file.durationMs !== null,
    durationMs: file.durationMs,
    updatedAt: file.updatedAt,
    canChange: file.canChange,
  });
}

/**
 * Says where a folder is, for a toast.
 *
 * @param projectId - the project
 * @param folder - the folder, or `null` for the top
 * @returns the folder's name, or the project's top
 */
function placeName(projectId: string, folder: string | null): string {
  const tree = peekResource<FolderTree>(folderKeys.tree(projectId)).data;
  const named = folder === null ? undefined : tree?.folders.find((candidate) => candidate.id === folder)?.name;
  return named ?? i18next.t("files.upload.top");
}

/**
 * Reads the bytes of a request, or fails with the request's error.
 *
 * @param path - the address
 * @param signal - aborts the read
 * @returns the bytes
 * @throws ApiError if the server refuses
 */
async function readBlob(path: string, signal?: AbortSignal): Promise<Blob> {
  const response = await fetch(path, { credentials: "same-origin", signal, headers: requestWriter().headers });
  if (!response.ok) {
    throw new ApiError(response.status, response.statusText, null);
  }
  return response.blob();
}

/**
 * Creates the shell's side of the project's files for module views.
 *
 * @remarks
 * The list is the explorer's own cached list of files, with the folder tree for locations, so a change anywhere in
 * the shell reaches every module view at once, and none reads the list a second time. Uploads and replacements show
 * the shell's progress, toasts and dialogs; a refusal is told to the person by the shell before the module's promise
 * rejects.
 *
 * @param allow - throws when the person the files are read and changed for is not at the browser; everything is allowed
 *   without it
 * @returns the files
 */
export function createShellAssets(allow: () => void = () => undefined): HostAssets {
  const lists = new Map<string, { files: ProjectFile[] | undefined; tree: FolderTree | undefined; list: AssetList }>();
  const listOf = (projectId: string): AssetList => {
    const files = peekResource<ProjectFile[]>(filesKey(projectId));
    const tree = peekResource<FolderTree>(folderKeys.tree(projectId));
    const known = lists.get(projectId);
    if (known !== undefined && known.files === files.data && known.tree === tree.data) {
      return known.list;
    }
    let list: AssetList;
    if (files.data !== undefined) {
      list = Object.freeze({ status: "ready", assets: new Map(files.data.map((file) => [file.id, assetInfoOf(file, tree.data)])) });
    } else {
      list = files.status === "error" ? FAILED : LOADING;
    }
    lists.set(projectId, { files: files.data, tree: tree.data, list });
    return list;
  };
  const fileOf = (projectId: string, id: string): ProjectFile | undefined => peekResource<ProjectFile[]>(filesKey(projectId)).data?.find((file) => file.id === id);
  const host: HostAssets = {
    list: listOf,
    subscribe: (projectId, listener) => {
      const stopFiles = watchResource(filesKey(projectId), () => getFiles(projectId), listener);
      const stopTree = watchResource(folderKeys.tree(projectId), () => getFolders(projectId), listener);
      return () => {
        stopFiles();
        stopTree();
      };
    },
    readBatch: async (projectId, items, preview, signal) => {
      allow();
      const batch = await readFileBatch(projectId, items, preview, signal);
      return { files: batch.files.map((file) => ({ id: file.id, revision: file.revision, blob: file.blob })), skipped: batch.skipped };
    },
    readContent: async (projectId, item, preview, signal) => {
      allow();
      return readBlob(preview === null ? fileContent(projectId, { id: item.id, revision: item.revision }) : revisionPreview(projectId, item.id, item.revision, preview), signal);
    },
    contentUrl: (projectId, item) => fileContent(projectId, { id: item.id, revision: item.revision }),
    refresh: (projectId) => invalidate(filesKey(projectId)),
    decode: (blob) => createImageBitmap(blob),
    uses: async (projectId, id, signal): Promise<AssetUsesAnswer | null> => {
      allow();
      try {
        const uses = await getFileUses(projectId, id, signal);
        return {
          inUse: uses.inUse,
          inTrash: uses.inTrash,
          documents: uses.documents.map((document) => ({ id: document.id, module: document.module, type: document.type, name: document.name, location: document.location })),
        };
      } catch (reason) {
        if (reason instanceof ApiError && reason.status === 404) {
          return null;
        }
        throw reason;
      }
    },
    pick: (projectId, options, module, signal) => requestPick(projectId, options, module, signal),
    upload: async (projectId, files, options) => {
      const folder = options.folder ?? null;
      try {
        allow();
        const added = await startUpload(projectId, files, folder, placeName(projectId, folder), files.length === 1 ? options.name : undefined);
        const tree = peekResource<FolderTree>(folderKeys.tree(projectId)).data;
        return added.map((file) => assetInfoOf(file, tree));
      } catch (reason) {
        throw new AssetError(assetErrorReason(changeProblem(reason), reason), files.length === 1 ? (options.name ?? files[0]?.name ?? null) : null);
      }
    },
    replace: async (projectId, id, file, options): Promise<AssetReplacement> => {
      const known = fileOf(projectId, id) ?? (await getFiles(projectId)).find((candidate) => candidate.id === id);
      if (known === undefined) {
        throw new AssetError("not-available", file.name);
      }
      const writer = requestWriter();
      let replaced: ProjectFile;
      try {
        allow();
        replaced = await replaceFile(projectId, id, file, known.version);
      } catch (reason) {
        if (!writer.followed()) {
          toastStore.show({ kind: "error", message: refusalSentence(known.name, reason) });
        }
        throw new AssetError(assetErrorReason(changeProblem(reason), reason), file.name);
      }
      const tree = peekResource<FolderTree>(folderKeys.tree(projectId)).data;
      updateCachedFile(projectId, replaced);
      const change = replaced.sizeChange ?? null;
      const sizeChange =
        change === null
          ? null
          : {
              width: change.width,
              height: change.height,
              newWidth: change.newWidth,
              newHeight: change.newHeight,
              documents: change.documents.map((document) => ({ id: document.id, module: document.module, type: document.type, name: document.name, location: document.location })),
            };
      if (change !== null && options.warnOnSizeChange !== false && (await requestSizeWarning(projectId, replaced, change, known.revision, writer))) {
        let restored: ProjectFile;
        try {
          // The person may have left while the question was open.
          allow();
          restored = await restoreFileRevision(projectId, id, known.revision, replaced.version);
        } catch (reason) {
          // The replacement stands; the person and the module learn that taking it back failed.
          invalidate(filesKey(projectId));
          if (!writer.followed()) {
            toastStore.show({ kind: "error", message: i18next.t("files.view.backFailed", { name: replaced.name, why: refusalSentence(null, reason) }) });
          }
          throw new AssetError(assetErrorReason(changeProblem(reason), reason), file.name);
        }
        updateCachedFile(projectId, restored);
        toastStore.show({ kind: "success", message: i18next.t("folders.file.undone", { name: restored.name }) });
        return { asset: assetInfoOf(restored, tree), sizeChange, undone: true };
      }
      if (change === null && writer.here()) {
        toastStore.show({ kind: "info", message: i18next.t("folders.file.replaced", { name: replaced.name }) });
      }
      return { asset: assetInfoOf(replaced, tree), sizeChange, undone: false };
    },
  };
  // The person's images go with the person: closed when the cache of the shell empties.
  whenResourcesClear(() => clearAssetBitmaps(host));
  return host;
}

/**
 * Puts a changed file into the cached list at once, and has the list read again behind it.
 *
 * @param projectId - the project
 * @param file - the file as the server answered
 */
function updateCachedFile(projectId: string, file: ProjectFile): void {
  const files = peekResource<ProjectFile[]>(filesKey(projectId)).data;
  if (files !== undefined) {
    // The size change belongs to the answer of the replacement, not to the file.
    setResource(filesKey(projectId), files.map((candidate) => (candidate.id === file.id ? { ...file, sizeChange: null } : candidate)));
  }
}
