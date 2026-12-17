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
 * The grant an agent works under, as the person edits it: per project, per content area one level of what it may
 * do, deleting as a choice of its own, and optionally only some values of a module's scope.
 *
 * @remarks
 * The server keeps a grant as lists of actions per module; people choose a level instead. The levels nest, so the
 * mapping both ways is exact for every grant this editor writes, and a stored grant with an unusual mix (such as
 * change without add) reads as the highest level its actions fully cover, which the editor then writes back whole.
 *
 * @packageDocumentation
 */

import type { ConnectionGrant, GrantAction, ModuleGrant, ProjectGrant } from "@/api/agents";

/** What an agent may do in one content area, from nothing to changing what is there. */
export type GrantLevel = "NONE" | "READ" | "ADD" | "CHANGE";

/** The levels, from least to most. */
export const GRANT_LEVELS: readonly GrantLevel[] = ["NONE", "READ", "ADD", "CHANGE"];

/** The actions each level includes; deleting is never part of a level. */
const LEVEL_ACTIONS: Readonly<Record<GrantLevel, readonly GrantAction[]>> = {
  NONE: [],
  READ: ["READ"],
  ADD: ["READ", "ADD", "COMMENT"],
  CHANGE: ["READ", "ADD", "COMMENT", "CHANGE"],
};

/**
 * Returns the level a module grant's actions cover fully.
 *
 * @param grant - the module grant, or `undefined` when the module is not reached
 * @returns the highest level whose every action is granted
 */
export function levelOf(grant: ModuleGrant | undefined): GrantLevel {
  if (grant === undefined) {
    return "NONE";
  }
  const has = new Set(grant.actions);
  let level: GrantLevel = "NONE";
  for (const candidate of GRANT_LEVELS) {
    if (LEVEL_ACTIONS[candidate].every((action) => has.has(action))) {
      level = candidate;
    }
  }
  return level;
}

/**
 * Returns the actions of a level, with deleting when asked for and the level allows changes.
 *
 * @param level - the level
 * @param deleteToo - whether the agent may delete too
 * @returns the actions, in the server's order
 */
export function actionsOf(level: GrantLevel, deleteToo: boolean): GrantAction[] {
  const actions = [...LEVEL_ACTIONS[level]];
  if (deleteToo && level === "CHANGE") {
    actions.push("DELETE");
  }
  const order: readonly GrantAction[] = ["READ", "ADD", "CHANGE", "DELETE", "COMMENT"];
  return order.filter((action) => actions.includes(action));
}

/**
 * Returns a project's grant, or `undefined` when the agent does not reach the project.
 *
 * @param grant - the whole grant
 * @param projectId - the project
 * @returns the project's grant
 */
export function projectOf(grant: ConnectionGrant, projectId: string): ProjectGrant | undefined {
  return grant.projects.find((project) => project.projectId === projectId);
}

/**
 * Lets the agent into a project, or out of it. A project it newly reaches starts with reading every content area
 * the project uses, the least that makes the project useful; leaving drops everything granted there.
 *
 * @param grant - the grant
 * @param projectId - the project
 * @param modules - the content areas the project uses
 * @param on - whether the agent reaches it
 * @returns the new grant
 */
export function withProject(grant: ConnectionGrant, projectId: string, modules: readonly string[], on: boolean): ConnectionGrant {
  const others = grant.projects.filter((project) => project.projectId !== projectId);
  if (!on) {
    return { projects: others };
  }
  const existing = projectOf(grant, projectId);
  if (existing !== undefined) {
    return grant;
  }
  const reading: Record<string, ModuleGrant> = {};
  for (const module of modules) {
    reading[module] = { types: [], actions: actionsOf("READ", false), scopes: {}, suggest: false };
  }
  return { projects: [...others, { projectId, modules: reading, newWriteTools: false }] };
}

/**
 * Changes one project's grant in place.
 *
 * @param grant - the grant
 * @param projectId - the project; nothing changes when the agent does not reach it
 * @param change - turns the project's grant into the new one
 * @returns the new grant
 */
export function withProjectGrant(grant: ConnectionGrant, projectId: string, change: (project: ProjectGrant) => ProjectGrant): ConnectionGrant {
  return { projects: grant.projects.map((project) => (project.projectId === projectId ? change(project) : project)) };
}

/**
 * Sets what the agent may do in one content area of a project; `NONE` takes the area out of the grant.
 *
 * @param project - the project's grant
 * @param module - the module id
 * @param level - the level
 * @param deleteToo - whether it may delete too
 * @returns the new project grant
 */
export function withLevel(project: ProjectGrant, module: string, level: GrantLevel, deleteToo: boolean): ProjectGrant {
  if (level === "NONE") {
    return { ...project, modules: Object.fromEntries(Object.entries(project.modules).filter(([id]) => id !== module)) };
  }
  const modules = { ...project.modules };
  const before = modules[module];
  modules[module] = {
    types: before?.types ?? [],
    actions: actionsOf(level, deleteToo),
    scopes: before?.scopes ?? {},
    suggest: before?.suggest ?? false,
  };
  return { ...project, modules };
}

/**
 * Changes a module grant of a project, if the agent reaches the module.
 *
 * @param project - the project's grant
 * @param module - the module id
 * @param change - turns the module grant into the new one
 * @returns the new project grant
 */
export function withModule(project: ProjectGrant, module: string, change: (grant: ModuleGrant) => ModuleGrant): ProjectGrant {
  const before = project.modules[module];
  return before === undefined ? project : { ...project, modules: { ...project.modules, [module]: change(before) } };
}

/**
 * Ticks or unticks one value of a module's scope; no value ticked means every value.
 *
 * @param grant - the module grant
 * @param scope - the scope id
 * @param value - the value id
 * @param on - whether the value is ticked
 * @returns the new module grant
 */
export function withScopeValue(grant: ModuleGrant, scope: string, value: string, on: boolean): ModuleGrant {
  const values = new Set(grant.scopes[scope] ?? []);
  if (on) {
    values.add(value);
  } else {
    values.delete(value);
  }
  const others = Object.entries(grant.scopes).filter(([id]) => id !== scope);
  return { ...grant, scopes: Object.fromEntries(values.size === 0 ? others : [...others, [scope, [...values].sort()]]) };
}

/**
 * Names the projects of a grant in which the agent can do nothing, so the editor can say so before it is saved.
 *
 * @param grant - the grant
 * @returns the ids of projects without any content area
 */
export function emptyProjects(grant: ConnectionGrant): string[] {
  return grant.projects.filter((project) => Object.keys(project.modules).length === 0).map((project) => project.projectId);
}

/**
 * Tells whether a grant lets the agent do anything at all.
 *
 * @param grant - the grant
 * @returns whether some project has some content area
 */
export function reachesAnything(grant: ConnectionGrant): boolean {
  return grant.projects.some((project) => Object.values(project.modules).some((module) => module.actions.length > 0));
}

/**
 * Tells whether a grant reaches something but lets the agent only read there: no content area it reaches allows more
 * than reading, so it changes nothing, however its changes would be stored.
 *
 * @param grant - the grant
 * @returns whether the agent can only read
 */
export function readsOnly(grant: ConnectionGrant): boolean {
  return reachesAnything(grant) && grant.projects.every((project) => Object.values(project.modules).every((module) => module.actions.every((action) => action === "READ")));
}

/**
 * Compares two grants by content, ignoring the order of projects, actions and values.
 *
 * @param a - one grant
 * @param b - the other grant
 * @returns whether they grant the same
 */
export function sameGrant(a: ConnectionGrant, b: ConnectionGrant): boolean {
  return canonical(a) === canonical(b);
}

/**
 * Writes a grant in one order, for comparing.
 *
 * @param grant - the grant
 * @returns its canonical JSON
 */
function canonical(grant: ConnectionGrant): string {
  const sortedObject = (value: unknown): unknown => {
    if (Array.isArray(value)) {
      return value.map(sortedObject).sort((x, y) => JSON.stringify(x).localeCompare(JSON.stringify(y)));
    }
    if (value !== null && typeof value === "object") {
      return Object.fromEntries(Object.entries(value).filter(([, child]) => child !== undefined)
        .sort(([x], [y]) => x.localeCompare(y)).map(([key, child]) => [key, sortedObject(child)]));
    }
    return value;
  };
  return JSON.stringify(sortedObject(grant));
}
