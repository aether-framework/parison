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
 * The members place of a project: who works on it, in which role, and the changes to that, each confirmed and undoable.
 *
 * @packageDocumentation
 */

import {
  Avatar,
  Button,
  Combobox,
  ConfirmDialog,
  DropdownMenu,
  ErrorMessage,
  IconButton,
  Label,
  languageName,
  Loading,
  Select,
  type ComboboxOption,
  type ConfirmDialogRequest,
  type SelectOption,
} from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { CalendarClock, ChevronDown, ChevronUp, Ellipsis, LogOut, UserPlus, Users } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type FormEvent, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";

import { SuggestionFields, suggestibleActivities, suggestionAsksLanguage } from "@/components/SuggestionFields";
import { findPeople, getMembers, getModules, keys, removeMember, setMember } from "@/api/parison";
import { getOrganizations, getProjectTeams, organizationKeys } from "@/api/organizations";
import { getLanguages, profileKeys } from "@/api/profile";
import { hasRole, ROLES, type Project, type ProjectMember, type Role, type UserReference } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { organizationPath } from "@/lib/organizationPaths";
import { LOGIN_NAME, SEARCH_FROM, usePeopleSearch } from "@/lib/peopleSearch";
import { Empty, PlacePage, PlainList, ReadOnlyNote, Section, useChange, useProject } from "@/routes/project/places/parts";
import { AccessEndDialog, type AccessEndTarget } from "@/routes/project/places/AccessEnd";
import { ProjectTeamsSection } from "@/routes/project/places/MembersTeams";
import { ProjectAgentsSection } from "@/routes/project/places/ProjectAgents";
import { AccessToggle, asksAbout, PersonAccessPanel } from "@/routes/project/places/permissions/AccessPanels";
import { AgentPolicySection } from "@/routes/project/places/permissions/AgentPolicySection";
import { dayName } from "@/routes/server/People";
import { useUser } from "@/session/session";

/** The roles a role select offers; ownership changes hands through its own confirmed action. */
const ASSIGNABLE: readonly Role[] = ROLES.filter((role) => role !== "OWNER");

/**
 * Which consequence sentence a role change has: what the member gains or loses.
 *
 * @param from - the role before
 * @param to - the role after
 * @returns the key of the sentence under `members.consequence`
 */
export function consequenceOf(from: Role, to: Role): string {
  const edits = (role: Role): boolean => hasRole(role, "EDITOR");
  const manages = (role: Role): boolean => hasRole(role, "ADMIN");
  const edit = edits(to) === edits(from) ? 0 : edits(to) ? 1 : -1;
  const manage = manages(to) === manages(from) ? 0 : manages(to) ? 1 : -1;
  if (edit < 0 || manage < 0) {
    return edit < 0 && manage < 0 ? "loseBoth" : edit < 0 ? "loseEdit" : "loseManage";
  }
  return edit > 0 && manage > 0 ? "gainBoth" : edit > 0 ? "gainEdit" : "gainManage";
}

/**
 * One way a person reaches a project besides their own membership, in words, with the organization it belongs to.
 */
export interface AccessWay {
  /** The sentence, such as "Via team Artists". */
  readonly text: string;
  /** The short name of the organization whose page changes this access: the team's or the owning one. */
  readonly organization: string;
}

/**
 * Says in words where a person's access comes from, besides their own membership, and where it is changed.
 *
 * @remarks
 * A team's role is named only when it is above a role the person has themselves, since only then does it change what
 * they may do; for a person who works on the project only through teams, the row's role already is the team's. An
 * owner of the project's organization is named as such. Each way leads to the organization's page, where the team or
 * the ownership is changed.
 *
 * @param member - the person
 * @param roleName - names a role in the interface language
 * @param t - translates a key
 * @returns one way per team or organization, in the order the server gives them, highest role first
 */
export function accessWays(
  member: ProjectMember,
  roleName: (role: Role) => string,
  t: (key: string, values: Record<string, string>) => string,
): AccessWay[] {
  const own = member.directRole;
  return member.access.flatMap((way): AccessWay[] => {
    if (way.source === "TEAM" && way.team !== null && way.organization !== null) {
      const above = own !== null && ROLES.indexOf(way.role) > ROLES.indexOf(own);
      const text = above ? t("access.viaTeamRole", { role: roleName(way.role), team: way.team.name }) : t("access.viaTeam", { team: way.team.name });
      return [{ text, organization: way.organization.slug }];
    }
    if (way.source === "ORGANIZATION" && way.organization !== null) {
      return [{ text: t("access.viaOrganization", { organization: way.organization.name }), organization: way.organization.slug }];
    }
    return [];
  });
}

/**
 * Says in words where a person's access comes from, besides their own membership.
 *
 * @remarks
 * A team's role is named only when it is above a role the person has themselves, since only then does it change what
 * they may do; for a person who works on the project only through teams, the row's role already is the team's. An
 * owner of the project's organization is named as such.
 *
 * @param member - the person
 * @param roleName - names a role in the interface language
 * @param t - translates a key
 * @returns one line per way, in the order the server gives them, highest role first
 */
export function accessLines(
  member: ProjectMember,
  roleName: (role: Role) => string,
  t: (key: string, values: Record<string, string>) => string,
): string[] {
  return accessWays(member, roleName, t).map((way) => way.text);
}

/**
 * A role change the user chose and has not confirmed yet.
 */
interface PendingRole {
  /** The member whose own role changes. */
  readonly member: ProjectMember;
  /** The role chosen. */
  readonly role: Role;
}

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
 * The members of the project and their roles.
 *
 * @remarks
 * Admins and owners add members and change roles. Adding someone can suggest what they will do: activities of the
 * project's modules and, for an activity done in one language, a language of the project. It is only a suggestion,
 * shown to the person when they start, which they can change at any time; managers see it on the member's row. A
 * role change asks in a strip under the member's row, a removal in
 * a dialog that names what the member loses (it sits in the row's menu, with the last day and the hand-over, so the
 * list does not carry a red button on every line); both are followed by a toast that undoes them, and a removed member stays
 * one press away from coming back while the page is open. The owner's row has neither a role select nor a remove
 * action: ownership is handed over from another member's menu, with a confirmation that names both people. Everyone
 * else sees who works on the project and in which role, and may leave it. Whoever leaves goes back to the start
 * screen, unless they administer the server and so still see the project.
 *
 * The list holds everybody who works on the project, not only its own members: the members of teams with a role in it
 * and the owners of its organization, each with a line that says where the access comes from ("Editor via team
 * Artists"). A row shows the person's effective role; the select changes their own membership only, so a person who
 * works on the project through a team alone has neither select nor remove, and their access changes in the team.
 * Each such line links to the organization's page, where the access is changed. A member's own membership can carry a
 * last day, shown as a line under the name and set from the row's menu. The form that adds someone follows the list:
 * the page first answers who works here, then offers to add one more. Below that, a project of an organization lists
 * its teams, and last comes what every agent in the project is held to, which its owners set.
 *
 * Under each name, those who manage members (and everyone under their own name) can ask "What can Aiko do here?": the
 * answer opens under the row, module by module as the server gives it, with the pickers that narrow the member's own
 * membership for those who manage members.
 *
 * @returns the place
 */
export function MembersScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useProject();
  const user = useUser();
  const navigate = useNavigate();
  const members = useResource(keys.members(project.id), () => getMembers(project.id));
  const canManageNow = hasRole(project.role, "ADMIN");
  const modules = useResource(canManageNow ? keys.modules : null, getModules);
  const languages = useResource(canManageNow ? profileKeys.languages(project.id) : null, () => getLanguages(project.id));
  const [suggesting, setSuggesting] = useState(false);
  const [suggested, setSuggested] = useState<readonly string[]>([]);
  const [suggestedLanguage, setSuggestedLanguage] = useState<string>("");
  const suggestId = useId();
  const activities = useMemo(
    () => suggestibleActivities(modules.data, project.modules, i18n.language),
    [modules.data, project.modules, i18n.language],
  );
  // Work done per language is done in a translation, so the source is never suggested as a person's language.
  const projectLanguages = (languages.data?.languages.languages ?? []).filter((tag) => tag !== languages.data?.languages.source);
  const asksLanguage = suggestionAsksLanguage(activities, projectLanguages, suggested);
  const { change, running, failure } = useChange(keys.project(project.id));
  /** The id of the control that takes the focus when the running change has settled. */
  const refocus = useRef<string | null>(null);
  useEffect(() => {
    if (running === null && refocus.current !== null) {
      document.getElementById(refocus.current)?.focus();
      refocus.current = null;
    }
  }, [running]);
  const [chosen, setChosen] = useState<UserReference | null>(null);
  const [role, setRole] = useState<Role>("EDITOR");
  const [missingName, setMissingName] = useState(false);
  const [pending, setPending] = useState<PendingRole | null>(null);
  const [question, setQuestion] = useState<Question | null>(null);
  const [removed, setRemoved] = useState<ProjectMember | null>(null);
  const [ending, setEnding] = useState<AccessEndTarget | null>(null);
  const nameError = useId();
  const canManage = hasRole(project.role, "ADMIN");
  const isOwner = project.role === "OWNER";
  const search = usePeopleSearch(project.id, (query, signal) => findPeople(project.id, query, signal), canManage);
  // Members stay in the answer, so a person who is already here is shown as such instead of seeming missing.
  const personOptions: ComboboxOption[] = [...(search.found ?? []), ...(chosen === null ? [] : [{ ...chosen, member: false, invited: false }])]
    .filter((person, index, all) => all.findIndex((other) => other.username === person.username) === index)
    .map((person) => ({
      value: person.username,
      label: person.displayName,
      description: person.member ? t("members.foundMember", { username: person.username })
        : person.invited ? t("members.foundInvited", { username: person.username }) : `@${person.username}`,
      disabled: person.member,
    }));
  const searchText = [...search.typed.trim()].length < SEARCH_FROM ? t("members.searchMore")
    : search.failed === "busy" ? t("members.searchBusy")
      : search.failed === "error" ? t("members.searchFailed")
        : search.found === null ? t("members.searching") : t(isOwner ? "members.searchNobodyOwner" : "members.searchNobody");
  const busy = running === null ? undefined : t("members.busy");

  const roleName = (value: Role): string => t(`members.roleNames.${value}`);
  const activityName = (value: string): string => activities.find((activity) => activity.value === value)?.label ?? value;
  const suggestionText = (member: ProjectMember): string | null => {
    const what = member.suggestion?.activities ?? [];
    if (what.length === 0) {
      return null;
    }
    const names = new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(what.map(activityName));
    const language = member.suggestion?.language ?? null;
    return language === null
      ? t("members.suggested", { what: names })
      : t("members.suggestedIn", { what: names, language: languageName(language, i18n.language) });
  };
  const roleOptions: SelectOption[] = ASSIGNABLE.map((value) => ({
    value,
    label: roleName(value),
    description: t(`members.roleHints.${value}`),
  }));
  const sorted = [...(members.data ?? [])].sort(
    (a, b) => ROLES.indexOf(b.role) - ROLES.indexOf(a.role) || a.displayName.localeCompare(b.displayName),
  );
  const teams = useResource(organizationKeys.projectTeams(project.id), () => getProjectTeams(project.id));
  const organizations = useResource(organizationKeys.all, getOrganizations);
  const opens = (slug: string): boolean => user.administrator || (organizations.data ?? []).some((organization) => organization.slug === slug);

  /**
   * Gives a member a role again, as the undo of a removal or a role change.
   *
   * @param member - the member as they were
   */
  const restore = (member: ProjectMember): void => {
    const own = member.directRole ?? member.role;
    change(`restore:${member.username}`, () => setMember(project.id, member.username, own), () => {
      setRemoved((current) => (current?.username === member.username ? null : current));
      toastStore.show({ kind: "success", message: t("members.restored", { name: member.displayName, role: roleName(own) }) });
    });
  };

  const askRemove = (member: ProjectMember): void => {
    setQuestion({
      request: {
        title: t("members.removeTitle", { name: member.displayName, project: project.name }),
        consequence: t("members.removeConsequence", { name: member.displayName }),
        confirmLabel: t("members.removeConfirm", { name: member.displayName }),
        destructive: true,
      },
      onYes: () =>
        change(member.username, () => removeMember(project.id, member.username), () => {
          setRemoved(member);
          toastStore.show({
            kind: "info",
            message: t("members.removed", { name: member.displayName }),
            action: { label: t("members.undo"), run: () => restore(member) },
          });
        }),
    });
  };

  const askLeave = (): void => {
    setQuestion({
      request: {
        title: t("members.leaveTitle", { project: project.name }),
        consequence: t("members.leaveText"),
        confirmLabel: t("members.leave"),
        destructive: true,
      },
      onYes: () =>
        change(user.username, () => removeMember(project.id, user.username), () => {
          invalidate(keys.projects);
          if (!user.administrator) {
            void navigate("/");
          }
        }),
    });
  };

  const askTransfer = (member: ProjectMember): void => {
    const self = sorted.find((candidate) => candidate.username === user.username);
    const stepsDown = self?.directRole === "OWNER";
    // "Only the new owner can hand it back" holds only when nobody else keeps owning the project: another owner, or
    // the person themselves through the organization.
    const othersKeep = sorted.some((candidate) => candidate.username !== member.username && candidate.username !== user.username
      && candidate.role === "OWNER")
      || (self?.access ?? []).some((way) => way.source !== "DIRECT" && way.role === "OWNER");
    setQuestion({
      request: {
        title: t("members.transferTitle", { name: member.displayName, project: project.name }),
        consequence: t(stepsDown ? (othersKeep ? "members.transferConsequenceShared" : "members.transferConsequence") : "members.transferConsequenceOther",
          { name: member.displayName }),
        confirmLabel: t("members.transferConfirm", { name: member.displayName }),
        // The current owner cannot take it back, so a stray Enter must not hand it over.
        destructive: true,
      },
      onYes: () =>
        change(`owner:${member.username}`, async () => {
          await setMember(project.id, member.username, "OWNER");
          if (stepsDown) {
            await setMember(project.id, user.username, "ADMIN");
          }
        }, () => {
          invalidate(keys.projects);
          toastStore.show({ kind: "success", message: t("members.transferred", { name: member.displayName, project: project.name }) });
        }),
    });
  };

  const confirmRole = (): void => {
    if (pending === null) {
      return;
    }
    const { member, role: next } = pending;
    const self = member.username === user.username;
    setPending(null);
    // The question's button goes away with the question; the focus goes back to the role it asked about once the
    // select can take it again.
    refocus.current = `member-role-${member.username}`;
    change(member.username, () => setMember(project.id, member.username, next), () => {
      if (self) {
        invalidate(keys.projects);
      }
      toastStore.show({
        kind: "info",
        message: t("members.changed", { name: member.displayName, role: roleName(next) }),
        // Whoever gave up managing members cannot give the role back to themselves.
        ...(self && !hasRole(next, "ADMIN") ? {} : { action: { label: t("members.undo"), run: () => restore(member) } }),
      });
    });
  };

  const add = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    const name = chosen?.username ?? "";
    if (name === "") {
      setMissingName(true);
      document.getElementById("member-name")?.focus();
      return;
    }
    if (running !== null) {
      return;
    }
    const language = asksLanguage && suggestedLanguage !== "" ? suggestedLanguage : null;
    const suggestion = suggested.length > 0 ? { activities: suggested, language } : undefined;
    change("add", () => (suggestion === undefined ? setMember(project.id, name, role) : setMember(project.id, name, role, suggestion)), () => {
      setChosen(null);
      setSuggested([]);
      setSuggestedLanguage("");
      setSuggesting(false);
      toastStore.show({ kind: "success", message: t("members.added", { name: chosen?.displayName ?? name, role: roleName(role) }) });
    });
  };

  return (
    <PlacePage icon={Users} title={t("project.members")} purpose={t("members.intro")}>
      {canManage ? null : <ReadOnlyNote>{t("members.readOnly")}</ReadOnlyNote>}
      {failure === null ? null : <ErrorMessage error={failure} />}
      {removed === null ? null : (
        <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ui text-text-secondary" role="status">
          {t("members.recentlyRemoved", { name: removed.displayName })}
          <Button
            variant="secondary"
            size="sm"
            disabled={running !== null}
            disabledReason={busy}
            onClick={() => restore(removed)}
          >
            {t("members.addBack", { name: removed.displayName, role: roleName(removed.directRole ?? removed.role) })}
          </Button>
        </p>
      )}
      <Section title={t("members.listTitle")} count={members.data?.length}>
        {members.status === "loading" ? <Loading /> : null}
        {members.status === "error" ? (
          <ErrorMessage error={members.error} onRetry={() => invalidate(keys.members(project.id))} />
        ) : null}
        {members.data?.length === 0 ? <Empty title={t("members.none")} /> : null}
        {sorted.length > 0 ? (
          <PlainList>
            {sorted.map((member) => (
              <MemberRow
                key={member.username}
                project={project}
                member={member}
                self={member.username === user.username}
                canManage={canManage}
                isOwner={isOwner}
                busy={busy}
                pending={pending?.member.username === member.username ? pending.role : null}
                roleOptions={roleOptions}
                suggestion={canManage ? suggestionText(member) : null}
                access={accessWays(member, roleName, t)}
                opens={opens}
                organizationOwned={(project.organization ?? null) !== null}
                onRole={(next) => setPending(next === member.directRole ? null : { member, role: next })}
                onConfirmRole={confirmRole}
                onCancelRole={() => setPending(null)}
                onRemove={() => askRemove(member)}
                onLeave={askLeave}
                onTransfer={() => askTransfer(member)}
                onEnd={() => setEnding({
                  projectId: project.id,
                  projectName: project.name,
                  username: member.username,
                  displayName: member.displayName,
                  until: member.endsAt ?? null,
                })}
              />
            ))}
          </PlainList>
        ) : null}
      </Section>
      {canManage ? (
        <Section title={t("members.addTitle")} hint={t(user.administrator ? "members.addHintAdministrator" : "members.addHint")}>
          {user.administrator ? (
            // An administrator adds or invites someone new right from here, instead of being sent to find the place.
            <Link to="/server/people?add" className="inline-flex w-fit items-center gap-1.5 text-ui font-medium text-primary underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring">
              <UserPlus aria-hidden className="size-4" />
              {t("members.inviteNew")}
            </Link>
          ) : null}
          <form className="flex flex-wrap items-start gap-3" onSubmit={add} noValidate>
            <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1.5">
              <Label htmlFor="member-name" className="text-ui font-medium">
                {t("members.person")}
              </Label>
              <Combobox
                id="member-name"
                aria-invalid={missingName}
                aria-describedby={missingName ? nameError : undefined}
                placeholder={t("members.searchPlaceholder")}
                value={chosen?.username ?? null}
                options={personOptions}
                filter={() => true}
                emptyText={searchText}
                onQueryChange={search.onQueryChange}
                acceptTyped={(text) => (search.found?.length === 0 && LOGIN_NAME.test(text) ? text : null)}
                onValueChange={(value) => {
                  const person = personOptions.find((option) => option.value === value);
                  setChosen({ username: value, displayName: person?.label ?? value });
                  setMissingName(false);
                }}
              />
              {missingName ? (
                <p id={nameError} className="text-ui text-state-problem-text">
                  {t("members.enterName")}
                </p>
              ) : null}
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="member-role" className="text-ui font-medium">
                {t("members.role")}
              </Label>
              <Select
                id="member-role"
                className="h-9 min-w-40"
                value={role}
                onValueChange={(value) => setRole(value as Role)}
                options={roleOptions}
              />
            </div>
            <div className="flex flex-col gap-1.5">
              {/* Keeps the button on the fields' line, under their labels' height. */}
              <span aria-hidden className="text-ui select-none">&nbsp;</span>
              <Button type="submit" aria-busy={running === "add"}>
                {t("members.add")}
              </Button>
            </div>
            {activities.length > 0 ? (
              <div className="flex basis-full flex-col gap-2">
                <Button
                  type="button"
                  variant="tertiary"
                  size="sm"
                  className="self-start"
                  aria-expanded={suggesting}
                  aria-controls={suggestId}
                  onClick={() => setSuggesting(!suggesting)}
                >
                  {t("members.suggest")}
                  {suggesting ? <ChevronUp aria-hidden className="size-3.5" /> : <ChevronDown aria-hidden className="size-3.5" />}
                </Button>
                {suggesting ? (
                  <SuggestionFields
                    id={suggestId}
                    activities={activities}
                    languages={projectLanguages}
                    value={{ activities: suggested, language: suggestedLanguage }}
                    onChange={(next) => {
                      setSuggested(next.activities);
                      setSuggestedLanguage(next.language);
                    }}
                  />
                ) : null}
              </div>
            ) : null}
          </form>
        </Section>
      ) : null}
      <ProjectTeamsSection project={project} teams={teams} canManage={canManage} />
      <ProjectAgentsSection project={project} />
      <AgentPolicySection project={project} />
      <AccessEndDialog target={ending} onClose={() => setEnding(null)} />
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
    </PlacePage>
  );
}

/**
 * The properties of {@link MemberRow}.
 */
interface MemberRowProps {
  /** The project. */
  readonly project: Project;
  /** The member. */
  readonly member: ProjectMember;
  /** What the member was suggested to do, in words, or `null` to show nothing. */
  readonly suggestion: string | null;
  /** Where the member's access comes from besides their own membership, one line each, with where it is changed. */
  readonly access: readonly AccessWay[];
  /** Tells whether the user may open an organization's page, so an access line links to it. */
  readonly opens: (slug: string) => boolean;
  /** Whether the project belongs to an organization, whose owners own it, so a direct owner may leave. */
  readonly organizationOwned: boolean;
  /** Whether the member is the signed-in user. */
  readonly self: boolean;
  /** Whether the user may change members. */
  readonly canManage: boolean;
  /** Whether the user owns the project, and so may hand ownership over. */
  readonly isOwner: boolean;
  /** Why the controls cannot be used now, while another change runs; `undefined` when they can. */
  readonly busy: string | undefined;
  /** The role chosen and not yet confirmed, or `null`. */
  readonly pending: Role | null;
  /** The roles to choose from. */
  readonly roleOptions: SelectOption[];
  /** Called with the role the user chose. */
  readonly onRole: (role: Role) => void;
  /** Called when the user confirms the chosen role. */
  readonly onConfirmRole: () => void;
  /** Called when the user keeps the role. */
  readonly onCancelRole: () => void;
  /** Called to ask whether to remove the member. */
  readonly onRemove: () => void;
  /** Called to ask whether the user leaves the project. */
  readonly onLeave: () => void;
  /** Called to ask whether to hand the project over to the member. */
  readonly onTransfer: () => void;
  /** Called to set, change or remove the last day of the member's own membership. */
  readonly onEnd: () => void;
}

/**
 * One person: the avatar, the name with the login name under it, where their access comes from, the role, and what
 * the user may do with it.
 *
 * @remarks
 * The lines under the name are the place for everything that qualifies a person's access, such as a team it comes
 * through, which links to the team's organization, or the last day; each is one short sentence. Managing a member
 * (the last day, handing the project over, removing them) is in the row's menu; only the removal is red there, since
 * it is the one with a consequence.
 *
 * A chosen role opens a strip under the row that names the change and what follows from it; its confirming button
 * takes the focus, and Escape or Cancel gives it back to the role select. The question what the member can do here
 * opens their access panel under the row.
 *
 * @param props - the member, what the user may do and the callbacks
 * @returns the row
 */
function MemberRow({
  project,
  member,
  suggestion,
  access,
  opens,
  organizationOwned,
  self,
  canManage,
  isOwner,
  busy,
  pending,
  roleOptions,
  onRole,
  onConfirmRole,
  onCancelRole,
  onRemove,
  onLeave,
  onTransfer,
  onEnd,
}: MemberRowProps): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const confirmRef = useRef<HTMLButtonElement>(null);
  const strip = useId();
  const panel = useId();
  const [asking, setAsking] = useState(false);
  const asks = asksAbout(project.role, self);
  const selectId = `member-role-${member.username}`;
  const own = member.directRole;
  const owner = own === "OWNER";
  const editable = canManage && own !== null && !owner;
  const menu = editable && !self;
  const disabled = busy !== undefined;
  const roleName = (value: Role): string => t(`members.roleNames.${value}`);

  useEffect(() => {
    if (pending === null) {
      return undefined;
    }
    // The select hands the focus back to its trigger once its list has closed, which can be after this effect; the
    // strip takes it then, or at once when the trigger already has it.
    const take = (): void => confirmRef.current?.focus();
    const trigger = document.getElementById(selectId);
    const timers: number[] = [];
    const onTriggerFocus = (): void => void timers.push(window.setTimeout(take, 0));
    trigger?.addEventListener("focus", onTriggerFocus, { once: true });
    timers.push(window.setTimeout(take, 0));
    // Only the hand-back right after choosing counts; a later visit to the select keeps its focus.
    timers.push(window.setTimeout(() => trigger?.removeEventListener("focus", onTriggerFocus), 1000));
    return () => {
      trigger?.removeEventListener("focus", onTriggerFocus);
      timers.forEach((timer) => window.clearTimeout(timer));
    };
  }, [pending, selectId]);

  const cancel = (): void => {
    onCancelRole();
    document.getElementById(selectId)?.focus();
  };

  return (
    <li className="flex flex-col">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2 py-2.5">
        <div className="flex min-w-0 flex-1 basis-56 items-center gap-3">
          <Avatar person={member} className="size-8" />
          <div className="flex min-w-0 flex-col">
            <span className="truncate text-ui font-medium">
              {member.displayName}
              {self ? <span className="ml-1.5 font-normal text-text-secondary">{t("members.you")}</span> : null}
            </span>
            <span className="truncate text-caption text-muted-foreground">@{member.username}</span>
            {access.map((way) => (opens(way.organization) ? (
              <Link key={way.text} to={organizationPath(user.administrator, way.organization)}
                className="self-start rounded-[4px] text-caption text-pretty text-text-secondary underline decoration-foreground/25 underline-offset-2 outline-none hover:text-foreground hover:decoration-current focus-visible:ring-2 focus-visible:ring-ring">
                {way.text}
              </Link>
            ) : (
              <span key={way.text} className="text-caption text-pretty text-text-secondary">{way.text}</span>
            )))}
            {editable && member.role !== own ? (
              <span className="text-caption text-pretty text-text-secondary">{t("access.ownRole", { role: roleName(own) })}</span>
            ) : null}
            {suggestion === null ? null : <span className="text-caption text-pretty text-text-secondary">{suggestion}</span>}
            {member.endsAt === null || member.endsAt === undefined ? null : (
              <span className="inline-flex items-center gap-1 text-caption text-pretty text-state-outdated-text">
                <CalendarClock aria-hidden className="size-3.5 shrink-0" />
                {t("accessEnding.until", { day: dayName(member.endsAt, i18n.language) })}
              </span>
            )}
            {asks ? (
              <AccessToggle question={t("permissions.can.ask", { name: member.displayName })} open={asking} controls={panel} onToggle={() => setAsking(!asking)} />
            ) : null}
          </div>
        </div>
        <div className="ml-auto flex shrink-0 flex-wrap items-center justify-end gap-2">
          {editable ? (
            <Select
              id={selectId}
              className="h-8 w-40"
              aria-label={t("members.roleOf", { name: member.displayName })}
              value={pending ?? own}
              disabled={disabled}
              onValueChange={(value) => onRole(value as Role)}
              options={roleOptions}
            />
          ) : (
            <span className="px-2 text-ui text-text-secondary">{roleName(member.role)}</span>
          )}
          {self && own !== null && (!owner || organizationOwned) ? (
            <Button variant="tertiary" size="sm" disabled={disabled} disabledReason={busy} onClick={onLeave}>
              <LogOut aria-hidden className="size-3.5" />
              {t("members.leave")}
            </Button>
          ) : null}
          {menu ? (
            <DropdownMenu.Root>
              <DropdownMenu.Trigger asChild>
                <IconButton label={t("members.more", { name: member.displayName })} icon={<Ellipsis />} disabled={disabled} />
              </DropdownMenu.Trigger>
              <DropdownMenu.Content align="end">
                <DropdownMenu.Item onSelect={onEnd}>
                  {t(member.endsAt === null || member.endsAt === undefined ? "members.setEnd" : "members.changeEnd")}
                </DropdownMenu.Item>
                {isOwner ? <DropdownMenu.Item onSelect={onTransfer}>{t("members.transfer", { name: member.displayName })}</DropdownMenu.Item> : null}
                <DropdownMenu.Separator />
                <DropdownMenu.Item className="text-state-problem-text" onSelect={onRemove}>
                  {t("members.removeNamed", { name: member.displayName })}
                </DropdownMenu.Item>
              </DropdownMenu.Content>
            </DropdownMenu.Root>
          ) : null}
        </div>
      </div>
      {pending === null ? null : (
        <div
          role="group"
          aria-labelledby={strip}
          className="mb-2.5 flex flex-wrap items-center gap-x-4 gap-y-2 rounded-[8px] bg-foreground/[0.05] px-3 py-2.5"
          onKeyDown={(event) => {
            if (event.key === "Escape") {
              event.stopPropagation();
              cancel();
            }
          }}
        >
          <div id={strip} className="flex min-w-0 flex-1 basis-72 flex-col gap-0.5">
            <p className="text-ui font-medium text-pretty">
              {t("members.changeTitle", { name: member.displayName, from: roleName(own ?? member.role), to: roleName(pending) })}
            </p>
            <p className="text-ui text-pretty text-text-secondary">
              {t(`members.consequence.${consequenceOf(own ?? member.role, pending)}`, { name: member.displayName })}
              {self && !hasRole(pending, "ADMIN") ? ` ${t("members.selfLose")}` : ""}
            </p>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            <Button ref={confirmRef} variant="secondary" size="sm" onClick={onConfirmRole}>
              {t("members.changeConfirm")}
            </Button>
            <Button variant="tertiary" size="sm" onClick={cancel}>
              {t("common.cancel")}
            </Button>
          </div>
        </div>
      )}
      {asks && asking ? <PersonAccessPanel id={panel} project={project} member={member} canManage={canManage} /> : null}
    </li>
  );
}
