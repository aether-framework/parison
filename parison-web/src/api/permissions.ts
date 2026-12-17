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
 * A project's module and scope rules for people and teams, what a person may do in the project as the server answers
 * it, and the project's agent policy.
 *
 * @remarks
 * Rules only ever narrow: a module rule caps what one membership or one team role allows in one module (hidden or read
 * only), a scope rule caps the changes it allows to some values of one of the module's scopes, such as some languages.
 * Owners and administrators of a project are never narrowed. What a person may do in the end is the server's answer to
 * {@link getPersonAccess}; the screens show that answer and never work it out themselves.
 *
 * @packageDocumentation
 */

import type { AgentAction, EffectiveAccessView, ModuleAccess } from "@parison/module-sdk";

import { ApiError, request } from "./client.ts";

/**
 * How much an agent may do on its own, from storing every change it is allowed to make to only suggesting.
 *
 * @remarks
 * - `ACCEPT_ALL`: every change the agent is allowed to make is stored.
 * - `SUGGEST_PER_AREA`: deleting is suggested; elsewhere each module of the connection says whether it suggests.
 * - `SUGGEST_DELICATE`: adding is stored; changing and deleting what exists is suggested.
 * - `SUGGEST_FIRST`: everything is suggested.
 */
export type AgentMode = "ACCEPT_ALL" | "SUGGEST_PER_AREA" | "SUGGEST_DELICATE" | "SUGGEST_FIRST";

/**
 * Every agent mode, from the loosest to the strictest.
 */
export const AGENT_MODES: readonly AgentMode[] = ["ACCEPT_ALL", "SUGGEST_PER_AREA", "SUGGEST_DELICATE", "SUGGEST_FIRST"];

/**
 * Every action an agent can be allowed, in the order the screens list them.
 */
export const AGENT_ACTIONS: readonly AgentAction[] = ["READ", "ADD", "CHANGE", "DELETE", "COMMENT"];

/**
 * The membership or team role a rule narrows.
 */
export interface RuleWay {
  /** `DIRECT` for a person's own membership, `TEAM` for a team's role. */
  readonly source: "DIRECT" | "TEAM";
  /** The member's login name; `null` for a team. */
  readonly member: string | null;
  /** The team's id; `null` for a membership. */
  readonly team: string | null;
  /** The team's name; `null` for a membership. */
  readonly teamName: string | null;
}

/**
 * Narrows what a membership or a team role allows in one module.
 */
export interface ModuleRule {
  /** The way it narrows. */
  readonly way: RuleWay;
  /** The module id. */
  readonly module: string;
  /** `NONE` hides the module, `READ` makes it read only; `CHANGE` is never stored. */
  readonly access: ModuleAccess;
}

/**
 * Narrows the changes a membership or a team role allows in one module to some values of one of its scopes.
 */
export interface ScopeRule {
  /** The way it narrows. */
  readonly way: RuleWay;
  /** The module id. */
  readonly module: string;
  /** The scope id, as the module declares it, such as `language`. */
  readonly scope: string;
  /** The values the way may change, sorted; empty allows no change in the module at all. */
  readonly values: readonly string[];
}

/**
 * A project's module and scope rules.
 */
export interface ProjectRules {
  /** The module rules. */
  readonly modules: readonly ModuleRule[];
  /** The scope rules. */
  readonly scopes: readonly ScopeRule[];
}

/**
 * One value a scope offers, such as a language.
 */
export interface ScopeValueChoice {
  /** The value as rules store it, such as `ja`. */
  readonly id: string;
  /** The name people see, such as "Japanese". */
  readonly displayName: string;
}

/**
 * A scope a module of the project declares, with the values the project offers for it.
 */
export interface ScopeChoice {
  /** The module id. */
  readonly module: string;
  /** The scope id within the module. */
  readonly scope: string;
  /** The scope's name people see, such as "Languages". */
  readonly title: string;
  /** The values, in the module's order. */
  readonly values: readonly ScopeValueChoice[];
}

/**
 * What agents may do in a project; a connection can only be stricter.
 */
export interface AgentPolicy {
  /** Whether agents may work in the project at all, the project's own switch. */
  readonly agentsAllowed: boolean;
  /** The loosest mode an agent works in here; a looser connection also suggests what this mode suggests. */
  readonly loosestMode: AgentMode;
  /** The actions agents may take here; reading is always among them. */
  readonly actions: readonly AgentAction[];
  /** Whether someone other than the person behind an agent must accept its suggestions. */
  readonly acceptByOther: boolean;
  /**
   * Whether writing tools that modules add later work at once for every agent here; otherwise such a tool waits until
   * an agent's person allows it. Reading tools always work.
   */
  readonly newWriteTools: boolean;
}

/**
 * The keys of the permission resources, all below the project's key so that a change to the project refreshes them.
 */
export const permissionKeys = {
  /**
   * What one person may do in a project.
   *
   * @param projectId - the project id
   * @param username - the person's login name
   * @returns the key
   */
  person: (projectId: string, username: string): string =>
    `/api/v1/projects/${projectId}/access/people/${encodeURIComponent(username)}`,
  /**
   * A project's rules.
   *
   * @param projectId - the project id
   * @returns the key
   */
  rules: (projectId: string): string => `/api/v1/projects/${projectId}/rules`,
  /**
   * The scopes a project's modules declare, with their values.
   *
   * @param projectId - the project id
   * @returns the key
   */
  scopes: (projectId: string): string => `/api/v1/projects/${projectId}/rules/scopes`,
  /**
   * A project's agent policy.
   *
   * @param projectId - the project id
   * @returns the key
   */
  agentPolicy: (projectId: string): string => `/api/v1/projects/${projectId}/agent-policy`,
};

/**
 * The address of a project.
 *
 * @param projectId - the project id
 * @returns the path
 */
function projectPath(projectId: string): string {
  return `/api/v1/projects/${encodeURIComponent(projectId)}`;
}

/**
 * The address of the rules of one way in one module.
 *
 * @param projectId - the project id
 * @param way - whose rules: a member by login name or a team by id
 * @param moduleId - the module id
 * @returns the path
 */
function wayModulePath(projectId: string, way: RuleTarget, moduleId: string): string {
  const owner = way.kind === "member" ? `members/${encodeURIComponent(way.username)}` : `teams/${encodeURIComponent(way.teamId)}`;
  return `${projectPath(projectId)}/rules/${owner}/modules/${encodeURIComponent(moduleId)}`;
}

/**
 * Whose rules change: a member's own membership, or a team's role.
 */
export type RuleTarget =
  | {
      /** A member's own membership. */
      readonly kind: "member";
      /** The member's login name. */
      readonly username: string;
    }
  | {
      /** A team's role. */
      readonly kind: "team";
      /** The team's id. */
      readonly teamId: string;
    };

/**
 * Reads what a person may do in a project: their role, and per module what the rules on all their ways leave of it.
 *
 * @remarks
 * A module the answer does not name is reached with the role alone. Owners and administrators are never narrowed, so
 * their answer names no module. Asking about someone else needs the role ADMIN.
 *
 * @param projectId - the project id
 * @param username - the person's login name
 * @param signal - aborts the request
 * @returns the server's answer
 * @throws {@link ApiError} when the server refuses, such as 404 for a person who does not reach the project
 */
export function getPersonAccess(projectId: string, username: string, signal?: AbortSignal): Promise<EffectiveAccessView> {
  return request<EffectiveAccessView>("GET", `${projectPath(projectId)}/access/people/${encodeURIComponent(username)}`, undefined, signal);
}

/**
 * Lists a project's module and scope rules, for its administrators.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the rules
 * @throws {@link ApiError} when the server refuses, such as 403 below ADMIN
 */
export function getRules(projectId: string, signal?: AbortSignal): Promise<ProjectRules> {
  return request<ProjectRules>("GET", `${projectPath(projectId)}/rules`, undefined, signal);
}

/**
 * Lists the scopes the project's modules declare and the values each offers, for the scope pickers.
 *
 * @remarks
 * A server that does not offer the listing answers 404 or 405, read here as "no scopes": the pickers then simply do not
 * appear, and the rules that exist are still shown.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the scopes, module by module
 * @throws {@link ApiError} when the server refuses otherwise
 */
export async function getScopeChoices(projectId: string, signal?: AbortSignal): Promise<readonly ScopeChoice[]> {
  try {
    return await request<ScopeChoice[]>("GET", `${projectPath(projectId)}/rules/scopes`, undefined, signal);
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 405)) {
      return [];
    }
    throw error;
  }
}

/**
 * Sets how far a member's own membership or a team's role goes in a module.
 *
 * @param projectId - the project id
 * @param target - the member or the team
 * @param moduleId - the module id
 * @param access - `NONE` hides the module, `READ` makes it read only, `CHANGE` removes the rule so the role decides
 * @returns resolves once the server stored it
 * @throws {@link ApiError} when the server refuses, such as 403 for narrowing an owner without being one
 */
export async function setModuleAccess(projectId: string, target: RuleTarget, moduleId: string, access: ModuleAccess): Promise<void> {
  await request<undefined>("PUT", wayModulePath(projectId, target, moduleId), { access });
}

/**
 * Sets the values of a module's scope a member's own membership or a team's role may change, or removes that limit.
 *
 * @param projectId - the project id
 * @param target - the member or the team
 * @param moduleId - the module id
 * @param scopeId - the scope id
 * @param values - the values, or `null` to remove the limit; an empty list allows no change in the module
 * @returns resolves once the server stored it
 * @throws {@link ApiError} when the server refuses, such as 422 for a value the scope does not know
 */
export async function setScopeValues(
  projectId: string,
  target: RuleTarget,
  moduleId: string,
  scopeId: string,
  values: readonly string[] | null,
): Promise<void> {
  const path = `${wayModulePath(projectId, target, moduleId)}/scopes/${encodeURIComponent(scopeId)}`;
  await (values === null ? request<undefined>("DELETE", path) : request<undefined>("PUT", path, { values }));
}

/**
 * Reads what agents may do in a project; every member may.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the policy
 * @throws {@link ApiError} when the server refuses
 */
export function getAgentPolicy(projectId: string, signal?: AbortSignal): Promise<AgentPolicy> {
  return request<AgentPolicy>("GET", `${projectPath(projectId)}/agent-policy`, undefined, signal);
}

/**
 * Changes what agents may do in a project; needs the role OWNER.
 *
 * @param projectId - the project id
 * @param policy - the loosest mode, the actions (reading is always kept) and whether someone else accepts
 * @returns the policy as the server stored it
 * @throws {@link ApiError} when the server refuses, such as 403 for someone who does not own the project
 */
export function setAgentPolicy(
  projectId: string,
  policy: Pick<AgentPolicy, "loosestMode" | "actions" | "acceptByOther" | "newWriteTools">,
): Promise<AgentPolicy> {
  return request<AgentPolicy>("PUT", `${projectPath(projectId)}/agent-policy`, policy);
}
