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
 * Files dropped from the system onto the editor's pane, and a guard that keeps any other drop from leaving Parison.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Ban, Replace, Upload } from "lucide-react";
import { useEffect, useRef, useState, type DragEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import type { ProjectFile } from "@/api/files";
import { replaceContent } from "@/files/fileActions";
import { droppedFiles, startUpload } from "@/files/fileTasks";

/** What a drop on the pane does. */
export type PaneDropTarget =
  | {
      /** The pane shows a file: one dropped file replaces it. */
      readonly kind: "replace";
      /** The file. */
      readonly file: ProjectFile;
    }
  | {
      /** The pane shows a document or a place: dropped files go into a folder. */
      readonly kind: "upload";
      /** The folder, `null` for the top. */
      readonly folder: string | null;
      /** Its name, or the project's top, as people read it. */
      readonly where: string;
    }
  | {
      /** The pane takes no files here: the person may not add or change files, or the pane shows no folder. */
      readonly kind: "refused";
      /** Why, and where files go instead, in one sentence. */
      readonly reason: string;
    }
  | {
      /** The pane does not know yet what it shows; it leaves drags alone. */
      readonly kind: "none";
    };

/**
 * Tells whether a drag carries files from the system.
 *
 * @param event - the drag event
 * @returns `true` when it does
 */
function carriesFiles(event: { readonly dataTransfer: DataTransfer | null }): boolean {
  return event.dataTransfer?.types.includes("Files") === true;
}

/**
 * Keeps files dropped anywhere on the page from making the browser open them, which would leave Parison and whatever
 * was not saved.
 *
 * @remarks
 * Places that take files handle the drop themselves first; this only stops what nothing took.
 */
export function useWindowDropGuard(): void {
  useEffect(() => {
    const stop = (event: globalThis.DragEvent): void => {
      // A place that took the drag decided already, and its drop effect stands; only a drag nothing took is refused.
      if (!carriesFiles(event) || event.defaultPrevented) {
        return;
      }
      event.preventDefault();
      if (event.dataTransfer !== null && event.type === "dragover") {
        event.dataTransfer.dropEffect = "none";
      }
    };
    window.addEventListener("dragover", stop);
    window.addEventListener("drop", stop);
    return () => {
      window.removeEventListener("dragover", stop);
      window.removeEventListener("drop", stop);
    };
  }, []);
}

/** The properties of {@link PaneDrop}. */
export interface PaneDropProps {
  /** The project. */
  readonly projectId: string;
  /** What a drop does here. */
  readonly target: PaneDropTarget;
  /** The pane's content. */
  readonly children?: ReactNode;
  /** Classes for the wrapper. */
  readonly className?: string;
}

/**
 * Gives the editor's pane a meaning for files dragged in from the system: on a file's tab one file replaces it, through
 * the size warning; anywhere else the files go into the folder of what the pane shows.
 *
 * @remarks
 * While files rest over the pane, a sheet over it says what a drop does there, or why it does nothing. The sentence
 * is also said to assistive technology. A drop has one target: a place inside the pane that takes it (it prevents the
 * default) keeps it, an overlay a view portalled out of the pane is not the pane's, and the pane stops the drop it
 * handled from going further.
 *
 * @param props - the project, the target and the content
 * @returns the pane
 */
export function PaneDrop({ projectId, target, children, className }: PaneDropProps): ReactElement {
  const { t } = useTranslation();
  const [over, setOver] = useState(false);
  const depth = useRef(0);
  const sentence =
    target.kind === "replace"
      ? t("files.drop.replace", { name: target.file.name })
      : target.kind === "upload"
        ? t("files.drop.upload", { where: target.where })
        : target.kind === "refused"
          ? target.reason
          : "";

  /**
   * Tells whether the pane is the place for this drag: one that carries files, that no place inside the pane took
   * already, and that happens in the pane itself, not in an overlay a view portalled out of it.
   *
   * @param event - the drag event
   * @returns `true` when the pane handles it
   */
  const ours = (event: DragEvent<HTMLDivElement>): boolean =>
    target.kind !== "none" && carriesFiles(event) && !event.defaultPrevented && event.currentTarget.contains(event.target as Node);
  const onDragEnter = (event: DragEvent<HTMLDivElement>): void => {
    if (ours(event)) {
      depth.current += 1;
      setOver(true);
    }
  };
  const onDragLeave = (event: DragEvent<HTMLDivElement>): void => {
    if (carriesFiles(event)) {
      depth.current = Math.max(0, depth.current - 1);
      if (depth.current === 0) {
        setOver(false);
      }
    }
  };
  const onDragOver = (event: DragEvent<HTMLDivElement>): void => {
    if (!ours(event)) {
      return;
    }
    event.preventDefault();
    event.dataTransfer.dropEffect = target.kind === "refused" ? "none" : "copy";
  };
  const onDrop = (event: DragEvent<HTMLDivElement>): void => {
    if (!ours(event)) {
      return;
    }
    event.preventDefault();
    // One drop has one target: nothing around the pane acts on it again.
    event.stopPropagation();
    depth.current = 0;
    setOver(false);
    if (target.kind === "refused" || target.kind === "none") {
      return;
    }
    const { files, folders } = droppedFiles(event.dataTransfer);
    if (folders > 0) {
      toastStore.show({ kind: "info", message: t("files.upload.foldersSkipped", { count: folders }) });
    }
    if (files.length === 0) {
      return;
    }
    if (target.kind === "replace") {
      const [first] = files;
      if (files.length > 1 || first === undefined) {
        toastStore.show({ kind: "info", message: t("files.drop.replaceOne", { name: target.file.name }) });
        return;
      }
      void replaceContent(projectId, target.file, first);
      return;
    }
    startUpload(projectId, files, target.folder, target.where).then(
      () => undefined,
      () => undefined,
    );
  };

  const Icon = target.kind === "replace" ? Replace : target.kind === "upload" ? Upload : Ban;
  return (
    <div className={cn("relative", className)} onDragEnter={onDragEnter} onDragLeave={onDragLeave} onDragOver={onDragOver} onDrop={onDrop} data-pane-drop="">
      {children}
      {over ? (
        <div
          aria-hidden
          className={cn(
            "pointer-events-none absolute inset-2 z-30 flex items-center justify-center rounded-[14px] border-2 border-dashed bg-glass-solid/85 p-6",
            target.kind === "refused" ? "border-border" : "border-ring",
          )}
        >
          <p className="flex max-w-md items-center gap-2.5 text-heading text-pretty">
            <Icon aria-hidden className={cn("size-5 shrink-0", target.kind === "refused" ? "text-muted-foreground" : "text-accent-text")} />
            {sentence}
          </p>
        </div>
      ) : null}
      <p aria-live="polite" className="sr-only">
        {over ? sentence : ""}
      </p>
    </div>
  );
}
