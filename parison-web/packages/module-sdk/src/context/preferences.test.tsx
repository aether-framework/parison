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
 * Tests of preferences, view intents, resume points and the project's languages, with a map editor sketch rendered
 * against the fake host.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { DocumentViewDefinition } from "../contracts/module.ts";
import { defineModule, documentType } from "../define/define.ts";
import { definePreferences, documentPreferenceScope, preference, readDocumentPreferenceScope, readPreference, SHELL_PREFERENCES, usePreference } from "./preferences.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";
import { useViewState } from "./viewState.ts";
import { languageDifference, openDocument, useProjectLanguages, useResumePoint, useViewIntent } from "../work/work.ts";

afterEach(() => {
  cleanup();
});

/** A map: its tiles and the languages of its signs. */
interface MapContent {
  /** The tiles. */
  readonly tiles: readonly string[];
  /** The languages the signs are written in. */
  readonly signs: readonly string[];
}

/** The map document type. */
const MAP = documentType<MapContent>("acme.tilemap", "map");

/** The map editor's preferences. */
const prefs = definePreferences("acme.tilemap", {
  myMaps: preference.documents({ scope: "project", label: "prefs.myMaps" }),
  grid: preference.boolean({ scope: "person", default: true, label: "prefs.grid" }),
  style: preference.choice(["pixel", "painted"], { scope: "person", labels: { pixel: "prefs.pixel" } }),
  zoom: preference.json<number>((raw) => (typeof raw === "number" ? raw : undefined), { scope: "document", default: 1 }),
});

/** Another module's preferences, which the map editor must not change. */
const foreign = definePreferences("acme.dialogue", {
  characters: preference.documents({ scope: "project" }),
});

/**
 * The map editor: shows its preferences, the intent it was opened with, the signs' missing languages, and reports
 * the tile in front as its resume point.
 *
 * @returns the view
 */
function MapView(): ReactElement {
  const [myMaps, setMyMaps] = usePreference(prefs.myMaps);
  const [grid, setGrid] = usePreference(prefs.grid);
  const [zoom, setZoom] = usePreference(prefs.zoom);
  const [, setCharacters] = usePreference(foreign.characters);
  const intent = useViewIntent();
  const [tile, setTile] = useState(1);
  const { status, languages } = useProjectLanguages();
  const [problem, setProblem] = useState("");
  const focused = intent?.queue === "empty-chunks" ? (intent["region"] ?? "?") : "none";
  useResumePoint({ label: { key: "resume.tile", values: { tile } }, intent: { tile: String(tile) } });
  return (
    <div>
      <output aria-label="maps">{myMaps.join(",")}</output>
      <output aria-label="grid">{String(grid)}</output>
      <output aria-label="zoom">{String(zoom)}</output>
      <output aria-label="focused">{focused}</output>
      <output aria-label="missing">{status === "ready" ? languageDifference(["en"], languages).missing.join(",") : "…"}</output>
      <output aria-label="problem">{problem}</output>
      <button type="button" onClick={() => setMyMaps([...myMaps, "m2"])}>Pin</button>
      <button type="button" onClick={() => setGrid(false)}>No grid</button>
      <button type="button" onClick={() => setZoom(zoom * 2)}>Zoom in</button>
      <button type="button" onClick={() => setTile(tile + 1)}>Next</button>
      <button type="button" onClick={() => openDocument("cast-1", { intent: { character: "aiko" } })}>Cast</button>
      <button
        type="button"
        onClick={() => {
          try {
            setCharacters(["c1"]);
          } catch (error) {
            setProblem((error as Error).message);
          }
        }}
      >
        Foreign
      </button>
    </div>
  );
}

/**
 * A view with a tool kept in its view state and the zoom kept as a preference.
 *
 * @returns the view
 */
function ToolView(): ReactElement {
  const [tool, setTool] = useViewState("tool", "hand");
  const [zoom, setZoom] = usePreference(prefs.zoom);
  return (
    <div>
      <output aria-label="tool">{tool}</output>
      <output aria-label="zoom">{String(zoom)}</output>
      <button type="button" onClick={() => setTool("brush")}>Brush</button>
      <button type="button" onClick={() => setZoom(zoom * 2)}>Zoom in</button>
    </div>
  );
}

/** The map editor's view definition. */
const mapEditor: DocumentViewDefinition<MapContent> = {
  id: "map-editor",
  documentType: MAP,
  load: async () => MapView,
};

/** The map editor's module. */
const tilemap = defineModule({ id: "acme.tilemap", views: [mapEditor], preferences: prefs });

/** A map with one tile. */
const CONTENT: MapContent = { tiles: ["A1"], signs: ["en"] };

describe("preferences", () => {
  test("read the stored value, fall back to the default, and change the module's own as the module", async () => {
    const host = createFakeHost({ preferences: { project: { "acme.tilemap": { myMaps: ["m1"] } } } });
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });

    expect(view.getByLabelText("maps").textContent).toBe("m1");
    expect(view.getByLabelText("grid").textContent).toBe("true");
    await view.user.click(view.getByRole("button", { name: "Pin" }));
    await view.user.click(view.getByRole("button", { name: "No grid" }));

    expect(view.getByLabelText("maps").textContent).toBe("m1,m2");
    expect(view.getByLabelText("grid").textContent).toBe("false");
    expect(host.preferenceWrites).toEqual([
      { scope: "project", namespace: "acme.tilemap", key: "myMaps", value: ["m1", "m2"], module: "acme.tilemap" },
      { scope: "person", namespace: "acme.tilemap", key: "grid", value: false, module: "acme.tilemap" },
    ]);
  });

  test("a value of another shape reads as the default, and a change from elsewhere re-renders", async () => {
    const host = createFakeHost({ preferences: { project: { "acme.tilemap": { myMaps: "not a list" } } } });
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });
    expect(view.getByLabelText("maps").textContent).toBe("");

    act(() => host.setPreferences("project", "acme.tilemap", { myMaps: ["m9"] }));

    expect(view.getByLabelText("maps").textContent).toBe("m9");
  });

  test("a module cannot change another module's preferences", async () => {
    const host = createFakeHost();
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });

    await view.user.click(view.getByRole("button", { name: "Foreign" }));

    expect(view.getByLabelText("problem").textContent).toContain("acme.tilemap cannot change the preference characters");
    expect(host.preferenceWrites).toEqual([]);
  });

  test("definitions check their module and keys, and the helpers parse defensively", () => {
    expect(() => definePreferences("Not a module", {})).toThrow(/module id/u);
    expect(() => definePreferences("acme.tilemap", { "1bad": preference.boolean({ scope: "person" }) })).toThrow(/1bad/u);
    expect(readPreference({ style: "pixel" }, prefs.style)).toBe("pixel");
    expect(readPreference({ style: "neon" }, prefs.style)).toBeNull();
    expect(readPreference({ grid: "yes" }, prefs.grid)).toBe(true);
    expect(readPreference({ language: "ja" }, SHELL_PREFERENCES.language)).toBe("ja");
    expect(readPreference({ language: "<b>" }, SHELL_PREFERENCES.language)).toBeNull();
    expect(prefs.style.definition.options).toEqual([
      { value: "pixel", label: "prefs.pixel" },
      { value: "painted", label: "painted" },
    ]);
    const throwing = definePreferences("acme.tilemap", {
      odd: preference.json<number>(() => {
        throw new Error("broken parser");
      }, { scope: "person", default: 7 }),
    });
    expect(readPreference({ odd: 1 }, throwing.odd)).toBe(7);
  });

  test("a document preference is kept per document, apart from the project's, and never labeled", async () => {
    const host = createFakeHost();
    const first = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });
    await first.user.click(first.getByRole("button", { name: "Zoom in" }));
    expect(first.getByLabelText("zoom").textContent).toBe("2");
    expect(host.preferences("document", "acme.tilemap", first.documentId)).toEqual({ zoom: 2 });
    expect(host.preferences("project", "acme.tilemap")).toEqual({});
    expect(host.preferenceWrites).toEqual([{ scope: "document", documentId: first.documentId, namespace: "acme.tilemap", key: "zoom", value: 2, module: "acme.tilemap" }]);
    first.unmount();

    const other = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });
    expect(other.getByLabelText("zoom").textContent).toBe("1");
    other.unmount();
    const again = await renderView(mapEditor, { content: CONTENT, module: tilemap, host, reopen: first.documentId });
    expect(again.getByLabelText("zoom").textContent).toBe("2");

    expect(() => preference.boolean({ scope: "document", label: "prefs.zoom" })).toThrow(/How I work here/u);
    expect(readDocumentPreferenceScope(documentPreferenceScope("p1", "d1"))).toEqual({ projectId: "p1", documentId: "d1" });
    expect(readDocumentPreferenceScope("p1")).toBeNull();
    expect(readDocumentPreferenceScope(null)).toBeNull();
  });

  test("a reopened document starts its view afresh, as a reload does: the view's own state is gone, the preferences are back", async () => {
    const host = createFakeHost();
    const first = await renderView(ToolView, { documentType: MAP, content: CONTENT, module: tilemap, host });
    await first.user.click(first.getByRole("button", { name: "Brush" }));
    await first.user.click(first.getByRole("button", { name: "Zoom in" }));
    expect(first.getByLabelText("tool").textContent).toBe("brush");
    first.unmount();

    const again = await renderView(ToolView, { documentType: MAP, content: CONTENT, module: tilemap, host, reopen: first.documentId });
    expect(again.getByLabelText("tool").textContent, "the view state lived in the page the reload left").toBe("hand");
    expect(again.getByLabelText("zoom").textContent, "the preference lives with the host").toBe("2");
  });

  test("defineModule refuses preferences of another namespace", () => {
    expect(() => defineModule({ id: "acme.tilemap", views: [], preferences: foreign })).toThrow(/belongs to "acme.dialogue"/u);
    expect(defineModule({ id: "acme.tilemap", views: [], preferences: prefs }).preferences?.["grid"]).toBe(prefs.grid);
  });
});

describe("intents, resume points and languages", () => {
  test("the view opens on the intent of every opening", async () => {
    const host = createFakeHost();
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host, intent: { queue: "empty-chunks", region: "Cave" } });
    expect(view.getByLabelText("focused").textContent).toBe("Cave");

    act(() => host.openDocument(host.server.list().at(0)?.id ?? "", { queue: "empty-chunks", region: "Lake" }));

    expect(view.getByLabelText("focused").textContent).toBe("Lake");
  });

  test("the view reports its resume point when it changes, as its module, and opens other documents", async () => {
    const host = createFakeHost();
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });
    await view.user.click(view.getByRole("button", { name: "Next" }));
    await view.user.click(view.getByRole("button", { name: "Cast" }));

    expect(host.resumePoints).toEqual([
      { documentId: "document-1", module: "acme.tilemap", point: { label: { key: "resume.tile", values: { tile: 1 } }, intent: { tile: "1" } } },
      { documentId: "document-1", module: "acme.tilemap", point: { label: { key: "resume.tile", values: { tile: 2 } }, intent: { tile: "2" } } },
    ]);
    expect(host.openedDocuments).toEqual([{ documentId: "cast-1", intent: { character: "aiko" } }]);
  });

  test("the project's languages show what a document lacks, and follow a change", async () => {
    const host = createFakeHost({ projectLanguages: { source: "en", languages: ["en", "ja"] } });
    const view = await renderView(mapEditor, { content: CONTENT, module: tilemap, host });
    expect(view.getByLabelText("missing").textContent).toBe("ja");

    act(() => host.setProjectLanguages({ source: "en", languages: ["en", "ja", "de"] }));

    expect(view.getByLabelText("missing").textContent).toBe("ja,de");
  });

  test("languageDifference compares without case and lists each language once", () => {
    expect(languageDifference(["EN", "fr", "FR"], { source: "en", languages: ["en", "de"] })).toEqual({ missing: ["de"], extra: ["fr"] });
    expect(languageDifference([], { source: null, languages: [] })).toEqual({ missing: [], extra: [] });
  });
});
