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

import { PRISM_PANE } from "@parison/ui";
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { AgentFacts, LegalDocumentKind, LegalOverview, NoticeComponent, NoticesOverview, ParisonNotices, SecurityInformation } from "@/api/legal";
import { clearResources } from "@/data/resource";
import "@/i18n/i18n";
import { LegalLinks } from "@/legal/LegalLinks";
import { LegalArea, LegalHome } from "@/legal/reader/LegalHome";
import { LegalDocumentPage, ModuleLicensePage, ModulesLegalPage } from "@/legal/reader/LegalPages";
import { groupComponents, LicensePage, OpenSourcePage } from "@/legal/reader/OpenSource";
import { isLegalPath, PublicLegalFrame } from "@/legal/reader/PublicLegalFrame";
import { patience } from "@parison/module-sdk/testing";

const api = vi.hoisted(() => ({
  getLegalOverview: vi.fn(),
  getSecurityInformation: vi.fn(),
  getParisonNotices: vi.fn(),
  getAgentFacts: vi.fn(),
  getMyAgreements: vi.fn(),
  getNotices: vi.fn(),
  getLicenseText: vi.fn(),
  getModuleLegal: vi.fn(),
  getModuleLegalText: vi.fn(),
  getLegalDocument: vi.fn(),
}));

vi.mock("@/api/legal", async (original) => ({ ...(await original<object>()), ...api }));

/** The bound of every wait in these tests. */
const BOUND = { timeout: patience(2000) };

function overview(change: Partial<LegalOverview> = {}): LegalOverview {
  return {
    documents: [],
    notices: { components: 3, maven: 2, npm: 1, assets: 0, classpathArtifacts: 2, ownArtifacts: 0, licenses: 2, notices: 1, canonicalTexts: 2 },
    securityContact: null,
    parisonSecurityContact: "security@splatgames.de",
    agentsEnabled: false,
    signedIn: false,
    pendingCount: 0,
    ...change,
  };
}

const SECURITY: SecurityInformation = {
  language: "en", contact: "security@splatgames.de", publisher: "Splatgames.de Software", version: "0.4.0", text: "Report problems.", securityTxt: "/.well-known/security.txt",
};

const NOTICES: ParisonNotices = {
  language: "en", name: "Parison", publisher: "Splatgames.de Software", version: "0.4.0", license: "Apache License 2.0", copyright: "Copyright 2026 Splatgames.de Software",
  licenseKey: "apache-2.0", licenseText: "Apache License…", notice: "Parison\nCopyright 2026", about: "Parison is made by Splatgames.de Software.\n\nForks must not use the name.",
  scope: "", thirdParty: "", artwork: "", trademarks: ["Parison is a mark of Splatgames.de Software."],
};

const FACTS: AgentFacts = {
  agentsEnabled: false, connectionKeysAllowed: false, dynamicRegistration: false, modes: [], keyLifetime: "P30D", unusedExpiry: "P7D",
  callsPerMinute: 60, writesPerHour: 100, resultCharacters: 20000, callLog: true,
};

function component(change: Partial<NoticeComponent>): NoticeComponent {
  return {
    id: change.name ?? "x", ecosystem: "maven", kind: "library", group: null, name: "x", displayName: "x", version: "1.0.0", url: null,
    declaredLicense: null, licenses: ["MIT"], elected: null, electionReason: null, licenseTexts: [], notices: [], copyright: [], ...change,
  };
}

const COMPONENTS = [
  component({ name: "jackson-core", displayName: "Jackson Core", group: "tools.jackson", licenses: ["Apache-2.0"], licenseTexts: [{ key: "apache-2.0", file: "LICENSE", source: "component", bundled: false }] }),
  component({ name: "spring-core", displayName: "Spring Core", group: "org.springframework", licenses: ["Apache-2.0"] }),
  component({ name: "react", displayName: "react", ecosystem: "npm", licenses: ["MIT"], version: "19.2.0", licenseTexts: [{ key: "mit", file: null, source: "canonical", bundled: false }] }),
];

function notices(): NoticesOverview {
  return { partial: false, partialReasons: [], counts: overview().notices, components: COMPONENTS, licenses: [], notices: [] };
}

/** The router of the page shown last. */
let router: ReturnType<typeof createMemoryRouter>;

/**
 * Shows the reader as someone who is not signed in reaches it.
 *
 * @param path - the address opened
 */
function signedOut(path: string): void {
  router = createMemoryRouter([
    {
      path: "/legal",
      element: <PublicLegalFrame />,
      children: [{
        element: <LegalArea />,
        children: [
          { index: true, element: <LegalHome /> },
          { path: "open-source", element: <OpenSourcePage /> },
          { path: "licenses/:key", element: <LicensePage /> },
          { path: "modules", element: <ModulesLegalPage /> },
          { path: "modules/:module/:key", element: <ModuleLicensePage /> },
          { path: "d/:slug", element: <LegalDocumentPage /> },
        ],
      }],
    },
    { path: "/login", element: <p>sign-in page</p> },
  ], { initialEntries: [path] });
  render(<RouterProvider router={router} />);
}

beforeEach(() => {
  clearResources();
  for (const fn of Object.values(api)) fn.mockReset();
  api.getLegalOverview.mockResolvedValue(overview());
  api.getSecurityInformation.mockResolvedValue(SECURITY);
  api.getParisonNotices.mockResolvedValue(NOTICES);
  api.getAgentFacts.mockResolvedValue(FACTS);
  api.getNotices.mockResolvedValue(notices());
});

afterEach(cleanup);

describe("the legal reader", () => {
  it("knows which addresses belong to it", () => {
    expect(isLegalPath("/legal")).toBe(true);
    expect(isLegalPath("/legal/open-source")).toBe(true);
    expect(isLegalPath("/legalese")).toBe(false);
    expect(isLegalPath("/login")).toBe(false);
  });

  it("reads completely for someone who is not signed in, and with no documents of the server", async () => {
    signedOut("/legal");
    await screen.findByRole("heading", { level: 1, name: "Legal information" }, BOUND);
    await screen.findByText("Forks must not use the name.", {}, BOUND);
    expect(screen.getByText("Parison is made by Splatgames.de Software.")).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Open-source licenses" })).toBeTruthy();
    expect(screen.getByRole("heading", { name: "Security" })).toBeTruthy();
    await screen.findByText("0.4.0", {}, BOUND);
    expect(screen.getByRole("heading", { name: "Agents and your data" })).toBeTruthy();
    expect(screen.getByRole("link", { name: "Sign in" }).getAttribute("href")).toBe("/login");
    // No empty server section, nothing to agree to, and nothing asked of a person who is not signed in.
    expect(screen.queryByRole("heading", { name: "This server" })).toBeNull();
    expect(screen.queryByRole("heading", { name: "What you agreed to" })).toBeNull();
    expect(api.getMyAgreements).not.toHaveBeenCalled();
  });

  it("lists the server's documents and its security contact when it has them", async () => {
    api.getLegalOverview.mockResolvedValue(overview({
      securityContact: "ops@example.org",
      documents: [{ slug: "privacy", kind: "PRIVACY", title: "Privacy at Example", language: "en", currentLabel: "2026-12", publishedAt: "2026-12-01T00:00:00Z", needsAgreement: true, publicReading: true }],
    }));
    signedOut("/legal");
    const link = await screen.findByRole("link", { name: /^Privacy at Example/ }, BOUND);
    expect(link.getAttribute("href")).toBe("/legal/d/privacy");
    await screen.findByRole("link", { name: "ops@example.org" }, BOUND);
  });

  it("shows a signed-in person in the one list of documents which they agreed to", async () => {
    const document = { kind: "PRIVACY" as LegalDocumentKind, language: "en", currentLabel: "2026-12", publishedAt: "2026-12-01T00:00:00Z", needsAgreement: true, publicReading: true };
    api.getLegalOverview.mockResolvedValue(overview({
      signedIn: true,
      documents: [
        { ...document, slug: "privacy", title: "Privacy at Example" },
        { ...document, slug: "terms", kind: "TERMS" as LegalDocumentKind, title: "Terms at Example" },
        { ...document, slug: "imprint", kind: "IMPRINT" as LegalDocumentKind, title: "Imprint", needsAgreement: false },
      ],
    }));
    api.getMyAgreements.mockResolvedValue([{ slug: "privacy", label: "2026-12", language: "en", sha256: "a".repeat(64), acceptedAt: "2026-12-02T00:00:00Z", valid: true }]);
    signedOut("/legal");
    const privacy = await screen.findByRole("link", { name: /^Privacy at Example/ }, BOUND);
    await vi.waitFor(() => expect(privacy.textContent).toMatch(/You agreed to version 2026-12 on December 2, 2026/), BOUND);
    expect(screen.getByRole("link", { name: /^Terms at Example/ }).textContent).toMatch(/Not agreed yet/);
    expect(screen.getByRole("link", { name: /^Imprint/ }).textContent).not.toMatch(/agreed/i);
    expect(screen.queryByRole("heading", { name: "What you agreed to" })).toBeNull();
    expect(screen.getAllByRole("link", { name: /^Privacy at Example/ })).toHaveLength(1);
  });

  it("finds components as people type, grouped by license", async () => {
    signedOut("/legal/open-source");
    await screen.findByText("Jackson Core", {}, BOUND);
    expect(screen.getByRole("status").textContent).toBe("3 components");
    await userEvent.type(screen.getByRole("searchbox", { name: "Find a component" }), "spring");
    expect(screen.getByRole("status").textContent).toBe("1 component matches");
    expect(screen.queryByText("Jackson Core")).toBeNull();
    expect(screen.getByText("Spring Core")).toBeTruthy();
    await userEvent.clear(screen.getByRole("searchbox"));
    await userEvent.type(screen.getByRole("searchbox"), "mit");
    expect(screen.getByText("react")).toBeTruthy();
    expect(screen.queryByText("Spring Core")).toBeNull();
  });

  it("opens a license text as a page of its own, fetched by its key", async () => {
    api.getLicenseText.mockResolvedValue({ key: "apache-2.0", ids: ["Apache-2.0"], source: "canonical", components: ["jackson-core"], text: "TERMS AND CONDITIONS FOR USE" });
    signedOut("/legal/open-source");
    await userEvent.click(await screen.findByRole("link", { name: "License text (LICENSE)" }, BOUND));
    await screen.findByText("TERMS AND CONDITIONS FOR USE", {}, BOUND);
    expect(api.getLicenseText).toHaveBeenCalledWith("apache-2.0");
    expect(screen.getByRole("heading", { level: 1, name: "Apache-2.0" })).toBeTruthy();
  });

  it("starts an opened page at its top and goes back to where the reader was", async () => {
    api.getLicenseText.mockResolvedValue({ key: "apache-2.0", ids: ["Apache-2.0"], source: "canonical", components: ["jackson-core"], text: "TERMS AND CONDITIONS FOR USE" });
    signedOut("/legal/open-source");
    const link = await screen.findByRole("link", { name: "License text (LICENSE)" }, BOUND);
    const column = document.querySelector<HTMLElement>("main .overflow-auto");
    if (column === null) throw new Error("the page has no scrolling column");
    fireEvent.scroll(column, { target: { scrollTop: 600 } });
    await userEvent.click(link);
    await screen.findByText("TERMS AND CONDITIONS FOR USE", {}, BOUND);
    expect(column.scrollTop).toBe(0);
    await act(() => router.navigate(-1));
    await screen.findByText("Jackson Core", {}, BOUND);
    expect(column.scrollTop).toBe(600);
  });

  it("keeps the frame as tall as the window, so a long page never stretches the glass behind it", async () => {
    signedOut("/legal/open-source");
    await screen.findByText("Jackson Core", {}, BOUND);
    const frame = document.querySelector("[data-background]")?.parentElement;
    expect(frame?.classList.contains("h-svh")).toBe(true);
    expect(frame?.classList.contains("overflow-clip")).toBe(true);
  });

  it("names a canonical license text as the standard text, not by a file it does not have", async () => {
    signedOut("/legal/open-source");
    const link = await screen.findByRole("link", { name: "Standard text of the MIT license" }, BOUND);
    expect(link.getAttribute("href")).toBe("/legal/licenses/mit");
    expect(screen.queryByText(/\(\)/)).toBeNull();
  });

  it("says plainly when a module declares no license", async () => {
    api.getModuleLegal.mockResolvedValue([
      { id: "texts", name: "Texts", version: "1.0.0", declared: true, license: "Apache-2.0", copyright: "Splatgames.de Software", thirdParty: [], trademarks: [] },
      { id: "maps", name: "Maps", version: "0.2.0", declared: false, thirdParty: [], trademarks: [] },
    ]);
    signedOut("/legal/modules");
    const maps = (await screen.findByRole("heading", { name: "Maps" }, BOUND)).closest("li") as HTMLElement;
    expect(within(maps).getByText("This module does not declare a license.")).toBeTruthy();
    expect(screen.getByText(/License: Apache-2.0/)).toBeTruthy();
    expect(screen.getAllByRole("heading", { level: 2 }).map((heading) => heading.textContent)).toEqual(["Maps", "Texts"]);
    expect(screen.queryByRole("link", { name: /license text/i })).toBeNull();
  });

  it("links the license text of a module and of each library it brings along, and shows it as written", async () => {
    api.getModuleLegal.mockResolvedValue([{
      id: "acme.bard", name: "Bard", version: "2.0.0", declared: true, license: "MIT", textKey: "license", trademarks: [],
      thirdParty: [
        { name: "Lute", version: "1.4", license: "BSD-3-Clause", textKey: "library-1" },
        { name: "Harp", version: "0.9", license: "MIT", textKey: null },
      ],
    }]);
    api.getModuleLegalText.mockResolvedValue({
      module: "Bard", name: "Lute", version: "1.4", license: "BSD-3-Clause", text: "# BSD\n\n  Copyright *2020* Someone",
    });
    signedOut("/legal/modules");
    const own = await screen.findByRole("link", { name: "License text of Bard" }, BOUND);
    expect(own.getAttribute("href")).toBe("/legal/modules/acme.bard/license");
    expect(screen.queryByRole("link", { name: "License text of Harp" })).toBeNull();
    await userEvent.click(screen.getByRole("link", { name: "License text of Lute" }));
    expect(await screen.findByRole("heading", { name: "Lute", level: 1 }, BOUND)).toBeTruthy();
    expect(api.getModuleLegalText).toHaveBeenCalledWith("acme.bard", "library-1");
    expect(screen.getByText("BSD-3-Clause. The text exactly as the module Bard ships it.")).toBeTruthy();
    expect(document.querySelector("pre")?.textContent).toBe("# BSD\n\n  Copyright *2020* Someone");
  });
});

describe("grouping components", () => {
  it("matches every word against name, group, version, license and kind", () => {
    expect(groupComponents(COMPONENTS, "", "en").map((group) => [group.license, group.components.length])).toEqual([["Apache-2.0", 2], ["MIT", 1]]);
    expect(groupComponents(COMPONENTS, "apache core", "en").flatMap((group) => group.components.map((one) => one.name))).toEqual(["jackson-core", "spring-core"]);
    expect(groupComponents(COMPONENTS, "npm 19.2", "en").flatMap((group) => group.components.map((one) => one.name))).toEqual(["react"]);
    expect(groupComponents(COMPONENTS, "SPRINGFRAMEWORK", "en").flatMap((group) => group.components.map((one) => one.name))).toEqual(["spring-core"]);
    expect(groupComponents(COMPONENTS, "gpl", "en")).toEqual([]);
  });
});

describe("the legal links under the sign-in", () => {
  it("always offers the legal information and adds the documents anyone may read", async () => {
    api.getLegalOverview.mockResolvedValue(overview({
      documents: [
        { slug: "imprint", kind: "IMPRINT", title: "Imprint", language: "en", currentLabel: "1", publishedAt: "2026-12-01T00:00:00Z", needsAgreement: false, publicReading: true },
        { slug: "internal", kind: "OTHER", title: "House rules", language: "en", currentLabel: "1", publishedAt: "2026-12-01T00:00:00Z", needsAgreement: false, publicReading: false },
      ],
    }));
    const router = createMemoryRouter([{ path: "/", element: <LegalLinks /> }]);
    render(<RouterProvider router={router} />);
    expect(screen.getByRole("link", { name: "Legal information" }).getAttribute("href")).toBe("/legal");
    await screen.findByRole("link", { name: "Imprint" }, BOUND);
    expect(screen.queryByRole("link", { name: "House rules" })).toBeNull();
  });

  /** Two documents that can be read without signing in. */
  const PUBLIC = ["Imprint", "Privacy"].map((title) => ({
    slug: title.toLowerCase(), kind: "OTHER" as const, title, language: "en", currentLabel: "1",
    publishedAt: "2026-12-01T00:00:00Z", needsAgreement: false, publicReading: true,
  }));

  it.each([
    { place: "under the card", wide: false, order: ["Legal information", "Imprint", "Privacy"] },
    { place: "beside the card", wide: true, order: ["Imprint", "Privacy", "Legal information"] },
  ])("keeps the place of the first link when the documents arrive $place", async ({ wide, order }) => {
    const media = vi.spyOn(window, "matchMedia").mockImplementation((query) => Object.assign(new EventTarget(), {
      matches: wide && query === "(min-width: 70rem)", media: query,
    }) as unknown as MediaQueryList);
    try {
      api.getLegalOverview.mockResolvedValue(overview({ documents: PUBLIC }));
      const router = createMemoryRouter([{ path: "/", element: <LegalLinks /> }]);
      render(<RouterProvider router={router} />);
      const link = screen.getByRole("link", { name: "Legal information" });
      await screen.findByRole("link", { name: "Privacy" }, BOUND);
      expect(screen.getAllByRole("link").map((entry) => entry.textContent)).toEqual(order);
      expect(screen.getByRole("link", { name: "Legal information" })).toBe(link);
    } finally {
      media.mockRestore();
    }
  });

  it("lies on a prism pane, so it is readable over the moving background", () => {
    const router = createMemoryRouter([{ path: "/", element: <LegalLinks /> }]);
    render(<RouterProvider router={router} />);
    expect(screen.getByRole("navigation", { name: "Legal information" }).classList.contains(PRISM_PANE)).toBe(true);
  });

  it("keeps the one link when the documents cannot be loaded", async () => {
    api.getLegalOverview.mockRejectedValue(new Error("offline"));
    const router = createMemoryRouter([{ path: "/", element: <LegalLinks /> }]);
    render(<RouterProvider router={router} />);
    await vi.waitFor(() => expect(api.getLegalOverview).toHaveBeenCalled(), BOUND);
    expect(screen.getAllByRole("link").map((link) => link.textContent)).toEqual(["Legal information"]);
  });
});
