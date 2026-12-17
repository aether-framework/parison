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
 * Agents: the AI clients a person lets into Parison. The person's own agents with their keys and their undo, the
 * page that asks the person before a new agent may sign in, and what administrators see and set for all of them.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "@parison/module-sdk";
import { isLegalAgreementRequired } from "@parison/module-sdk/host";

import { ApiError, csrfToken, request, requestWriter } from "./client.ts";

/** The addresses of the agent resources, for loading and invalidating them. */
export const agentKeys = {
  /** The signed-in person's agents. */
  agents: "/api/v1/agents",
  /** Whether agents are on, and the address to connect them to. */
  connect: "/api/v1/agents/connect",
  /** Every agent on the server, for administrators. */
  overview: "/api/v1/server/agents",
  /** The installation's two agent switches. */
  switches: "/api/v1/server/agents/switches",
  /** The installation's agent settings beyond the switches. */
  settings: "/api/v1/server/agents/settings",
  /**
   * A project's scopes with the values the signed-in person may give an agent.
   *
   * @param projectId - the project's id
   * @returns the key
   */
  grantScopes: (projectId: string): string => `/api/v1/projects/${encodeURIComponent(projectId)}/agents/scopes`,
  /**
   * The agents working in a project.
   *
   * @param projectId - the project's id
   * @returns the key
   */
  projectAgents: (projectId: string): string => `/api/v1/projects/${encodeURIComponent(projectId)}/agents`,
} as const;

/**
 * How freely an agent's changes are stored, from loosest to strictest: the loosest it may act, never looser.
 *
 * - `ACCEPT_ALL`: every change it may make is stored at once.
 * - `SUGGEST_PER_AREA`: per content area, its changes are stored or wait as suggestions.
 * - `SUGGEST_DELICATE`: new things are stored; changing or deleting what is there waits as a suggestion.
 * - `SUGGEST_FIRST`: every change waits as a suggestion.
 */
export type AgentMode = "ACCEPT_ALL" | "SUGGEST_PER_AREA" | "SUGGEST_DELICATE" | "SUGGEST_FIRST";

/** The modes, loosest first. */
export const AGENT_MODES: readonly AgentMode[] = ["ACCEPT_ALL", "SUGGEST_PER_AREA", "SUGGEST_DELICATE", "SUGGEST_FIRST"];

/** What an agent may do with a content area's documents. */
export type GrantAction = "READ" | "ADD" | "CHANGE" | "DELETE" | "COMMENT";

/** What an agent may do in one content area (module) of a project. */
export interface ModuleGrant {
  /** The document types it reaches by name; empty for every type of the module. */
  types: string[];
  /** What it may do. */
  actions: GrantAction[];
  /** Per scope of the module, the values it may change, such as `{ language: ["ja"] }`; a scope not named is not narrowed. */
  scopes: Record<string, string[]>;
  /** Whether its changes here wait as suggestions; only read in the mode `SUGGEST_PER_AREA`. */
  suggest: boolean;
}

/** What an agent reaches in one project. */
export interface ProjectGrant {
  /** The project's id. */
  projectId: string;
  /** The folders it reaches, with everything below them; absent for every folder. */
  folders?: string[];
  /** Single documents it reaches; absent for every document the other limits allow. */
  documents?: string[];
  /** Per module id, what it may do there; a module not listed is not reached at all. */
  modules: Record<string, ModuleGrant>;
  /** Whether writing tools a module adds later work at once; reading tools always do. */
  newWriteTools: boolean;
}

/** Everything an agent reaches; never more than its person. */
export interface ConnectionGrant {
  /** The projects it reaches, one entry each. */
  projects: ProjectGrant[];
}

/** The client program an agent signed in with, as it described itself. */
export interface AgentClient {
  /** The client's id at this server. */
  id: string;
  /** The name the client claims; nobody checks it. */
  name: string;
  /** The host the sign-in returned to; empty for an agent that only uses keys. */
  redirectHost: string;
}

/** One of the signed-in person's agents. */
export interface Agent {
  /** The connection's id. */
  id: string;
  /** The name it appears with. */
  name: string;
  /** The client it signed in with. */
  client: AgentClient;
  /** Whether it appears as a participant of its own rather than as a badge on its person. */
  ownParticipant: boolean;
  /** The loosest way it may store its changes. */
  mode: AgentMode;
  /** What it may reach. */
  grant: ConnectionGrant;
  /** When it was connected. */
  created: string;
  /** When it last called; absent if it never did. */
  lastUsed?: string | null;
  /** When it was revoked or expired; absent while it works. */
  revoked?: string | null;
  /** When it expires unless it is used; absent once revoked. */
  expiresAt?: string | null;
  /** Whether its person was told that it expires soon. */
  expiryNoticed: boolean;
  /** How many calls it made. */
  calls: number;
  /** How many changes its calls stored. */
  changes: number;
  /** The language of its expiry notice email; absent on a server that does not keep one. */
  noticeLanguage?: string;
  /** How many of its suggestions wait for a decision, across its projects; absent on a server that does not count them. */
  openSuggestions?: number;
}

/** A change to an agent; what is absent stays as it is. */
export interface AgentChange {
  /** The new name, 1 to 128 characters. */
  name?: string;
  /** Whether it appears as a participant of its own. */
  ownParticipant?: boolean;
  /** The loosest way it may store its changes; needs a fresh confirmation of who the person is. */
  mode?: AgentMode;
  /** What it may reach; needs a fresh confirmation of who the person is. */
  grant?: ConnectionGrant;
}

/** What revoking an agent did. */
export interface Revoked {
  /** The agent, revoked. */
  agent: Agent;
  /** How many of its changes were undone. */
  undone: number;
  /** How many of its changes were left because someone changed the place since. */
  leftAlone: number;
  /** How many of its open suggestions were rejected. */
  rejectedSuggestions: number;
  /** The follow-ups asked for that this server cannot run: `undo`, `rejectSuggestions`. */
  notRun: string[];
}

/** A connection key, without its secret. */
export interface AgentKey {
  /** The key's id. */
  id: string;
  /** The first characters of its secret, to tell keys apart. */
  hint: string;
  /** When it was issued. */
  created: string;
  /** When it stops working. */
  expires: string;
  /** When it was last used; absent if it never was. */
  lastUsed?: string | null;
  /** When it was revoked; absent if it was not. */
  revoked?: string | null;
}

/** A key just issued, with its secret, which is never shown again. */
export interface IssuedKey {
  /** The key. */
  key: AgentKey;
  /** The secret to paste into the client. */
  secret: string;
}

/** How far back an undo of an agent's work reaches. */
export type RevertWindow = "LAST_RUN" | "TODAY" | "ALL";

/** Who changed a place since the agent did. */
export interface RevertWriter {
  /** The person's account id; the nil id when the history names nobody. */
  person: string;
  /** The person's name as shown. */
  name: string;
  /** The agent that made the change for the person; absent when the person made it. */
  agent?: AgentReference;
  /** When the change was stored. */
  at: string;
}

/**
 * Why an undo leaves a place alone: someone changed it since, or undoing it would refer to a document that was deleted
 * since, with nobody having changed the place.
 */
export type RevertLeftReason = "CHANGED_SINCE" | "DOCUMENT_DELETED";

/** A place an undo leaves alone, and why. */
export interface RevertLeft {
  /** The part the place is in, such as `tiles/ground/0,0`; absent for a value of a whole document. */
  part?: string | null;
  /** The place: a path in the document's content, or `/cells/x,y` for a tile. */
  path: string;
  /** Why it stays. */
  reason: RevertLeftReason;
  /** Who changed it since; for `DOCUMENT_DELETED` who deleted that document, which can be the agent itself. */
  by: RevertWriter;
}

/** What an undo does in one document. */
export interface RevertDocument {
  /** The document's id. */
  document: string;
  /** The document's project. */
  project: string | null;
  /** The document's name. */
  name: string;
  /** How many values, tiles and objects go back. */
  undone: number;
  /** What stays, and why. */
  left: RevertLeft[];
  /** What the agent did to the document itself (created, deleted, renamed, moved) and whether the undo takes it back. */
  steps: RevertStep[];
  /**
   * Why nothing in this document is undone: the server or the document's module refused a change the undo planned
   * here, in the server's words (English). Absent when the document's part of the undo runs; the rest of the undo
   * runs either way.
   */
  refused?: string;
}

/** Something an agent did to a document as a whole. */
export type RevertStepKind = "CREATED" | "DELETED" | "RENAMED" | "MOVED";

/** Why an undo leaves something an agent did to a document as it is. */
export type RevertStepReason =
  | "CHANGED_SINCE"
  | "RENAMED_SINCE"
  | "MOVED_SINCE"
  | "TRASH_EMPTIED"
  | "NAME_TAKEN"
  | "FOLDER_GONE"
  | "NOT_ALLOWED"
  | "REFUSED";

/** One thing an agent did to a document as a whole, and what an undo does about it. */
export interface RevertStep {
  /** What it did. */
  kind: RevertStepKind;
  /**
   * Whether the undo takes it back: a created document goes to the trash, a deleted one comes back from the trash, a
   * renamed one gets its name back, a moved one goes back to its folder.
   */
  undone: boolean;
  /** For a rename: the name the document gets back. */
  name?: string;
  /** For a move: the folder it goes back to, as its path of names joined by `/`; `""` is the top of the project. */
  folder?: string;
  /** Why it stays; only when `undone` is `false`. */
  reason?: RevertStepReason;
  /** Who changed the document since, for the reasons that end in `_SINCE`. */
  by?: RevertWriter;
}

/** What an undo of an agent's work would do. */
export interface RevertPreview {
  /** The token to confirm exactly this preview with. */
  token: string;
  /** Per document. */
  documents: RevertDocument[];
  /** How many go back in all. */
  undone: number;
  /** How many stay in all. */
  left: number;
}

/** What an undo did. */
export interface RevertResult {
  /** Whether it ran; `false` when anything changed since the preview, and nothing was stored. */
  ran: boolean;
  /** Per document. */
  documents: RevertDocument[];
  /** What it would do now, when it did not run. */
  fresh?: RevertPreview | null;
}

/** What a person needs to connect an agent. */
export interface ConnectInfo {
  /** Whether agents are switched on for the installation. */
  enabled: boolean;
  /** Whether connection keys work. */
  keysAllowed: boolean;
  /** The address to give the agent's program, such as `https://parison.example.com/mcp`. */
  address: string;
}

/** The client that asks to sign in as an agent, as the consent page shows it. */
export interface ConsentClient {
  /** The client's id. */
  id: string;
  /** The name the client claims; nobody checks it. */
  name: string;
  /** The full address the sign-in returns to. */
  redirectUri: string;
  /** The host of that address. */
  redirectHost: string;
  /** Whether the address is a program on the person's own computer (`localhost`, `127.0.0.1` or `[::1]`). */
  loopback: boolean;
}

/** A form the page hands to the authorization endpoint with {@link handBack}. */
export interface ConsentForm {
  /** Where the form goes. */
  action: string;
  /** Its fields, in order. */
  fields: { name: string; value: string }[];
}

/** A sign-in that waits for the person's answer. */
export interface ConsentRequest {
  /** The sign-in's state, to answer it with. */
  state: string;
  /** The client. */
  client: ConsentClient;
  /** The scopes the client asked for. */
  scopes: string[];
  /** The form that refuses the sign-in. */
  deny: ConsentForm;
}

/** The person's answer that lets an agent in. */
export interface ConsentAnswer {
  /** The sign-in's state. */
  state: string;
  /** The name the agent appears with, 1 to 128 characters. */
  name: string;
  /** Whether it appears as a participant of its own. */
  ownParticipant: boolean;
  /** The loosest way it may store its changes. */
  mode: AgentMode;
  /** What it may reach. */
  grant: ConnectionGrant;
}

/** One agent in the administrators' overview. */
export interface AgentOverview {
  /** The connection's id. */
  id: string;
  /** The name it appears with. */
  name: string;
  /** Whose agent it is; absent when the account was deleted. */
  person?: { username: string; displayName: string } | null;
  /** The client it signed in with. */
  client: AgentClient;
  /** When it was connected. */
  created: string;
  /** When it last called; absent if it never did. */
  lastUsed?: string | null;
  /** When it was revoked or expired; absent while it works. */
  revoked?: string | null;
  /** How many calls it made. */
  calls: number;
  /** How many changes its calls stored. */
  changes: number;
}

/** One page of the administrators' overview, newest first. */
export interface AgentOverviewPage {
  /** The agents. */
  agents: AgentOverview[];
  /** The cursor of the next page; absent on the last. */
  next?: string | null;
}

/** The installation's two agent switches. */
export interface AgentSwitches {
  /** Whether people may connect agents and agents may work. */
  agentsEnabled: boolean;
  /** Whether connection keys work. */
  keysAllowed: boolean;
}

/** The installation's agent settings beyond the switches. */
export interface AgentServerSettings {
  /** Whether client programs may register themselves when they first connect. */
  selfRegistration: boolean;
  /** The addresses a sign-in may return to. */
  redirectAllowlist: string[];
  /** Calls per minute per agent. */
  callsPerMinute: number;
  /** Stored changes per hour per agent. */
  writesPerHour: number;
  /** The most characters one tool result or resource read may send an agent; a larger one is refused. */
  resultCharacters: number;
  /** Days a new connection key works. */
  keyLifetimeDays: number;
  /** Unused days until an agent expires. */
  unusedExpiryDays: number;
  /** Client programs one address may register per hour; set in the server's configuration. */
  registrationsPerHour: number;
  /** The address agents connect to. */
  address: string;
  /** The public address the administrator set; `null` when none is set. */
  publicUrl?: string | null;
}

/** A change to the agent settings; what is absent stays. */
export type AgentServerSettingsChange = Partial<Pick<AgentServerSettings,
  "selfRegistration" | "redirectAllowlist" | "callsPerMinute" | "writesPerHour" | "resultCharacters" | "keyLifetimeDays" | "unusedExpiryDays">>;

/** One scope a module declares in a project, with the values a rule can name. */
export interface ScopeChoice {
  /** The module's id. */
  module: string;
  /** The scope's id, such as `language`. */
  scope: string;
  /** The scope's name for people. */
  title: string;
  /** The values, such as each language. */
  values: { id: string; displayName: string }[];
}

/**
 * Returns the path of one agent.
 *
 * @param id - the agent's id
 * @returns the path
 */
function agentPath(id: string): string {
  return `${agentKeys.agents}/${encodeURIComponent(id)}`;
}

/**
 * Reads the signed-in person's agents, revoked ones included.
 *
 * @param signal - aborts the request
 * @returns the agents
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getAgents(signal?: AbortSignal): Promise<Agent[]> {
  return request("GET", agentKeys.agents, undefined, signal);
}

/**
 * Reads whether agents are on and the address to connect them to.
 *
 * @param signal - aborts the request
 * @returns what a person needs to connect an agent
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getConnectInfo(signal?: AbortSignal): Promise<ConnectInfo> {
  return request("GET", agentKeys.connect, undefined, signal);
}

/**
 * Changes an agent. A change of mode or grant asks for a fresh confirmation of who the person is (`403` with
 * `urn:parison:problem:confirm-identity`).
 *
 * @param id - the agent's id
 * @param change - what changes
 * @returns the agent after the change
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function changeAgent(id: string, change: AgentChange): Promise<Agent> {
  return request("PATCH", agentPath(id), change);
}

/**
 * Revokes an agent: its next call fails. The two follow-ups run only when asked for.
 *
 * @param id - the agent's id
 * @param followUps - whether to undo what it did and whether to reject its open suggestions
 * @returns what revoking did
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function revokeAgent(id: string, followUps: { undo: boolean; rejectSuggestions: boolean }): Promise<Revoked> {
  return request("POST", `${agentPath(id)}/revoke`, followUps);
}

/**
 * Reads an agent's connection keys.
 *
 * @param id - the agent's id
 * @param signal - aborts the request
 * @returns the keys, without their secrets
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getAgentKeys(id: string, signal?: AbortSignal): Promise<AgentKey[]> {
  return request("GET", `${agentPath(id)}/keys`, undefined, signal);
}

/**
 * Issues a connection key; asks for a fresh confirmation of who the person is.
 *
 * @param id - the agent's id
 * @param days - how many days it works, 1 to 365; absent for the server's default
 * @returns the key with its secret, shown once
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function issueAgentKey(id: string, days?: number): Promise<IssuedKey> {
  return request("POST", `${agentPath(id)}/keys`, days === undefined ? {} : { days });
}

/**
 * Revokes a connection key.
 *
 * @param id - the agent's id
 * @param key - the key's id
 * @returns a promise that settles once it is revoked
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export async function revokeAgentKey(id: string, key: string): Promise<void> {
  await request("DELETE", `${agentPath(id)}/keys/${encodeURIComponent(key)}`);
}

/**
 * Previews an undo of an agent's work: per document, what goes back and what stays because someone changed it since.
 *
 * @param id - the agent's id
 * @param window - how far back
 * @param document - only this document; absent for every document
 * @returns the preview with the token to confirm it
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function previewRevert(id: string, window: RevertWindow, document?: string): Promise<RevertPreview> {
  return request("POST", `${agentPath(id)}/revert/preview`, document === undefined ? { window } : { window, document });
}

/**
 * Runs an undo exactly as previewed; when anything changed since, nothing is stored and a fresh preview comes back.
 *
 * @param id - the agent's id
 * @param window - how far back, as previewed
 * @param token - the preview's token
 * @param document - only this document, as previewed
 * @returns what the undo did
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function runRevert(id: string, window: RevertWindow, token: string, document?: string): Promise<RevertResult> {
  return request("POST", `${agentPath(id)}/revert`, document === undefined ? { window, token } : { window, token, document });
}

/**
 * Reads a sign-in that waits for the person's answer.
 *
 * @param state - the sign-in's state, from the page's address
 * @param signal - aborts the request
 * @returns the sign-in
 * @throws {@link ApiError} `401` when nobody is signed in, `403` when agents are off, `404` when the sign-in ended
 */
export function getConsent(state: string, signal?: AbortSignal): Promise<ConsentRequest> {
  return request("GET", `/api/v1/agents/consent?state=${encodeURIComponent(state)}`, undefined, signal);
}

/**
 * Lets the agent in; asks for a fresh confirmation of who the person is.
 *
 * @param answer - the person's choices
 * @returns the form that hands the sign-in back to the client, through {@link handBack}
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function answerConsent(answer: ConsentAnswer): Promise<ConsentForm> {
  return request("POST", "/api/v1/agents/consent", answer);
}

/** The request header that asks the authorization endpoint for the address back to the client instead of a redirect. */
export const HAND_BACK_HEADER = "X-Parison-Hand-Back";

/**
 * Hands the person's answer to the authorization endpoint and returns the address back to the client: with the code,
 * state and issuer after consent, with the error after a refusal.
 *
 * @remarks
 * A browser that follows a redirect after a posted form checks it against the page's `form-action` policy, which
 * admits only this server, so a form post could never reach the client. The endpoint therefore answers this request
 * with the address as JSON, and the page navigates there itself. A redirect instead (the session ended, the sign-in
 * was answered elsewhere) is not followed and counts as a failure.
 *
 * @param form - the form the server sent: the consent API's answer, or the sign-in's `deny`
 * @returns the address back to the client
 * @throws {@link ApiError} when the endpoint refuses, redirects or cannot be reached
 *
 * @example
 * ```ts
 * const form = await answerConsent(answer);
 * window.location.assign(await handBack(form));
 * ```
 */
export async function handBack(form: ConsentForm): Promise<string> {
  const headers = new Headers({ ...requestWriter().headers, Accept: "application/json", [HAND_BACK_HEADER]: "json" });
  const token = csrfToken();
  if (token !== null) {
    headers.set("X-XSRF-TOKEN", token);
  }
  const body = new URLSearchParams(form.fields.map((field) => [field.name, field.value]));
  let response: Response;
  try {
    response = await fetch(form.action, { method: "POST", headers, body, credentials: "same-origin", redirect: "manual" });
  } catch {
    throw new ApiError(0, "Network error", null);
  }
  if (!response.ok) {
    throw new ApiError(response.status, response.statusText || "Not handed back", null);
  }
  const answer = await response.json() as { location?: unknown };
  if (typeof answer.location !== "string") {
    throw new ApiError(response.status, "Not handed back", null);
  }
  return answer.location;
}

/**
 * Reads one page of every agent on the server, for administrators.
 *
 * @param cursor - the cursor of the page; absent for the first
 * @param signal - aborts the request
 * @returns the page
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getAgentOverview(cursor?: string, signal?: AbortSignal): Promise<AgentOverviewPage> {
  return request("GET", cursor === undefined ? agentKeys.overview : `${agentKeys.overview}?cursor=${encodeURIComponent(cursor)}`, undefined, signal);
}

/**
 * Revokes any agent, as an administrator; undoing its work is left to its person.
 *
 * @param id - the agent's id
 * @returns the agent, revoked
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function revokeAgentAsAdministrator(id: string): Promise<AgentOverview> {
  return request("POST", `${agentKeys.overview}/${encodeURIComponent(id)}/revoke`);
}

/**
 * Reads the installation's agent switches.
 *
 * @param signal - aborts the request
 * @returns the switches
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getAgentSwitches(signal?: AbortSignal): Promise<AgentSwitches> {
  return request("GET", agentKeys.switches, undefined, signal);
}

/**
 * Changes the installation's agent switches; asks for a fresh confirmation of who the person is.
 *
 * @param change - what changes
 * @returns the switches after the change
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function setAgentSwitches(change: Partial<AgentSwitches>): Promise<AgentSwitches> {
  return request("PUT", agentKeys.switches, change);
}

/**
 * Reads the installation's agent settings.
 *
 * @param signal - aborts the request
 * @returns the settings
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function getAgentServerSettings(signal?: AbortSignal): Promise<AgentServerSettings> {
  return request("GET", agentKeys.settings, undefined, signal);
}

/**
 * Changes the installation's agent settings; nothing is stored when one value is refused.
 *
 * @param change - what changes
 * @returns the settings after the change
 * @throws {@link ApiError} when the server refuses or cannot be reached
 */
export function changeAgentServerSettings(change: AgentServerSettingsChange): Promise<AgentServerSettings> {
  return request("PATCH", agentKeys.settings, change);
}

/**
 * Reads the scopes a project's modules declare with the values the signed-in person may give an agent: those the
 * person may change themselves (all of them for someone who manages the project), so anyone can narrow their agent,
 * such as to Japanese. A server that does not offer them, or a person who does not reach the project, gets an empty
 * list.
 *
 * @param projectId - the project's id
 * @param signal - aborts the request
 * @returns the scopes with their values
 * @throws {@link ApiError} when the server cannot be reached or fails
 */
export async function getGrantScopes(projectId: string, signal?: AbortSignal): Promise<ScopeChoice[]> {
  try {
    return await request<ScopeChoice[]>("GET", agentKeys.grantScopes(projectId), undefined, signal);
  } catch (error) {
    if (error instanceof ApiError && [403, 404, 405].includes(error.status) && !isLegalAgreementRequired(error.status, error.type)) {
      return [];
    }
    throw error;
  }
}

/** The person an agent works for. */
export interface AgentPerson {
  /** The login name. */
  username: string;
  /** The shown name. */
  displayName: string;
}

/** An agent working in a project, as every member of the project sees it: never its keys or what it may reach. */
export interface ProjectAgent {
  /** The connection's id. */
  id: string;
  /** The name it appears with. */
  name: string;
  /** Whose agent it is. */
  person: AgentPerson;
  /** Whether it appears as a participant of its own rather than as a badge on its person. */
  ownParticipant: boolean;
  /** The loosest way it may store its changes. */
  mode: AgentMode;
  /** The name its client claims; nobody checks it. */
  clientName: string;
  /** When it last called; absent if it never did. */
  lastUsed?: string | null;
}

/**
 * Reads the agents working in a project, newest first: those whose person still reaches the project and gave it
 * this project. A server without the list answers `null`, so the place can leave it out.
 *
 * @param projectId - the project's id
 * @param signal - aborts the request
 * @returns the agents, or `null` when the server does not list them
 * @throws {@link ApiError} when the project is out of reach, the server cannot be reached or fails
 */
export async function getProjectAgents(projectId: string, signal?: AbortSignal): Promise<ProjectAgent[] | null> {
  try {
    return await request<ProjectAgent[]>("GET", agentKeys.projectAgents(projectId), undefined, signal);
  } catch (error) {
    if (error instanceof ApiError && error.status === 405) {
      return null;
    }
    throw error;
  }
}
