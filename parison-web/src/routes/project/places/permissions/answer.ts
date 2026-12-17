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
 * Reads an answer about access, as the server gives it, into what the people screens say: per module of the project,
 * whether someone changes it (all of it or only some values), only reads it, or does not see it.
 *
 * @remarks
 * Nothing here decides access. A person's answer comes from the server as it is; only a team's own rules, which the
 * server lists but does not sum up, are read here into the same shape, with the server's rules for a single way.
 *
 * @packageDocumentation
 */

import type { EffectiveAccessView, ModuleAccess, ModuleAccessView } from "@parison/module-sdk";

import type { ProjectRules, RuleTarget, RuleWay } from "@/api/permissions";
import { hasRole, type Role } from "@/api/types";

/**
 * What someone may do in one module, in the words the screens use.
 *
 * - `change`: changes the module's documents.
 * - `changeSome`: changes only what touches some values of the module's scopes, and reads the rest.
 * - `read`: only reads.
 * - `none`: does not see the module's documents.
 */
export type AccessKind = "change" | "changeSome" | "read" | "none";

/**
 * Every kind of access, in the order the summary lists them: from the most to the least.
 */
export const ACCESS_KINDS: readonly AccessKind[] = ["change", "changeSome", "read", "none"];

/**
 * The values of one scope someone may change in a module.
 */
export interface ScopeLimit {
  /** The scope id, such as `language`. */
  readonly scope: string;
  /** The values, as the server lists them. */
  readonly values: readonly string[];
}

/**
 * What someone may do in one module.
 */
export interface ModuleAnswer {
  /** The module id. */
  readonly module: string;
  /** The kind of access. */
  readonly kind: AccessKind;
  /** For `changeSome`, the values per scope; empty otherwise. */
  readonly limits: readonly ScopeLimit[];
}

/**
 * What someone may do in a project, module by module.
 */
export interface AccessAnswer {
  /** The role. */
  readonly role: Role;
  /** Whether the role is above every rule: owners and administrators of the project. */
  readonly exempt: boolean;
  /** One answer per module the project has turned on, in the project's order. */
  readonly modules: readonly ModuleAnswer[];
}

/**
 * Tells whether a role is above module and scope rules.
 *
 * @param role - the role
 * @returns `true` for owners and administrators
 */
export function exemptRole(role: Role): boolean {
  return hasRole(role, "ADMIN");
}

/**
 * Reads the server's answer about one person (or the answer worked out for a team) into the summary's words.
 *
 * @remarks
 * A module the answer does not name is reached with the role alone: editors change it, everyone else reads it. Whether
 * someone may comment is not part of the answer, so the summary never claims it; the role, which the summary names,
 * says it. A module the answer narrows to `CHANGE` with scope values changes only those; a scope with no values
 * leaves nothing to change, so the module reads. Only the modules the project has turned on are answered: a module
 * that is off keeps its documents readable for everyone and changeable by no one, which the modules place says.
 *
 * @param view - the answer, with a role
 * @param modules - the ids of the modules the project has turned on, in the project's order
 * @returns the answer per module
 * @throws Error when the answer has no role; the server answers 404 for someone who does not reach the project
 */
export function readAnswer(view: EffectiveAccessView, modules: readonly string[]): AccessAnswer {
  const role = view.role;
  if (role === null) {
    throw new Error("an answer about someone who reaches the project carries a role");
  }
  const exempt = exemptRole(role);
  return {
    role,
    exempt,
    modules: modules.map((module): ModuleAnswer => {
      if (exempt) {
        return { module, kind: "change", limits: [] };
      }
      const entry: ModuleAccessView | undefined = view.modules[module];
      const access: ModuleAccess = entry?.access ?? (hasRole(role, "EDITOR") ? "CHANGE" : "READ");
      if (access === "NONE") {
        return { module, kind: "none", limits: [] };
      }
      if (access === "READ") {
        return { module, kind: "read", limits: [] };
      }
      const limits = Object.entries(entry?.scopes ?? {})
        .map(([scope, values]): ScopeLimit => ({ scope, values: [...values] }))
        .sort((left, right) => left.scope.localeCompare(right.scope));
      if (limits.some((limit) => limit.values.length === 0)) {
        return { module, kind: "read", limits: [] };
      }
      return limits.length === 0 ? { module, kind: "change", limits: [] } : { module, kind: "changeSome", limits };
    }),
  };
}

/**
 * Tells whether a rule's way is the given member's own membership or the given team's role.
 *
 * @param way - the rule's way
 * @param target - the member or the team
 * @returns `true` if the rule narrows that way
 */
export function narrows(way: RuleWay, target: RuleTarget): boolean {
  return target.kind === "member"
    ? way.source === "DIRECT" && way.member === target.username
    : way.source === "TEAM" && way.team === target.teamId;
}

/**
 * The module rule of one way in one module.
 *
 * @param rules - the project's rules
 * @param target - the member or the team
 * @param module - the module id
 * @returns `NONE` or `READ` when a rule narrows the way, `CHANGE` when none does and the role decides alone
 */
export function moduleRuleOf(rules: ProjectRules, target: RuleTarget, module: string): ModuleAccess {
  return rules.modules.find((rule) => rule.module === module && narrows(rule.way, target))?.access ?? "CHANGE";
}

/**
 * The scope rules of one way in one module.
 *
 * @param rules - the project's rules
 * @param target - the member or the team
 * @param module - the module id
 * @returns the values per narrowed scope id; a scope that is absent is not narrowed
 */
export function scopeRulesOf(rules: ProjectRules, target: RuleTarget, module: string): Readonly<Record<string, readonly string[]>> {
  const found: Record<string, readonly string[]> = {};
  for (const rule of rules.scopes) {
    if (rule.module === module && narrows(rule.way, target)) {
      found[rule.scope] = rule.values;
    }
  }
  return found;
}

/**
 * Works out what one way alone allows, such as a team's role with the team's rules, in the shape of the server's
 * answer about a person.
 *
 * @remarks
 * This is the server's rule for a single way: owners and administrators are never narrowed; otherwise the module rule
 * caps the role (`NONE` hides the module, `READ` makes it read only), and for a way that changes the module, every
 * scope rule limits the changes to its values, an empty list to none at all. A person's own answer is never worked out
 * here; it comes from the server, which sums up every way the person has.
 *
 * @param role - the way's role
 * @param rules - the project's rules
 * @param target - the way
 * @param modules - the ids of the modules the project has turned on
 * @returns the answer, naming only the modules a rule narrows, as the server does
 */
export function wayView(role: Role, rules: ProjectRules, target: RuleTarget, modules: readonly string[]): EffectiveAccessView {
  const answer: Record<string, ModuleAccessView> = {};
  if (exemptRole(role)) {
    return { role, modules: answer };
  }
  const roleAccess: ModuleAccess = hasRole(role, "EDITOR") ? "CHANGE" : "READ";
  for (const module of modules) {
    const rule = moduleRuleOf(rules, target, module);
    const scopes = scopeRulesOf(rules, target, module);
    const narrowed = rule !== "CHANGE" || Object.keys(scopes).length > 0;
    if (!narrowed) {
      continue;
    }
    const capped: ModuleAccess = rule === "NONE" ? "NONE" : rule === "READ" ? "READ" : roleAccess;
    const closed = Object.values(scopes).some((values) => values.length === 0);
    const access: ModuleAccess = capped === "CHANGE" && closed ? "READ" : capped;
    answer[module] = { access, scopes: access === "CHANGE" ? scopes : {} };
  }
  return { role, modules: answer };
}
