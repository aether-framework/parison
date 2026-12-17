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
 * Tests of the people screens' permissions: the answer to "what can Aiko do here?" says what the server answered,
 * the module and scope pickers narrow exactly the way they belong to and are undoable, a team's panel narrows the
 * team, the agent policy is changed only by owners, and every control is reached and worked by keyboard.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { AgentPolicy, RuleTarget, ScopeChoice } from "@/api/permissions";
import type { ModuleInfo, Project, ProjectMember, Role } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { AccessToggle, PersonAccessPanel, TeamAccessPanel } from "@/routes/project/places/permissions/AccessPanels";
import { AgentPolicySection } from "@/routes/project/places/permissions/AgentPolicySection";
import { readAnswer, wayView } from "@/routes/project/places/permissions/answer";
import { createFakeRules, type FakeRules, type FakeWay } from "@/routes/project/places/permissions/fakeRules.test-support";
import { useState, type ReactElement } from "react";

/** The fake server the mocked API answers from. */
const server = vi.hoisted<{ current: FakeRules | null; policy: AgentPolicy; choices: ScopeChoice[] }>(() => ({
  current: null,
  policy: { agentsAllowed: true, loosestMode: "ACCEPT_ALL", actions: ["READ", "ADD", "CHANGE", "COMMENT"], acceptByOther: false, newWriteTools: false },
  choices: [],
}));

/** The calls the mocked API saw. */
const calls = vi.hoisted(() => ({
  setModuleAccess: [] as { target: RuleTarget; module: string; access: string }[],
  setScopeValues: [] as { target: RuleTarget; module: string; scope: string; values: readonly string[] | null }[],
  setAgentPolicy: [] as unknown[],
  getPersonAccess: 0,
}));

vi.mock("@/api/permissions", async (original) => ({
  ...(await original<object>()),
  getPersonAccess: (_projectId: string, username: string) => {
    calls.getPersonAccess += 1;
    return Promise.resolve(server.current?.answer(username));
  },
  getRules: () => Promise.resolve(server.current?.rules()),
  getScopeChoices: () => Promise.resolve(server.choices),
  setModuleAccess: (_projectId: string, target: RuleTarget, module: string, access: "NONE" | "READ" | "CHANGE") => {
    calls.setModuleAccess.push({ target, module, access });
    server.current?.setModule(target, module, access);
    return Promise.resolve();
  },
  setScopeValues: (_projectId: string, target: RuleTarget, module: string, scope: string, values: readonly string[] | null) => {
    calls.setScopeValues.push({ target, module, scope, values });
    server.current?.setScope(target, module, scope, values);
    return Promise.resolve();
  },
  getAgentPolicy: () => Promise.resolve(server.policy),
  setAgentPolicy: (_projectId: string, policy: Pick<AgentPolicy, "loosestMode" | "actions" | "acceptByOther" | "newWriteTools">) => {
    calls.setAgentPolicy.push(policy);
    server.policy = { ...server.policy, ...policy, actions: [...new Set(["READ" as const, ...policy.actions])] };
    return Promise.resolve(server.policy);
  },
}));

/** The installed modules, with their names. */
export const MODULES: ModuleInfo[] = [
  { id: "core.translation", displayName: "Translation", documents: [] },
  { id: "core.map", displayName: "Map", documents: [] },
  { id: "core.items", displayName: "Items", documents: [] },
  { id: "core.dialogue", displayName: "Dialogue", documents: [] },
] as unknown as ModuleInfo[];

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve(MODULES),
}));

/** The scopes of the tests: Translation's languages. */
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

/** Aiko's own membership. */
const AIKO_WAY = { source: "DIRECT", member: "aiko", team: null, teamName: null } as const;

/** The team Artists. */
const ARTISTS_WAY = { source: "TEAM", member: null, team: "t1", teamName: "Artists" } as const;

/**
 * Builds a project.
 *
 * @param role - the user's role
 * @param modules - the turned-on modules
 * @returns the project
 */
function project(role: Role, modules: readonly string[] = ["core.translation", "core.map", "core.items"]): Project {
  return { id: "p1", name: "Sonnenbach", role, modules, organization: null } as unknown as Project;
}

/**
 * Builds a member.
 *
 * @param username - the login name
 * @param displayName - the name
 * @param ways - the ways, as the members endpoint lists them
 * @returns the member
 */
function member(username: string, displayName: string, ways: readonly FakeWay[]): ProjectMember {
  const own = ways.find((way) => way.way.source === "DIRECT")?.role ?? null;
  const role = ways.map((way) => way.role).sort((a, b) => ["VIEWER", "COMMENTER", "EDITOR", "ADMIN", "OWNER"].indexOf(b) - ["VIEWER", "COMMENTER", "EDITOR", "ADMIN", "OWNER"].indexOf(a))[0] ?? "VIEWER";
  return {
    username,
    displayName,
    role,
    directRole: own,
    access: ways.map((way) => ({
      source: way.way.source,
      role: way.role,
      team: way.way.team === null ? null : { id: way.way.team, name: way.way.teamName },
      organization: way.way.team === null ? null : { slug: "studio", name: "Studio" },
    })),
  } as unknown as ProjectMember;
}

/**
 * Sets up the fake server with Aiko.
 *
 * @param ways - Aiko's ways
 * @returns the fake
 */
function withAiko(ways: readonly FakeWay[]): FakeRules {
  server.current = createFakeRules({ enabled: ["core.translation", "core.map", "core.items"], people: new Map([["aiko", ways]]) });
  return server.current;
}

/**
 * The group a module stands in, in the rendered summary.
 *
 * @param panel - the panel
 * @param module - the module id
 * @returns the group, or `null` when the module is not listed
 */
function groupIn(panel: HTMLElement, module: string): string | null {
  return panel.querySelector(`li[data-module="${module}"]`)?.closest("[data-group]")?.getAttribute("data-group") ?? null;
}

beforeEach(() => {
  calls.setModuleAccess.length = 0;
  calls.setScopeValues.length = 0;
  calls.setAgentPolicy.length = 0;
  calls.getPersonAccess = 0;
  server.choices = [LANGUAGES];
  server.policy = { agentsAllowed: true, loosestMode: "ACCEPT_ALL", actions: ["READ", "ADD", "CHANGE", "COMMENT"], acceptByOther: false, newWriteTools: false };
});

afterEach(() => {
  cleanup();
  clearResources();
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

describe("reading the server's answer", () => {
  it("reads a module the answer leaves out by the role, and never lists a module that is off", () => {
    const editor = readAnswer({ role: "EDITOR", modules: {} }, ["a", "b"]);
    expect(editor.modules.map((module) => module.kind)).toEqual(["change", "change"]);
    const commenter = readAnswer({ role: "COMMENTER", modules: { a: { access: "NONE", scopes: {} } } }, ["a", "b"]);
    expect(commenter.modules.map((module) => module.kind)).toEqual(["none", "read"]);
    expect(readAnswer({ role: "EDITOR", modules: { c: { access: "NONE", scopes: {} } } }, ["a"]).modules.map((module) => module.module)).toEqual(["a"]);
  });

  it("names the scope values a changed module is limited to, and reads a module whose limit leaves nothing", () => {
    const answer = readAnswer({ role: "EDITOR", modules: { a: { access: "CHANGE", scopes: { language: ["ja", "de"] } }, b: { access: "CHANGE", scopes: { language: [] } } } }, ["a", "b"]);
    expect(answer.modules[0]).toEqual({ module: "a", kind: "changeSome", limits: [{ scope: "language", values: ["ja", "de"] }] });
    expect(answer.modules[1]?.kind).toBe("read");
  });

  it("says owners and administrators change everything, whatever the answer names", () => {
    const answer = readAnswer({ role: "ADMIN", modules: { a: { access: "NONE", scopes: {} } } }, ["a"]);
    expect(answer.exempt).toBe(true);
    expect(answer.modules[0]?.kind).toBe("change");
  });

  it("works out a team's own rules as the server does for one way", () => {
    const rules = {
      modules: [{ way: ARTISTS_WAY, module: "a", access: "READ" as const }, { way: AIKO_WAY, module: "b", access: "NONE" as const }],
      scopes: [{ way: ARTISTS_WAY, module: "c", scope: "language", values: ["ja"] }, { way: ARTISTS_WAY, module: "d", scope: "language", values: [] }],
    };
    const team = { kind: "team", teamId: "t1" } as const;
    expect(wayView("EDITOR", rules, team, ["a", "b", "c", "d"])).toEqual({
      role: "EDITOR",
      modules: {
        a: { access: "READ", scopes: {} },
        c: { access: "CHANGE", scopes: { language: ["ja"] } },
        d: { access: "READ", scopes: {} },
      },
    });
    expect(wayView("VIEWER", rules, team, ["c"]).modules.c).toEqual({ access: "READ", scopes: {} });
    expect(wayView("ADMIN", rules, team, ["a"]).modules).toEqual({});
  });
});

describe("what can Aiko do here", () => {
  it("shows the server's answer in groups, with the values a module is limited to", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    server.current?.setModule({ kind: "member", username: "aiko" }, "core.map", "NONE");
    server.current?.setScope({ kind: "member", username: "aiko" }, "core.translation", "language", ["ja", "de"]);
    render(<PersonAccessPanel id="panel" project={project("EDITOR")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage={false} />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    await waitFor(() => expect(groupIn(panel, "core.translation")).toBe("change"));
    expect(within(panel).getByText("Aiko works here as Editor.")).toBeTruthy();
    expect(panel.querySelector('li[data-module="core.translation"]')?.textContent).toContain("only German and Japanese");
    expect(groupIn(panel, "core.map")).toBe("none");
    expect(groupIn(panel, "core.items")).toBe("change");
    expect(within(panel).getByText("Doesn't see")).toBeTruthy();
    // Someone who only asks about themselves gets no pickers.
    expect(within(panel).queryByRole("combobox")).toBeNull();
  });

  it("tells an administrator they cannot be narrowed, and offers no pickers", async () => {
    withAiko([{ way: AIKO_WAY, role: "ADMIN" }]);
    render(<PersonAccessPanel id="panel" project={project("OWNER")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "ADMIN" }])} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    expect(await within(panel).findByText(/As Administrator, Aiko can do everything here/u)).toBeTruthy();
    expect(within(panel).getByText(/can't be narrowed/u)).toBeTruthy();
    expect(within(panel).queryByRole("combobox")).toBeNull();
  });

  it("sends someone who works here only through a team to the team", async () => {
    const ways = [{ way: ARTISTS_WAY, role: "EDITOR" as const }];
    withAiko(ways);
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", ways)} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    expect(await within(panel).findByText(/works here only through teams/u)).toBeTruthy();
    expect(within(panel).queryByRole("combobox")).toBeNull();
  });

  it("names the teams that give more, beside the pickers of the own membership", async () => {
    const ways = [{ way: AIKO_WAY, role: "VIEWER" as const }, { way: ARTISTS_WAY, role: "EDITOR" as const }];
    withAiko(ways);
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", ways)} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    expect(await within(panel).findByText(/also works here through team Artists/u)).toBeTruthy();
    // The own role only reads, so a module offers "can see" and "can't see".
    await userEvent.click(await within(panel).findByRole("combobox", { name: "What Aiko can do in Map" }));
    expect((await screen.findAllByRole("option")).map((option) => option.textContent)).toEqual([
      expect.stringContaining("Can see"),
      expect.stringContaining("Can't see"),
    ]);
  });
});

describe("narrowing a member", () => {
  it("narrows only the member's own membership, shows the server's new answer, and undoes from the toast", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    await waitFor(() => expect(groupIn(panel, "core.map")).toBe("change"));
    await userEvent.click(await within(panel).findByRole("combobox", { name: "What Aiko can do in Map" }));
    await userEvent.click(await screen.findByRole("option", { name: /Can only read/u }));
    await waitFor(() => expect(calls.setModuleAccess).toEqual([{ target: { kind: "member", username: "aiko" }, module: "core.map", access: "READ" }]));
    await waitFor(() => expect(groupIn(panel, "core.map")).toBe("read"));
    const toast = await waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message === "Aiko can now only read Map.");
      expect(found).toBeTruthy();
      return found;
    });
    toast?.action?.run();
    await waitFor(() => expect(calls.setModuleAccess.at(-1)).toEqual({ target: { kind: "member", username: "aiko" }, module: "core.map", access: "CHANGE" }));
    await waitFor(() => expect(groupIn(panel, "core.map")).toBe("change"));
  });

  it("limits a module to some languages only once one is chosen, and lifts the limit again", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    await userEvent.click(await within(panel).findByRole("checkbox", { name: "Only certain Languages" }));
    // Opening the limit takes nothing away by itself.
    expect(calls.setScopeValues).toEqual([]);
    await userEvent.click(within(panel).getByRole("checkbox", { name: "Japanese" }));
    await waitFor(() => expect(calls.setScopeValues).toEqual([{ target: { kind: "member", username: "aiko" }, module: "core.translation", scope: "language", values: ["ja"] }]));
    await waitFor(() => expect(panel.querySelector('li[data-module="core.translation"]')?.textContent).toContain("only Japanese"));
    await userEvent.click(within(panel).getByRole("checkbox", { name: "Japanese" }));
    await waitFor(() => expect(calls.setScopeValues.at(-1)?.values).toEqual([]));
    expect(await within(panel).findByText("With nothing chosen, Aiko can only read Translation.")).toBeTruthy();
    await waitFor(() => expect(groupIn(panel, "core.translation")).toBe("read"));
    await userEvent.click(within(panel).getByRole("checkbox", { name: "Only certain Languages" }));
    await waitFor(() => expect(calls.setScopeValues.at(-1)?.values).toBeNull());
    await waitFor(() => expect(groupIn(panel, "core.translation")).toBe("change"));
  });

  it("shows a stored language limit when the server lists no scopes, and lifts it", async () => {
    server.choices = [];
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    server.current?.setScope({ kind: "member", username: "aiko" }, "core.translation", "language", ["ja"]);
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    const limit = await within(panel).findByRole("checkbox", { name: "Only certain languages" });
    expect(limit.getAttribute("aria-checked")).toBe("true");
    expect(within(panel).getByRole("checkbox", { name: "Japanese" }).getAttribute("aria-checked")).toBe("true");
    await userEvent.click(limit);
    await waitFor(() => expect(calls.setScopeValues.at(-1)?.values).toBeNull());
    await waitFor(() => expect(groupIn(panel, "core.translation")).toBe("change"));
    expect(panel.querySelector('li[data-module="core.translation"]')?.textContent).not.toContain("only");
  });

  it("offers no scope limit on a module the member does not change", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    server.current?.setModule({ kind: "member", username: "aiko" }, "core.translation", "READ");
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage />);
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    await within(panel).findByRole("combobox", { name: "What Aiko can do in Translation" });
    expect(within(panel).queryByRole("checkbox", { name: "Only certain Languages" })).toBeNull();
  });
});

describe("a team's panel", () => {
  it("says what the team gives and narrows the team", async () => {
    server.current = createFakeRules({ enabled: ["core.translation", "core.map", "core.items"], people: new Map([["aiko", [{ way: ARTISTS_WAY, role: "EDITOR" }]]]) });
    render(<TeamAccessPanel id="team" project={project("ADMIN")} teamId="t1" teamName="Artists" role="EDITOR" />);
    const panel = await screen.findByRole("region", { name: "What can team Artists do here?" });
    expect(await within(panel).findByText("The team works here as Editor.")).toBeTruthy();
    await userEvent.click(await within(panel).findByRole("combobox", { name: "What Artists can do in Items" }));
    await userEvent.click(await screen.findByRole("option", { name: /Can't see/u }));
    await waitFor(() => expect(calls.setModuleAccess).toEqual([{ target: { kind: "team", teamId: "t1" }, module: "core.items", access: "NONE" }]));
    await waitFor(() => expect(groupIn(panel, "core.items")).toBe("none"));
    // The member's own answer from the server agrees.
    expect(server.current.answer("aiko").modules["core.items"]?.access).toBe("NONE");
  });
});

describe("the agent policy", () => {
  it("lets an owner choose that agents only suggest, and undo it", async () => {
    render(<AgentPolicySection project={project("OWNER")} />);
    await userEvent.click(await screen.findByRole("combobox", { name: "When an agent changes something here" }));
    await userEvent.click(await screen.findByRole("option", { name: /Agents only suggest/u }));
    await waitFor(() => expect(calls.setAgentPolicy).toEqual([{ loosestMode: "SUGGEST_FIRST", actions: ["READ", "ADD", "CHANGE", "COMMENT"], acceptByOther: false, newWriteTools: false }]));
    const toast = await waitFor(() => {
      const found = toastStore.getSnapshot().find((entry) => entry.message === "Agents in Sonnenbach: Agents only suggest.");
      expect(found).toBeTruthy();
      return found;
    });
    toast?.action?.run();
    await waitFor(() => expect(calls.setAgentPolicy.at(-1)).toMatchObject({ loosestMode: "ACCEPT_ALL" }));
  });

  it("keeps reading fixed, lets deleting and acceptance by someone else be ticked", async () => {
    render(<AgentPolicySection project={project("OWNER")} />);
    const read = await screen.findByRole("checkbox", { name: "Read" });
    expect(read.getAttribute("aria-checked")).toBe("true");
    expect(read.hasAttribute("disabled")).toBe(true);
    await userEvent.click(screen.getByRole("checkbox", { name: "Delete" }));
    await waitFor(() => expect(calls.setAgentPolicy.at(-1)).toMatchObject({ actions: ["READ", "ADD", "CHANGE", "DELETE", "COMMENT"] }));
    await waitFor(() => expect(screen.getByRole("checkbox", { name: "Delete" }).getAttribute("aria-checked")).toBe("true"));
    await userEvent.click(screen.getByRole("checkbox", { name: "Someone else accepts an agent's suggestions" }));
    await waitFor(() => expect(calls.setAgentPolicy.at(-1)).toMatchObject({ acceptByOther: true }));
    await userEvent.click(screen.getByRole("checkbox", { name: "Writing tools that modules add later work at once" }));
    await waitFor(() => expect(calls.setAgentPolicy.at(-1)).toMatchObject({ acceptByOther: true, newWriteTools: true }));
  });

  it("shows everyone else the policy in words, with no control", async () => {
    server.policy = { agentsAllowed: false, loosestMode: "SUGGEST_DELICATE", actions: ["READ", "ADD"], acceptByOther: true, newWriteTools: true };
    render(<AgentPolicySection project={project("ADMIN")} />);
    expect(await screen.findByText("Agents may read and add here.")).toBeTruthy();
    expect(screen.getByText(/Only new things are saved/u)).toBeTruthy();
    expect(screen.getByText("Someone other than the agent's person accepts its suggestions.")).toBeTruthy();
    expect(screen.getByText("Writing tools that modules add later work at once for every agent.")).toBeTruthy();
    expect(screen.getByText(/Agents are switched off for this project/u)).toBeTruthy();
    expect(screen.getByText("Only the project's owners change this.")).toBeTruthy();
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(screen.queryByRole("checkbox")).toBeNull();
  });
});

/**
 * A row's question with its panel, as the members place puts them together.
 *
 * @returns the question and, once asked, the panel
 */
function AskedRow(): ReactElement {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <AccessToggle question="What can Aiko do here?" open={open} controls="panel" onToggle={() => setOpen(!open)} />
      {open ? <PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage /> : null}
    </div>
  );
}

describe("by keyboard", () => {
  it("opens the answer with Enter, narrows a module with the arrow keys and closes it again", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    const user = userEvent.setup();
    render(<AskedRow />);
    await user.tab();
    const question = screen.getByRole("button", { name: "What can Aiko do here?" });
    expect(document.activeElement).toBe(question);
    expect(question.getAttribute("aria-expanded")).toBe("false");
    await user.keyboard("{Enter}");
    expect(question.getAttribute("aria-expanded")).toBe("true");
    const panel = await screen.findByRole("region", { name: "What can Aiko do here?" });
    expect(question.getAttribute("aria-controls")).toBe(panel.id);
    const translation = await within(panel).findByRole("combobox", { name: "What Aiko can do in Translation" });
    // The first picker after the question is Translation's.
    await user.tab();
    expect(document.activeElement).toBe(translation);
    await user.keyboard("{Enter}");
    await screen.findByRole("listbox");
    await user.keyboard("{ArrowDown}{ArrowDown}{Enter}");
    await waitFor(() => expect(calls.setModuleAccess).toEqual([{ target: { kind: "member", username: "aiko" }, module: "core.translation", access: "NONE" }]));
    await waitFor(() => expect(groupIn(panel, "core.translation")).toBe("none"));
    question.focus();
    await user.keyboard("{Enter}");
    expect(screen.queryByRole("region", { name: "What can Aiko do here?" })).toBeNull();
  });

  it("ticks a language with Space", async () => {
    withAiko([{ way: AIKO_WAY, role: "EDITOR" }]);
    const user = userEvent.setup();
    render(<PersonAccessPanel id="panel" project={project("ADMIN")} member={member("aiko", "Aiko", [{ way: AIKO_WAY, role: "EDITOR" }])} canManage />);
    const limit = await screen.findByRole("checkbox", { name: "Only certain Languages" });
    limit.focus();
    await user.keyboard(" ");
    const japanese = await screen.findByRole("checkbox", { name: "Japanese" });
    japanese.focus();
    await user.keyboard(" ");
    await waitFor(() => expect(calls.setScopeValues.at(-1)?.values).toEqual(["ja"]));
  });
});
