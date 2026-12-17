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
 * The dialogs the shell shows for files on anyone's behalf: the picker a module asked for and the warning after a
 * replacement changed the size of an image that documents use.
 *
 * @packageDocumentation
 */

import { useEffect, useSyncExternalStore, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useMatch, useNavigate } from "react-router";

import { getModules, keys } from "@/api/parison";
import { useResource } from "@/data/resource";

import { SizeChangeDialog } from "@/editor/explorer/FileUses";
import { AssetPicker } from "@/files/AssetPicker";
import { cancelFileTasks, fileTasks, subscribeFileTasks } from "@/files/fileTasks";
import { moduleName } from "@/lib/moduleNames";

/**
 * Shows the first pick and the first size warning waiting, one at a time, in the order they were asked.
 *
 * @remarks
 * Render it once inside the router, beside the confirm dialog. A pick waits while a size warning is open, so two
 * dialogs never stand over each other. A pick shows only in the project it was asked for, and is withdrawn when the
 * person leaves that project. When the host unmounts, as when the person signs out, everything waiting is
 * answered as canceled.
 *
 * @returns the dialogs, or nothing
 */
export function FileTasksHost(): ReactElement | null {
  const tasks = useSyncExternalStore(subscribeFileTasks, fileTasks, fileTasks);
  const navigate = useNavigate();
  const { i18n } = useTranslation();
  const modules = useResource(keys.modules, getModules);
  const project = useMatch("/projects/:projectId/*")?.params.projectId ?? null;
  useEffect(() => () => cancelFileTasks(), []);
  // A pick asked for in a project the person has left is withdrawn: it would list the other project's files.
  useEffect(() => {
    for (const pick of tasks.picks) {
      if (pick.projectId !== project) {
        pick.resolve(null);
      }
    }
  }, [tasks.picks, project]);
  const warning = tasks.warnings[0];
  if (warning !== undefined) {
    return (
      <SizeChangeDialog
        key={warning.id}
        projectId={warning.projectId}
        file={warning.file}
        change={warning.change}
        previous={warning.previous}
        restoredFrom={warning.restoredFrom}
        onUndo={() => warning.resolve(true)}
        onOpen={(documentId) => {
          warning.resolve(false);
          void navigate(`/projects/${warning.projectId}/documents/${documentId}`);
        }}
        onClose={() => warning.resolve(false)}
      />
    );
  }
  const pick = tasks.picks[0];
  return pick === undefined || pick.projectId !== project ? null : (
    <AssetPicker key={pick.id} projectId={pick.projectId} options={pick.options} moduleName={moduleName(modules.data, pick.module, i18n.language)} onDone={pick.resolve} />
  );
}
