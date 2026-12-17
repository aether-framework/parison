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
 * The panels under a member's or a team's row that answer "what can they do here?" and, for those who manage the
 * project, narrow it module by module.
 *
 * @packageDocumentation
 */

import { ErrorMessage, Loading } from "@parison/ui";
import { ChevronDown, ChevronUp } from "lucide-react";
import { useMemo, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { getModules, keys } from "@/api/parison";
import { getPersonAccess, getRules, getScopeChoices, permissionKeys, type ProjectRules, type ScopeChoice } from "@/api/permissions";
import { hasRole, type Project, type ProjectMember, type Role } from "@/api/types";
import { invalidate, useResource, type ResourceState } from "@/data/resource";
import { moduleLooks, type ModuleLook } from "@/lib/modules";
import { useChange } from "@/routes/project/places/parts";
import { AccessSummary, scopeNames, type ScopeNames } from "@/routes/project/places/permissions/AccessSummary";
import { exemptRole, readAnswer, wayView } from "@/routes/project/places/permissions/answer";
import { ModuleRules } from "@/routes/project/places/permissions/ModuleRules";

/**
 * The properties of {@link AccessToggle}.
 */
export interface AccessToggleProps {
  /** The question, such as "What can Aiko do here?". */
  readonly question: string;
  /** Whether the panel is open. */
  readonly open: boolean;
  /** The id of the panel the toggle opens. */
  readonly controls: string;
  /** Called when the question is pressed. */
  readonly onToggle: () => void;
}

/**
 * The question under a row's name that opens its access panel.
 *
 * @param props - the question, whether the panel is open, its id and what pressing does
 * @returns the toggle
 */
export function AccessToggle({ question, open, controls, onToggle }: AccessToggleProps): ReactElement {
  const Chevron = open ? ChevronUp : ChevronDown;
  return (
    <button
      type="button"
      aria-expanded={open}
      aria-controls={controls}
      onClick={onToggle}
      className="inline-flex items-center gap-1 self-start rounded-[4px] text-caption text-text-secondary underline decoration-foreground/25 underline-offset-2 outline-none hover:text-foreground hover:decoration-current focus-visible:ring-2 focus-visible:ring-ring"
    >
      {question}
      <Chevron aria-hidden className="size-3.5" />
    </button>
  );
}

/**
 * The frame of an open access panel: a quiet tint under the row, the summary first, the pickers after.
 *
 * @param props - the panel's id, its label and its content
 * @returns the frame
 */
function PanelFrame({ id, label, children }: { id: string; label: string; children: ReactNode }): ReactElement {
  return (
    <section id={id} aria-label={label} className="mb-2.5 flex flex-col gap-4 rounded-[8px] bg-foreground/[0.05] px-4 py-3.5">
      {children}
    </section>
  );
}

/**
 * What the panels share: the project's module looks, its rules and scopes for those who manage it, and the way
 * changes run.
 *
 * @param project - the project
 * @param canManage - whether the user manages the project's members, and so may read and change the rules
 * @returns what the panels need
 */
function usePanelData(project: Project, canManage: boolean): {
  look: (module: string) => ModuleLook;
  names: ScopeNames;
  rules: ResourceState<ProjectRules>;
  choices: ResourceState<readonly ScopeChoice[]>;
  change: ReturnType<typeof useChange>;
} {
  const { i18n } = useTranslation();
  const modules = useResource(keys.modules, getModules);
  const rules = useResource(canManage ? permissionKeys.rules(project.id) : null, () => getRules(project.id));
  const choices = useResource(canManage ? permissionKeys.scopes(project.id) : null, () => getScopeChoices(project.id));
  const looks = useMemo(() => moduleLooks(modules.data, i18n.language), [modules.data, i18n.language]);
  const names = useMemo(() => scopeNames(choices.data ?? [], i18n.language), [choices.data, i18n.language]);
  const change = useChange(keys.project(project.id));
  return { look: (module) => looks(module), names, rules, choices, change };
}

/**
 * The narrowing part of a panel: a heading, what rules do, and the pickers, once the rules are loaded.
 *
 * @param props - the hint, the project id, the rules, the last failure and the pickers to render with them
 * @returns the part
 */
function NarrowPart({
  hint,
  projectId,
  rules,
  failure,
  children,
}: {
  hint: string;
  projectId: string;
  rules: ResourceState<ProjectRules>;
  failure: unknown;
  children: (rules: ProjectRules) => ReactNode;
}): ReactElement {
  const { t } = useTranslation();
  return (
    <div className="flex flex-col gap-2 border-t border-border/70 pt-3">
      <div className="flex flex-col gap-0.5">
        <h3 className="text-ui font-semibold">{t("permissions.narrow.title")}</h3>
        <p className="text-ui text-pretty text-text-secondary">{hint}</p>
      </div>
      {failure === null ? null : <ErrorMessage error={failure} />}
      {rules.status === "loading" ? <Loading /> : null}
      {rules.status === "error" ? <ErrorMessage error={rules.error} onRetry={() => invalidate(permissionKeys.rules(projectId))} /> : null}
      {rules.data === undefined ? null : children(rules.data)}
    </div>
  );
}

/**
 * The properties of {@link PersonAccessPanel}.
 */
export interface PersonAccessPanelProps {
  /** The id of the panel, which its toggle controls. */
  readonly id: string;
  /** The project. */
  readonly project: Project;
  /** The person. */
  readonly member: ProjectMember;
  /** Whether the user manages the project's members, and so may narrow the person. */
  readonly canManage: boolean;
}

/**
 * Answers "what can this person do here?" as the server does, and lets the project's managers narrow the person's own
 * membership module by module.
 *
 * @remarks
 * The summary is the server's answer about the person, over every way they reach the project, never worked out here;
 * after every change it is asked again. The pickers narrow only the person's own membership: what a team gives them is
 * narrowed on the team, which the panel says when the person has teams. Owners and administrators are never narrowed,
 * and a person who works here only through teams has no membership of their own to narrow.
 *
 * @param props - the panel's id, the project, the person and whether the user manages members
 * @returns the panel
 */
export function PersonAccessPanel({ id, project, member, canManage }: PersonAccessPanelProps): ReactElement {
  const { t, i18n } = useTranslation();
  const { look, names, rules, choices, change } = usePanelData(project, canManage);
  const access = useResource(permissionKeys.person(project.id, member.username), () => getPersonAccess(project.id, member.username));
  const name = member.displayName;
  const roleName = (role: Role): string => t(`members.roleNames.${role}`);
  const own = member.directRole;
  const teams = member.access.flatMap((way) => (way.source === "TEAM" && way.team !== null ? [way.team.name] : []));
  const busy = change.running === null ? undefined : t("permissions.narrow.busy");
  const label = t("permissions.can.ask", { name });

  let summary: ReactNode;
  if (access.data !== undefined && access.data.role !== null) {
    const answer = readAnswer(access.data, project.modules);
    const lead = answer.exempt
      ? t("permissions.can.exempt", { name, role: roleName(answer.role) })
      : t("permissions.can.role", { name, role: roleName(answer.role) });
    summary = <AccessSummary answer={answer} lead={lead} look={look} names={names} />;
  } else if (access.status === "error") {
    summary = <ErrorMessage error={access.error} onRetry={() => invalidate(permissionKeys.person(project.id, member.username))} />;
  } else {
    summary = <Loading />;
  }

  let narrow: ReactNode = null;
  if (canManage) {
    if (exemptRole(member.role)) {
      narrow = <p className="text-ui text-pretty text-text-secondary">{t("permissions.narrow.exempt", { name })}</p>;
    } else if (own === null) {
      narrow = <p className="text-ui text-pretty text-text-secondary">{t("permissions.narrow.viaTeamsOnly", { name })}</p>;
    } else {
      narrow = (
        <NarrowPart hint={t("permissions.narrow.hint", { name, role: roleName(own) })} projectId={project.id} rules={rules} failure={change.failure}>
          {(loaded) => (
            <ModuleRules
              projectId={project.id}
              target={{ kind: "member", username: member.username }}
              role={own}
              name={name}
              modules={project.modules}
              rules={loaded}
              choices={choices.data ?? []}
              look={look}
              names={names}
              busy={busy}
              run={change.change}
            />
          )}
        </NarrowPart>
      );
    }
  }

  return (
    <PanelFrame id={id} label={label}>
      {summary}
      {teams.length > 0 && canManage && !exemptRole(member.role) ? (
        <p className="text-ui text-pretty text-text-secondary">
          {t("permissions.can.teamsToo", { name, count: teams.length, teams: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(teams) })}
        </p>
      ) : null}
      {narrow}
    </PanelFrame>
  );
}

/**
 * The properties of {@link TeamAccessPanel}.
 */
export interface TeamAccessPanelProps {
  /** The id of the panel, which its toggle controls. */
  readonly id: string;
  /** The project. */
  readonly project: Project;
  /** The team's id. */
  readonly teamId: string;
  /** The team's name. */
  readonly teamName: string;
  /** The team's role in the project. */
  readonly role: Role;
}

/**
 * Answers "what can this team do here?" from the team's role and its own rules, and lets the project's managers
 * narrow it module by module.
 *
 * @remarks
 * Only those who manage the project's members see a team's panel. What the team gives is worked out from its role and
 * rules with the server's rule for a single way; a member may get more through their own membership or another team,
 * which the panel says. Changes run like a person's, and the people's summaries are asked again after each.
 *
 * @param props - the panel's id, the project and the team with its role
 * @returns the panel
 */
export function TeamAccessPanel({ id, project, teamId, teamName, role }: TeamAccessPanelProps): ReactElement {
  const { t } = useTranslation();
  const { look, names, rules, choices, change } = usePanelData(project, true);
  const target = { kind: "team", teamId } as const;
  const busy = change.running === null ? undefined : t("permissions.narrow.busy");
  const roleName = (value: Role): string => t(`members.roleNames.${value}`);
  const exempt = exemptRole(role);
  const label = t("permissions.can.askTeam", { team: teamName });

  let summary: ReactNode;
  if (rules.data !== undefined) {
    const answer = readAnswer(wayView(role, rules.data, target, project.modules), project.modules);
    const lead = exempt ? t("permissions.can.exemptTeam", { role: roleName(role) }) : t("permissions.can.roleTeam", { role: roleName(role) });
    summary = <AccessSummary answer={answer} lead={lead} look={look} names={names} />;
  } else if (rules.status === "error") {
    summary = <ErrorMessage error={rules.error} onRetry={() => invalidate(permissionKeys.rules(project.id))} />;
  } else {
    summary = <Loading />;
  }

  return (
    <PanelFrame id={id} label={label}>
      {summary}
      {exempt ? null : (
        <>
          <p className="text-ui text-pretty text-text-secondary">{t("permissions.can.teamMore")}</p>
          <NarrowPart hint={t("permissions.narrow.hintTeam", { role: roleName(role) })} projectId={project.id} rules={rules} failure={change.failure}>
            {(loaded) => (
              <ModuleRules
                projectId={project.id}
                target={target}
                role={role}
                name={teamName}
                modules={project.modules}
                rules={loaded}
                choices={choices.data ?? []}
                look={look}
                names={names}
                busy={busy}
                run={change.change}
              />
            )}
          </NarrowPart>
        </>
      )}
    </PanelFrame>
  );
}

/**
 * Tells whether the user may ask what a member can do: the project's managers about anyone, everyone about themselves.
 *
 * @param projectRole - the user's role in the project
 * @param self - whether the member is the user
 * @returns `true` if the question is offered
 */
export function asksAbout(projectRole: Role, self: boolean): boolean {
  return self || hasRole(projectRole, "ADMIN");
}
