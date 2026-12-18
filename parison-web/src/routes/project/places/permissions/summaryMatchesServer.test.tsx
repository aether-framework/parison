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
 * Seeded tests: for random memberships, team roles and module and scope rules, "what can Aiko do here?" says exactly
 * what the server answers for every module the project has turned on, never more and never less, and keeps saying it
 * while the pickers change the rules.
 *
 * @packageDocumentation
 */

import type { EffectiveAccessView } from "@parison/module-sdk";
import { patience, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { languageName } from "@parison/ui";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { ModuleRule, RuleTarget, RuleWay, ScopeChoice, ScopeRule } from "@/api/permissions";
import { hasRole, ROLES, type ModuleInfo, type Project, type ProjectMember, type Role } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { PersonAccessPanel } from "@/routes/project/places/permissions/AccessPanels";
import { createFakeRules, type FakeRules, type FakeWay } from "@/routes/project/places/permissions/fakeRules.test-support";

/** The fake server the mocked API answers from. */
const server = vi.hoisted<{ current: FakeRules | null }>(() => ({ current: null }));

vi.mock("@/api/permissions", async (original) => ({
  ...(await original<object>()),
  getPersonAccess: (_projectId: string, username: string) => Promise.resolve(server.current?.answer(username)),
  getRules: () => Promise.resolve(server.current?.rules()),
  getScopeChoices: () => Promise.resolve([LANGUAGES]),
  setModuleAccess: (_projectId: string, target: RuleTarget, module: string, access: "NONE" | "READ" | "CHANGE") => {
    server.current?.setModule(target, module, access);
    return Promise.resolve();
  },
  setScopeValues: (_projectId: string, target: RuleTarget, module: string, scope: string, values: readonly string[] | null) => {
    server.current?.setScope(target, module, scope, values);
    return Promise.resolve();
  },
}));

/** The installed modules. */
const MODULES = [
  { id: "core.translation", displayName: "Translation", documents: [] },
  { id: "core.map", displayName: "Map", documents: [] },
  { id: "core.items", displayName: "Items", documents: [] },
  { id: "core.dialogue", displayName: "Dialogue", documents: [] },
] as unknown as ModuleInfo[];

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve(MODULES),
}));

/** Translation's languages; `en` is held by rules but no longer offered, so it is named from its tag. */
const LANGUAGES: ScopeChoice = {
  module: "core.translation",
  scope: "language",
  title: "Languages",
  values: [
    { id: "de", displayName: "German" },
    { id: "ja", displayName: "Japanese" },
    { id: "fr", displayName: "French" },
  ],
};

/** The values rules draw from. */
const VALUES = ["de", "ja", "fr", "en"];

/**
 * A small seeded generator (mulberry32), so a failing seed replays exactly.
 *
 * @param seed - the seed
 * @returns the next number in [0, 1) on every call
 */
function generator(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = state;
    mixed = Math.imul(mixed ^ (mixed >>> 15), mixed | 1);
    mixed ^= mixed + Math.imul(mixed ^ (mixed >>> 7), mixed | 61);
    return ((mixed ^ (mixed >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Picks one of a list.
 *
 * @param random - the generator
 * @param list - the list
 * @returns one element
 */
function pick<T>(random: () => number, list: readonly T[]): T {
  const chosen = list[Math.floor(random() * list.length)];
  if (chosen === undefined) {
    throw new Error("nothing to pick from");
  }
  return chosen;
}

/**
 * A random project for one seed: turned-on modules, Aiko's ways, and rules on them and on an unrelated team.
 *
 * @param random - the generator
 * @returns the fake server, the turned-on modules and Aiko as the members endpoint lists her
 */
function randomProject(random: () => number): { fake: FakeRules; enabled: string[]; aiko: ProjectMember } {
  const all = MODULES.map((module) => module.id ?? "");
  const enabled = all.filter(() => random() < 0.75);
  const roles: Role[] = ["VIEWER", "COMMENTER", "EDITOR", "EDITOR"];
  const ways: FakeWay[] = [];
  if (random() < 0.85) {
    ways.push({ way: { source: "DIRECT", member: "aiko", team: null, teamName: null }, role: random() < 0.1 ? "ADMIN" : pick(random, roles) });
  }
  const teams = Math.floor(random() * 3);
  for (let index = 0; index < teams || ways.length === 0; index += 1) {
    ways.push({ way: { source: "TEAM", member: null, team: `t${String(index)}`, teamName: `Team ${String(index)}` }, role: pick(random, roles) });
  }
  const other: RuleWay = { source: "TEAM", member: null, team: "other", teamName: "Other" };
  const modules: ModuleRule[] = [];
  const scopes: ScopeRule[] = [];
  for (const way of [...ways.map((entry) => entry.way), other]) {
    for (const module of all) {
      if (random() < 0.3) {
        modules.push({ way, module, access: random() < 0.5 ? "NONE" : "READ" });
      }
    }
    if (random() < 0.5) {
      scopes.push({ way, module: "core.translation", scope: "language", values: VALUES.filter(() => random() < 0.4).sort() });
    }
  }
  const fake = createFakeRules({ enabled, people: new Map([["aiko", ways]]), modules, scopes });
  const role = ways.map((way) => way.role).reduce((best, next) => (ROLES.indexOf(next) > ROLES.indexOf(best) ? next : best));
  const aiko = {
    username: "aiko",
    displayName: "Aiko",
    role,
    directRole: ways.find((way) => way.way.source === "DIRECT")?.role ?? null,
    access: ways.map((way) => ({ source: way.way.source, role: way.role, team: way.way.team === null ? null : { id: way.way.team, name: way.way.teamName }, organization: null })),
  } as unknown as ProjectMember;
  return { fake, enabled, aiko };
}

/**
 * The group the summary must put a module in, read straight from the server's answer.
 *
 * @param view - the server's answer
 * @param module - the module
 * @returns the group
 */
function expectedGroup(view: EffectiveAccessView, module: string): string {
  const role = view.role ?? "VIEWER";
  if (hasRole(role, "ADMIN")) {
    return "change";
  }
  const access = view.modules[module]?.access ?? (hasRole(role, "EDITOR") ? "CHANGE" : "READ");
  return access === "CHANGE" ? "change" : access === "READ" ? "read" : "none";
}

/**
 * Waits until the summary says what the server answers now, module by module.
 *
 * @param panel - the panel
 * @param fake - the server
 * @param enabled - the turned-on modules
 * @param seed - the seed, for the message
 */
async function expectMatches(panel: HTMLElement, fake: FakeRules, enabled: readonly string[], seed: number): Promise<void> {
  const view = fake.answer("aiko");
  await waitFor(() => {
    for (const module of MODULES.map((entry) => entry.id ?? "")) {
      const item = panel.querySelector(`li[data-module="${module}"]`);
      const group = item?.closest("[data-group]")?.getAttribute("data-group") ?? null;
      if (!enabled.includes(module) || (hasRole(view.role ?? "VIEWER", "ADMIN"))) {
        expect(group, `seed ${String(seed)}: ${module} is not listed`).toBeNull();
        continue;
      }
      expect(group, `seed ${String(seed)}: ${module}`).toBe(expectedGroup(view, module));
      const scoped = expectedGroup(view, module) === "change" ? view.modules[module]?.scopes.language : undefined;
      const text = item?.textContent ?? "";
      for (const value of VALUES) {
        const name = LANGUAGES.values.find((choice) => choice.id === value)?.displayName ?? languageName(value, "en");
        expect(text.includes(name), `seed ${String(seed)}: ${module} names ${name}`).toBe(scoped?.includes(value) === true);
      }
    }
    const role = view.role ?? "VIEWER";
    expect(within(panel).getByText(new RegExp(`(works here as|As) ${({ VIEWER: "Viewer", COMMENTER: "Commenter", EDITOR: "Editor", ADMIN: "Administrator", OWNER: "Owner" } as const)[role]}`, "u"))).toBeTruthy();
  });
}

/**
 * Builds the project.
 *
 * @param enabled - the turned-on modules
 * @returns the project, managed by the user
 */
function project(enabled: readonly string[]): Project {
  return { id: "p1", name: "Sonnenbach", role: "ADMIN", modules: enabled, organization: null } as unknown as Project;
}

afterEach(() => {
  cleanup();
  clearResources();
});

const SEEDS = seedRange(1, 200, 40);
const PICKER_SEEDS = seedRange(1001, 40, 4);

describe("what can Aiko do here, for random rule sets", () => {
  it(`says for every turned-on module exactly what the server answers: ${seedsTitle(SEEDS, 200)}`, { timeout: patience(120_000) }, async () => {
    for (const seed of SEEDS) {
      const { fake, enabled, aiko } = randomProject(generator(seed));
      server.current = fake;
      render(<PersonAccessPanel id="panel" project={project(enabled)} member={aiko} canManage={false} />);
      const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
      await expectMatches(panel, fake, enabled, seed);
      cleanup();
      clearResources();
    }
  });

  it(`keeps saying what the server answers while the pickers change Aiko's rules: ${seedsTitle(PICKER_SEEDS, 40)}`, { timeout: patience(120_000) }, async () => {
    for (const seed of PICKER_SEEDS) {
      const random = generator(seed);
      const { fake, enabled, aiko } = randomProject(random);
      server.current = fake;
      render(<PersonAccessPanel id="panel" project={project(enabled)} member={aiko} canManage />);
      const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
      await expectMatches(panel, fake, enabled, seed);
      const own = aiko.directRole;
      if (own !== null && !hasRole(aiko.role, "ADMIN") && enabled.length > 0) {
        for (let step = 0; step < 4; step += 1) {
          const module = pick(random, enabled);
          const name = MODULES.find((entry) => entry.id === module)?.displayName ?? module;
          await userEvent.click(await within(panel).findByRole("combobox", { name: `What Aiko can do in ${name}` }));
          const options = await screen.findAllByRole("option");
          const option = pick(random, options);
          const before = JSON.stringify(fake.rules());
          await userEvent.click(option);
          // A choice equal to the current one changes nothing; any other is stored before the summary is checked.
          await waitFor(() => expect(option.getAttribute("aria-selected") === "true" || JSON.stringify(fake.rules()) !== before).toBe(true));
          await waitFor(() => expect(within(panel).getByRole("combobox", { name: `What Aiko can do in ${name}` }).hasAttribute("disabled")).toBe(false));
          await expectMatches(panel, fake, enabled, seed);
        }
      }
      cleanup();
      clearResources();
    }
  });
});
