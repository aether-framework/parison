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
 * The server's people, settings and the signed-in person's own account: what the Server area, the account page and
 * the pages of invitation and reset links ask the server.
 *
 * @packageDocumentation
 */

import { request } from "@/api/client";
import type { Role, User, UserReference } from "@/api/types";

/** The resource keys of this API, for `useResource` and `invalidate`. */
export const adminKeys = {
  /** Everyone with an account. */
  people: "/api/v1/people",
  /** The server settings. */
  settings: "/api/v1/server/settings",
  /** What the sign-in page offers. */
  signIn: "/api/v1/sign-in",
  /** The signed-in person's sessions. */
  sessions: "/api/v1/me/sessions",
  /** The signed-in person's API tokens. */
  tokens: "/api/v1/me/tokens",
  /** Project memberships that end soon and that the signed-in person should know about. */
  accessEnding: "/api/v1/me/access-ending",
} as const;

/** One way to sign in. */
export interface SignInMethod {
  /** What kind of method it is. */
  kind: "PASSWORD" | "PASSKEY" | "PROVIDER";
  /** Identifies the method within its kind, such as a provider's id. */
  id: string;
  /** The name people know it by; for a password or passkey the interface writes its own words. */
  label: string;
  /** For a provider: the name of its button's icon, such as `key`; absent or `null` for other kinds. */
  icon?: string | null;
}

/** What the sign-in page offers. */
export interface SignInOptions {
  /** The ways to sign in, in the order to show them. */
  methods: SignInMethod[];
  /** Whether a forgotten password can be reset by email from the sign-in page. */
  resetByEmail: boolean;
}

/** What a working one-time link is for, and whom it leads to. */
export interface PendingLink {
  /** `INVITE` for an invitation, `RESET` or `RECOVERY` for a new password. */
  purpose: "INVITE" | "RESET" | "RECOVERY";
  /** The account the link leads into. */
  user: UserReference;
  /** Who created the link; `null` for the host, a deleted account or a link the person asked for. */
  createdBy: UserReference | null;
  /** When the link stops working, ISO 8601. */
  expiresAt: string;
  /** The ways the person may choose to sign in when accepting an invitation. */
  methods: SignInMethod[];
}

/** A one-time link, shown only once. */
export interface CreatedLink {
  /** What the link is for. */
  purpose: "INVITE" | "RESET" | "RECOVERY";
  /** The link; without a public address set, only its path. */
  url: string;
  /** Whether the link starts with the server's address. */
  absolute: boolean;
  /** When it stops working, ISO 8601. */
  expiresAt: string;
}

/** The open invitation of an invited person. */
export interface Invitation {
  /** Who created it; `null` for the host or a deleted account. */
  createdBy: UserReference | null;
  /** When it was created, ISO 8601. */
  createdAt: string;
  /** When it stops working, ISO 8601. */
  expiresAt: string;
  /** Whether it has stopped working. */
  expired: boolean;
}

/** A reset link of an active person that still works. */
export interface ResetLink {
  /** Who created it; `null` for the host, a deleted account, or the person asking for it on the sign-in page. */
  createdBy: UserReference | null;
  /** When it was created, ISO 8601. */
  createdAt: string;
  /** When it stops working, ISO 8601. */
  expiresAt: string;
}

/** A project membership of a person. */
export interface PersonMembership {
  /** The project id. */
  projectId: string;
  /** The project's name. */
  projectName: string;
  /** The person's role. */
  role: Role;
  /** The last day of access, inclusive, `YYYY-MM-DD`; `null` without an end. */
  accessUntil: string | null;
  /** Whether the person is the project's only owner. */
  onlyOwner: boolean;
}

/** A project a person reaches through a team or as an owner of the project's organization. */
export interface PersonGroupAccess {
  /** The project id. */
  projectId: string;
  /** The project's name. */
  projectName: string;
  /** The role the way gives. */
  role: Role;
  /** How the person reaches the project. */
  through: "TEAM" | "ORGANIZATION";
  /** The team's name, or the organization's. */
  name: string;
}

/** A person with an account, as an administrator sees them. */
export interface Person {
  /** The login name. */
  username: string;
  /** The name other people see. */
  displayName: string;
  /** The email address, `null` if none is known. */
  email: string | null;
  /** Whether the person administers the server. */
  administrator: boolean;
  /** Where the account stands. */
  state: "INVITED" | "ACTIVE" | "DISABLED";
  /** When the account was created, ISO 8601. */
  createdAt: string;
  /** When the person last signed in, ISO 8601, `null` if never. */
  lastSignInAt: string | null;
  /** The version to send with a change of the account. */
  version: number;
  /** The ways the person can sign in now. */
  signInMethods: SignInMethod[];
  /** Whether the person has a second factor. */
  secondFactor: boolean;
  /** The open invitation of an invited person, else `null`. */
  invitation: Invitation | null;
  /** The projects the person is a member of. */
  projects: PersonMembership[];
  /** The projects the person reaches through a team or as an owner of the project's organization. */
  throughGroups: PersonGroupAccess[];
  /** The newest reset link of an active person that still works; `null` or absent when there is none. */
  resetLink?: ResetLink | null;
}

/** A link created for a person, and whether it was emailed. */
export interface PersonLink {
  /** The person after the change. */
  person: Person;
  /** The link, shown only this once. */
  link: CreatedLink;
  /** The address the link was emailed to, `null` if it was not. */
  emailedTo: string | null;
  /** Why the link was not emailed although that was asked for, `null` otherwise. */
  emailProblem: string | null;
}

/** A new person. */
export interface NewPerson {
  /** The name other people see. */
  displayName: string;
  /** The login name; absent to derive one from the display name. */
  username?: string;
  /** The email address; absent for none. */
  email?: string;
  /** Whether the person administers the server. */
  administrator?: boolean;
  /**
   * The project the person joins, with a role, an optional last day `YYYY-MM-DD` and optionally what they are
   * suggested to do there, which onboarding offers them.
   */
  project?: {
    projectId: string;
    role: Role;
    accessUntil?: string;
    suggestion?: { activities: readonly string[]; language: string | null };
  };
  /**
   * The organization they join: its short name, the role (`MEMBER` when absent) and optionally a team, which gives
   * them the team's roles on the organization's projects.
   */
  organization?: { slug: string; role?: "MEMBER" | "OWNER"; teamId?: string };
  /** Whether to email the invitation as well. */
  sendEmail?: boolean;
  /** The language of the email: `en`, `de` or `ja`. */
  language?: string;
}

/** What removing a person from the server did. */
export interface Removal {
  /** The person after the removal. */
  person: Person;
  /** The projects the person left. */
  projectsLeft: string[];
  /** The projects the person owned alone, which the administrator owns now. */
  handedOver: string[];
  /** How many sessions ended. */
  endedSessions: number;
  /** How many API tokens were revoked. */
  revokedTokens: number;
}

/** The email server of the settings; its password is never sent back. */
export interface EmailServer {
  /** The host name. */
  host: string;
  /** The port. */
  port: number;
  /** How the connection is protected. */
  security: "TLS" | "STARTTLS" | "NONE";
  /** The login name, `null` without login. */
  username: string | null;
  /** The address emails come from. */
  from: string;
  /** Whether a password is stored. */
  passwordSet: boolean;
}

/** The server settings. */
export interface ServerSettings {
  /** The address people open the server at, `null` if not set. */
  publicUrl: string | null;
  /** The email server, `null` if none is set up. */
  email: EmailServer | null;
  /** Who may sign in with a password. */
  localLogin: LocalLogin;
  /** Who must use a second factor, and how long someone newly required has to set one up. */
  secondFactor: SecondFactorPolicy;
}

/**
 * Who may sign in with a password: everyone, or everyone but the people who connected a provider (administrators
 * always keep their password).
 */
export type LocalLogin = "EVERYONE" | "NOT_FOR_PROVIDER_ACCOUNTS";

/** Who must use a second factor. */
export type SecondFactorRequirement = "NOBODY" | "ADMINISTRATORS" | "EVERYONE";

/** The server's rule for second factors. */
export interface SecondFactorPolicy {
  /** Who must use one. */
  requiredFor: SecondFactorRequirement;
  /** How many hours, 0 to 720, someone newly required has to set one up before the sign-in asks for it. */
  gracePeriodHours: number;
}

/** A change of the server settings; absent values stay. */
export interface ServerSettingsChange {
  /** The public address; an empty text removes it. */
  publicUrl?: string;
  /** The email server; an empty host removes it. */
  email?: {
    host: string;
    port?: number;
    security?: EmailServer["security"];
    username?: string;
    /** Absent keeps the stored password, an empty text removes it. */
    password?: string;
    from?: string;
  };
  /** The rule for second factors; an absent value in it stays. */
  secondFactor?: Partial<SecondFactorPolicy>;
  /** Who may sign in with a password. */
  localLogin?: LocalLogin;
}

/** A browser session of the signed-in person. */
export interface OwnSession {
  /** The session's handle. */
  id: string;
  /** When it started, ISO 8601. */
  startedAt: string;
  /** When it was last used, ISO 8601. */
  lastUsedAt: string;
  /** The browser, `null` if unknown. */
  browser: string | null;
  /** The operating system, `null` if unknown. */
  system: string | null;
  /** Whether it is the session that asks. */
  current: boolean;
}

/** A personal API token, without its text. */
export interface ApiToken {
  /** The token id. */
  id: string;
  /** What the token is for. */
  name: string;
  /** The first characters, to recognize it. */
  prefix: string;
  /** When it was created, ISO 8601. */
  createdAt: string;
  /** When it was last used, ISO 8601, `null` if never. */
  lastUsedAt: string | null;
}

/** A project membership that ends within the next days. */
export interface AccessEnding {
  /** The project id. */
  projectId: string;
  /** The project's name. */
  projectName: string;
  /** The member. */
  person: UserReference;
  /** The last day of access, inclusive, `YYYY-MM-DD`. */
  accessUntil: string;
  /** Whether the member is the signed-in person. */
  self: boolean;
}

/**
 * Tells what the sign-in page offers; also sets the CSRF cookie.
 *
 * @param signal - aborts the request
 * @returns the options
 */
export function getSignInOptions(signal?: AbortSignal): Promise<SignInOptions> {
  return request("GET", adminKeys.signIn, undefined, signal);
}

/**
 * Asks for a reset link by email; the answer is the same whether or not the account exists.
 *
 * @param login - the login name or the email address
 * @param language - the language of the email
 * @returns when the server took the request
 */
export function forgotPassword(login: string, language: string): Promise<void> {
  return request("POST", "/api/v1/links/forgot", { login, language });
}

/**
 * Tells what a one-time link is for, without using it.
 *
 * @param token - the last part of the link
 * @returns what the link leads to
 */
export function lookUpLink(token: string): Promise<PendingLink> {
  return request("POST", "/api/v1/links/lookup", { token });
}

/**
 * Uses a one-time link to choose a password.
 *
 * @param token - the last part of the link
 * @param password - the new password
 * @param revokeTokens - whether to revoke every API token as well
 * @returns the account, active
 */
export function redeemWithPassword(token: string, password: string, revokeTokens: boolean): Promise<User> {
  return request("POST", "/api/v1/links/password", { token, password, revokeTokens });
}

/**
 * Lists everyone with an account.
 *
 * @param signal - aborts the request
 * @returns the people, by display name
 */
export function getPeople(signal?: AbortSignal): Promise<Person[]> {
  return request("GET", adminKeys.people, undefined, signal);
}

/**
 * Adds a person with an invitation.
 *
 * @param person - who they are and where they start
 * @returns the person and their invitation link
 */
export function addPerson(person: NewPerson): Promise<PersonLink> {
  return request("POST", adminKeys.people, person);
}

/**
 * Creates a new invitation or reset link for a person.
 *
 * @param username - the person's login name
 * @param purpose - `INVITE` or `RESET`
 * @param sendEmail - whether to email it as well
 * @param language - the language of the email
 * @returns the person and the link
 */
export function createPersonLink(username: string, purpose: "INVITE" | "RESET", sendEmail: boolean, language: string): Promise<PersonLink> {
  return request("POST", `${adminKeys.people}/${encodeURIComponent(username)}/links`, { purpose, sendEmail, language });
}

/**
 * Removes a person from the server in one step.
 *
 * @param username - the person's login name
 * @returns what the removal did
 */
export function removePerson(username: string): Promise<Removal> {
  return request("POST", `${adminKeys.people}/${encodeURIComponent(username)}/removal`);
}

/**
 * Deletes the account of a person who never joined or was removed.
 *
 * @param username - the person's login name
 * @returns when it is deleted
 */
export function deletePerson(username: string): Promise<void> {
  return request("DELETE", `${adminKeys.people}/${encodeURIComponent(username)}`);
}

/**
 * Changes an account; absent values stay.
 *
 * @param username - the login name
 * @param change - the values to change and the version they are based on
 * @returns the account after the change
 */
export function updateUser(
  username: string,
  change: { version: number; displayName?: string; email?: string; administrator?: boolean; disabled?: boolean },
): Promise<User> {
  return request("PATCH", `/api/v1/users/${encodeURIComponent(username)}`, change);
}

/**
 * Reads the server settings.
 *
 * @param signal - aborts the request
 * @returns the settings
 */
export function getServerSettings(signal?: AbortSignal): Promise<ServerSettings> {
  return request("GET", adminKeys.settings, undefined, signal);
}

/**
 * Changes the server settings.
 *
 * @param change - the values to change
 * @returns the settings after the change
 */
export function changeServerSettings(change: ServerSettingsChange): Promise<ServerSettings> {
  return request("PATCH", adminKeys.settings, change);
}

/**
 * Sends a test email through the stored email server.
 *
 * @param to - the address, or `undefined` for the administrator's own
 * @returns where it went
 */
export function sendTestEmail(to?: string): Promise<{ to: string }> {
  return request("POST", `${adminKeys.settings}/email/test`, to === undefined ? {} : { to });
}

/**
 * Changes the own password.
 *
 * @param currentPassword - the current password
 * @param newPassword - the new password
 * @param revokeTokens - whether to revoke every API token as well
 * @returns when it is changed; every other session has ended
 */
export function changePassword(currentPassword: string, newPassword: string, revokeTokens: boolean): Promise<void> {
  return request("PUT", "/api/v1/me/password", { currentPassword, newPassword, revokeTokens });
}

/**
 * Changes the own email address.
 *
 * @param email - the new address, empty to remove it
 * @param currentPassword - the current password
 * @returns the account after the change
 */
export function changeOwnEmail(email: string, currentPassword: string): Promise<User> {
  return request("PUT", "/api/v1/me/email", { email, currentPassword });
}

/**
 * Lists the own sessions.
 *
 * @param signal - aborts the request
 * @returns the sessions, this one first
 */
export function getOwnSessions(signal?: AbortSignal): Promise<OwnSession[]> {
  return request("GET", adminKeys.sessions, undefined, signal);
}

/**
 * Ends one other own session.
 *
 * @param id - the session's handle
 * @returns when it has ended
 */
export function endOwnSession(id: string): Promise<void> {
  return request("DELETE", `${adminKeys.sessions}/${encodeURIComponent(id)}`);
}

/**
 * Ends every other own session.
 *
 * @returns how many ended
 */
export function endOtherSessions(): Promise<{ ended: number }> {
  return request("DELETE", adminKeys.sessions);
}

/**
 * Lists the own API tokens.
 *
 * @param signal - aborts the request
 * @returns the tokens, oldest first
 */
export function getTokens(signal?: AbortSignal): Promise<ApiToken[]> {
  return request("GET", adminKeys.tokens, undefined, signal);
}

/**
 * Creates an API token.
 *
 * @param name - what it is for
 * @returns the token and its text, shown only this once
 */
export function createToken(name: string): Promise<{ token: ApiToken; text: string }> {
  return request("POST", adminKeys.tokens, { name });
}

/**
 * Revokes an API token.
 *
 * @param id - the token id
 * @returns when it is revoked
 */
export function revokeToken(id: string): Promise<void> {
  return request("DELETE", `${adminKeys.tokens}/${encodeURIComponent(id)}`);
}

/**
 * Lists the memberships that end soon and that the signed-in person should know about.
 *
 * @param signal - aborts the request
 * @returns the ends, earliest first
 */
export function getAccessEnding(signal?: AbortSignal): Promise<AccessEnding[]> {
  return request("GET", adminKeys.accessEnding, undefined, signal);
}

/**
 * Sets, changes or removes the last day of a project membership.
 *
 * @param projectId - the project id
 * @param username - the member's login name
 * @param until - the last day, `YYYY-MM-DD`, today or later, or `null` for no end
 * @returns the membership's last day after the change
 * @throws {@link ApiError} with `403` below the role ADMIN, `422` for an owner or a day in the past
 */
export function setAccessUntil(projectId: string, username: string, until: string | null): Promise<{ accessUntil: string | null }> {
  return request("PUT", `/api/v1/projects/${projectId}/members/${encodeURIComponent(username)}/access`, { until });
}
