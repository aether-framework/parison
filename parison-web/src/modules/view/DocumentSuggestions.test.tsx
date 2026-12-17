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
 * Tests of the suggestions in a document's header: the count, the review of a document whose editor does not show
 * them, and the way to the project's suggestions for one that does.
 *
 * @packageDocumentation
 */

import type { AgentReference, HostSuggestions } from "@parison/module-sdk";
import { act, cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { DocumentSummary } from "@/api/types";
import { invalidate } from "@/data/resource";
import { FakeSuggestionServer } from "@/editor/suggestions/fakeServer";
import "@/i18n/i18n";
import { createShellSuggestions, type SuggestionRequests } from "@/modules/bridge/suggestions";

const shell = vi.hoisted(() => ({
  suggestions: null as HostSuggestions | null,
  toast: vi.fn(),
}));

vi.mock("@/modules/runtime/runtime", () => ({
  findDocument: () => ({ describePlace: (path: readonly unknown[]) => (path.length > 1 ? "Greeting · Deutsch" : "Title") }),
  moduleRuntime: () => ({ bridge: { toast: shell.toast, confirm: async () => true, live: () => null, suggestions: () => shell.suggestions } }),
  reloadForUpdate: () => undefined,
}));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getDocuments: async (): Promise<DocumentSummary[]> => [{ id: "d1", name: "Dialogue DE", folder: null } as unknown as DocumentSummary],
}));
vi.mock("@/api/folders", async (original) => ({ ...(await original<object>()), getFolders: async () => ({ folders: [], canChange: true, limits: {} }) }));

const { DocumentSuggestions } = await import("@/modules/view/DocumentStatus");

/** The agent. */
const LEKTOR: AgentReference = { connectionId: "c-lektor", name: "Lektor-Bot", ownParticipant: true, personId: "u-jonas", personName: "Jonas" };

/** The server of the current test. */
let server: FakeSuggestionServer;

/**
 * Makes the server answer at once.
 *
 * @param requests - the server's requests
 * @returns the requests, answered at once
 */
function prompt(requests: SuggestionRequests): SuggestionRequests {
  const now = <T,>(answer: Promise<T>): Promise<T> => {
    while (server.waiting > 0) {
      server.deliver(0);
    }
    return answer;
  };
  return {
    list: (projectId, documentId) => now(requests.list(projectId, documentId)),
    accept: (projectId, id) => now(requests.accept(projectId, id)),
    reject: (projectId, id) => now(requests.reject(projectId, id)),
    acceptAll: (projectId, documentId, callId) => now(requests.acceptAll(projectId, documentId, callId)),
    clearStale: (projectId, documentId) => now(requests.clearStale(projectId, documentId)),
  };
}

/**
 * Renders the header's suggestions of the document d1.
 *
 * @param own - whether the document's editor shows them itself
 * @param mayDecide - whether the person may decide them
 */
function show(own = false, mayDecide = true): void {
  const router = createMemoryRouter(
    [
      { path: "/projects/p1/documents/d1", element: <DocumentSuggestions projectId="p1" documentId="d1" own={own} mayDecide={mayDecide} /> },
      { path: "*", element: <p>elsewhere</p> },
    ],
    { initialEntries: ["/projects/p1/documents/d1"] },
  );
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  server = new FakeSuggestionServer("p1", ["d1"]);
  server.writeValue("d1", "/entries/{e1}/texts/de", "Hallo");
  server.writeValue("d1", "/title", "Dialog");
  shell.suggestions = createShellSuggestions(prompt(server.documentRequests()));
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
});

describe("the suggestions in a document's header", () => {
  it("shows nothing while nothing waits", async () => {
    show();
    await act(async () => {
      await Promise.resolve();
    });
    expect(screen.queryByRole("button", { name: /suggestion/u })).toBeNull();
  });

  it("reviews the changes in the document type's words, accepts one by keyboard and clears what went out of date", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/entries/{e1}/texts/de", "Hallo!");
    server.proposeValue(LEKTOR, "run-2", "d1", "/title", "Gespräch");
    server.writeValue("d1", "/title", "Unterhaltung");
    show();
    const trigger = await screen.findByRole("button", { name: "2 suggestions" });
    trigger.focus();
    await userEvent.keyboard("{Enter}");
    const review = await screen.findByRole("dialog", { name: "What agents want to change here" });
    expect(within(review).getByText("Change Greeting · Deutsch")).toBeTruthy();
    const stale = within(review).getByText(/^Out of date:/u).closest("li") as HTMLElement;
    expect(within(stale).queryByRole("button", { name: /^Accept/u })).toBeNull();
    const accept = within(review).getByRole("button", { name: "Accept: Change Greeting · Deutsch → “Hallo!”" });
    accept.focus();
    await userEvent.keyboard("{Enter}");
    await waitFor(() => expect(server.value("d1", "/entries/{e1}/texts/de")).toBe("Hallo!"));
    await waitFor(() => expect(within(review).queryByText("Change Greeting · Deutsch")).toBeNull());
    await userEvent.click(within(review).getByRole("button", { name: "Clear out-of-date (1)" }));
    await waitFor(() => expect(screen.queryByRole("button", { name: /suggestion/u })).toBeNull());
    expect(server.value("d1", "/title")).toBe("Unterhaltung");
    expect(shell.toast).toHaveBeenCalledWith({ kind: "info", message: "Cleared 1 out-of-date suggestion." });
  });

  it("closes with Escape and gives the focus back to the count, deciding nothing", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Gespräch");
    show();
    await userEvent.click(await screen.findByRole("button", { name: "1 suggestion" }));
    await screen.findByRole("dialog", { name: "What agents want to change here" });
    await userEvent.keyboard("{Escape}");
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(document.activeElement?.textContent).toBe("1 suggestion");
    expect(server.listed("d1")).toHaveLength(1);
  });

  it("leads to the project's suggestions for a document whose editor shows them itself", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Gespräch");
    show(true);
    const link = await screen.findByRole("link", { name: "1 suggestion" });
    expect(link.getAttribute("href")).toBe("/projects/p1/suggestions?document=d1");
  });

  it("lets a person who may only read see the changes without choices", async () => {
    server.proposeValue(LEKTOR, "run-1", "d1", "/title", "Gespräch");
    show(false, false);
    await userEvent.click(await screen.findByRole("button", { name: "1 suggestion" }));
    const review = await screen.findByRole("dialog", { name: "What agents want to change here" });
    expect(within(review).getByText("Change Title")).toBeTruthy();
    expect(within(review).queryByRole("button", { name: /^Accept/u })).toBeNull();
  });
});
