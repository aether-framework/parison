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
 * Tests of the second-factor rule in the Server settings: who must use one, the grace period, and saving both.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { Person, ServerSettings, ServerSettingsChange } from "@/api/admin";
import { invalidate } from "@/data/resource";
import "@/i18n/i18n";
import { affectedBy, graceHours, ServerSettingsScreen } from "@/routes/server/ServerSettings";

/**
 * Builds a person of the server.
 *
 * @param name - the display name; the login name is its lower case
 * @param changes - what differs from an active password account without a second factor
 * @returns the person
 */
function person(name: string, changes: Partial<Person> = {}): Person {
  return {
    username: name.toLowerCase(),
    displayName: name,
    email: null,
    administrator: false,
    state: "ACTIVE",
    createdAt: "2026-11-01T10:00:00Z",
    lastSignInAt: null,
    version: 0,
    signInMethods: [{ kind: "PASSWORD", id: "password", label: "Password" }],
    secondFactor: false,
    invitation: null,
    projects: [],
    throughGroups: [],
    ...changes,
  };
}

const api = vi.hoisted(() => ({
  settings: null as unknown as ServerSettings,
  people: [] as Person[],
  changeServerSettings: vi.fn<(change: ServerSettingsChange) => Promise<unknown>>(() => Promise.resolve({})),
}));

vi.mock("@/api/admin", () => ({
  adminKeys: { settings: "/api/v1/server/settings", signIn: "/api/v1/sign-in", people: "/api/v1/people" },
  getServerSettings: () => Promise.resolve(api.settings),
  getPeople: () => Promise.resolve(api.people),
  changeServerSettings: api.changeServerSettings,
  sendTestEmail: vi.fn(),
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "ben", displayName: "Ben", administrator: true }),
}));

afterEach(cleanup);

describe("the second-factor rule", () => {
  it("reads 0 to 720 whole hours and nothing else", () => {
    expect(graceHours("0")).toBe(0);
    expect(graceHours(" 48 ")).toBe(48);
    expect(graceHours("720")).toBe(720);
    expect(graceHours("721")).toBeNull();
    expect(graceHours("")).toBeNull();
  });

  it("saves who must use one and the grace period, and says what provider sign-ins use", async () => {
    api.settings = { publicUrl: "https://parison.example.com", email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "ADMINISTRATORS", gracePeriodHours: 48 } };
    invalidate("/api/v1/server/settings");
    render(<MemoryRouter><ServerSettingsScreen /></MemoryRouter>);
    expect(await screen.findByRole("heading", { name: "Second factor" })).toBeTruthy();
    expect(screen.getByText(/use the provider's second factor instead/)).toBeTruthy();
    const grace = screen.getByLabelText("Time to set it up, in hours") as HTMLInputElement;
    expect(grace.value).toBe("48");
    expect(screen.queryByText("Unsaved changes")).toBeNull();
    expect(screen.getByText("After 48 hours, signing in asks for the setup.")).toBeTruthy();
    await userEvent.clear(grace);
    await userEvent.type(grace, "0");
    expect(screen.getByText("From the next sign-in.")).toBeTruthy();
    expect(screen.getByText("Unsaved changes")).toBeTruthy();

    await userEvent.clear(grace);
    await userEvent.type(grace, "900");
    expect(screen.getByText("Enter 0 to 720 hours.")).toBeTruthy();
    const blocked = screen.getByRole("button", { name: "Save rule" }) as HTMLButtonElement;
    expect(blocked.disabled).toBe(true);
    expect(document.getElementById(blocked.getAttribute("aria-describedby") ?? "")?.textContent).toBe("Fix the time to set it up first.");

    await userEvent.clear(grace);
    await userEvent.type(grace, "24");
    await userEvent.click(screen.getByRole("button", { name: "Save rule" }));
    expect(api.changeServerSettings).toHaveBeenCalledWith({ secondFactor: { requiredFor: "ADMINISTRATORS", gracePeriodHours: 24 } });
  });

  it("counts only active password accounts without a second factor, and only administrators when the rule says so", () => {
    const people = [
      person("Ben", { administrator: true }),
      person("Aiko"),
      person("Cleo", { secondFactor: true }),
      person("Dana", { signInMethods: [{ kind: "PROVIDER", id: "keycloak", label: "Keycloak" }] }),
      person("Eli", { state: "INVITED", signInMethods: [] }),
      person("Finn", { state: "DISABLED" }),
    ];
    expect(affectedBy(people, "NOBODY")).toEqual([]);
    expect(affectedBy(people, "ADMINISTRATORS").map((one) => one.displayName)).toEqual(["Ben"]);
    expect(affectedBy(people, "EVERYONE").map((one) => one.displayName)).toEqual(["Aiko", "Ben"]);
  });

  it("names who a stricter rule asks before it is saved", async () => {
    api.settings = { publicUrl: null, email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } };
    api.people = [person("Aiko"), person("Ben", { administrator: true }), person("Cleo", { secondFactor: true })];
    invalidate("/api/v1/server/settings");
    invalidate("/api/v1/people");
    render(<MemoryRouter><ServerSettingsScreen /></MemoryRouter>);
    await screen.findByRole("heading", { name: "Second factor" });
    expect(screen.queryByText(/without a second factor/)).toBeNull();
    await userEvent.click(screen.getByRole("combobox", { name: "Required for" }));
    await userEvent.click(await screen.findByRole("option", { name: /^Everyone/ }));
    const line = await screen.findByText((_, element) => element?.tagName === "SPAN"
      && (element.textContent ?? "").startsWith("This asks 1 person without a second factor: Aiko."));
    expect(line.textContent).toBe("This asks 1 person without a second factor: Aiko. They have 48 hours from their next sign-in. "
      + "You have none yet either. Set yours up under Your account");
    expect(screen.getByRole("link", { name: "Set yours up under Your account" }).getAttribute("href")).toBe("/account");
    expect(screen.getByRole("link", { name: "Aiko" }).getAttribute("href")).toBe("/server/people?search=aiko");
  });

  it("tells the administrator alone that only they are asked", async () => {
    api.settings = { publicUrl: null, email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } };
    api.people = [person("Ben", { administrator: true }), person("Cleo", { secondFactor: true })];
    invalidate("/api/v1/server/settings");
    invalidate("/api/v1/people");
    render(<MemoryRouter><ServerSettingsScreen /></MemoryRouter>);
    await screen.findByRole("heading", { name: "Second factor" });
    await userEvent.click(screen.getByRole("combobox", { name: "Required for" }));
    await userEvent.click(await screen.findByRole("option", { name: /^Everyone/ }));
    expect(await screen.findByText(/This asks only you: you have no second factor yet\./)).toBeTruthy();
  });

  it("asks for no grace period while nobody must use one", async () => {
    api.settings = { publicUrl: null, email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } };
    invalidate("/api/v1/server/settings");
    render(<MemoryRouter><ServerSettingsScreen /></MemoryRouter>);
    await screen.findByRole("heading", { name: "Second factor" });
    expect(screen.queryByLabelText("Time to set it up, in hours")).toBeNull();
  });
});

describe("saving the settings", () => {
  it("marks each section with unsaved changes, and keeps what is typed in one when another is saved", async () => {
    api.settings = { publicUrl: "https://parison.example.com", email: null, localLogin: "EVERYONE", secondFactor: { requiredFor: "NOBODY", gracePeriodHours: 48 } };
    invalidate("/api/v1/server/settings");
    api.changeServerSettings.mockImplementationOnce((change) => {
      api.settings = { ...api.settings, publicUrl: change.publicUrl ?? null };
      return Promise.resolve(api.settings);
    });
    render(<MemoryRouter><ServerSettingsScreen /></MemoryRouter>);
    const address = await screen.findByDisplayValue("https://parison.example.com") as HTMLInputElement;
    expect(screen.queryByText("Unsaved changes")).toBeNull();
    await userEvent.type(screen.getByLabelText("SMTP server"), "smtp.example.com");
    await userEvent.tripleClick(address);
    await userEvent.keyboard("https://studio.example.com");
    expect(screen.getAllByText("Unsaved changes")).toHaveLength(2);

    await userEvent.click(screen.getByRole("button", { name: "Save the address" }));

    expect(api.changeServerSettings).toHaveBeenCalledWith({ publicUrl: "https://studio.example.com" });
    expect(await screen.findByDisplayValue("https://studio.example.com")).toBeTruthy();
    expect((screen.getByLabelText("SMTP server") as HTMLInputElement).value).toBe("smtp.example.com");
    expect(screen.getAllByText("Unsaved changes")).toHaveLength(1);
  });
});
