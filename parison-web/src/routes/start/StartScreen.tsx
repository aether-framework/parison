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
 * Where the editor opens after login: straight into the user's work.
 *
 * @packageDocumentation
 */

import { Loading, PaneError } from "@parison/ui";
import type { ReactElement } from "react";
import { Navigate } from "react-router";

import { getProjects, getRecentDocuments, keys } from "@/api/parison";
import { invalidate, useResource } from "@/data/resource";

/**
 * Opens the project the user worked in last, so the editor starts where the work stopped.
 *
 * @remarks
 * The project of the most recently opened or changed document wins; without one, the most recently changed project.
 * A user without any project goes to the welcome page, which says who can add them or, for the server's first
 * administrator, sets up the first project. There is no overview in between: the projects are in the explorer, and
 * the work is in the project.
 *
 * @returns a redirect to the project or to the welcome page
 */
export function StartScreen(): ReactElement {
  const projects = useResource(keys.projects, getProjects);
  const recent = useResource(keys.recentDocuments, getRecentDocuments);

  if (projects.status === "error") {
    return <PaneError error={projects.error} onRetry={() => invalidate(keys.projects)} />;
  }
  if (projects.status === "loading" || recent.status === "loading") {
    return <Loading pane />;
  }
  const visible = new Set(projects.data.map((project) => project.id));
  const last =
    recent.data?.find((item) => visible.has(item.project.id))?.project.id
    ?? [...projects.data].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))[0]?.id;
  if (last !== undefined) {
    return <Navigate to={`/projects/${last}`} replace />;
  }

  return <Navigate to="/welcome" replace />;
}
