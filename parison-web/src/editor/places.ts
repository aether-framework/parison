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
 * The places of a project as the frame names them: in a tab, in the path bar and in the explorer.
 *
 * @packageDocumentation
 */

import { CircleAlert, Download, File as FileIcon, Image, Inbox, Languages, Puzzle, SlidersHorizontal, UserRound, Users, type LucideIcon } from "lucide-react";
import { useCallback } from "react";
import { useTranslation } from "react-i18next";

import { filesKey, getFiles, isImage, type ProjectFile } from "@/api/files";
import type { Project } from "@/api/types";
import { useResource } from "@/data/resource";
import { fileIdOf, isFileRest } from "@/files/filePlaces";
import { isPlaceKey, PLACE_PREFIX } from "@/editor/tabs/tabRow";
import { useModulePlaces } from "@/routes/project/places/ModulePlace";

export { bringToFront, isPlaceKey, PLACE_PREFIX, type TabRow } from "@/editor/tabs/tabRow";

/** The places of the shell itself, by the last segment of their path. */
const SHELL_PLACES = ["modules", "members", "languages", "export", "settings", "how-i-work", "suggestions", "problems"] as const;

/** The path of a place a module adds, after the project's path. */
const MODULE_PLACE = /^places\/[^/]+\/[^/]+$/;

/**
 * Returns the tab key of the place a path shows, if it shows one of the project's places.
 *
 * @example
 * ```ts
 * placeKeyOf("p", "/projects/p/members"); // "place:members"
 * placeKeyOf("p", "/projects/p/places/acme.tilemap/palettes"); // "place:places/acme.tilemap/palettes"
 * placeKeyOf("p", "/projects/p/files/f1"); // "place:files/f1"
 * placeKeyOf("p", "/projects/p/documents/d"); // null
 * ```
 *
 * @param projectId - the project
 * @param pathname - the path
 * @returns the key, or `null`
 */
export function placeKeyOf(projectId: string, pathname: string): string | null {
  const base = `/projects/${projectId}/`;
  if (!pathname.startsWith(base)) {
    return null;
  }
  const rest = pathname.slice(base.length).replace(/\/$/, "");
  return (SHELL_PLACES as readonly string[]).includes(rest) || MODULE_PLACE.test(rest) || isFileRest(rest) ? PLACE_PREFIX + rest : null;
}

/**
 * Returns the path a tab key leads to.
 *
 * @param projectId - the project
 * @param key - a document id or a place key
 * @returns the path
 */
export function tabPath(projectId: string, key: string): string {
  return isPlaceKey(key) ? `/projects/${projectId}/${key.slice(PLACE_PREFIX.length)}` : `/projects/${projectId}/documents/${key}`;
}

/**
 * A place as the frame shows it.
 */
export interface PlaceInfo {
  /** The tab key. */
  readonly key: string;
  /** The place's name in the interface language. */
  readonly label: string;
  /** The place's icon. */
  readonly icon: LucideIcon;
  /** The path it is at. */
  readonly to: string;
}

/** The icon of each place of the shell. */
const SHELL_ICONS: Readonly<Record<(typeof SHELL_PLACES)[number], LucideIcon>> = {
  modules: Puzzle,
  members: Users,
  languages: Languages,
  export: Download,
  settings: SlidersHorizontal,
  "how-i-work": UserRound,
  suggestions: Inbox,
  problems: CircleAlert,
};

/**
 * Returns a lookup from tab key to the place it names in a project: the shell's places, those the project's
 * modules add for the person's role, and the files the person opened.
 *
 * @param project - the project, with the person's role
 * @returns the lookup; `null` for a key that names no place the person can see
 */
export function usePlaceInfo(project: Pick<Project, "id" | "role">): (key: string) => PlaceInfo | null {
  const { t } = useTranslation();
  const contributed = useModulePlaces(project);
  const files = useResource<ProjectFile[]>(filesKey(project.id), () => getFiles(project.id));
  return useCallback(
    (key: string): PlaceInfo | null => {
      if (!isPlaceKey(key)) {
        return null;
      }
      const rest = key.slice(PLACE_PREFIX.length);
      const to = `/projects/${project.id}/${rest}`;
      const fileId = fileIdOf(rest);
      if (fileId !== null) {
        // A file that is gone or hidden names no place; while the list loads, the tab waits with a placeholder.
        const file = files.data?.find((candidate) => candidate.id === fileId);
        if (file === undefined) {
          return files.data === undefined ? { key, label: "…", icon: FileIcon, to } : null;
        }
        return { key, label: file.name, icon: isImage(file) ? Image : FileIcon, to };
      }
      const shell = SHELL_PLACES.find((place) => place === rest);
      if (shell !== undefined) {
        const label = shell === "how-i-work" ? t("howIWork.title") : shell === "suggestions" ? t("suggestions.title") : shell === "problems" ? t("attention.title") : t(`project.${shell}`);
        return { key, label, icon: SHELL_ICONS[shell], to };
      }
      const place = [...contributed.project, ...contributed.settings].find((candidate) => candidate.to === to);
      return place === undefined ? null : { key, label: place.label, icon: place.icon, to };
    },
    [contributed, files.data, project.id, t],
  );
}
