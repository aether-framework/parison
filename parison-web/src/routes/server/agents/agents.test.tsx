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
 * Tests of what administrators see and set for agents: the overview with revoke and paging, and the agents part of
 * the Server settings with its switches, the plain sentences on the public address hosted clients need, the allowlist
 * and the limits.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { agentKeys, type AgentOverview, type AgentOverviewPage, type AgentServerSettings, type AgentServerSettingsChange, type AgentSwitches } from "@/api/agents";
import { clearResources, invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { AgentOverviewScreen } from "@/routes/server/agents/AgentOverview";
import { AgentSettingsSection, limitValue } from "@/routes/server/agents/AgentSettings";
import { patience } from "@parison/module-sdk/testing";

/**
 * Builds an agent of the overview.
 *
 * @param change - what differs
 * @returns the agent
 */
function row(change: Partial<AgentOverview> = {}): AgentOverview {
  return {
    id: "a-1",
    name: "Lektor-Bot",
    person: { username: "jonas", displayName: "Jonas" },
    client: { id: "c-1", name: "Claude", redirectHost: "claude.ai" },
    created: "2026-12-01T10:00:00Z",
    lastUsed: null,
    revoked: null,
    calls: 0,
    changes: 0,
    ...change,
  };
}

const api = vi.hoisted(() => ({
  pages: new Map<string | undefined, AgentOverviewPage>(),
  switches: { agentsEnabled: true, keysAllowed: true } as AgentSwitches,
  settings: null as unknown as AgentServerSettings,
  revoke: vi.fn<(id: string) => Promise<AgentOverview>>(),
  setSwitches: vi.fn<(change: Partial<AgentSwitches>) => Promise<AgentSwitches>>(),
  change: vi.fn<(change: AgentServerSettingsChange) => Promise<AgentServerSettings>>(),
}));

vi.mock("@/api/agents", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/agents")>()),
  getAgentOverview: (cursor?: string) => Promise.resolve(api.pages.get(cursor) ?? { agents: [] }),
  revokeAgentAsAdministrator: api.revoke,
  getAgentSwitches: () => Promise.resolve(api.switches),
  setAgentSwitches: api.setSwitches,
  getAgentServerSettings: () => Promise.resolve(api.settings),
  changeAgentServerSettings: api.change,
}));

vi.mock("@/routes/account/security/ConfirmIdentity", () => ({
  useConfirmIdentity: () => ({ guard: <T,>(action: () => Promise<T>) => action(), dialog: null }),
  shownFailure: (error: unknown) => error,
}));

beforeEach(() => {
  window.sessionStorage.clear();
  clearResources();
  api.pages = new Map();
  api.switches = { agentsEnabled: true, keysAllowed: true };
  api.settings = {
    selfRegistration: true,
    redirectAllowlist: ["https://claude.ai/api/mcp/auth_callback", "http://localhost/*"],
    callsPerMinute: 120,
    writesPerHour: 2000,
    resultCharacters: 100000,
    keyLifetimeDays: 90,
    unusedExpiryDays: 90,
    registrationsPerHour: 30,
    address: "http://localhost:8080/mcp",
    publicUrl: null,
  };
  for (const mock of [api.revoke, api.setSwitches, api.change]) {
    mock.mockReset();
  }
  api.revoke.mockImplementation((id) => Promise.resolve(row({ id, revoked: "2026-12-09T10:00:00Z" })));
  api.setSwitches.mockImplementation((change) => Promise.resolve({ ...api.switches, ...change }));
  api.change.mockImplementation(() => Promise.resolve(api.settings));
});

afterEach(cleanup);

describe("the overview of agents", () => {
  it("names each agent's person, program and work, loads more on request, and revokes after asking", async () => {
    const user = userEvent.setup();
    api.pages.set(undefined, { agents: [row({ calls: 340, changes: 212, lastUsed: new Date(Date.now() - 60_000).toISOString() }),
      row({ id: "a-2", name: "Gärtner", person: null, revoked: "2026-12-02T10:00:00Z" })], next: "n-1" });
    api.pages.set("n-1", { agents: [row({ id: "a-3", name: "Late one", client: { id: "c-9", name: "script", redirectHost: "" } })] });
    render(<MemoryRouter><AgentOverviewScreen /></MemoryRouter>);
    expect(await screen.findByText("Lektor-Bot")).toBeTruthy();
    expect(screen.getAllByText("for Jonas")).toHaveLength(1);
    expect(screen.getByText("for a deleted account")).toBeTruthy();
    expect(screen.getByText("Last worked 1 minute ago · 212 changes stored · 340 calls")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Revoke Gärtner" })).toBeNull();
    await user.click(screen.getByRole("button", { name: "Show more" }));
    expect(await screen.findByText("Signed in with script")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Show more" })).toBeNull();

    await user.click(screen.getByRole("button", { name: "Revoke Lektor-Bot" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText("Its next call fails and its keys stop working. Undoing its work is up to Jonas.")).toBeTruthy();
    await user.click(within(question).getByRole("button", { name: "Revoke" }));
    expect(api.revoke).toHaveBeenCalledWith("a-1");
    await vi.waitFor(() => expect(screen.queryByRole("button", { name: "Revoke Lektor-Bot" })).toBeNull(), { timeout: patience(2000) });
  });
});

describe("the agents part of the Server settings", () => {
  /** Opens the section. */
  function open(): void {
    render(<MemoryRouter><AgentSettingsSection /></MemoryRouter>);
  }

  it("states that no public address is set, and how to serve hosted clients, without judging the address in use", async () => {
    open();
    expect(await screen.findByText("No public address is set.")).toBeTruthy();
    expect(screen.getByText(/Hosted clients such as claude.ai and ChatGPT reach Parison only at a public HTTPS address/)).toBeTruthy();
    expect(screen.getByText(/put Parison behind a reverse proxy/)).toBeTruthy();
    expect(screen.queryByText(/cannot reach/)).toBeNull();
  });

  it("states the public HTTPS address set, even while the server itself runs at localhost behind a proxy", async () => {
    api.settings = { ...api.settings, address: "http://localhost:8080/mcp", publicUrl: "https://parison.aiko.dev" };
    open();
    expect(await screen.findByText("The public address set here is https://parison.aiko.dev.")).toBeTruthy();
    expect(screen.queryByText(/reverse proxy/)).toBeNull();
    expect(screen.queryByText(/localhost:8080/)).toBeNull();
  });

  it("states that a public address without HTTPS is not HTTPS", async () => {
    api.settings = { ...api.settings, publicUrl: "http://parison.aiko.dev" };
    open();
    expect(await screen.findByText("The public address set here is http://parison.aiko.dev, which is not HTTPS.")).toBeTruthy();
    expect(screen.getByText(/put Parison behind a reverse proxy/)).toBeTruthy();
  });

  it("asks before switching agents off, and switches keys at once", async () => {
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("checkbox", { name: "Connection keys work" }));
    expect(api.setSwitches).toHaveBeenLastCalledWith({ keysAllowed: false });
    await user.click(screen.getByRole("checkbox", { name: "People may connect agents" }));
    expect(api.setSwitches).toHaveBeenCalledTimes(1);
    await user.click(within(await screen.findByRole("alertdialog", { name: "Switch agents off for the server?" })).getByRole("button", { name: "Switch off" }));
    expect(api.setSwitches).toHaveBeenLastCalledWith({ agentsEnabled: false });
  });

  it("adds and removes allowed addresses by keyboard and saves only what changed, an address still typed included", async () => {
    const user = userEvent.setup();
    open();
    const field = await screen.findByLabelText("New address");
    await user.type(field, "https://studio.example.com/callback{Enter}");
    expect(screen.getByText("https://studio.example.com/callback")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Remove http://localhost/*" }));
    await user.type(field, "https://other.example.com/cb");
    const calls = screen.getByLabelText("Calls per minute");
    await user.clear(calls);
    await user.type(calls, "30");
    await user.click(screen.getByRole("button", { name: "Save agent settings" }));
    expect(api.change).toHaveBeenCalledWith({
      redirectAllowlist: ["https://claude.ai/api/mcp/auth_callback", "https://studio.example.com/callback", "https://other.example.com/cb"],
      callsPerMinute: 30,
    });
  });

  it("keeps what is typed when another administrator saves and over a sign-in, and sends only that", async () => {
    const user = userEvent.setup();
    open();
    await user.type(await screen.findByLabelText("New address"), "https://studio.example.com/cb");
    const calls = (): HTMLInputElement => screen.getByLabelText("Calls per minute");
    await user.clear(calls());
    await user.type(calls(), "30");
    api.settings = { ...api.settings, writesPerHour: 500, redirectAllowlist: [...api.settings.redirectAllowlist, "https://theirs.example.com/cb"] };
    act(() => invalidate(agentKeys.settings));
    await screen.findByText("https://theirs.example.com/cb", {}, { timeout: patience(3000) });
    expect(calls().value).toBe("30");
    expect(screen.getByLabelText<HTMLInputElement>("New address").value).toBe("https://studio.example.com/cb");
    cleanup();
    clearResources();
    open();
    await screen.findByText("https://theirs.example.com/cb", {}, { timeout: patience(3000) });
    expect(calls().value).toBe("30");
    await user.click(screen.getByRole("button", { name: "Save agent settings" }));
    expect(api.change).toHaveBeenCalledWith({
      redirectAllowlist: ["https://claude.ai/api/mcp/auth_callback", "http://localhost/*", "https://theirs.example.com/cb", "https://studio.example.com/cb"],
      callsPerMinute: 30,
    });
  });

  it("does not save a limit out of range and names it", async () => {
    const user = userEvent.setup();
    open();
    const unused = await screen.findByLabelText("Days unused before it ends");
    await user.clear(unused);
    await user.type(unused, "10");
    expect(screen.getByText("Enter 15 to 3,650.")).toBeTruthy();
    expect((screen.getByRole("button", { name: "Save agent settings" }) as HTMLButtonElement).disabled).toBe(true);
    expect(api.change).not.toHaveBeenCalled();
  });

  it("reads limits as whole numbers in range only", () => {
    expect(limitValue(" 30 ", 1, 100)).toBe(30);
    expect(limitValue("0", 1, 100)).toBeNull();
    expect(limitValue("101", 1, 100)).toBeNull();
    expect(limitValue("1.5", 1, 100)).toBeNull();
    expect(limitValue("", 1, 100)).toBeNull();
  });
});
