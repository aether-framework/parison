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
 * The teams part of a project's members place: which teams of the project's organization work on it, in which role.
 *
 * @packageDocumentation
 */

import { Button, ConfirmDialog, ErrorMessage, Label, Loading, Select, type ConfirmDialogRequest, type SelectOption } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { UsersRound } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";

import { organizationKeys, removeProjectTeam, setProjectTeam, type ProjectTeam, type ProjectTeams } from "@/api/organizations";
import { keys } from "@/api/parison";
import { ROLES, type Project, type Role } from "@/api/types";
import { invalidate, type ResourceState } from "@/data/resource";
import { consequenceOf } from "@/routes/project/places/Members";
import { Empty, PlainList, Section, useChange } from "@/routes/project/places/parts";
import { AccessToggle, TeamAccessPanel } from "@/routes/project/places/permissions/AccessPanels";

/** The roles a team can have; the owners of the organization own its projects, so teams never do. */
const TEAM_ROLES: readonly Role[] = ROLES.filter((role) => role !== "OWNER");

/**
 * A question in the confirm dialog, with what happens on yes.
 */
interface Question {
  /** The question. */
  readonly request: ConfirmDialogRequest;
  /** Runs when the user confirms. */
  readonly onYes: () => void;
}

/**
 * The properties of {@link ProjectTeamsSection}.
 */
export interface ProjectTeamsSectionProps {
  /** The project. */
  readonly project: Project;
  /** The project's teams as loaded. */
  readonly teams: ResourceState<ProjectTeams>;
  /** Whether the user manages the project's members. */
  readonly canManage: boolean;
}

/**
 * The teams with a role in the project, and, for those who manage it, the way to give another team of the
 * organization a role, change one or end it.
 *
 * @remarks
 * A personal project has no teams; its managers read one quiet line on how a project gets them, everyone else sees
 * nothing. Each team names the people in it, so it is clear who a change reaches. A role change and a removal are
 * confirmed, with what follows for the team's members, and then undoable from the toast. People who work on the project
 * through a team appear among the people above, with the team named. Managers can ask what a team can do here; the
 * answer opens under the team's row, with the pickers that narrow the team module by module.
 *
 * @param props - the project, its teams and whether the user manages them
 * @returns the section, or nothing
 */
export function ProjectTeamsSection({ project, teams, canManage }: ProjectTeamsSectionProps): ReactElement | null {
  const { t, i18n } = useTranslation();
  const { change, running, failure } = useChange(keys.project(project.id));
  const [question, setQuestion] = useState<Question | null>(null);
  const [team, setTeam] = useState("");
  const [role, setRole] = useState<Role>("EDITOR");
  const busy = running === null ? undefined : t("members.busy");
  const roleName = (value: Role): string => t(`members.roleNames.${value}`);
  const roleOptions: SelectOption[] = TEAM_ROLES.map((value) => ({
    value,
    label: roleName(value),
    description: t(`members.roleHints.${value}`),
  }));

  if (teams.status === "loading") {
    return <Loading />;
  }
  if (teams.status === "error") {
    return <ErrorMessage error={teams.error} onRetry={() => invalidate(organizationKeys.projectTeams(project.id))} />;
  }
  const data = teams.data;
  if (data.organization === null) {
    return canManage ? <p className="text-ui text-pretty text-text-secondary">{t("access.personal")}</p> : null;
  }
  const organization = data.organization;
  const chosen = team === "" ? data.available[0]?.id ?? "" : team;

  const refresh = (): void => {
    invalidate(keys.members(project.id));
    invalidate(organizationKeys.projectTeams(project.id));
  };

  const give = (teamId: string, next: Role, after: () => void): void => {
    change(`team:${teamId}`, () => setProjectTeam(project.id, teamId, next), () => {
      refresh();
      after();
    });
  };

  const add = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    const picked = data.available.find((candidate) => candidate.id === chosen);
    if (picked === undefined || running !== null) {
      return;
    }
    give(picked.id, role, () => {
      setTeam("");
      toastStore.show({
        kind: "success",
        message: t("access.teamAdded", { team: picked.name, role: roleName(role) }),
        action: { label: t("access.undo"), run: () => change(`team:${picked.id}`, () => removeProjectTeam(project.id, picked.id), refresh) },
      });
    });
  };

  const askRole = (grant: ProjectTeam, next: Role): void => {
    const name = grant.team.name;
    setQuestion({
      request: {
        title: t("members.changeTitle", { name, from: roleName(grant.role), to: roleName(next) }),
        consequence: t(`members.consequence.${consequenceOf(grant.role, next)}`, { name }),
        confirmLabel: t("members.changeConfirm"),
      },
      onYes: () =>
        give(grant.team.id, next, () =>
          toastStore.show({
            kind: "info",
            message: t("access.teamChanged", { team: name, role: roleName(next) }),
            action: { label: t("access.undo"), run: () => give(grant.team.id, grant.role, () => undefined) },
          }),
        ),
    });
  };

  const askRemove = (grant: ProjectTeam): void => {
    const name = grant.team.name;
    setQuestion({
      request: {
        title: t("access.teamRemoveTitle", { team: name, project: project.name }),
        consequence: t("access.teamRemoveConsequence", { count: grant.members.length }),
        confirmLabel: t("access.teamRemoveConfirm", { team: name }),
        destructive: true,
      },
      onYes: () =>
        change(`team:${grant.team.id}`, () => removeProjectTeam(project.id, grant.team.id), () => {
          refresh();
          toastStore.show({
            kind: "info",
            message: t("access.teamRemoved", { team: name }),
            action: { label: t("access.undo"), run: () => give(grant.team.id, grant.role, () => undefined) },
          });
        }),
    });
  };

  const names = (grant: ProjectTeam): string =>
    grant.members.length === 0
      ? t("access.noPeople")
      : new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(grant.members.map((member) => member.displayName));

  return (
    <Section title={t("access.teamsTitle")} count={data.teams.length} hint={t("access.teamsHint")}>
      {failure === null ? null : <ErrorMessage error={failure} />}
      {data.teams.length === 0 ? <Empty title={t("access.teamsNone")} /> : (
        <PlainList>
          {data.teams.map((grant) => (
            <TeamRow key={grant.team.id} project={project} grant={grant} canManage={canManage}>
              {(toggle) => (
                <div className="flex flex-wrap items-center gap-x-3 gap-y-2 py-2.5">
                  <div className="flex min-w-0 flex-1 basis-56 items-center gap-3">
                    <span aria-hidden className="inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-foreground/[0.07] text-text-secondary">
                      <UsersRound className="size-4" />
                    </span>
                    <div className="flex min-w-0 flex-col">
                      <span className="truncate text-ui font-medium">{grant.team.name}</span>
                      <span className="text-caption text-pretty text-text-secondary">{names(grant)}</span>
                      {toggle}
                    </div>
                  </div>
                  <div className="ml-auto flex shrink-0 flex-wrap items-center justify-end gap-2">
                    {canManage ? (
                      <>
                        <Select
                          className="h-8 w-40"
                          aria-label={t("access.teamRoleOf", { team: grant.team.name })}
                          value={grant.role}
                          disabled={busy !== undefined}
                          onValueChange={(value) => {
                            if (value !== grant.role) {
                              askRole(grant, value as Role);
                            }
                          }}
                          options={roleOptions}
                        />
                        <Button variant="destructive-inline" size="sm" disabled={busy !== undefined} disabledReason={busy}
                          aria-label={t("access.teamRemoveNamed", { team: grant.team.name })} onClick={() => askRemove(grant)}>
                          {t("access.teamRemove")}
                        </Button>
                      </>
                    ) : (
                      <span className="px-2 text-ui text-text-secondary">{roleName(grant.role)}</span>
                    )}
                  </div>
                </div>
              )}
            </TeamRow>
          ))}
        </PlainList>
      )}
      {canManage && data.available.length > 0 ? (
        <form className="flex flex-wrap items-end gap-3" onSubmit={add} noValidate aria-label={t("access.addTeam")}>
          <div className="flex min-w-0 flex-1 basis-48 flex-col gap-1.5">
            <Label htmlFor="team-pick" className="text-ui font-medium">{t("access.team")}</Label>
            <Select
              id="team-pick"
              className="h-9"
              value={chosen}
              onValueChange={setTeam}
              options={data.available.map((candidate) => ({ value: candidate.id, label: candidate.name }))}
            />
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="team-role" className="text-ui font-medium">{t("members.role")}</Label>
            <Select id="team-role" className="h-9 min-w-40" value={role} onValueChange={(value) => setRole(value as Role)} options={roleOptions} />
          </div>
          <Button type="submit" variant="secondary" aria-busy={running?.startsWith("team:") === true} disabled={busy !== undefined} disabledReason={busy}>
            {t("access.addTeamButton")}
          </Button>
        </form>
      ) : null}
      {canManage && data.available.length === 0 && data.teams.length > 0 ? (
        <p className="text-ui text-pretty text-text-secondary">{t("access.allAdded", { organization: organization.name })}</p>
      ) : null}
      <ConfirmDialog
        request={question?.request ?? null}
        onResolve={(confirmed) => {
          const asked = question;
          setQuestion(null);
          if (confirmed) {
            asked?.onYes();
          }
        }}
      />
    </Section>
  );
}

/**
 * One team of the project: its line, and under it, for those who manage members, the question what the team can do
 * here and, once asked, the answer.
 *
 * @param props - the project, the team with its role, whether the user manages members, and the team's line, given
 *   the question to place under the team's name
 * @returns the row
 */
function TeamRow({
  project,
  grant,
  canManage,
  children,
}: {
  project: Project;
  grant: ProjectTeam;
  canManage: boolean;
  children: (toggle: ReactNode) => ReactNode;
}): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [open, setOpen] = useState(false);
  const toggle = canManage
    ? <AccessToggle question={t("permissions.can.askTeam", { team: grant.team.name })} open={open} controls={id} onToggle={() => setOpen(!open)} />
    : null;
  return (
    <li className="flex flex-col">
      {children(toggle)}
      {canManage && open ? <TeamAccessPanel id={id} project={project} teamId={grant.team.id} teamName={grant.team.name} role={grant.role} /> : null}
    </li>
  );
}
