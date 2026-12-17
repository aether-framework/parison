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
 * Tests of the page of a person without a project: the first administrator's way to the guided first project, the
 * calm page for everyone else with who can add them, "Check again", and being welcomed once.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import { createMemoryRouter, RouterProvider, useLocation } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { WelcomeScreen } from "@/onboarding/Welcome";

const api = vi.hoisted(() => ({
  calls: [] as string[],
  projects: [] as unknown[][],
  welcomed: null as string | null,
  welcomeFails: false,
  user: { username: "lina", displayName: "Lina", administrator: false },
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProjects: () => {
    api.calls.push("projects");
    return Promise.resolve(api.projects.length > 1 ? api.projects.shift() : (api.projects[0] ?? []));
  },
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getWelcome: () => (api.welcomeFails ? Promise.reject(new Error("The server is gone")) : Promise.resolve({ firstWelcomedAt: api.welcomed })),
  markWelcomed: () => {
    api.calls.push("welcomed");
    return Promise.resolve({ firstWelcomedAt: "2026-11-28T10:00:00Z" });
  },
}));
vi.mock("@/session/session", () => ({
  useSession: () => ({ state: { kind: "user", user: api.user }, logOut: () => Promise.resolve(true) }),
}));

/**
 * Shows where the page sent the person and what it handed on.
 *
 * @returns the page
 */
function Landed(): ReactElement {
  const location = useLocation();
  return <p>{`Landed on ${location.pathname} with ${JSON.stringify(location.state ?? null)}`}</p>;
}

/**
 * Renders the page at `/welcome`.
 *
 * @returns the router
 */
function show(): ReturnType<typeof createMemoryRouter> {
  const router = createMemoryRouter(
    [
      { path: "/welcome", element: <WelcomeScreen /> },
      { path: "/new-project", element: <Landed /> },
      { path: "/login", element: <Landed /> },
      { path: "/", element: <Landed /> },
    ],
    { initialEntries: ["/welcome"] },
  );
  render(<RouterProvider router={router} />);
  return router;
}

beforeEach(() => {
  api.calls = [];
  api.projects = [[]];
  api.welcomed = null;
  api.welcomeFails = false;
  api.user = { username: "lina", displayName: "Lina", administrator: false };
});

afterEach(() => {
  cleanup();
  clearResources();
});

describe("the page without a project", () => {
  it("tells a person nobody added them yet and who can, offers a project of their own quietly, and welcomes them once", async () => {
    show();
    expect(await screen.findByRole("heading", { name: "You're in, Lina" })).toBeTruthy();
    expect(screen.getByText("Nobody has added you to a project yet.")).toBeTruthy();
    expect(screen.getByText(/An administrator of this server or the owner of a project can add you/)).toBeTruthy();
    const own = screen.getByRole("link", { name: "Create a project of your own" });
    expect(own.getAttribute("href")).toBe("/new-project");
    // Nothing on the page is the one filled action: creating a project is not what the person came for.
    expect(document.querySelector('button[type="submit"]')).toBeNull();

    await waitFor(() => expect(api.calls.filter((call) => call === "welcomed")).toHaveLength(1));
  });

  it("does not welcome a person again who was welcomed before", async () => {
    api.welcomed = "2026-11-01T10:00:00Z";
    show();
    expect(await screen.findByRole("heading", { name: "You're in, Lina" })).toBeTruthy();
    expect(api.calls).not.toContain("welcomed");
  });

  it("checks again and opens the project as soon as someone added the person", async () => {
    const user = userEvent.setup();
    api.projects = [[], [{ id: "p1", name: "Sonnenbach" }]];
    show();
    await user.click(await screen.findByRole("button", { name: "Check again" }));

    expect(await screen.findByText("Landed on / with null")).toBeTruthy();
    expect(api.calls.filter((call) => call === "projects")).toHaveLength(2);
  });

  it("says so when checking again finds nothing yet", async () => {
    const user = userEvent.setup();
    show();
    await user.click(await screen.findByRole("button", { name: "Check again" }));
    expect((await screen.findByRole("status")).textContent).toBe("Checked just now, still nothing. This page keeps looking on its own.");
  });

  it("sends a person who has a project by now to it", async () => {
    api.projects = [[{ id: "p1", name: "Sonnenbach" }]];
    show();
    expect(await screen.findByText("Landed on / with null")).toBeTruthy();
  });

  it("sets the server's administrator who was never welcomed up with the guided first project", async () => {
    api.user = { username: "erik", displayName: "Erik", administrator: true };
    show();
    expect(await screen.findByText(`Landed on /new-project with ${JSON.stringify({ first: true })}`)).toBeTruthy();
    expect(api.calls).not.toContain("welcomed");
  });

  it("does not mark anyone welcomed when it cannot read whether they were, and still lets them in", async () => {
    api.user = { username: "erik", displayName: "Erik", administrator: true };
    api.welcomeFails = true;
    show();
    expect(await screen.findByRole("heading", { name: "No project yet" })).toBeTruthy();
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(api.calls).not.toContain("welcomed");
  });

  it("offers an administrator who was welcomed a project to create, as the one action", async () => {
    const user = userEvent.setup();
    api.user = { username: "erik", displayName: "Erik", administrator: true };
    api.welcomed = "2026-11-01T10:00:00Z";
    show();
    expect(await screen.findByRole("heading", { name: "No project yet" })).toBeTruthy();
    await user.click(screen.getByRole("button", { name: "Create a project" }));
    expect(await screen.findByText("Landed on /new-project with null")).toBeTruthy();
  });
});
