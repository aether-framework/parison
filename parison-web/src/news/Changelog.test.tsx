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
 * Tests of the changelog, the start page's line and the switch under Your account, with Parison and a fake map module
 * that is not Translation: owners in order, versions with their kinds, what concerns others folded away, the filter
 * and its addresses, recording as heard only for a project, the quiet line, and turning the page off.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { ModuleInfo, News, Project, Release, ReleaseEntry, ReleaseOwner } from "@/api/types";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { ChangelogScreen } from "@/news/Changelog";
import { forgetEntries } from "@/news/gate";
import { NewsLine } from "@/news/NewsLine";
import { WhatsNewSection } from "@/routes/account/YourAccount";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  changelogFor: [] as (string | undefined)[],
  news: null as unknown,
  seen: [] as unknown[],
  how: [] as unknown[],
  showPage: true,
  settings: [] as boolean[],
  role: "ADMIN",
  administrator: false,
  changelog: null as unknown,
  newsReads: 0,
}));

vi.mock("@/session/session", () => ({
  useUser: () => ({ username: "mara", displayName: "Mara", administrator: api.administrator }),
}));

vi.mock("@/api/parison", async (original) => ({
  ...(await original<object>()),
  getProject: (id: string) => Promise.resolve({ id, name: "Sonnenbach", role: api.role, modules: ["acme.tilemap"] } as unknown as Project),
  getModules: () => Promise.resolve([{ file: "maps.jar", state: "ACTIVE", id: "acme.tilemap", displayName: { text: "Maps", translations: {} } } as unknown as ModuleInfo]),
}));
vi.mock("@/api/releases", async (original) => ({
  ...(await original<object>()),
  getChangelog: (project?: string) => {
    api.changelogFor.push(project);
    return Promise.resolve((api.changelog as ReleaseOwner[] | null) ?? CHANGELOG);
  },
  getNews: () => {
    api.newsReads += 1;
    return Promise.resolve(api.news);
  },
  markReleasesSeen: (project: unknown, owners: unknown, highlights: unknown) => {
    api.seen.push(owners);
    // What was recorded as heard is no news any more, as on the server.
    api.news = { ...(api.news as News), highlights: [], entries: [], owners: [] };
    api.how.push({ project, highlights });
    return Promise.resolve();
  },
  getWhatsNewSetting: () => Promise.resolve({ showPage: api.showPage }),
  setWhatsNewSetting: (showPage: boolean) => {
    api.settings.push(showPage);
    return Promise.resolve({ showPage });
  },
}));

/** Whom an entry concerns, for entries where it does not matter. */
const AUDIENCE = { activities: [], documentTypes: [], administrators: false, everyone: false };

/**
 * Builds an entry.
 *
 * @param id - the id, also its sentence
 * @param changes - what differs from a new entry
 * @returns the entry
 */
function entry(id: string, changes: Partial<ReleaseEntry> = {}): ReleaseEntry {
  const merged = { id, kind: "NEW" as const, highlight: false, wide: false, text: { text: id, translations: {} }, audience: AUDIENCE, documentation: [], ...changes };
  return { tier: merged.highlight ? "HIGHLIGHT" : "ENTRY", ...merged };
}

/** Parison's and the map module's changelogs. */
const CHANGELOG: ReleaseOwner[] = [
  {
    owner: "shell",
    name: { text: "Parison", translations: {} },
    version: "0.4.0",
    previous: "0.3.0",
    since: "2026-11-27T09:00:00Z",
    areas: [],
    releases: [{ version: "0.4.0", date: "2026-11-27", patch: false, highlights: [], entries: [entry("Sign in with your company's account.", { concernsYou: true })] }],
  },
  {
    owner: "acme.tilemap",
    name: { text: "Maps", translations: {} },
    version: "0.3.1",
    previous: "0.2.0",
    since: null,
    areas: [],
    releases: [
      {
        version: "0.3.1",
        date: null,
        patch: true,
        highlights: [],
        entries: [entry("A crash when painting is fixed.", { kind: "FIXED", concernsYou: true })],
      },
      {
        version: "0.3.0",
        date: "2026-11-20",
        patch: false,
        highlights: [entry("bulk", { highlight: true, title: { text: "Paint several tiles", translations: {} }, text: { text: "Select tiles and paint them at once.", translations: {} }, concernsYou: true })],
        entries: [
          entry("The map export writes a new file layout; update your import script.", { kind: "ACTION_NEEDED", concernsYou: false, documentation: [{ url: "https://maps.example.com/export", host: "maps.example.com" }] }),
          entry("Tilesets keep their names.", { kind: "CHANGED", concernsYou: false }),
          entry("Uploads check the file type.", { kind: "SECURITY", concernsYou: true }),
        ],
      },
    ],
  },
];

/** News of both owners. */
const NEWS: News = {
  page: false,
  showPage: true,
  highlights: [],
  more: 0,
  entries: [{ owner: "acme.tilemap", ownerName: { text: "Maps", translations: {} }, version: "0.3.1", entry: entry("A crash when painting is fixed.", { kind: "FIXED" }) }],
  owners: [
    { owner: "shell", name: { text: "Parison", translations: {} }, seen: "0.3.0", upTo: "0.4.0" },
    { owner: "acme.tilemap", name: { text: "Maps", translations: {} }, seen: "0.2.0", upTo: "0.3.1" },
  ],
};

beforeEach(() => {
  api.changelogFor = [];
  api.news = NEWS;
  api.seen = [];
  api.role = "ADMIN";
  api.administrator = false;
  api.how = [];
  api.showPage = true;
  api.settings = [];
  api.changelog = null;
  api.newsReads = 0;
});

afterEach(() => {
  cleanup();
  clearResources();
  forgetEntries();
});

/**
 * Shows the changelog at an address.
 *
 * @param address - the path and query
 * @returns the rendered page
 */
function show(address: string): ReturnType<typeof render> {
  return render(
    <MemoryRouter initialEntries={[address]}>
      <Routes>
        <Route path="/whats-new" element={<ChangelogScreen />} />
        <Route path="/whats-new/:owner" element={<ChangelogScreen />} />
      </Routes>
    </MemoryRouter>,
  );
}

describe("the changelog", () => {
  it("lists Parison first, then the modules, each version with its changes by kind, and what needs action and security first", async () => {
    show("/whats-new");
    const owners = await screen.findAllByRole("heading", { level: 2 });
    expect(owners.map((heading) => heading.textContent)).toEqual(["Parison", "Maps"]);
    expect(screen.getByText("Version 0.4.0 has been running on this server since November 27, 2026. Before, it was 0.3.0.")).toBeTruthy();
    const versions = screen.getAllByRole("heading", { level: 3 }).map((heading) => heading.textContent);
    expect(versions).toEqual(["Version 0.4.0November 27, 2026", "Version 0.3.1", "Version 0.3.0November 20, 2026"]);
    const release = screen.getByRole("article", { name: /Version 0\.3\.0/ });
    const kinds = within(release).getAllByText(/^(New|Changed|Security|Action needed|Fixed|Improved)$/).map((word) => word.textContent);
    expect(kinds).toEqual(["Action needed", "Security", "New", "Changed"]);
    expect(within(release).getByText("Paint several tiles")).toBeTruthy();
    expect(within(release).getByText("Action needed").closest("span")?.className).toContain("text-state-outdated-text");
    // Without a project nothing is folded away and nothing is recorded as heard.
    expect(within(release).queryByText(/Also in this version/)).toBeNull();
    expect(api.changelogFor).toEqual([undefined]);
    expect(api.seen).toEqual([]);
  });

  it("folds what does not concern the person in a project under Also in this version and records the news as heard", async () => {
    show("/whats-new?project=p1");
    const release = await screen.findByRole("article", { name: /Version 0\.3\.0/ });
    expect(api.changelogFor).toEqual(["p1"]);
    const also = within(release).getByText("Also in this version: 1 change");
    const folded = also.closest("details") as HTMLDetailsElement;
    expect(folded.open).toBe(false);
    // The fold opens from its own chevron, never the browser's triangle.
    const summary = also.closest("summary") as HTMLElement;
    expect(summary.className).toContain("list-none");
    expect(summary.querySelector("svg[aria-hidden]")).toBeTruthy();
    expect(within(folded).getByText("Tilesets keep their names.")).toBeTruthy();
    // What needs action is never folded away, though it concerns the administrators.
    expect(within(release).getByText("The map export writes a new file layout; update your import script.").closest("details")).toBeNull();
    expect(within(release).getByText("Uploads check the file type.").closest("details")).toBeNull();
    const link = within(release).getByRole("link", { name: /Docs on maps\.example\.com/ });
    expect(link.getAttribute("rel")).toBe("noopener noreferrer");
    expect(link.getAttribute("target")).toBe("_blank");
    expect(screen.getByText(/with what concerns your work in Sonnenbach first/)).toBeTruthy();
    expect((await screen.findByRole("link", { name: "Back to Sonnenbach" })).getAttribute("href")).toBe("/projects/p1");
    await vi.waitFor(() => expect(api.seen).toEqual([NEWS.owners]), patience(1_000));
    expect(api.how).toEqual([{ project: "p1", highlights: false }]);
  });

  it("folds what the administrators must do away from an editor, quietly, without the amber of a step to take", async () => {
    api.role = "EDITOR";
    show("/whats-new?project=p1");
    const release = await screen.findByRole("article", { name: /Version 0\.3\.0/ });
    const step = within(release).getByText("The map export writes a new file layout; update your import script.");
    const folded = step.closest("details") as HTMLDetailsElement;
    expect(folded).toBeTruthy();
    const label = within(folded).getByText("Action needed");
    expect(label.className).toContain("text-text-secondary");
    expect(label.className).not.toContain("outdated");
  });

  it("marks the versions newer than what the person had heard, and keeps the marks once the news is recorded as heard", async () => {
    api.news = { ...NEWS, owners: [NEWS.owners[0], { ...NEWS.owners[1], seen: "0.3.0" }] };
    show("/whats-new?project=p1");
    await screen.findByRole("article", { name: /Version 0\.3\.0/ });
    const marked = (): string[] =>
      screen
        .getAllByRole("heading", { level: 3 })
        .filter((heading) => heading.textContent?.includes("New since your visit") === true)
        .map((heading) => heading.querySelector("span")?.textContent ?? "");
    await vi.waitFor(() => expect(marked()).toEqual(["Version 0.4.0", "Version 0.3.1"]), patience(1_000));
    // The server has nothing left to tell once the page recorded it; the marks stay while the page is open.
    await vi.waitFor(() => expect(api.newsReads).toBeGreaterThanOrEqual(2), patience(1_000));
    expect(marked()).toEqual(["Version 0.4.0", "Version 0.3.1"]);
  });

  it("marks nothing new without a project, since nothing says what the person had heard", async () => {
    show("/whats-new");
    await screen.findByRole("article", { name: /Version 0\.3\.0/ });
    expect(screen.queryByText("New since your visit")).toBeNull();
  });

  it("tells a viewer once per owner that nothing concerns their work, instead of under every version", async () => {
    api.role = "VIEWER";
    const quiet = (version: string): Release => ({ version, date: null, patch: false, highlights: [], entries: [entry(`Change of ${version}.`, { concernsYou: false })] });
    api.changelog = [
      { ...(CHANGELOG[0] as ReleaseOwner), releases: [quiet("0.4.0"), quiet("0.3.0")] },
      { ...(CHANGELOG[1] as ReleaseOwner), releases: [quiet("0.3.1"), { ...quiet("0.3.0"), entries: [entry("Maps open faster.", { kind: "IMPROVED", concernsYou: true })] }, quiet("0.2.0")] },
    ];
    show("/whats-new?project=p1");
    expect(await screen.findByText("Nothing in these versions concerns your work.")).toBeTruthy();
    expect(screen.getByText("Nothing in versions 0.3.1 and 0.2.0 concerns your work.")).toBeTruthy();
    expect(screen.getAllByText(/concerns your work\./)).toHaveLength(2);
    // Every version still offers what it changed for others, folded.
    expect(screen.getAllByText("Also in this version: 1 change")).toHaveLength(4);
  });

  it("filters by owner through its own address and records only that owner's news as heard", async () => {
    show("/whats-new/acme.tilemap?project=p1");
    expect((await screen.findAllByRole("heading", { level: 2 })).map((heading) => heading.textContent)).toEqual(["Maps"]);
    const filter = screen.getByRole("navigation", { name: "Changes of" });
    expect(within(filter).getByRole("link", { name: "Maps" }).getAttribute("aria-current")).toBe("page");
    expect(within(filter).getByRole("link", { name: "Parison" }).getAttribute("href")).toBe("/whats-new/shell?project=p1");
    await vi.waitFor(() => expect(api.seen).toEqual([[NEWS.owners[1]]]), patience(1_000));
    await userEvent.click(within(filter).getByRole("link", { name: "Everything" }));
    expect(screen.getAllByRole("heading", { level: 2 }).map((heading) => heading.textContent)).toEqual(["Parison", "Maps"]);
  });

  it("says so for an owner that is not running", async () => {
    show("/whats-new/acme.gone");
    expect(await screen.findByText("Nothing to show here")).toBeTruthy();
  });
});

describe("the start page's line", () => {
  it("names each owner with news and how many of its changes concern the person, and leads to the changelog of the project", async () => {
    const maps = (id: string, highlight = false): News["entries"][number] => ({
      owner: "acme.tilemap",
      ownerName: { text: "Maps", translations: {} },
      version: "0.3.1",
      entry: entry(id, { highlight }),
    });
    api.news = { ...NEWS, highlights: [maps("Paint at once", true)], entries: [...NEWS.entries, maps("Tiles keep names")] };
    render(
      <MemoryRouter>
        <NewsLine project={{ id: "p1", name: "Sonnenbach" } as Project} />
      </MemoryRouter>,
    );
    expect(await screen.findByText("Since your last visit:")).toBeTruthy();
    expect(screen.getAllByRole("listitem").map((item) => item.textContent)).toEqual(["Parison", "Maps: 3 changes"]);
    expect(screen.getByRole("link", { name: "What's new" }).getAttribute("href")).toBe("/whats-new?project=p1");
  });

  it("leads to the changelog of the one owner with news, where that news is", async () => {
    api.news = { ...NEWS, owners: NEWS.owners.slice(1) };
    render(
      <MemoryRouter>
        <NewsLine project={{ id: "p1", name: "Sonnenbach" } as Project} />
      </MemoryRouter>,
    );
    expect((await screen.findAllByRole("listitem")).map((item) => item.textContent)).toEqual(["Maps: 1 change"]);
    expect(screen.getByRole("link", { name: "What's new" }).getAttribute("href")).toBe("/whats-new/acme.tilemap?project=p1");
  });

  it("stays away without news", async () => {
    api.news = { ...NEWS, entries: [], owners: [] };
    const { container } = render(
      <MemoryRouter>
        <NewsLine project={{ id: "p1", name: "Sonnenbach" } as Project} />
      </MemoryRouter>,
    );
    await vi.waitFor(() => expect(api.news).toBeTruthy(), patience(1_000));
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(container.textContent).toBe("");
  });
});

describe("the switch under Your account", () => {
  it("is on by default and turns the page off", async () => {
    render(
      <MemoryRouter>
        <WhatsNewSection />
      </MemoryRouter>,
    );
    const box = await screen.findByRole("checkbox", { name: "Show what's new after updates" });
    expect(box.getAttribute("aria-checked")).toBe("true");
    await userEvent.click(box);
    expect(api.settings).toEqual([false]);
    await vi.waitFor(() => expect(screen.getByRole("checkbox", { name: "Show what's new after updates" }).getAttribute("aria-checked")).toBe("false"), patience(1_000));
    expect(screen.getByRole("link", { name: "What's new" }).getAttribute("href")).toBe("/whats-new");
  });

  it("keeps the focus on the box while it saves, so a keyboard user stays where they were", async () => {
    render(
      <MemoryRouter>
        <WhatsNewSection />
      </MemoryRouter>,
    );
    const box = await screen.findByRole("checkbox", { name: "Show what's new after updates" });
    box.focus();
    await userEvent.keyboard(" ");
    expect(box.getAttribute("aria-checked")).toBe("false");
    expect(box.hasAttribute("disabled")).toBe(false);
    expect(document.activeElement).toBe(box);
    await vi.waitFor(() => expect(api.settings).toEqual([false]), patience(1_000));
    expect(document.activeElement).toBe(screen.getByRole("checkbox", { name: "Show what's new after updates" }));
  });
});

/**
 * Builds a screenshot in one variant.
 *
 * @param name - the screenshot's name
 * @returns the screenshot
 */
const SHOT = (name: string): NonNullable<ReleaseEntry["screenshot"]> => ({
  name,
  alt: { text: `The ${name} step`, translations: {} },
  width: 1440,
  height: 900,
  variants: [{ language: null, theme: "light", url: `/api/v1/releases/acme.tilemap/screenshots/${name}.webp?v=1a`, mediaType: "image/webp" }],
});

/** A release of the map module told as a story, and an older one. */
const STORY: ReleaseOwner[] = [{
  owner: "acme.tilemap",
  name: { text: "Maps", translations: {} },
  version: "0.4.0",
  previous: null,
  since: null,
  areas: [{ id: "painting", name: { text: "Painting", translations: {} } }, { id: "objects", name: { text: "Objects", translations: {} } }],
  releases: [
    {
      version: "0.4.0",
      date: "2026-12-12",
      patch: false,
      headline: { text: "Maps you paint and furnish together", translations: {} },
      lead: { text: "Every tool works on the map now.", translations: {} },
      highlights: [entry("paint", { highlight: true, tier: "HIGHLIGHT", title: { text: "Paint with every tool", translations: {} }, screenshot: SHOT("paint") })],
      entries: [
        entry("water", {
          tier: "FEATURE",
          title: { text: "Animate tiles", translations: {} },
          clip: {
            name: "water",
            alt: { text: "Water that moves", translations: {} },
            transcript: { text: "Two frames are added and the water plays.", translations: {} },
            width: 1440,
            height: 900,
            durationMillis: 9400,
            variants: [{ language: null, theme: "light", url: "/api/v1/releases/acme.tilemap/clips/water.webm?v=1a", mediaType: "video/webm", size: 1_800_000, durationMillis: 9400, poster: "/api/v1/releases/acme.tilemap/clips/water.poster.webp?v=2b", posterType: "image/webp" }],
          },
        }),
        entry("objects", {
          tier: "FEATURE",
          title: { text: "Objects, placed together", translations: {} },
          frames: { name: "place", frames: [{ caption: { text: "Choose the layer", translations: {} }, screenshot: SHOT("one") }, { caption: { text: "Draw", translations: {} }, screenshot: SHOT("two") }] },
        }),
        entry("random", { title: { text: "Random mode", translations: {} }, area: "painting" }),
        ...Array.from({ length: 10 }, (_, index) => entry(`Fix number ${index + 1}.`, { kind: "FIXED", area: index === 0 ? "objects" : undefined })),
      ],
    },
    { version: "0.3.0", date: null, patch: false, headline: { text: "An older story", translations: {} }, highlights: [], entries: [entry("Older change.", { kind: "IMPROVED" })] },
  ],
}];

describe("a release told as a story", () => {
  it("leads with the headline and lead, shows the sections with their pictures, the grid by area and folds older releases", async () => {
    // Every box comes near the view at once, but none is far enough in view to play.
    vi.stubGlobal("IntersectionObserver", class {
      /** What the page wants to hear. */
      private readonly callback: IntersectionObserverCallback;

      /**
       * Keeps the callback.
       *
       * @param callback - what the page wants to hear
       */
      constructor(callback: IntersectionObserverCallback) {
        this.callback = callback;
      }

      /**
       * Reports the box as near the view.
       *
       * @param target - the box
       */
      observe(target: Element): void {
        this.callback([{ target, isIntersecting: true, intersectionRatio: 0.1 } as unknown as IntersectionObserverEntry], this as unknown as IntersectionObserver);
      }

      /** Forgets a box. */
      unobserve(): void {}

      /** Forgets every box. */
      disconnect(): void {}
    });
    api.changelog = STORY;
    show("/whats-new/acme.tilemap");
    const release = await screen.findByRole("article", { name: "Maps you paint and furnish together" });
    expect(within(release).getByText("Version 0.4.0")).toBeTruthy();
    expect(within(release).getByText("Every tool works on the map now.")).toBeTruthy();
    const sections = within(release).getAllByRole("heading", { level: 4 }).map((heading) => heading.textContent);
    expect(sections).toEqual(["Paint with every tool", "Animate tiles", "Objects, placed together", "More in this version"]);
    expect(within(release).getByRole("img", { name: "The paint step" }).getAttribute("src")).toContain("/screenshots/paint.webp");
    // The clip shows its poster, never plays sound, and tells what happens.
    const video = release.querySelector("video") as HTMLVideoElement;
    expect(video.muted).toBe(true);
    expect(video.getAttribute("poster")).toContain("/clips/water.poster.webp");
    expect(video.getAttribute("preload")).toBe("none");
    expect(video.getAttribute("aria-label")).toBe("Water that moves");
    expect(within(release).getByText("Video, 9 seconds, no sound")).toBeTruthy();
    expect(within(release).getByText("Two frames are added and the water plays.").closest("details")).toBeTruthy();
    expect(within(release).getByRole("button", { name: /^(Play|Pause): Water that moves$/ })).toBeTruthy();
    // The frames are steps the reader moves through.
    const steps = within(release).getByRole("list", { name: "Steps" });
    await userEvent.click(within(steps).getByRole("button", { name: /Draw/ }));
    expect(within(steps).getByRole("button", { name: /Draw/ }).getAttribute("aria-current")).toBe("step");
    expect(within(release).getAllByRole("img", { name: "The two step" }).length).toBeGreaterThan(0);
    // The grid groups by area; the fixes show eight, their area in front, and the rest a press away.
    expect(within(release).getByRole("heading", { level: 5, name: "Painting" })).toBeTruthy();
    expect(within(release).getByText("Objects:")).toBeTruthy();
    expect(within(release).queryByText("Fix number 10.")).toBeNull();
    const more = within(release).getByRole("button", { name: "Show all 10" });
    await userEvent.click(more);
    expect(within(release).getByText("Fix number 10.")).toBeTruthy();
    expect(more.getAttribute("aria-expanded")).toBe("true");
    // The older release keeps its headline in view and folds the rest.
    const older = screen.getByRole("article", { name: "An older story" });
    expect((within(older).getByText("Read version 0.3.0").closest("details") as HTMLDetailsElement).open).toBe(false);
    vi.unstubAllGlobals();
  });

  it("moves through the frames with the arrow keys and opens a picture at its full size", async () => {
    api.changelog = STORY;
    show("/whats-new/acme.tilemap");
    const release = await screen.findByRole("article", { name: "Maps you paint and furnish together" });
    const steps = within(release).getByRole("list", { name: "Steps" });
    const first = within(steps).getByRole("button", { name: /Choose the layer/ });
    expect(first.getAttribute("tabindex")).toBe("0");
    first.focus();
    await userEvent.keyboard("{ArrowRight}");
    const second = within(steps).getByRole("button", { name: /Draw/ });
    expect(second.getAttribute("aria-current")).toBe("step");
    expect(document.activeElement).toBe(second);
    await userEvent.keyboard("{ArrowRight}");
    expect(first.getAttribute("aria-current")).toBe("step");
    await userEvent.click(within(release).getByRole("button", { name: "Enlarge: The paint step" }));
    const dialog = await screen.findByRole("dialog", { name: "The paint step" });
    expect(within(dialog).getByRole("img", { name: "The paint step" })).toBeTruthy();
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("closes a picture opened at full size with a click beside it, and keeps it open on a click on the picture", async () => {
    api.changelog = STORY;
    show("/whats-new/acme.tilemap");
    const release = await screen.findByRole("article", { name: "Maps you paint and furnish together" });
    await userEvent.click(within(release).getByRole("button", { name: "Enlarge: The paint step" }));
    const dialog = await screen.findByRole("dialog", { name: "The paint step" });
    await userEvent.click(within(dialog).getByRole("img", { name: "The paint step" }));
    expect(screen.queryByRole("dialog")).not.toBeNull();
    await userEvent.click(dialog);
    expect(screen.queryByRole("dialog")).toBeNull();
    await userEvent.click(within(release).getByRole("button", { name: "Enlarge: The paint step" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Close" }));
    expect(screen.queryByRole("dialog")).toBeNull();
  });

  it("opens the release folded around a section a link names", async () => {
    api.changelog = [{ ...(STORY[0] as ReleaseOwner), releases: [...(STORY[0] as ReleaseOwner).releases].reverse() }];
    const scrolled = vi.fn();
    Element.prototype.scrollIntoView = scrolled;
    show("/whats-new/acme.tilemap#story-acme.tilemap-water");
    const section = await screen.findByRole("heading", { level: 4, name: "Animate tiles" });
    await vi.waitFor(() => expect((section.closest("details") as HTMLDetailsElement).open).toBe(true), patience(1_000));
    expect(scrolled).toHaveBeenCalled();
  });
});
