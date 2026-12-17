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
 * Turns a security log entry into the sentence an administrator reads: "Anna signed in with Keycloak", with the
 * facts that matter as short notes below it. Machine names (kinds, provider keys, project ids) never reach the
 * sentence; they stay under the entry's details.
 *
 * @packageDocumentation
 */

import type { SecurityEvent, SecurityEventPerson } from "@/api/securityLog";

/** Translates catalog keys below `securityLog.`. */
export interface Translator {
  /**
   * Translates a key.
   *
   * @param key - the key below `securityLog.`, such as `kinds.SIGNED_OUT`
   * @param values - the values of its placeholders
   * @returns the text
   */
  readonly t: (key: string, values?: Readonly<Record<string, unknown>>) => string;
  /**
   * Tells whether a key has a text.
   *
   * @param key - the key below `securityLog.`
   * @returns whether it exists
   */
  readonly has: (key: string) => boolean;
}

/** Human names for the machine names entries carry. */
export interface Names {
  /**
   * Names a project.
   *
   * @param id - its id
   * @returns its name, or `null` if it is unknown
   */
  readonly project: (id: string) => string | null;
  /**
   * Names an organization.
   *
   * @param slug - its short name
   * @returns its name, or `null` if it is unknown
   */
  readonly organization: (slug: string) => string | null;
  /**
   * Names a sign-in provider.
   *
   * @param key - its key
   * @returns its button text, or `null` if it is unknown
   */
  readonly provider: (key: string) => string | null;
  /**
   * Names a project role.
   *
   * @param role - the role, such as `EDITOR`
   * @returns its name
   */
  readonly role: (role: string) => string;
  /**
   * Writes a calendar day or an instant in the interface language.
   *
   * @param value - a day (`YYYY-MM-DD`) or an ISO-8601 instant
   * @returns the date in words
   */
  readonly date: (value: string) => string;
  /**
   * Tells whether two accounts in view share a display name, so the login name must tell them apart.
   *
   * @param displayName - the display name
   * @returns whether more than one account has it
   */
  readonly ambiguous?: (displayName: string) => boolean;
}

/** A piece of a sentence: plain text, or a person the reader can follow to their own view of the log. */
export type SentencePart = string | { readonly person: SecurityEventPerson; readonly text: string };

/** An entry as a sentence. */
export interface Described {
  /** What happened, as one sentence without a final period. */
  readonly sentence: string;
  /** The same sentence in pieces, with the people it names apart from the text around them. */
  readonly parts: readonly SentencePart[];
  /** Short facts below the sentence, such as why a sign-in was refused. */
  readonly notes: readonly string[];
  /** Whether something was refused: a sign-in, a link, a change that protects the last administrator. */
  readonly refused: boolean;
}

/** The kinds that are a refusal and draw the administrator's eye. */
const REFUSALS = new Set(["SIGN_IN_FAILED", "SIGN_IN_THROTTLED", "LINK_REFUSED", "LAST_ADMINISTRATOR_PROTECTED"]);

/** The facts written as a count note, in the order they are listed. */
const COUNT_FACTS = ["endedSessions", "revokedTokens", "projects", "handedOver", "disconnected", "retryAfterSeconds", "undone", "rejectedSuggestions", "suppressed"];

/**
 * Names a person of an entry for a sentence.
 *
 * @param person - the person, or `null`
 * @param fallback - the text for nobody
 * @param tr - the translator
 * @param names - tells whether a display name is shared
 * @returns the display name (with the login name when another account shares it), the username of a deleted account,
 *   or the fallback
 */
function personName(person: SecurityEventPerson | null, fallback: string, tr: Translator, names: Names): string {
  if (person === null) {
    return fallback;
  }
  if (person.displayName === null) {
    return tr.t("formerAccount", { username: person.username });
  }
  return names.ambiguous?.(person.displayName) === true ? `${person.displayName} (${person.username})` : person.displayName;
}

/** Stands for the actor while a sentence is put together, so the name can be found in it again. */
const ACTOR = "\u0001";

/** Stands for the subject while a sentence is put together. */
const SUBJECT = "\u0002";

/**
 * Tells whether the actor of an entry is also its subject: somebody doing something to their own account.
 *
 * @param event - the entry
 * @returns whether both name the same account
 */
function self(event: SecurityEvent): boolean {
  return event.actor !== null && event.subject !== null && event.actor.username === event.subject.username;
}

/**
 * Chooses the sentence of an entry: the key below `kinds.` for its kind and, where the sentence depends on the
 * entry's facts, its case.
 *
 * @param event - the entry
 * @returns the key below `kinds.`
 */
export function sentenceKey(event: SecurityEvent): string {
  const d = event.details;
  const kind = event.kind;
  const own = self(event);
  switch (kind) {
    case "SIGN_IN_FAILED":
      if (d.method === "back-channel-logout") {
        return `${kind}.backChannel`;
      }
      if (d.purpose === "confirm" && event.subject !== null) {
        return `${kind}.confirm`;
      }
      return `${kind}.${event.subject === null ? "unknown" : "named"}`;
    case "SIGN_IN_THROTTLED":
      return `${kind}.${event.subject === null ? "unknown" : "named"}`;
    case "SIGN_IN_SECOND_STEP":
      return `${kind}.${d.step === "SET_UP_SECOND_FACTOR" ? "SET_UP_SECOND_FACTOR" : "SECOND_FACTOR"}`;
    case "PASSWORD_SET_BY_LINK":
    case "LINK_CREATED":
      return `${kind}.${d.purpose === "INVITE" || d.purpose === "RECOVERY" ? d.purpose : "RESET"}`;
    case "ACCOUNT_CREATED":
      return `${kind}.${event.actor === null && d.provider !== undefined ? "byProvider" : "byPerson"}`;
    case "ADMINISTRATOR_GRANTED":
      if (d.group !== undefined) {
        return `${kind}.byProvider`;
      }
      return `${kind}.${event.actor === null ? "onHost" : "byPerson"}`;
    case "ADMINISTRATOR_REVOKED":
      return `${kind}.${d.group === undefined ? "byPerson" : "byProvider"}`;
    case "LAST_ADMINISTRATOR_PROTECTED":
      return `${kind}.${["disable", "revoke", "delete", "remove"].includes(d.change ?? "") ? d.change : "disable"}`;
    case "SESSIONS_ENDED":
      if (d.how === "back-channel-logout") {
        return `${kind}.backChannel`;
      }
      return `${kind}.${event.actor === null ? "onHost" : "byPerson"}`;
    case "LINK_CANCELED":
      return `${kind}.${d.reason === "replaced" ? "replaced" : "canceled"}`;
    case "TOKEN_REVOKED":
      if (d.token === undefined) {
        return `${kind}.many`;
      }
      return `${kind}.${own ? "self" : "other"}`;
    case "PROJECT_ROLE_CHANGED":
      if (d.reason === "handedOver") {
        return `${kind}.handedOver`;
      }
      if (d.previousRole === undefined) {
        return `${kind}.${own ? "addedSelf" : "added"}`;
      }
      return `${kind}.changed`;
    case "PROJECT_MEMBER_REMOVED":
      if (d.reason === "removedFromStudio") {
        return `${kind}.removedFromStudio`;
      }
      return `${kind}.${own ? "self" : "other"}`;
    case "SETTINGS_CHANGED":
      return `${kind}.${event.actor === null ? "onHost" : "byPerson"}`;
    case "HOST_RECOVERY":
      return `${kind}.${["reset-link", "reset-link --clear-2fa", "enable-local-login", "grant-admin"].includes(d.command ?? "") ? d.command : "other"}`;
    case "SECOND_FACTOR_REMOVED":
      if (d.factor === "recovery-code") {
        return `${kind}.usedCode`;
      }
      return `${kind}.${own || event.actor === null ? "self" : "other"}`;
    case "IDENTITY_LINKED":
      return `${kind}.${d.how === "invitation" || d.how === "new-account" ? d.how : "account"}`;
    case "IDENTITY_UNLINKED":
      if (d.how === "removed") {
        return `${kind}.removed`;
      }
      return `${kind}.${own ? "self" : "other"}`;
    case "PROVIDER_CHANGED":
      return `${kind}.${d.change === "created" || d.change === "deleted" ? d.change : "changed"}`;
    case "PASSWORD_CHANGED":
      return `${kind}.${d.first === "true" ? "first" : "changed"}`;
    case "ORGANIZATION_MEMBERSHIP_CHANGED": {
      const team = d.team !== undefined;
      if (d.reason === "handedOver") {
        return `${kind}.handedOver`;
      }
      if (d.change === "roleChanged") {
        return `${kind}.roleChanged`;
      }
      const removed = d.change === "removed";
      if (team && d.provider !== undefined) {
        return `${kind}.${removed ? "removedByProvider" : "addedByProvider"}`;
      }
      return `${kind}.${removed ? "removed" : "added"}${team ? "Team" : ""}${own ? "Self" : ""}`;
    }
    case "EMAIL_CHANGED":
      return `${kind}.${d.change === "removed" ? "removed" : "set"}${own ? "Self" : "Other"}`;
    case "PROJECT_ACCESS_END_CHANGED":
      return `${kind}.${d.accessUntil === undefined || d.accessUntil === "none" ? "none" : "set"}`;
    case "ORGANIZATION_CHANGED": {
      const change = d.change ?? "renamed";
      if (change === "groupMapped" || change === "groupUnmapped" || change === "suggestionChanged" || change === "suggestionRemoved") {
        return `${kind}.${change}`;
      }
      const verb = ["created", "renamed", "deleted"].includes(change) ? change : "renamed";
      return d.team === undefined ? `${kind}.${verb}` : `${kind}.team${verb.charAt(0).toUpperCase()}${verb.slice(1)}`;
    }
    case "TEAM_PROJECT_ROLE_CHANGED":
      return `${kind}.${d.role === undefined ? "removed" : "set"}`;
    case "PROJECT_MOVED":
      return `${kind}.${d.organization === undefined ? "toPeople" : "toOrganization"}`;
    case "FOLDER_ACCESS_CHANGED":
      return `${kind}.${d.change === "deleted" || d.change === "restored" ? d.change : "set"}`;
    case "PATH_LIMITS_CHANGED":
      return `${kind}.${d.lifted === "true" ? "lifted" : "applied"}`;
    case "AGENT_CHANGED":
      return `${kind}.${(d.changed ?? "").split(",").some((field) => field === "grant" || field === "mode") ? "access" : "other"}`;
    case "AGENT_REVOKED":
      if (d.reason === "expired") {
        return `${kind}.expired`;
      }
      return `${kind}.${own || event.subject === null ? "self" : "other"}`;
    case "AGENT_KEY_REVOKED":
      return `${kind}.${own || event.subject === null ? "self" : "other"}`;
    case "LEGAL_DOCUMENT_CHANGED":
      return `${kind}.${{ CREATED: "created", DELETED: "deleted", DRAFT_DELETED: "draftDeleted" }[d.change ?? ""] ?? "changed"}`;
    case "AGENTS_SWITCHED": {
      const on = d.on === "true" ? "On" : "Off";
      if (d.what === "redirects" || d.what === "limits") {
        return `${kind}.${d.what}`;
      }
      if (d.what === "registration" || d.what === "keys") {
        return `${kind}.${d.what}${on}`;
      }
      return `${kind}.${d.project === undefined ? "agents" : "project"}${on}`;
    }
    default:
      return kind;
  }
}

/**
 * Names the setting an entry changed.
 *
 * @param setting - the stored name, such as `smtp.host`
 * @param tr - the translator
 * @returns the setting in words
 */
function settingName(setting: string | undefined, tr: Translator): string {
  const name = setting === undefined ? "other" : setting.startsWith("smtp") ? "smtp" : setting;
  return tr.has(`settings.${name}`) ? tr.t(`settings.${name}`) : tr.t("settings.other");
}

/**
 * Describes an entry.
 *
 * @param event - the entry
 * @param tr - the translator
 * @param names - names for the machine names it carries
 * @returns its sentence, notes and whether it is a refusal
 */
export function describe(event: SecurityEvent, tr: Translator, names: Names): Described {
  const d = event.details;
  const provider = d.provider === undefined ? "" : (names.provider(d.provider) ?? d.provider);
  const actorFallback = event.via === "HOST" ? tr.t("someoneOnHost") : event.via === "SERVER" ? tr.t("parison") : tr.t("someone");
  const method = d.method !== undefined && tr.has(`methods.${d.method}`) ? tr.t(`methods.${d.method}`, { provider }) : "";
  const purpose = d.purpose !== undefined && tr.has(`purposes.${d.purpose}`) ? tr.t(`purposes.${d.purpose}`) : tr.t("purposes.RESET");
  const factor = d.factor !== undefined && tr.has(`factors.${d.factor}`) ? tr.t(`factors.${d.factor}`) : (d.factor ?? "");
  const orgRole = d.role !== undefined && tr.has(`orgRoles.${d.role}`) ? tr.t(`orgRoles.${d.role}`) : null;
  const role = d.role === undefined ? "" : event.kind === "ORGANIZATION_MEMBERSHIP_CHANGED" ? (orgRole ?? d.role) : names.role(d.role);
  const fields = (d.change ?? "").split(",").filter((field) => field !== "")
    .map((field) => (tr.has(`providerFields.${field}`) ? tr.t(`providerFields.${field}`) : field))
    .join(", ");
  const values = {
    actor: event.actor === null ? actorFallback : ACTOR,
    subject: event.subject === null ? tr.t("unknownAccount") : SUBJECT,
    method,
    provider,
    purpose,
    factor,
    role,
    previousRole: d.previousRole === undefined ? "" : names.role(d.previousRole),
    project: d.project === undefined ? "" : (names.project(d.project) ?? tr.t("deletedProject")),
    organization: d.organization === undefined ? "" : (names.organization(d.organization) ?? d.organization),
    team: d.team ?? tr.t("unknownTeam"),
    group: d.group ?? "",
    label: d.label ?? "",
    token: d.token ?? "",
    setting: settingName(d.setting, tr),
    day: d.accessUntil === undefined || d.accessUntil === "none" ? tr.t("noDay") : names.date(d.accessUntil),
    folder: d.folder ?? "",
    fields,
    agent: d.name ?? tr.t("unnamedAgent"),
    client: d.clientName ?? d.client ?? tr.t("unnamedAgent"),
  };
  const key = sentenceKey(event);
  const text = (tr.has(`kinds.${key}`) ? tr.t(`kinds.${key}`, values) : event.kind).replace(/\s+/g, " ").trim();
  // A sentence may start with a placeholder such as a setting's name, which is written in lower case.
  const capitalized = text.charAt(0).toLocaleUpperCase() + text.slice(1);
  const parts: SentencePart[] = capitalized.split(new RegExp(`(${ACTOR}|${SUBJECT})`)).filter((part) => part !== "").map((part) => {
    const person = part === ACTOR ? event.actor : part === SUBJECT ? event.subject : null;
    return person === null ? part : { person, text: personName(person, "", tr, names) };
  });
  const sentence = parts.map((part) => (typeof part === "string" ? part : part.text)).join("");
  return { sentence, parts, notes: notesOf(event, tr, names, provider), refused: REFUSALS.has(event.kind) };
}

/**
 * Lists the short facts of an entry worth a line below its sentence.
 *
 * @param event - the entry
 * @param tr - the translator
 * @param names - names for the machine names it carries
 * @param provider - the provider's name, empty when the entry names none
 * @returns the notes, in a fixed order
 */
function notesOf(event: SecurityEvent, tr: Translator, names: Names, provider: string): string[] {
  const d = event.details;
  const notes: string[] = [];
  if (event.kind === "SIGN_IN_FAILED" || event.kind === "LINK_REFUSED") {
    const reason = d.reason ?? (event.kind === "SIGN_IN_FAILED" && d.method !== "back-channel-logout" ? "wrong" : undefined);
    if (reason !== undefined && tr.has(`reasons.${reason}`)) {
      notes.push(tr.t(`reasons.${reason}`, { provider }));
    }
  }
  if (event.kind === "SIGN_IN_FAILED" && d.purpose === "confirm") {
    notes.push(tr.t("reasons.confirm"));
  }
  if (event.kind === "LINK_REDEEMED" && d.method !== undefined && tr.has(`methods.${d.method}`)) {
    notes.push(tr.t("facts.method", { method: tr.t(`methods.${d.method}`, { provider }) }));
  }
  if (event.kind === "LINK_CREATED" && d.expiresAt !== undefined) {
    notes.push(tr.t("facts.expiresAt", { time: names.date(d.expiresAt) }));
  }
  if (event.kind === "SECOND_FACTOR_REMOVED" && d.left !== undefined) {
    notes.push(tr.t("facts.left", { count: Number(d.left) }));
  }
  if (event.kind === "SETTINGS_CHANGED" && d.value !== undefined && !(d.setting ?? "").startsWith("smtp")) {
    const value = tr.has(`values.${d.value}`) ? tr.t(`values.${d.value}`) : d.value;
    notes.push(tr.t("facts.value", { value }));
  }
  if ((event.kind === "ACCOUNT_DELETED" || event.kind === "ACCOUNT_ENABLED") && d.state !== undefined && tr.has(`states.${d.state}`)) {
    notes.push(tr.t("facts.state", { state: tr.t(`states.${d.state}`) }));
  }
  if (event.kind === "FOLDER_ACCESS_CHANGED" && d.change === "set") {
    for (const [side, teams, people] of [["view", d.viewTeams, d.viewPeople], ["edit", d.editTeams, d.editPeople]] as const) {
      if (d[side] === "restricted") {
        const who = [teams, people].filter((part) => part !== undefined && part !== "").join(", ");
        notes.push(tr.t(`facts.${side}Restricted`, { who: who === "" ? tr.t("facts.onlyAdministrators") : who }));
      }
    }
  }
  if (event.kind === "AGENT_CONNECTED" && d.redirectHost !== undefined && d.redirectHost !== "") {
    notes.push(tr.t("facts.redirectHost", { host: d.redirectHost }));
  }
  if ((event.kind === "AGENT_CONNECTED" || event.kind === "AGENT_CHANGED") && d.mode !== undefined && tr.has(`agentModes.${d.mode}`)) {
    notes.push(tr.t("facts.agentMode", { mode: tr.t(`agentModes.${d.mode}`) }));
  }
  for (const fact of COUNT_FACTS) {
    const value = d[fact];
    if (value !== undefined && Number(value) > 0) {
      notes.push(tr.t(`facts.${fact}`, { count: Number(value) }));
    }
  }
  return notes;
}

/**
 * Writes a network address the short way people know it: an IPv6 address with its leading zeros dropped and its
 * longest run of zero groups as `::`, such as `::1` for `0:0:0:0:0:0:0:1`; anything else as it is.
 *
 * @example
 * ```ts
 * shortAddress("0:0:0:0:0:0:0:1"); // "::1"
 * shortAddress("2001:0db8:0:0:0:0:0:0042"); // "2001:db8::42"
 * shortAddress("10.0.0.4"); // "10.0.0.4"
 * ```
 *
 * @param address - the address as the server stored it
 * @returns the address to show
 */
export function shortAddress(address: string): string {
  const groups = address.split(":");
  if (groups.length !== 8 || !groups.every((group) => /^[0-9a-fA-F]{1,4}$/.test(group))) {
    return address;
  }
  const short = groups.map((group) => group.replace(/^0+(?=.)/, "").toLowerCase());
  let start = -1;
  let length = 0;
  for (let at = 0; at < short.length; at += 1) {
    let end = at;
    while (end < short.length && short[end] === "0") {
      end += 1;
    }
    if (end - at > length && end - at > 1) {
      start = at;
      length = end - at;
    }
    at = Math.max(at, end);
  }
  if (start === -1) {
    return short.join(":");
  }
  return `${short.slice(0, start).join(":")}::${short.slice(start + length).join(":")}`;
}

/**
 * Names the browser and system of a user agent, as the sessions list of an account does.
 *
 * @param userAgent - the `User-Agent` header, or `null`
 * @returns the browser and the system, each `null` when it is not recognized
 */
export function deviceOf(userAgent: string | null): { browser: string | null; system: string | null } {
  const agent = (userAgent ?? "").toLowerCase();
  const browsers: readonly [string, string][] = [
    ["edg/", "Edge"], ["opr/", "Opera"], ["firefox/", "Firefox"], ["chrome/", "Chrome"], ["chromium/", "Chromium"], ["safari/", "Safari"],
  ];
  const systems: readonly [string, string][] = [
    ["iphone", "iOS"], ["ipad", "iPadOS"], ["android", "Android"], ["windows", "Windows"], ["mac os x", "macOS"], ["cros", "ChromeOS"], ["linux", "Linux"],
  ];
  const find = (list: readonly [string, string][]): string | null => list.find(([token]) => agent.includes(token))?.[1] ?? null;
  return { browser: find(browsers), system: find(systems) };
}

/**
 * Finds the second steps of sign-ins that were never finished: a right password, then no successful sign-in of the
 * same account within ten minutes. Only the entries at hand are looked at, which is enough because the log is read
 * newest first, so the later sign-ins are always loaded before the step they finish.
 *
 * @param events - the entries, newest first
 * @returns the ids of the unfinished steps
 */
export function unfinishedSteps(events: readonly SecurityEvent[]): ReadonlySet<number> {
  const unfinished = new Set<number>();
  const window = 10 * 60 * 1000;
  events.forEach((event, index) => {
    if (event.kind !== "SIGN_IN_SECOND_STEP" || event.subject === null) {
      return;
    }
    const at = Date.parse(event.occurredAt);
    const finished = events.slice(0, index).some((later) => later.kind === "SIGN_IN_SUCCEEDED"
      && later.subject?.username === event.subject?.username
      && Date.parse(later.occurredAt) - at <= window && Date.parse(later.occurredAt) >= at);
    if (!finished) {
      unfinished.add(event.id);
    }
  });
  return unfinished;
}
