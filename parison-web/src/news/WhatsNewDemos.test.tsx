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
 * Tests of live demos on the page of what's new: a highlight naming one of Parison's demos plays it in place of its
 * pictures, one card at a time, and a module's demo that cannot run here leaves the card its illustration.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import i18n from "i18next";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo, News, NewsEntry, Project } from "@/api/types";
import { forgetDemoFailures } from "@/components/demo/DemoPicture";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { forgetEntries } from "@/news/gate";
import { WhatsNewScreen } from "@/news/WhatsNew";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({ news: null as unknown }));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: (id: string) => Promise.resolve({ id, name: "Sonnenbach", role: "EDITOR", modules: ["acme.tilemap"] } as unknown as Project),
  getModules: () => Promise.resolve([{ file: "maps.jar", state: "ACTIVE", id: "acme.tilemap", displayName: "Maps" } as unknown as ModuleInfo]),
  getDocuments: () => Promise.resolve([]),
}));
vi.mock("@/api/releases", async (original) => ({
  ...(await original<object>()),
  getNews: () => Promise.resolve(api.news),
  markReleasesSeen: () => Promise.resolve(),
}));
vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "lina", displayName: "Lina", administrator: false }),
}));
vi.mock("@/modules/runtime/definitions", () => ({
  useModuleDefinitions: () => ({ definitions: new Map(), settled: true }),
}));
vi.mock("@/components/illustration/Illustration", () => ({
  Illustration: (props: { name: string; playing?: boolean }) => <span data-testid={`illustration-${props.name}`} data-playing={String(props.playing === true)} />,
}));

/**
 * Builds a highlight with an illustration and a demo.
 *
 * @param owner - `shell` or the module id
 * @param id - the entry id
 * @param demo - the demo's name
 * @returns the highlight
 */
function highlight(owner: string, id: string, demo: string): NewsEntry {
  return {
    owner,
    ownerName: owner === "shell" ? { text: "Parison", translations: {} } : { text: "Maps", translations: {} },
    version: "1.0.0",
    entry: {
      id,
      kind: "NEW",
      highlight: true,
      tier: "HIGHLIGHT",
      wide: false,
      title: { text: `Title ${id}`, translations: {} },
      text: { text: `Text ${id}`, translations: {} },
      illustration: { name: `${id}-picture`, url: `/api/v1/releases/${owner}/illustrations/${id}-picture`, scene: true },
      demo,
      audience: { activities: [], documentTypes: [], administrators: false, everyone: true },
      documentation: [],
    },
  };
}

beforeAll(() => {
  Object.defineProperty(HTMLElement.prototype, "clientWidth", { configurable: true, get: () => 300 });
});

afterAll(() => {
  delete (HTMLElement.prototype as { clientWidth?: number }).clientWidth;
});

beforeEach(async () => {
  forgetDemoFailures();
  api.news = {
    page: true,
    showPage: true,
    highlights: [highlight("shell", "activities", "choose-activities"), highlight("shell", "project", "first-project"), highlight("acme.tilemap", "fill", "fill-area")],
    more: 0,
    entries: [],
    owners: [],
  } satisfies News;
  await i18n.changeLanguage("en");
});

afterEach(() => {
  cleanup();
  clearResources();
  forgetEntries();
});

describe("live demos on the page of what's new", () => {
  it("plays Parison's demos in place of their pictures, the first card only, and keeps a module's illustration where its demo cannot run", async () => {
    render(
      <MemoryRouter initialEntries={["/projects/p1/whats-new"]}>
        <Routes>
          <Route path="/projects/:projectId/whats-new" element={<WhatsNewScreen />} />
        </Routes>
      </MemoryRouter>,
    );

    const cards = await screen.findAllByRole("article");
    await vi.waitFor(() => expect(cards[0]?.querySelector("[data-demo-player]")).not.toBeNull(), patience(1_000));
    await vi.waitFor(() => expect(cards[1]?.querySelector("[data-demo-player]")).not.toBeNull(), patience(1_000));
    expect(cards[0]?.querySelector("[data-demo-player]")?.getAttribute("data-playing")).toBe("true");
    expect(cards[1]?.querySelector("[data-demo-player]")?.getAttribute("data-playing")).toBe("false");
    expect(within(cards[0] as HTMLElement).queryByTestId("illustration-activities-picture")).toBeNull();
    // The map module is not loaded here: no demo of it runs, and its card keeps its scene, which does not play.
    expect(within(cards[2] as HTMLElement).getByTestId("illustration-fill-picture").getAttribute("data-playing")).toBe("false");
  });
});
