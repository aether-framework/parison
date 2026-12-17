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
 * Tests of module icons: a module's own SVG first, then its Lucide name, then the generic icon.
 *
 * @packageDocumentation
 */

import { cleanup, render } from "@testing-library/react";
import { Map as MapIcon } from "lucide-react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { getModules } from "@/api/parison";
import type { ModuleInfo } from "@/api/types";
import { moduleName, rememberModuleNames } from "@/lib/moduleNames";
import { FALLBACK_MODULE_ICON, moduleIcon, moduleLooks, namedIcon, svgIcon } from "@/lib/modules";

afterEach(cleanup);

describe("module icons", () => {
  const own = "/modules/acme.quests/icon/5d1c9e07.svg";

  it("prefers the module's own SVG, then the Lucide name, then the generic icon", () => {
    expect(moduleIcon({ icon: "map", iconUrl: own })).toBe(svgIcon(own));
    expect(moduleIcon({ icon: "map" })).toBe(MapIcon);
    expect(moduleIcon({ icon: "no-such-icon" })).toBe(FALLBACK_MODULE_ICON);
    expect(moduleIcon({ icon: null })).toBe(FALLBACK_MODULE_ICON);
    expect(moduleIcon(undefined)).toBe(FALLBACK_MODULE_ICON);
    expect(namedIcon("constructor")).toBeUndefined();
  });

  it("ignores a path that is not one the server serves icons at, and falls back to the name", () => {
    for (const path of ["https://example.com/x.svg", "/modules/acme.quests/icon/x.svg", "/modules/acme.quests/1.0.0/icon.svg", `${own}?a`, "/modules/a\")/icon/5d1c9e07.svg"]) {
      expect(svgIcon(path)).toBeUndefined();
      expect(moduleIcon({ icon: "map", iconUrl: path })).toBe(MapIcon);
    }
  });

  it("draws the SVG as a mask over the current color, with the size and class of a Lucide icon", () => {
    const Icon = svgIcon(own);
    expect(Icon).toBeDefined();
    expect(svgIcon(own)).toBe(Icon);
    const Drawn = Icon as NonNullable<typeof Icon>;
    const { container } = render(<Drawn className="size-4" size={16} strokeWidth={3} />);

    const svg = container.querySelector("svg");
    expect(svg?.getAttribute("class")).toBe("size-4");
    expect(svg?.getAttribute("width")).toBe("16");
    expect(svg?.getAttribute("aria-hidden")).toBe("true");
    expect(svg?.getAttribute("stroke-width")).toBeNull();
    expect(svg?.getAttribute("style")).toContain(own);
    expect(svg?.querySelector("rect")?.getAttribute("fill")).toBe("currentColor");
  });
});

describe("module looks", () => {
  /** A quest module with a German name and no Japanese one. */
  const quests: ModuleInfo = {
    file: "acme-quests.jar",
    state: "ACTIVE",
    id: "acme.quests",
    version: "1.0.0",
    displayName: "Quests",
    displayNames: { de: "Aufträge" },
    problems: [],
    icon: "map",
    documents: [],
    warnings: [],
    ui: null,
    sha256: null,
    installedAt: null,
  };

  it("shows a document type's own icon in place of the module's, and the module's for a type without one", () => {
    const withTypes: ModuleInfo = {
      ...quests,
      documents: [
        { name: "quest", dataVersion: 1, formats: [] },
        { name: "chain", dataVersion: 1, formats: [], icon: "grid-3x3" },
        { name: "odd", dataVersion: 1, formats: [], icon: "not-in-the-set" },
      ],
    };
    const look = moduleLooks([withTypes], "en");
    expect(look("acme.quests").icon).toBe(MapIcon);
    expect(look("acme.quests", "quest").icon).toBe(MapIcon);
    expect(look("acme.quests", "chain").icon).toBe(namedIcon("grid-3x3"));
    expect(look("acme.quests", "chain").icon).not.toBe(MapIcon);
    expect(look("acme.quests", "odd").icon).toBe(MapIcon);
    expect(look("acme.quests", "chain").color).toBe(look("acme.quests").color);
  });

  it("names a module in the interface language, falling back to its default name and then to its id", () => {
    expect(moduleLooks([quests], "de")("acme.quests").name).toBe("Aufträge");
    expect(moduleLooks([quests], "de-AT")("acme.quests").name).toBe("Aufträge");
    expect(moduleLooks([quests], "ja")("acme.quests").name).toBe("Quests");
    expect(moduleLooks([{ ...quests, displayName: null }], "ja")("acme.quests").name).toBe("acme.quests");
    expect(moduleLooks([quests], "de")("acme.gone").name).toBe("acme.gone");
  });

  it("names a module that is no longer installed, or failed after its manifest was read, by the name the server remembers", () => {
    rememberModuleNames([
      { id: "acme.npc", displayName: "Characters", displayNames: { de: "Figuren", ja: "キャラクター" } },
      { id: "acme.quests", displayName: "Old quests" },
    ]);
    try {
      expect(moduleLooks([quests], "de")("acme.npc").name).toBe("Figuren");
      expect(moduleLooks(undefined, "ja")("acme.npc").name).toBe("キャラクター");
      expect(moduleName([quests], "acme.npc", "en")).toBe("Characters");
      // An installed module names itself; the remembered name is only the fallback.
      expect(moduleName([quests], "acme.quests", "de")).toBe("Aufträge");
      expect(moduleName([{ ...quests, displayName: null }], "acme.quests", "de")).toBe("Old quests");
    } finally {
      rememberModuleNames([]);
    }
  });

  it("remembers the names of every module the server loaded before the module list answers", async () => {
    vi.stubGlobal("fetch", async (url: string) =>
      String(url).endsWith("/api/v1/modules/names")
        ? Response.json([{ id: "acme.npc", displayName: "Characters", displayNames: { de: "Figuren" } }])
        : Response.json([]),
    );
    try {
      expect(await getModules()).toEqual([]);
      expect(moduleName([], "acme.npc", "de")).toBe("Figuren");
    } finally {
      vi.unstubAllGlobals();
      rememberModuleNames([]);
    }
  });

  it("answers with the modules when the names cannot be read", async () => {
    vi.stubGlobal("fetch", async (url: string) =>
      String(url).endsWith("/api/v1/modules/names") ? new Response(null, { status: 503 }) : Response.json([]),
    );
    try {
      expect(await getModules()).toEqual([]);
      expect(moduleName([], "acme.npc", "de")).toBe("acme.npc");
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("ignores remembered names that are not names", () => {
    rememberModuleNames([{ id: "acme.npc", displayName: "" }, null as never, { id: 3, displayName: "X" } as never]);
    try {
      expect(moduleName(undefined, "acme.npc", "en")).toBe("acme.npc");
    } finally {
      rememberModuleNames([]);
    }
  });
});
