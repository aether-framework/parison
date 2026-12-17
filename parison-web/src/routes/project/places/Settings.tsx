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
 * The settings place of a project: the settings pages its modules add, one group per module.
 *
 * @packageDocumentation
 */

import { ChevronRight, SlidersHorizontal } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getModules, keys } from "@/api/parison";
import { useResource } from "@/data/resource";
import { moduleLooks } from "@/lib/modules";
import { useModulePlaces, type ModulePlaceEntry } from "@/routes/project/places/ModulePlace";
import { OwnershipSection } from "@/routes/project/places/Ownership";
import { PathLimitsSection } from "@/routes/project/places/PathLimits";
import { Empty, ModuleTile, PlacePage, PlainList, Section, useProject } from "@/routes/project/places/parts";


/**
 * Groups settings pages by the module that adds them, keeping the order in which the modules first appear.
 *
 * @param entries - the settings pages, in the slot's order
 * @returns one group per module, each with its pages in the slot's order
 */
export function byModule(entries: readonly ModulePlaceEntry[]): { module: string; pages: ModulePlaceEntry[] }[] {
  const groups: { module: string; pages: ModulePlaceEntry[] }[] = [];
  for (const entry of entries) {
    const group = groups.find((candidate) => candidate.module === entry.module);
    if (group === undefined) {
      groups.push({ module: entry.module, pages: [entry] });
    } else {
      group.pages.push(entry);
    }
  }
  return groups;
}

/**
 * The project's settings: who owns it, the limits on its exported paths, and what the modules turned on in it let the
 * person set up, grouped by module.
 *
 * @remarks
 * Every module that adds settings pages for the person's role gets one group, headed by its tile and name in the
 * interface language; each page is a link with its name and the line that says what it is for. The page itself has
 * no action: a settings page is somewhere to go. Without any such page, it says so, and that modules bring their
 * settings with them.
 *
 * @returns the place
 */
export function SettingsScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const places = useModulePlaces(project);
  const modules = useResource(keys.modules, getModules);
  const look = moduleLooks(modules.data, i18n.language);
  const groups = byModule(places.settings);

  return (
    <PlacePage icon={SlidersHorizontal} title={t("project.settings")} purpose={t("settings.purpose", { project: project.name })}>
      <OwnershipSection project={project} />
      <PathLimitsSection project={project} />
      {groups.length === 0 ? <Empty title={t("settings.none")} hint={t("settings.noneHint")} /> : null}
      {groups.map((group) => {
        const moduleLook = look(group.module);
        return (
          <Section key={group.module} title={moduleLook.name} mark={<ModuleTile icon={moduleLook.icon} color={moduleLook.color} />}>
            <PlainList>
              {group.pages.map((page) => {
                const Icon = page.icon;
                return (
                  <li key={page.key}>
                    <Link
                      to={page.to}
                      className="group flex min-h-11 items-center gap-3 rounded-[8px] px-2 py-2 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                    >
                      <Icon aria-hidden className="size-4 shrink-0 text-text-secondary" />
                      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                        <span className="text-ui font-medium text-foreground">{page.label}</span>
                        {page.purpose === null ? null : <span className="text-ui text-pretty text-text-secondary">{page.purpose}</span>}
                      </span>
                      <ChevronRight aria-hidden className="size-4 shrink-0 text-muted-foreground rtl:rotate-180" />
                    </Link>
                  </li>
                );
              })}
            </PlainList>
          </Section>
        );
      })}
    </PlacePage>
  );
}
