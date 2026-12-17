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
 * A fake of the server's rules for the tests of the people screens: memberships and team roles, module and scope
 * rules on them, and the server's answer about a person, worked out as the server works it out.
 *
 * @remarks
 * The answer follows the server's rules: owners and administrators are never narrowed and get no modules; otherwise
 * every module a rule on one of the person's ways names is answered with the highest, over the ways, of the way's role
 * capped by its module rule (a scope rule with no values makes the way read only), lowered to reading for a module the
 * project has turned off; a scope is named when every way that changes the module narrows it, with the union of their
 * values. The screens never compute this; the fake stands in for the server they ask.
 *
 * @packageDocumentation
 */

import type { EffectiveAccessView, ModuleAccess, ModuleAccessView } from "@parison/module-sdk";

import type { ModuleRule, ProjectRules, RuleTarget, RuleWay, ScopeRule } from "@/api/permissions";
import { hasRole, ROLES, type Role } from "@/api/types";

/**
 * One way a person reaches the project: their own membership or a team's role.
 */
export interface FakeWay {
  /** The way, as rules name it. */
  readonly way: RuleWay;
  /** The way's role. */
  readonly role: Role;
}

/**
 * The fake server.
 */
export interface FakeRules {
  /** The modules turned on in the project. */
  readonly enabled: readonly string[];
  /** The ways of each person, by login name. */
  readonly people: ReadonlyMap<string, readonly FakeWay[]>;
  /** The rules now. */
  rules(): ProjectRules;
  /**
   * Answers what a person may do, as the server does.
   *
   * @param username - the person
   * @returns the answer
   */
  answer(username: string): EffectiveAccessView;
  /**
   * Sets a module rule, as the server does: `CHANGE` removes it.
   *
   * @param target - the member or team
   * @param module - the module
   * @param access - the access
   */
  setModule(target: RuleTarget, module: string, access: ModuleAccess): void;
  /**
   * Sets or removes a scope rule.
   *
   * @param target - the member or team
   * @param module - the module
   * @param scope - the scope
   * @param values - the values, or `null` to remove the rule
   */
  setScope(target: RuleTarget, module: string, scope: string, values: readonly string[] | null): void;
}

/**
 * Tells whether a rule's way is the target.
 *
 * @param way - the rule's way
 * @param target - the member or team
 * @returns `true` if it is
 */
function same(way: RuleWay, target: RuleTarget): boolean {
  return target.kind === "member" ? way.source === "DIRECT" && way.member === target.username : way.source === "TEAM" && way.team === target.teamId;
}

/**
 * Tells whether two ways are one.
 *
 * @param left - one way
 * @param right - the other
 * @returns `true` if they are the same membership or team
 */
function sameWay(left: RuleWay, right: RuleWay): boolean {
  return left.source === right.source && left.member === right.member && left.team === right.team;
}

/**
 * The lower of two module accesses.
 *
 * @param left - one access
 * @param right - the other
 * @returns the lower
 */
function lower(left: ModuleAccess, right: ModuleAccess): ModuleAccess {
  const order: readonly ModuleAccess[] = ["NONE", "READ", "CHANGE"];
  return order.indexOf(left) <= order.indexOf(right) ? left : right;
}

/**
 * Creates the fake server.
 *
 * @param options - the turned-on modules, every person's ways and the rules to start with
 * @returns the fake
 */
export function createFakeRules(options: {
  readonly enabled: readonly string[];
  readonly people: ReadonlyMap<string, readonly FakeWay[]>;
  readonly modules?: readonly ModuleRule[];
  readonly scopes?: readonly ScopeRule[];
}): FakeRules {
  let modules: ModuleRule[] = [...(options.modules ?? [])];
  let scopes: ScopeRule[] = [...(options.scopes ?? [])];

  const wayModule = (way: FakeWay, module: string): ModuleAccess => {
    let access: ModuleAccess = hasRole(way.role, "EDITOR") ? "CHANGE" : "READ";
    for (const rule of modules) {
      if (sameWay(rule.way, way.way) && rule.module === module) {
        access = lower(access, rule.access);
      }
    }
    if (access === "CHANGE" && scopes.some((rule) => sameWay(rule.way, way.way) && rule.module === module && rule.values.length === 0)) {
      return "READ";
    }
    return access;
  };

  const answer = (username: string): EffectiveAccessView => {
    const ways = options.people.get(username) ?? [];
    if (ways.length === 0) {
      throw new Error(`${username} does not reach the project`);
    }
    const role = ways.map((way) => way.role).reduce((best, next) => (ROLES.indexOf(next) > ROLES.indexOf(best) ? next : best));
    const result: Record<string, ModuleAccessView> = {};
    if (hasRole(role, "ADMIN")) {
      return { role, modules: result };
    }
    const named = new Set<string>();
    for (const rule of [...modules, ...scopes]) {
      if (ways.some((way) => sameWay(way.way, rule.way))) {
        named.add(rule.module);
      }
    }
    for (const module of [...named].sort()) {
      let access: ModuleAccess = "NONE";
      for (const way of ways) {
        const next = wayModule(way, module);
        access = lower(access, next) === access ? next : access;
      }
      if (!options.enabled.includes(module)) {
        access = lower(access, "READ");
      }
      const changing = ways.filter((way) => wayModule(way, module) === "CHANGE");
      const scopeIds = [...new Set(scopes.filter((rule) => rule.module === module && ways.some((way) => sameWay(way.way, rule.way))).map((rule) => rule.scope))].sort();
      const narrowed: Record<string, readonly string[]> = {};
      for (const scope of scopeIds) {
        const rules = changing.map((way) => scopes.find((rule) => sameWay(rule.way, way.way) && rule.module === module && rule.scope === scope));
        if (changing.length > 0 && rules.every((rule) => rule !== undefined)) {
          narrowed[scope] = [...new Set(rules.flatMap((rule) => rule?.values ?? []))].sort();
        }
      }
      result[module] = { access, scopes: narrowed };
    }
    return { role, modules: result };
  };

  const wayOf = (target: RuleTarget): RuleWay => {
    for (const ways of options.people.values()) {
      const found = ways.find((way) => same(way.way, target));
      if (found !== undefined) {
        return found.way;
      }
    }
    throw new Error("no such way");
  };

  return {
    enabled: options.enabled,
    people: options.people,
    rules: () => ({ modules: [...modules], scopes: [...scopes] }),
    answer,
    setModule(target, module, access) {
      modules = modules.filter((rule) => !(same(rule.way, target) && rule.module === module));
      if (access !== "CHANGE") {
        modules.push({ way: wayOf(target), module, access });
      }
    },
    setScope(target, module, scope, values) {
      scopes = scopes.filter((rule) => !(same(rule.way, target) && rule.module === module && rule.scope === scope));
      if (values !== null) {
        scopes.push({ way: wayOf(target), module, scope, values: [...values].sort() });
      }
    },
  };
}
