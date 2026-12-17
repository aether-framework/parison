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
 * The uploads under way in a project, as the explorer and the picker show them.
 *
 * @packageDocumentation
 */

import { cn } from "@parison/ui";
import { Upload } from "lucide-react";
import { useSyncExternalStore, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { fileTasks, subscribeFileTasks, type UploadTask } from "@/files/fileTasks";

/**
 * Returns how far an upload has come, in whole percent.
 *
 * @param task - the upload
 * @returns the percent, from 0 to 100; 0 while the size is unknown
 */
export function uploadPercent(task: Pick<UploadTask, "sent" | "total">): number {
  if (task.total === null || task.total <= 0) {
    return 0;
  }
  return Math.min(100, Math.floor((task.sent / task.total) * 100));
}

/**
 * Shows each upload under way in a project with its files and a bar of its progress; nothing while none is.
 *
 * @remarks
 * Each row names the files and where they go, and offers to cancel while bytes are still being sent. The bar is a
 * `progressbar` with its value, so assistive technology can ask how far it is; the start and the end of
 * an upload are said by the toast that follows. When every byte is sent, the server still checks and stores the
 * files, which the row says instead of "100 %".
 *
 * @param props - the project, and classes for the place it sits in
 * @returns the list, or nothing
 */
export function UploadStatus({ projectId, className }: { readonly projectId: string; readonly className?: string }): ReactElement | null {
  const { t, i18n } = useTranslation();
  const tasks = useSyncExternalStore(subscribeFileTasks, fileTasks, fileTasks).uploads.filter((task) => task.projectId === projectId);
  if (tasks.length === 0) {
    return null;
  }
  return (
    <ul aria-label={t("files.upload.listLabel")} className={cn("flex flex-col gap-2", className)}>
      {tasks.map((task) => {
        const percent = uploadPercent(task);
        const checking = task.total !== null && task.sent >= task.total;
        const what = task.names.length === 1 ? (task.names[0] ?? "") : t("files.upload.files", { count: task.names.length });
        const label = checking ? t("files.upload.checking", { what, where: task.where }) : t("files.upload.sending", { what, where: task.where });
        return (
          <li key={task.id} className="flex flex-col gap-1">
            <p className="flex items-center gap-1.5 text-caption text-text-secondary">
              <Upload aria-hidden className="size-3.5 shrink-0" />
              <span className="min-w-0 flex-1 truncate" title={task.names.join("\n")}>
                {label}
              </span>
              {checking ? null : <span className="figures shrink-0">{new Intl.NumberFormat(i18n.language, { style: "percent" }).format(percent / 100)}</span>}
              {checking ? null : (
                <button
                  type="button"
                  onClick={task.cancel}
                  className="shrink-0 rounded-[6px] px-1.5 font-medium text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  aria-label={t("files.upload.cancelNamed", { what })}
                >
                  {t("files.upload.cancel")}
                </button>
              )}
            </p>
            <div
              role="progressbar"
              aria-label={label}
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={checking ? undefined : percent}
              className="h-1 overflow-hidden rounded-full bg-muted"
            >
              <div
                className={cn("h-full rounded-full bg-foreground/55 motion-safe:transition-[width] motion-safe:duration-200", checking && "motion-safe:animate-pulse")}
                style={{ width: `${String(checking ? 100 : percent)}%` }}
              />
            </div>
          </li>
        );
      })}
    </ul>
  );
}
