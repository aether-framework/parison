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
 * Tests of Server → Modules with Parison and a fake map module that is not Translation: what needs an administrator
 * first and marking it done, the changes of the last restart, converted data, security changes, and modules that
 * failed or warn.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo, ReleaseEntry, ServerModules } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ServerModulesScreen } from "@/routes/server/Modules";
import { SERVER_PLACES } from "@/routes/server/places";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  view: null as unknown,
  reads: 0,
  done: [] as string[][],
  failDone: false,
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getModules: () => Promise.resolve([{ file: "maps.jar", state: "ACTIVE", id: "acme.tilemap", displayName: { text: "Maps", translations: {} } } as unknown as ModuleInfo]),
}));
vi.mock("@/api/releases", async (original) => ({
  ...(await original<object>()),
  getServerModules: () => {
    api.reads++;
    return Promise.resolve(api.view);
  },
  markActionDone: (owner: string, version: string, entry: string) => {
    api.done.push([owner, version, entry]);
    return api.failDone ? Promise.reject(new Error("The server could not mark it done.")) : Promise.resolve();
  },
}));

/**
 * Builds an entry.
 *
 * @param id - the id, also its sentence
 * @param changes - what differs from a new entry
 * @returns the entry
 */
function entry(id: string, changes: Partial<ReleaseEntry> = {}): ReleaseEntry {
  return { id, kind: "NEW", highlight: false, tier: changes.highlight === true ? "HIGHLIGHT" : "ENTRY", wide: false, text: { text: id, translations: {} }, audience: { activities: [], documentTypes: [], administrators: true, everyone: false }, documentation: [], ...changes };
}

/** Maps' name. */
const MAPS = { text: "Maps", translations: {} };

/** The view after Maps was updated and a tile module failed. */
const VIEW: ServerModules = {
  startedAt: "2026-11-28T08:00:00Z",
  changes: [
    { owner: "shell", name: { text: "Parison", translations: {} }, from: "0.3.0", to: "0.4.0", kind: "UPDATED" },
    { owner: "acme.tilemap", name: MAPS, from: "0.3.0", to: "0.2.5", kind: "DOWNGRADED" },
    { owner: "acme.quests", name: { text: "Quests", translations: {} }, from: "1.0.0", to: null, kind: "REMOVED" },
  ],
  owners: [
    { owner: "shell", name: { text: "Parison", translations: {} }, state: "ACTIVE", version: "0.4.0", since: "2026-11-28T08:00:00Z", previous: "0.3.0", problems: [], warnings: [], untranslated: [] },
    { owner: "acme.tilemap", name: MAPS, state: "ACTIVE", version: "0.2.5", since: "2026-11-28T08:00:00Z", previous: "0.3.0", problems: [], warnings: ["Release 0.2.5 was left out: it has no entries."], untranslated: [{ text: { text: "Tiles load faster.", translations: { de: "Kacheln laden schneller." } }, languages: ["ja"] }, { text: { text: "No crash on save.", translations: {} }, languages: ["de", "ja"] }] },
    { owner: "acme.tiles", name: { text: "Tiles", translations: {} }, state: "FAILED", version: "1.2.0", since: null, previous: null, problems: ["The module needs Parison 0.5."], warnings: [], untranslated: [] },
  ],
  actions: [
    { owner: "acme.tilemap", ownerName: MAPS, version: "0.3.0", entry: entry("Update the import script of your engine.", { kind: "ACTION_NEEDED", documentation: [{ url: "https://maps.example.com/import", host: "maps.example.com" }] }), done: null },
    { owner: "shell", ownerName: { text: "Parison", translations: {} }, version: "0.4.0", entry: entry("Set the public address.", { kind: "ACTION_NEEDED" }), done: { by: { username: "erik", displayName: "Erik" }, at: "2026-11-28T09:00:00Z" } },
  ],
  security: [{ owner: "shell", ownerName: { text: "Parison", translations: {} }, version: "0.4.0", entry: entry("Sessions end after a password change.", { kind: "SECURITY" }) }],
  dataNotes: [{ owner: "acme.tilemap", ownerName: MAPS, documentType: "map", documentTypeName: { text: "Map", translations: {} }, previousDataVersion: 2, dataVersion: 3, documentsToUpgrade: 12 }],
};

beforeEach(() => {
  api.view = VIEW;
  api.reads = 0;
  api.done = [];
  api.failDone = false;
});

afterEach(() => {
  cleanup();
  clearResources();
});

/**
 * Shows the page.
 *
 * @returns the rendered page
 */
function show(): ReturnType<typeof render> {
  return render(
    <MemoryRouter>
      <ServerModulesScreen />
    </MemoryRouter>,
  );
}

describe("Server → Modules", () => {
  it("is a place of the Server area", () => {
    expect(SERVER_PLACES.map((place) => place.path)).toContain("modules");
  });

  it("puts what needs an administrator first, with the done ones folded away, and marks one done", async () => {
    show();
    const headings = await screen.findAllByRole("heading", { level: 2 });
    expect(headings.map((heading) => heading.textContent)).toEqual(["Needs you1", "Since the last restart", "Converted data", "Security", "Installed3"]);
    const needs = screen.getByRole("region", { name: /^Needs you/ });
    const open = within(needs).getByText("Update the import script of your engine.").closest("li") as HTMLElement;
    expect(within(open).getByText("Action needed")).toBeTruthy();
    expect(within(open).getByRole("link", { name: /Docs on maps\.example\.com/ }).getAttribute("rel")).toBe("noopener noreferrer");
    const earlier = within(needs).getByText("Done earlier (1)").closest("details") as HTMLDetailsElement;
    expect(earlier.open).toBe(false);
    expect(within(earlier).getByText(/Marked done by Erik/)).toBeTruthy();
    expect(within(earlier).queryByRole("button", { name: "Mark done" })).toBeNull();
    // A step that is done needs nobody: its kind is no longer in the amber.
    expect(within(earlier).getByText("Action needed").className).toContain("text-text-secondary");
    expect(within(open).getByText("Action needed").className).toContain("text-state-outdated-text");

    const reads = api.reads;
    await userEvent.click(within(open).getByRole("button", { name: "Mark done" }));
    expect(api.done).toEqual([["acme.tilemap", "0.3.0", "Update the import script of your engine."]]);
    await vi.waitFor(() => expect(api.reads).toBe(reads + 1), patience(1_000));
    // The focus goes on within the steps, never back to the start of the page.
    await vi.waitFor(() => expect(needs.contains(document.activeElement) && document.activeElement !== document.body).toBe(true), patience(1_000));
  });

  it("keeps the step open with the reason when marking it done fails", async () => {
    api.failDone = true;
    show();
    await userEvent.click(await screen.findByRole("button", { name: "Mark done" }));
    expect(await screen.findByText(/could not mark it done/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "Mark done" })).toBeTruthy();
  });

  it("says what the last restart changed, the converted data and every security change", async () => {
    show();
    const restart = await screen.findByRole("region", { name: "Since the last restart" });
    expect(within(restart).getByText("updated from 0.3.0 to 0.4.0")).toBeTruthy();
    expect(within(restart).getByText("went back from 0.3.0 to 0.2.5")).toBeTruthy();
    expect(within(restart).getByText("removed; it ran version 1.0.0")).toBeTruthy();
    expect(within(restart).getAllByRole("link", { name: /^What's new in / }).map((link) => link.getAttribute("href"))).toEqual(["/whats-new/shell", "/whats-new/acme.tilemap"]);
    expect(screen.getByText("12 documents are converted to data version 3 when they are opened.")).toBeTruthy();
    const security = screen.getByRole("region", { name: "Security" });
    expect(within(security).getByText("Sessions end after a password change.")).toBeTruthy();
  });

  it("lists the modules with their versions, the failed one with its reason, warnings and untranslated texts", async () => {
    show();
    const installed = await screen.findByRole("region", { name: /^Installed/ });
    const tiles = within(installed).getByText("Tiles").closest("li") as HTMLElement;
    expect(within(tiles).getByText("Failed to load")).toBeTruthy();
    expect(within(tiles).getByText("The module needs Parison 0.5.")).toBeTruthy();
    const maps = within(installed).getByText("Maps").closest("li") as HTMLElement;
    expect(within(maps).getByText("Release 0.2.5 was left out: it has no entries.")).toBeTruthy();
    expect(within(maps).getByText("2 release texts without a translation")).toBeTruthy();
    // Each is named by its own words and the languages it lacks, in the reader's language, never by ids.
    expect(within(maps).getByText("“Tiles load faster.”").parentElement?.textContent).toBe("“Tiles load faster.” has no Japanese text.");
    expect(within(maps).getByText("“No crash on save.”").parentElement?.textContent).toBe("“No crash on save.” has no German and Japanese text.");
    expect(within(maps).getByText("Before, it was 0.3.0.", { exact: false })).toBeTruthy();
  });

  it("says when the last restart changed nothing and leaves out what is empty", async () => {
    api.view = { ...VIEW, changes: [], actions: [], security: [], dataNotes: [] };
    show();
    expect(await screen.findByText("The last restart changed nothing: the same versions run as before.")).toBeTruthy();
    expect(screen.queryByRole("region", { name: /Needs you/ })).toBeNull();
    expect(screen.queryByRole("region", { name: "Security" })).toBeNull();
  });
});
