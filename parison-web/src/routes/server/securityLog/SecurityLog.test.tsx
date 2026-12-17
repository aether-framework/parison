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
 * Tests of the Security log place: the sentences entries read as in every language, refusals and unfinished second
 * steps, folding repeated entries, the per-person view, and the filters and pages it asks the server for.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18next from "i18next";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe as group, expect, it, vi } from "vitest";

import type { SecurityEvent, SecurityEventPage, SecurityEventQuery } from "@/api/securityLog";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { KINDS_BY_GROUP } from "@/routes/server/securityLog/kinds";
import { fold, SecurityLog } from "@/routes/server/securityLog/SecurityLog";
import { describe, deviceOf, sentenceKey, shortAddress, unfinishedSteps, type Names, type Translator } from "@/routes/server/securityLog/sentence";

/**
 * Builds an entry with sensible defaults.
 *
 * @param change - what differs from the defaults
 * @returns the entry
 */
function entry(change: Partial<SecurityEvent>): SecurityEvent {
  return {
    id: 1,
    occurredAt: "2026-11-27T10:42:00Z",
    kind: "SIGN_IN_SUCCEEDED",
    via: "BROWSER",
    actor: { username: "anna", displayName: "Anna" },
    subject: { username: "anna", displayName: "Anna" },
    address: "10.0.0.4",
    userAgent: "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0",
    details: { method: "password" },
    ...change,
  };
}

const api = vi.hoisted(() => ({
  pages: [] as SecurityEventPage[],
  asked: [] as SecurityEventQuery[],
}));

vi.mock("@/api/securityLog", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/securityLog")>()),
  getSecurityEvents: (query: SecurityEventQuery) => {
    api.asked.push(query);
    return Promise.resolve(api.pages.shift() ?? { events: [], next: null });
  },
}));

vi.mock("@/api/admin", () => ({
  adminKeys: { people: "/api/v1/people" },
  getPeople: () => Promise.resolve([{ username: "anna", displayName: "Anna" }, { username: "aiko", displayName: "Aiko" }]),
}));

vi.mock("@/api/parison", () => ({
  keys: { projects: "/api/v1/projects" },
  getProjects: () => Promise.resolve([{ id: "p-1", name: "Starfall" }]),
}));

vi.mock("@/api/organizations", () => ({
  organizationKeys: { all: "/api/v1/organizations" },
  getOrganizations: () => Promise.resolve([{ slug: "starfall-studio", name: "Starfall Studio" }]),
}));

vi.mock("@/api/providers", () => ({
  providerKeys: { all: "/api/v1/server/sign-in/providers" },
  getProviders: () => Promise.resolve([{ key: "keycloak", label: "Keycloak" }]),
}));

/**
 * The translator of a language, as the place builds it.
 *
 * @param language - the language
 * @returns the translator
 */
function translator(language: string): Translator {
  const t = i18next.getFixedT(language);
  return { t: (key, values) => t(`securityLog.${key}`, values ?? {}), has: (key) => i18next.exists(`securityLog.${key}`, { lng: language }) };
}

/**
 * Finds the paragraph of a row whose sentence ends with a text, whatever links the names in it are.
 *
 * @param text - the sentence
 * @returns the matcher
 */
function sentence(text: string): (content: string, element: Element | null) => boolean {
  return (_, element) => element?.tagName === "P" && (element.textContent ?? "").endsWith(text);
}

/** Names as the place would find them. */
const NAMES: Names = {
  project: (id) => (id === "p-1" ? "Starfall" : null),
  organization: (slug) => (slug === "starfall-studio" ? "Starfall Studio" : null),
  provider: (key) => (key === "keycloak" ? "Keycloak" : null),
  role: (role) => role.charAt(0) + role.slice(1).toLowerCase(),
  date: (value) => value,
};

/** One entry of every kind, with the facts its sentence depends on in each case. */
const CASES: SecurityEvent[] = [
  entry({ kind: "SETUP_COMPLETED", details: {} }),
  entry({ kind: "SIGN_IN_SUCCEEDED", details: { method: "provider", provider: "keycloak" } }),
  entry({ kind: "SIGN_IN_FAILED", actor: null, details: { method: "password" } }),
  entry({ kind: "SIGN_IN_FAILED", actor: null, subject: null, details: { method: "password" } }),
  entry({ kind: "SIGN_IN_FAILED", details: { method: "password", purpose: "confirm" } }),
  entry({ kind: "SIGN_IN_FAILED", actor: null, subject: null, details: { method: "back-channel-logout", provider: "keycloak", reason: "invalid-token" } }),
  entry({ kind: "SIGN_IN_THROTTLED", details: { method: "password", retryAfterSeconds: "4" } }),
  entry({ kind: "SIGN_IN_THROTTLED", subject: null, details: { method: "password" } }),
  entry({ kind: "SIGN_IN_SECOND_STEP", details: { step: "SECOND_FACTOR" } }),
  entry({ kind: "SIGN_IN_SECOND_STEP", details: { step: "SET_UP_SECOND_FACTOR" } }),
  entry({ kind: "SIGNED_OUT", details: {} }),
  entry({ kind: "PASSWORD_CHANGED", details: { endedSessions: "2", revokedTokens: "0" } }),
  entry({ kind: "PASSWORD_CHANGED", details: { first: "true", endedSessions: "0", revokedTokens: "0" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", actor: null, details: { organization: "starfall-studio", role: "OWNER", change: "roleChanged", reason: "handedOver" } }),
  ...["INVITE", "RESET", "RECOVERY"].map((purpose) => entry({ kind: "PASSWORD_SET_BY_LINK", details: { purpose } })),
  entry({ kind: "ACCOUNT_CREATED", subject: { username: "aiko", displayName: "Aiko" }, details: { state: "INVITED" } }),
  entry({ kind: "ACCOUNT_CREATED", actor: null, details: { provider: "keycloak" } }),
  entry({ kind: "ACCOUNT_RENAMED", details: {} }),
  entry({ kind: "ACCOUNT_DISABLED", details: { endedSessions: "1" } }),
  entry({ kind: "ACCOUNT_ENABLED", details: { state: "ACTIVE" } }),
  entry({ kind: "ADMINISTRATOR_GRANTED", details: {} }),
  entry({ kind: "ADMINISTRATOR_GRANTED", actor: null, via: "HOST", details: {} }),
  entry({ kind: "ADMINISTRATOR_GRANTED", actor: null, details: { provider: "keycloak", group: "admins" } }),
  entry({ kind: "ADMINISTRATOR_REVOKED", details: {} }),
  entry({ kind: "ADMINISTRATOR_REVOKED", actor: null, details: { provider: "keycloak", group: "admins" } }),
  ...["disable", "revoke", "delete", "remove"].map((change) => entry({ kind: "LAST_ADMINISTRATOR_PROTECTED", details: { change } })),
  entry({ kind: "SESSIONS_ENDED", details: { endedSessions: "3" } }),
  entry({ kind: "SESSIONS_ENDED", actor: null, via: "HOST", details: {} }),
  entry({ kind: "SESSIONS_ENDED", actor: null, details: { provider: "keycloak", how: "back-channel-logout", endedSessions: "1" } }),
  ...["INVITE", "RESET", "RECOVERY"].map((purpose) => entry({ kind: "LINK_CREATED", details: { purpose, expiresAt: "2026-12-04T10:00:00Z" } })),
  entry({ kind: "LINK_CANCELED", details: { purpose: "INVITE", reason: "canceled" } }),
  entry({ kind: "LINK_CANCELED", details: { purpose: "RESET", reason: "replaced" } }),
  entry({ kind: "LINK_REDEEMED", details: { purpose: "INVITE", method: "passkey" } }),
  ...["used", "canceled", "expired", "disabled", "state"].map((reason) => entry({ kind: "LINK_REFUSED", details: { purpose: "RESET", reason } })),
  entry({ kind: "TOKEN_CREATED", details: { token: "ci" } }),
  entry({ kind: "TOKEN_REVOKED", details: { token: "ci" } }),
  entry({ kind: "TOKEN_REVOKED", actor: { username: "erik", displayName: "Erik" }, details: { token: "ci" } }),
  entry({ kind: "TOKEN_REVOKED", details: { count: "3" } }),
  entry({ kind: "PROJECT_ROLE_CHANGED", actor: { username: "erik", displayName: "Erik" }, details: { project: "p-1", role: "EDITOR" } }),
  entry({ kind: "PROJECT_ROLE_CHANGED", details: { project: "p-1", role: "ADMIN", previousRole: "EDITOR" } }),
  entry({ kind: "PROJECT_ROLE_CHANGED", details: { project: "p-1", role: "OWNER", previousRole: "ADMIN", reason: "handedOver" } }),
  entry({ kind: "PROJECT_MEMBER_REMOVED", details: { project: "p-1", role: "EDITOR" } }),
  entry({ kind: "PROJECT_MEMBER_REMOVED", actor: { username: "erik", displayName: "Erik" }, details: { project: "gone", role: "EDITOR" } }),
  entry({ kind: "PROJECT_MEMBER_REMOVED", details: { project: "p-1", role: "EDITOR", reason: "removedFromStudio" } }),
  ...["public-url", "smtp.host", "local-login", "second-factor.required-for", "second-factor.grace",
    "legal.gate-tokens", "legal.security-contact", "legal.fallback-language"].map((setting) =>
    entry({ kind: "SETTINGS_CHANGED", subject: null, details: { setting, value: "EVERYONE" } })),
  entry({ kind: "SETTINGS_CHANGED", actor: null, subject: null, via: "HOST", details: { setting: "local-login", value: "EVERYONE" } }),
  ...["reset-link", "reset-link --clear-2fa", "enable-local-login", "grant-admin", "new-command"].map((command) =>
    entry({ kind: "HOST_RECOVERY", actor: null, via: "HOST", details: { command } })),
  ...["totp", "passkey", "recovery-codes"].map((factor) => entry({ kind: "SECOND_FACTOR_ADDED", details: { factor } })),
  entry({ kind: "SECOND_FACTOR_REMOVED", details: { factor: "totp" } }),
  entry({ kind: "SECOND_FACTOR_REMOVED", actor: { username: "erik", displayName: "Erik" }, details: { factor: "passkey", count: "2" } }),
  entry({ kind: "SECOND_FACTOR_REMOVED", details: { factor: "recovery-code", left: "3" } }),
  ...["invitation", "account", "new-account"].map((how) => entry({ kind: "IDENTITY_LINKED", details: { provider: "keycloak", how } })),
  entry({ kind: "IDENTITY_UNLINKED", details: { provider: "keycloak", how: "account" } }),
  entry({ kind: "IDENTITY_UNLINKED", actor: { username: "erik", displayName: "Erik" }, details: { provider: "keycloak", how: "removed" } }),
  entry({ kind: "PROVIDER_CHANGED", subject: null, details: { provider: "keycloak", change: "created", type: "OIDC" } }),
  entry({ kind: "PROVIDER_CHANGED", subject: null, details: { provider: "keycloak", change: "deleted", disconnected: "2" } }),
  entry({ kind: "PROVIDER_CHANGED", subject: null, details: { provider: "keycloak", change: "button,secret" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", details: { organization: "starfall-studio", role: "OWNER", change: "added" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", details: { organization: "starfall-studio", team: "Artists", change: "added" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", actor: null, details: { organization: "starfall-studio", team: "Artists", change: "added", provider: "keycloak" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", details: { organization: "starfall-studio", role: "MEMBER", change: "removed" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", details: { organization: "starfall-studio", team: "Artists", change: "removed" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", actor: null, details: { organization: "starfall-studio", team: "Artists", change: "removed", provider: "keycloak" } }),
  entry({ kind: "ORGANIZATION_MEMBERSHIP_CHANGED", details: { organization: "starfall-studio", role: "OWNER", change: "roleChanged" } }),
  entry({ kind: "ACCOUNT_REMOVED", details: { projects: "2", handedOver: "1", endedSessions: "1", revokedTokens: "0" } }),
  entry({ kind: "ACCOUNT_DELETED", subject: { username: "old", displayName: null }, details: { state: "DISABLED", handedOver: "0" } }),
  ...["set", "removed"].flatMap((change) => [
    entry({ kind: "EMAIL_CHANGED", details: { change } }),
    entry({ kind: "EMAIL_CHANGED", actor: { username: "erik", displayName: "Erik" }, details: { change } }),
  ]),
  entry({ kind: "LINK_EMAILED", details: { purpose: "INVITE" } }),
  entry({ kind: "PASSWORD_RESET_REQUESTED", actor: null, details: { address: "10.0.0.9" } }),
  entry({ kind: "OWN_SESSIONS_ENDED", details: { endedSessions: "1" } }),
  entry({ kind: "PROJECT_ACCESS_END_CHANGED", details: { project: "p-1", accessUntil: "2026-12-31" } }),
  entry({ kind: "PROJECT_ACCESS_END_CHANGED", details: { project: "p-1", accessUntil: "none" } }),
  entry({ kind: "PROJECT_ACCESS_ENDED", actor: null, via: "SERVER", details: { project: "p-1", role: "EDITOR", accessUntil: "2026-11-26" } }),
  ...["created", "renamed", "deleted"].flatMap((change) => [
    entry({ kind: "ORGANIZATION_CHANGED", subject: null, details: { organization: "starfall-studio", change } }),
    entry({ kind: "ORGANIZATION_CHANGED", subject: null, details: { organization: "starfall-studio", team: "Artists", change } }),
  ]),
  ...["groupMapped", "groupUnmapped"].map((change) => entry({ kind: "ORGANIZATION_CHANGED", subject: null,
    details: { organization: "starfall-studio", team: "Artists", change, provider: "keycloak", group: "artists" } })),
  ...["suggestionChanged", "suggestionRemoved"].map((change) => entry({ kind: "ORGANIZATION_CHANGED", subject: null,
    details: { organization: "starfall-studio", team: "Artists", change } })),
  entry({ kind: "TEAM_PROJECT_ROLE_CHANGED", subject: null, details: { project: "p-1", team: "Artists", role: "EDITOR" } }),
  entry({ kind: "TEAM_PROJECT_ROLE_CHANGED", subject: null, details: { project: "p-1", team: "Artists", previousRole: "EDITOR" } }),
  entry({ kind: "PROJECT_MOVED", subject: null, details: { project: "p-1", organization: "starfall-studio" } }),
  entry({ kind: "PROJECT_MOVED", subject: null, details: { project: "p-1", previousOrganization: "starfall-studio" } }),
  entry({
    kind: "FOLDER_ACCESS_CHANGED",
    subject: null,
    details: { project: "p-1", folder: "Area/Secret", change: "set", view: "restricted", viewTeams: "Localization", viewPeople: "lina", edit: "restricted" },
  }),
  entry({ kind: "FOLDER_ACCESS_CHANGED", subject: null, details: { project: "p-1", folder: "Area/Secret", change: "deleted" } }),
  entry({ kind: "FOLDER_ACCESS_CHANGED", subject: null, details: { project: "p-1", folder: "Area/Secret", change: "restored" } }),
  entry({ kind: "PATH_LIMITS_CHANGED", subject: null, details: { project: "p-1", lifted: "true" } }),
  entry({ kind: "PATH_LIMITS_CHANGED", subject: null, details: { project: "p-1", lifted: "false" } }),
  entry({ kind: "AGENT_CONNECTED", subject: null, details: { connection: "c-1", client: "claude", clientName: "Claude", name: "Lektor-Bot", redirectHost: "claude.ai", mode: "SUGGEST_FIRST" } }),
  entry({ kind: "AGENT_CONNECTED", subject: null, details: { connection: "c-1", client: "claude" } }),
  entry({ kind: "AGENT_CHANGED", subject: null, details: { connection: "c-1", changed: "grant,mode", name: "Lektor-Bot", mode: "ACCEPT_ALL" } }),
  entry({ kind: "AGENT_CHANGED", subject: null, details: { connection: "c-1", changed: "name", name: "Lektor-Bot" } }),
  entry({ kind: "AGENT_CHANGED", subject: null, details: { connection: "c-1" } }),
  entry({ kind: "AGENT_REVOKED", actor: { username: "anna", displayName: "Anna" }, details: { connection: "c-1", name: "Gärtner", reason: "revoked", undone: "200", rejectedSuggestions: "6" } }),
  entry({ kind: "AGENT_REVOKED", actor: { username: "erik", displayName: "Erik" }, details: { connection: "c-1", name: "Gärtner", reason: "revoked" } }),
  entry({ kind: "AGENT_REVOKED", actor: null, via: "SERVER", details: { connection: "c-1", name: "Gärtner", reason: "expired" } }),
  entry({ kind: "AGENT_KEY_ISSUED", subject: null, details: { connection: "c-1", key: "k-1" } }),
  entry({ kind: "AGENT_KEY_REVOKED", actor: { username: "anna", displayName: "Anna" }, details: { connection: "c-1", key: "k-1" } }),
  entry({ kind: "AGENT_KEY_REVOKED", actor: { username: "erik", displayName: "Erik" }, details: { connection: "c-1", key: "k-1" } }),
  ...([
    { what: "agents", on: "true" }, { what: "agents", on: "false" }, { what: "keys", on: "true" }, { what: "keys", on: "false" },
    { what: "agents", on: "true", project: "p-1" }, { what: "agents", on: "false", project: "p-1" },
    { what: "registration", on: "true" }, { what: "registration", on: "false" }, { what: "redirects", entries: "3" },
    { what: "limits", change: "callsPerMinute,keyLifetimeDays" },
  ] as Record<string, string>[]).map((details) => entry({ kind: "AGENTS_SWITCHED", subject: null, details })),
  entry({ kind: "AGENT_TOKEN_REFUSED", actor: null, subject: null, details: { reason: "refused", error: "invalid_token", suppressed: "0" } }),
  entry({ kind: "AGENT_REGISTRATION_REFUSED", actor: null, subject: null, details: { reason: "invalid_redirect_uri", error: "invalid_redirect_uri", suppressed: "3" } }),
  entry({ kind: "AGENT_SIGN_IN_ENDED", actor: null, details: { client: "claude", connection: "c-1" } }),
  entry({ kind: "PROJECT_PERMISSIONS_CHANGED", subject: null, details: { project: "p-1", way: "DIRECT", member: "lina", module: "core.translation", access: "READ" } }),
  entry({ kind: "AGENT_POLICY_CHANGED", subject: null, details: { project: "p-1", loosestMode: "SUGGEST_FIRST", actions: "READ,COMMENT", acceptByOther: "true" } }),
  entry({ kind: "LEGAL_DOCUMENT_CHANGED", subject: null, details: { document: "terms", change: "CHANGED", needsAgreement: "true" } }),
  ...["CREATED", "DELETED"].map((change) => entry({ kind: "LEGAL_DOCUMENT_CHANGED", subject: null, details: { document: "terms", change } })),
  entry({ kind: "LEGAL_DOCUMENT_CHANGED", subject: null, details: { document: "terms", change: "DRAFT_DELETED", label: "2026-12" } }),
  entry({ kind: "LEGAL_PUBLISHED", subject: null, details: { document: "terms", label: "2026-12", reagree: "true", current: "true" } }),
  entry({ kind: "LEGAL_ACCEPTED", details: { document: "terms", label: "2026-12", language: "de" } }),
];

beforeEach(() => {
  clearResources();
  api.pages = [];
  api.asked = [];
});

afterEach(cleanup);

group("the sentences", () => {
  it("covers every kind of the filter's groups", () => {
    const covered = new Set(CASES.map((event) => event.kind));
    for (const kind of Object.values(KINDS_BY_GROUP).flat()) {
      expect(covered, kind).toContain(kind);
    }
  });

  for (const language of ["en", "de", "ja"]) {
    it(`reads every case as a finished sentence in ${language}`, () => {
      const tr = translator(language);
      for (const event of CASES) {
        const key = sentenceKey(event);
        expect(tr.has(`kinds.${key}`), `${language}: kinds.${key}`).toBe(true);
        const { sentence, notes } = describe(event, tr, NAMES);
        expect(sentence, key).not.toMatch(/{{|}}|undefined|null|securityLog\./);
        expect(sentence, key).not.toBe(event.kind);
        for (const note of notes) {
          expect(note, key).not.toMatch(/{{|}}|undefined|securityLog\./);
        }
      }
    });
  }

  it("names the person, the way in and the provider by their human names", () => {
    const tr = translator("en");
    expect(describe(entry({ details: { method: "provider", provider: "keycloak" } }), tr, NAMES).sentence).toBe("Anna signed in with Keycloak");
    expect(describe(entry({ details: { method: "password+totp" } }), tr, NAMES).sentence).toBe("Anna signed in with a password and an authenticator code");
    expect(describe(entry({ kind: "PROJECT_ROLE_CHANGED", actor: { username: "erik", displayName: "Erik" }, details: { project: "p-1", role: "EDITOR" } }), tr, NAMES).sentence)
      .toBe("Erik added Anna to Starfall as Editor");
    expect(describe(entry({ kind: "PROJECT_MEMBER_REMOVED", actor: { username: "erik", displayName: "Erik" }, details: { project: "gone" } }), tr, NAMES).sentence)
      .toBe("Erik removed Anna from a deleted project");
    expect(describe(entry({ kind: "ACCOUNT_DELETED", actor: { username: "erik", displayName: "Erik" }, subject: { username: "old", displayName: null }, details: {} }), tr, NAMES).sentence)
      .toBe("Erik deleted the account of old (account deleted)");
    expect(describe(entry({ kind: "SETTINGS_CHANGED", actor: null, subject: null, via: "HOST", details: { setting: "local-login", value: "EVERYONE" } }), tr, NAMES))
      .toMatchObject({ sentence: "Who may sign in with a password was changed on the host", notes: ["Now: everyone"], refused: false });
  });

  it("names the folder and who it admits when its access changes", () => {
    const tr = translator("en");
    const described = describe(
      entry({ kind: "FOLDER_ACCESS_CHANGED", subject: null, details: { project: "p-1", folder: "Area/Secret", change: "set", view: "restricted", viewTeams: "Localization", viewPeople: "lina", edit: "restricted" } }),
      tr,
      NAMES,
    );
    expect(described.sentence).toContain("the folder Area/Secret");
    expect(described.notes).toEqual(["Sees it: Localization, lina", "Changes it: only the project's owners and administrators"]);
  });

  it("marks refusals and says why", () => {
    const tr = translator("en");
    const refused = describe(entry({ kind: "SIGN_IN_FAILED", actor: null, details: { method: "provider", provider: "keycloak", reason: "link-existing" } }), tr, NAMES);
    expect(refused.refused).toBe(true);
    expect(refused.sentence).toBe("A sign-in as Anna was refused with Keycloak");
    expect(refused.notes).toEqual(["Its email address belongs to an account here. That person signs in to it first and connects Keycloak there."]);
    expect(describe(entry({ kind: "SIGN_IN_FAILED", actor: null, details: { method: "password" } }), tr, NAMES).notes)
      .toEqual(["The password, code or passkey was wrong, or the account cannot sign in."]);
    expect(describe(entry({ kind: "SIGNED_OUT", details: {} }), tr, NAMES).refused).toBe(false);
  });

  it("finds second steps no sign-in finished within ten minutes", () => {
    const step = entry({ id: 1, kind: "SIGN_IN_SECOND_STEP", occurredAt: "2026-11-27T10:00:00Z", details: { step: "SECOND_FACTOR" } });
    const done = entry({ id: 2, occurredAt: "2026-11-27T10:01:00Z" });
    const late = entry({ id: 3, occurredAt: "2026-11-27T10:30:00Z" });
    const other = entry({ id: 4, occurredAt: "2026-11-27T10:01:00Z", subject: { username: "aiko", displayName: "Aiko" } });
    expect([...unfinishedSteps([done, step])]).toEqual([]);
    expect([...unfinishedSteps([late, step])]).toEqual([1]);
    expect([...unfinishedSteps([other, step])]).toEqual([1]);
  });

  it("folds runs of equal entries and keeps different ones apart", () => {
    const tr = translator("en");
    const smtp = ["host", "port", "security"].map((field, index) => entry({ id: 10 - index, kind: "SETTINGS_CHANGED", subject: null,
      occurredAt: `2026-11-27T10:00:0${index}Z`, details: { setting: `smtp.${field}`, value: "x" } }));
    const rows = fold([...smtp, entry({ id: 1 })], (event) => describe(event, tr, NAMES));
    expect(rows.map((row) => [row.event.id, row.times])).toEqual([[10, 3], [1, 1]]);
  });

  it("names browsers and systems as the session list does", () => {
    expect(deviceOf(entry({}).userAgent)).toEqual({ browser: "Firefox", system: "Linux" });
    expect(deviceOf("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) Safari/604.1")).toEqual({ browser: "Safari", system: "iOS" });
    expect(deviceOf(null)).toEqual({ browser: null, system: null });
  });

  it("writes IPv6 addresses the short way and leaves others as they are", () => {
    expect(shortAddress("0:0:0:0:0:0:0:1")).toBe("::1");
    expect(shortAddress("2001:0db8:0:0:0:0:0:0042")).toBe("2001:db8::42");
    expect(shortAddress("2001:db8:0:1:0:0:0:1")).toBe("2001:db8:0:1::1");
    expect(shortAddress("fe80:0:0:0:1:0:0:0")).toBe("fe80::1:0:0:0");
    expect(shortAddress("1:2:3:4:5:6:7:8")).toBe("1:2:3:4:5:6:7:8");
    expect(shortAddress("10.0.0.4")).toBe("10.0.0.4");
    expect(shortAddress("::1")).toBe("::1");
  });
});

group("the place", () => {
  it("shows sentences by day with where they came from, and reads older pages with before", async () => {
    api.pages = [
      { events: [entry({ id: 9, kind: "SIGN_IN_FAILED", actor: null, details: { method: "password" } }), entry({ id: 8 })], next: 8 },
      { events: [entry({ id: 3, kind: "SIGNED_OUT", details: {} })], next: null },
    ];
    render(<MemoryRouter initialEntries={["/server/security-log"]}><SecurityLog /></MemoryRouter>);

    expect(await screen.findByRole("heading", { name: "Security log" })).toBeTruthy();
    expect(await screen.findByText(sentence("A sign-in as Anna was refused with a password"))).toBeTruthy();
    expect(screen.getByText("Refused")).toBeTruthy();
    // Two rows from the same place: the second does not repeat where it came from.
    expect(screen.getAllByText((_, element) => element?.tagName === "P" && element.textContent === "from 10.0.0.4 · Firefox on Linux")).toHaveLength(1);
    expect(screen.getByRole("heading", { name: "Needs a look" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Refused attempts concerning Anna: 1" }).getAttribute("href")).toBe("#entry-9");
    expect(screen.getAllByRole("link", { name: "Anna" })[0]?.getAttribute("href")).toBe("/server/security-log?person=anna");
    expect(api.asked[0]).toEqual({ limit: 50 });

    await userEvent.click(screen.getByRole("button", { name: "Show older entries" }));
    expect(await screen.findByText(sentence("Anna signed out"))).toBeTruthy();
    expect(api.asked[1]).toEqual({ limit: 50, before: 8 });
    expect(screen.queryByRole("button", { name: "Show older entries" })).toBeNull();
    expect(screen.getByText(/That is everything the log keeps/)).toBeTruthy();
  });

  it("answers what happened with one person's account and limits the log to a group of kinds", async () => {
    api.pages = [{ events: [entry({ id: 5, kind: "PASSWORD_CHANGED", details: {} })], next: null }];
    render(<MemoryRouter initialEntries={["/server/security-log?person=anna&what=account"]}><SecurityLog /></MemoryRouter>);

    expect(await screen.findByRole("heading", { name: "What happened with Anna's account?" })).toBeTruthy();
    expect(await screen.findByText(sentence("Anna changed their password"))).toBeTruthy();
    expect(api.asked[0]).toEqual({ person: "anna", kinds: KINDS_BY_GROUP.account, limit: 50 });
    expect(screen.getByRole("link", { name: "Show everyone" })).toBeTruthy();

    const row = screen.getByText(sentence("Anna changed their password")).closest("li");
    expect(row).not.toBeNull();
    await userEvent.click(within(row as HTMLElement).getByRole("button", { name: /^Details of the entry/ }));
    expect(within(row as HTMLElement).getByText("PASSWORD_CHANGED")).toBeTruthy();
  });

  it("says when the filters match nothing", async () => {
    render(<MemoryRouter initialEntries={["/server/security-log?when=day"]}><SecurityLog /></MemoryRouter>);
    expect(await screen.findByText("Nothing matches these filters.")).toBeTruthy();
    expect(api.asked[0]?.since).toMatch(/^\d{4}-\d{2}-\d{2}T/);
  });
});

group("the agents' sentences", () => {
  it("name the agent, whose it is, and what revoking it did", () => {
    const tr = translator("en");
    expect(describe(entry({ kind: "AGENT_REVOKED", actor: { username: "erik", displayName: "Erik" },
      details: { name: "Gärtner", reason: "revoked", undone: "200", rejectedSuggestions: "6" } }), tr, NAMES))
      .toMatchObject({ sentence: "Erik revoked the agent Gärtner of Anna", notes: ["Changes undone: 200", "Suggestions rejected: 6"] });
    expect(describe(entry({ kind: "AGENT_REVOKED", actor: null, via: "SERVER", details: { name: "Gärtner", reason: "expired" } }), tr, NAMES).sentence)
      .toBe("The agent Gärtner of Anna ended after going unused");
    expect(describe(entry({ kind: "AGENT_CONNECTED", subject: null,
      details: { name: "Lektor-Bot", clientName: "Claude", redirectHost: "claude.ai", mode: "SUGGEST_FIRST" } }), tr, NAMES))
      .toMatchObject({ sentence: "Anna connected the agent Lektor-Bot, which signed in as Claude", notes: ["Its sign-in returns to claude.ai", "Its changes: suggests everything"] });
  });

  it("say which switch changed, for the server or one project", () => {
    const tr = translator("en");
    const switched = (details: Record<string, string>): string => describe(entry({ kind: "AGENTS_SWITCHED", subject: null, details }), tr, NAMES).sentence;
    expect(switched({ what: "agents", on: "false" })).toBe("Anna switched agents off for the server");
    expect(switched({ what: "agents", on: "true", project: "p-1" })).toBe("Anna let agents work in Starfall");
    expect(switched({ what: "keys", on: "false" })).toBe("Anna switched connection keys off");
    expect(switched({ what: "redirects", entries: "2" })).toBe("Anna changed where an agent's sign-in may return");
  });
});
