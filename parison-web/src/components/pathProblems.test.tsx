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
 * Tests of saying typed problems in the reader's language: the places of a refusal beyond the path limits, read from
 * the refusal's body, and every kind of import note in English and German.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen } from "@testing-library/react";
import i18n from "i18next";
import { afterEach, describe, expect, it } from "vitest";

import { ApiError } from "@/api/client";
import { pathLimitRefusal } from "@/api/folders";
import type { ImportNote } from "@/api/types";
import { importNoteText, PathLimitProblem } from "@/components/pathProblems";
import "@/i18n/i18n";

/**
 * Builds a note with the fields a kind leaves empty.
 *
 * @param fields - the fields that are set
 * @returns the note
 */
function note(fields: Partial<ImportNote> & Pick<ImportNote, "kind" | "path">): ImportNote {
  return { text: "English", entry: null, name: null, renamed: null, teams: [], people: [], ...fields };
}

afterEach(async () => {
  cleanup();
  await i18n.changeLanguage("en");
});

describe("typed problems", () => {
  it("reads the places of a path-limit refusal and nothing from any other error", () => {
    const refusal = new ApiError(422, "Beyond the path limits", "…", "urn:parison:problem:path-limit", {
      places: [{ path: "A/B", kind: "too-long", value: 214, limit: 200 }, { path: 3, kind: "odd" }],
      more: 2,
    });
    expect(pathLimitRefusal(refusal)).toEqual({ places: [{ path: "A/B", kind: "too-long", value: 214, limit: 200 }], more: 2 });
    expect(pathLimitRefusal(new ApiError(422, "Invalid", "…", null, { places: [] }))).toBeNull();
    expect(pathLimitRefusal(new Error("boom"))).toBeNull();
  });

  it("lists the places with their limits and the advice", () => {
    render(<PathLimitProblem refusal={{ places: [{ path: "Chapters/Harbor", kind: "too-long", value: 214, limit: 200 }], more: 1 }} advice="Do this." />);
    expect(screen.getByRole("alert").textContent).toContain("Some paths would not unpack on Windows");
    expect(screen.getByText("Chapters/Harbor")).toBeTruthy();
    expect(screen.getByText("214 characters; at most 200")).toBeTruthy();
    expect(screen.getByText("and 1 more")).toBeTruthy();
    expect(screen.getByText("Do this.")).toBeTruthy();
  });

  it("says every kind of import note in English and German", async () => {
    const t = i18n.t.bind(i18n);
    const numbered = note({ kind: "numbered", path: "", entry: "file", name: "logo.png", renamed: "logo (2).png" });
    const dropped = note({ kind: "restriction-dropped", path: "Secret" });
    const left = note({ kind: "access-left-out", path: "Review", teams: ["Localization"] });
    expect(importNoteText(t, numbered, "en")).toBe("Two files were named “logo.png” at the top of the project; the one that came later is now called “logo (2).png”.");
    expect(importNoteText(t, dropped, "en")).toMatch(/^The folder “Secret” was restricted/);
    expect(importNoteText(t, left, "en")).toBe(
      "The folder “Review” stays restricted, but the team “Localization” has no role in this project and was left out. Give them a role, then add them to the folder's access again.",
    );

    await i18n.changeLanguage("de");
    const de = i18n.t.bind(i18n);
    expect(importNoteText(de, note({ kind: "numbered", path: "Kapitel", entry: "folder", name: "Hafen", renamed: "Hafen (2)" }), "de")).toBe(
      "Zwei Ordner hießen in „Kapitel“ „Hafen“; der spätere heißt jetzt „Hafen (2)“.",
    );
    expect(importNoteText(de, note({ kind: "access-left-out", path: "Review", teams: ["Lokalisierung"], people: ["lina"] }), "de")).toMatch(
      /^Der Ordner „Review“ bleibt eingeschränkt, aber das Team „Lokalisierung“ und „lina“ haben keine Rolle/,
    );
    expect(importNoteText(de, note({ kind: "pin-dropped", path: "", entry: "document", name: "Hafen" }), "de")).toBe(
      "„Hafen“ zeigte feste Fassungen von Dateien, die das Archiv nicht enthält. Deshalb zeigt es diese Dateien so, wie das Archiv sie jetzt hat.",
    );
    expect(importNoteText(de, note({ kind: "paths-unresolved", path: "Karten", entry: "document", name: "Wald", paths: ["Bilder/wald.png", "Bilder/see.png"] }), "de")).toBe(
      "„Wald“ nennt 2 Dateien, die im Upload fehlen: Bilder/wald.png und Bilder/see.png. Die Pfade bleiben erhalten, und sobald du dort Dateien hochlädst, zeigt das Dokument sie.",
    );
  });

  it("names what an imported document still refers to in the original project", () => {
    const left = note({ kind: "references-left", path: "", entry: "document", name: "Square", paths: ["North", "South"], count: 2 });
    expect(importNoteText(i18n.t.bind(i18n), left, "en")).toMatch(/^“Square” still names 2 entries of the original project in its texts: North and South\./);
    expect(importNoteText(i18n.getFixedT("de"), { ...left, paths: ["North"], count: 1 }, "de")).toMatch(
      /^„Square“ nennt in einem Text noch einen Eintrag des ursprünglichen Projekts: North\./,
    );
    expect(importNoteText(i18n.getFixedT("ja"), left, "ja")).toContain("項目が2個残っています");
  });

  it("names the paths an imported document could not resolve", () => {
    const t = i18n.t.bind(i18n);
    const one = note({ kind: "paths-unresolved", path: "", entry: "document", name: "Forest", paths: ["Images/forest.png"] });
    const capped = note({ kind: "paths-unresolved", path: "", entry: "document", name: "Forest", paths: ["a.png"], count: 3 });
    expect(importNoteText(t, capped, "en")).toMatch(/^“Forest” names 3 files the upload doesn't have: a\.png …/);
    expect(importNoteText(t, one, "en")).toBe(
      "“Forest” names a file the upload doesn't have: Images/forest.png. It keeps the path, and shows the file as soon as you upload one there.",
    );
  });
});
