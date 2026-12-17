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
 * Tests of the project places: members are only changed after a confirmation and can be restored, the owner's row
 * offers no change, modules lead with human names, and export describes its formats.
 *
 * @packageDocumentation
 */

import { toastStore } from "@parison/ui/shell";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Blocks } from "lucide-react";
import type { ReactElement } from "react";
import { createMemoryRouter, MemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { refusedFormats, skippedContributions, type ExportedArchive, type FormatRefusal, type RefusedFormat, type SkippedContribution } from "@/api/parison";
import type { ProjectTeams } from "@/api/organizations";
import type { RuleTarget, ScopeChoice } from "@/api/permissions";
import type { ModuleAccess } from "@parison/module-sdk";
import { createFakeRules } from "@/routes/project/places/permissions/fakeRules.test-support";
import type { FolderTree } from "@/api/folders";
import type { DocumentSummary, ExportProfile, ModuleInfo, ModulePlan, ModulesEnabled, Project, ProjectMember, PersonToAdd, Role } from "@/api/types";
import { clearResources, invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { ExportScreen } from "@/routes/project/places/Export";
import { accessLines, consequenceOf, MembersScreen } from "@/routes/project/places/Members";
import { laterDay, startDay } from "@/routes/project/places/AccessEnd";
import { AccessEndingNotices } from "@/routes/server/AccessEndingNotices";
import { dayName } from "@/routes/server/People";
import { ModulesScreen } from "@/routes/project/places/Modules";
import { PlacePage } from "@/routes/project/places/parts";
import { forgetAllTurnedOn, keepTurnedOn } from "@/lib/turnedOn";

const api = vi.hoisted(() => ({
  getMembers: vi.fn<() => Promise<ProjectMember[]>>(),
  setMember: vi.fn<(id: string, username: string, role: Role, suggestion?: { activities: readonly string[]; language: string | null }) => Promise<ProjectMember>>(),
  removeMember: vi.fn<(id: string, username: string) => Promise<void>>(),
  findPeople: vi.fn<(id: string, query: string) => Promise<PersonToAdd[]>>(),
  getModules: vi.fn<() => Promise<ModuleInfo[]>>(),
  getDocuments: vi.fn<() => Promise<DocumentSummary[]>>(),
  enableModule: vi.fn<(id: string, module: string) => Promise<void>>(),
  getEnablePlan: vi.fn<(id: string, module: string, folder: string | null) => Promise<ModulePlan>>(),
  enableModuleWithPlan: vi.fn<(id: string, module: string, folder: string | null) => Promise<ModulesEnabled>>(),
  disableModule: vi.fn<(id: string, module: string) => Promise<void>>(),
  exportProject: vi.fn<(id: string, profile: Record<string, readonly string[]>) => Promise<ExportedArchive>>(),
  getExportProfile: vi.fn<(id: string) => Promise<ExportProfile>>(),
  getExportRefusals: vi.fn<(id: string) => Promise<FormatRefusal[]>>(),
  saveExportFormats: vi.fn<(id: string, type: string, formats: readonly string[]) => Promise<ExportProfile>>(),
}));

vi.mock("@/api/parison", async (original) => ({ ...(await original<object>()), ...api }));

/** The folders of the project, for the folder a module's created documents go into. */
const folderApi = vi.hoisted(() => ({
  getFolders: vi.fn<(projectId: string) => Promise<FolderTree>>(),
}));
vi.mock("@/api/folders", async (original) => ({ ...(await original<object>()), ...folderApi }));

/** What the teams endpoint answers: a personal project unless a test says otherwise. */
const teams = vi.hoisted<{ current: ProjectTeams }>(() => ({ current: { organization: null, teams: [], available: [] } }));

/** The organizations the signed-in person sees. */
const organizations = vi.hoisted<{ current: { slug: string; name: string }[] }>(() => ({ current: [] }));

/** The last-day changes the members place sends. */
const accessApi = vi.hoisted(() => ({
  setAccessUntil: vi.fn<(projectId: string, username: string, until: string | null) => Promise<{ accessUntil: string | null }>>(
    () => Promise.resolve({ accessUntil: null }),
  ),
  getAccessEnding: vi.fn<() => Promise<unknown[]>>(() => Promise.resolve([])),
}));
vi.mock("@/api/admin", async (original) => ({ ...(await original<object>()), ...accessApi }));

/** The team changes the members place sends. */
const teamApi = vi.hoisted(() => ({
  setProjectTeam: vi.fn<(projectId: string, teamId: string, role: Role) => Promise<unknown>>(),
  removeProjectTeam: vi.fn<(projectId: string, teamId: string) => Promise<void>>(),
}));
vi.mock("@/api/profile", async (original) => ({
  ...(await original<object>()),
  getLanguages: () => Promise.resolve({ languages: { source: "en", languages: ["en", "ja"], version: 1 }, documents: [], changed: 0 }),
}));
vi.mock("@/api/organizations", async (original) => ({
  ...(await original<object>()),
  getProjectTeams: () => Promise.resolve(teams.current),
  getOrganizations: () => Promise.resolve(organizations.current),
  ...teamApi,
}));
/** What the members place asks about people's access and the agent policy. */
const permissionApi = vi.hoisted(() => ({
  getPersonAccess: vi.fn<(projectId: string, username: string) => Promise<unknown>>(() => Promise.resolve({ role: "EDITOR", modules: {} })),
  getRules: vi.fn<() => Promise<unknown>>(() => Promise.resolve({ modules: [], scopes: [] })),
  getScopeChoices: vi.fn<() => Promise<unknown[]>>(() => Promise.resolve([])),
  getAgentPolicy: vi.fn<() => Promise<unknown>>(() =>
    Promise.resolve({ agentsAllowed: true, loosestMode: "SUGGEST_FIRST", actions: ["READ", "ADD"], acceptByOther: false, newWriteTools: false })),
  setModuleAccess: vi.fn<(projectId: string, target: RuleTarget, module: string, access: ModuleAccess) => Promise<void>>(() => Promise.resolve()),
  setScopeValues: vi.fn<(projectId: string, target: RuleTarget, module: string, scope: string, values: readonly string[] | null) => Promise<void>>(
    () => Promise.resolve(),
  ),
}));
vi.mock("@/api/permissions", async (original) => ({ ...(await original<object>()), ...permissionApi }));
vi.mock("@/api/agents", async (original) => ({ ...(await original<object>()), getProjectAgents: () => Promise.resolve([]) }));
const signedIn = vi.hoisted(() => ({ administrator: false }));
vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "erik", displayName: "Erik", administrator: signedIn.administrator }),
}));

/**
 * Builds a downloaded archive.
 *
 * @param skipped - the contributions its files are missing
 * @param refused - the formats that refused documents
 * @returns the archive
 */
function archive(skipped: readonly SkippedContribution[] = [], refused: readonly RefusedFormat[] = []): ExportedArchive {
  return { blob: new Blob(["zip"]), fileName: "starely.zip", headers: new Headers(), skipped, refused, refusedOmitted: 0 };
}

/**
 * Builds a person who is a member of the project themselves and reaches it no other way.
 *
 * @param username - the login name
 * @param displayName - the display name
 * @param role - the role of the membership
 * @param extra - further fields, such as a suggestion
 * @returns the member
 */
function direct(username: string, displayName: string, role: Role, extra: Partial<ProjectMember> = {}): ProjectMember {
  return { username, displayName, role, directRole: role, access: [{ source: "DIRECT", role, team: null, organization: null }], ...extra };
}

const MEMBERS: ProjectMember[] = [
  direct("erik", "Erik", "OWNER"),
  direct("aiko", "Aiko Tanaka", "EDITOR"),
  direct("jonas", "Jonas Weber", "ADMIN"),
];

/**
 * Builds a project the signed-in user has a role in.
 *
 * @param role - the user's role
 * @param modules - the ids of the modules the project has turned on
 * @returns the project
 */
function project(role: Role, modules: readonly string[] = ["core.text"]): Project {
  const organization = teams.current.organization;
  return { id: "p1", name: "Starely", role, modules, organization } as unknown as Project;
}

/** The organization of the projects of the team tests. */
const STUDIO = { slug: "starfall", name: "Starfall Studio" };

/** The team of the team tests. */
const ARTISTS = { id: "t1", name: "Artists" };

/**
 * Renders a place inside a router that passes the project down, as the editor does.
 *
 * @param place - the place
 * @param role - the user's role in the project
 * @param modules - the ids of the modules the project has turned on
 */
function show(place: ReactElement, role: Role = "OWNER", modules?: readonly string[]): void {
  const router = createMemoryRouter([
    { element: <Outlet context={project(role, modules)} />, children: [{ path: "/", element: place }, { path: "*", element: <p>elsewhere</p> }] },
  ]);
  render(<RouterProvider router={router} />);
}

/**
 * Finds the row of a member by the member's name.
 *
 * @param name - the display name
 * @returns the row
 */
async function rowOf(name: string): Promise<HTMLElement> {
  const label = await screen.findByText(name);
  const row = label.closest("li");
  if (row === null) {
    throw new Error(`no row for ${name}`);
  }
  return row;
}

/**
 * Chooses the person to add: types a part of their name into the search and picks them from what it finds.
 *
 * @param name - the display name to pick
 */
async function choosePerson(name: string): Promise<void> {
  await userEvent.type(await screen.findByRole("combobox", { name: "Person" }), name.slice(0, 3));
  await userEvent.click(await screen.findByRole("option", { name: new RegExp(name, "u") }));
}

beforeEach(() => {
  api.getMembers.mockResolvedValue(MEMBERS);
  api.setMember.mockImplementation((_id, username, role) => Promise.resolve(direct(username, username, role)));
  api.removeMember.mockResolvedValue();
  api.findPeople.mockImplementation((_id, query) => Promise.resolve(
    [{ username: "mika", displayName: "Mika Sato", member: false, invited: false }].filter((person) => person.displayName.toLowerCase().includes(query.toLowerCase()))));
  teams.current = { organization: null, teams: [], available: [] };
  teamApi.setProjectTeam.mockResolvedValue({});
  teamApi.removeProjectTeam.mockResolvedValue();
  api.getDocuments.mockResolvedValue([]);
  api.enableModule.mockResolvedValue();
  folderApi.getFolders.mockResolvedValue({ folders: [], canChange: true, limits: { maxDepth: 8, maxLength: 255, lifted: false, liftedAt: null, liftedBy: null } });
  api.disableModule.mockResolvedValue();
  api.getExportProfile.mockResolvedValue({ formats: {}, effective: { "core.text:table": ["csv"] } });
  api.getExportRefusals.mockResolvedValue([]);
  api.saveExportFormats.mockImplementation((_id, type, formats) => Promise.resolve({ formats: { [type]: formats }, effective: { [type]: formats } }));
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  invalidate("/");
  forgetAllTurnedOn();
  for (const toast of toastStore.getSnapshot()) {
    toastStore.dismiss(toast.id);
  }
});

describe("the members place", () => {
  it("lets an inviter suggest activities and a language, and shows the suggestion on the row", async () => {
    api.getModules.mockResolvedValue([
      module({
        activities: [
          { id: "translate", displayName: { text: "Translate", translations: {} }, areas: ["table"], perLanguage: true },
          { id: "write", displayName: { text: "Write the source", translations: {} }, areas: ["table"], perLanguage: false },
        ],
      }),
    ]);
    api.getMembers.mockResolvedValue([...MEMBERS, direct("lina", "Lina", "EDITOR", { suggestion: { activities: ["core.text:translate"], language: "ja" } })]);
    show(<MembersScreen />);
    expect(await screen.findByText("Suggested: Translate · Japanese")).toBeTruthy();

    await choosePerson("Mika Sato");
    const disclosure = screen.getByRole("button", { name: "Suggest what they will do" });
    expect(disclosure.getAttribute("aria-expanded")).toBe("false");
    await userEvent.click(disclosure);
    expect(screen.queryByLabelText("In which language")).toBeNull();
    await userEvent.click(screen.getByRole("checkbox", { name: "Translate" }));
    expect(screen.getByText("Only a suggestion: they see it when they start in the project and can change it at any time.")).toBeTruthy();
    await userEvent.click(screen.getByRole("combobox", { name: "In which language" }));
    // Nobody translates into the game's source, so it is not offered.
    expect(screen.queryByRole("option", { name: /English/u })).toBeNull();
    await userEvent.click(await screen.findByRole("option", { name: /Japanese/u }));
    await userEvent.click(screen.getByRole("button", { name: "Add member" }));

    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "mika", "EDITOR", { activities: ["core.text:translate"], language: "ja" }));
  });

  it("offers an administrator to add or invite someone new right from the member list", async () => {
    api.getModules.mockResolvedValue([module()]);
    signedIn.administrator = true;
    try {
      show(<MembersScreen />);
      const link = await screen.findByRole("link", { name: "Add or invite someone new…" });
      expect(link.getAttribute("href")).toBe("/server/people?add");
      expect(screen.getByText("Anyone with an account on this server. Someone new gets an account or an invitation link from you first.")).toBeTruthy();
    } finally {
      signedIn.administrator = false;
    }
    cleanup();
    show(<MembersScreen />);
    await screen.findByRole("combobox", { name: "Person" });
    expect(screen.queryByRole("link", { name: "Add or invite someone new…" })).toBeNull();
  });

  it("adds a member without a suggestion when nothing was chosen", async () => {
    api.getModules.mockResolvedValue([module({ activities: [{ id: "write", displayName: { text: "Write the source", translations: {} }, areas: [], perLanguage: false }] })]);
    show(<MembersScreen />);
    await choosePerson("Mika Sato");
    await userEvent.click(screen.getByRole("button", { name: "Add member" }));
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "mika", "EDITOR"));
  });

  it("searches people from two letters on, and takes a login name typed in full when nobody is found", async () => {
    show(<MembersScreen />);
    const field = await screen.findByRole("combobox", { name: "Person" });
    await userEvent.type(field, "m");
    expect((await screen.findByRole("listbox", { name: "Person" })).textContent).toBe("Type two letters of their name or login name.");
    expect(api.findPeople).not.toHaveBeenCalled();
    await userEvent.type(field, "ik");
    expect(await screen.findByRole("option", { name: /Mika Sato/u })).toBeTruthy();
    expect(api.findPeople).toHaveBeenLastCalledWith("p1", "mik", expect.anything());

    await userEvent.clear(field);
    await userEvent.type(field, "sam");
    await userEvent.click(await screen.findByRole("option", { name: "Use “sam”" }));
    await userEvent.click(screen.getByRole("button", { name: "Add member" }));
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "sam", "EDITOR"));
  });

  it("shows a member found by the search as already here, and an invited person as not joined yet", async () => {
    api.findPeople.mockResolvedValue([
      { username: "aiko", displayName: "Aiko Tanaka", member: true, invited: false },
      { username: "aimi", displayName: "Aimi Invited", member: false, invited: true },
    ]);
    show(<MembersScreen />);
    await userEvent.type(await screen.findByRole("combobox", { name: "Person" }), "ai");
    const member = await screen.findByRole("option", { name: /Aiko Tanaka/u });
    expect(member.getAttribute("aria-disabled")).toBe("true");
    expect(member.textContent).toContain("Already in this project");
    const invited = screen.getByRole("option", { name: /Aimi Invited/u });
    expect(invited.textContent).toContain("Invited, not joined yet");
    await userEvent.click(invited);
    await userEvent.click(screen.getByRole("button", { name: "Add member" }));
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "aimi", "EDITOR"));
  });

  it("names the last day of a member whose access ends, on the member's row", async () => {
    api.getMembers.mockResolvedValue([...MEMBERS, direct("lina", "Lina Berg", "EDITOR", { endsAt: "2026-12-31" })]);
    show(<MembersScreen />);
    const row = await rowOf("Lina Berg");
    expect(within(row).getByText(`Access until ${dayName("2026-12-31", "en")}`)).toBeTruthy();
    expect(within(await rowOf("Aiko Tanaka")).queryByText(/^Access until/u)).toBeNull();
  });

  it("removes a member only after a confirmation that names the consequence", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove Aiko Tanaka from the project" }));

    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Remove Aiko Tanaka from Starely?")).toBeTruthy();
    expect(within(dialog).getByText("Aiko Tanaka loses access to the project at once. Their changes stay.")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Cancel" }));
    expect(api.removeMember).not.toHaveBeenCalled();

    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove Aiko Tanaka from the project" }));
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Remove Aiko Tanaka" }));
    await waitFor(() => expect(api.removeMember).toHaveBeenCalledWith("p1", "aiko"));
  });

  it("undoes a removal with the previous role, from the toast and from the page", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Remove Aiko Tanaka from the project" }));
    await userEvent.click(within(await screen.findByRole("alertdialog")).getByRole("button", { name: "Remove Aiko Tanaka" }));

    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.message === "Aiko Tanaka was removed.")).toBe(true));
    const toast = toastStore.getSnapshot().find((entry) => entry.message === "Aiko Tanaka was removed.");
    expect(toast?.action?.label).toBe("Undo");
    expect(await screen.findByRole("button", { name: "Add Aiko Tanaka back as Editor" })).toBeTruthy();

    toast?.action?.run();
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "aiko", "EDITOR"));
  });

  it("changes a role only after the strip under the row is confirmed, and undoes it", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Jonas Weber");
    await userEvent.click(within(row).getByRole("combobox", { name: "Role of Jonas Weber" }));
    await userEvent.click(await screen.findByRole("option", { name: /Viewer/ }));

    const strip = await within(row).findByRole("group");
    expect(within(strip).getByText("Change Jonas Weber from Administrator to Viewer?")).toBeTruthy();
    expect(within(strip).getByText("Jonas Weber can no longer edit documents or manage modules and members.")).toBeTruthy();
    expect(api.setMember).not.toHaveBeenCalled();

    await userEvent.click(within(strip).getByRole("button", { name: "Cancel" }));
    expect(within(row).queryByRole("group")).toBeNull();
    expect(api.setMember).not.toHaveBeenCalled();

    await userEvent.click(within(row).getByRole("combobox", { name: "Role of Jonas Weber" }));
    await userEvent.click(await screen.findByRole("option", { name: /Viewer/ }));
    await userEvent.click(within(await within(row).findByRole("group")).getByRole("button", { name: "Change role" }));
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "jonas", "VIEWER"));

    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.message === "Jonas Weber is now Viewer.")).toBe(true));
    toastStore.getSnapshot().find((toast) => toast.message === "Jonas Weber is now Viewer.")?.action?.run();
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "jonas", "ADMIN"));
  });

  it("gives the owner's row neither a role select nor a remove action", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Erik");
    expect(within(row).queryByRole("combobox")).toBeNull();
    expect(within(row).queryByRole("button", { name: /Remove/ })).toBeNull();
    expect(within(row).getByText("Owner")).toBeTruthy();
    expect(within(row).getByText("@erik")).toBeTruthy();
  });

  it("hands ownership over after a confirmation that names both people", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Transfer ownership to Aiko Tanaka…" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Transfer Starely to Aiko Tanaka?")).toBeTruthy();
    expect(within(dialog).getByText(/only the new owner can hand it back/)).toBeTruthy();
    expect(document.activeElement?.textContent).toBe("Cancel");
    expect(api.setMember).not.toHaveBeenCalled();
    await userEvent.click(within(dialog).getByRole("button", { name: "Transfer to Aiko Tanaka" }));
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "erik", "ADMIN"));
    expect(api.setMember).toHaveBeenNthCalledWith(1, "p1", "aiko", "OWNER");
  });

  it("says the project keeps its other owners when someone else owns it too", async () => {
    api.getMembers.mockResolvedValue([...MEMBERS, direct("mara", "Mara Lind", "OWNER")]);
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Transfer ownership to Aiko Tanaka…" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Aiko Tanaka becomes an owner. Your own role becomes administrator; the project keeps its other owners.")).toBeTruthy();
  });

  it("keeps Add member usable and says what is missing on submit", async () => {
    show(<MembersScreen />);
    await rowOf("Aiko Tanaka");
    const add = screen.getByRole("button", { name: "Add member" });
    expect(add.hasAttribute("disabled")).toBe(false);
    await userEvent.click(add);
    expect(screen.getByText("Choose the person to add.")).toBeTruthy();
    expect(api.setMember).not.toHaveBeenCalled();

    await choosePerson("Mika Sato");
    await userEvent.click(add);
    await waitFor(() => expect(api.setMember).toHaveBeenCalledWith("p1", "mika", "EDITOR"));
  });

  it("keeps the red removal in the row's menu and offers no remove button on the rows", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    expect(within(row).queryByRole("button", { name: /Remove/u })).toBeNull();
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    const items = (await screen.findAllByRole("menuitem")).map((item) => item.textContent);
    expect(items).toEqual(["Set a last day…", "Transfer ownership to Aiko Tanaka…", "Remove Aiko Tanaka from the project"]);
  });

  it("sets a member's last day from the row's menu", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "More for Aiko Tanaka" }));
    await userEvent.click(await screen.findByRole("menuitem", { name: "Set a last day…" }));
    const dialog = await screen.findByRole("dialog", { name: "Until when does Aiko Tanaka work on Starely?" });
    const day = within(dialog).getByLabelText("Last day") as HTMLInputElement;
    await userEvent.clear(day);
    await userEvent.type(day, "2099-01-31");
    await userEvent.click(within(dialog).getByRole("button", { name: "Save the last day" }));
    await waitFor(() => expect(accessApi.setAccessUntil).toHaveBeenCalledWith("p1", "aiko", "2099-01-31"));
  });

  it("puts the add form below the people", async () => {
    show(<MembersScreen />);
    const row = await rowOf("Aiko Tanaka");
    const add = screen.getByRole("button", { name: "Add member" });
    expect(row.compareDocumentPosition(add) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("shows a viewer the roles and no controls but leaving", async () => {
    api.getMembers.mockResolvedValue([...MEMBERS.slice(0, 2), direct("erik2", "Erika", "VIEWER")]);
    show(<MembersScreen />, "VIEWER");
    await rowOf("Aiko Tanaka");
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(screen.queryByRole("button", { name: /Remove/ })).toBeNull();
    expect(screen.queryByRole("button", { name: "Add member" })).toBeNull();
  });
});

describe("what people and agents may do, on the members place", () => {
  beforeEach(() => {
    api.getModules.mockResolvedValue([]);
    permissionApi.getPersonAccess.mockImplementation(() => Promise.resolve({ role: "EDITOR", modules: {} }));
    permissionApi.getRules.mockImplementation(() => Promise.resolve({ modules: [], scopes: [] }));
    permissionApi.getScopeChoices.mockImplementation(() => Promise.resolve([]));
    permissionApi.setScopeValues.mockClear();
  });

  it("asks a manager's question on every row and answers it under the row", async () => {
    show(<MembersScreen />, "ADMIN", ["core.text"]);
    const row = await rowOf("Aiko Tanaka");
    const question = within(row).getByRole("button", { name: "What can Aiko Tanaka do here?" });
    expect(within(await rowOf("Jonas Weber")).getByRole("button", { name: "What can Jonas Weber do here?" })).toBeTruthy();
    await userEvent.click(question);
    const panel = await within(row).findByRole("region", { name: "What can Aiko Tanaka do here?" });
    expect(await within(panel).findByText("Aiko Tanaka works here as Editor.")).toBeTruthy();
    expect(permissionApi.getPersonAccess).toHaveBeenCalledWith("p1", "aiko");
    expect(within(panel).getByText("Narrow it")).toBeTruthy();
  });

  it("lets a viewer ask only about themselves, and shows them the agent policy in words", async () => {
    api.getMembers.mockResolvedValue([...MEMBERS, direct("erik2", "Erika", "VIEWER")]);
    signedIn.administrator = false;
    show(<MembersScreen />, "VIEWER");
    await rowOf("Aiko Tanaka");
    expect(screen.queryByRole("button", { name: "What can Aiko Tanaka do here?" })).toBeNull();
    expect(within(await rowOf("Erik")).getByRole("button", { name: "What can Erik do here?" })).toBeTruthy();
    expect(await screen.findByText("Agents may read and add here.")).toBeTruthy();
    expect(screen.getByText("Only the project's owners change this.")).toBeTruthy();
  });

  it("adds a new language rule end to end: from Aiko's row to the stored rule and the server's new answer", async () => {
    const fake = createFakeRules({
      enabled: ["core.translation"],
      people: new Map([["aiko", [{ way: { source: "DIRECT", member: "aiko", team: null, teamName: null }, role: "EDITOR" }]]]),
    });
    const languages: ScopeChoice = {
      module: "core.translation",
      scope: "language",
      title: "languages",
      values: [{ id: "de", displayName: "German" }, { id: "ja", displayName: "Japanese" }],
    };
    api.getModules.mockResolvedValue([{ id: "core.translation", displayName: "Translation", documents: [] }] as unknown as ModuleInfo[]);
    permissionApi.getPersonAccess.mockImplementation((_projectId, username) => Promise.resolve(fake.answer(username)));
    permissionApi.getRules.mockImplementation(() => Promise.resolve(fake.rules()));
    permissionApi.getScopeChoices.mockResolvedValue([languages]);
    permissionApi.setScopeValues.mockImplementation((_projectId, target, module, scope, values) => {
      fake.setScope(target, module, scope, values);
      return Promise.resolve();
    });
    show(<MembersScreen />, "ADMIN", ["core.translation"]);
    const row = await rowOf("Aiko Tanaka");
    await userEvent.click(within(row).getByRole("button", { name: "What can Aiko Tanaka do here?" }));
    const panel = await within(row).findByRole("region", { name: "What can Aiko Tanaka do here?" });
    const translation = (): Element | null => panel.querySelector('li[data-module="core.translation"]');
    await waitFor(() => expect(translation()?.closest("[data-group]")?.getAttribute("data-group")).toBe("change"));
    expect(translation()?.textContent).not.toContain("only");

    await userEvent.click(await within(panel).findByRole("checkbox", { name: "Only certain languages" }));
    await userEvent.click(within(panel).getByRole("checkbox", { name: "Japanese" }));

    await waitFor(() => expect(permissionApi.setScopeValues).toHaveBeenCalledWith("p1", { kind: "member", username: "aiko" }, "core.translation", "language", ["ja"]));
    expect(fake.rules().scopes).toEqual([
      { way: { source: "DIRECT", member: "aiko", team: null, teamName: null }, module: "core.translation", scope: "language", values: ["ja"] },
    ]);
    expect(fake.answer("aiko").modules["core.translation"]).toEqual({ access: "CHANGE", scopes: { language: ["ja"] } });
    await waitFor(() => expect(translation()?.textContent).toContain("only Japanese"));
    expect(within(panel).getByRole("checkbox", { name: "Japanese" }).getAttribute("aria-checked")).toBe("true");
    expect(within(panel).getByRole("checkbox", { name: "German" }).getAttribute("aria-checked")).toBe("false");
  });

  it("gives an owner the agent policy to change", async () => {
    show(<MembersScreen />, "OWNER");
    expect(await screen.findByRole("combobox", { name: "When an agent changes something here" })).toBeTruthy();
  });

  it("asks what a team can do on the team's row, for managers only", async () => {
    organizations.current = [{ slug: STUDIO.slug, name: STUDIO.name }];
    teams.current = { organization: STUDIO, teams: [{ team: ARTISTS, role: "EDITOR", members: [] }], available: [] };
    show(<MembersScreen />, "ADMIN");
    const question = await screen.findByRole("button", { name: "What can team Artists do here?" });
    await userEvent.click(question);
    expect(await screen.findByRole("region", { name: "What can team Artists do here?" })).toBeTruthy();
    cleanup();
    show(<MembersScreen />, "EDITOR");
    await screen.findByText("Artists");
    expect(screen.queryByRole("button", { name: "What can team Artists do here?" })).toBeNull();
  });
});

describe("the last day of a membership", () => {
  it("starts the field a month out, or a month after the current day when extending", () => {
    expect(laterDay("2026-12-20", 30)).toBe("2027-01-19");
    expect(startDay(null, false, "2026-11-28")).toBe("2026-12-28");
    expect(startDay("2026-12-05", false, "2026-11-28")).toBe("2026-12-05");
    expect(startDay("2026-12-05", true, "2026-11-28")).toBe("2027-01-04");
  });

  it("extends someone's ending access from the frame's notice, but not one's own", async () => {
    accessApi.getAccessEnding.mockResolvedValueOnce([
      { projectId: "p1", projectName: "Starely", person: { username: "aiko", displayName: "Aiko Tanaka" }, accessUntil: "2099-01-31", self: false },
      { projectId: "p2", projectName: "Comet", person: { username: "erik", displayName: "Erik" }, accessUntil: "2099-02-01", self: true },
    ]);
    invalidate("/api/v1/me/access-ending");
    render(<MemoryRouter><AccessEndingNotices /></MemoryRouter>);
    expect(await screen.findByText("Aiko Tanaka's access to Starely ends after Jan 31, 2099.")).toBeTruthy();
    expect(screen.getAllByRole("button", { name: "Extend…" })).toHaveLength(1);
    await userEvent.click(screen.getByRole("button", { name: "Extend…" }));
    const dialog = await screen.findByRole("dialog", { name: "Change Aiko Tanaka's last day in Starely" });
    expect((within(dialog).getByLabelText("Last day") as HTMLInputElement).value).toBe("2099-03-02");
    await userEvent.click(within(dialog).getByRole("button", { name: "Save the last day" }));
    await waitFor(() => expect(accessApi.setAccessUntil).toHaveBeenCalledWith("p1", "aiko", "2099-03-02"));
  });
});

describe("the members place with teams", () => {
  it("links a way in to its organization for someone who can open it", async () => {
    organizations.current = [{ slug: STUDIO.slug, name: STUDIO.name }];
    teams.current = { organization: STUDIO, teams: [{ team: ARTISTS, role: "EDITOR", members: [] }], available: [] };
    api.getMembers.mockResolvedValue([
      ...MEMBERS,
      { username: "mia", displayName: "Mia", role: "EDITOR", directRole: null, access: [{ source: "TEAM", role: "EDITOR", team: ARTISTS, organization: STUDIO }] },
    ]);
    show(<MembersScreen />);
    const row = await rowOf("Mia");
    const link = await within(row).findByRole("link", { name: "Via team Artists" });
    expect(link.getAttribute("href")).toBe(`/organizations/${STUDIO.slug}`);
    organizations.current = [];
  });

  it("lists a person who works on the project through a team, with the team named and nothing to change on the row", async () => {
    teams.current = { organization: STUDIO, teams: [{ team: ARTISTS, role: "EDITOR", members: [] }], available: [] };
    api.getMembers.mockResolvedValue([
      ...MEMBERS,
      { username: "mia", displayName: "Mia", role: "EDITOR", directRole: null, access: [{ source: "TEAM", role: "EDITOR", team: ARTISTS, organization: STUDIO }] },
    ]);
    show(<MembersScreen />);
    const row = await rowOf("Mia");
    expect(within(row).getByText("Via team Artists")).toBeTruthy();
    expect(within(row).queryByRole("link", { name: "Via team Artists" })).toBeNull();
    expect(within(row).getByText("Editor")).toBeTruthy();
    expect(within(row).queryByRole("combobox")).toBeNull();
    expect(within(row).queryByRole("button", { name: /Remove/u })).toBeNull();
  });

  it("shows a person's own role beside a higher one from a team", async () => {
    teams.current = { organization: STUDIO, teams: [], available: [ARTISTS] };
    api.getMembers.mockResolvedValue([
      ...MEMBERS.slice(0, 1),
      {
        username: "ben", displayName: "Ben", role: "EDITOR", directRole: "VIEWER", access: [
          { source: "TEAM", role: "EDITOR", team: ARTISTS, organization: STUDIO },
          { source: "DIRECT", role: "VIEWER", team: null, organization: null },
        ],
      },
    ]);
    show(<MembersScreen />);
    const row = await rowOf("Ben");
    expect(within(row).getByText("Editor via team Artists")).toBeTruthy();
    expect(within(row).getByText("Own role: Viewer")).toBeTruthy();
    expect(within(row).getByRole("combobox", { name: "Role of Ben" }).textContent).toContain("Viewer");
  });

  it("names an owner of the project's organization as such", async () => {
    teams.current = { organization: STUDIO, teams: [], available: [] };
    api.getMembers.mockResolvedValue([
      { username: "olga", displayName: "Olga", role: "OWNER", directRole: null, access: [{ source: "ORGANIZATION", role: "OWNER", team: null, organization: STUDIO }] },
    ]);
    show(<MembersScreen />);
    expect(await screen.findByText("Owner through Starfall Studio")).toBeTruthy();
  });

  it("removes a team only after a confirmation that says how many people it reaches", async () => {
    teams.current = {
      organization: STUDIO,
      teams: [{ team: ARTISTS, role: "EDITOR", members: [{ username: "mia", displayName: "Mia" }, { username: "ada", displayName: "Ada" }] }],
      available: [],
    };
    show(<MembersScreen />);
    expect(await screen.findByText("Mia and Ada")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Remove team Artists from the project" }));
    const dialog = await screen.findByRole("alertdialog");
    expect(within(dialog).getByText("Its 2 members lose what the team gives. Own memberships stay.")).toBeTruthy();
    await userEvent.click(within(dialog).getByRole("button", { name: "Remove team Artists" }));
    await waitFor(() => expect(teamApi.removeProjectTeam).toHaveBeenCalledWith("p1", "t1"));
  });

  it("gives another team of the organization a role", async () => {
    teams.current = { organization: STUDIO, teams: [], available: [ARTISTS] };
    show(<MembersScreen />);
    expect(await screen.findByText("No team works on this project yet.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "Add team" }));
    await waitFor(() => expect(teamApi.setProjectTeam).toHaveBeenCalledWith("p1", "t1", "EDITOR"));
  });

  it("tells a manager of a personal project how teams come in, and a viewer nothing", async () => {
    show(<MembersScreen />);
    expect(await screen.findByText(/Teams belong to organizations/u)).toBeTruthy();
    cleanup();
    show(<MembersScreen />, "VIEWER");
    await rowOf("Aiko Tanaka");
    expect(screen.queryByText(/Teams belong to organizations/u)).toBeNull();
  });
});

describe("accessLines", () => {
  const roleName = (role: Role): string => role.toLowerCase();
  const t = (key: string, values: Record<string, string>): string => `${key}:${Object.values(values).join("|")}`;

  it("names a team's role only when it is above the person's own", () => {
    const person = direct("ben", "Ben", "ADMIN", {
      role: "ADMIN",
      access: [
        { source: "DIRECT", role: "ADMIN", team: null, organization: null },
        { source: "TEAM", role: "EDITOR", team: ARTISTS, organization: STUDIO },
      ],
    });
    expect(accessLines(person, roleName, t)).toEqual(["access.viaTeam:Artists"]);
    expect(accessLines({ ...person, directRole: "VIEWER" }, roleName, t)).toEqual(["access.viaTeamRole:editor|Artists"]);
    expect(accessLines({ ...person, directRole: null }, roleName, t)).toEqual(["access.viaTeam:Artists"]);
  });

  it("says nothing for a direct membership alone", () => {
    expect(accessLines(direct("ben", "Ben", "EDITOR"), roleName, t)).toEqual([]);
  });
});

describe("consequenceOf", () => {
  it("names what a member loses or gains", () => {
    expect(consequenceOf("EDITOR", "VIEWER")).toBe("loseEdit");
    expect(consequenceOf("ADMIN", "EDITOR")).toBe("loseManage");
    expect(consequenceOf("ADMIN", "VIEWER")).toBe("loseBoth");
    expect(consequenceOf("VIEWER", "EDITOR")).toBe("gainEdit");
    expect(consequenceOf("EDITOR", "ADMIN")).toBe("gainManage");
    expect(consequenceOf("VIEWER", "ADMIN")).toBe("gainBoth");
  });
});

/**
 * Builds an installed module.
 *
 * @param overrides - what differs from a working text module
 * @returns the module
 */
function module(overrides: Partial<ModuleInfo> = {}): ModuleInfo {
  return {
    file: "text.jar",
    state: "ACTIVE",
    id: "core.text",
    version: "0.2.0",
    displayName: "Texts",
    displayNames: { de: "Texte" },
    problems: [],
    icon: "languages",
    description: { text: "Write the texts of your game.", translations: {} },
    documents: [
      {
        name: "table",
        dataVersion: 2,
        formats: ["csv", "yaml"],
        displayName: { text: "Text table", translations: {} },
        formatDetails: [
          { name: "csv", displayName: { text: "Spreadsheet (CSV)", translations: {} }, description: { text: "One table with all languages", translations: {} }, extension: ".csv" },
          { name: "yaml", displayName: { text: "Game files (YAML)", translations: {} }, description: null },
          { name: "pitch", displayName: { text: "Pitch", translations: {} }, description: null },
        ],
      },
    ],
    warnings: [],
    ui: null,
    sha256: null,
    installedAt: null,
    ...overrides,
  };
}

describe("a place's page", () => {
  it("starts its sections where its header starts, wide or not", () => {
    for (const wide of [false, true]) {
      const { container } = render(
        <MemoryRouter>
          <PlacePage icon={Blocks} title="Legal pages" purpose="What visitors read." wide={wide}>
            <p>Section</p>
          </PlacePage>
        </MemoryRouter>,
      );
      const sides = (element: Element | null | undefined): string[] => [...(element?.classList ?? [])].filter((name) => /(^|:)(p[xsel]|m[xsel])-/.test(name));
      expect(sides(screen.getByText("Section").parentElement)).toEqual(sides(container.querySelector("header > div")));
      cleanup();
    }
  });
});

describe("the modules place", () => {
  it("leads with the human name and description and keeps the id one level deeper", async () => {
    api.getModules.mockResolvedValue([module()]);
    show(<ModulesScreen />);
    expect(await screen.findByText("Texts")).toBeTruthy();
    expect(screen.getByText("Write the texts of your game.")).toBeTruthy();
    expect(screen.queryByText("core.text")).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "Details" }));
    expect(screen.getByText("core.text")).toBeTruthy();
    expect(screen.getByText("Text table")).toBeTruthy();
  });

  it("says what goes missing from another module when it turns off a module that adds to it", async () => {
    api.getModules.mockResolvedValue([
      module(),
      module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [], integrations: [{ module: "core.text", active: true, points: ["core.text/columns@1"] }] }),
    ]);
    api.getDocuments.mockResolvedValue([{ id: "c1", module: "acme.cast", type: "cast", name: "Crew" } as DocumentSummary]);
    show(<ModulesScreen />, "OWNER", ["core.text", "acme.cast"]);
    await userEvent.click(await screen.findByRole("button", { name: "Turn off Characters" }));
    expect(screen.getByRole("group").textContent).toContain("While it is off, what Characters adds to Texts is not there either.");
  });

  it("turns a module off only from the question's own button, and Escape closes the question", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getDocuments.mockResolvedValue([{ id: "d1", module: "core.text", type: "table", name: "Dialogue" } as DocumentSummary]);
    show(<ModulesScreen />);
    const row = await screen.findByRole("button", { name: "Turn off Texts" });
    await userEvent.click(row);
    expect(api.disableModule).not.toHaveBeenCalled();
    // The question takes the focus, and its button is the only one of that name: the row's is gone while it is open.
    const question = screen.getByRole("group", { name: /document uses Texts/ });
    expect(document.activeElement).toBe(question);
    expect(within(question).getByRole("button", { name: "Turn off Texts" })).toBe(screen.getByRole("button", { name: "Turn off Texts" }));
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("group")).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Turn off Texts" }));
    expect(api.disableModule).not.toHaveBeenCalled();
  });

  it("says that the documents stay before it turns off a module they use, and never asks to delete them", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getDocuments.mockResolvedValue([
      { id: "d1", module: "core.text", type: "table", name: "Dialogue" } as DocumentSummary,
      { id: "d2", module: "core.text", type: "table", name: "Credits" } as DocumentSummary,
    ]);
    show(<ModulesScreen />);
    expect(await screen.findByText("2 documents use it")).toBeTruthy();
    const turnOff = screen.getByRole("button", { name: "Turn off Texts" });
    expect(turnOff.hasAttribute("disabled")).toBe(false);
    await userEvent.click(turnOff);
    const explained = "2 documents use Texts. They stay in the project and can still be read, and they can be changed again once Texts is back on.";
    expect(screen.getByText(explained)).toBeTruthy();
    expect(screen.getByRole("group", { name: explained })).toBeTruthy();
    expect(api.disableModule).not.toHaveBeenCalled();
    expect(document.body.textContent).not.toMatch(/delete/i);
    await userEvent.click(screen.getByRole("button", { name: "Show documents" }));
    expect(screen.getByRole("link", { name: "Credits" })).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Keep it on" }));
    expect(screen.queryByText(explained)).toBeNull();
    expect(api.disableModule).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole("button", { name: "Turn off Texts" }));
    expect(api.disableModule).not.toHaveBeenCalled();
    await userEvent.click(within(screen.getByRole("group")).getByRole("button", { name: "Turn off Texts" }));
    await waitFor(() => expect(api.disableModule).toHaveBeenCalledWith("p1", "core.text"));
  });

  it("says that an off module's documents are kept", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getDocuments.mockResolvedValue([{ id: "d1", module: "core.text", type: "table", name: "Dialogue" } as DocumentSummary]);
    show(<ModulesScreen />, "OWNER", []);
    expect(await screen.findByText("1 document kept, read only while off")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Turn on Texts" })).toBeTruthy();
  });

  it("turns off an unused module and offers to undo it", async () => {
    api.getModules.mockResolvedValue([module()]);
    show(<ModulesScreen />);
    await userEvent.click(await screen.findByRole("button", { name: "Turn off Texts" }));
    await waitFor(() => expect(api.disableModule).toHaveBeenCalledWith("p1", "core.text"));
    await waitFor(() => expect(toastStore.getSnapshot().some((toast) => toast.message === "Texts is off.")).toBe(true));
    toastStore.getSnapshot().find((toast) => toast.message === "Texts is off.")?.action?.run();
    await waitFor(() => expect(api.enableModule).toHaveBeenCalledWith("p1", "core.text"));
  });

  it("turns on what a module needs with it, and says why the needed one cannot be turned off", async () => {
    const engine = module({ id: "acme.engine", file: "engine.jar", displayName: "Engine", documents: [], requires: ["core.text"] });
    api.getModules.mockResolvedValue([module(), engine]);
    api.getEnablePlan.mockResolvedValue({ module: "acme.engine", modules: [{ module: "core.text", neededBy: "acme.engine" }, { module: "acme.engine" }], documents: [] });
    api.enableModuleWithPlan.mockResolvedValue({ module: "acme.engine", modules: [{ module: "core.text", neededBy: "acme.engine" }, { module: "acme.engine" }], documents: [] });
    show(<ModulesScreen />, "OWNER", []);
    expect((await rowOf("Engine")).textContent).toContain("Needs Texts, which goes on with it");
    await userEvent.click(await screen.findByRole("button", { name: "Turn on Engine" }));
    const question = await screen.findByRole("group", { name: /Turning on Engine also turns on what it builds on/ });
    expect(question.textContent).toContain("Texts – Engine builds on it.");
    expect(api.enableModuleWithPlan).not.toHaveBeenCalled();
    await userEvent.click(within(question).getByRole("button", { name: "Turn on Engine" }));
    await waitFor(() => expect(api.enableModuleWithPlan).toHaveBeenCalledWith("p1", "acme.engine", null));
    expect(api.enableModule).not.toHaveBeenCalled();
    expect((await screen.findByRole("status")).textContent).toContain("Engine is on, together with Texts.");
    cleanup();
    invalidate("/");

    show(<ModulesScreen />, "OWNER", ["core.text", "acme.engine"]);
    const turnOff = await screen.findByRole("button", { name: "Turn off Texts" });
    expect(turnOff.getAttribute("aria-disabled")).toBe("true");
    expect(document.getElementById(turnOff.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Engine needs it; turn that off first");
    await userEvent.click(turnOff);
    expect(api.disableModule).not.toHaveBeenCalled();
  });

  /**
   * World and Characters as installed: Characters builds on World, and each holds one document per project.
   *
   * @returns the two modules, World first
   */
  const worldAndCharacters = (): ModuleInfo[] => [
    module({ id: "core.world", file: "world.jar", displayName: "World", documents: [{ name: "world", dataVersion: 1, formats: [], displayName: { text: "World settings", translations: {} } }] as ModuleInfo["documents"] }),
    module({ id: "core.npc", file: "npc.jar", displayName: "Characters", documents: [{ name: "cast", dataVersion: 1, formats: [], displayName: { text: "Cast", translations: {} } }] as ModuleInfo["documents"], requires: ["core.world"] }),
  ];

  /**
   * What the server answers for Characters in a project without World, for a folder.
   *
   * @param folder - the folder id, or `null` for the top
   * @returns the plan
   */
  const charactersPlan = (folder: string | null): ModulePlan => ({
    module: "core.npc",
    modules: [{ module: "core.world", neededBy: "core.npc", reason: { text: "for its calendar and clock", translations: { de: "für Kalender und Uhr" } } }, { module: "core.npc" }],
    documents: [{ module: "core.world", type: "world", name: "World", folder }, { module: "core.npc", type: "cast", name: "Cast", folder }],
  });

  it("names every module that comes along and why, and every document it creates, before anything changes", async () => {
    api.getModules.mockResolvedValue(worldAndCharacters());
    api.getEnablePlan.mockResolvedValue(charactersPlan(null));
    show(<ModulesScreen />, "OWNER", []);
    const row = await screen.findByRole("button", { name: "Turn on Characters" });
    await userEvent.click(row);

    const question = await screen.findByRole("group", { name: /Turning on Characters also turns on/ });
    expect(api.getEnablePlan).toHaveBeenCalledWith("p1", "core.npc", null);
    expect(document.activeElement).toBe(question);
    expect(question.textContent).toContain("World – Characters builds on it for its calendar and clock.");
    expect(question.textContent).toContain("It creates 2 documents:");
    expect(within(question).getAllByRole("listitem").map((item) => item.textContent)).toEqual([
      "World – Characters builds on it for its calendar and clock.",
      "World – World settings",
      "Cast",
    ]);
    expect(within(question).getByText("Cast")).toBeTruthy();
    expect(within(question).getByRole("combobox", { name: "Put them in" }).textContent).toContain("Top of the project");

    // While the question is open, its own button is the only one that turns the module on.
    expect(screen.getAllByRole("button", { name: "Turn on Characters" })).toEqual([within(question).getByRole("button", { name: "Turn on Characters" })]);

    await userEvent.click(within(question).getByRole("button", { name: "Keep it off" }));
    expect(screen.queryByRole("group")).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Turn on Characters" }));

    await userEvent.click(screen.getByRole("button", { name: "Turn on Characters" }));
    await screen.findByRole("group");
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("group")).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole("button", { name: "Turn on Characters" }));
    expect(api.enableModuleWithPlan).not.toHaveBeenCalled();
    expect(api.enableModule).not.toHaveBeenCalled();
  });

  it("puts the documents into the folder the person picks and then links every one it created", async () => {
    api.getModules.mockResolvedValue(worldAndCharacters());
    folderApi.getFolders.mockResolvedValue({
      folders: [
        { id: "f1", parent: null, name: "Setup", version: 0, viewRestricted: false, changeRestricted: false, canChange: true },
        { id: "f2", parent: "f1", name: "People", version: 0, viewRestricted: false, changeRestricted: false, canChange: true },
        { id: "f3", parent: null, name: "Locked", version: 0, viewRestricted: false, changeRestricted: true, canChange: false },
      ],
      canChange: true,
      limits: { maxDepth: 8, maxLength: 255, lifted: false, liftedAt: null, liftedBy: null },
    });
    api.getEnablePlan.mockImplementation((_id, _module, folder) => Promise.resolve(charactersPlan(folder)));
    api.enableModuleWithPlan.mockResolvedValue({
      module: "core.npc",
      modules: charactersPlan("f2").modules,
      documents: [
        { id: "w1", module: "core.world", type: "world", name: "World", folder: "f2" },
        { id: "c1", module: "core.npc", type: "cast", name: "Cast", folder: "f2" },
      ],
    });
    show(<ModulesScreen />, "OWNER", []);
    await userEvent.click(await screen.findByRole("button", { name: "Turn on Characters" }));
    const question = await screen.findByRole("group");

    await userEvent.click(within(question).getByRole("combobox", { name: "Put them in" }));
    expect(screen.queryByRole("option", { name: "Locked" })).toBeNull();
    await userEvent.click(await screen.findByRole("option", { name: "Setup / People" }));
    await waitFor(() => expect(api.getEnablePlan).toHaveBeenLastCalledWith("p1", "core.npc", "f2"));
    expect(api.enableModuleWithPlan).not.toHaveBeenCalled();

    await userEvent.click(within(screen.getByRole("group")).getByRole("button", { name: "Turn on Characters" }));
    await waitFor(() => expect(api.enableModuleWithPlan).toHaveBeenCalledWith("p1", "core.npc", "f2"));
    const notice = await screen.findByRole("status");
    expect(notice.textContent).toContain("Characters is on, together with World.");
    await waitFor(() => expect(notice.textContent).toContain("Created in Setup / People:"));
    expect(within(notice).getByRole("link", { name: "World" }).getAttribute("href")).toBe("/projects/p1/documents/w1");
    expect(within(notice).getByRole("link", { name: "Cast" }).getAttribute("href")).toBe("/projects/p1/documents/c1");
    expect(document.activeElement).toBe(notice);
    expect(screen.queryByRole("group")).toBeNull();

    await userEvent.click(within(notice).getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByRole("status")).toBeNull();
  });

  it("turns a module on at once when it brings nothing along and creates nothing, and still says it is on", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getEnablePlan.mockResolvedValue({ module: "core.text", modules: [{ module: "core.text" }], documents: [] });
    api.enableModuleWithPlan.mockResolvedValue({ module: "core.text", modules: [{ module: "core.text" }], documents: [] });
    show(<ModulesScreen />, "OWNER", []);
    await userEvent.click(await screen.findByRole("button", { name: "Turn on Texts" }));
    await waitFor(() => expect(api.enableModuleWithPlan).toHaveBeenCalledWith("p1", "core.text", null));
    expect(screen.queryByRole("group")).toBeNull();
    const notice = await screen.findByRole("status");
    expect(notice.textContent).toBe("Texts is on.");
    expect(within(notice).queryByRole("link")).toBeNull();
  });

  it("tells what turning a module on created when the person comes back to the page, without taking the focus again", async () => {
    // Turning on the first module of a new project opens the onboarding, which unmounts this page; the result waits.
    keepTurnedOn("p1", {
      module: "core.npc",
      modules: [{ module: "core.world" }, { module: "core.npc" }],
      documents: [{ id: "c1", module: "core.npc", type: "cast", name: "Cast", folder: null }],
    });
    api.getModules.mockResolvedValue(worldAndCharacters());
    show(<ModulesScreen />, "OWNER", ["core.world", "core.npc"]);
    const notice = await screen.findByRole("status");
    expect(notice.textContent).toContain("Characters is on, together with World.");
    expect(within(notice).getByRole("link", { name: "Cast" }).getAttribute("href")).toBe("/projects/p1/documents/c1");
    cleanup();

    show(<ModulesScreen />, "OWNER", ["core.world", "core.npc"]);
    const again = await screen.findByRole("status");
    expect(within(again).getByRole("link", { name: "Cast" })).toBeTruthy();
    expect(document.activeElement).not.toBe(again);
    await userEvent.click(within(again).getByRole("button", { name: "Dismiss" }));
    expect(screen.queryByRole("status")).toBeNull();
  });

  it("says when the plan cannot be read, and turns nothing on", async () => {
    api.getModules.mockResolvedValue(worldAndCharacters());
    api.getEnablePlan.mockRejectedValue(new Error("The server is not reachable."));
    show(<ModulesScreen />, "OWNER", []);
    await userEvent.click(await screen.findByRole("button", { name: "Turn on Characters" }));
    expect(await screen.findByText(/The server is not reachable/)).toBeTruthy();
    expect(api.enableModuleWithPlan).not.toHaveBeenCalled();
  });

  it("asks before turning off a module that a used module works with, even when no document uses it", async () => {
    api.getModules.mockResolvedValue([
      module(),
      module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [], integrations: [{ module: "core.text", active: true, points: ["core.text/columns@1"] }] }),
    ]);
    show(<ModulesScreen />, "OWNER", ["core.text", "acme.cast"]);
    await userEvent.click(await screen.findByRole("button", { name: "Turn off Texts" }));
    const question = screen.getByRole("group");
    expect(question.textContent).toContain("No document uses Texts.");
    expect(question.textContent).toContain("While it is off, what Characters adds to it is not shown either.");
    expect(within(question).queryByRole("button", { name: "Show documents" })).toBeNull();
    expect(api.disableModule).not.toHaveBeenCalled();
    await userEvent.click(within(question).getByRole("button", { name: "Turn off Texts" }));
    await waitFor(() => expect(api.disableModule).toHaveBeenCalledWith("p1", "core.text"));
  });

  it("says why a module that failed to load cannot be turned on", async () => {
    api.getModules.mockResolvedValue([module({ id: "x.broken", state: "FAILED", problems: ["The jar is damaged."], file: "broken.jar", displayName: "Broken" })]);
    show(<ModulesScreen />);
    const turnOn = await screen.findByRole("button", { name: "Turn on" });
    expect(turnOn.getAttribute("aria-disabled")).toBe("true");
    expect(document.getElementById(turnOn.getAttribute("aria-describedby") ?? "")?.textContent).toMatch(/could not be loaded/);
  });
});

describe("the export place", () => {
  it("describes the formats in human terms, saves several for the project and downloads them", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.exportProject.mockResolvedValue(archive());
    URL.createObjectURL = vi.fn(() => "blob:archive");
    URL.revokeObjectURL = vi.fn();
    show(<ExportScreen />);
    expect(await screen.findByText("Spreadsheet (CSV)")).toBeTruthy();
    expect(screen.getByText("One table with all languages")).toBeTruthy();
    expect(screen.getByText(".csv")).toBeTruthy();
    // A format name is not a file extension: only what the server declares is shown.
    expect(screen.queryByText(".yaml")).toBeNull();
    expect(screen.queryByText(".pitch")).toBeNull();
    expect(screen.getAllByRole("button", { name: /Download project archive/ })).toHaveLength(1);
    await waitFor(() => expect((screen.getByRole("checkbox", { name: /Spreadsheet \(CSV\)/ }) as HTMLInputElement).checked).toBe(true));
    expect(screen.getByText(/every export uses them/)).toBeTruthy();

    await userEvent.click(screen.getByRole("checkbox", { name: /Game files \(YAML\)/ }));
    await waitFor(() => expect(api.saveExportFormats).toHaveBeenCalledWith("p1", "core.text:table", ["csv", "yaml"]));
    expect(await screen.findByText("Saved for the project.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: /Download project archive/ }));
    await waitFor(() => expect(api.exportProject).toHaveBeenCalledWith("p1", { "core.text:table": ["csv", "yaml"] }));
    expect(await screen.findByText("The archive has been downloaded.")).toBeTruthy();
  });

  it("leaves Parison's data alone for a type with nothing checked, and says so", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.exportProject.mockResolvedValue(archive());
    show(<ExportScreen />);
    const csv = await screen.findByRole("checkbox", { name: /Spreadsheet \(CSV\)/ });
    await waitFor(() => expect((csv as HTMLInputElement).checked).toBe(true));
    await userEvent.click(csv);
    expect(await screen.findByText("Nothing chosen: this content goes into the archive as Parison's data only.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: /Download project archive/ }));
    await waitFor(() => expect(api.exportProject).toHaveBeenCalledWith("p1", { "core.text:table": [] }));
  });

  it("names the module a contributed format comes from, and explains it while that module is off", async () => {
    const contributed = module({
      documents: [{
        ...(module().documents[0] as ModuleInfo["documents"][number]),
        contributedFormats: [{ name: "tsv", contributor: "acme.cast", displayName: { text: "Tab table (TSV)", translations: {} }, description: null }],
      }],
    });
    api.getModules.mockResolvedValue([contributed, module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [] })]);
    show(<ExportScreen />);
    const tsv = (await screen.findByRole("checkbox", { name: /Tab table \(TSV\)/ })) as HTMLInputElement;
    expect(tsv.disabled).toBe(true);
    expect(screen.getByText("from Characters")).toBeTruthy();
    expect(screen.getByText("Comes from Characters, which is off in this project. Turn Characters on under Modules to export in this format.")).toBeTruthy();
    expect(document.body.textContent).not.toMatch(/acme\.cast/);
    cleanup();

    show(<ExportScreen />, "OWNER", ["core.text", "acme.cast"]);
    const on = (await screen.findByRole("checkbox", { name: /Tab table \(TSV\)/ })) as HTMLInputElement;
    expect(on.disabled).toBe(false);
    await userEvent.click(on);
    await waitFor(() => expect(api.saveExportFormats).toHaveBeenCalledWith("p1", "core.text:table", ["csv", "tsv"]));
  });

  it("undoes a refused change and says why at the type", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.saveExportFormats.mockRejectedValue(new Error("The formats csv and yaml would both write <name>.csv"));
    show(<ExportScreen />);
    const yaml = (await screen.findByRole("checkbox", { name: /Game files \(YAML\)/ })) as HTMLInputElement;
    await userEvent.click(yaml);
    expect(await screen.findByRole("alert")).toBeTruthy();
    await waitFor(() => expect(yaml.checked).toBe(false));
  });

  it("lets a viewer choose for one download without saving the project's settings", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.exportProject.mockResolvedValue(archive());
    show(<ExportScreen />, "VIEWER");
    await userEvent.click(await screen.findByRole("checkbox", { name: /Game files \(YAML\)/ }));
    expect(screen.getByText("Your choices apply to this download. Editors set the formats every export of the project uses.")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: /Download project archive/ }));
    await waitFor(() => expect(api.exportProject).toHaveBeenCalledWith("p1", { "core.text:table": ["csv", "yaml"] }));
    expect(api.saveExportFormats).not.toHaveBeenCalled();
  });

  it("saves one type at a time, so a second change waits for the first and keeps it", async () => {
    // Start from no cached answers, so the page waits for the ones this test gives.
    clearResources();
    const two = module({
      documents: [
        module().documents[0] as ModuleInfo["documents"][number],
        { ...(module().documents[0] as ModuleInfo["documents"][number]), name: "glossary", displayName: { text: "Glossary", translations: {} } },
      ],
    });
    api.getModules.mockResolvedValue([two]);
    api.getExportProfile.mockResolvedValue({ formats: {}, effective: { "core.text:table": ["csv"], "core.text:glossary": ["csv"] } });
    let finish: (value: ExportProfile) => void = () => undefined;
    api.saveExportFormats.mockImplementationOnce(() => new Promise<ExportProfile>((resolve) => {
      finish = resolve;
    }));
    show(<ExportScreen />);
    const yaml = await screen.findAllByRole("checkbox", { name: /Game files \(YAML\)/ });
    await waitFor(() => expect((yaml[0] as HTMLInputElement).disabled).toBe(false));
    await userEvent.click(yaml[0] as HTMLElement);
    await userEvent.click(yaml[1] as HTMLElement);
    await waitFor(() => expect(api.saveExportFormats).toHaveBeenCalledTimes(1));
    expect(api.saveExportFormats).toHaveBeenLastCalledWith("p1", "core.text:table", ["csv", "yaml"]);
    finish({ formats: { "core.text:table": ["csv", "yaml"] }, effective: { "core.text:table": ["csv", "yaml"], "core.text:glossary": ["csv"] } });
    await waitFor(() => expect(api.saveExportFormats).toHaveBeenCalledTimes(2));
    expect(api.saveExportFormats).toHaveBeenLastCalledWith("p1", "core.text:glossary", ["csv", "yaml"]);
    await waitFor(() => expect((yaml[0] as HTMLInputElement).checked).toBe(true));
  });

  it("keeps an editor's choice still until the saved settings have loaded", async () => {
    // Start from no cached answers, so the page waits for the ones this test gives.
    clearResources();
    api.getModules.mockResolvedValue([module()]);
    api.getExportProfile.mockReturnValue(new Promise<ExportProfile>(() => undefined));
    show(<ExportScreen />);
    const yaml = (await screen.findByRole("checkbox", { name: /Game files \(YAML\)/ })) as HTMLInputElement;
    expect(yaml.disabled).toBe(true);
    expect(api.saveExportFormats).not.toHaveBeenCalled();
  });

  it("gives every unavailable format's explanation an id of its own", async () => {
    // Start from no cached answers, so the page waits for the ones this test gives.
    clearResources();
    const contributed = {
      ...(module().documents[0] as ModuleInfo["documents"][number]),
      contributedFormats: [{ name: "tsv", contributor: "acme.cast", displayName: { text: "Tab table (TSV)", translations: {} }, description: null }],
    };
    api.getModules.mockResolvedValue([
      module({ documents: [contributed] }),
      module({ id: "acme.lore", file: "lore.jar", displayName: "Lore", documents: [contributed] }),
      module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [] }),
    ]);
    show(<ExportScreen />, "OWNER", ["core.text", "acme.lore"]);
    const boxes = await screen.findAllByRole("checkbox", { name: /Tab table \(TSV\)/ });
    const ids = boxes.map((box) => box.getAttribute("aria-describedby"));
    expect(ids).toHaveLength(2);
    expect(new Set(ids).size).toBe(2);
  });

  it("says that the documents of a module the project turned off still go into the archive", async () => {
    api.getModules.mockResolvedValue([module(), module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [] })]);
    api.getDocuments.mockResolvedValue([
      { id: "d1", module: "acme.cast", type: "cast", name: "Crew" } as DocumentSummary,
      { id: "d2", module: "acme.cast", type: "cast", name: "Villagers" } as DocumentSummary,
    ]);
    show(<ExportScreen />);
    expect(
      await screen.findByText(
        "Characters is turned off in this project. Its documents (2) still go into the archive, as Parison's data only, and arrive with Characters turned off when the archive is imported.",
      ),
    ).toBeTruthy();
  });

  it("says in a sentence that a type without a format of its own goes out as Parison's data", async () => {
    api.getModules.mockResolvedValue([module({ documents: [{ name: "table", dataVersion: 1, formats: [] }] } as Partial<ModuleInfo>)]);
    show(<ExportScreen />);
    expect(await screen.findByText("Goes into the archive as Parison's data; this content has no other format.")).toBeTruthy();
    expect(screen.queryByRole("checkbox")).toBeNull();
  });

  it("names, in the modules' names, what the files are missing when a contribution failed", async () => {
    api.getModules.mockResolvedValue([
      module(),
      module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [], integrations: [{ module: "core.text", active: true, points: ["core.text/columns@1"] }] }),
    ]);
    api.exportProject.mockResolvedValue(archive([{ contributor: "acme.cast", host: "core.text", point: "core.text/columns@1" }]));
    URL.createObjectURL = vi.fn(() => "blob:archive");
    URL.revokeObjectURL = vi.fn();
    show(<ExportScreen />);
    await userEvent.click(await screen.findByRole("button", { name: /Download project archive/ }));
    expect(await screen.findByText("Downloaded, with parts missing.")).toBeTruthy();
    expect(screen.getByText("what Characters adds to Texts")).toBeTruthy();
    expect(screen.queryByText("The archive has been downloaded.")).toBeNull();
    expect(document.body.textContent).not.toMatch(/acme\.cast|columns@1/);
  });
});

describe("the formats that cannot write a document", () => {
  /** Why the YAML format refuses a table, as its module says. */
  const REASON = { text: "Game files need a source language; this table has none.", translations: { de: "Spieldateien brauchen eine Ausgangssprache; diese Tabelle hat keine." } };

  it("says beside the format, before the export, which documents it writes nothing for, why and what instead", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getExportRefusals.mockResolvedValue([
      { type: "core.text:table", format: "yaml", contributor: null, document: "d1", name: "Harbor", reason: REASON, instead: "csv" },
    ]);
    show(<ExportScreen />);
    const line = await screen.findByText("Writes nothing for Harbor: Game files need a source language; this table has none. Choose Spreadsheet (CSV) instead.");
    const yaml = screen.getByRole("checkbox", { name: /Game files \(YAML\)/ });
    expect(yaml.getAttribute("aria-describedby")).toBe(line.closest("[id]")?.id);
    expect(screen.queryByText(/server log/)).toBeNull();
    expect(document.body.textContent).not.toMatch(/core\.text:table|\bd1\b/);
  });

  it("names, after the export, the documents a format wrote nothing for, with the module's reason", async () => {
    api.getModules.mockResolvedValue([module()]);
    api.getDocuments.mockResolvedValue([
      { id: "d1", module: "core.text", type: "table", name: "Harbor" } as DocumentSummary,
      { id: "d2", module: "core.text", type: "table", name: "Isle" } as DocumentSummary,
    ]);
    api.exportProject.mockResolvedValue(archive([], [
      { type: "core.text:table", format: "yaml", count: 2, documents: ["d1", "d2"], reason: REASON, instead: "csv" },
    ]));
    URL.createObjectURL = vi.fn(() => "blob:archive");
    URL.revokeObjectURL = vi.fn();
    show(<ExportScreen />);
    await userEvent.click(await screen.findByRole("button", { name: /Download project archive/ }));
    expect(await screen.findByText("Downloaded, with parts missing.")).toBeTruthy();
    expect(screen.getByText("Game files (YAML) for Harbor and Isle: Game files need a source language; this table has none. Choose Spreadsheet (CSV) instead.")).toBeTruthy();
    expect(screen.queryByText(/server log/)).toBeNull();
  });

  it("reads the refused formats from the joined header values", () => {
    expect(refusedFormats(null)).toEqual([]);
    const first = "type=core.map%3Amap&format=glazz2d-world&contributor=core.glazz2d&count=3&documents=a+b&instead=tmx"
      + "&reason=Needs+an+orthogonal+map%2C+this+one+is+isometric.&reason.de=Braucht+eine+orthogonale+Karte.";
    const second = "type=core.map%3Amap&format=strict&count=1&documents=c&reason=Too+big.";
    expect(refusedFormats(`${first}, ${second}`)).toEqual([
      { type: "core.map:map", format: "glazz2d-world", count: 3, documents: ["a", "b"], instead: "tmx",
        reason: { text: "Needs an orthogonal map, this one is isometric.", translations: { de: "Braucht eine orthogonale Karte." } } },
      { type: "core.map:map", format: "strict", count: 1, documents: ["c"], instead: null, reason: { text: "Too big.", translations: {} } },
    ]);
  });
});

describe("the modules place and integrations", () => {
  it("says which installed modules a module adds to and is extended by, and keeps the ids in the details", async () => {
    api.getModules.mockResolvedValue([
      module({ extensionPoints: ["core.text/columns@1"] }),
      module({ id: "acme.cast", file: "cast.jar", displayName: "Characters", documents: [], integrations: [{ module: "core.text", active: true, points: ["core.text/columns@1"] }] }),
    ]);
    show(<ModulesScreen />, "OWNER", ["core.text", "acme.cast"]);
    expect(await screen.findByText("Adds to Texts")).toBeTruthy();
    expect(screen.getByText("Extended by Characters")).toBeTruthy();
    expect(screen.queryByText("core.text/columns@1")).toBeNull();
    await userEvent.click(screen.getAllByRole("button", { name: "Details" })[0] as HTMLElement);
    expect(screen.getByText("core.text/columns@1")).toBeTruthy();
  });
});

describe("the skipped contributions of an export", () => {
  it("reads each contribution once from the joined header values, with the module whose point it is", () => {
    expect(skippedContributions(null)).toEqual([]);
    expect(skippedContributions("")).toEqual([]);
    expect(skippedContributions("acme.cast core.text/columns@1, acme.faulty acme.maps/spawn-kinds@1, acme.cast core.text/columns@1")).toEqual([
      { contributor: "acme.cast", host: "core.text", point: "core.text/columns@1" },
      { contributor: "acme.faulty", host: "acme.maps", point: "acme.maps/spawn-kinds@1" },
    ]);
    expect(skippedContributions("broken")).toEqual([]);
  });
});
