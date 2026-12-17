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
 * Organizations, their people and teams, and the roles teams have in projects, as the server's API serves them.
 *
 * @packageDocumentation
 */

import { request } from "./client.ts";
import type { PersonToAdd, Project, Role, TeamReference, UserReference } from "./types.ts";

/**
 * What a person may do in an organization: `MEMBER` belongs to it, `OWNER` also manages it and owns its projects.
 */
export type OrganizationRole = "MEMBER" | "OWNER";

/**
 * An organization, such as a studio.
 */
export interface Organization {
  /** The short name in addresses; it never changes. */
  readonly slug: string;
  /** The name people see. */
  readonly name: string;
  /** The role of the asking user; `null` for a server administrator outside it, who manages it as an owner. */
  readonly role: OrganizationRole | null;
  /** How many people belong to it. */
  readonly members: number;
  /** How many teams it has. */
  readonly teams: number;
  /** How many projects belong to it. */
  readonly projects: number;
  /** When it was created, as an ISO instant. */
  readonly createdAt: string;
  /** The version to send with a change. */
  readonly version: number;
}

/**
 * A person in an organization.
 */
export interface OrganizationMember {
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /** The role in the organization. */
  readonly role: OrganizationRole;
  /** The organization's teams the person is in, ordered by name. */
  readonly teams: readonly TeamReference[];
  /** When the person joined, as an ISO instant. */
  readonly addedAt: string;
}

/**
 * A person in a team.
 */
export interface TeamMember {
  /** The login name. */
  readonly username: string;
  /** The name other users see. */
  readonly displayName: string;
  /** The sign-in provider that keeps the membership in step with a group; `null` when added by hand. */
  readonly provider: string | null;
  /** The provider group the membership comes from; `null` when added by hand. */
  readonly group: string | null;
}

/**
 * A team of an organization.
 */
export interface Team {
  /** The team id. */
  readonly id: string;
  /** The name people see. */
  readonly name: string;
  /** What the team does; `null` when nothing is said. */
  readonly description: string | null;
  /** The people in it, ordered by display name. */
  readonly members: readonly TeamMember[];
  /** The projects it works on that the asking user can reach, ordered by name, with the team's role there. */
  readonly projects: readonly { readonly id: string; readonly name: string; readonly role: Role }[];
  /** The provider groups whose members join the team at sign-in. */
  readonly groups: readonly { readonly provider: string; readonly group: string }[];
  /** The version to send with a change. */
  readonly version: number;
  /** What the team suggests its people do in the projects it gives them; absent for nothing. */
  readonly suggestion?: { readonly activities: readonly string[]; readonly language: string | null };
}

/**
 * A team with a role in a project, and who is in it.
 */
export interface ProjectTeam {
  /** The team. */
  readonly team: TeamReference;
  /** The role every member of the team has in the project at least. */
  readonly role: Role;
  /** The people in the team, ordered by display name. */
  readonly members: readonly UserReference[];
}

/**
 * The teams of a project.
 */
export interface ProjectTeams {
  /** The organization the project belongs to; `null` for a personal project, which has no teams. */
  readonly organization: { readonly slug: string; readonly name: string } | null;
  /** The teams with a role, ordered by name. */
  readonly teams: readonly ProjectTeam[];
  /** The organization's other teams, ordered by name; empty unless the asking user manages the project. */
  readonly available: readonly TeamReference[];
}

/**
 * The cache keys of organizations, their parts and the teams of projects.
 */
export const organizationKeys = {
  /** The organizations the user sees. */
  all: "/api/v1/organizations",
  /**
   * One organization and everything below it.
   *
   * @param slug - the short name
   * @returns the key
   */
  one: (slug: string): string => `/api/v1/organizations/${encodeURIComponent(slug)}`,
  /**
   * The people of an organization.
   *
   * @param slug - the short name
   * @returns the key
   */
  members: (slug: string): string => `/api/v1/organizations/${encodeURIComponent(slug)}/members`,
  /**
   * The teams of an organization.
   *
   * @param slug - the short name
   * @returns the key
   */
  teams: (slug: string): string => `/api/v1/organizations/${encodeURIComponent(slug)}/teams`,
  /**
   * The projects of an organization.
   *
   * @param slug - the short name
   * @returns the key
   */
  projects: (slug: string): string => `/api/v1/organizations/${encodeURIComponent(slug)}/projects`,
  /**
   * The teams with a role in a project; below the project's key, so refreshing the project refreshes them.
   *
   * @param projectId - the project id
   * @returns the key
   */
  projectTeams: (projectId: string): string => `/api/v1/projects/${projectId}/teams`,
} as const;

/**
 * Lists the organizations the user belongs to; server administrators get every one.
 *
 * @param signal - aborts the request
 * @returns the organizations, ordered by name
 */
export function getOrganizations(signal?: AbortSignal): Promise<Organization[]> {
  return request("GET", organizationKeys.all, undefined, signal);
}

/**
 * Creates an organization; only server administrators may.
 *
 * @param name - the name
 * @param slug - the short name, or `null` to derive it from the name
 * @returns the organization, with the administrator as its owner
 */
export function createOrganization(name: string, slug: string | null): Promise<Organization> {
  return request("POST", organizationKeys.all, slug === null ? { name } : { name, slug });
}

/**
 * Reads one organization.
 *
 * @param slug - the short name
 * @param signal - aborts the request
 * @returns the organization with the user's role in it
 */
export function getOrganization(slug: string, signal?: AbortSignal): Promise<Organization> {
  return request("GET", organizationKeys.one(slug), undefined, signal);
}

/**
 * Renames an organization.
 *
 * @param slug - the short name
 * @param name - the new name
 * @param version - the version the change is based on
 * @returns the renamed organization
 */
export function renameOrganization(slug: string, name: string, version: number): Promise<Organization> {
  return request("PATCH", organizationKeys.one(slug), { name, version });
}

/**
 * Lists the people of an organization.
 *
 * @param slug - the short name
 * @param signal - aborts the request
 * @returns the members, ordered by display name
 */
export function getOrganizationMembers(slug: string, signal?: AbortSignal): Promise<OrganizationMember[]> {
  return request("GET", organizationKeys.members(slug), undefined, signal);
}

/**
 * Finds the people an organization's owner can add: active accounts whose login name or display name contains the
 * query, members marked as such.
 *
 * @param slug - the short name
 * @param query - at least two characters of a name
 * @param signal - aborts the request
 * @returns at most eight people, by display name, with their login and display names only
 */
export function findOrganizationPeople(slug: string, query: string, signal?: AbortSignal): Promise<PersonToAdd[]> {
  return request("GET", `/api/v1/organizations/${encodeURIComponent(slug)}/people?query=${encodeURIComponent(query)}`, undefined, signal);
}

/**
 * Adds a person to an organization or changes their role.
 *
 * @param slug - the short name
 * @param username - the person's login name
 * @param role - the role
 * @returns the membership
 */
export function setOrganizationMember(slug: string, username: string, role: OrganizationRole): Promise<OrganizationMember> {
  return request("PUT", `${organizationKeys.members(slug)}/${encodeURIComponent(username)}`, { role });
}

/**
 * Removes a person from an organization and its teams; people may leave themselves.
 *
 * @param slug - the short name
 * @param username - the person's login name
 * @returns when the person is gone
 */
export function removeOrganizationMember(slug: string, username: string): Promise<void> {
  return request("DELETE", `${organizationKeys.members(slug)}/${encodeURIComponent(username)}`);
}

/**
 * Lists the teams of an organization.
 *
 * @param slug - the short name
 * @param signal - aborts the request
 * @returns the teams, ordered by name
 */
export function getTeams(slug: string, signal?: AbortSignal): Promise<Team[]> {
  return request("GET", organizationKeys.teams(slug), undefined, signal);
}

/**
 * Creates a team.
 *
 * @param slug - the organization's short name
 * @param name - the team name
 * @param description - what the team does, or `null`
 * @returns the team
 */
export function createTeam(slug: string, name: string, description: string | null): Promise<Team> {
  return request("POST", organizationKeys.teams(slug), { name, description });
}

/**
 * Deletes a team; its roles in projects end, its members stay in the organization.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @returns when the team is gone
 */
export function deleteTeam(slug: string, teamId: string): Promise<void> {
  return request("DELETE", `${organizationKeys.teams(slug)}/${teamId}`);
}

/**
 * Adds a person to a team by hand, and to the organization if needed.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @param username - the person's login name
 * @returns the team
 */
export function addTeamMember(slug: string, teamId: string, username: string): Promise<Team> {
  return request("PUT", `${organizationKeys.teams(slug)}/${teamId}/members/${encodeURIComponent(username)}`);
}

/**
 * Replaces what a team suggests its people do; no activities and no language remove it.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @param suggestion - the activities, each `<module id>:<activity id>`, and the language or `null`
 * @param version - the version of the team the change is based on; an outdated one fails with `409`
 *   (`urn:parison:problem:version-conflict`)
 * @returns the team
 */
export function setTeamSuggestion(
  slug: string,
  teamId: string,
  suggestion: { readonly activities: readonly string[]; readonly language: string | null },
  version: number,
): Promise<Team> {
  return request("PUT", `${organizationKeys.teams(slug)}/${teamId}/suggestion`, { ...suggestion, version });
}

/**
 * Removes a person from a team; they stay in the organization.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @param username - the person's login name
 * @returns when the person left the team
 */
export function removeTeamMember(slug: string, teamId: string, username: string): Promise<void> {
  return request("DELETE", `${organizationKeys.teams(slug)}/${teamId}/members/${encodeURIComponent(username)}`);
}

/**
 * Lets the members of a provider group join a team at their sign-in; only owners of the organization may.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @param provider - the provider key
 * @param group - the group, as the provider names it
 * @returns the team
 */
export function addTeamGroup(slug: string, teamId: string, provider: string, group: string): Promise<Team> {
  return request("POST", `${organizationKeys.teams(slug)}/${teamId}/groups`, { provider, group });
}

/**
 * Stops filling a team from a provider group at sign-in.
 *
 * @param slug - the organization's short name
 * @param teamId - the team id
 * @param provider - the provider key
 * @param group - the group
 * @returns when the mapping is gone
 */
export function removeTeamGroup(slug: string, teamId: string, provider: string, group: string): Promise<void> {
  const query = new URLSearchParams({ provider, group });
  return request("DELETE", `${organizationKeys.teams(slug)}/${teamId}/groups?${query.toString()}`);
}

/**
 * Lists the projects of an organization the user can reach.
 *
 * @param slug - the short name
 * @param signal - aborts the request
 * @returns the projects, ordered by name
 */
export function getOrganizationProjects(slug: string, signal?: AbortSignal): Promise<Project[]> {
  return request("GET", organizationKeys.projects(slug), undefined, signal);
}

/**
 * Lists the teams with a role in a project.
 *
 * @param projectId - the project id
 * @param signal - aborts the request
 * @returns the teams, and the organization's other teams for a user who manages the project
 */
export function getProjectTeams(projectId: string, signal?: AbortSignal): Promise<ProjectTeams> {
  return request("GET", organizationKeys.projectTeams(projectId), undefined, signal);
}

/**
 * Gives a team a role in a project, or changes it.
 *
 * @param projectId - the project id
 * @param teamId - the team id
 * @param role - `VIEWER`, `EDITOR` or `ADMIN`; teams are never owners
 * @returns the team with its role
 */
export function setProjectTeam(projectId: string, teamId: string, role: Role): Promise<ProjectTeam> {
  return request("PUT", `${organizationKeys.projectTeams(projectId)}/${teamId}`, { role });
}

/**
 * Ends a team's role in a project.
 *
 * @param projectId - the project id
 * @param teamId - the team id
 * @returns when the team has no role there any more
 */
export function removeProjectTeam(projectId: string, teamId: string): Promise<void> {
  return request("DELETE", `${organizationKeys.projectTeams(projectId)}/${teamId}`);
}
