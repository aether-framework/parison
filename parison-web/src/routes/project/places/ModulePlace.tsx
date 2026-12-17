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
 * The places modules add to a project through `shell/places@1`: the list the explorer and the settings show, and the
 * page that renders one of them.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, useSlot, type IconRef, type PlaceContribution, type ProjectRole, type ResolvedContribution } from "@parison/module-sdk";
import { moduleScopeClass, PlaceScope, type PlaceContextValue, type SlotRegistrySnapshot } from "@parison/module-sdk/host";
import { cn, Loading, PortalContainerProvider } from "@parison/ui";
import { Bug, CircleSlash, type LucideIcon, type LucideProps } from "lucide-react";
import { createElement, forwardRef, useCallback, useMemo, useState, useSyncExternalStore, type ReactElement, type Ref } from "react";
import { createPortal } from "react-dom";
import { useTranslation } from "react-i18next";
import { useParams } from "react-router";

import { getModules, keys } from "@/api/parison";
import { hasRole, type Project } from "@/api/types";
import { PaneNotFound } from "@/components/PaneNotFound";
import { useResource } from "@/data/resource";
import { moduleName as nameOfModule, rememberedModuleName } from "@/lib/moduleNames";
import { moduleIcon, namedIcon } from "@/lib/modules";
import { shellContributions } from "@/modules/bridge/host";
import { PaneState, StripButton } from "@/modules/bridge/parts";
import { usePermissionsOf } from "@/modules/bridge/permissions";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { moduleName, PlacePage, useProject } from "@/routes/project/places/parts";

/** The shell's places slot in the major this shell offers. */
export const PLACES_SLOT = "shell/places@1";

/**
 * One place a module adds to the project, as the shell lists it.
 */
export interface ModulePlaceEntry {
  /** The contribution's key, `<module>:<place>`, unique among places. */
  readonly key: string;
  /** The module that adds it. */
  readonly module: string;
  /** The place's id within the module. */
  readonly place: string;
  /** The place's name in the interface language. */
  readonly label: string;
  /** The line that says what the place is for, in the interface language; `null` when the module gives none. */
  readonly purpose: string | null;
  /** Where the place is listed. */
  readonly section: PlaceContribution["section"];
  /** The address of the place. */
  readonly to: string;
  /** The place's icon. */
  readonly icon: LucideIcon;
}

/**
 * The places modules add to a project, by section.
 */
export interface ModulePlaces {
  /** The places listed among the project's own places, after the shell's. */
  readonly project: readonly ModulePlaceEntry[];
  /** The pages listed with the project's settings, in module order. */
  readonly settings: readonly ModulePlaceEntry[];
}

/**
 * Returns the address of a module's place.
 *
 * @param projectId - the project
 * @param module - the module id
 * @param place - the place's id within the module
 * @returns the path, `/projects/:projectId/places/:module/:place`
 */
export function placePath(projectId: string, module: string, place: string): string {
  return `/projects/${encodeURIComponent(projectId)}/places/${encodeURIComponent(module)}/${encodeURIComponent(place)}`;
}

/**
 * Tells whether a person with a role sees a place.
 *
 * @param role - the person's role in the project
 * @param minimumRole - the place's lowest role, or `undefined` for every member
 * @returns `true` when the role reaches it
 */
export function seesPlace(role: ProjectRole, minimumRole: ProjectRole | undefined): boolean {
  return minimumRole === undefined || hasRole(role, minimumRole);
}

/**
 * Returns the places modules enabled in the project add, for the person's role, in the slot's order (by `order`, then
 * by module name).
 *
 * @remarks
 * A place below the person's role is left out; the server still checks every request the place makes. The list
 * follows the slot: a module turned on or off in the project, or one whose UI arrives later, changes it at once.
 *
 * @param project - the project, with the person's role
 * @returns the places by section
 */
export function useModulePlaces(project: Pick<Project, "id" | "role">): ModulePlaces {
  const { i18n } = useTranslation();
  const contributions = useSlot(PLACES_SLOT);
  const modules = useResource(keys.modules, getModules);
  return useMemo(() => {
    const visible = contributions.filter((contribution) => seesPlace(project.role, contribution.value.minimumRole));
    const entry = (contribution: ResolvedContribution<PlaceContribution>): ModulePlaceEntry => ({
      key: contribution.key,
      module: contribution.module.id,
      place: contribution.id,
      label: placeTitle(contribution, i18n.language),
      purpose: moduleText(contribution.module.id, contribution.value.purpose, i18n.language),
      section: contribution.value.section,
      to: placePath(project.id, contribution.module.id, contribution.id),
      icon: placeIcon(contribution, modules.data?.find((module) => module.id === contribution.module.id)),
    });
    return {
      project: visible.filter((contribution) => contribution.value.section !== "settings").map(entry),
      settings: visible.filter((contribution) => contribution.value.section === "settings").map(entry),
    };
  }, [contributions, project.id, project.role, i18n.language, modules.data]);
}

/**
 * Translates a place's title from the module's strings.
 *
 * @param contribution - the place
 * @param language - the interface language
 * @returns the title; the module's name when the module has no such string
 */
function placeTitle(contribution: ResolvedContribution<PlaceContribution>, language: string): string {
  return moduleText(contribution.module.id, contribution.value.title, language) ?? contribution.module.displayName;
}

/**
 * Translates a key of a module's strings, which the module registered when its UI loaded.
 *
 * @param module - the module id
 * @param key - the key, or `undefined`
 * @param language - the interface language
 * @returns the text, or `null` when there is no key or the module has no such string
 */
export function moduleText(module: string, key: string | undefined, language: string): string | null {
  if (typeof key !== "string" || key.length === 0) {
    return null;
  }
  const text = moduleRuntime().bridge.translate(module, key, undefined, language);
  return text === key ? null : text;
}

/** The icon components made from modules' icon functions, so each keeps its identity across renders. */
const drawnIcons = new WeakMap<() => ReactElement, LucideIcon>();

/**
 * Returns the icon of a place: the shell icon it names, the component it brings, or its module's icon.
 *
 * @param contribution - the place
 * @param module - its module as the server lists it, once known
 * @returns the icon
 */
function placeIcon(
  contribution: ResolvedContribution<PlaceContribution>,
  module: Parameters<typeof moduleIcon>[0],
): LucideIcon {
  const icon: IconRef | undefined = contribution.value.icon;
  if (typeof icon === "string") {
    return namedIcon(icon) ?? moduleIcon(module);
  }
  if (typeof icon === "function") {
    return drawnIcon(icon, contribution.module.id);
  }
  return moduleIcon(module);
}

/**
 * Wraps a module's icon function as an icon component, rendered in the module's CSS scope at the icon's size.
 *
 * @param draw - the module's function
 * @param module - the module id
 * @returns the component
 */
function drawnIcon(draw: () => ReactElement, module: string): LucideIcon {
  const known = drawnIcons.get(draw);
  if (known !== undefined) {
    return known;
  }
  const Icon = forwardRef<SVGSVGElement, Omit<LucideProps, "ref">>(function ModulePlaceIcon({ className }, ref) {
    return createElement(
      "span",
      // The span stands in for the svg a Lucide icon renders; callers only use the ref to measure or focus it.
      { ref: ref as unknown as Ref<HTMLSpanElement>, "aria-hidden": true, className: cn(moduleScopeClass(module), "inline-flex items-center justify-center [&>svg]:size-full", className) },
      draw(),
    );
  });
  drawnIcons.set(draw, Icon);
  return Icon;
}

/**
 * Follows the shell's contribution registry.
 *
 * @returns its snapshot
 */
function useRegistrySnapshot(): SlotRegistrySnapshot {
  const registry = shellContributions().slots;
  const subscribe = useCallback((listener: () => void) => registry.subscribe(listener), [registry]);
  return useSyncExternalStore(subscribe, registry.snapshot, registry.snapshot);
}

/**
 * The page of a place a module adds, at `/projects/:projectId/places/:module/:place`.
 *
 * @remarks
 * The shell draws the header from the contribution (its icon, title and purpose) and mounts the module's component
 * below it, inside the module's CSS scope, a portal container for its overlays, the place's context and the
 * contribution's error boundary. A component that throws is replaced by a message with a retry, and the failure is
 * reported against the module; after repeated failures the place is off until the page reloads. While the modules of
 * the project are still loading the page waits; a place no enabled module adds is not found, and one above the
 * person's role is not shown.
 *
 * @returns the place
 */
export function ModulePlaceScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const { module = "", place = "" } = useParams();
  const contributions = useSlot(PLACES_SLOT);
  const snapshot = useRegistrySnapshot();
  const modules = useResource(keys.modules, getModules);
  const permissions = usePermissionsOf(project.id);
  const [attempt, setAttempt] = useState(0);
  const [overlays, setOverlays] = useState<HTMLElement | null>(null);
  const contribution = contributions.find((candidate) => candidate.module.id === module && candidate.id === place);
  const context = useMemo<PlaceContextValue>(
    () => ({ project: { id: project.id, name: project.name }, permissions }),
    [project.id, project.name, permissions],
  );
  const back = `/projects/${project.id}`;

  if (contribution === undefined) {
    if (snapshot.switchedOff.includes(`${module}:${place} ${PLACES_SLOT}`)) {
      return (
        <PaneState
          icon={CircleSlash}
          title={t("place.off", { name: nameOfModule(modules.data, module, i18n.language) })}
          actions={
            <StripButton primary onClick={() => window.location.reload()}>
              {t("place.reload")}
            </StripButton>
          }
        >
          <p>{t("place.offText")}</p>
        </PaneState>
      );
    }
    if (!snapshot.settled || snapshot.projectId !== project.id) {
      return (
        <div className="flex flex-1 items-center justify-center p-6">
          <Loading />
        </div>
      );
    }
    return <PaneNotFound message={t("place.notFound")} to={back} linkLabel={t("place.toProject")} />;
  }
  if (!seesPlace(project.role, contribution.value.minimumRole)) {
    return <PaneNotFound message={t("place.notForRole")} to={back} linkLabel={t("place.toProject")} />;
  }

  const info = modules.data?.find((candidate) => candidate.id === module);
  const name = info === undefined ? (rememberedModuleName(module, i18n.language) ?? contribution.module.displayName) : moduleName(info, i18n.language);
  const scope = moduleScopeClass(module);
  const purpose = moduleText(module, contribution.value.purpose, i18n.language) ?? t("place.purpose", { name });
  const failed = (
    <PaneState
      icon={Bug}
      title={t("place.failed", { name })}
      actions={
        <StripButton primary onClick={() => setAttempt((count) => count + 1)}>
          {t("place.retry")}
        </StripButton>
      }
    >
      <p>{t("place.failedText")}</p>
    </PaneState>
  );
  return (
    <PlacePage icon={placeIcon(contribution, info)} title={placeTitle(contribution, i18n.language)} purpose={purpose}>
      <div className={cn(scope, "flex min-h-0 flex-col")} data-parison-place={contribution.key}>
        <PlaceScope value={context}>
          <PortalContainerProvider container={overlays}>
            <ContributionOutlet
              key={attempt}
              contribution={contribution}
              load={contribution.value.load}
              props={{}}
              fallback={failed}
              loading={<Loading />}
            />
          </PortalContainerProvider>
        </PlaceScope>
        {createPortal(<div ref={setOverlays} className={scope} data-parison-overlays={module} />, document.body)}
      </div>
    </PlacePage>
  );
}
