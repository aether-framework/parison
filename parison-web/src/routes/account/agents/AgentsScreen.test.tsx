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
 * Tests of the person's agents page: what each row says, the revoke question with its two unticked follow-ups and
 * the API calls they make, the settings opened and saved by keyboard, connection keys, and the undo preview with a
 * preview that went stale.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { agentKeys, type Agent, type AgentChange, type IssuedKey, type Revoked, type RevertPreview, type RevertResult, type RevertWindow } from "@/api/agents";
import { clearResources, invalidate } from "@/data/resource";
import i18n from "@/i18n/i18n";
import { revokedMessage } from "@/routes/account/agents/AgentsScreen";
import { AgentsScreen } from "@/routes/account/agents/AgentsScreen";
import { patience } from "@parison/module-sdk/testing";

const PROJECT = "0193a1b2-0000-7000-8000-00000000000a";
const DOCUMENT = "0193a1b2-0000-7000-8000-0000000000d1";

/**
 * Builds an agent of Aiko.
 *
 * @param change - what differs from a working agent with work done
 * @returns the agent
 */
function agent(change: Partial<Agent> = {}): Agent {
  return {
    id: "a-1",
    name: "Lektor-Bot",
    client: { id: "c-1", name: "Claude", redirectHost: "claude.ai" },
    ownParticipant: true,
    mode: "SUGGEST_FIRST",
    grant: { projects: [{ projectId: PROJECT, modules: { "core.translation": { types: [], actions: ["READ"], scopes: {}, suggest: false } }, newWriteTools: false }] },
    created: "2026-12-01T10:00:00Z",
    lastUsed: new Date(Date.now() - 10 * 60_000).toISOString(),
    revoked: null,
    expiresAt: "2027-03-01T10:00:00Z",
    expiryNoticed: false,
    calls: 340,
    changes: 212,
    ...change,
  };
}

const api = vi.hoisted(() => ({
  agents: [] as Agent[],
  enabled: true,
  keysAllowed: true,
  revokeAgent: vi.fn<(id: string, followUps: { undo: boolean; rejectSuggestions: boolean }) => Promise<Revoked>>(),
  changeAgent: vi.fn<(id: string, change: AgentChange) => Promise<Agent>>(),
  issueAgentKey: vi.fn<(id: string, days?: number) => Promise<IssuedKey>>(),
  previewRevert: vi.fn<(id: string, window: RevertWindow, document?: string) => Promise<RevertPreview>>(),
  runRevert: vi.fn<(id: string, window: RevertWindow, token: string, document?: string) => Promise<RevertResult>>(),
  guarded: 0,
}));

vi.mock("@/api/agents", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/agents")>()),
  getAgents: () => Promise.resolve(api.agents),
  getConnectInfo: () => Promise.resolve({ enabled: api.enabled, keysAllowed: api.keysAllowed, address: "https://parison.aiko.dev/mcp" }),
  getAgentKeys: () => Promise.resolve([]),
  getGrantScopes: () => Promise.resolve([]),
  revokeAgent: api.revokeAgent,
  changeAgent: api.changeAgent,
  issueAgentKey: api.issueAgentKey,
  previewRevert: api.previewRevert,
  runRevert: api.runRevert,
}));

vi.mock("@/api/parison", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/parison")>()),
  getProjects: () => Promise.resolve([{ id: PROJECT, name: "Sonnenbach", description: null, role: "EDITOR", organization: null,
    createdAt: "2026-11-01T10:00:00Z", updatedAt: "2026-11-01T10:00:00Z", updatedBy: null, version: 1, modules: ["core.translation"] }]),
  getModules: () => Promise.resolve([{ file: "t.jar", state: "ACTIVE", id: "core.translation", version: "1", displayName: "Translation",
    problems: [], icon: null, documents: [], warnings: [] }]),
}));

vi.mock("@/routes/account/security/ConfirmIdentity", () => ({
  useConfirmIdentity: () => ({
    guard: <T,>(action: () => Promise<T>) => {
      api.guarded += 1;
      return action();
    },
    dialog: null,
  }),
  shownFailure: (error: unknown) => error,
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ id: "u-1", username: "aiko", displayName: "Aiko", administrator: false }),
}));

beforeEach(() => {
  clearResources();
  api.agents = [agent()];
  api.enabled = true;
  api.keysAllowed = true;
  api.guarded = 0;
  for (const mock of [api.revokeAgent, api.changeAgent, api.issueAgentKey, api.previewRevert, api.runRevert]) {
    mock.mockReset();
  }
  api.revokeAgent.mockImplementation((id) => Promise.resolve({ agent: agent({ id, revoked: "2026-12-09T10:00:00Z" }), undone: 0, leftAlone: 0, rejectedSuggestions: 0, notRun: [] }));
  api.changeAgent.mockImplementation((id, change) => Promise.resolve(agent({ id, ...change } as Partial<Agent>)));
  void i18n.changeLanguage("en");
});

afterEach(cleanup);

/** Opens the page. */
function open(): void {
  render(<MemoryRouter><AgentsScreen /></MemoryRouter>);
}

describe("the page of agents", () => {
  it("says where the data goes before someone connects an agent, and leaves it out while agents are off", async () => {
    open();
    expect(await screen.findByText(/What it reads leaves this server/)).toBeTruthy();
    expect(screen.getByRole("link", { name: /How agents work with your data/ }).getAttribute("href")).toBe("/legal#agents");
    cleanup();
    clearResources();
    api.enabled = false;
    open();
    await screen.findByText(/Agents are switched off/);
    expect(screen.queryByText(/What it reads leaves this server/)).toBeNull();
  });

  it("leads with the address to connect one, then each agent: how it appears, its program and what it did", async () => {
    api.agents = [agent({ expiryNoticed: true }), agent({ id: "a-2", name: "Old helper", revoked: "2026-12-02T10:00:00Z" })];
    open();
    expect(await screen.findByText("https://parison.aiko.dev/mcp")).toBeTruthy();
    expect(screen.getByText("claude mcp add --transport http parison https://parison.aiko.dev/mcp")).toBeTruthy();
    expect(await screen.findByRole("heading", { level: 3, name: "Lektor-Bot" })).toBeTruthy();
    expect(screen.getByText("Appears as “Lektor-Bot (for Aiko)”")).toBeTruthy();
    expect(screen.getByText("Signed in with Claude, which returns to claude.ai")).toBeTruthy();
    expect(screen.getByText("Last worked 10 minutes ago · 212 changes stored · 340 calls")).toBeTruthy();
    expect(screen.getByText(/^Ends on .* unless it works before then$/)).toBeTruthy();
    expect(screen.queryByText("Old helper")).toBeNull();
    const folded = screen.getByRole("button", { name: /Revoked and expired agents/ });
    expect(folded.getAttribute("aria-expanded")).toBe("false");
    await userEvent.click(folded);
    expect(screen.getByText("Old helper")).toBeTruthy();
  });

  it("says that agents are off instead of giving an address", async () => {
    api.enabled = false;
    api.agents = [];
    open();
    expect(await screen.findByText("Agents are switched off on this server. A server administrator can switch them on.")).toBeTruthy();
    expect(screen.queryByText("https://parison.aiko.dev/mcp")).toBeNull();
    expect(await screen.findByText("No agents yet")).toBeTruthy();
  });
});

describe("revoking", () => {
  it("asks with both follow-ups unticked and the focus on Cancel, and revokes alone by default", async () => {
    const user = userEvent.setup();
    const shown = vi.spyOn(toastStore, "show");
    open();
    await user.click(await screen.findByRole("button", { name: "Revoke Lektor-Bot" }));
    const dialog = await screen.findByRole("dialog", { name: "Revoke Lektor-Bot?" });
    expect(document.activeElement?.textContent).toBe("Cancel");
    const undo = within(dialog).getByRole("checkbox", { name: "Undo everything it did, where nobody built on it since" });
    const reject = within(dialog).getByRole("checkbox", { name: "Reject its open suggestions" });
    expect(undo.getAttribute("aria-checked")).toBe("false");
    expect(reject.getAttribute("aria-checked")).toBe("false");
    await user.click(within(dialog).getByRole("button", { name: "Revoke" }));
    expect(api.revokeAgent).toHaveBeenCalledWith("a-1", { undo: false, rejectSuggestions: false });
    await vi.waitFor(() => expect(shown).toHaveBeenCalledWith({ kind: "info", message: "Lektor-Bot is revoked." }), { timeout: patience(2000) });
    shown.mockRestore();
  });

  it("sends each follow-up the person ticks by keyboard, and says what they did", async () => {
    const user = userEvent.setup();
    const shown = vi.spyOn(toastStore, "show");
    api.revokeAgent.mockResolvedValueOnce({ agent: agent({ revoked: "2026-12-09T10:00:00Z" }), undone: 200, leftAlone: 3, rejectedSuggestions: 6, notRun: [] });
    open();
    await user.click(await screen.findByRole("button", { name: "Revoke Lektor-Bot" }));
    await screen.findByRole("dialog", { name: "Revoke Lektor-Bot?" });
    await user.keyboard("{Shift>}{Tab}{/Shift}");
    await user.keyboard(" ");
    await user.keyboard("{Shift>}{Tab}{/Shift}");
    await user.keyboard(" ");
    await user.click(screen.getByRole("button", { name: "Revoke" }));
    expect(api.revokeAgent).toHaveBeenCalledWith("a-1", { undo: true, rejectSuggestions: true });
    await vi.waitFor(() => expect(shown).toHaveBeenCalledWith({ kind: "info",
      message: "Lektor-Bot is revoked. 200 of its changes went back; 3 stayed because someone built on them. 6 open suggestions rejected." }), { timeout: patience(2000) });
    shown.mockRestore();
  });

  it("names how many open suggestions the second follow-up rejects", async () => {
    const user = userEvent.setup();
    api.agents = [agent({ openSuggestions: 4 })];
    open();
    await user.click(await screen.findByRole("button", { name: "Revoke Lektor-Bot" }));
    const dialog = await screen.findByRole("dialog", { name: "Revoke Lektor-Bot?" });
    const reject = within(dialog).getByRole("checkbox", { name: "Reject its open suggestions" });
    expect(reject.getAttribute("aria-describedby")).not.toBeNull();
    expect(document.getElementById(reject.getAttribute("aria-describedby") ?? "")?.textContent).toBe("4 suggestions wait for a decision.");
    await user.click(reject);
    await user.click(within(dialog).getByRole("button", { name: "Revoke" }));
    expect(api.revokeAgent).toHaveBeenCalledWith("a-1", { undo: false, rejectSuggestions: true });
  });

  it("says there is nothing to reject when the agent has no open suggestions, and offers no tick for it", async () => {
    const user = userEvent.setup();
    api.agents = [agent({ openSuggestions: 0 })];
    open();
    await user.click(await screen.findByRole("button", { name: "Revoke Lektor-Bot" }));
    const dialog = await screen.findByRole("dialog", { name: "Revoke Lektor-Bot?" });
    expect(within(dialog).getByText("It has no open suggestions.")).toBeTruthy();
    const reject = within(dialog).getByRole("checkbox", { name: "Reject its open suggestions" }) as HTMLButtonElement;
    expect(reject.disabled).toBe(true);
    await user.click(within(dialog).getByRole("button", { name: "Revoke" }));
    expect(api.revokeAgent).toHaveBeenCalledWith("a-1", { undo: false, rejectSuggestions: false });
  });

  it("asks again with both unticked for the next agent, and changes nothing when canceled", async () => {
    const user = userEvent.setup();
    api.agents = [agent(), agent({ id: "a-2", name: "Gärtner" })];
    open();
    await user.click(await screen.findByRole("button", { name: "Revoke Lektor-Bot" }));
    await user.click(within(await screen.findByRole("dialog")).getByRole("checkbox", { name: /Undo everything/ }));
    await user.click(screen.getByRole("button", { name: "Cancel" }));
    await user.click(await screen.findByRole("button", { name: "Revoke Gärtner" }));
    expect(within(await screen.findByRole("dialog", { name: "Revoke Gärtner?" })).getByRole("checkbox", { name: /Undo everything/ }).getAttribute("aria-checked")).toBe("false");
    expect(api.revokeAgent).not.toHaveBeenCalled();
  });

  it("names a follow-up this server could not run", () => {
    const t = i18n.getFixedT("en");
    const result: Revoked = { agent: agent(), undone: 0, leftAlone: 0, rejectedSuggestions: 0, notRun: ["undo"] };
    expect(revokedMessage(result, { undo: true, rejectSuggestions: false }, t))
      .toBe("Lektor-Bot is revoked. This server cannot undo an agent's work yet; nothing went back.");
  });
});

describe("the settings of an agent", () => {
  it("open by keyboard and save only what changed, without confirming for a new name", async () => {
    const user = userEvent.setup();
    open();
    const toggle = await screen.findByRole("button", { name: "Settings of Lektor-Bot" });
    toggle.focus();
    await user.keyboard("{Enter}");
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    const name = screen.getByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Lektor");
    expect(screen.queryByText(/asks you to confirm it's you/)).toBeNull();
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    expect(api.changeAgent).toHaveBeenCalledWith("a-1", { name: "Lektor" });
  });

  it("give back a typed name when the agent stopped elsewhere, and say nothing when none was typed", async () => {
    const user = userEvent.setup();
    const shown = vi.spyOn(toastStore, "show");
    open();
    await user.click(await screen.findByRole("button", { name: "Settings of Lektor-Bot" }));
    const name = screen.getByLabelText("Name");
    await user.clear(name);
    await user.type(name, "Night reader");
    api.agents = [agent({ revoked: "2026-12-09T10:00:00Z" })];
    act(() => invalidate(agentKeys.agents));
    await waitFor(() => expect(screen.queryByLabelText("Name")).toBeNull());
    expect(shown.mock.calls.map(([toast]) => toast.message)).toEqual([expect.stringContaining("Night reader")]);
    shown.mockClear();

    api.agents = [agent()];
    act(() => invalidate(agentKeys.agents));
    await user.click(await screen.findByRole("button", { name: "Settings of Lektor-Bot" }));
    api.agents = [];
    act(() => invalidate(agentKeys.agents));
    await waitFor(() => expect(screen.queryByLabelText("Name")).toBeNull());
    expect(shown).not.toHaveBeenCalled();
    shown.mockRestore();
  });

  it("send a new mode and grant through the confirmation, and say so before", async () => {
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("button", { name: "Settings of Lektor-Bot" }));
    screen.getByRole("radio", { name: /Suggest everything/ }).focus();
    await user.keyboard("{ArrowUp}");
    expect(screen.getByRole("radio", { name: /Suggest changes to what exists/ }).getAttribute("aria-checked")).toBe("true");
    await user.click(await screen.findByRole("combobox", { name: "What it may do in Translation" }));
    await user.click(await screen.findByRole("option", { name: "Read, add and comment" }));
    expect(screen.getByText("Changing how its changes land or where it may work asks you to confirm it's you.")).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Save changes" }));
    expect(api.guarded).toBe(1);
    expect(api.changeAgent).toHaveBeenCalledWith("a-1", {
      mode: "SUGGEST_DELICATE",
      grant: { projects: [{ projectId: PROJECT, newWriteTools: false, modules: { "core.translation": { types: [], actions: ["READ", "ADD", "COMMENT"], scopes: {}, suggest: false } } }] },
    });
  });

  it("does not save a grant that reaches nothing in a ticked project", async () => {
    const user = userEvent.setup();
    open();
    await user.click(await screen.findByRole("button", { name: "Settings of Lektor-Bot" }));
    await user.click(await screen.findByRole("combobox", { name: "What it may do in Translation" }));
    await user.click(await screen.findByRole("option", { name: "Nothing" }));
    expect(screen.getByText(/It can do nothing in Sonnenbach yet/)).toBeTruthy();
    expect((screen.getByRole("button", { name: "Save changes" }) as HTMLButtonElement).disabled).toBe(true);
  });

  it("make a connection key and show its secret once", async () => {
    const user = userEvent.setup();
    api.issueAgentKey.mockResolvedValueOnce({ key: { id: "k-1", hint: "mcp_key_AbCd", created: "2026-12-09T10:00:00Z", expires: "2027-03-09T10:00:00Z" }, secret: "mcp_key_AbCdEfGh" });
    open();
    await user.click(await screen.findByRole("button", { name: "Settings of Lektor-Bot" }));
    await user.click(await screen.findByRole("button", { name: "Create key" }));
    expect(api.issueAgentKey).toHaveBeenCalledWith("a-1", 90);
    expect(await screen.findByText("mcp_key_AbCdEfGh")).toBeTruthy();
    expect(screen.getByText("Copy it now: Parison shows it only once.")).toBeTruthy();
  });
});

describe("undoing an agent's work", () => {
  /**
   * Builds a preview.
   *
   * @param token - its token
   * @param undone - how many go back in the document
   * @returns the preview
   */
  function preview(token: string, undone: number): RevertPreview {
    return {
      token,
      undone,
      left: 1,
      documents: [{ document: DOCUMENT, project: PROJECT, name: "Items", undone, left: [
        { part: "tiles/ground/0,0", path: "/cells/3,4", reason: "CHANGED_SINCE", by: { person: "u-2", name: "Jonas", at: new Date(Date.now() - 2 * 3_600_000).toISOString() } },
      ], steps: [] }],
    };
  }

  it("previews per document what goes back and what stays with who changed it, and runs it", async () => {
    const user = userEvent.setup();
    api.previewRevert.mockResolvedValue(preview("t-1", 200));
    api.runRevert.mockResolvedValueOnce({ ran: true, documents: preview("t-1", 200).documents });
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog", { name: "Undo what Lektor-Bot did" });
    expect(await within(dialog).findByText("200 changes go back. What someone changed since stays as it is.")).toBeTruthy();
    expect(api.previewRevert).toHaveBeenCalledWith("a-1", "LAST_RUN", undefined);
    expect(within(dialog).getByRole("link", { name: "Open Items" }).getAttribute("href")).toBe(`/projects/${PROJECT}/documents/${DOCUMENT}`);
    expect(within(dialog).getByText("1 stays because someone changed it since")).toBeTruthy();
    expect(within(dialog).getByText("Tile 3, 4")).toBeTruthy();
    expect(within(dialog).getByText("Jonas, 2 hours ago")).toBeTruthy();
    expect(within(dialog).getByText(/Its open suggestions stay open/)).toBeTruthy();
    await user.click(within(dialog).getByRole("button", { name: "Undo 200 changes" }));
    expect(api.runRevert).toHaveBeenCalledWith("a-1", "LAST_RUN", "t-1", undefined);
    await vi.waitFor(() => expect(screen.queryByRole("dialog")).toBeNull(), { timeout: patience(2000) });
  });

  it("shows what it would do now when something changed since the preview, and stores nothing until confirmed again", async () => {
    const user = userEvent.setup();
    api.previewRevert.mockResolvedValue(preview("t-1", 200));
    api.runRevert.mockResolvedValueOnce({ ran: false, documents: [], fresh: preview("t-2", 199) })
      .mockResolvedValueOnce({ ran: true, documents: preview("t-2", 199).documents });
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog");
    await user.click(await within(dialog).findByRole("button", { name: "Undo 200 changes" }));
    expect(await within(dialog).findByText("Something changed since the preview, so nothing was undone. This is what it would do now.")).toBeTruthy();
    await user.click(within(dialog).getByRole("button", { name: "Undo 199 changes" }));
    expect(api.runRevert).toHaveBeenLastCalledWith("a-1", "LAST_RUN", "t-2", undefined);
  });

  it("previews again for another window, and offers nothing to confirm when nothing goes back", async () => {
    const user = userEvent.setup();
    api.previewRevert.mockImplementation((_id, window) => Promise.resolve(window === "ALL" ? { token: "t-0", undone: 0, left: 0, documents: [] } : preview("t-1", 5)));
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog");
    await within(dialog).findByText("5 changes go back. What someone changed since stays as it is.");
    await user.click(within(dialog).getByRole("combobox", { name: "How far back" }));
    await user.click(await screen.findByRole("option", { name: /^Everything/ }));
    expect(await within(dialog).findByText(/Nothing to undo in this time/)).toBeTruthy();
    expect((within(dialog).getByRole("button", { name: "Undo 0 changes" }) as HTMLButtonElement).disabled).toBe(true);
  });
  it("lists what the agent did to whole documents: what goes back, what stays and why, and counts both", async () => {
    const user = userEvent.setup();
    const hour = new Date(Date.now() - 3_600_000).toISOString();
    const jonas = { person: "u-2", name: "Jonas", at: hour };
    const documents: RevertPreview["documents"] = [
      { document: "d-new", project: PROJECT, name: "Quests", undone: 0, left: [], steps: [{ kind: "CREATED", undone: true }] },
      { document: "d-gone", project: PROJECT, name: "Shops", undone: 0, left: [], steps: [{ kind: "DELETED", undone: true }] },
      { document: "d-moved", project: PROJECT, name: "Dialog 2", undone: 3, left: [], steps: [
        { kind: "RENAMED", undone: true, name: "Dialog" },
        { kind: "MOVED", undone: false, reason: "MOVED_SINCE", by: jonas },
      ] },
      { document: "d-kept", project: PROJECT, name: "Items", undone: 0, left: [], steps: [{ kind: "CREATED", undone: false, reason: "CHANGED_SINCE", by: jonas }] },
      { document: "d-old", project: PROJECT, name: "Maps", undone: 0, left: [], steps: [{ kind: "DELETED", undone: false, reason: "TRASH_EMPTIED" }] },
    ];
    api.previewRevert.mockResolvedValue({ token: "t-1", undone: 3, left: 0, documents });
    api.runRevert.mockResolvedValueOnce({ ran: true, documents });
    const shown = vi.spyOn(toastStore, "show");
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog", { name: "Undo what Lektor-Bot did" });
    // Three values, the created document, the deleted one and the rename go back: six in all.
    expect(await within(dialog).findByText("6 changes go back. What someone changed since stays as it is.")).toBeTruthy();
    const created = within(dialog).getByRole("list", { name: "What it did to Quests" });
    expect(created.textContent).toBe("It created this document. It goes to the trash, from where you can bring it back for a day.");
    expect(within(dialog).getByRole("list", { name: "What it did to Shops" }).textContent).toBe("It deleted this document. It comes back from the trash.");
    // A deleted document is in the trash until the undo runs: it is named, not linked.
    expect(within(dialog).queryByRole("link", { name: "Open Shops" })).toBeNull();
    expect(within(dialog).getByText("Shops")).toBeTruthy();
    expect(within(dialog).getByRole("link", { name: "Open Quests" })).toBeTruthy();
    const moved = within(within(dialog).getByRole("list", { name: "What it did to Dialog 2" })).getAllByRole("listitem").map((item) => item.textContent);
    expect(moved).toEqual(["It renamed this document. It gets its name “Dialog” back.", "It moved this document. It stays: Jonas moved it since, 1 hour ago."]);
    expect(within(dialog).getByRole("list", { name: "What it did to Items" }).textContent).toBe("It created this document. It stays: Jonas changed it since, 1 hour ago.");
    expect(within(dialog).getByRole("list", { name: "What it did to Maps" }).textContent)
      .toBe("It deleted this document. It stays deleted: the trash keeps a document for a day, and this one is gone for good.");
    await user.click(within(dialog).getByRole("button", { name: "Undo 6 changes" }));
    expect(api.runRevert).toHaveBeenCalledWith("a-1", "LAST_RUN", "t-1", undefined);
    await vi.waitFor(() => expect(shown).toHaveBeenCalledWith({ kind: "success", message: "6 changes went back. The undo is in the history and can be undone there." }), { timeout: patience(2000) });
    shown.mockRestore();
  });

  it("says that a reference stays because its document was deleted, and never that the agent changed it", async () => {
    const user = userEvent.setup();
    const at = new Date(Date.now() - 3_600_000).toISOString();
    const bot = { person: "u-1", name: "Olga", agent: { connectionId: "a-1", name: "Lektor-Bot", personId: "u-1", personName: "Olga", ownParticipant: true }, at };
    const left: RevertPreview["documents"][number]["left"] = [
      { path: "/inherits/archetype/document", reason: "DOCUMENT_DELETED", by: bot },
      { path: "/fields/voice", reason: "CHANGED_SINCE", by: { person: "u-2", name: "Jonas", at } },
    ];
    api.previewRevert.mockImplementation((_id, window) => Promise.resolve({ token: "t-1", undone: 0, left: window === "ALL" ? 1 : 2,
      documents: [{ document: "d-1", project: PROJECT, name: "Mira", undone: 0, steps: [], left: window === "ALL" ? left.slice(0, 1) : left }] }));
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("1 stays: undoing it needs a document that was deleted since. Once that document is back, undo again.")).toBeTruthy();
    expect(within(dialog).getByText("1 stays because someone changed it since")).toBeTruthy();
    expect(within(dialog).getByText("/inherits/archetype/document").closest("li")?.textContent).toBe("/inherits/archetype/document");
    expect(within(dialog).getByText("/fields/voice").closest("li")?.textContent).toMatch(/Jonas, /);
    await user.click(within(dialog).getByRole("combobox", { name: "How far back" }));
    await user.click(await screen.findByRole("option", { name: /^Everything/ }));
    expect(await within(dialog).findByText("Nothing goes back in this time. Below is what stays, and why.")).toBeTruthy();
    expect(within(dialog).queryByText(/because someone changed/)).toBeNull();
  });
  it("offers the undo when only a document step goes back, and says when everything stays", async () => {
    const user = userEvent.setup();
    const jonas = { person: "u-2", name: "Jonas", at: new Date(Date.now() - 3_600_000).toISOString() };
    api.previewRevert.mockImplementation((_id, window) => Promise.resolve(window === "ALL"
      ? { token: "t-0", undone: 0, left: 0, documents: [{ document: "d-1", project: PROJECT, name: "Items", undone: 0, left: [],
        steps: [{ kind: "RENAMED", undone: false, reason: "RENAMED_SINCE", by: jonas }] }] }
      : { token: "t-1", undone: 0, left: 0, documents: [{ document: "d-1", project: PROJECT, name: "Items", undone: 0, left: [],
        steps: [{ kind: "MOVED", undone: true, folder: "" }] }] }));
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("1 change goes back. What someone changed since stays as it is.")).toBeTruthy();
    expect(within(dialog).getByText("It goes back to the top of the project.", { exact: false })).toBeTruthy();
    expect((within(dialog).getByRole("button", { name: "Undo 1 change" }) as HTMLButtonElement).disabled).toBe(false);
    await user.click(within(dialog).getByRole("combobox", { name: "How far back" }));
    await user.click(await screen.findByRole("option", { name: /^Everything/ }));
    expect(await within(dialog).findByText("Nothing goes back in this time: someone changed everything it did since.")).toBeTruthy();
    expect((within(dialog).getByRole("button", { name: "Undo 0 changes" }) as HTMLButtonElement).disabled).toBe(true);
  });
  it("shows a document the server refused to undo as left as it is with the reason, and the rest runs", async () => {
    const user = userEvent.setup();
    const documents: RevertPreview["documents"] = [
      { document: "d-1", project: PROJECT, name: "Items", undone: 4, left: [], steps: [] },
      { document: "d-2", project: PROJECT, name: "Quests", undone: 0, left: [], refused: "The module refused the content: entry 3 has no key.",
        steps: [{ kind: "RENAMED", undone: false, reason: "REFUSED" }] },
    ];
    api.previewRevert.mockResolvedValue({ token: "t-1", undone: 4, left: 0, documents });
    api.runRevert.mockResolvedValueOnce({ ran: true, documents });
    const shown = vi.spyOn(toastStore, "show");
    open();
    await user.click(await screen.findByRole("button", { name: "Undo its work…" }));
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("Left as it is: Parison refused to undo anything in this document.")).toBeTruthy();
    expect(within(dialog).getByText("The module refused the content: entry 3 has no key.").getAttribute("lang")).toBe("en");
    expect(within(dialog).getByRole("list", { name: "What it did to Quests" }).textContent).toBe("It renamed this document. It stays: the undo cannot change this document.");
    await user.click(within(dialog).getByRole("button", { name: "Undo 4 changes" }));
    await vi.waitFor(() => expect(shown).toHaveBeenCalledWith({ kind: "info",
      message: "4 changes went back. The undo is in the history and can be undone there. 1 document was left as it is: Parison refused to undo anything in it." }), { timeout: patience(2000) });
    shown.mockRestore();
  });
});
