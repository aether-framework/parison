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
 * The teams a provider's groups fill: which group puts people into which team at their sign-in, and adding or
 * removing such a mapping.
 *
 * @packageDocumentation
 */

import { Button, ErrorMessage, Input, Label, Loading, Select } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { ArrowRight, UsersRound } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";

import {
  addTeamGroup,
  getOrganizations,
  getTeams,
  organizationKeys,
  removeTeamGroup,
  type Organization,
  type Team,
} from "@/api/organizations";
import type { Provider } from "@/api/providers";
import { invalidate, useResource } from "@/data/resource";
import { PlainList } from "@/routes/project/places/parts";
import { SeenGroups } from "@/routes/server/signIn/fields";

/** A team with the organization it belongs to. */
export interface OwnedTeam {
  /** The organization. */
  readonly organization: Organization;
  /** The team. */
  readonly team: Team;
}

/** The teams of the organizations the signed-in person belongs to, and whether some are owned by others. */
interface TeamsView {
  /** The teams of the organizations the person owns. */
  readonly owned: readonly OwnedTeam[];
  /** Whether the person belongs to organizations they do not own, whose teams are not listed. */
  readonly othersExist: boolean;
}

/** The resource key of the teams view; below the organizations, so a change of them reloads it. */
const TEAMS_KEY = `${organizationKeys.all}?view=owned-teams`;

/**
 * Loads the teams of every organization the signed-in person owns, since only owners map groups to teams.
 *
 * @returns the teams and whether other organizations exist
 */
async function loadTeams(): Promise<TeamsView> {
  const organizations = await getOrganizations();
  const owned = organizations.filter((organization) => organization.role === "OWNER");
  const teams = await Promise.all(owned.map(async (organization) => (await getTeams(organization.slug)).map((team) => ({ organization, team }))));
  return { owned: teams.flat(), othersExist: owned.length < organizations.length };
}

/**
 * The mappings of a provider's groups to teams, as a list with a way to remove each, and a form to add one.
 *
 * @remarks
 * The groups a test sign-in just showed are offered as buttons beside the group field, so an administrator maps what the provider
 * really sends. People a mapping puts into a team are marked there as coming from the group; people added by hand
 * are never removed by it.
 *
 * @param props - the provider and the groups to offer
 * @returns the mappings
 */
export function GroupMappings({ provider, suggestions }: { provider: Provider; suggestions: readonly string[] }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const view = useResource(TEAMS_KEY, loadTeams);
  const [group, setGroup] = useState("");
  const [teamId, setTeamId] = useState("");
  const [running, setRunning] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  const teams = view.data?.owned ?? [];
  const mappings = teams.flatMap((owned) => owned.team.groups.filter((mapped) => mapped.provider === provider.key)
    .map((mapped) => ({ ...owned, group: mapped.group })));
  const teamName = (owned: OwnedTeam): string => t("groups.mappingIn", { team: owned.team.name, organization: owned.organization.name });

  const run = (key: string, action: () => Promise<unknown>, done?: string): void => {
    setFailure(null);
    setRunning(key);
    action().then(() => {
      invalidate(organizationKeys.all);
      if (done !== undefined) {
        toastStore.show({ kind: "success", message: done });
      }
    }, setFailure).finally(() => setRunning(null));
  };
  const add = (event: FormEvent): void => {
    event.preventDefault();
    const chosen = teams.find((owned) => owned.team.id === teamId);
    const mapped = group.trim();
    if (chosen === undefined || mapped === "") {
      return;
    }
    run("add", async () => {
      await addTeamGroup(chosen.organization.slug, chosen.team.id, provider.key, mapped);
      setGroup("");
    }, t("groups.mapped", { group: mapped, team: chosen.team.name }));
  };

  return (
    <div className="flex max-w-2xl flex-col gap-3">
      <h3 className="text-ui font-semibold">{t("groups.mappings")}</h3>
      {view.status === "loading" ? <Loading /> : null}
      {view.status === "error" ? <ErrorMessage error={view.error} onRetry={() => invalidate(TEAMS_KEY)} /> : null}
      {view.data === undefined ? null : mappings.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("groups.noMappings")}</p>
      ) : (
        <PlainList>
          {mappings.map((mapping) => (
            <li key={`${mapping.team.id}:${mapping.group}`} className="flex flex-wrap items-center gap-x-3 gap-y-1.5 py-2.5">
              <span className="flex min-w-0 flex-1 basis-64 flex-wrap items-center gap-x-2 gap-y-1 text-ui">
                <span className="inline-flex items-center gap-1.5 rounded-[7px] border border-foreground/15 bg-foreground/[0.06] px-2 py-0.5 font-medium">
                  <UsersRound aria-hidden className="size-3.5 text-text-secondary" />
                  {mapping.group}
                </span>
                <ArrowRight aria-hidden className="size-3.5 text-muted-foreground rtl:-scale-x-100" />
                <span>{teamName(mapping)}</span>
              </span>
              <Button variant="tertiary" size="sm" disabled={running !== null}
                aria-label={t("groups.unmapNamed", { team: mapping.team.name, group: mapping.group })}
                onClick={() => run(`remove:${mapping.team.id}:${mapping.group}`,
                  () => removeTeamGroup(mapping.organization.slug, mapping.team.id, provider.key, mapping.group))}>
                {t("groups.unmap")}
              </Button>
            </li>
          ))}
        </PlainList>
      )}
      {view.data === undefined ? null : teams.length === 0 ? (
        <p className="text-ui text-pretty text-text-secondary">{t("groups.noTeams")}</p>
      ) : (
        <form className="flex flex-wrap items-end gap-3" onSubmit={add} noValidate>
          <div className="flex min-w-0 flex-1 basis-44 flex-col gap-1.5">
            <Label htmlFor={`${id}-group`} className="text-ui font-medium">{t("groups.newGroup")}</Label>
            <Input id={`${id}-group`} className="h-9 text-ui" spellCheck={false} autoComplete="off" value={group}
              onChange={(event) => setGroup(event.target.value)} />
          </div>
          <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1.5">
            <Label htmlFor={`${id}-team`} className="text-ui font-medium">{t("groups.newTeam")}</Label>
            <Select id={`${id}-team`} className="h-9" value={teamId} onValueChange={setTeamId} placeholder={t("groups.chooseTeam")}
              options={teams.map((owned) => ({ value: owned.team.id, label: teamName(owned) }))} />
          </div>
          <Button type="submit" variant="secondary" aria-busy={running === "add"} disabled={running !== null || group.trim() === "" || teamId === ""}
            aria-describedby={group.trim() === "" || teamId === "" ? `${id}-why` : undefined}>
            {t("groups.map")}
          </Button>
          {group.trim() === "" || teamId === "" ? (
            <p id={`${id}-why`} className="basis-full text-caption text-pretty text-muted-foreground">{t("groups.mapBlocked")}</p>
          ) : null}
        </form>
      )}
      {view.data === undefined || teams.length === 0 ? null : (
        <SeenGroups groups={suggestions} value={group} onPick={setGroup} />
      )}
      {view.data?.othersExist === true ? <p className="text-caption text-pretty text-muted-foreground">{t("groups.notOwner")}</p> : null}
      {failure === null ? null : <ErrorMessage error={failure} />}
    </div>
  );
}
