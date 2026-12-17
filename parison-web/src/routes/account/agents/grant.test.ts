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
 * Tests of the grant editor's model: the levels and their actions, deleting only with changing, a project newly
 * reached starting with reading, scope values, and, over seeded random edits, that every grant the editor writes
 * holds these rules and reads back as the levels the person chose.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { seedRange, seedsTitle } from "@parison/module-sdk/testing";

import type { ConnectionGrant } from "../../../api/agents.ts";
import {
  actionsOf,
  emptyProjects,
  GRANT_LEVELS,
  levelOf,
  reachesAnything,
  sameGrant,
  withLevel,
  withModule,
  withProject,
  withProjectGrant,
  withScopeValue,
  type GrantLevel,
} from "./grant.ts";

const P1 = "0193a1b2-0000-7000-8000-000000000001";
const P2 = "0193a1b2-0000-7000-8000-000000000002";

describe("the levels", () => {
  it("map to nested actions, and deleting only comes with changing", () => {
    assert.deepEqual(actionsOf("NONE", true), []);
    assert.deepEqual(actionsOf("READ", true), ["READ"]);
    assert.deepEqual(actionsOf("ADD", true), ["READ", "ADD", "COMMENT"]);
    assert.deepEqual(actionsOf("CHANGE", false), ["READ", "ADD", "CHANGE", "COMMENT"]);
    assert.deepEqual(actionsOf("CHANGE", true), ["READ", "ADD", "CHANGE", "DELETE", "COMMENT"]);
  });

  it("read back from actions as the highest level they cover fully", () => {
    for (const level of GRANT_LEVELS) {
      for (const deleteToo of [false, true]) {
        assert.equal(levelOf({ types: [], actions: actionsOf(level, deleteToo), scopes: {}, suggest: false }), level);
      }
    }
    assert.equal(levelOf(undefined), "NONE");
    assert.equal(levelOf({ types: [], actions: ["CHANGE", "READ"], scopes: {}, suggest: false }), "READ", "change without add reads as read");
  });
});

describe("a project", () => {
  it("starts with reading every content area when the agent first reaches it, and drops all of it when left", () => {
    const grant = withProject({ projects: [] }, P1, ["core.translation", "core.map"], true);
    assert.deepEqual(Object.keys(grant.projects[0]?.modules ?? {}).sort(), ["core.map", "core.translation"]);
    assert.equal(levelOf(grant.projects[0]?.modules["core.map"]), "READ");
    assert.equal(grant.projects[0]?.newWriteTools, false);
    assert.equal(reachesAnything(grant), true);
    assert.deepEqual(withProject(grant, P1, [], true), grant, "ticking it again keeps what was chosen");
    assert.deepEqual(withProject(grant, P1, [], false), { projects: [] });
  });

  it("is named when the agent can do nothing in it", () => {
    let grant = withProject({ projects: [] }, P1, ["core.map"], true);
    grant = withProjectGrant(grant, P1, (project) => withLevel(project, "core.map", "NONE", false));
    assert.deepEqual(emptyProjects(grant), [P1]);
    assert.equal(reachesAnything(grant), false);
  });
});

describe("scope values", () => {
  it("narrow a content area to the ticked values, and none ticked means all", () => {
    let grant = withProject({ projects: [] }, P1, ["core.translation"], true);
    grant = withProjectGrant(grant, P1, (project) => withLevel(project, "core.translation", "CHANGE", false));
    grant = withProjectGrant(grant, P1, (project) => withModule(project, "core.translation", (module) => withScopeValue(module, "language", "ja", true)));
    grant = withProjectGrant(grant, P1, (project) => withModule(project, "core.translation", (module) => withScopeValue(module, "language", "de", true)));
    assert.deepEqual(grant.projects[0]?.modules["core.translation"]?.scopes, { language: ["de", "ja"] });
    grant = withProjectGrant(grant, P1, (project) => withModule(project, "core.translation", (module) => withScopeValue(module, "language", "de", false)));
    grant = withProjectGrant(grant, P1, (project) => withModule(project, "core.translation", (module) => withScopeValue(module, "language", "ja", false)));
    assert.deepEqual(grant.projects[0]?.modules["core.translation"]?.scopes, {});
  });

  it("survive a change of level", () => {
    let grant = withProject({ projects: [] }, P1, ["core.translation"], true);
    grant = withProjectGrant(grant, P1, (project) => withModule(withLevel(project, "core.translation", "CHANGE", true), "core.translation",
      (module) => withScopeValue(module, "language", "ja", true)));
    grant = withProjectGrant(grant, P1, (project) => withLevel(project, "core.translation", "ADD", true));
    const module = grant.projects[0]?.modules["core.translation"];
    assert.deepEqual(module?.scopes, { language: ["ja"] });
    assert.equal(module?.actions.includes("DELETE"), false, "deleting goes with changing");
  });
});

describe("comparing grants", () => {
  it("ignores the order of projects, actions and values", () => {
    const a: ConnectionGrant = { projects: [
      { projectId: P1, modules: { m: { types: [], actions: ["READ", "ADD"], scopes: { s: ["a", "b"] }, suggest: false } }, newWriteTools: false },
      { projectId: P2, modules: {}, newWriteTools: true },
    ] };
    const b: ConnectionGrant = { projects: [
      { projectId: P2, modules: {}, newWriteTools: true },
      { newWriteTools: false, projectId: P1, modules: { m: { suggest: false, scopes: { s: ["b", "a"] }, actions: ["ADD", "READ"], types: [] } } },
    ] };
    assert.equal(sameGrant(a, b), true);
    assert.equal(sameGrant(a, { projects: [] }), false);
  });
});

/**
 * A small seeded generator.
 *
 * @param seed - the seed
 * @returns the next number in [0, 1)
 */
function mulberry32(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

const SEEDS = seedRange(1, 60, 6);

describe("random edits of a grant", () => {
  it(`keep its rules and read back as the chosen levels (${seedsTitle(SEEDS, 60)})`, () => {
    const projects = [P1, P2];
    const modules = ["core.translation", "core.map", "acme.items"];
    for (const seed of SEEDS) {
      const random = mulberry32(seed);
      const pick = <T,>(items: readonly T[]): T => items[Math.floor(random() * items.length)] as T;
      let grant: ConnectionGrant = { projects: [] };
      const model = new Map<string, Map<string, { level: GrantLevel; deleteToo: boolean; values: Set<string> }>>();
      for (let step = 0; step < 120; step++) {
        const project = pick(projects);
        const module = pick(modules);
        const roll = random();
        if (roll < 0.15) {
          const on = random() < 0.6;
          grant = withProject(grant, project, modules, on);
          if (!on) {
            model.delete(project);
          } else if (!model.has(project)) {
            model.set(project, new Map(modules.map((id) => [id, { level: "READ" as GrantLevel, deleteToo: false, values: new Set<string>() }])));
          }
        } else if (roll < 0.7 && model.has(project)) {
          const level = pick(GRANT_LEVELS);
          const deleteToo = random() < 0.5;
          grant = withProjectGrant(grant, project, (one) => withLevel(one, module, level, deleteToo));
          const areas = model.get(project);
          if (level === "NONE") {
            areas?.delete(module);
          } else {
            areas?.set(module, { level, deleteToo: deleteToo && level === "CHANGE", values: areas.get(module)?.values ?? new Set() });
          }
        } else if (model.get(project)?.has(module) === true) {
          const value = pick(["en", "de", "ja"]);
          const on = random() < 0.6;
          grant = withProjectGrant(grant, project, (one) => withModule(one, module, (area) => withScopeValue(area, "language", value, on)));
          const values = model.get(project)?.get(module)?.values;
          if (on) {
            values?.add(value);
          } else {
            values?.delete(value);
          }
        }
        const label = `seed ${String(seed)}, step ${String(step)}`;
        assert.deepEqual(grant.projects.map((one) => one.projectId).sort(), [...model.keys()].sort(), label);
        for (const one of grant.projects) {
          const areas = model.get(one.projectId);
          assert.deepEqual(Object.keys(one.modules).sort(), [...(areas?.keys() ?? [])].sort(), label);
          for (const [id, area] of Object.entries(one.modules)) {
            const expected = areas?.get(id);
            assert.equal(levelOf(area), expected?.level, label);
            assert.equal(area.actions.includes("DELETE"), expected?.deleteToo, label);
            assert.ok(!area.actions.includes("DELETE") || area.actions.includes("CHANGE"), `${label}: deleting without changing`);
            assert.ok(area.actions.includes("READ"), `${label}: a reached area is always read`);
            assert.deepEqual(area.scopes.language ?? [], [...(expected?.values ?? [])].sort(), label);
          }
        }
      }
    }
  });
});
