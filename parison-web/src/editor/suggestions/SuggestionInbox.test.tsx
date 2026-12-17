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
 * Tests of the project's suggestions place: what each agent wants to change in plain words, deciding a change, a run
 * and the out-of-date ones, the keyboard path through the choices, live changes, and reading without deciding.
 *
 * @packageDocumentation
 */

import type { AgentReference } from "@parison/module-sdk";
import { createFakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { DocumentSummary, Project, Role } from "@/api/types";
import { invalidate } from "@/data/resource";
import { FakeSuggestionServer } from "@/editor/suggestions/fakeServer";
import { createSuggestionInbox, INBOX_REFRESH_DELAY_MS, type InboxRequests, type SuggestionInbox } from "@/editor/suggestions/inbox";
import "@/i18n/i18n";

const shell = vi.hoisted(() => ({
  inbox: null as SuggestionInbox | null,
  toast: vi.fn(),
  confirm: vi.fn(async () => true),
}));

vi.mock("@/modules/runtime/runtime", () => ({
  suggestionInbox: () => shell.inbox,
  findDocument: () => null,
  moduleRuntime: () => ({ bridge: { toast: shell.toast, confirm: shell.confirm, live: () => null } }),
}));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getDocuments: async (): Promise<DocumentSummary[]> => [
    { id: "d1", name: "Dialogue DE", folder: null } as unknown as DocumentSummary,
    { id: "d2", name: "Harbor", folder: null } as unknown as DocumentSummary,
  ],
}));
vi.mock("@/api/folders", async (original) => ({ ...(await original<object>()), getFolders: async () => ({ folders: [], canChange: true, limits: {} }) }));

const { SuggestionInboxScreen } = await import("@/editor/suggestions/SuggestionInbox");

/** The agents. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u-jonas", personName: "Jonas" };
const CLAUDE: AgentReference = { connectionId: "c-claude", name: "Claude", ownParticipant: false, personId: "u-aiko", personName: "Aiko" };

/** The server of the current test. */
let server: FakeSuggestionServer;

/** The clock of the inbox's delayed reads. */
let host: ReturnType<typeof createFakeHost>;

/**
 * Makes the server answer at once, as a fast server does.
 *
 * @param requests - the server's requests
 * @returns the requests, answered at once
 */
function prompt(requests: InboxRequests): InboxRequests {
  const now = <T,>(answer: Promise<T>): Promise<T> => {
    while (server.waiting > 0) {
      server.deliver(0);
    }
    return answer;
  };
  return {
    list: (projectId) => now(requests.list(projectId)),
    accept: (projectId, id) => now(requests.accept(projectId, id)),
    reject: (projectId, id) => now(requests.reject(projectId, id)),
    acceptCall: (projectId, callId) => now(requests.acceptCall(projectId, callId)),
    rejectCall: (projectId, callId) => now(requests.rejectCall(projectId, callId)),
    clearStale: (projectId) => now(requests.clearStale(projectId)),
  };
}

/**
 * Renders the place inside a router that passes the project down, as the editor does.
 *
 * @param role - the person's role
 * @param path - the address, with its query
 */
function show(role: Role = "EDITOR", path = "/projects/p1/suggestions"): void {
  const project = { id: "p1", name: "Starely", role, modules: [] } as unknown as Project;
  const router = createMemoryRouter(
    [{ element: <Outlet context={project} />, children: [{ path: "/projects/p1/suggestions", element: <SuggestionInboxScreen /> }, { path: "*", element: <p>elsewhere</p> }] }],
    { initialEntries: [path] },
  );
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  host = createFakeHost();
  server = new FakeSuggestionServer("p1", ["d1", "d2"]);
  server.writeValue("d1", "/entries/{e1}/texts/de", "Hallo Welt");
  server.writeValue("d1", "/entries/{e2}/texts/de", "Tschüss");
  shell.inbox = createSuggestionInbox({ requests: prompt(server.inboxRequests()), clock: host.clock });
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
});

describe("the suggestions place", () => {
  it("says what each agent wants to change, run by run, with the text now and suggested", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo, Welt");
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e2}/texts/de", "Tschüs");
    server.proposeCells(CLAUDE, "paint", "d2", "Decoration", { x: 0, y: 0 }, [{ x: 1, y: 1, value: 7 }, { x: 2, y: 1, value: 7 }]);
    show();

    const lektor = await screen.findByRole("region", { name: "Lektor-Bot (for Jonas)" });
    expect(within(lektor).getByText("2 waiting")).toBeTruthy();
    expect(within(lektor).getByText("2 changes · in Dialogue DE")).toBeTruthy();
    expect(within(lektor).getAllByText("Change entries › texts › de")).toHaveLength(2);
    // Two places that read alike still sound different: the buttons carry the suggested text.
    expect(within(lektor).getByRole("button", { name: "Accept: Change entries › texts › de → “Hallo, Welt”" })).toBeTruthy();
    expect(within(lektor).getByRole("button", { name: "Accept: Change entries › texts › de → “Tschüs”" })).toBeTruthy();
    expect(within(lektor).getByRole("button", { name: "Accept all 2" })).toBeTruthy();
    const claude = screen.getByRole("region", { name: "Aiko (via Claude)" });
    expect(within(claude).getByText("Paint 2 tiles on Decoration")).toBeTruthy();
    expect(within(claude).getByText("Row 1, columns 1 to 2")).toBeTruthy();
    expect(within(claude).getByRole("link", { name: "Harbor" }).getAttribute("href")).toBe("/projects/p1/documents/d2");
  });

  it("accepts one change, applies exactly it, and moves the focus to the next change, all by keyboard", async () => {
    const first = server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo, Welt");
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e2}/texts/de", "Tschüs");
    show();
    const accept = await screen.findAllByRole("button", { name: /^Accept: / });
    accept[0]?.focus();
    await userEvent.keyboard("{Enter}");
    await waitFor(() => expect(screen.getAllByRole("button", { name: /^Accept: / })).toHaveLength(1));
    expect(server.value("d1", "/entries/{e1}/texts/de")).toBe("Hallo, Welt");
    expect(server.find(first.id)?.status).toBe("ACCEPTED");
    expect(shell.toast).toHaveBeenCalledWith({ kind: "info", message: "Accepted: Change entries › texts › de → “Hallo, Welt”" });
    await waitFor(() => expect(document.activeElement?.getAttribute("aria-label")).toBe("Accept: Change entries › texts › de → “Tschüs”"));
    // Tab reaches Reject of the same change next.
    await userEvent.tab();
    expect(document.activeElement?.getAttribute("aria-label")).toBe("Reject: Change entries › texts › de → “Tschüs”");
  });

  it("never offers to accept a change that went out of date, and says why; clearing them changes no document", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo, Welt");
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e2}/texts/de", "Tschüs");
    server.writeValue("d1", "/entries/{e1}/texts/de", "Servus Welt");
    show();
    const stale = (await screen.findByText(/^Out of date:/u)).closest("li") as HTMLElement;
    expect(within(stale).queryByRole("button", { name: /^Accept/u })).toBeNull();
    expect(within(stale).getByRole("button", { name: "Clear: Change entries › texts › de → “Hallo, Welt”" })).toBeTruthy();
    expect(screen.getByText("1 out of date")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Clear out-of-date (1)" }));
    await waitFor(() => expect(screen.queryByText(/^Out of date:/u)).toBeNull());
    expect(server.value("d1", "/entries/{e1}/texts/de")).toBe("Servus Welt");
    expect(shell.toast).toHaveBeenCalledWith({ kind: "info", message: "Cleared 1 out-of-date suggestion." });
  });

  it("accepts a whole run, each on its own, and says how many went through and how many had gone out of date", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo, Welt");
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e2}/texts/de", "Tschüs");
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Dialog");
    show();
    await screen.findByRole("button", { name: "Accept all 3" });
    // Someone changes one place before the person decides; the inbox has not heard of it yet.
    server.writeValue("d1", "/title", "Gespräch");
    await userEvent.click(screen.getByRole("button", { name: "Accept all 3" }));
    await waitFor(() => expect(shell.toast).toHaveBeenCalledWith({ kind: "error", message: "Accepted 2 changes. 1 had gone out of date and was left as it is." }));
    expect(server.value("d1", "/title")).toBe("Gespräch");
    expect(server.value("d1", "/entries/{e2}/texts/de")).toBe("Tschüs");
  });

  it("asks before rejecting a whole run, and rejects nothing when the person cancels", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo, Welt");
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e2}/texts/de", "Tschüs");
    show();
    shell.confirm.mockResolvedValueOnce(false);
    await userEvent.click(await screen.findByRole("button", { name: "Reject all" }));
    expect(shell.confirm).toHaveBeenCalledWith(expect.objectContaining({ title: "Reject 2 suggestions by Lektor-Bot (for Jonas)?", destructive: true }));
    expect(server.listed(null)).toHaveLength(2);
    await userEvent.click(screen.getByRole("button", { name: "Reject all" }));
    await waitFor(() => expect(screen.getByText("Nothing is waiting")).toBeTruthy());
    expect(server.value("d1", "/entries/{e1}/texts/de")).toBe("Hallo Welt");
  });

  it("follows the server live: a new suggestion appears after the message, without a reload", async () => {
    show();
    await screen.findByText("Nothing is waiting");
    server.proposeValue(CLAUDE, "run-9", "d1", "/title", "Quest log");
    await act(async () => {
      shell.inbox?.refresh("p1");
      await host.clock.advance(INBOX_REFRESH_DELAY_MS);
    });
    expect(await screen.findByText("Add title")).toBeTruthy();
  });

  it("shows one document's suggestions with a way to all of them", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Dialog");
    server.proposeValue(CLAUDE, "run-2", "d2", "/title", "Hafen");
    show("EDITOR", "/projects/p1/suggestions?document=d2");
    expect(await screen.findByText("Showing the suggestions for Harbor.")).toBeTruthy();
    expect(screen.queryByRole("region", { name: "Lektor-Bot (for Jonas)" })).toBeNull();
    expect(screen.getByRole("region", { name: "Aiko (via Claude)" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Show all documents" }).getAttribute("href")).toBe("/projects/p1/suggestions");
  });

  it("lets a viewer read the suggestions without deciding them", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Dialog");
    show("VIEWER");
    expect(await screen.findByText("You can read these suggestions. Members who may edit the documents decide them.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: /^Accept/u })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Reject/u })).toBeNull();
  });

  it("says a refused accept beside the change and keeps it open", async () => {
    const refused = server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Dialog");
    const requests = prompt(server.inboxRequests());
    shell.inbox = createSuggestionInbox({
      requests: { ...requests, accept: async () => ({ status: "refused", reason: "Someone other than Jonas has to accept it." }) },
      clock: host.clock,
    });
    show();
    await userEvent.click(await screen.findByRole("button", { name: "Accept: Add title → “Dialog”" }));
    const row = (await screen.findByText("Not applied: Someone other than Jonas has to accept it.", { selector: "li p" })).closest("li") as HTMLElement;
    expect(within(row).getByRole("button", { name: "Accept: Add title → “Dialog”" })).toBeTruthy();
    expect(server.find(refused.id)?.status).toBe("OPEN");
  });
});
