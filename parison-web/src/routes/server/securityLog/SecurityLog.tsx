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
 * The Security log place of the Server area: who did what, when and from where, written as sentences, and the same
 * log for one person as "What happened with Aiko's account?".
 *
 * @packageDocumentation
 */

import { Button, buttonVariants, cn, Combobox, ErrorMessage, Loading, Select } from "@parison/ui";
import { ChevronDown, CircleAlert, CircleCheck, KeyRound, LogIn, ScrollText, Server, ShieldX, SlidersHorizontal, UserRound, type LucideIcon } from "lucide-react";
import { useId, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useSearchParams } from "react-router";

import { adminKeys, getPeople } from "@/api/admin";
import { getOrganizations, organizationKeys } from "@/api/organizations";
import { getProjects, keys } from "@/api/parison";
import { getProviders, providerKeys } from "@/api/providers";
import { getSecurityEvents, securityEventsPath, type SecurityEvent, type SecurityEventQuery } from "@/api/securityLog";
import { invalidate, useResource } from "@/data/resource";
import { useNow } from "@/editor/hooks";
import { Empty, PlacePage, PlainList } from "@/routes/project/places/parts";
import { KIND_GROUPS, KINDS_BY_GROUP, groupOf, type KindGroup } from "@/routes/server/securityLog/kinds";
import { describe, deviceOf, shortAddress, unfinishedSteps, type Described, type Names, type Translator } from "@/routes/server/securityLog/sentence";

/** How many entries one page reads. */
const PAGE = 50;

/** The time filters and how far back each reaches, in milliseconds. */
const TIMES = { any: null, day: 24 * 60 * 60 * 1000, week: 7 * 24 * 60 * 60 * 1000, month: 30 * 24 * 60 * 60 * 1000 } as const;

/** One time filter. */
type Time = keyof typeof TIMES;

/** The value of the person filter that stands for everyone. */
const EVERYONE = "*";

/** The mark of each group of kinds. */
const GROUP_ICONS: Readonly<Record<KindGroup, LucideIcon>> = {
  signIn: LogIn,
  account: UserRound,
  access: KeyRound,
  server: Server,
};

/** An entry as the list shows it: the newest of a run of equal entries, and how many the run has. */
interface Shown {
  /** The newest entry of the run. */
  readonly event: SecurityEvent;
  /** Its sentence and notes. */
  readonly described: Described;
  /** How many equal entries in a row it stands for. */
  readonly times: number;
}

/**
 * Folds runs of equal entries, such as the one entry per field of an email server change, into one row: the same
 * sentence, the same address and less than two minutes apart.
 *
 * @param events - the entries, newest first
 * @param describeOne - describes one entry
 * @returns the rows
 */
export function fold(events: readonly SecurityEvent[], describeOne: (event: SecurityEvent) => Described): Shown[] {
  const rows: Shown[] = [];
  for (const event of events) {
    const described = describeOne(event);
    const last = rows.at(-1);
    if (last !== undefined && last.described.sentence === described.sentence && last.event.address === event.address
      && Date.parse(last.event.occurredAt) - Date.parse(event.occurredAt) < 2 * 60 * 1000) {
      rows[rows.length - 1] = { ...last, times: last.times + 1 };
    } else {
      rows.push({ event, described, times: 1 });
    }
  }
  return rows;
}

/**
 * Reads a filter value from the address, falling back when it is not one of the allowed values.
 *
 * @param value - the value in the address, or `null`
 * @param allowed - the allowed values
 * @param fallback - the value when it is missing or unknown
 * @returns the value
 */
function oneOf<T extends string>(value: string | null, allowed: readonly T[], fallback: T): T {
  return value !== null && (allowed as readonly string[]).includes(value) ? (value as T) : fallback;
}

/**
 * The calendar day of an instant in the viewer's time zone, `YYYY-MM-DD`, to group entries by day.
 *
 * @param iso - the instant
 * @returns the day
 */
function localDay(iso: string): string {
  const date = new Date(iso);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

/**
 * The Security log place.
 *
 * @returns the place
 */
export function SecurityLog(): ReactElement {
  const { t, i18n } = useTranslation();
  const [params, setParams] = useSearchParams();
  const person = params.get("person");
  const group = oneOf(params.get("what"), ["all", ...KIND_GROUPS], "all");
  const time = oneOf(params.get("when"), Object.keys(TIMES) as Time[], "any");
  const people = useResource(adminKeys.people, getPeople);
  const projects = useResource(keys.projects, getProjects);
  const organizations = useResource(organizationKeys.all, getOrganizations);
  const providers = useResource(providerKeys.all, getProviders);
  const personId = useId();
  const groupId = useId();
  const timeId = useId();
  const filtersId = useId();
  const attentionId = useId();
  const [filtersOpen, setFiltersOpen] = useState(false);

  // The start of the time filter is fixed when the filter is chosen, so the page's key stays the same while it shows.
  const [chosenAt, setChosenAt] = useState(() => Math.floor(Date.now() / 60000) * 60000);
  const now = useNow();
  const reach = TIMES[time];
  const since = reach === null ? undefined : new Date(chosenAt - reach).toISOString();
  const query: SecurityEventQuery = {
    ...(person === null ? {} : { person }),
    ...(group === "all" ? {} : { kinds: KINDS_BY_GROUP[group] }),
    ...(since === undefined ? {} : { since }),
    limit: PAGE,
  };
  const key = securityEventsPath(query);
  const first = useResource(key, () => getSecurityEvents(query));
  const [older, setOlder] = useState<{ key: string; events: SecurityEvent[]; next: number | null; loading: boolean; error: unknown }>(
    { key, events: [], next: null, loading: false, error: undefined },
  );
  const own = older.key === key ? older : { key, events: [], next: null, loading: false, error: undefined };
  const events = [...(first.data?.events ?? []), ...own.events];
  const next = own.events.length > 0 ? own.next : (first.data?.next ?? null);

  const loadOlder = (): void => {
    if (next === null) {
      return;
    }
    setOlder({ ...own, loading: true, error: undefined });
    getSecurityEvents({ ...query, before: next }).then(
      (page) => setOlder((current) => (current.key === key ? { key, events: [...current.events, ...page.events], next: page.next, loading: false, error: undefined } : current)),
      (error: unknown) => setOlder((current) => (current.key === key ? { ...current, loading: false, error } : current)),
    );
  };

  const setFilter = (name: string, value: string | null): void => {
    const changed = new URLSearchParams(params);
    if (value === null) {
      changed.delete(name);
    } else {
      changed.set(name, value);
    }
    setParams(changed, { replace: true });
    setChosenAt(Math.floor(Date.now() / 60000) * 60000);
  };

  const tr: Translator = {
    t: (k, values) => t(`securityLog.${k}`, values ?? {}),
    has: (k) => i18n.exists(`securityLog.${k}`),
  };
  const names: { -readonly [K in keyof Names]: Names[K] } = {
    project: (id) => projects.data?.find((project) => project.id === id)?.name ?? null,
    organization: (slug) => organizations.data?.find((organization) => organization.slug === slug)?.name ?? null,
    provider: (providerKey) => providers.data?.find((provider) => provider.key === providerKey)?.label ?? null,
    role: (role) => (i18n.exists(`roles.${role}`) ? t(`roles.${role}`) : role),
    date: (value) => new Intl.DateTimeFormat(i18n.language, /^\d{4}-\d{2}-\d{2}$/.test(value)
      ? { dateStyle: "medium", timeZone: "UTC" } : { dateStyle: "medium", timeStyle: "short" })
      .format(new Date(/^\d{4}-\d{2}-\d{2}$/.test(value) ? `${value}T00:00:00Z` : value)),
  };
  const shared = new Map<string, Set<string>>();
  for (const event of events) {
    for (const who of [event.actor, event.subject]) {
      if (who?.displayName != null) {
        shared.set(who.displayName, (shared.get(who.displayName) ?? new Set()).add(who.username));
      }
    }
  }
  names.ambiguous = (displayName) => (shared.get(displayName)?.size ?? 0) > 1;
  const rows = fold(events, (event) => describe(event, tr, names));
  const unfinished = unfinishedSteps(events);
  const personEntry = person === null ? undefined : people.data?.find((candidate) => candidate.username === person);
  const personName = personEntry?.displayName ?? person ?? "";
  const filtered = group !== "all" || time !== "any";
  const attention = attentionOf(rows, unfinished, tr, names);

  const days: { day: string; rows: { row: Shown; sameWhere: boolean }[] }[] = [];
  for (const row of rows) {
    const day = localDay(row.event.occurredAt);
    const last = days.at(-1);
    if (last?.day === day) {
      const above = last.rows.at(-1)?.row.event;
      const sameWhere = above !== undefined && above.address === row.event.address && above.userAgent === row.event.userAgent
        && above.via === row.event.via;
      last.rows.push({ row, sameWhere });
    } else {
      days.push({ day, rows: [{ row, sameWhere: false }] });
    }
  }
  const today = localDay(new Date(now).toISOString());
  const yesterday = localDay(new Date(now - 24 * 60 * 60 * 1000).toISOString());
  const dayName = (day: string): string => (day === today ? t("securityLog.today") : day === yesterday ? t("securityLog.yesterday")
    : new Intl.DateTimeFormat(i18n.language, { weekday: "long", month: "long", day: "numeric", year: "numeric" }).format(new Date(`${day}T12:00:00`)));
  const personSearch = (username: string): string => {
    const changed = new URLSearchParams(params);
    changed.set("person", username);
    return `?${changed.toString()}`;
  };
  const summary = [
    person === null ? t("securityLog.personAll") : personName,
    t(`securityLog.groups.${group}`),
    t(`securityLog.times.${time}`),
  ].join(" · ");

  return (
    <PlacePage
      icon={ScrollText}
      title={person === null ? t("securityLog.place") : t("securityLog.personTitle", { name: personName })}
      purpose={person === null ? t("securityLog.purpose") : t("securityLog.personPurpose", { name: personName })}
      action={person === null ? undefined : (
        <Link to={{ search: (() => { const rest = new URLSearchParams(params); rest.delete("person"); return rest.toString(); })() }}
          className={buttonVariants({ variant: "secondary", size: "sm" })}>
          {t("securityLog.everyone")}
        </Link>
      )}
    >
      <div className="flex flex-col gap-3">
        <button
          type="button"
          aria-expanded={filtersOpen}
          aria-controls={filtersId}
          onClick={() => setFiltersOpen((open) => !open)}
          className="flex h-9 w-full items-center gap-2 rounded-md border border-border/70 px-3 text-start text-ui outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring sm:hidden"
        >
          <SlidersHorizontal aria-hidden className="size-4 shrink-0 text-text-secondary" />
          <span className="min-w-0 flex-1 truncate">{summary}</span>
          <ChevronDown aria-hidden className={cn("size-4 shrink-0 text-text-secondary transition-transform", filtersOpen && "rotate-180")} />
        </button>
        <fieldset id={filtersId} className={cn("flex-wrap items-start gap-x-4 gap-y-3 sm:flex", filtersOpen ? "flex" : "hidden")}>
          <legend className="sr-only">{t("securityLog.filters")}</legend>
          <div className="flex w-full min-w-0 flex-col gap-1.5 sm:w-60">
            <label htmlFor={personId} className="text-caption font-medium text-text-secondary">{t("securityLog.personLabel")}</label>
            <Combobox
              id={personId}
              value={person ?? EVERYONE}
              onValueChange={(value) => setFilter("person", value === EVERYONE ? null : value)}
              options={[
                { value: EVERYONE, label: t("securityLog.personAll") },
                ...(people.data ?? []).map((candidate) => ({ value: candidate.username, label: candidate.displayName, description: candidate.username, keywords: [candidate.username] })),
              ]}
            />
          </div>
          <div className="flex w-full min-w-0 flex-col gap-1.5 sm:w-48">
            <label htmlFor={groupId} className="text-caption font-medium text-text-secondary">{t("securityLog.groupLabel")}</label>
            <Select
              id={groupId}
              className="h-9 w-full"
              value={group}
              onValueChange={(value) => setFilter("what", value === "all" ? null : value)}
              options={(["all", ...KIND_GROUPS] as const).map((candidate) => ({ value: candidate, label: t(`securityLog.groups.${candidate}`) }))}
            />
          </div>
          <div className="flex w-full min-w-0 flex-col gap-1.5 sm:w-44">
            <label htmlFor={timeId} className="text-caption font-medium text-text-secondary">{t("securityLog.timeLabel")}</label>
            <Select
              id={timeId}
              className="h-9 w-full"
              value={time}
              onValueChange={(value) => setFilter("when", value === "any" ? null : value)}
              options={(Object.keys(TIMES) as Time[]).map((candidate) => ({ value: candidate, label: t(`securityLog.times.${candidate}`) }))}
            />
          </div>
        </fieldset>
      </div>
      {rows.length === 0 ? null : (
        <section aria-labelledby={attentionId} className="flex flex-col gap-2">
          <h2 id={attentionId} className="flex items-center gap-2 text-heading">
            {attention.length === 0
              ? <CircleCheck aria-hidden className="size-4 text-state-done-text" />
              : <CircleAlert aria-hidden className="size-4 text-state-problem-text" />}
            {attention.length === 0 ? t("securityLog.attention.none") : t("securityLog.attention.title")}
          </h2>
          {attention.length === 0 ? (
            <p className="text-ui text-pretty text-text-secondary">{t("securityLog.attention.noneHint")}</p>
          ) : (
            <ul className="flex flex-col gap-1">
              {attention.map((item) => (
                <li key={item.target}>
                  <a
                    href={`#entry-${item.target}`}
                    onClick={(click) => {
                      click.preventDefault();
                      const target = document.getElementById(`entry-${item.target}`);
                      target?.scrollIntoView({ block: "center" });
                      target?.focus({ preventScroll: true });
                    }}
                    className="rounded-[4px] text-ui text-foreground underline decoration-foreground/30 underline-offset-4 outline-none hover:decoration-foreground focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    {item.text}
                  </a>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
      <div className="flex flex-col gap-6">
        {first.status === "loading" ? <Loading /> : null}
        {first.status === "error" ? <ErrorMessage error={first.error} onRetry={() => invalidate(key)} /> : null}
        {first.data !== undefined && rows.length === 0 ? (
          filtered ? <Empty title={t("securityLog.noneFiltered")} hint={t("securityLog.noneFilteredHint")} /> : <Empty title={t("securityLog.none")} />
        ) : null}
        {days.map(({ day, rows: dayRows }) => (
          <section key={day} aria-label={dayName(day)} className="flex flex-col gap-2">
            <h2 className="text-caption font-medium text-text-secondary">{dayName(day)}</h2>
            <PlainList>
              {dayRows.map(({ row, sameWhere }) => (
                <EntryRow key={row.event.id} row={row} unfinished={unfinished.has(row.event.id)} sameWhere={sameWhere}
                  person={person} personSearch={personSearch} />
              ))}
            </PlainList>
          </section>
        ))}
        {own.error === undefined ? null : <ErrorMessage error={own.error} onRetry={loadOlder} />}
        {first.data === undefined ? null : next !== null ? (
          <div>
            <Button variant="secondary" onClick={loadOlder} disabled={own.loading}>
              {t("securityLog.older")}
            </Button>
          </div>
        ) : rows.length > 0 ? <p className="text-caption text-text-secondary">{t("securityLog.end")}</p> : null}
      </div>
    </PlacePage>
  );
}

/** One thing in view that needs the administrator's look, and the newest row it points to. */
interface AttentionItem {
  /** What it is, as a sentence. */
  readonly text: string;
  /** The id of the newest entry it is about. */
  readonly target: number;
}

/**
 * Collects what needs a look among the rows in view: refused attempts per person (or per address when nobody was
 * named), and sign-ins that stopped after a right password.
 *
 * @param rows - the rows, newest first
 * @param unfinished - the ids of unfinished second steps
 * @param tr - the translator
 * @param names - names people the way the sentences do
 * @returns the items, the most frequent first
 */
function attentionOf(rows: readonly Shown[], unfinished: ReadonlySet<number>, tr: Translator, names: Names): AttentionItem[] {
  const groups = new Map<string, { kind: "refused" | "unfinished"; count: number; target: number; name: string | null; address: string | null }>();
  for (const { event, described, times } of rows) {
    const kind = described.refused ? "refused" : unfinished.has(event.id) ? "unfinished" : null;
    if (kind === null) {
      continue;
    }
    const who = event.subject;
    const key = `${kind}:${who?.username ?? `@${event.address ?? ""}`}`;
    const found = groups.get(key);
    if (found === undefined) {
      const name = who === null ? null : who.displayName === null ? tr.t("formerAccount", { username: who.username })
        : names.ambiguous?.(who.displayName) === true ? `${who.displayName} (${who.username})` : who.displayName;
      groups.set(key, { kind, count: times, target: event.id, name, address: event.address });
    } else {
      found.count += times;
    }
  }
  return [...groups.values()].sort((a, b) => b.count - a.count).map((item) => ({
    target: item.target,
    text: item.kind === "unfinished"
      ? tr.t("attention.unfinished", { name: item.name ?? "", count: item.count })
      : item.name === null
        ? tr.t("attention.refusedFrom", { address: item.address ?? tr.t("attention.unknownAddress"), count: item.count })
        : tr.t("attention.refused", { name: item.name, count: item.count }),
  }));
}

/**
 * One row of the log: what happened, when, from where and through what, with the stored facts behind a disclosure.
 *
 * @param props - the row, whether it is an unfinished second step, whether it came from the same place as the row
 *   above, the person the view is limited to, and how to reach a person's own view
 * @returns the row
 */
function EntryRow({ row, unfinished, sameWhere, person, personSearch }: {
  row: Shown;
  unfinished: boolean;
  sameWhere: boolean;
  person: string | null;
  personSearch: (username: string) => string;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const { event, described, times } = row;
  const group = groupOf(event.kind);
  const Icon = described.refused ? ShieldX : unfinished ? CircleAlert : group === null ? ScrollText : GROUP_ICONS[group];
  const { browser, system } = deviceOf(event.userAgent);
  const device = browser !== null && system !== null ? t("securityLog.device", { browser, system }) : (browser ?? system);
  const where = [device, event.via === "BROWSER" ? null : t(`securityLog.viaShort.${event.via}`)]
    .filter((part): part is string => part !== null);
  // The address is set in the mono figures inside the sentence around it, whatever side of it the language puts it.
  const fromParts = t("securityLog.from", { address: "\u0000" }).split("\u0000");
  const time = new Intl.DateTimeFormat(i18n.language, { timeStyle: "short" }).format(new Date(event.occurredAt));
  const who = event.subject ?? event.actor;
  const name = who?.displayName ?? who?.username ?? "";
  const facts = Object.entries(event.details);
  const [open, setOpen] = useState(false);
  const detailsId = useId();
  return (
    <li id={`entry-${event.id}`} tabIndex={-1} className="group flex gap-3 py-3 outline-none focus-visible:ring-2 focus-visible:ring-ring">
      <span
        aria-hidden
        className={cn(
          "mt-0.5 inline-flex size-7 shrink-0 items-center justify-center rounded-[7px]",
          described.refused ? "bg-state-problem-wash text-state-problem-text"
            : unfinished ? "bg-state-outdated-wash text-state-outdated-text" : "bg-foreground/[0.06] text-text-secondary",
        )}
      >
        <Icon className="size-4" />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <div className="flex flex-wrap items-baseline gap-x-3 gap-y-0.5">
          <p className="min-w-0 flex-1 basis-60 text-ui text-pretty">
            {described.refused ? <span className="me-2 font-medium text-state-problem-text">{t("securityLog.refused")}</span> : null}
            {unfinished ? <span className="me-2 font-medium text-state-outdated-text">{t("securityLog.unfinished")}</span> : null}
            {described.parts.map((part, index) => (typeof part === "string" ? part : part.person.username === person || part.person.displayName === null ? (
              <span key={index}>{part.text}</span>
            ) : (
              <Link key={index} to={{ search: personSearch(part.person.username) }}
                className="rounded-[3px] underline decoration-foreground/25 underline-offset-[3px] outline-none hover:decoration-foreground focus-visible:ring-2 focus-visible:ring-ring">
                {part.text}
              </Link>
            )))}
            {times > 1 ? <span className="ms-2 figures whitespace-nowrap text-caption text-text-secondary">{t("securityLog.repeated", { count: times })}</span> : null}
          </p>
          <button
            type="button"
            aria-expanded={open}
            aria-controls={detailsId}
            aria-label={t("securityLog.detailsAt", { time })}
            onClick={() => setOpen((value) => !value)}
            className="inline-flex shrink-0 items-center gap-1 rounded-[4px] text-caption text-text-secondary underline decoration-foreground/20 underline-offset-[3px] outline-none hover:text-foreground hover:decoration-foreground focus-visible:ring-2 focus-visible:ring-ring"
          >
            <time dateTime={event.occurredAt} className="figures">{time}</time>
            <ChevronDown aria-hidden className={cn("size-3.5 transition-transform", open && "rotate-180")} />
          </button>
        </div>
        {unfinished ? <p className="text-caption text-pretty text-text-secondary">{t("securityLog.unfinishedHint", { name })}</p> : null}
        {described.notes.map((note) => (
          <p key={note} className="text-caption text-pretty text-text-secondary">{note}</p>
        ))}
        {sameWhere || (event.address === null && where.length === 0) ? null : (
          <p className="text-caption text-text-secondary">
            {event.address === null ? null : (
              <span>{fromParts[0]}<span className="font-mono">{shortAddress(event.address)}</span>{fromParts[1]}</span>
            )}
            {event.address !== null && where.length > 0 ? " · " : null}
            {where.join(" · ")}
          </p>
        )}
        {open ? (
          <div id={detailsId} className="text-caption">
          <dl aria-label={t("securityLog.detailsOf")} className="mt-1 grid grid-cols-[max-content_minmax(0,1fr)] gap-x-4 gap-y-1">
            <dt className="text-text-secondary">{t("securityLog.detailKind")}</dt>
            <dd className="font-mono break-all">{event.kind}</dd>
            <dt className="text-text-secondary">{t("securityLog.detailVia")}</dt>
            <dd>{t(`securityLog.via.${event.via}`)}</dd>
            {event.address === null ? null : (
              <>
                <dt className="text-text-secondary">{t("securityLog.detailAddress")}</dt>
                <dd className="font-mono break-all">{shortAddress(event.address)}</dd>
              </>
            )}
            {event.userAgent === null ? null : (
              <>
                <dt className="text-text-secondary">{t("securityLog.detailAgent")}</dt>
                <dd className="break-all">{event.userAgent}</dd>
              </>
            )}
            {facts.length === 0 ? null : (
              <>
                <dt className="text-text-secondary">{t("securityLog.detailFacts")}</dt>
                <dd className="font-mono break-all">{facts.map(([factName, value]) => `${factName}: ${value}`).join(" · ")}</dd>
              </>
            )}
          </dl>
          </div>
        ) : null}
      </div>
    </li>
  );
}
