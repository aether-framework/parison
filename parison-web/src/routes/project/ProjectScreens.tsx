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
 * The places of one project, shown in the editor pane: its modules, members, languages, export and settings.
 *
 * @remarks
 * Each place lives in its own file under `places/`; this file holds the frame they share and names them for the
 * router.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";
import { Outlet } from "react-router";

import { useProject } from "@/routes/project/places/parts";

export { ExportScreen } from "@/routes/project/places/Export";
export { MembersScreen } from "@/routes/project/places/Members";
export { LanguagesScreen } from "@/routes/project/places/Languages";
export { ModulesScreen } from "@/routes/project/places/Modules";
export { SettingsScreen } from "@/routes/project/places/Settings";

/**
 * The frame of a project's places inside the editor pane; each place brings its own header.
 *
 * @returns the frame with the current place
 */
export function ProjectSettings(): ReactElement {
  const project = useProject();
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <Outlet context={project} />
    </div>
  );
}
