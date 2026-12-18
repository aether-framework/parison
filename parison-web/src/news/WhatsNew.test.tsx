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
 * Tests of the page of what's new with Parison and a fake map module that is not Translation: the cards in the
 * server's order with Parison's mark, the screenshot the person's language and theme pick, the illustration when there
 * is none, one scene playing, the links' attributes, where "Show me" leads, recording the news as heard once, and the
 * ways on.
 *
 * @packageDocumentation
 */

import { act, cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import i18n from "i18next";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { DocumentSummary, ModuleInfo, News, NewsEntry, Project, ReleaseEntry } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { forgetEntries } from "@/news/gate";
import { WhatsNewScreen } from "@/news/WhatsNew";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  news: null as unknown,
  seen: [] as unknown[],
  how: [] as unknown[],
  administrator: false,
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: (id: string) => Promise.resolve({ id, name: "Sonnenbach", role: "EDITOR", modules: ["acme.tilemap"] } as unknown as Project),
  getModules: () => Promise.resolve([MAPS]),
  getDocuments: () => Promise.resolve([{ id: "d7", module: "acme.tilemap", type: "map", name: "Harbor", updatedAt: "2026-11-20T10:00:00Z" } as DocumentSummary]),
}));
vi.mock("@/api/releases", async (original) => ({
  ...(await original<object>()),
  getNews: () => Promise.resolve(api.news),
  markReleasesSeen: (project: unknown, owners: unknown, highlights: unknown) => {
    api.seen.push(owners);
    api.how.push({ project, highlights });
    return Promise.resolve();
  },
}));
vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "lina", displayName: "Lina", administrator: api.administrator }),
}));
vi.mock("@/modules/runtime/definitions", () => ({
  useModuleDefinitions: () => ({
    definitions: new Map([["acme.tilemap", { id: "acme.tilemap", views: [], contributions: [{ slot: "shell/places@1", id: "palettes", value: {} }] }]]),
    settled: true,
  }),
}));
vi.mock("@/components/illustration/Illustration", () => ({
  Illustration: (props: { name: string; playing?: boolean; color: string }) => (
    <span data-testid={`illustration-${props.name}`} data-playing={String(props.playing === true)} data-color={props.color} />
  ),
}));

/** The fake map module as the server lists it. */
const MAPS = { file: "maps.jar", state: "ACTIVE", id: "acme.tilemap", displayName: { text: "Maps", translations: {} } } as unknown as ModuleInfo;

/** Whom an entry concerns, for entries where it does not matter. */
const AUDIENCE = { activities: [], documentTypes: [], administrators: false, everyone: true };

/**
 * Builds a highlight.
 *
 * @param owner - `shell` or the module id
 * @param id - the entry id
 * @param changes - what differs from a highlight with a title and a sentence only
 * @returns the highlight as the news lists it
 */
function highlight(owner: string, id: string, changes: Partial<ReleaseEntry> = {}): NewsEntry {
  return {
    owner,
    ownerName: owner === "shell" ? { text: "Parison", translations: {} } : { text: "Maps", translations: { de: "Karten" } },
    version: owner === "shell" ? "0.4.0" : "0.3.0",
    entry: {
      id,
      kind: "NEW",
      highlight: true,
      tier: "HIGHLIGHT",
      wide: false,
      title: { text: `Title ${id}`, translations: { de: `Titel ${id}` } },
      text: { text: `Text ${id}`, translations: {} },
      audience: AUDIENCE,
      documentation: [],
      ...changes,
    },
  };
}

/** A screenshot with an English and a German variant, each light and dark. */
const SCREENSHOT = {
  name: "sign-in",
  alt: { text: "The sign-in page with two providers", translations: {} },
  width: 1600,
  height: 1000,
  variants: [
    { language: null, theme: "light", url: "/api/v1/releases/shell/screenshots/sign-in.png?v=a1", mediaType: "image/png" },
    { language: null, theme: "dark", url: "/api/v1/releases/shell/screenshots/sign-in.dark.png?v=a2", mediaType: "image/png" },
    { language: "de", theme: "light", url: "/api/v1/releases/shell/screenshots/sign-in.de.png?v=a3", mediaType: "image/png" },
    { language: "de", theme: "dark", url: "/api/v1/releases/shell/screenshots/sign-in.de.dark.png?v=a4", mediaType: "image/png" },
  ],
} as const;

/** News of Parison and the map module. */
const NEWS: News = {
  page: true,
  showPage: true,
  highlights: [
    highlight("shell", "providers", {
      screenshot: SCREENSHOT,
      opens: { kind: "parisonPlace", name: "server-sign-in" },
      documentation: [{ url: "https://docs.example.com/sign-in", host: "docs.example.com" }],
    }),
    highlight("acme.tilemap", "bulk", {
      illustration: { name: "bulk-paint", url: "/api/v1/modules/acme.tilemap/illustrations/bulk-paint", scene: true },
      opens: { kind: "documentType", name: "map" },
    }),
    highlight("acme.tilemap", "palettes", {
      kind: "IMPROVED",
      illustration: { name: "palettes", url: "/api/v1/modules/acme.tilemap/illustrations/palettes", scene: true },
      opens: { kind: "place", name: "palettes" },
    }),
  ],
  more: 2,
  entries: [],
  owners: [
    { owner: "shell", name: { text: "Parison", translations: {} }, seen: "0.3.0", upTo: "0.4.0" },
    { owner: "acme.tilemap", name: { text: "Maps", translations: { de: "Karten" } }, seen: "0.2.0", upTo: "0.3.0" },
  ],
};

beforeEach(async () => {
  api.news = NEWS;
  api.seen = [];
  api.how = [];
  api.administrator = false;
  document.documentElement.classList.remove("dark");
  await i18n.changeLanguage("en");
});

afterEach(() => {
  cleanup();
  clearResources();
  forgetEntries();
});

/**
 * Shows the page of project `p1`, with the places it may lead to.
 *
 * @returns the rendered page
 */
function show(): ReturnType<typeof render> {
  return render(
    <MemoryRouter initialEntries={["/projects/p1/whats-new"]}>
      <Routes>
        <Route path="/projects/:projectId/whats-new" element={<WhatsNewScreen />} />
        <Route path="/projects/:projectId" element={<p>Start page</p>} />
        <Route path="/projects/:projectId/documents/:documentId" element={<p>Document page</p>} />
        <Route path="/projects/:projectId/places/:module/:place" element={<p>Place page</p>} />
        <Route path="/whats-new" element={<p>Changelog page</p>} />
        <Route path="/server/sign-in" element={<p>Sign-in page</p>} />
        <Route path="/server/modules" element={<p>Server modules page</p>} />
        <Route path="/projects/:projectId/languages" element={<p>Languages page</p>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("the page of what's new", () => {
  it("shows the highlights as cards in the server's order, Parison first with its mark, and records them as heard once", async () => {
    show();
    expect(await screen.findByRole("heading", { level: 1, name: "New for your work" })).toBeTruthy();
    const cards = screen.getAllByRole("article");
    expect(cards.map((card) => within(card).getByRole("heading").textContent)).toEqual(["Title providers", "Title bulk", "Title palettes"]);
    expect(within(cards[0] as HTMLElement).getByText("Parison")).toBeTruthy();
    expect((cards[0] as HTMLElement).querySelector("img[aria-hidden]")).toBeTruthy();
    expect(within(cards[1] as HTMLElement).getByText("Maps")).toBeTruthy();
    expect(screen.getByText(/Parison and Maps changed since your last visit/)).toBeTruthy();
    expect(screen.getByText(/2 more changes are in the full list/)).toBeTruthy();
    await vi.waitFor(() => expect(api.seen).toEqual([[...NEWS.owners]]), patience(1_000));
    expect(api.how).toEqual([{ project: "p1", highlights: true }]);
    // The page keeps what it read, though the server's news is now empty.
    expect(screen.getAllByRole("article")).toHaveLength(3);
  });

  it("shows the first highlight across the page, and leads every card to its whole story in the changelog", async () => {
    show();
    const cards = await screen.findAllByRole("article");
    expect((cards[0] as HTMLElement).className).toContain("sm:col-span-2");
    expect(within(cards[0] as HTMLElement).getByRole("heading", { level: 2 }).className).toContain("text-feature");
    const story = within(cards[1] as HTMLElement).getByRole("link", { name: "Read the whole story: Title bulk" });
    expect(story.getAttribute("href")).toBe("/whats-new/acme.tilemap?project=p1#story-acme.tilemap-bulk");
  });

  it("says on every card what kind of change it is, as an icon and a word", async () => {
    show();
    const cards = await screen.findAllByRole("article");
    expect(within(cards[0] as HTMLElement).getByText("New")).toBeTruthy();
    expect(within(cards[2] as HTMLElement).getByText("Improved")).toBeTruthy();
    expect(within(cards[2] as HTMLElement).getByText("Improved").querySelector("svg[aria-hidden]")).toBeTruthy();
  });

  it("shows a screenshot in 16:10 with its translated alternative text, loaded lazily, in the person's language and theme", async () => {
    show();
    const image = (await screen.findByAltText("The sign-in page with two providers")) as HTMLImageElement;
    expect(image.getAttribute("src")).toBe("/api/v1/releases/shell/screenshots/sign-in.png?v=a1");
    expect(image.getAttribute("loading")).toBe("lazy");
    expect(image.getAttribute("width")).toBe("1600");
    expect(image.getAttribute("height")).toBe("1000");
    expect(image.getAttribute("lang")).toBeNull();
    cleanup();
    clearResources();

    document.documentElement.classList.add("dark");
    await act(() => i18n.changeLanguage("de"));
    show();
    const german = (await screen.findByAltText("The sign-in page with two providers")) as HTMLImageElement;
    expect(german.getAttribute("src")).toBe("/api/v1/releases/shell/screenshots/sign-in.de.dark.png?v=a4");
    expect(german.getAttribute("lang")).toBe("en");
    // A translated title is not marked; an untranslated sentence is.
    expect(screen.getByRole("heading", { name: "Titel providers" }).getAttribute("lang")).toBeNull();
    expect(screen.getByText("Text providers").getAttribute("lang")).toBe("en");
    expect(screen.getAllByText("Karten")).toHaveLength(2);
  });

  it("falls back to the illustration in the owner's color and plays one scene at a time", async () => {
    show();
    const bulk = await screen.findByTestId("illustration-bulk-paint");
    const palettes = screen.getByTestId("illustration-palettes");
    expect(bulk.dataset["color"]).toBe("var(--identity-1)");
    expect(bulk.dataset["playing"]).toBe("true");
    expect(palettes.dataset["playing"]).toBe("false");
    await userEvent.hover(palettes.closest("article") as HTMLElement);
    expect(screen.getByTestId("illustration-bulk-paint").dataset["playing"]).toBe("false");
    expect(screen.getByTestId("illustration-palettes").dataset["playing"]).toBe("true");
  });

  it("opens documentation in a new tab without a referrer and names its host", async () => {
    show();
    const link = await screen.findByRole("link", { name: /Docs on docs\.example\.com/ });
    expect(link.getAttribute("href")).toBe("https://docs.example.com/sign-in");
    expect(link.getAttribute("target")).toBe("_blank");
    expect(link.getAttribute("rel")).toBe("noopener noreferrer");
    expect(link.textContent).toContain("(opens in a new tab)");
    // A screen reader hears which change the documentation is about before where it leads.
    expect(link.textContent).toBe("Title providers: Docs on docs.example.com(opens in a new tab)");
  });

  it("leads Show me to the document of the type, to the module's place, and to a server place only for administrators", async () => {
    show();
    const cards = await screen.findAllByRole("article");
    expect(within(cards[0] as HTMLElement).queryByRole("link", { name: /^Show me/ })).toBeNull();
    expect(await within(cards[1] as HTMLElement).findByRole("link", { name: /^Show me/ })).toHaveProperty("pathname", "/projects/p1/documents/d7");
    expect(within(cards[2] as HTMLElement).getByRole("link", { name: /^Show me/ })).toHaveProperty("pathname", "/projects/p1/places/acme.tilemap/palettes");
    await userEvent.click(within(cards[2] as HTMLElement).getByRole("link", { name: /^Show me/ }));
    expect(screen.getByText("Place page")).toBeTruthy();
    cleanup();
    clearResources();

    api.administrator = true;
    show();
    const first = (await screen.findAllByRole("article"))[0] as HTMLElement;
    await userEvent.click(within(first).getByRole("link", { name: /^Show me/ }));
    expect(screen.getByText("Sign-in page")).toBeTruthy();
  });

  it("leads a module's Show me to Parison's own places, a server place only for administrators", async () => {
    api.news = {
      ...NEWS,
      highlights: [
        highlight("acme.tilemap", "languages", { opens: { kind: "parisonPlace", name: "project-languages" } }),
        highlight("acme.tilemap", "server", { opens: { kind: "parisonPlace", name: "server-modules" } }),
      ],
      owners: NEWS.owners.slice(1),
    };
    show();
    const cards = await screen.findAllByRole("article");
    expect(within(cards[0] as HTMLElement).getByRole("link", { name: /^Show me/ })).toHaveProperty("pathname", "/projects/p1/languages");
    expect(within(cards[1] as HTMLElement).queryByRole("link", { name: /^Show me/ })).toBeNull();
    await userEvent.click(within(cards[0] as HTMLElement).getByRole("link", { name: /^Show me/ }));
    expect(screen.getByText("Languages page")).toBeTruthy();
    cleanup();
    clearResources();

    api.administrator = true;
    show();
    const server = (await screen.findAllByRole("article"))[1] as HTMLElement;
    await userEvent.click(within(server).getByRole("link", { name: /^Show me/ }));
    expect(screen.getByText("Server modules page")).toBeTruthy();
  });

  it("continues to the project with its one filled action, or shows all changes", async () => {
    show();
    await userEvent.click(await screen.findByRole("button", { name: "Continue to Sonnenbach" }));
    expect(screen.getByText("Start page")).toBeTruthy();
    cleanup();
    clearResources();

    show();
    // Showing all changes leads somewhere, so it is a link the browser can open in a tab of its own, not a button.
    expect(screen.queryByRole("button", { name: "All changes" })).toBeNull();
    const all = await screen.findByRole("link", { name: "All changes" });
    expect(all.getAttribute("href")).toBe("/whats-new?project=p1");
    await userEvent.click(all);
    expect(screen.getByText("Changelog page")).toBeTruthy();
  });

  it("sends a person with nothing to show on to the project and records nothing", async () => {
    api.news = { ...NEWS, page: false, highlights: [], owners: [] };
    show();
    expect(await screen.findByText("Start page")).toBeTruthy();
    expect(api.seen).toEqual([]);
  });
});
