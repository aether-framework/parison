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
 * The organizations a person belongs to, and one organization's people, teams and projects.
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
  Input,
  Label,
  languageName,
  Loading,
  Select,
  type ComboboxOption,
  type ConfirmDialogRequest,
  type SelectOption,
} from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Building2, ChevronLeft, Ellipsis, FolderOpen, LogOut, Plus, UsersRound, X } from "lucide-react";
import { useId, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, Navigate, useNavigate, useParams } from "react-router";

import { ApiError, VERSION_CONFLICT } from "@/api/client";
import {
  addTeamMember,
  createOrganization,
  createTeam,
  deleteTeam,
  findOrganizationPeople,
  getOrganization,
  getOrganizationMembers,
  getOrganizationProjects,
  getOrganizations,
  getTeams,
  organizationKeys,
  removeOrganizationMember,
  removeTeamMember,
  setTeamSuggestion,
  setOrganizationMember,
  type Organization,
  type OrganizationMember,
  type OrganizationRole,
  type Team,
} from "@/api/organizations";
import { getModules, keys } from "@/api/parison";
import { getLanguages } from "@/api/profile";
import type { Role, UserReference } from "@/api/types";
import { SuggestionFields, suggestibleActivities, suggestionAsksLanguage, type SuggestionValue } from "@/components/SuggestionFields";
import { PaneNotFound } from "@/components/PaneNotFound";
import { invalidate, useResource } from "@/data/resource";
import { organizationPath } from "@/lib/organizationPaths";
import { LOGIN_NAME, SEARCH_FROM, usePeopleSearch } from "@/lib/peopleSearch";
import { Empty, PlacePage, PlainList, ReadOnlyNote, Section, useChange } from "@/routes/project/places/parts";
import { useProviderLabels } from "@/routes/providers/parts";
import { useUser } from "@/session/session";

/** Every organization role, from fewest to most rights. */
const ORGANIZATION_ROLES: readonly OrganizationRole[] = ["MEMBER", "OWNER"];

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
 * The page's scrolling frame inside the editor pane, which itself does not scroll.
 *
 * @param props - the page
 * @returns the frame
 */
function Scroll({ children }: { children: ReactNode }): ReactElement {
  return <div className="min-h-0 flex-1 overflow-y-auto">{children}</div>;
}

/**
 * Leads a server administrator who opens the personal address of the organizations (`/organizations`, from an old
 * link or a note) to the same page among the Server places, where they manage every organization; everyone else stays.
 *
 * @param props - the page to show everyone else
 * @returns the page, or a redirect
 */
export function OrganizationsEntry({ children }: { children: ReactNode }): ReactElement {
  const user = useUser();
  const { slug } = useParams();
  if (user.administrator) {
    return <Navigate to={organizationPath(true, slug)} replace />;
  }
  return <>{children}</>;
}

/**
 * The organizations the person belongs to, each with how many people, teams and projects it has; server
 * administrators see every one and create new ones here.
 *
 * @remarks
 * The question a person brings is "where do I belong, and what is in it?", so each row leads with the name, the
 * person's role there and the three counts that say how big it is. Creating an organization asks for its name and,
 * optionally, its short name; the server makes one from the name when it is left empty.
 *
 * @returns the screen
 */
export function OrganizationsScreen(): ReactElement {
  const { t } = useTranslation();
  const user = useUser();
  const navigate = useNavigate();
  const organizations = useResource(organizationKeys.all, getOrganizations);
  const { change, running, failure } = useChange(organizationKeys.all);
  const [name, setName] = useState("");
  const [slug, setSlug] = useState("");
  const [missingName, setMissingName] = useState(false);
  const nameError = useId();
  const slugHint = useId();

  const create = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    if (name.trim() === "") {
      setMissingName(true);
      document.getElementById("organization-name")?.focus();
      return;
    }
    let made: Organization | null = null;
    change("create", async () => {
      made = await createOrganization(name.trim(), slug.trim() === "" ? null : slug.trim());
    }, () => {
      const created = made;
      setName("");
      setSlug("");
      if (created !== null) {
        toastStore.show({ kind: "success", message: t("organizations.created", { name: created.name }) });
        void navigate(organizationPath(user.administrator, created.slug));
      }
    });
  };

  return (
    <Scroll>
      <PlacePage icon={Building2} title={t("organizations.title")} purpose={t("organizations.intro")}>
        <Section title={t("organizations.title")} count={organizations.data?.length}>
          {organizations.status === "loading" ? <Loading /> : null}
          {organizations.status === "error" ? (
            <ErrorMessage error={organizations.error} onRetry={() => invalidate(organizationKeys.all)} />
          ) : null}
          {organizations.data?.length === 0 ? (
            <Empty
              title={t("organizations.none")}
              hint={user.administrator ? t("organizations.noneAdmin") : t("organizations.noneMember")}
            />
          ) : null}
          {organizations.data !== undefined && organizations.data.length > 0 ? (
            <PlainList>
              {organizations.data.map((organization) => (
                <li key={organization.slug}>
                  <Link
                    to={organizationPath(user.administrator, organization.slug)}
                    className="-mx-2 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-[8px] px-2 py-2.5 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <Avatar person={{ displayName: organization.name, username: organization.slug }} className="size-8 rounded-[8px]" />
                    <span className="flex min-w-0 flex-1 basis-48 flex-col">
                      <span className="truncate text-ui font-medium">{organization.name}</span>
                      <span className="text-caption text-text-secondary">
                        {[
                          t("organizations.members", { count: organization.members }),
                          t("organizations.teams", { count: organization.teams }),
                          t("organizations.projects", { count: organization.projects }),
                        ].join(" · ")}
                      </span>
                    </span>
                    {organization.role === null ? null : (
                      <span className="text-ui text-text-secondary">{t(`organizations.roleNames.${organization.role}`)}</span>
                    )}
                  </Link>
                </li>
              ))}
            </PlainList>
          ) : null}
        </Section>
        {user.administrator ? (
          <Section title={t("organizations.create")}>
            <form className="flex flex-wrap items-start gap-3" onSubmit={create} noValidate>
              <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1.5">
                <Label htmlFor="organization-name" className="text-ui font-medium">{t("organizations.name")}</Label>
                <Input
                  id="organization-name"
                  autoComplete="organization"
                  className="h-9 text-ui"
                  value={name}
                  aria-invalid={missingName}
                  aria-describedby={missingName ? nameError : undefined}
                  onChange={(event) => {
                    setName(event.target.value);
                    setMissingName(false);
                  }}
                />
                {missingName ? <p id={nameError} className="text-ui text-state-problem-text">{t("organizations.enterOrganizationName")}</p> : null}
              </div>
              <div className="flex min-w-0 flex-1 basis-48 flex-col gap-1.5">
                <Label htmlFor="organization-slug" className="text-ui font-medium">{t("organizations.slug")}</Label>
                <Input
                  id="organization-slug"
                  autoComplete="off"
                  spellCheck={false}
                  className="h-9 font-mono text-ui"
                  value={slug}
                  aria-describedby={slugHint}
                  onChange={(event) => setSlug(event.target.value.toLowerCase())}
                />
                <p id={slugHint} className="text-caption text-pretty text-text-secondary">{t("organizations.slugHint")}</p>
              </div>
              <div className="flex flex-col gap-1.5">
                <span aria-hidden className="text-ui select-none">&nbsp;</span>
                <Button type="submit" aria-busy={running === "create"}>
                  <Plus aria-hidden />
                  {t("organizations.createButton")}
                </Button>
              </div>
            </form>
            {failure === null ? null : <ErrorMessage error={failure} />}
          </Section>
        ) : null}
      </PlacePage>
    </Scroll>
  );
}

/**
 * One organization: who belongs to it, its teams with who is in them and what they work on, and its projects.
 *
 * @remarks
 * The page answers an owner's question, "who works in our studio and on what?": people first with the teams they are
 * in, then each team with its people, the projects it works on and the provider groups that fill it, then the
 * projects. Owners add people by login name, change roles, create and delete teams and put people into teams; every
 * removal is confirmed with what the person loses. Members see the same page without the controls and may leave.
 *
 * @returns the screen
 */
export function OrganizationScreen(): ReactElement {
  const { t } = useTranslation();
  const user = useUser();
  const slug = useParams().slug ?? "";
  const organization = useResource(organizationKeys.one(slug), () => getOrganization(slug));

  if (organization.status === "loading") {
    return <Loading pane />;
  }
  if (organization.status === "error") {
    if (organization.error instanceof ApiError && organization.error.status === 404) {
      return <PaneNotFound message={t("organizations.notFound")} to={organizationPath(user.administrator)} linkLabel={t("organizations.back")} />;
    }
    return <ErrorMessage error={organization.error} onRetry={() => invalidate(organizationKeys.one(slug))} />;
  }
  return <OrganizationPage organization={organization.data} />;
}

/**
 * The page of a loaded organization.
 *
 * @param props - the organization
 * @returns the page
 */
function OrganizationPage({ organization }: { organization: Organization }): ReactElement {
  const { t } = useTranslation();
  const user = useUser();
  const slug = organization.slug;
  const manages = organization.role === "OWNER" || (organization.role === null && user.administrator);
  const members = useResource(organizationKeys.members(slug), () => getOrganizationMembers(slug));
  const teams = useResource(organizationKeys.teams(slug), () => getTeams(slug));
  const projects = useResource(organizationKeys.projects(slug), () => getOrganizationProjects(slug));
  const { change, running, failure } = useChange(organizationKeys.one(slug));
  const [question, setQuestion] = useState<Question | null>(null);
  const busy = running === null ? undefined : t("organizations.busy");
  const roleName = (role: OrganizationRole): string => t(`organizations.roleNames.${role}`);
  const purpose = [
    organization.role === null ? null : t("organizations.youAre", { role: roleName(organization.role) }),
    t("organizations.members", { count: organization.members }),
    t("organizations.teams", { count: organization.teams }),
    t("organizations.projects", { count: organization.projects }),
  ].filter((part) => part !== null).join(" · ");

  const ask = (next: Question): void => setQuestion(next);

  return (
    <Scroll>
      <PlacePage
        icon={Building2}
        title={organization.name}
        purpose={purpose}
        action={
          <Button asChild variant="tertiary" size="sm">
            <Link to={organizationPath(user.administrator)}>
              <ChevronLeft aria-hidden className="size-3.5" />
              {t("organizations.back")}
            </Link>
          </Button>
        }
      >
        {manages ? null : <ReadOnlyNote>{t("organizations.readOnly", { organization: organization.name })}</ReadOnlyNote>}
        {failure === null ? null : <ErrorMessage error={failure} />}
        <PeopleSection
          organization={organization}
          members={members.data}
          loading={members.status === "loading"}
          error={members.status === "error" ? members.error : null}
          manages={manages}
          busy={busy}
          running={running}
          change={change}
          ask={ask}
        />
        <TeamsSection
          organization={organization}
          teams={teams.data}
          members={members.data ?? []}
          loading={teams.status === "loading"}
          error={teams.status === "error" ? teams.error : null}
          manages={manages}
          busy={busy}
          running={running}
          change={change}
          ask={ask}
        />
        <Section title={t("organizations.projectsTitle")} count={projects.data?.length} hint={t("organizations.projectsHint", { organization: organization.name })}>
          {projects.status === "loading" ? <Loading /> : null}
          {projects.status === "error" ? <ErrorMessage error={projects.error} onRetry={() => invalidate(organizationKeys.projects(slug))} /> : null}
          {projects.data?.length === 0 ? (
            <Empty
              title={t("organizations.projectsNone", { organization: organization.name })}
              hint={manages ? t("organizations.projectsNoneOwner") : t("organizations.projectsNoneMember", { organization: organization.name })}
            />
          ) : null}
          {projects.data !== undefined && projects.data.length > 0 ? (
            <PlainList>
              {projects.data.map((project) => (
                <li key={project.id}>
                  <Link
                    to={`/projects/${project.id}`}
                    className="-mx-2 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-[8px] px-2 py-2.5 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <FolderOpen aria-hidden className="size-4 shrink-0 text-text-secondary" />
                    <span className="min-w-0 flex-1 basis-48 truncate text-ui font-medium">{project.name}</span>
                    <span className="text-ui text-text-secondary">{t("organizations.asRole", { role: t(`members.roleNames.${project.role}`) })}</span>
                  </Link>
                </li>
              ))}
            </PlainList>
          ) : null}
        </Section>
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
    </Scroll>
  );
}

/**
 * What the sections of an organization page share: the organization, whether the user manages it, and the change
 * runner of the page.
 */
interface SectionProps {
  /** The organization. */
  readonly organization: Organization;
  /** Whether the user manages it. */
  readonly manages: boolean;
  /** Why the controls cannot be used now, while another change runs; `undefined` when they can. */
  readonly busy: string | undefined;
  /** The key of the change running, or `null`. */
  readonly running: string | null;
  /** Runs a change and refreshes the organization. */
  readonly change: (key: string, action: () => Promise<unknown>, after?: () => void) => void;
  /** Asks a question in the page's confirm dialog. */
  readonly ask: (question: Question) => void;
  /** Whether the section's data is still loading. */
  readonly loading: boolean;
  /** Why the section's data could not be loaded, or `null`. */
  readonly error: unknown;
}

/**
 * The people of an organization, with their role and teams, and for owners the way to add, change and remove them.
 *
 * @param props - the organization, its members and the page's change runner
 * @returns the section
 */
function PeopleSection({
  organization,
  members,
  manages,
  busy,
  running,
  change,
  ask,
  loading,
  error,
}: SectionProps & { readonly members: readonly OrganizationMember[] | undefined }): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const navigate = useNavigate();
  const [chosen, setChosen] = useState<UserReference | null>(null);
  const [role, setRole] = useState<OrganizationRole>("MEMBER");
  const [missingName, setMissingName] = useState(false);
  const nameError = useId();
  const slug = organization.slug;
  const roleName = (value: OrganizationRole): string => t(`organizations.roleNames.${value}`);
  const options: SelectOption[] = ORGANIZATION_ROLES.map((value) => ({
    value,
    label: roleName(value),
    description: t(`organizations.roleHints.${value}`),
  }));
  const list = new Intl.ListFormat(i18n.language, { type: "conjunction" });
  const search = usePeopleSearch(slug, (query, signal) => findOrganizationPeople(slug, query, signal), manages);
  // Members stay in the answer, so a person who belongs already is shown as such instead of seeming missing.
  const personOptions: ComboboxOption[] = [...(search.found ?? []), ...(chosen === null ? [] : [{ ...chosen, member: false, invited: false }])]
    .filter((person, index, all) => all.findIndex((other) => other.username === person.username) === index)
    .map((person) => ({
      value: person.username,
      label: person.displayName,
      description: person.member ? t("organizations.foundMember", { username: person.username }) : `@${person.username}`,
      disabled: person.member,
    }));
  const searchText = [...search.typed.trim()].length < SEARCH_FROM ? t("members.searchMore")
    : search.failed === "busy" ? t("members.searchBusy")
      : search.failed === "error" ? t("members.searchFailed")
        : search.found === null ? t("members.searching") : t("organizations.searchNobody");

  const add = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    if (chosen === null) {
      setMissingName(true);
      document.getElementById("organization-member")?.focus();
      return;
    }
    const person = chosen;
    change("add", () => setOrganizationMember(slug, person.username, role), () => {
      setChosen(null);
      toastStore.show({ kind: "success", message: t("organizations.added", { name: person.displayName, organization: organization.name }) });
    });
  };

  const askRemove = (member: OrganizationMember): void => {
    const self = member.username === user.username;
    ask({
      request: {
        title: self ? t("organizations.leaveTitle", { organization: organization.name }) : t("organizations.removeTitle", { name: member.displayName, organization: organization.name }),
        consequence: self ? t("organizations.leaveText", { organization: organization.name }) : t("organizations.removeConsequence", { name: member.displayName, organization: organization.name }),
        confirmLabel: self ? t("organizations.leave") : t("organizations.removeConfirm", { name: member.displayName }),
        destructive: true,
      },
      onYes: () =>
        change(`member:${member.username}`, () => removeOrganizationMember(slug, member.username), () => {
          if (self) {
            invalidate(organizationKeys.all);
            invalidate(keys.projects);
            toastStore.show({ kind: "info", message: t("organizations.left", { organization: organization.name }) });
            if (!user.administrator) {
              void navigate("/organizations");
            }
            return;
          }
          invalidate(keys.projects);
          toastStore.show({ kind: "info", message: t("organizations.removed", { name: member.displayName, organization: organization.name }) });
        }),
    });
  };

  return (
    <Section title={t("organizations.peopleTitle")} count={members?.length} hint={t("organizations.peopleHint", { organization: organization.name })}>
      {manages ? (
        <form className="flex flex-wrap items-start gap-3" onSubmit={add} noValidate aria-label={t("organizations.addPerson")}>
          <div className="flex min-w-0 flex-1 basis-56 flex-col gap-1.5">
            <Label htmlFor="organization-member" className="text-ui font-medium">{t("organizations.person")}</Label>
            <Combobox
              id="organization-member"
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
            {missingName ? <p id={nameError} className="text-ui text-state-problem-text">{t("organizations.enterName")}</p> : (
              <p className="text-caption text-text-secondary">{t("organizations.addPersonHint")}</p>
            )}
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="organization-member-role" className="text-ui font-medium">{t("organizations.role")}</Label>
            <Select id="organization-member-role" className="h-9 min-w-40" value={role} onValueChange={(value) => setRole(value as OrganizationRole)} options={options} />
          </div>
          <div className="flex flex-col gap-1.5">
            <span aria-hidden className="text-ui select-none">&nbsp;</span>
            <Button type="submit" variant="secondary" aria-busy={running === "add"}>{t("organizations.add")}</Button>
          </div>
        </form>
      ) : null}
      {loading ? <Loading /> : null}
      {error === null ? null : <ErrorMessage error={error} onRetry={() => invalidate(organizationKeys.members(slug))} />}
      {members !== undefined && members.length > 0 ? (
        <PlainList>
          {members.map((member) => {
            const self = member.username === user.username;
            return (
              <li key={member.username} className="flex flex-wrap items-center gap-x-3 gap-y-2 py-2.5">
                <div className="flex min-w-0 flex-1 basis-56 items-center gap-3">
                  <Avatar person={member} className="size-8" />
                  <div className="flex min-w-0 flex-col">
                    <span className="truncate text-ui font-medium">
                      {member.displayName}
                      {self ? <span className="ml-1.5 font-normal text-text-secondary">{t("organizations.you")}</span> : null}
                    </span>
                    <span className="truncate text-caption text-muted-foreground">@{member.username}</span>
                    <span className="text-caption text-pretty text-text-secondary">
                      {member.teams.length === 0 ? t("organizations.noTeams") : t("organizations.inTeams", { teams: list.format(member.teams.map((team) => team.name)) })}
                    </span>
                  </div>
                </div>
                <div className="ml-auto flex shrink-0 flex-wrap items-center justify-end gap-2">
                  {manages ? (
                    <Select
                      className="h-8 w-40"
                      aria-label={t("organizations.roleOf", { name: member.displayName, organization: organization.name })}
                      value={member.role}
                      disabled={busy !== undefined}
                      onValueChange={(value) => {
                        const next = value as OrganizationRole;
                        if (next !== member.role) {
                          change(`member:${member.username}`, () => setOrganizationMember(slug, member.username, next), () => {
                            invalidate(keys.projects);
                            toastStore.show({
                              kind: "info",
                              message: t("organizations.roleChanged", { name: member.displayName, role: roleName(next), organization: organization.name }),
                            });
                          });
                        }
                      }}
                      options={options}
                    />
                  ) : (
                    <span className="px-2 text-ui text-text-secondary">{roleName(member.role)}</span>
                  )}
                  {/* One width for the row's action, so the role selects of every row line up. */}
                  <span className="flex min-w-24 justify-end">
                    {self ? (
                      <Button variant="tertiary" size="sm" disabled={busy !== undefined} disabledReason={busy} onClick={() => askRemove(member)}>
                        <LogOut aria-hidden className="size-3.5" />
                        {t("organizations.leave")}
                      </Button>
                    ) : manages ? (
                      <Button variant="destructive-inline" size="sm" disabled={busy !== undefined} disabledReason={busy} onClick={() => askRemove(member)}
                        aria-label={t("organizations.removeNamed", { name: member.displayName, organization: organization.name })}>
                        {t("organizations.remove")}
                      </Button>
                    ) : null}
                  </span>
                </div>
              </li>
            );
          })}
        </PlainList>
      ) : null}
    </Section>
  );
}

/**
 * The teams of an organization, each with its people, the projects it works on and the groups that fill it; for owners
 * the way to create and delete teams and to put people in and out.
 *
 * @param props - the organization, its teams and members and the page's change runner
 * @returns the section
 */
function TeamsSection({
  organization,
  teams,
  members,
  manages,
  busy,
  running,
  change,
  ask,
  loading,
  error,
}: SectionProps & { readonly teams: readonly Team[] | undefined; readonly members: readonly OrganizationMember[] }): ReactElement {
  const { t } = useTranslation();
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [creating, setCreating] = useState(false);
  const formId = useId();
  const slug = organization.slug;

  const create = (event: FormEvent<HTMLFormElement>): void => {
    event.preventDefault();
    if (name.trim() === "") {
      document.getElementById(`${formId}-name`)?.focus();
      return;
    }
    const team = name.trim();
    change("team", () => createTeam(slug, team, description.trim() === "" ? null : description.trim()), () => {
      setName("");
      setDescription("");
      setCreating(false);
      toastStore.show({ kind: "success", message: t("organizations.teamCreated", { team }) });
    });
  };

  return (
    <Section
      title={t("organizations.teamsTitle")}
      count={teams?.length}
      hint={t("organizations.teamsHint", { organization: organization.name })}
    >
      {loading ? <Loading /> : null}
      {error === null ? null : <ErrorMessage error={error} onRetry={() => invalidate(organizationKeys.teams(slug))} />}
      {teams?.length === 0 ? <Empty title={t("organizations.teamsNone")} hint={t("organizations.teamsNoneHint")} /> : null}
      {teams !== undefined && teams.length > 0 ? (
        <ul className="flex flex-col gap-6">
          {teams.map((team) => (
            <TeamBlock
              key={team.id}
              organization={organization}
              team={team}
              members={members}
              manages={manages}
              busy={busy}
              running={running}
              change={change}
              ask={ask}
              loading={false}
              error={null}
            />
          ))}
        </ul>
      ) : null}
      {manages ? (
        creating ? (
          <form id={formId} className="flex flex-wrap items-start gap-3 rounded-[10px] bg-foreground/[0.04] p-3" onSubmit={create} noValidate aria-label={t("organizations.newTeam")}>
            <div className="flex min-w-0 flex-1 basis-48 flex-col gap-1.5">
              <Label htmlFor={`${formId}-name`} className="text-ui font-medium">{t("organizations.teamName")}</Label>
              <Input id={`${formId}-name`} autoFocus autoComplete="off" className="h-9 text-ui" value={name} onChange={(event) => setName(event.target.value)} />
            </div>
            <div className="flex min-w-0 flex-[2] basis-64 flex-col gap-1.5">
              <Label htmlFor={`${formId}-description`} className="text-ui font-medium">{t("organizations.teamDescription")}</Label>
              <Input id={`${formId}-description`} autoComplete="off" className="h-9 text-ui" value={description} onChange={(event) => setDescription(event.target.value)} />
            </div>
            <div className="flex items-center gap-2 self-end">
              <Button type="submit" variant="secondary" aria-busy={running === "team"}>{t("organizations.createTeam")}</Button>
              <Button type="button" variant="tertiary" onClick={() => setCreating(false)}>{t("common.cancel")}</Button>
            </div>
          </form>
        ) : (
          <Button variant="tertiary" size="sm" className="self-start" onClick={() => setCreating(true)}>
            <Plus aria-hidden className="size-3.5" />
            {t("organizations.newTeam")}
          </Button>
        )
      ) : null}
    </Section>
  );
}

/**
 * One team: its name and what it does, the people in it (with where a membership comes from), what it works on, and
 * the groups that fill it.
 *
 * @param props - the team, the organization's members to add from, and the page's change runner
 * @returns the team's block
 */
function TeamBlock({
  organization,
  team,
  members,
  manages,
  busy,
  change,
  ask,
}: SectionProps & { readonly team: Team; readonly members: readonly OrganizationMember[] }): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const headingId = useId();

  const slug = organization.slug;
  const outside = members.filter((member) => !team.members.some((inTeam) => inTeam.username === member.username));

  const list = new Intl.ListFormat(i18n.language, { type: "conjunction" });
  const roleName = (role: Role): string => t(`members.roleNames.${role}`);
  const providerLabel = useProviderLabels();

  const askDelete = (): void =>
    ask({
      request: {
        title: t("organizations.deleteTeamTitle", { team: team.name }),
        consequence: t("organizations.deleteTeamConsequence", { organization: organization.name }),
        confirmLabel: t("organizations.deleteTeamConfirm", { team: team.name }),
        destructive: true,
      },
      onYes: () =>
        change(`team:${team.id}`, () => deleteTeam(slug, team.id), () => {
          invalidate(keys.projects);
          toastStore.show({ kind: "info", message: t("organizations.teamDeleted", { team: team.name }) });
        }),
    });

  const add = (username: string): void => {
    const person = outside.find((member) => member.username === username);
    if (person === undefined) {
      return;
    }
    change(`team:${team.id}`, () => addTeamMember(slug, team.id, person.username), () => {
      invalidate(keys.projects);
      toastStore.show({
        kind: "success",
        message: t("organizations.addedToTeam", { name: person.displayName, team: team.name }),
        action: { label: t("access.undo"), run: () => change(`team:${team.id}`, () => removeTeamMember(slug, team.id, person.username)) },
      });
    });
  };

  const [suggesting, setSuggesting] = useState(false);
  const [suggestion, setSuggestion] = useState<SuggestionValue>({ activities: [], language: "" });
  const modules = useResource(suggesting || team.suggestion !== undefined ? keys.modules : null, getModules);
  // A team works on several projects, so a language can be suggested from any of theirs.
  const teamLanguages = useResource(suggesting ? `teams/${team.id}/languages` : null, () =>
    Promise.all(team.projects.map((project) => getLanguages(project.id).then((overview) => overview.languages, () => ({ source: null, languages: [] as readonly string[] })))));
  const activities = suggestibleActivities(modules.data, null, i18n.language);
  // Work done per language is done in a translation: a project's source is offered only where another project
  // translates into it.
  const languages = [...new Set((teamLanguages.data ?? []).flatMap((each) => each.languages.filter((tag) => tag !== each.source)))];
  const suggestionId = useId();

  const editSuggestion = (): void => {
    setSuggestion({ activities: team.suggestion?.activities ?? [], language: team.suggestion?.language ?? "" });
    setSuggesting(true);
  };
  const saveSuggestion = (next: SuggestionValue): void => {
    const chosen = activities.filter((activity) => next.activities.includes(activity.value)).map((activity) => activity.value);
    const language = suggestionAsksLanguage(activities, languages, chosen) && next.language !== "" ? next.language : null;
    // Two owners may edit at once; the later save is refused with the team as it is now, so nothing is overwritten.
    const save = (): Promise<Team> => setTeamSuggestion(slug, team.id, { activities: chosen, language }, team.version).catch((error: unknown) => {
      if (error instanceof ApiError && error.type === VERSION_CONFLICT) {
        invalidate(organizationKeys.teams(slug));
        throw new Error(t("organizations.suggestionConflict", { team: team.name }));
      }
      throw error;
    });
    change(`team:${team.id}`, save, () => {
      setSuggesting(false);
      toastStore.show({
        kind: "success",
        message: t(chosen.length === 0 && language === null ? "organizations.suggestionRemoved" : "organizations.suggestionSaved", { team: team.name }),
      });
    });
  };
  const suggested = team.suggestion === undefined ? null : (() => {
    const names = list.format(team.suggestion.activities.map((value) => activities.find((activity) => activity.value === value)?.label ?? value));
    return team.suggestion.language === null
      ? t("organizations.teamSuggests", { what: names })
      : t("organizations.teamSuggestsIn", { what: names, language: languageName(team.suggestion.language, i18n.language) });
  })();

  const remove = (username: string, displayName: string): void =>
    change(`team:${team.id}`, () => removeTeamMember(slug, team.id, username), () => {
      invalidate(keys.projects);
      toastStore.show({
        kind: "info",
        message: t("organizations.removedFromTeam", { name: displayName, team: team.name }),
        action: { label: t("access.undo"), run: () => change(`team:${team.id}`, () => addTeamMember(slug, team.id, username)) },
      });
    });

  return (
    <li aria-labelledby={headingId} className="flex flex-col gap-2">
      <div className="flex items-start gap-3">
        <span aria-hidden className="inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-foreground/[0.07] text-text-secondary">
          <UsersRound className="size-4" />
        </span>
        <div className="flex min-w-0 flex-1 flex-col">
          <h3 id={headingId} className="text-ui font-semibold">{team.name}</h3>
          {team.description === null ? null : <p className="text-ui text-pretty text-text-secondary">{team.description}</p>}
          <p className="text-caption text-pretty text-text-secondary">
            {team.projects.length === 0
              ? t("organizations.worksOnNothing")
              : t("organizations.worksOn", {
                projects: list.format(team.projects.map((project) => t("organizations.projectRole", { project: project.name, role: roleName(project.role) }))),
              })}
          </p>
          {suggested === null ? null : <p className="text-caption text-pretty text-text-secondary">{suggested}</p>}
          {team.groups.length === 0 ? null : (
            <p className="text-caption text-pretty text-text-secondary">
              {t("organizations.joinsFrom", {
                groups: list.format(team.groups.map((group) => t("organizations.providerGroup", { provider: providerLabel(group.provider), group: group.group }))),
              })}
            </p>
          )}
        </div>
        {manages ? (
          <DropdownMenu.Root>
            <DropdownMenu.Trigger asChild>
              <IconButton label={t("organizations.teamMore", { team: team.name })} icon={<Ellipsis />} disabled={busy !== undefined} />
            </DropdownMenu.Trigger>
            <DropdownMenu.Content align="end">
              <DropdownMenu.Item onSelect={editSuggestion}>
                {t(team.suggestion === undefined ? "organizations.suggestForTeam" : "organizations.changeTeamSuggestion")}
              </DropdownMenu.Item>
              <DropdownMenu.Item onSelect={askDelete}>{t("organizations.deleteTeam")}</DropdownMenu.Item>
            </DropdownMenu.Content>
          </DropdownMenu.Root>
        ) : null}
      </div>
      {manages && suggesting ? (
        <form
          className="ms-11 flex flex-col gap-2"
          aria-label={t("organizations.suggestForTeam")}
          onSubmit={(event) => {
            event.preventDefault();
            saveSuggestion(suggestion);
          }}
        >
          <SuggestionFields
            id={suggestionId}
            activities={activities}
            languages={languages}
            value={suggestion}
            onChange={setSuggestion}
            hint={t("organizations.teamSuggestHint")}
          />
          <div className="flex flex-wrap gap-2">
            <Button type="submit" variant="secondary" size="sm" aria-busy={busy === `team:${team.id}`} disabled={busy !== undefined}>
              {t("organizations.saveSuggestion")}
            </Button>
            {team.suggestion === undefined ? null : (
              <Button type="button" variant="tertiary" size="sm" disabled={busy !== undefined} onClick={() => saveSuggestion({ activities: [], language: "" })}>
                {t("organizations.removeSuggestion")}
              </Button>
            )}
            <Button type="button" variant="tertiary" size="sm" onClick={() => setSuggesting(false)}>
              {t("common.cancel")}
            </Button>
          </div>
        </form>
      ) : null}
      <div className="ms-11 flex flex-wrap items-center gap-2">
        {team.members.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("organizations.teamEmpty")}</p>
        ) : (
          <ul className="contents">
            {team.members.map((member) => {
              const self = member.username === user.username;
              const source = member.provider === null || member.group === null
                ? null
                : t("organizations.fromProvider", { provider: providerLabel(member.provider), group: member.group });
              return (
                <li key={member.username} className="flex items-center gap-2 rounded-full bg-foreground/[0.05] py-1 ps-1 pe-1.5">
                  <Avatar person={member} className="size-6" />
                  <span className="flex flex-col leading-tight">
                    <span className="text-ui">{member.displayName}</span>
                    {source === null ? null : <span className="text-caption text-text-secondary">{source}</span>}
                  </span>
                  {manages || self ? (
                    <IconButton
                      label={t("organizations.removeFromTeam", { name: member.displayName, team: team.name })}
                      icon={<X />}
                      className="size-6"
                      disabled={busy !== undefined}
                      onClick={() => remove(member.username, member.displayName)}
                    />
                  ) : null}
                </li>
              );
            })}
          </ul>
        )}
        {manages && outside.length > 0 ? (
          <Select
            className="h-8 w-48 rounded-full border-dashed"
            aria-label={t("organizations.addToTeam", { team: team.name })}
            placeholder={t("organizations.addSomeone")}
            value=""
            disabled={busy !== undefined}
            onValueChange={add}
            options={outside.map((member) => ({
              value: member.username,
              label: member.displayName,
              description: member.teams.length === 0
                ? t("organizations.noTeams")
                : t("organizations.inTeams", { teams: list.format(member.teams.map((other) => other.name)) }),
            }))}
          />
        ) : null}
      </div>
    </li>
  );
}
