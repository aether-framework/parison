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

import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiError, VERSION_CONFLICT } from "@/api/client";
import type { Organization, OrganizationMember, Team } from "@/api/organizations";
import type { PersonToAdd, Project } from "@/api/types";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { organizationPath } from "@/lib/organizationPaths";
import { OrganizationScreen, OrganizationsEntry, OrganizationsScreen } from "@/routes/organization/OrganizationScreens";
import { SERVER_PLACES, serverPlaceOf } from "@/routes/server/places";

const api = vi.hoisted(() => ({
  administrator: false,
  getOrganizations: vi.fn<() => Promise<Organization[]>>(),
  getOrganization: vi.fn<(slug: string) => Promise<Organization>>(),
  getOrganizationMembers: vi.fn<(slug: string) => Promise<OrganizationMember[]>>(),
  getTeams: vi.fn<(slug: string) => Promise<Team[]>>(),
  getOrganizationProjects: vi.fn<(slug: string) => Promise<Project[]>>(),
  addTeamMember: vi.fn<(slug: string, team: string, username: string) => Promise<Team>>(),
  removeOrganizationMember: vi.fn<(slug: string, username: string) => Promise<void>>(),
  setTeamSuggestion: vi.fn<(slug: string, team: string, suggestion: unknown) => Promise<Team>>(),
  findOrganizationPeople: vi.fn<(slug: string, query: string) => Promise<PersonToAdd[]>>(),
  setOrganizationMember: vi.fn<(slug: string, username: string, role: string) => Promise<OrganizationMember>>(),
}));

vi.mock("@/api/organizations", async (original) => ({ ...(await original<object>()), ...api }));
vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve([{
    id: "acme.npc", state: "ACTIVE", displayName: "Characters", displayNames: {}, activities: [
      { id: "voice", displayName: { text: "Record voices", translations: {} }, areas: ["cast"], perLanguage: true },
    ],
  }]),
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getLanguages: () => Promise.resolve({ languages: { source: "en", languages: ["en", "de"], version: 1 }, documents: [], changed: 0 }),
}));
vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "erik", displayName: "Erik", administrator: api.administrator }),
}));

/**
 * Builds the organization of the tests with the asking user's role.
 *
 * @param role - the role
 * @returns the organization
 */
function studio(role: Organization["role"]): Organization {
  return { slug: "starfall", name: "Starfall Studio", role, members: 2, teams: 1, projects: 1, createdAt: "2026-11-01T00:00:00Z", version: 0 };
}

const MEMBERS: OrganizationMember[] = [
  { username: "erik", displayName: "Erik", role: "OWNER", teams: [], addedAt: "2026-11-01T00:00:00Z" },
  { username: "aiko", displayName: "Aiko", role: "MEMBER", teams: [{ id: "t1", name: "Artists" }], addedAt: "2026-11-01T00:00:00Z" },
  { username: "mia", displayName: "Mia", role: "MEMBER", teams: [], addedAt: "2026-11-01T00:00:00Z" },
];

const TEAMS: Team[] = [{
  id: "t1",
  name: "Artists",
  description: "Sprites and tiles",
  members: [{ username: "aiko", displayName: "Aiko", provider: "keycloak", group: "artists" }],
  projects: [{ id: "p1", name: "Starely", role: "EDITOR" }],
  groups: [{ provider: "keycloak", group: "artists" }],
  version: 0,
}];

/**
 * Renders a screen at a path of the organization routes.
 *
 * @param path - the path
 */
function show(path: string): void {
  const router = createMemoryRouter([
    { path: "/organizations", element: <OrganizationsEntry><OrganizationsScreen /></OrganizationsEntry> },
    { path: "/organizations/:slug", element: <OrganizationsEntry><OrganizationScreen /></OrganizationsEntry> },
    { path: "/server/organizations", element: <p>Server organizations</p> },
    { path: "/server/organizations/:slug", element: <p>Server organization</p> },
  ], { initialEntries: [path] });
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  api.getOrganizations.mockResolvedValue([]);
  api.getOrganizationMembers.mockResolvedValue(MEMBERS);
  api.getTeams.mockResolvedValue(TEAMS);
  api.getOrganizationProjects.mockResolvedValue([{ id: "p1", name: "Starely", role: "OWNER" } as unknown as Project]);
  api.addTeamMember.mockImplementation(() => Promise.resolve(TEAMS[0] as Team));
  api.removeOrganizationMember.mockResolvedValue();
});

afterEach(() => {
  api.administrator = false;
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
});

describe("where the organizations live", () => {
  it("are a Server place for administrators, named in the path", () => {
    expect(SERVER_PLACES.map((place) => place.path)).toContain("organizations");
    expect(serverPlaceOf("/server/organizations/starfall")).toBe("server.organizations");
    expect(organizationPath(true, "starfall")).toBe("/server/organizations/starfall");
    expect(organizationPath(false)).toBe("/organizations");
  });

  it("lead an administrator from the personal address to the Server place", async () => {
    api.administrator = true;
    show("/organizations/starfall");
    expect(await screen.findByText("Server organization")).toBeTruthy();
  });

  it("stay at the personal address for everyone else", async () => {
    api.getOrganization.mockResolvedValue(studio("MEMBER"));
    show("/organizations/starfall");
    expect(await screen.findByRole("heading", { name: "Starfall Studio", level: 1 })).toBeTruthy();
    expect(screen.queryByText("Server organization")).toBeNull();
  });
});

describe("the organization page", () => {
  it("shows an owner the people with their teams, each team with what it works on and where members come from", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    show("/organizations/starfall");
    expect(await screen.findByRole("heading", { name: "Starfall Studio", level: 1 })).toBeTruthy();
    expect(await screen.findByText("In Artists")).toBeTruthy();
    expect(screen.getByText("Works on Starely as Editor")).toBeTruthy();
    expect(screen.getByText("From keycloak group “artists”")).toBeTruthy();
    expect(screen.getByText("People join it from the keycloak group “artists” when they sign in")).toBeTruthy();
    expect(screen.getByRole("form", { name: "Add a person" })).toBeTruthy();
  });

  it("lets an owner find people to add by name, and shows who belongs already", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    api.findOrganizationPeople.mockResolvedValue([
      { username: "aiko", displayName: "Aiko", member: true, invited: false },
      { username: "mika", displayName: "Mika Sato", member: false, invited: false },
    ]);
    api.setOrganizationMember.mockImplementation((_slug, username) => Promise.resolve({ username, displayName: "Mika Sato", role: "MEMBER", teams: [], addedAt: "2026-11-01T00:00:00Z" }));
    show("/organizations/starfall");
    const field = await screen.findByRole("combobox", { name: "Person" });
    await userEvent.type(field, "a");
    expect((await screen.findByRole("listbox", { name: "Person" })).textContent).toBe("Type two letters of their name or login name.");
    expect(api.findOrganizationPeople).not.toHaveBeenCalled();
    await userEvent.type(field, "i");
    const member = await screen.findByRole("option", { name: /Aiko/u });
    expect(member.getAttribute("aria-disabled")).toBe("true");
    expect(member.textContent).toContain("Already in this organization");
    expect(api.findOrganizationPeople).toHaveBeenLastCalledWith("starfall", "ai", expect.anything());
    await userEvent.click(screen.getByRole("option", { name: /Mika Sato/u }));
    await userEvent.click(screen.getByRole("button", { name: "Add" }));
    await waitFor(() => expect(api.setOrganizationMember).toHaveBeenCalledWith("starfall", "mika", "MEMBER"));
  });

  it("asks for a person before adding", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    show("/organizations/starfall");
    await screen.findByRole("combobox", { name: "Person" });
    await userEvent.click(screen.getByRole("button", { name: "Add" }));
    expect(await screen.findByText("Choose the person to add.")).toBeTruthy();
    expect(api.setOrganizationMember).not.toHaveBeenCalled();
  });

  it("adds a person of the organization to a team", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    show("/organizations/starfall");
    await userEvent.click(await screen.findByRole("combobox", { name: "Add to Artists" }));
    await userEvent.click(await screen.findByRole("option", { name: /Erik/u }));
    await waitFor(() => expect(api.addTeamMember).toHaveBeenCalledWith("starfall", "t1", "erik"));
  });

  it("lets an owner suggest what a team's people do, from the languages of the team's projects", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    api.setTeamSuggestion.mockImplementation(() => Promise.resolve({ ...(TEAMS[0] as Team), suggestion: { activities: ["acme.npc:voice"], language: "de" } }));
    show("/organizations/starfall");
    await userEvent.click(await screen.findByRole("button", { name: "More for team Artists" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Suggest what its people do" }));
    const form = await screen.findByRole("form", { name: "Suggest what its people do" });
    await userEvent.click(await within(form).findByRole("checkbox", { name: "Record voices" }));
    await userEvent.click(await within(form).findByRole("combobox", { name: "In which language" }));
    await userEvent.click(await screen.findByRole("option", { name: "Deutsch (German)" }));
    await userEvent.click(within(form).getByRole("button", { name: "Save suggestion" }));
    await waitFor(() => expect(api.setTeamSuggestion).toHaveBeenCalledWith("starfall", "t1", { activities: ["acme.npc:voice"], language: "de" }, 0));
  });

  it("says when another owner changed the team's suggestion first, and reads the team again", async () => {
    api.getOrganization.mockResolvedValue(studio("OWNER"));
    api.setTeamSuggestion.mockRejectedValueOnce(new ApiError(409, "Version conflict", "changed", VERSION_CONFLICT));
    show("/organizations/starfall");
    await userEvent.click(await screen.findByRole("button", { name: "More for team Artists" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Suggest what its people do" }));
    const form = await screen.findByRole("form", { name: "Suggest what its people do" });
    await userEvent.click(await within(form).findByRole("checkbox", { name: "Record voices" }));
    const reads = api.getTeams.mock.calls.length;
    await userEvent.click(within(form).getByRole("button", { name: "Save suggestion" }));
    expect(await screen.findByText("Someone changed the team Artists in the meantime. It now shows their version; choose again and save.")).toBeTruthy();
    await waitFor(() => expect(api.getTeams.mock.calls.length).toBeGreaterThan(reads));
  });

  it("shows a member no controls but leaving", async () => {
    api.getOrganization.mockResolvedValue(studio("MEMBER"));
    show("/organizations/starfall");
    expect(await screen.findByText("Only owners of Starfall Studio add people and manage its teams.")).toBeTruthy();
    expect(screen.queryByRole("form", { name: "Add a person" })).toBeNull();
    await userEvent.click(await screen.findByRole("button", { name: "Leave" }));
    const dialog = await screen.findByRole("alertdialog");
    await userEvent.click(within(dialog).getByRole("button", { name: "Leave" }));
    await waitFor(() => expect(api.removeOrganizationMember).toHaveBeenCalledWith("starfall", "erik"));
  });
});

describe("the organizations list", () => {
  it("says how a person without an organization gets into one", async () => {
    api.getOrganizations.mockResolvedValue([]);
    show("/organizations");
    expect(await screen.findByText("You belong to no organization yet.")).toBeTruthy();
    expect(screen.getByText("An owner of an organization or an administrator of this server can add you to one.")).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Create organization" })).toBeNull();
  });
});
