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
 * Tests of the People place: the questions the list answers, the sentences about each person, removing someone
 * from the server, and adding a person with the link that comes back.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes, useLocation } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { Person } from "@/api/admin";
import { ApiError } from "@/api/client";
import { CONFIRM_IDENTITY } from "@/api/security";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { dayName, found, loginNameOf, matches, needOf, PeopleScreen, removable, untilTime } from "@/routes/server/People";
import { isLocal } from "@/routes/server/ServerSettings";
import { patience } from "@parison/module-sdk/testing";

const NOW = Date.parse("2026-11-27T12:00:00Z");

/**
 * Builds a person with sensible defaults.
 *
 * @param change - what differs from the defaults
 * @returns the person
 */
function person(change: Partial<Person>): Person {
  return {
    username: "aiko",
    displayName: "Aiko",
    email: null,
    administrator: false,
    state: "ACTIVE",
    createdAt: "2026-10-01T10:00:00Z",
    lastSignInAt: "2026-11-27T09:00:00Z",
    version: 0,
    signInMethods: [{ kind: "PASSWORD", id: "PASSWORD", label: "Password" }],
    secondFactor: false,
    invitation: null,
    projects: [],
    throughGroups: [],
    ...change,
  };
}

const api = vi.hoisted(() => ({
  people: [] as Person[],
  removePerson: vi.fn<(username: string) => Promise<unknown>>(() => Promise.resolve({})),
  addPerson: vi.fn<(person: unknown) => Promise<unknown>>(() => Promise.resolve({})),
  deletePerson: vi.fn<(username: string) => Promise<void>>(() => Promise.resolve()),
}));

vi.mock("@/api/admin", () => ({
  adminKeys: { people: "/api/v1/people", settings: "/api/v1/server/settings" },
  getPeople: () => Promise.resolve(api.people),
  getServerSettings: () => Promise.resolve({ publicUrl: null, email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } }),
  removePerson: api.removePerson,
  addPerson: api.addPerson,
  createPersonLink: vi.fn(),
  deletePerson: api.deletePerson,
  updateUser: vi.fn(),
}));

const organizations = vi.hoisted(() => ({
  current: [] as { slug: string; name: string }[],
  teams: [] as { id: string; name: string; description: string | null }[],
}));

vi.mock("@/api/organizations", () => ({
  organizationKeys: {
    all: "/api/v1/organizations",
    one: (slug: string) => `/api/v1/organizations/${slug}`,
    teams: (slug: string) => `/api/v1/organizations/${slug}/teams`,
  },
  getOrganizations: () => Promise.resolve(organizations.current),
  getTeams: () => Promise.resolve(organizations.teams),
}));

const projectData = vi.hoisted(() => ({ projects: [] as unknown[], modules: [] as unknown[] }));

vi.mock("@/api/parison", () => ({
  keys: { projects: "/api/v1/projects", modules: "/api/v1/modules" },
  getProjects: () => Promise.resolve(projectData.projects),
  getModules: () => Promise.resolve(projectData.modules),
}));

vi.mock("@/api/profile", () => ({
  profileKeys: { languages: (projectId: string) => `projects/${projectId}/languages` },
  getLanguages: () => Promise.resolve({ languages: { source: "en", languages: ["en", "ja"], version: 1 }, documents: [], changed: 0 }),
}));

const security = vi.hoisted(() => ({
  removeSecondFactor: vi.fn<(username: string) => Promise<void>>(),
  confirmIdentity: vi.fn<(proof: unknown) => Promise<void>>(() => Promise.resolve()),
}));

vi.mock("@/api/security", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/api/security")>()),
  removeSecondFactor: security.removeSecondFactor,
  confirmIdentity: security.confirmIdentity,
  getSecurity: () => Promise.resolve({
    password: true, totp: { enabled: false, since: null }, recoveryCodes: { left: 0, total: 0, createdAt: null },
    passkeys: [], passkeysAvailable: true, required: false, due: null, providers: [],
  }),
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "erik", displayName: "Erik", administrator: true }),
}));

afterEach(cleanup);

describe("the questions the list answers", () => {
  it("sorts people into waiting, quiet, ending and removed", () => {
    const invited = person({ state: "INVITED", lastSignInAt: null });
    const quiet = person({ lastSignInAt: "2026-10-20T10:00:00Z" });
    const fresh = person({});
    const ending = person({ projects: [{ projectId: "p", projectName: "Starfall", role: "EDITOR", accessUntil: "2026-12-31", onlyOwner: false }] });
    const removed = person({ state: "DISABLED" });
    expect([invited, quiet, fresh, ending, removed].map((one) => matches(one, "invited", NOW))).toEqual([true, false, false, false, false]);
    expect([invited, quiet, fresh, ending, removed].map((one) => matches(one, "quiet", NOW))).toEqual([false, true, false, false, false]);
    expect([invited, quiet, fresh, ending, removed].map((one) => matches(one, "ending", NOW))).toEqual([false, false, false, true, false]);
    expect([invited, quiet, fresh, ending, removed].map((one) => matches(one, "removed", NOW))).toEqual([false, false, false, false, true]);
  });

  it("puts the people who need the administrator first", () => {
    const dead = person({ state: "INVITED", invitation: { createdBy: null, createdAt: "2026-11-01T10:00:00Z", expiresAt: "2026-11-08T10:00:00Z", expired: true } });
    const ending = person({ projects: [{ projectId: "p", projectName: "Starfall", role: "EDITOR", accessUntil: "2026-12-02", onlyOwner: false }] });
    const later = person({ projects: [{ projectId: "p", projectName: "Starfall", role: "EDITOR", accessUntil: "2027-06-30", onlyOwner: false }] });
    const waiting = person({ state: "INVITED", invitation: { createdBy: null, createdAt: "2026-11-26T10:00:00Z", expiresAt: "2026-12-03T10:00:00Z", expired: false } });
    expect([dead, ending, waiting, later, person({ state: "DISABLED" })].map((one) => needOf(one, NOW))).toEqual([0, 1, 2, 3, 4]);
  });

  it("warns about an address that only reaches this computer", () => {
    expect(isLocal("http://localhost:8192")).toBe(true);
    expect(isLocal("http://127.0.0.1")).toBe(true);
    expect(isLocal("https://parison.example.com")).toBe(false);
    expect(isLocal("not an address")).toBe(false);
  });

  it("derives the login name the server would, and writes days in the interface language", () => {
    expect(loginNameOf("Jürgen Weiß")).toBe("jurgen.weiss");
    expect(loginNameOf("  Aiko  Tanaka! ")).toBe("aiko.tanaka");
    expect(loginNameOf("山田")).toBe("");
    expect(dayName("2026-12-31", "en")).toBe("Dec 31, 2026");
    expect(dayName("2026-12-31", "de")).toBe("31.12.2026");
  });
});

describe("finding and choosing people", () => {
  it("finds a person by a part of the name, login name or address, ignoring case and accents", () => {
    const zoe = person({ username: "zoe.m", displayName: "Zoë Martin", email: "zoe@studio.example" });
    expect(found(zoe, "")).toBe(true);
    expect(found(zoe, "zoe mar")).toBe(true);
    expect(found(zoe, "ZOË")).toBe(true);
    expect(found(zoe, "martin")).toBe(true);
    expect(found(zoe, "zoe.m")).toBe(true);
    expect(found(zoe, "studio.example")).toBe(true);
    expect(found(zoe, "ben")).toBe(false);
  });

  it("lets the administrator choose everyone but themselves and the removed", () => {
    expect(removable(person({ username: "aiko" }), "erik")).toBe(true);
    expect(removable(person({ username: "ben", state: "INVITED" }), "erik")).toBe(true);
    expect(removable(person({ username: "cleo", state: "DISABLED" }), "erik")).toBe(false);
    expect(removable(person({ username: "erik" }), "erik")).toBe(false);
  });
});

/**
 * Shows where the page went.
 *
 * @returns the path and query
 */
function Where(): React.ReactElement {
  const location = useLocation();
  return <p>{`at ${location.pathname}${location.search}`}</p>;
}

describe("PeopleScreen", () => {
  it("narrows the list with the search", async () => {
    api.people = [person({ username: "aiko", displayName: "Aiko" }), person({ username: "ben", displayName: "Ben" })];
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await screen.findByText("Ben");
    await userEvent.type(screen.getByRole("searchbox", { name: "Search people" }), "ai");
    expect(screen.queryByText("Ben")).toBeNull();
    expect(screen.getByText("Aiko")).toBeTruthy();
    await userEvent.type(screen.getByRole("searchbox", { name: "Search people" }), "xyz");
    expect(screen.getByText("Nobody here matches “aixyz”.")).toBeTruthy();
  });

  it("removes several chosen people at once after one confirmation that names them", async () => {
    api.people = [
      person({ username: "aiko", displayName: "Aiko", projects: [{ projectId: "p", projectName: "Starfall", role: "OWNER", accessUntil: null, onlyOwner: true }] }),
      person({ username: "ben", displayName: "Ben", state: "INVITED", lastSignInAt: null }),
      person({ username: "erik", displayName: "Erik", administrator: true }),
    ];
    api.removePerson.mockClear();
    api.deletePerson.mockClear();
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await screen.findByText("Aiko");
    expect(screen.queryByRole("checkbox", { name: "Choose Erik" })).toBeNull();
    await userEvent.click(screen.getByRole("checkbox", { name: "Choose Aiko" }));
    await userEvent.click(screen.getByRole("checkbox", { name: "Choose Ben" }));
    expect(screen.getByText("2 people chosen")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Remove from the server…" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Remove 2 people from the server?")).toBeTruthy();
    expect(within(dialog).getByText(/Aiko leaves every project and organization/)).toBeTruthy();
    expect(within(dialog).getByText(/The invitation of Ben is canceled/)).toBeTruthy();
    expect(within(dialog).getByText(/You become the owner of Starfall/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Remove 2 people" }));
    await vi.waitFor(() => expect(api.deletePerson).toHaveBeenCalledWith("ben"), patience(1_000));
    expect(api.removePerson).toHaveBeenCalledWith("aiko");
  });

  it("opens the dialog that adds or invites someone new when a project's member list sent the administrator here", async () => {
    render(<MemoryRouter initialEntries={["/server/people?add"]}><PeopleScreen /></MemoryRouter>);
    expect(await screen.findByRole("dialog", { name: "Add a person" })).toBeTruthy();
  });

  it("names the projects a person reaches through a team or the organization, not only their own", async () => {
    api.people = [
      person({ username: "lena", displayName: "Lena", throughGroups: [
        { projectId: "p1", projectName: "Starely", role: "EDITOR", through: "TEAM", name: "Translators" },
      ] }),
      person({ username: "ben", displayName: "Ben" }),
    ];
    invalidate("/api/v1/people");
    render(<MemoryRouter initialEntries={["/server/people"]}><PeopleScreen /></MemoryRouter>);
    expect(await screen.findByText("Editor in Starely through Translators")).toBeTruthy();
    expect(screen.getAllByText("In no project")).toHaveLength(1);
  });

  it("writes the end of an open link as a time on the same day, with the day otherwise", () => {
    const now = new Date(2026, 10, 28, 14, 0).getTime();
    const sameDay = new Date(2026, 10, 28, 15, 30);
    const nextDay = new Date(2026, 10, 29, 0, 30);
    expect(untilTime(sameDay.toISOString(), "en", now)).toBe(new Intl.DateTimeFormat("en", { timeStyle: "short" }).format(sameDay));
    expect(untilTime(nextDay.toISOString(), "en", now)).toBe(new Intl.DateTimeFormat("en", { dateStyle: "medium", timeStyle: "short" }).format(nextDay));
  });

  it("shows a reset link that is waiting, and until when it works", async () => {
    const until = "2026-11-28T15:30:00Z";
    api.people = [
      person({ username: "lena", displayName: "Lena", resetLink: { createdBy: { username: "erik", displayName: "Erik" }, createdAt: "2026-11-28T14:30:00Z", expiresAt: until } }),
      person({ username: "ben", displayName: "Ben", resetLink: { createdBy: null, createdAt: "2026-11-28T14:30:00Z", expiresAt: until } }),
      person({ username: "mia", displayName: "Mia" }),
    ];
    invalidate("/api/v1/people");
    render(<MemoryRouter initialEntries={["/server/people"]}><PeopleScreen /></MemoryRouter>);
    const time = untilTime(until, "en", Date.now());
    expect(await screen.findByText(`Reset link from Erik, valid until ${time}`)).toBeTruthy();
    expect(screen.getByText(`Reset link sent, valid until ${time}`)).toBeTruthy();
    expect(screen.queryAllByText(/^Reset link/u)).toHaveLength(2);
  });

  it("starts with the search another place links to", async () => {
    api.people = [person({ username: "aiko", displayName: "Aiko" }), person({ username: "ben", displayName: "Ben" })];
    invalidate("/api/v1/people");
    render(<MemoryRouter initialEntries={["/server/people?search=aiko"]}><PeopleScreen /></MemoryRouter>);
    expect(await screen.findByRole("button", { name: "More for Aiko" })).toBeTruthy();
    expect((screen.getByRole("searchbox", { name: "Search people" }) as HTMLInputElement).value).toBe("aiko");
    expect(screen.queryByRole("button", { name: "More for Ben" })).toBeNull();
  });

  it("opens what the security log says about a person from the row's menu", async () => {
    api.people = [person({ username: "aiko", displayName: "Aiko" })];
    invalidate("/api/v1/people");
    render(
      <MemoryRouter initialEntries={["/server/people"]}>
        <Routes>
          <Route path="/server/people" element={<PeopleScreen />} />
          <Route path="/server/security-log" element={<Where />} />
        </Routes>
      </MemoryRouter>,
    );
    await userEvent.click(await screen.findByRole("button", { name: "More for Aiko" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "What happened with this account?" }));
    expect(await screen.findByText("at /server/security-log?person=aiko")).toBeTruthy();
  });

  it("adds a person to a project with a suggestion of what they will do there, in a language of the project", async () => {
    api.people = [];
    projectData.projects = [{ id: "p1", name: "Starfall", modules: ["acme.npc"], role: "OWNER" }];
    projectData.modules = [{
      id: "acme.npc", state: "ACTIVE", displayName: "Characters", displayNames: {}, activities: [
        { id: "keep-cast", displayName: { text: "Keep the cast", translations: {} }, areas: ["cast"], perLanguage: false },
        { id: "voice", displayName: { text: "Record voices", translations: {} }, areas: ["cast"], perLanguage: true },
      ],
    }];
    api.addPerson.mockClear();
    api.addPerson.mockResolvedValueOnce({
      person: person({ username: "lina", displayName: "Lina", state: "INVITED" }),
      link: { purpose: "INVITE", url: "/join/abc", absolute: false, expiresAt: "2026-12-04T12:00:00Z" },
      emailedTo: null,
      emailProblem: null,
    });
    invalidate("/api/v1/people");
    invalidate("/api/v1/projects");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Add a person" }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("Name"), "Lina");
    expect(within(dialog).queryByRole("button", { name: "Suggest what they will do" })).toBeNull();
    await userEvent.click(await within(dialog).findByRole("combobox", { name: "Project" }));
    await userEvent.click(await screen.findByRole("option", { name: "Starfall" }));
    await userEvent.click(await within(dialog).findByRole("button", { name: "Suggest what they will do" }));
    await userEvent.click(within(dialog).getByRole("checkbox", { name: "Record voices" }));
    await userEvent.click(await within(dialog).findByRole("combobox", { name: "In which language" }));
    await userEvent.click(await screen.findByRole("option", { name: "日本語 (Japanese)" }));
    await userEvent.click(within(dialog).getByRole("button", { name: "Add and create the link" }));
    expect(api.addPerson).toHaveBeenCalledWith(expect.objectContaining({
      displayName: "Lina",
      project: { projectId: "p1", role: "EDITOR", suggestion: { activities: ["acme.npc:voice"], language: "ja" } },
    }));
    projectData.projects = [];
    projectData.modules = [];
  });

  it("adds a person straight into an organization's team", async () => {
    api.people = [];
    organizations.current = [{ slug: "starfall", name: "Starfall Studio" }];
    organizations.teams = [{ id: "t1", name: "Artists", description: null }];
    api.addPerson.mockClear();
    api.addPerson.mockResolvedValueOnce({
      person: person({ username: "mia", displayName: "Mia", state: "INVITED" }),
      link: { purpose: "INVITE", url: "/join/abc", absolute: false, expiresAt: "2026-12-04T12:00:00Z" },
      emailedTo: null,
      emailProblem: null,
    });
    invalidate("/api/v1/people");
    invalidate("/api/v1/organizations");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Add a person" }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("Name"), "Mia");
    await userEvent.click(await within(dialog).findByRole("combobox", { name: "Organization" }));
    await userEvent.click(await screen.findByRole("option", { name: "Starfall Studio" }));
    await userEvent.click(await within(dialog).findByRole("combobox", { name: "Team" }));
    await userEvent.click(await screen.findByRole("option", { name: "Artists" }));
    await userEvent.click(within(dialog).getByRole("button", { name: "Add and create the link" }));
    expect(api.addPerson).toHaveBeenCalledWith(expect.objectContaining({
      displayName: "Mia",
      organization: { slug: "starfall", role: "MEMBER", teamId: "t1" },
    }));
    organizations.current = [];
    organizations.teams = [];
  });

  it("says where each person stands and removes someone after asking", async () => {
    api.people = [
      person({ username: "aiko", displayName: "Aiko", projects: [{ projectId: "p", projectName: "Starfall", role: "EDITOR", accessUntil: "2026-12-31", onlyOwner: false }] }),
      person({ username: "ben", displayName: "Ben", state: "INVITED", lastSignInAt: null, invitation: { createdBy: { username: "erik", displayName: "Erik" }, createdAt: "2026-11-25T10:00:00Z", expiresAt: "2026-12-02T10:00:00Z", expired: false } }),
      person({ username: "erik", displayName: "Erik", administrator: true }),
    ];
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    expect(await screen.findByText("Editor in Starfall until Dec 31, 2026")).toBeTruthy();
    expect(screen.getByText(/^Invited by Erik .*; the link works until Dec 2, 2026$/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "New invitation link" })).toBeNull();
    expect(screen.getAllByRole("button", { name: "Add a person" })).toHaveLength(1);

    await userEvent.click(screen.getByRole("radio", { name: /Waiting to join/ }));
    expect(screen.queryByText("Aiko")).toBeNull();
    await userEvent.click(screen.getByRole("radio", { name: /Everyone/ }));

    await userEvent.click(screen.getByRole("button", { name: "More for Aiko" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove from the server" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText(/Aiko leaves every project/)).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Remove Aiko" }));
    expect(api.removePerson).toHaveBeenCalledWith("aiko");
  });

  it("adds a person with a login name taken from the name and shows the link once", async () => {
    api.people = [];
    api.addPerson.mockResolvedValueOnce({
      person: person({ username: "mia.ko", displayName: "Mia Ko", state: "INVITED" }),
      link: { purpose: "INVITE", url: "/join/abc", absolute: false, expiresAt: "2026-12-04T12:00:00Z" },
      emailedTo: null,
      emailProblem: null,
    });
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await userEvent.click(screen.getByRole("button", { name: "Add a person" }));
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("Name"), "Mia Ko");
    expect((within(dialog).getByLabelText("Login name") as HTMLInputElement).value).toBe("mia.ko");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add and create the link" }));
    expect(api.addPerson).toHaveBeenCalledWith(expect.objectContaining({ displayName: "Mia Ko", username: "mia.ko", sendEmail: false }));
    expect(await screen.findByText("/join/abc")).toBeTruthy();
    expect(screen.getByText(/only the end of the link/)).toBeTruthy();
  });

  it("removes a person's second factor after stating the consequence and confirming the administrator", async () => {
    api.people = [
      person({ username: "aiko", displayName: "Aiko", secondFactor: true }),
      person({ username: "erik", displayName: "Erik", administrator: true, secondFactor: true }),
    ];
    security.removeSecondFactor.mockReset()
      .mockRejectedValueOnce(new ApiError(403, "Forbidden", "Confirm it is you first.", CONFIRM_IDENTITY))
      .mockResolvedValueOnce(undefined);
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await userEvent.click(await screen.findByRole("button", { name: "More for Erik" }));
    expect(screen.queryByRole("menuitem", { name: "Remove second factor…" })).toBeNull();
    await userEvent.keyboard("{Escape}");

    await userEvent.click(screen.getByRole("button", { name: "More for Aiko" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove second factor…" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText(/Their authenticator app, recovery codes and passkeys are removed\. They sign in with their password/)).toBeTruthy();
    await userEvent.click(within(question).getByRole("button", { name: "Remove second factor" }));

    const confirm = await screen.findByRole("dialog", { name: "Confirm it is you" });
    await userEvent.type(within(confirm).getByLabelText("Your password"), "a long secret pass");
    await userEvent.click(within(confirm).getByRole("button", { name: "Confirm" }));
    expect(security.confirmIdentity).toHaveBeenCalledWith({ password: "a long secret pass" });
    expect(security.removeSecondFactor).toHaveBeenCalledTimes(2);
    expect(security.removeSecondFactor).toHaveBeenLastCalledWith("aiko");
  });

  it("says that someone without a password needs a reset link after the removal", async () => {
    api.people = [person({ username: "aiko", displayName: "Aiko", secondFactor: true, signInMethods: [{ kind: "PASSKEY", id: "PASSKEY", label: "Passkey" }] })];
    invalidate("/api/v1/people");
    render(
      <MemoryRouter>
        <PeopleScreen />
      </MemoryRouter>,
    );
    await userEvent.click(await screen.findByRole("button", { name: "More for Aiko" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove second factor…" }));
    const question = await screen.findByRole("alertdialog");
    expect(within(question).getByText(/Without a password they need a reset link to sign in/)).toBeTruthy();
    security.removeSecondFactor.mockReset().mockResolvedValueOnce(undefined);
    await userEvent.click(within(question).getByRole("button", { name: "Remove and create reset link" }));
    expect(security.removeSecondFactor).toHaveBeenCalledWith("aiko");
    expect(await screen.findByRole("dialog", { name: "Reset link for Aiko" })).toBeTruthy();
  });
});
