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
 * The project switcher at the top of the explorer.
 *
 * @packageDocumentation
 */

import { cn, MENU_CONTENT, MENU_ITEM } from "@parison/ui";
import { Check, ChevronsUpDown, Plus } from "lucide-react";
import { DropdownMenu } from "radix-ui";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { useNavigate } from "react-router";

import { getProjects, keys } from "@/api/parison";
import type { Project } from "@/api/types";
import { NewProject } from "@/components/NewProject";
import { useResource } from "@/data/resource";

/**
 * A project's mark: its initial on a tinted tile.
 *
 * @param props - the project's name and the tile's size
 * @returns the tile
 */
export function ProjectTile({ name, large = false }: { name: string; large?: boolean }): ReactElement {
  return (
    <span
      aria-hidden
      className={cn(
        "inline-flex shrink-0 items-center justify-center bg-foreground/[0.08] font-semibold text-foreground",
        large ? "size-7 rounded-[8px] text-ui" : "size-6 rounded-[6px] text-caption",
      )}
    >
      {name.trim().charAt(0).toUpperCase()}
    </span>
  );
}

/**
 * Shows the open project and switches to another, like the project selector of an IDE; the button beside it adds a
 * project.
 *
 * @remarks
 * The menu lists every project with its description, the open one checked. Typing the first letters of a project's
 * name in the open menu moves to it, so a long list needs no search field. Choosing the open project keeps the
 * document that is open.
 *
 * @param props - the open project, if one is open
 * @returns the switcher
 */
export function ProjectSwitcher({ current }: { current: Project | undefined }): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const projects = useResource(keys.projects, getProjects);
  const collator = new Intl.Collator(undefined, { numeric: true, sensitivity: "base" });
  const sorted = [...(projects.data ?? [])].sort((a, b) => collator.compare(a.name, b.name));
  const description = current?.description ?? null;

  return (
    <div className="flex items-center gap-1">
      <DropdownMenu.Root>
        <DropdownMenu.Trigger
          className={
            "flex h-10 min-w-0 flex-1 items-center gap-2 rounded-[9px] px-1.5 text-left outline-none hover:bg-glass-hover "
            + "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover"
          }
          // The visible name comes first in the accessible name, so speech input can say what is on screen.
          aria-label={current === undefined ? t("editor.chooseProject") : t("editor.switchProjectCurrent", { project: current.name })}
          title={current === undefined ? undefined : description === null ? current.name : `${current.name}\n${description}`}
        >
          {current === undefined ? null : <ProjectTile name={current.name} large />}
          <span className="flex min-w-0 flex-1 flex-col leading-tight">
            <span className="truncate text-ui font-semibold">{current?.name ?? t("editor.chooseProject")}</span>
            {description === null ? null : <span className="truncate text-caption text-text-secondary">{description}</span>}
          </span>
          <ChevronsUpDown aria-hidden className="size-4 shrink-0 text-muted-foreground" />
        </DropdownMenu.Trigger>
        <DropdownMenu.Portal>
          <DropdownMenu.Content
            align="start"
            sideOffset={6}
            collisionPadding={8}
            className={cn(
              MENU_CONTENT,
              "max-h-[min(28rem,var(--radix-dropdown-menu-content-available-height))] w-[var(--radix-dropdown-menu-trigger-width)] min-w-64 overflow-y-auto",
            )}
          >
            <DropdownMenu.Label className="px-2.5 pt-1.5 pb-1 text-caption text-muted-foreground">{t("projects.title")}</DropdownMenu.Label>
            {projects.status === "loading" ? (
              <p role="status" className="px-2.5 py-1.5 text-caption text-muted-foreground">
                {t("common.loading")}
              </p>
            ) : null}
            {projects.status === "error" && projects.data === undefined ? (
              <p role="alert" className="px-2.5 py-1.5 text-caption text-state-problem-text">
                {t("common.unreachable")}
              </p>
            ) : null}
            {projects.status === "ready" && sorted.length === 0 ? <p className="px-2.5 py-1.5 text-caption text-muted-foreground">{t("editor.noProjects")}</p> : null}
            {/* A radio group: the open project is the checked one, which screen readers announce as such. */}
            <DropdownMenu.RadioGroup value={current?.id ?? ""} onValueChange={(id) => (id === current?.id ? undefined : void navigate(`/projects/${id}`))}>
              {sorted.map((project) => (
                <DropdownMenu.RadioItem
                  key={project.id}
                  value={project.id}
                  textValue={project.name}
                  className={cn(MENU_ITEM, "min-h-8 gap-2.5 py-1 data-[state=checked]:bg-glass-selected")}
                >
                  <ProjectTile name={project.name} />
                  <span className="flex min-w-0 flex-1 flex-col leading-tight">
                    <span className={cn("truncate", project.id === current?.id && "font-medium")}>{project.name}</span>
                    {project.description === null || project.description === "" ? null : (
                      <span className="truncate text-caption text-text-secondary">{project.description}</span>
                    )}
                  </span>
                  <DropdownMenu.ItemIndicator>
                    <Check aria-hidden className="size-4 shrink-0 text-accent-text" />
                  </DropdownMenu.ItemIndicator>
                </DropdownMenu.RadioItem>
              ))}
            </DropdownMenu.RadioGroup>
          </DropdownMenu.Content>
        </DropdownMenu.Portal>
      </DropdownMenu.Root>
      <NewProject>
        <button
          type="button"
          aria-label={t("projects.create")}
          title={t("projects.create")}
          className="inline-flex size-7 shrink-0 items-center justify-center rounded-[7px] text-muted-foreground outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
        >
          <Plus aria-hidden className="size-4" />
        </button>
      </NewProject>
    </div>
  );
}
