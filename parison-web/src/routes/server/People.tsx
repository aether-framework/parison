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

import {
  absoluteTime,
  Avatar,
  Button,
  Checkbox,
  cn,
  ConfirmDialog,
  Dialog,
  DropdownMenu,
  ErrorMessage,
  IconButton,
  Input,
  Label,
  languageName,
  Loading,
  relativeTime,
  Select,
  type ConfirmDialogRequest,
} from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { Ban, CalendarClock, ChevronDown, ChevronUp, Ellipsis, History, Hourglass, Info, KeyRound, Search, ShieldCheck, Users, type LucideIcon } from "lucide-react";
import { useEffect, useId, useRef, useState, type FormEvent, type ReactElement, type ReactNode } from "react";
import { useTranslation } from "react-i18next";
import { Link, useLocation, useNavigate } from "react-router";

import {
  addPerson,
  adminKeys,
  createPersonLink,
  deletePerson,
  getPeople,
  getServerSettings,
  removePerson,
  updateUser,
  type Person,
  type PersonLink,
} from "@/api/admin";
import { getOrganizations, getTeams, organizationKeys, type OrganizationRole } from "@/api/organizations";
import { getModules, getProjects, keys } from "@/api/parison";
import { getLanguages, profileKeys } from "@/api/profile";
import { removeSecondFactor } from "@/api/security";
import { ROLES, type Role } from "@/api/types";
import { CopyField } from "@/components/CopyField";
import { SuggestionFields, suggestibleActivities, suggestionAsksLanguage, type SuggestionValue } from "@/components/SuggestionFields";
import { useNow } from "@/editor/hooks";
import { invalidate, useResource } from "@/data/resource";
import { Empty, PlacePage, PlainList, useChange } from "@/routes/project/places/parts";
import { shownFailure, useConfirmIdentity } from "@/routes/account/security/ConfirmIdentity";
import { useUser } from "@/session/session";

/** A person counts as quiet when they have not signed in for this long. */
const QUIET_MS = 30 * 24 * 60 * 60 * 1000;

/** The languages an invitation can be written in. */
const LANGUAGES = ["en", "de", "ja"] as const;

/** The questions the list answers, in the order of the filter. */
const FILTERS = ["everyone", "invited", "quiet", "ending", "removed"] as const;

/** One question the list answers. */
type Filter = (typeof FILTERS)[number];

/**
 * Tells whether a person belongs to the answer of a question.
 *
 * @param person - the person
 * @param filter - the question
 * @param now - the time now, in milliseconds
 * @returns whether the person is listed
 */
export function matches(person: Person, filter: Filter, now: number): boolean {
  switch (filter) {
    case "everyone":
      return true;
    case "invited":
      return person.state === "INVITED";
    case "quiet": {
      const seen = person.lastSignInAt ?? person.createdAt;
      return person.state === "ACTIVE" && now - new Date(seen).getTime() > QUIET_MS;
    }
    case "ending":
      return person.state !== "DISABLED" && person.projects.some((project) => project.accessUntil !== null);
    case "removed":
      return person.state === "DISABLED";
  }
}

/**
 * Folds a text for searching: lower case, without accents.
 *
 * @param text - the text
 * @returns the folded text
 */
function fold(text: string): string {
  return text.normalize("NFKD").replace(/\p{M}+/gu, "").toLowerCase();
}

/**
 * Tells whether a person matches what the administrator typed into the search: a part of their name, login name or
 * email address.
 *
 * @param person - the person
 * @param query - the typed text; an empty one matches everybody
 * @returns whether the person is listed
 */
export function found(person: Person, query: string): boolean {
  const wanted = fold(query.trim());
  if (wanted === "") {
    return true;
  }
  return [person.displayName, person.username, person.email ?? ""].some((text) => fold(text).includes(wanted));
}

/**
 * Tells whether a person can be removed together with others: an active account removed from the server, or an
 * invitation canceled; never the administrator themselves, and nobody removed already.
 *
 * @param person - the person
 * @param self - the signed-in administrator's login name
 * @returns whether the person can be selected
 */
export function removable(person: Person, self: string): boolean {
  return person.username !== self && person.state !== "DISABLED";
}

/**
 * Turns a display name into the login name the server would derive from it: Latin letters and digits in lower case,
 * every other run a dot.
 *
 * @param name - the display name
 * @returns the login name, or an empty text when the name has no Latin letters or digits
 */
export function loginNameOf(name: string): string {
  return name.normalize("NFKD").replace(/\p{M}+/gu, "").toLowerCase().replace(/ß/g, "ss")
    .replace(/[^a-z0-9]+/g, ".").replace(/^\.+|\.+$/g, "").slice(0, 32).replace(/\.+$/, "");
}

/**
 * Writes a calendar day, `YYYY-MM-DD`, in the interface language.
 *
 * @param day - the day
 * @param language - the interface language
 * @returns the day in words, such as "Dec 31, 2026"
 */
export function dayName(day: string, language: string): string {
  return new Intl.DateTimeFormat(language, { dateStyle: "medium", timeZone: "UTC" }).format(new Date(`${day}T00:00:00Z`));
}

/** A membership counts as ending soon when its last day is this close. */
const SOON_MS = 14 * 24 * 60 * 60 * 1000;

/**
 * Tells whether a last day is close.
 *
 * @param day - the last day, `YYYY-MM-DD`
 * @param now - the time now, in milliseconds
 * @returns whether the day is within the next 14 days
 */
function endsSoon(day: string, now: number): boolean {
  return new Date(`${day}T23:59:59Z`).getTime() - now < SOON_MS;
}

/**
 * Ranks a person by how much they need the administrator: a dead invitation first, then access ending soon, then
 * waiting to join, then everyone else, the removed last.
 *
 * @param person - the person
 * @param now - the time now, in milliseconds
 * @returns the rank, lower first
 */
export function needOf(person: Person, now: number): number {
  if (person.state === "INVITED" && (person.invitation === null || person.invitation.expired)) {
    return 0;
  }
  if (person.state !== "DISABLED" && person.projects.some((project) => project.accessUntil !== null && endsSoon(project.accessUntil, now))) {
    return 1;
  }
  if (person.state === "INVITED") {
    return 2;
  }
  return person.state === "DISABLED" ? 4 : 3;
}

/**
 * Where a person stands, as an icon, a sentence and the color of its state.
 *
 * @param props - the icon, the text color class and the sentence
 * @returns the sentence
 */
function Standing({ icon: Icon, tone, children }: { icon: LucideIcon; tone: string; children: ReactNode }): ReactElement {
  return (
    <span className={cn("inline-flex items-start gap-1.5", tone)}>
      <Icon aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      <span>{children}</span>
    </span>
  );
}

/**
 * Writes when something ends that lasts an hour or so: the time alone on the same day, otherwise the day and time.
 *
 * @param iso - the moment, ISO 8601
 * @param language - the interface language
 * @param now - the current time in milliseconds
 * @returns the moment as the reader writes it
 */
export function untilTime(iso: string, language: string, now: number): string {
  const when = new Date(iso);
  return when.toDateString() === new Date(now).toDateString()
    ? new Intl.DateTimeFormat(language, { timeStyle: "short" }).format(when)
    : absoluteTime(iso, language);
}

/**
 * A question to confirm before a change, and the change.
 */
interface Question {
  /** What the dialog asks. */
  readonly request: ConfirmDialogRequest;
  /** What confirming does. */
  readonly onYes: () => void;
}

/**
 * The People place of the Server area: "who is in, who is waiting, who should not be in any more?".
 *
 * @remarks
 * The list answers one question at a time, chosen above it: everyone, those waiting to join, those not seen for a
 * month, those whose access ends, and those removed. Each person reads as a sentence about where they stand, with
 * the projects they work on below; the one action their state calls for sits on the row, the rest in its menu, which
 * also opens what the security log says about the account. A search narrows any question to a name, login name or
 * address, and starts with the `search` of the address, so another place can link to one person. People can be chosen
 * to remove several at once, when a group's work ends: one confirmation names everyone
 * and what follows, and whoever could not be removed stays chosen with the reason.
 * Adding a person is the place's one primary action, and gives back a link to pass on: nobody but the person ever
 * chooses their password.
 *
 * @returns the place
 */
export function PeopleScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const user = useUser();
  const people = useResource(adminKeys.people, getPeople);
  const settings = useResource(adminKeys.settings, getServerSettings);
  const { change, running, failure } = useChange(adminKeys.people);
  // After a confirmation through a provider the page comes back; the named action runs once more, now confirmed, as
  // soon as the people it names are loaded.
  const resume = useRef<string | null>(null);
  const { guard, dialog } = useConfirmIdentity({ onResume: (name) => {
    resume.current = name;
  } });
  const [filter, setFilter] = useState<Filter>("everyone");
  // A project's member list sends an administrator here with `?add` to add or invite someone new: the dialog opens.
  const addRequested = new URLSearchParams(useLocation().search).has("add");
  const [adding, setAdding] = useState(addRequested);
  const [linkFor, setLinkFor] = useState<{ person: Person; purpose: "INVITE" | "RESET" } | null>(null);
  const [emailFor, setEmailFor] = useState<Person | null>(null);
  const [question, setQuestion] = useState<Question | null>(null);
  const location = useLocation();
  // Another place links to a person with `?search=<login name>`; the search starts with it and stays editable.
  const [query, setQuery] = useState(() => new URLSearchParams(location.search).get("search") ?? "");
  const [selected, setSelected] = useState<ReadonlySet<string>>(new Set());
  const [bulkFailures, setBulkFailures] = useState<readonly { name: string; error: unknown }[]>([]);
  const searchId = useId();
  const now = useNow();
  const canEmail = settings.data?.email != null && settings.data.publicUrl !== null;
  const all = people.data ?? [];
  const shown = all.filter((person) => matches(person, filter, now) && found(person, query))
    .sort((a, b) => needOf(a, now) - needOf(b, now) || a.displayName.localeCompare(b.displayName, i18n.language));
  const busy = running === null ? undefined : t("members.busy");
  const chosen = all.filter((person) => selected.has(person.username) && removable(person, user.username));
  const toggle = (person: Person, on: boolean): void => {
    const next = new Set(selected);
    if (on) {
      next.add(person.username);
    } else {
      next.delete(person.username);
    }
    setSelected(next);
  };

  const ask = (request: ConfirmDialogRequest, onYes: () => void): void => setQuestion({ request, onYes });
  const askRemove = (person: Person): void => {
    const alone = person.projects.filter((project) => project.onlyOwner).map((project) => project.projectName);
    ask({
      title: t("people.removeTitle", { name: person.displayName }),
      description: t("people.removeText", { name: person.displayName }),
      ...(alone.length === 0 ? {} : { consequence: t("people.removeHandOver", { name: person.displayName, projects: alone.join(t("common.listSeparator")) }) }),
      confirmLabel: t("people.removeConfirm", { name: person.displayName }),
      destructive: true,
    }, () => change(`remove:${person.username}`, () => removePerson(person.username), () => {
      invalidate(keys.projects);
      toastStore.show({ kind: "info", message: t("people.removedToast", { name: person.displayName }) });
    }));
  };
  const askRemoveChosen = (): void => {
    const list = new Intl.ListFormat(i18n.language, { type: "conjunction" });
    const active = chosen.filter((person) => person.state === "ACTIVE");
    const invited = chosen.filter((person) => person.state === "INVITED");
    const alone = active.flatMap((person) => person.projects.filter((project) => project.onlyOwner).map((project) => project.projectName));
    const consequences = [
      ...(active.length === 0 ? [] : [t("people.bulkRemoveActive", { count: active.length, names: list.format(active.map((person) => person.displayName)) })]),
      ...(invited.length === 0 ? [] : [t("people.bulkCancelInvited", { count: invited.length, names: list.format(invited.map((person) => person.displayName)) })]),
      ...(alone.length === 0 ? [] : [t("people.bulkHandOver", { projects: list.format([...new Set(alone)]) })]),
    ];
    ask({
      title: t("people.bulkTitle", { count: chosen.length }),
      description: t("people.bulkText"),
      consequence: consequences.join(" "),
      confirmLabel: t("people.bulkConfirm", { count: chosen.length }),
      destructive: true,
    }, () => change("bulk", async () => {
      const failed: { name: string; error: unknown }[] = [];
      let done = 0;
      for (const person of chosen) {
        try {
          await (person.state === "INVITED" ? deletePerson(person.username) : removePerson(person.username));
          done += 1;
        } catch (error: unknown) {
          failed.push({ name: person.displayName, error });
        }
      }
      setBulkFailures(failed);
      setSelected(new Set(failed.length === 0 ? [] : chosen.filter((person) => failed.some((entry) => entry.name === person.displayName)).map((person) => person.username)));
      invalidate(keys.projects);
      if (done > 0) {
        toastStore.show({ kind: "info", message: t("people.bulkDoneToast", { count: done }) });
      }
    }));
  };
  const askLetBackIn = (person: Person): void => ask({
    title: t("people.letBackInTitle", { name: person.displayName }),
    description: t("people.letBackInText", { name: person.displayName }),
    confirmLabel: t("people.letBackInConfirm", { name: person.displayName }),
  }, () => change(`enable:${person.username}`, () => updateUser(person.username, { version: person.version, disabled: false }),
    () => toastStore.show({ kind: "success", message: t("people.letBackInToast", { name: person.displayName }) })));
  const askDelete = (person: Person): void => {
    const invited = person.state === "INVITED";
    ask({
      title: t(invited ? "people.cancelTitle" : "people.deleteTitle", { name: person.displayName }),
      consequence: t(invited ? "people.cancelText" : "people.deleteText", { name: person.displayName }),
      confirmLabel: t(invited ? "people.cancelConfirm" : "people.deleteConfirm"),
      destructive: true,
    }, () => change(`delete:${person.username}`, () => deletePerson(person.username), () => toastStore.show({
      kind: "info", message: t(invited ? "people.canceledToast" : "people.deletedToast", { name: person.displayName }),
    })));
  };
  const askRemoveSecondFactor = (person: Person): void => {
    // Without a password the person cannot sign in at all afterwards, so the reset link follows at once.
    const password = person.signInMethods.some((method) => method.kind === "PASSWORD");
    ask({
      title: t("secondFactorRemoval.title", { name: person.displayName }),
      description: t("secondFactorRemoval.text", { name: person.displayName }),
      consequence: t(password ? "secondFactorRemoval.consequence" : "secondFactorRemoval.consequenceNoPassword", { name: person.displayName }),
      confirmLabel: t(password ? "secondFactorRemoval.confirm" : "secondFactorRemoval.confirmAndLink"),
      destructive: true,
    }, () => runRemoveSecondFactor(person));
  };
  const runRemoveSecondFactor = (person: Person): void => {
    const password = person.signInMethods.some((method) => method.kind === "PASSWORD");
    change(`second-factor:${person.username}`, () => guard(() => removeSecondFactor(person.username), `second-factor:${person.username}`), () => {
      toastStore.show({ kind: "info", message: t("secondFactorRemoval.done", { name: person.displayName }) });
      if (!password) {
        setLinkFor({ person, purpose: "RESET" });
      }
    });
  };
  const askAdministrator = (person: Person): void => {
    const grant = !person.administrator;
    ask({
      title: t(grant ? "people.adminGrantTitle" : "people.adminRevokeTitle", { name: person.displayName }),
      description: t(grant ? "people.adminGrantText" : "people.adminRevokeText", { name: person.displayName }),
      confirmLabel: t(grant ? "people.adminGrantConfirm" : "people.adminRevokeConfirm"),
      // Handing out the whole server starts on Cancel, so a stray Enter does not confirm it.
      cautious: grant,
    }, () => runAdministrator(person));
  };
  const runAdministrator = (person: Person): void => {
    change(`admin:${person.username}`, () => guard(() => updateUser(person.username, { version: person.version,
      administrator: !person.administrator }), `admin:${person.username}`),
    () => toastStore.show({ kind: "success", message: t("people.adminChangedToast", { name: person.displayName }) }));
  };

  useEffect(() => {
    const name = resume.current;
    if (name === null || people.data === undefined) {
      return;
    }
    resume.current = null;
    const [action, username] = name.split(":", 2);
    const person = people.data.find((candidate) => candidate.username === username);
    if (person === undefined) {
      return;
    }
    if (action === "admin") {
      runAdministrator(person);
    } else if (action === "second-factor") {
      runRemoveSecondFactor(person);
    }
    // The action runs once, when the people it names are there.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [people.data]);

  return (
    <PlacePage icon={Users} title={t("server.people")} purpose={t("people.purpose")}
      action={<Button onClick={() => setAdding(true)}>{t("people.add")}</Button>}>
      <div className="relative max-w-sm">
        <Search aria-hidden className="pointer-events-none absolute start-2.5 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
        <Input id={searchId} type="search" className="h-9 ps-8 text-ui" value={query} autoComplete="off" spellCheck={false}
          aria-label={t("people.searchLabel")} placeholder={t("people.searchPlaceholder")}
          onChange={(event) => setQuery(event.target.value)} />
      </div>
      <div role="radiogroup" aria-label={t("people.filterLabel")} className="-mx-1 flex flex-wrap gap-1.5">
        {FILTERS.map((candidate) => {
          const count = all.filter((person) => matches(person, candidate, now) && found(person, query)).length;
          if (candidate !== "everyone" && count === 0 && filter !== candidate) {
            return null;
          }
          const selected = filter === candidate;
          return (
            <button
              key={candidate}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => setFilter(candidate)}
              className={cn(
                "inline-flex h-8 items-center gap-2 rounded-full px-3 text-ui outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring",
                selected ? "bg-foreground text-background" : "bg-foreground/[0.06] text-foreground hover:bg-foreground/10",
              )}
            >
              {t(`people.filters.${candidate}`)}
              <span className={cn("figures text-caption", selected ? "text-background/75" : "text-muted-foreground")}>{count}</span>
            </button>
          );
        })}
      </div>
      {shownFailure(failure) === null ? null : <ErrorMessage error={failure} />}
      {bulkFailures.map((entry) => (
        <div key={entry.name} className="flex flex-col gap-1">
          <p className="text-ui font-medium">{t("people.bulkFailed", { name: entry.name })}</p>
          <ErrorMessage error={entry.error} />
        </div>
      ))}
      <section aria-label={t(`people.filters.${filter}`)} className="flex flex-col gap-3">
        {people.status === "loading" ? <Loading /> : null}
        {people.status === "error" ? <ErrorMessage error={people.error} onRetry={() => invalidate(adminKeys.people)} /> : null}
        {people.data !== undefined && shown.length === 0 ? (
          <Empty title={t("people.none")} hint={query.trim() === "" ? t("people.noneHint") : t("people.noneFound", { query: query.trim() })} />
        ) : null}
        {shown.length > 0 ? (
          <PlainList>
            {shown.map((person) => (
              <PersonRow
                key={person.username}
                person={person}
                self={person.username === user.username}
                busy={busy}
                now={now}
                selectable={removable(person, user.username)}
                selected={selected.has(person.username)}
                onSelect={(on) => toggle(person, on)}
                onInvite={() => setLinkFor({ person, purpose: "INVITE" })}
                onReset={() => setLinkFor({ person, purpose: "RESET" })}
                onEmail={() => setEmailFor(person)}
                onAdministrator={() => askAdministrator(person)}
                onRemoveSecondFactor={() => askRemoveSecondFactor(person)}
                onRemove={() => askRemove(person)}
                onLetBackIn={() => askLetBackIn(person)}
                onDelete={() => askDelete(person)}
              />
            ))}
          </PlainList>
        ) : null}
      </section>
      {/* The choice stays at hand at the bottom of the view while the list scrolls under it. */}
      {chosen.length === 0 ? null : (
        <div role="group" aria-label={t("people.bulkLabel")}
          className="sticky bottom-3 z-10 flex flex-wrap items-center gap-x-3 gap-y-2 rounded-[12px] border border-border/70 bg-glass-solid px-3 py-2 shadow-[0_18px_40px_-24px_rgb(0_0_0/0.55)]">
          <p className="me-auto text-ui font-medium" aria-live="polite">{t("people.chosen", { count: chosen.length })}</p>
          <Button variant="secondary" size="sm" disabled={busy !== undefined} disabledReason={busy} onClick={askRemoveChosen}>
            {t("people.bulkRemove")}
          </Button>
          <Button variant="tertiary" size="sm" onClick={() => setSelected(new Set())}>{t("people.bulkClear")}</Button>
        </div>
      )}
      <AddPersonDialog open={adding} canEmail={canEmail} guard={guard} onClose={() => setAdding(false)} />
      {linkFor === null ? null : (
        <LinkDialog person={linkFor.person} purpose={linkFor.purpose} canEmail={canEmail} guard={guard} onClose={() => setLinkFor(null)} />
      )}
      {emailFor === null ? null : <EmailDialog person={emailFor} guard={guard} onClose={() => setEmailFor(null)} />}
      {dialog}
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
 * The properties of {@link PersonRow}.
 */
interface PersonRowProps {
  /** The person. */
  readonly person: Person;
  /** Whether the person is the signed-in administrator. */
  readonly self: boolean;
  /** Why the controls cannot be used now, while another change runs; `undefined` when they can. */
  readonly busy: string | undefined;
  /** The time now, in milliseconds. */
  readonly now: number;
  /** Whether the person can be chosen for removing several at once. */
  readonly selectable: boolean;
  /** Whether the person is chosen. */
  readonly selected: boolean;
  /** Chooses the person or lets them go. */
  readonly onSelect: (selected: boolean) => void;
  /** Creates a new invitation link. */
  readonly onInvite: () => void;
  /** Creates a reset link. */
  readonly onReset: () => void;
  /** Changes the email address. */
  readonly onEmail: () => void;
  /** Grants or revokes server administration. */
  readonly onAdministrator: () => void;
  /** Removes the person's authenticator app, recovery codes and passkeys. */
  readonly onRemoveSecondFactor: () => void;
  /** Removes the person from the server. */
  readonly onRemove: () => void;
  /** Lets a removed person back in. */
  readonly onLetBackIn: () => void;
  /** Deletes the account, or cancels the invitation of an invited person. */
  readonly onDelete: () => void;
}

/**
 * One person: who they are, a sentence about where they stand, the projects they work on, and what to do next.
 *
 * @param props - the person and what the actions do
 * @returns the row
 */
function PersonRow({ person, self, busy, now, selectable, selected, onSelect, onInvite, onReset, onEmail, onAdministrator, onRemoveSecondFactor, onRemove, onLetBackIn, onDelete }: PersonRowProps): ReactElement {
  const { t, i18n } = useTranslation();
  const navigate = useNavigate();
  const language = i18n.language;
  const disabled = busy !== undefined;
  const invitation = person.invitation;
  const linkWorks = invitation !== null && !invitation.expired;
  let standing: ReactNode;
  if (person.state === "INVITED") {
    standing = !linkWorks ? (
      <Standing icon={History} tone="text-state-outdated-text">
        {invitation === null ? t("people.noLink") : t("people.invitationExpired", { when: relativeTime(invitation.expiresAt, language, now) })}
      </Standing>
    ) : (
      <Standing icon={Hourglass} tone="text-state-progress-text">
        {invitation.createdBy === null
          ? t("people.invitedByHost", { when: relativeTime(invitation.createdAt, language, now), until: dayName(invitation.expiresAt.slice(0, 10), language) })
          : t("people.invitedBy", { name: invitation.createdBy.displayName, when: relativeTime(invitation.createdAt, language, now), until: dayName(invitation.expiresAt.slice(0, 10), language) })}
      </Standing>
    );
  } else if (person.state === "DISABLED") {
    standing = <Standing icon={Ban} tone="text-state-readonly-text">{t("people.removed")}</Standing>;
  } else {
    const signedIn = person.lastSignInAt === null ? t("people.neverSignedIn") : t("people.lastSignIn", { when: relativeTime(person.lastSignInAt, language, now) });
    const reset = person.resetLink ?? null;
    // An open reset link is someone's way back in: the administrator sees it waiting, and until when it works.
    standing = reset === null || person.state !== "ACTIVE" ? signedIn : (
      <span className="flex flex-col gap-0.5">
        <span>{signedIn}</span>
        <Standing icon={Hourglass} tone="text-state-progress-text">
          {reset.createdBy === null
            ? t("people.resetOpen", { until: untilTime(reset.expiresAt, language, now) })
            : t("people.resetOpenBy", { name: reset.createdBy.displayName, until: untilTime(reset.expiresAt, language, now) })}
        </Standing>
      </span>
    );
  }
  // Every project the person reaches, their own memberships first, then those through a team or the organization:
  // removing them ends all of it, so the row says all of it.
  const throughGroups = person.throughGroups.map((way, index) => (
    <span key={`${way.projectId}:${way.through}:${way.name}`}>
      {person.projects.length + index === 0 ? "" : t("people.projectSeparator")}
      {t("people.projectRoleThrough", { project: way.projectName, role: t(`roles.${way.role}`), name: way.name })}
    </span>
  ));
  const projects: ReactNode[] = person.projects.length === 0 && throughGroups.length === 0 ? [t("people.noProjects")] : [...person.projects.map((project, index) => {
    const role = t(`roles.${project.role}`);
    const separator = index === 0 ? "" : t("people.projectSeparator");
    if (project.accessUntil === null) {
      return <span key={project.projectId}>{separator}{t("people.projectRole", { project: project.projectName, role })}</span>;
    }
    const soon = endsSoon(project.accessUntil, now);
    return (
      <span key={project.projectId}>
        {separator}
        <span className={cn(soon && "inline-flex items-center gap-1 text-state-outdated-text")}>
          {soon ? <CalendarClock aria-hidden className="size-3.5 shrink-0" /> : null}
          {t("people.projectRoleUntil", { project: project.projectName, role, day: dayName(project.accessUntil, language) })}
        </span>
      </span>
    );
  }), ...throughGroups];

  return (
    <li className={cn("flex flex-wrap items-center gap-x-3 gap-y-2 py-2.5", person.state === "DISABLED" && "text-text-secondary")}>
      <div className="flex min-w-0 flex-1 basis-64 items-start gap-3">
        {/* A fixed slot, so names line up whether or not a person can be chosen. */}
        <span className="mt-1.5 flex size-4 shrink-0 items-center justify-center">
          {selectable ? (
            <Checkbox checked={selected} onCheckedChange={onSelect} disabled={disabled}
              aria-label={t("people.choose", { name: person.displayName })} />
          ) : null}
        </span>
        <Avatar person={person} className={cn("mt-0.5 size-8", person.state !== "ACTIVE" && "opacity-60")} />
        <div className="flex min-w-0 flex-col gap-0.5">
          <span className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-0.5">
            <span className="truncate text-ui font-medium text-foreground">{person.displayName}</span>
            {self ? <span className="text-ui text-text-secondary">{t("people.you")}</span> : null}
            {person.administrator ? (
              <span className="inline-flex items-center gap-1 text-caption text-text-secondary">
                <KeyRound aria-hidden className="size-3.5" />
                {t("people.administrator")}
              </span>
            ) : null}
            {person.secondFactor ? (
              <span className="inline-flex items-center gap-1 text-caption text-text-secondary">
                <ShieldCheck aria-hidden className="size-3.5" />
                {t("people.secondFactor")}
              </span>
            ) : null}
          </span>
          <span className="text-ui text-pretty text-text-secondary">{standing}</span>
          <span className="text-caption text-pretty text-muted-foreground">{projects}</span>
        </div>
      </div>
      <div className="ms-auto flex shrink-0 items-center gap-1.5">
        {person.state === "INVITED" && !linkWorks ? (
          <Button variant="secondary" size="sm" disabled={disabled} disabledReason={busy} onClick={onInvite}>{t("people.newInvitation")}</Button>
        ) : null}
        {person.state === "DISABLED" ? (
          <Button variant="secondary" size="sm" disabled={disabled} disabledReason={busy} onClick={onLetBackIn}>{t("people.letBackIn")}</Button>
        ) : null}
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <IconButton label={t("people.more", { name: person.displayName })} icon={<Ellipsis />} disabled={disabled} />
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="end">
            {person.state === "INVITED" && linkWorks ? <DropdownMenu.Item onSelect={onInvite}>{t("people.replaceInvitation")}</DropdownMenu.Item> : null}
            {person.state === "ACTIVE" ? <DropdownMenu.Item onSelect={onReset}>{t("people.resetLink")}</DropdownMenu.Item> : null}
            {person.state !== "DISABLED" ? <DropdownMenu.Item onSelect={onEmail}>{t("people.changeEmail")}</DropdownMenu.Item> : null}
            {person.state === "ACTIVE" && !self ? (
              <DropdownMenu.Item onSelect={onAdministrator}>{t(person.administrator ? "people.revokeAdministrator" : "people.makeAdministrator")}</DropdownMenu.Item>
            ) : null}
            {person.secondFactor && person.state !== "DISABLED" && !self ? (
              <DropdownMenu.Item onSelect={onRemoveSecondFactor}>{t("secondFactorRemoval.action")}</DropdownMenu.Item>
            ) : null}
            <DropdownMenu.Item onSelect={() => void navigate(`/server/security-log?person=${encodeURIComponent(person.username)}`)}>
              {t("people.history")}
            </DropdownMenu.Item>
            {person.state === "ACTIVE" && !self ? (
              <>
                <DropdownMenu.Separator />
                <DropdownMenu.Item className="text-state-problem-text" onSelect={onRemove}>{t("people.remove")}</DropdownMenu.Item>
              </>
            ) : null}
            {person.state === "INVITED" ? (
              <>
                <DropdownMenu.Separator />
                <DropdownMenu.Item className="text-state-problem-text" onSelect={onDelete}>{t("people.cancelInvitation")}</DropdownMenu.Item>
              </>
            ) : null}
            {person.state === "DISABLED" ? <DropdownMenu.Item className="text-state-problem-text" onSelect={onDelete}>{t("people.deleteAccount")}</DropdownMenu.Item> : null}
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      </div>
    </li>
  );
}

/**
 * A sentence the administrator should read before passing a link on, with a leading mark.
 *
 * @param props - the sentence
 * @returns the note
 */
function Note({ children }: { children: string }): ReactElement {
  return (
    <p className="flex items-start gap-2 rounded-[8px] bg-foreground/[0.05] px-3 py-2 text-ui text-pretty">
      <Info aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
      {children}
    </p>
  );
}

/**
 * The link just created for a person: to copy, with until when it works and whether it went out by email.
 *
 * @param props - the answer of the server
 * @returns the result
 */
function LinkResult({ result }: { result: PersonLink }): ReactElement {
  const { t, i18n } = useTranslation();
  const name = result.person.displayName;
  const root = useRef<HTMLDivElement>(null);
  // The link is shown only now, so the focus goes where it is taken: the copy button.
  useEffect(() => {
    root.current?.querySelector<HTMLButtonElement>("button")?.focus();
  }, []);
  return (
    <div ref={root} className="flex flex-col gap-3">
      <p className="text-ui text-pretty">
        {t("link.shownOnce", { name, until: new Intl.DateTimeFormat(i18n.language, { dateStyle: "medium", timeStyle: "short" }).format(new Date(result.link.expiresAt)) })}
      </p>
      <CopyField label={t("link.linkLabel")} text={result.link.url} copyLabel={t("link.copy")} copiedLabel={t("link.copied")} />
      <p className="text-ui text-text-secondary">
        {t("link.loginName")} <span className="font-mono text-foreground">{result.person.username}</span>
      </p>
      {result.link.absolute ? null : <Note>{t("link.partial")}</Note>}
      {result.emailedTo === null ? null : <p className="text-ui text-text-secondary">{t("link.emailedTo", { address: result.emailedTo })}</p>}
      {result.emailProblem === null ? null : <Note>{t("link.emailProblem", { problem: result.emailProblem })}</Note>}
    </div>
  );
}

/**
 * A labeled field of a dialog's form, with a hint beneath.
 *
 * @param props - the field's id, label, hint and control
 * @returns the field
 */
function FormField({ id, label, hint, children }: { id: string; label: string; hint?: string; children: ReactNode }): ReactElement {
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id} className="text-ui font-medium">{label}</Label>
      {children}
      {hint === undefined ? null : <p id={`${id}-hint`} className="text-caption text-pretty text-muted-foreground">{hint}</p>}
    </div>
  );
}

/**
 * Today in UTC, `YYYY-MM-DD`, the earliest last day a membership can get.
 *
 * @returns the day
 */
function todayUtc(): string {
  return new Date().toISOString().slice(0, 10);
}

/**
 * Adds a person: their name, login name and address, the project they start in with a role and an optional last
 * day, the organization and team they join, and whether to email the invitation; then shows the invitation link.
 *
 * @remarks
 * The organization fields appear only when the server has organizations. A team makes the person a member of its
 * organization and gives them the team's roles on its projects; owning the organization is a separate choice. With a
 * project chosen whose modules declare activities, the administrator can suggest what the person will do there, as on
 * the project's Members place; onboarding offers it to the person.
 *
 * @param props - whether the dialog is open, whether emails can carry links, the guard that asks the administrator to
 *   confirm who they are, and what closing does
 * @returns the dialog
 */
function AddPersonDialog({ open, canEmail, guard, onClose }: { open: boolean; canEmail: boolean; guard: <T>(action: () => Promise<T>) => Promise<T>; onClose: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const projects = useResource(open ? keys.projects : null, getProjects);
  const [displayName, setDisplayName] = useState("");
  const [username, setUsername] = useState<string | null>(null);
  const [email, setEmail] = useState("");
  const [projectId, setProjectId] = useState("");
  const modules = useResource(open && projectId !== "" ? keys.modules : null, getModules);
  const projectLanguages = useResource(open && projectId !== "" ? profileKeys.languages(projectId) : null, () => getLanguages(projectId));
  const [suggesting, setSuggesting] = useState(false);
  const [suggestion, setSuggestion] = useState<SuggestionValue>({ activities: [], language: "" });
  const chosenProject = (projects.data ?? []).find((project) => project.id === projectId) ?? null;
  const activities = chosenProject === null ? [] : suggestibleActivities(modules.data, chosenProject.modules, i18n.language);
  // Work done per language is done in a translation, so the source is never suggested as a person's language.
  const languages = (projectLanguages.data?.languages.languages ?? []).filter((tag) => tag !== projectLanguages.data?.languages.source);
  const [role, setRole] = useState<Role>("EDITOR");
  const [accessUntil, setAccessUntil] = useState("");
  const [administrator, setAdministrator] = useState(false);
  const [organization, setOrganization] = useState("");
  const [organizationRole, setOrganizationRole] = useState<OrganizationRole>("MEMBER");
  const [teamId, setTeamId] = useState("");
  const organizations = useResource(open ? organizationKeys.all : null, getOrganizations);
  const teams = useResource(open && organization !== "" ? organizationKeys.teams(organization) : null, () => getTeams(organization));
  const [sendEmail, setSendEmail] = useState(true);
  const [language, setLanguage] = useState(() => (LANGUAGES as readonly string[]).includes(i18n.language) ? i18n.language : "en");
  const [missingName, setMissingName] = useState(false);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [result, setResult] = useState<PersonLink | null>(null);
  const login = username ?? loginNameOf(displayName);
  const emailPossible = canEmail && email.trim() !== "";

  const close = (): void => {
    setDisplayName("");
    setUsername(null);
    setEmail("");
    setProjectId("");
    setSuggesting(false);
    setSuggestion({ activities: [], language: "" });
    setRole("EDITOR");
    setAccessUntil("");
    setAdministrator(false);
    setOrganization("");
    setOrganizationRole("MEMBER");
    setTeamId("");
    setSendEmail(true);
    setMissingName(false);
    setFailure(null);
    setResult(null);
    onClose();
  };
  const submit = (event?: FormEvent): void => {
    event?.preventDefault();
    if (displayName.trim() === "") {
      setMissingName(true);
      document.getElementById(`${id}-name`)?.focus();
      return;
    }
    setFailure(null);
    setRunning(true);
    const suggested = activities.filter((activity) => suggestion.activities.includes(activity.value)).map((activity) => activity.value);
    const suggestedLanguage = suggestionAsksLanguage(activities, languages, suggested) && suggestion.language !== "" ? suggestion.language : null;
    guard(() => addPerson({
      displayName: displayName.trim(),
      ...(login === "" ? {} : { username: login }),
      ...(email.trim() === "" ? {} : { email: email.trim() }),
      administrator,
      ...(projectId === "" ? {} : {
        project: {
          projectId,
          role,
          ...(accessUntil === "" || role === "OWNER" ? {} : { accessUntil }),
          ...(suggested.length === 0 ? {} : { suggestion: { activities: suggested, language: suggestedLanguage } }),
        },
      }),
      ...(organization === "" ? {} : { organization: { slug: organization, role: organizationRole, ...(teamId === "" ? {} : { teamId }) } }),
      sendEmail: emailPossible && sendEmail,
      language,
    })).then((added) => {
      setResult(added);
      invalidate(adminKeys.people);
      invalidate(keys.projects);
      if (organization !== "") {
        invalidate(organizationKeys.one(organization));
      }
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };

  if (result !== null) {
    return (
      <Dialog open={open} onOpenChange={(next) => !next && close()} title={t("link.invitationTitle", { name: result.person.displayName })}
        footer={<Button onClick={close}>{t("link.done")}</Button>}>
        <LinkResult result={result} />
      </Dialog>
    );
  }
  return (
    <Dialog
      open={open}
      onOpenChange={(next) => !next && close()}
      title={t("addPerson.title")}
      description={t("addPerson.description")}
      onSubmit={submit}
      footer={(
        <>
          <Button type="button" variant="tertiary" onClick={close}>{t("common.cancel")}</Button>
          <Button type="submit" aria-busy={running} disabled={running}>{t("addPerson.submit")}</Button>
        </>
      )}
    >
      <div className="flex flex-col gap-4">
        <FormField id={`${id}-name`} label={t("addPerson.name")} {...(missingName ? {} : { hint: t("addPerson.nameHint") })}>
          <Input id={`${id}-name`} className="h-9 text-ui" autoComplete="off" value={displayName} aria-invalid={missingName}
            aria-describedby={`${id}-name-hint`}
            onChange={(event) => {
              setDisplayName(event.target.value);
              setMissingName(false);
            }} />
          {missingName ? <p id={`${id}-name-hint`} className="text-ui text-state-problem-text">{t("addPerson.missingName")}</p> : null}
        </FormField>
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField id={`${id}-login`} label={t("addPerson.username")} hint={t("addPerson.usernameHint")}>
            <Input id={`${id}-login`} className="h-9 font-mono text-ui" autoComplete="off" spellCheck={false} value={login}
              placeholder={t("addPerson.usernameServer")}
              aria-describedby={`${id}-login-hint`} onChange={(event) => setUsername(event.target.value)} />
          </FormField>
          <FormField id={`${id}-email`} label={t("addPerson.email")} hint={t("addPerson.emailHint")}>
            <Input id={`${id}-email`} type="email" className="h-9 text-ui" autoComplete="off" value={email}
              aria-describedby={`${id}-email-hint`} onChange={(event) => setEmail(event.target.value)} />
          </FormField>
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          <FormField id={`${id}-project`} label={t("addPerson.project")}>
            <Select id={`${id}-project`} className="h-9" value={projectId === "" ? "-" : projectId}
              onValueChange={(value) => {
                setProjectId(value === "-" ? "" : value);
                setSuggestion({ activities: [], language: "" });
              }}
              options={[{ value: "-", label: t("addPerson.noProject") }, ...(projects.data ?? []).map((project) => ({ value: project.id, label: project.name }))]} />
          </FormField>
          {projectId === "" ? null : (
            <FormField id={`${id}-role`} label={t("addPerson.role")}>
              <Select id={`${id}-role`} className="h-9" value={role} onValueChange={(value) => setRole(value as Role)}
                options={ROLES.map((value) => ({ value, label: t(`roles.${value}`), description: t(`members.roleHints.${value}`) }))} />
            </FormField>
          )}
        </div>
        {activities.length === 0 ? null : (
          <div className="flex flex-col gap-2">
            <Button
              type="button"
              variant="tertiary"
              size="sm"
              className="self-start"
              aria-expanded={suggesting}
              aria-controls={`${id}-suggest`}
              onClick={() => setSuggesting(!suggesting)}
            >
              {t("members.suggest")}
              {suggesting ? <ChevronUp aria-hidden className="size-3.5" /> : <ChevronDown aria-hidden className="size-3.5" />}
            </Button>
            {suggesting ? (
              <SuggestionFields id={`${id}-suggest`} activities={activities} languages={languages} value={suggestion} onChange={setSuggestion} />
            ) : null}
          </div>
        )}
        {(organizations.data ?? []).length === 0 ? null : (
          <div className="grid gap-4 sm:grid-cols-2">
            <FormField id={`${id}-organization`} label={t("addPerson.organization")}>
              <Select id={`${id}-organization`} className="h-9" value={organization === "" ? "-" : organization}
                onValueChange={(value) => {
                  setOrganization(value === "-" ? "" : value);
                  setTeamId("");
                }}
                options={[
                  { value: "-", label: t("addPerson.noOrganization") },
                  ...(organizations.data ?? []).map((candidate) => ({ value: candidate.slug, label: candidate.name })),
                ]} />
            </FormField>
            {organization === "" ? null : (
              <FormField id={`${id}-team`} label={t("addPerson.team")}>
                <Select id={`${id}-team`} className="h-9" value={teamId === "" ? "-" : teamId}
                  onValueChange={(value) => setTeamId(value === "-" ? "" : value)}
                  options={[
                    { value: "-", label: t("addPerson.noTeam") },
                    ...(teams.data ?? []).map((team) => ({ value: team.id, label: team.name, ...(team.description === null ? {} : { description: team.description }) })),
                  ]} />
              </FormField>
            )}
          </div>
        )}
        {organization === "" ? null : (
          <div className="flex items-start gap-2.5">
            <Checkbox id={`${id}-org-owner`} checked={organizationRole === "OWNER"}
              onCheckedChange={(checked) => setOrganizationRole(checked ? "OWNER" : "MEMBER")}
              aria-describedby={`${id}-org-owner-hint`} className="mt-0.5" />
            <div className="flex flex-col gap-0.5">
              <Label htmlFor={`${id}-org-owner`} className="text-ui">{t("addPerson.organizationOwner")}</Label>
              <span id={`${id}-org-owner-hint`} className="text-caption text-pretty text-muted-foreground">{t("addPerson.organizationOwnerHint")}</span>
            </div>
          </div>
        )}
        {projectId === "" || role === "OWNER" ? null : (
          <FormField id={`${id}-until`} label={t("addPerson.accessUntil")} hint={t("addPerson.accessUntilHint")}>
            <Input id={`${id}-until`} type="date" className="h-9 w-48 text-ui" min={todayUtc()} value={accessUntil}
              aria-describedby={`${id}-until-hint`} onChange={(event) => setAccessUntil(event.target.value)} />
          </FormField>
        )}
        <div className="flex flex-col gap-2.5">
          <div className="flex items-start gap-2.5">
            <Checkbox id={`${id}-send`} checked={emailPossible && sendEmail} disabled={!emailPossible} onCheckedChange={setSendEmail}
              aria-describedby={emailPossible ? undefined : `${id}-send-hint`} className="mt-0.5" />
            <div className="flex flex-col gap-0.5">
              <Label htmlFor={`${id}-send`} className={cn("text-ui", !emailPossible && "text-muted-foreground")}>{t("addPerson.sendEmail")}</Label>
              {emailPossible ? null : (
                <span id={`${id}-send-hint`} className="text-caption text-pretty text-muted-foreground">
                  {canEmail ? t("addPerson.sendEmailNoAddress") : (
                    <>
                      {t("addPerson.sendEmailNoServer")}{" "}
                      <Link to="/server/settings" className="font-medium text-foreground underline underline-offset-2">{t("server.settings")}</Link>
                    </>
                  )}
                </span>
              )}
            </div>
          </div>
          {emailPossible && sendEmail ? (
            <FormField id={`${id}-language`} label={t("addPerson.language")}>
              <Select id={`${id}-language`} className="h-9 w-56" value={language} onValueChange={setLanguage}
                options={LANGUAGES.map((tag) => ({ value: tag, label: languageName(tag, i18n.language) }))} />
            </FormField>
          ) : null}
        </div>
        <div className="flex items-start gap-2.5 border-t border-border/70 pt-3">
          <Checkbox id={`${id}-admin`} checked={administrator} onCheckedChange={setAdministrator}
            aria-describedby={`${id}-admin-hint`} className="mt-0.5" />
          <div className="flex flex-col gap-0.5">
            <Label htmlFor={`${id}-admin`} className="text-ui">{t("addPerson.administrator")}</Label>
            <span id={`${id}-admin-hint`} className="text-caption text-pretty text-muted-foreground">{t("addPerson.administratorHint")}</span>
          </div>
        </div>
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}

/**
 * Creates a new invitation or a reset link for a person, says what it does, and shows it.
 *
 * @param props - the person, the purpose, whether emails can carry links, the guard that asks the administrator to
 *   confirm who they are, and what closing does
 * @returns the dialog
 */
function LinkDialog({ person, purpose, canEmail, guard, onClose }: { person: Person; purpose: "INVITE" | "RESET"; canEmail: boolean; guard: <T>(action: () => Promise<T>) => Promise<T>; onClose: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const emailPossible = canEmail && person.email !== null;
  const [sendEmail, setSendEmail] = useState(emailPossible);
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const [result, setResult] = useState<PersonLink | null>(null);
  const title = t(purpose === "INVITE" ? "link.invitationTitle" : "link.resetTitle", { name: person.displayName });
  // The button that opened the dialog goes away once the person has a working link again; the focus then returns to
  // the row's menu, so a keyboard user keeps their place in the list.
  const [opener] = useState(() => (document.activeElement instanceof HTMLElement ? document.activeElement : null));
  const moreLabel = t("people.more", { name: person.displayName });
  const returnFocus = (): HTMLElement | null => (opener?.isConnected === true ? opener
    : document.querySelector<HTMLElement>(`[aria-label="${CSS.escape(moreLabel)}"]`));
  const create = (): void => {
    setFailure(null);
    setRunning(true);
    guard(() => createPersonLink(person.username, purpose, emailPossible && sendEmail, i18n.language)).then((created) => {
      setResult(created);
      invalidate(adminKeys.people);
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  return (
    <Dialog open onOpenChange={(next) => !next && onClose()} title={title} returnFocus={returnFocus}
      footer={result === null ? (
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>{t("common.cancel")}</Button>
          <Button type="button" aria-busy={running} disabled={running} onClick={create}>{t("link.create")}</Button>
        </>
      ) : <Button onClick={onClose}>{t("link.done")}</Button>}>
      {result === null ? (
        <div className="flex flex-col gap-3">
          <p className="text-ui text-pretty text-text-secondary">
            {purpose === "RESET" ? t("link.resetText", { name: person.displayName })
              // Only a link that still works can stop working; without one the new link is simply the way in.
              : person.invitation !== null && !person.invitation.expired ? t("link.newInvitationText")
                : t("link.newInvitationNone", { name: person.displayName })}
          </p>
          {emailPossible && person.email !== null ? (
            <div className="flex items-center gap-2.5">
              <Checkbox id={`${id}-send`} checked={sendEmail} onCheckedChange={setSendEmail} />
              <Label htmlFor={`${id}-send`} className="text-ui">{t("link.sendEmail", { address: person.email })}</Label>
            </div>
          ) : null}
          {failure === null ? null : <ErrorMessage error={failure} />}
        </div>
      ) : <LinkResult result={result} />}
    </Dialog>
  );
}

/**
 * Changes the email address of a person.
 *
 * @param props - the person, the guard that asks the administrator to confirm who they are, and what closing does
 * @returns the dialog
 */
function EmailDialog({ person, guard, onClose }: { person: Person; guard: <T>(action: () => Promise<T>) => Promise<T>; onClose: () => void }): ReactElement {
  const { t } = useTranslation();
  const id = useId();
  const [email, setEmail] = useState(person.email ?? "");
  const [running, setRunning] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const save = (): void => {
    setFailure(null);
    setRunning(true);
    guard(() => updateUser(person.username, { version: person.version, email: email.trim() })).then(() => {
      invalidate(adminKeys.people);
      toastStore.show({ kind: "success", message: t("people.emailSavedToast", { name: person.displayName }) });
      onClose();
    }, (error: unknown) => setFailure(shownFailure(error))).finally(() => setRunning(false));
  };
  return (
    <Dialog open onOpenChange={(next) => !next && onClose()} title={t("people.emailTitle", { name: person.displayName })}
      description={t("people.emailText")} size="sm" onSubmit={save}
      footer={(
        <>
          <Button type="button" variant="tertiary" onClick={onClose}>{t("common.cancel")}</Button>
          <Button type="submit" aria-busy={running} disabled={running}>{t("people.emailSave")}</Button>
        </>
      )}>
      <div className="flex flex-col gap-3">
        <FormField id={`${id}-email`} label={t("addPerson.email")}>
          <Input id={`${id}-email`} type="email" className="h-9 text-ui" value={email} onChange={(event) => setEmail(event.target.value)} />
        </FormField>
        {failure === null ? null : <ErrorMessage error={failure} />}
      </div>
    </Dialog>
  );
}
