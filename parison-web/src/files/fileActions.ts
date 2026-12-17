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
 * What the shell does to one file on the person's behalf, beyond the tab that started it: making a revision current
 * again and replacing the content, each with the size warning and a way back.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import i18next from "i18next";

import { requestWriter, type Writer } from "@/api/client";
import { filesKey, replaceFile, restoreFileRevision, type ProjectFile } from "@/api/files";
import { invalidate } from "@/data/resource";
import { refusalSentence, requestSizeWarning, unreadableImage } from "@/files/fileTasks";

/**
 * Makes an earlier revision current again, warning first when documents use the image at another size.
 *
 * @remarks
 * Runs on after the tab that started it is gone, which a new revision causes at once, so it tells the person
 * everything in toasts: the restore once the person kept it, the way back, and every failure.
 *
 * @param projectId - the project
 * @param file - the file as the tab showed it
 * @param number - the revision to restore
 */
export async function restoreRevision(projectId: string, file: ProjectFile, number: number): Promise<void> {
  const writer = requestWriter();
  let restored: ProjectFile;
  try {
    restored = await restoreFileRevision(projectId, file.id, number, file.version);
  } catch (reason) {
    invalidate(filesKey(projectId));
    if (!writer.followed()) {
      toastStore.show({ kind: "error", message: refusalSentence(file.name, reason) });
    }
    return;
  }
  invalidate(filesKey(projectId));
  const change = restored.sizeChange ?? null;
  if (change !== null && (await requestSizeWarning(projectId, restored, change, file.revision, writer, number))) {
    await takeBack(writer, projectId, restored, file.revision, i18next.t("files.view.backAgain", { number: file.revision, name: file.name }));
    return;
  }
  if (!writer.here()) {
    return;
  }
  toastStore.show({ kind: "success", message: i18next.t("files.view.restored", { number, name: restored.name }) });
}

/**
 * Replaces a file's content, warning when documents use the image at another size, and saying when an image file
 * does not read as one.
 *
 * @param projectId - the project
 * @param file - the file as the tab showed it
 * @param picked - the new content
 */
export async function replaceContent(projectId: string, file: ProjectFile, picked: File): Promise<void> {
  const writer = requestWriter();
  let replaced: ProjectFile;
  try {
    replaced = await replaceFile(projectId, file.id, picked, file.version);
  } catch (reason) {
    if (!writer.followed()) {
      toastStore.show({ kind: "error", message: refusalSentence(file.name, reason) });
    }
    return;
  }
  invalidate(filesKey(projectId));
  const change = replaced.sizeChange ?? null;
  if (change !== null && (await requestSizeWarning(projectId, replaced, change, file.revision, writer))) {
    await takeBack(writer, projectId, replaced, file.revision, i18next.t("folders.file.undone", { name: replaced.name }));
    return;
  }
  if (!writer.here()) {
    return;
  }
  const unreadable = unreadableImage(picked.name, replaced);
  // The earlier content stays a revision; the toast offers it back, so a stray drop costs one click.
  toastStore.show({
    kind: "info",
    message: unreadable === null ? i18next.t("folders.file.replaced", { name: replaced.name }) : i18next.t("files.upload.unreadable", { name: picked.name, kind: unreadable }),
    action: {
      label: i18next.t("folders.undo"),
      run: () => void takeBack(writer, projectId, replaced, file.revision, i18next.t("folders.file.undone", { name: replaced.name })),
    },
  });
}

/**
 * Makes a revision current again to take a change back, and says how that went. Only the person who made the
 * change takes it back: nothing happens while somebody else is at the browser.
 *
 * @param writer - who made the change
 * @param projectId - the project
 * @param changed - the file as the change left it
 * @param previous - the revision to go back to
 * @param done - what the toast says when it worked
 */
async function takeBack(writer: Writer, projectId: string, changed: ProjectFile, previous: number, done: string): Promise<void> {
  if (!writer.here()) {
    return;
  }
  try {
    await restoreFileRevision(projectId, changed.id, previous, changed.version);
    if (writer.here()) {
      toastStore.show({ kind: "success", message: done });
    }
  } catch (reason) {
    if (!writer.followed()) {
      toastStore.show({ kind: "error", message: i18next.t("files.view.backFailed", { name: changed.name, why: refusalSentence(null, reason) }) });
    }
  } finally {
    invalidate(filesKey(projectId));
  }
}
