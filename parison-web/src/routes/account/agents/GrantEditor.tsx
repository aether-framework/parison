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
 * The editor of where an agent may work: the person's projects, and in each one per content area what the agent
 * may do.
 *
 * @packageDocumentation
 */

import { Loading, Select, type SelectOption } from "@parison/ui";
import { TriangleAlert } from "lucide-react";
import { useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { agentKeys, getGrantScopes, type AgentMode, type ConnectionGrant, type ModuleGrant, type ProjectGrant, type ScopeChoice } from "@/api/agents";
import type { ModuleInfo, Project } from "@/api/types";
import { useResource } from "@/data/resource";
import { moduleName } from "@/routes/project/places/parts";
import { TickRow } from "@/routes/account/agents/parts";
import {
  GRANT_LEVELS,
  levelOf,
  projectOf,
  readsOnly,
  withLevel,
  withModule,
  withProject,
  withProjectGrant,
  withScopeValue,
  type GrantLevel,
} from "@/routes/account/agents/grant";

/**
 * The properties of {@link GrantEditor}.
 */
export interface GrantEditorProps {
  /** The grant being edited. */
  readonly grant: ConnectionGrant;
  /** Called with the changed grant. */
  readonly onChange: (grant: ConnectionGrant) => void;
  /** The projects the person is in, which are the only ones the agent can reach. */
  readonly projects: readonly Project[];
  /** Every module of the server, for the names of content areas. */
  readonly modules: readonly ModuleInfo[];
  /** The agent's mode; in `SUGGEST_PER_AREA` each area also says whether its changes wait. */
  readonly mode: AgentMode;
}

/**
 * Edits where an agent may work.
 *
 * @remarks
 * Ticking a project lets the agent read every content area there, the least that makes it useful; the person then
 * raises or lowers each area. Deleting is a choice of its own and only offered where the agent may change. Scope
 * values appear where the server offers the project's scopes to the person.
 *
 * @param props - the grant, what changing it does, the person's projects, the modules and the mode
 * @returns the editor
 */
export function GrantEditor({ grant, onChange, projects, modules, mode }: GrantEditorProps): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  return (
    <div className="flex flex-col gap-3">
      <p className="text-caption text-pretty text-text-secondary">{t("agents.grant.neverMore")}</p>
      {projects.length === 0 ? <p className="text-ui text-text-secondary">{t("agents.grant.noProjects")}</p> : (
        <fieldset className="flex flex-col gap-3">
          <legend className="mb-1 text-ui font-medium">{t("agents.grant.projects")}</legend>
          <ul className="flex flex-col gap-3">
            {projects.map((project) => {
              const granted = projectOf(grant, project.id);
              return (
                <li key={project.id} className="flex flex-col gap-2">
                  <TickRow id={`${id}-${project.id}`} label={project.name} checked={granted !== undefined}
                    onChange={(on) => onChange(withProject(grant, project.id, project.modules, on))} />
                  {granted === undefined ? null : (
                    <ProjectGrantEditor project={project} granted={granted} modules={modules} mode={mode}
                      onChange={(next) => onChange(withProjectGrant(grant, project.id, () => next))} />
                  )}
                </li>
              );
            })}
          </ul>
        </fieldset>
      )}
      {readsOnly(grant) ? <p className="text-caption text-pretty text-foreground">{t("agents.grant.readsOnly")}</p> : null}
    </div>
  );
}

/**
 * What the agent may do in one project: each content area the project uses, and whether new writing tools work at
 * once.
 *
 * @param props - the project, its grant, the modules, the mode and what changing the grant does
 * @returns the editor of the project
 */
function ProjectGrantEditor({ project, granted, modules, mode, onChange }: {
  project: Project;
  granted: ProjectGrant;
  modules: readonly ModuleInfo[];
  mode: AgentMode;
  onChange: (project: ProjectGrant) => void;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const scopes = useResource(agentKeys.grantScopes(project.id), () => getGrantScopes(project.id));
  const areas = project.modules.map((moduleId) => ({
    moduleId,
    name: (() => {
      const info = modules.find((module) => module.id === moduleId);
      return info === undefined ? moduleId : moduleName(info, i18n.language);
    })(),
  }));
  const empty = Object.keys(granted.modules).length === 0;
  return (
    <div className="ms-[1.625rem] flex flex-col gap-3 border-s border-border/70 ps-4">
      <p className="text-caption font-medium text-text-secondary">{t("agents.grant.inProject", { project: project.name })}</p>
      {areas.length === 0 ? <p className="text-ui text-text-secondary">{t("agents.grant.noModules")}</p> : (
        <ul className="flex flex-col gap-3">
          {areas.map((area) => (
            <ModuleGrantRow key={area.moduleId} moduleId={area.moduleId} name={area.name} granted={granted} mode={mode}
              scopes={(scopes.data ?? []).filter((scope) => scope.module === area.moduleId)} onChange={onChange} />
          ))}
        </ul>
      )}
      {scopes.status === "loading" ? <Loading /> : null}
      {empty && areas.length > 0 ? (
        <p role="status" className="flex items-start gap-2 text-caption text-pretty text-state-outdated-text">
          <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
          {t("agents.grant.reachesNothing", { project: project.name })}
        </p>
      ) : null}
      <TickRow id={`${id}-tools`} label={t("agents.grant.newTools")} hint={t("agents.grant.newToolsHint")} checked={granted.newWriteTools}
        onChange={(on) => onChange({ ...granted, newWriteTools: on })} />
    </div>
  );
}

/**
 * What the agent may do in one content area: the level, deleting, waiting as suggestions in the mode that asks per
 * area, and the values of the module's scopes.
 *
 * @param props - the module, its name, the project's grant, the mode, the module's scopes and what changing does
 * @returns the row
 */
function ModuleGrantRow({ moduleId, name, granted, mode, scopes, onChange }: {
  moduleId: string;
  name: string;
  granted: ProjectGrant;
  mode: AgentMode;
  scopes: readonly ScopeChoice[];
  onChange: (project: ProjectGrant) => void;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const module: ModuleGrant | undefined = granted.modules[moduleId];
  const level = levelOf(module);
  const deleteToo = module?.actions.includes("DELETE") ?? false;
  const options: SelectOption[] = GRANT_LEVELS.map((candidate) => ({ value: candidate, label: t(`agents.grant.levels.${candidate}`) }));
  return (
    <li className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
        <span id={`${id}-name`} className="min-w-0 flex-1 basis-40 truncate text-ui font-medium">{name}</span>
        <div className="w-full min-w-0 sm:w-auto sm:max-w-[24rem]">
          <Select className="w-full" value={level} options={options} aria-label={t("agents.grant.level", { module: name })}
            onValueChange={(value) => onChange(withLevel(granted, moduleId, value as GrantLevel, deleteToo))} />
        </div>
      </div>
      {module === undefined ? null : (
        <div className="flex flex-col gap-2 ps-0.5">
          {level === "CHANGE" ? (
            <TickRow id={`${id}-delete`} label={t("agents.grant.deleteToo")} hint={t("agents.grant.deleteHint")} checked={deleteToo}
              onChange={(on) => onChange(withLevel(granted, moduleId, level, on))} />
          ) : null}
          {mode === "SUGGEST_PER_AREA" && (level === "ADD" || level === "CHANGE") ? (
            <TickRow id={`${id}-suggest`} label={t("agents.grant.suggestHere")} checked={module.suggest}
              onChange={(on) => onChange(withModule(granted, moduleId, (grant) => ({ ...grant, suggest: on })))} />
          ) : null}
          {level === "ADD" || level === "CHANGE" ? scopes.map((scope) => (
            <fieldset key={scope.scope} className="flex flex-col gap-1.5" aria-describedby={`${id}-${scope.scope}-hint`}>
              <legend className="text-caption font-medium">{t("agents.grant.onlyValues", { scope: scope.title })}</legend>
              <p id={`${id}-${scope.scope}-hint`} className="text-caption text-text-secondary">{t("agents.grant.onlyValuesHint")}</p>
              <div className="flex flex-wrap gap-x-4 gap-y-1.5">
                {scope.values.map((value) => (
                  <TickRow key={value.id} id={`${id}-${scope.scope}-${value.id}`} label={value.displayName}
                    checked={(module.scopes[scope.scope] ?? []).includes(value.id)}
                    onChange={(on) => onChange(withModule(granted, moduleId, (grant) => withScopeValue(grant, scope.scope, value.id, on)))} />
                ))}
              </div>
            </fieldset>
          )) : null}
        </div>
      )}
    </li>
  );
}
