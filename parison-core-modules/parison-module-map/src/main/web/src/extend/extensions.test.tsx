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
 * Tests of the map's UI API with a contributing module in the SDK's fake host: an overlay, tools, an inspector
 * section, an action, a view setting and a status item in the map view, and the stage and the location field in the
 * contributor's own view. Each works, writes only through the host's actions, and is switched off with a note when it
 * throws while the map goes on.
 *
 * @packageDocumentation
 */

import { contribute, defineMessages, defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type {
  LocationRef,
  MapActionResult,
  MapCommandImplementation,
  MapOverlayImplementation,
  MapStatusProps,
  MapToolImplementation,
  ObjectInspectorProps,
  ObjectRef,
  WorldPoint,
} from "../api.ts";
import { MAP } from "../documents.ts";
import definition from "../index.ts";
import { StageEnvironmentContext } from "../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../view/fixture.test-support.ts";
import { MapView } from "../view/MapView.tsx";

/** The map document of the tests. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** The door of the fixture. */
const DOOR = "019a0000-0000-7000-8000-0000000000d1";

/** An NPC spot added to the fixture, a point of the contributed kind. */
const SPOT = "019a0000-0000-7000-8000-0000000000e1";

/** The kind the contributing module declares, as the server describes it. */
const SPOT_KIND = {
  contributor: "acme.npc",
  data: {
    name: "spot",
    displayName: { en: "NPC spot", de: "NPC-Platz", ja: "NPC の位置" },
    icon: "user-round",
    shapes: ["point"],
    defaultShape: "point",
    tmxType: "npc_spot",
    location: true,
    schema: {
      closed: true,
      fields: [{ name: "facing", type: "enum", label: { en: "Facing" }, required: false, default: "down", values: ["down", "up", "left", "right"], storage: "string" }],
    },
  },
};

/** What the contributor's code did, for the assertions. */
const record: { results: MapActionResult<ObjectRef>[]; settings: unknown[] } = { results: [], settings: [] };

/** The contributor's strings. */
const npcMessages = defineMessages({
  en: {
    overlay: { spots: "NPC spots", broken: "Broken overlay" },
    tool: { place: "Place NPC spot", wrong: "Place a wrong spot", broken: "Broken tool" },
    section: { schedule: "Schedule", broken: "Broken section" },
    command: { faceUp: "Face up", late: "Count later" },
    setting: { night: "Night preview" },
  },
});

/** The overlay: a mark on the door's cell, with words that follow the night preview. */
const spotsOverlay: MapOverlayImplementation<{ readonly night: boolean }> = {
  useData: (map) => {
    const night = map.settings.night === true;
    record.settings.push(map.settings.night);
    return useMemo(() => ({ night }), [night]);
  },
  drawChunk(painter, _chunk, data) {
    painter.rect({ x: 32, y: 32, width: 16, height: 16 }, { fill: "progress", opacity: 0.3, description: data.night ? "Spot at night" : "Spot by day" });
  },
  hit(at: WorldPoint, data) {
    return at.x >= 32 && at.x < 48 && at.y >= 32 && at.y < 48 ? { label: data.night ? "Baker sleeps here" : "Baker works here" } : null;
  },
};

/** An overlay whose data hook throws. */
const brokenOverlay: MapOverlayImplementation<null> = {
  useData: () => {
    throw new Error("the overlay's data broke");
  },
};

/**
 * Makes a tool that places a spot with the given fields on a click or Enter.
 *
 * @param fields - the fields
 * @returns the tool
 */
function placer(fields: Readonly<Record<string, string>>): MapToolImplementation<WorldPoint | null> {
  return {
    init: () => null,
    onInput(event, hover, actions) {
      if ((event.kind === "apply" || (event.kind === "release" && !event.moved)) && event.point !== null) {
        const placed = actions.createObject("acme.npc:spot", { shape: "point", at: event.point }, { name: "Baker", fields });
        record.results.push(placed);
        actions.setStatus(placed.ok ? "Placed" : placed.refusal);
        return hover;
      }
      return event.kind === "hover" ? event.point : event.kind === "leave" ? null : hover;
    },
    drawPreview(painter, hover) {
      if (hover !== null) {
        painter.circle(hover, 6, { stroke: "accent", description: "New NPC spot" });
      }
    },
    describe: (hover) => (hover === null ? null : `New NPC spot at ${String(hover.x)}, ${String(hover.y)}`),
  };
}

/** A tool that throws on its first input. */
const brokenTool: MapToolImplementation<null> = {
  init: () => null,
  onInput() {
    throw new Error("the tool broke");
  },
};

/**
 * The inspector section: what the module knows of the spot, and a button that changes it through the host.
 *
 * @param props - the object, the map and the actions
 * @returns the section
 */
function Schedule(props: ObjectInspectorProps): ReactElement {
  return (
    <div>
      <p>Schedule of {props.object.name}, facing {props.object.properties.facing ?? "down"}</p>
      <button type="button" onClick={() => record.results.push(props.actions.setProperty(props.object.ref, "facing", "left"))}>
        Face left
      </button>
    </div>
  );
}

/**
 * A section that throws while rendering.
 *
 * @throws Error always, as a section with a bug would
 */
function BrokenSection(): ReactElement {
  throw new Error("the section broke");
}

/** An action whose work fails after it returned, as an asynchronous `run` does. */
const lateFailure: MapCommandImplementation = {
  run() {
    return Promise.reject(new Error("the late action broke")) as unknown as undefined;
  },
};

/** The action: turns every selected spot up. */
const faceUp: MapCommandImplementation = {
  run(context, actions) {
    for (const object of context.selection) {
      record.results.push(actions.setProperty(object.ref, "facing", "up"));
    }
  },
};

/**
 * The status item: the biome of the cell, as a generator would know it.
 *
 * @param props - the map and the cell
 * @returns the item
 */
function Biome(props: MapStatusProps): ReactElement | null {
  return props.cell === null ? null : <span>Biome meadow at {props.cell.x}, {props.cell.y}</span>;
}

/** The contributor's own document type, whose view embeds the map. */
const NPC = documentType<unknown>("acme.npc", "npc");

/**
 * The contributor's view: the map stage and a location field.
 *
 * @returns the view
 */
function NpcView(): ReactElement {
  const [home, setHome] = useState<LocationRef | null>({ map: { document: MAP_ID }, object: DOOR });
  const [picked, setPicked] = useState("nothing");
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <ProvidedOutlet
        slot="core.map/stage@1"
        props={{ map: MAP_ID, label: "Harbor stage", interactive: "pick", onPick: (pick) => setPicked(`${String(pick.cell.x)},${String(pick.cell.y)}`) }}
        absent={<p>No map module</p>}
        fallback={<p>The stage failed</p>}
      />
      <ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: setHome, label: "Home" }} absent={<p>No map module</p>} />
      <output aria-label="home">{home === null ? "none" : `${home.map.document}#${home.object}`}</output>
      <output aria-label="picked">{picked}</output>
    </StageEnvironmentContext>
  );
}

/**
 * A contributor's view whose location starts empty and takes a chosen value a moment later, as a store that saves
 * first does.
 *
 * @returns the view
 */
function LateNpcView(): ReactElement {
  const [home, setHome] = useState<LocationRef | null>(null);
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: (next) => void Promise.resolve().then(() => setHome(next)), label: "Home" }} absent={<p>No map module</p>} />
      <output aria-label="home">{home === null ? "none" : `${home.map.document}#${home.object}`}</output>
    </StageEnvironmentContext>
  );
}

/** A place without a class on the harbor map, the old well. */
const WELL = "019a0000-0000-7000-8000-0000000000e2";

/**
 * A contributor's view whose location starts at the old well, a place without a class.
 *
 * @returns the view
 */
function WellNpcView(): ReactElement {
  const [home, setHome] = useState<LocationRef | null>({ map: { document: MAP_ID }, object: WELL });
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: setHome, label: "Home" }} absent={<p>No map module</p>} />
    </StageEnvironmentContext>
  );
}

/**
 * A contributor's view whose empty location another part of the page can set, as a peer's edit would.
 *
 * @returns the view
 */
function RemoteNpcView(): ReactElement {
  const [home, setHome] = useState<LocationRef | null>(null);
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <ProvidedOutlet slot="core.map/location-field@1" props={{ value: home, onChange: setHome, label: "Home" }} absent={<p>No map module</p>} />
      <button type="button" onClick={() => setHome({ map: { document: MAP_ID }, object: DOOR })}>Set from elsewhere</button>
    </StageEnvironmentContext>
  );
}

/** The contributing module. */
const npcModule = defineModule({
  id: "acme.npc",
  messages: npcMessages,
  views: [{ id: "npc", documentType: NPC, load: async () => NpcView }],
  contributions: [
    contribute("core.map/overlays@1", "spots", { title: "overlay.spots", group: "gameplay", load: async () => spotsOverlay as MapOverlayImplementation<unknown> }),
    contribute("core.map/overlays@1", "broken", { title: "overlay.broken", group: "checks", load: async () => brokenOverlay as MapOverlayImplementation<unknown> }),
    contribute("core.map/tools@1", "place", { title: "tool.place", icon: "user-round", key: "n", kinds: ["acme.npc:spot"], load: async () => placer({ facing: "up" }) as MapToolImplementation<unknown> }),
    contribute("core.map/tools@1", "wrong", { title: "tool.wrong", icon: "flag", key: "m", load: async () => placer({ facing: "sideways" }) as MapToolImplementation<unknown> }),
    contribute("core.map/tools@1", "broken", { title: "tool.broken", icon: "skull", key: "j", load: async () => brokenTool as MapToolImplementation<unknown> }),
    contribute("core.map/tools@1", "taken", { title: "tool.broken", icon: "skull", key: "b", kinds: ["acme.other:thing"], load: async () => brokenTool as MapToolImplementation<unknown> }),
    contribute("core.map/inspectors@1", "schedule", { kinds: ["acme.npc:spot"], title: "section.schedule", load: async () => Schedule }),
    contribute("core.map/inspectors@1", "broken", { kinds: ["acme.npc:spot"], title: "section.broken", load: async () => BrokenSection }),
    contribute("core.map/commands@1", "face-up", { title: "command.faceUp", icon: "user-round", needs: "selection", kinds: ["acme.npc:spot"], load: async () => faceUp }),
    contribute("core.map/commands@1", "late", { title: "command.late", icon: "flag", load: async () => lateFailure }),
    contribute("core.map/view-settings@1", "night", { kind: "switch", title: "setting.night", initial: false }),
    contribute("core.map/status@1", "biome", { load: async () => Biome }),
  ],
});

/**
 * The fixture's map with Places unlocked and an NPC spot on it.
 *
 * @param extra - further objects of the first bucket of Places, by id
 * @returns the content
 */
function content(extra: Readonly<Record<string, unknown>> = {}): typeof MAP_CONTENT {
  const head = MAP_CONTENT.head as { readonly layers: readonly Record<string, unknown>[] };
  const parts = MAP_CONTENT.parts as Record<string, unknown>;
  const bucket = parts["objects/places/0,0"] as Record<string, unknown>;
  return {
    ...MAP_CONTENT,
    head: { ...head, layers: head.layers.map((layer) => (layer.id === "places" ? { ...layer, locked: false } : layer)) },
    parts: { ...parts, "objects/places/0,0": { ...bucket, [SPOT]: { x: 80, y: 80, tmxId: 4, order: "00003", name: "Baker", type: "npc_spot", shape: "point", properties: [{ name: "facing", type: "string", value: "down" }] }, ...extra } },
  } as unknown as typeof MAP_CONTENT;
}

/**
 * The map view with fake canvases.
 *
 * @returns the view
 */
function TestedMap(): ReactElement {
  return (
    <StageEnvironmentContext value={fakeStage()}>
      <MapView />
    </StageEnvironmentContext>
  );
}

/**
 * Renders the map view with the contributing module installed and its kind described, Places active.
 *
 * @returns the rendered view
 */
async function renderMap(): Promise<Awaited<ReturnType<typeof renderView>>> {
  const host = createFakeHost({
    modules: [npcModule],
    assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }],
    extensions: { "core.map/object-kinds@1": [SPOT_KIND] },
  });
  const view = await renderView(TestedMap, { documentType: MAP, content: content(), parted: true, module: definition, host });
  await view.host.clock.advance(0);
  await view.findByRole("application");
  await view.user.click(view.getByRole("treeitem", { name: /^Places/ }));
  await view.host.clock.advance(0);
  return view;
}

/**
 * Moves the keyboard cursor to a cell from the middle of the view.
 *
 * @param map - the map's region
 * @param x - the column
 * @param y - the row
 */
function walkTo(map: HTMLElement, x: number, y: number): void {
  fireEvent.keyDown(map, { key: "ArrowRight" });
  fireEvent.keyDown(map, { key: "Home" });
  for (let row = 20; row > y; row--) {
    fireEvent.keyDown(map, { key: "ArrowUp" });
  }
  for (let column = 0; column < x; column++) {
    fireEvent.keyDown(map, { key: "ArrowRight" });
  }
}

/**
 * Returns the object operations the view sent.
 *
 * @param view - the rendered view
 * @returns the kinds and payloads, in order
 */
function sentObjects(view: Awaited<ReturnType<typeof renderView>>): { readonly kind: string; readonly data: Record<string, unknown> }[] {
  return view.host.live
    .sent(view.documentId)
    .filter((op) => op.kind.startsWith("objects."))
    .map((op) => ({ kind: op.kind, data: op.data as Record<string, unknown> }));
}

/**
 * Selects the NPC spot with the select tool at its cell.
 *
 * @param view - the rendered view
 */
async function selectSpot(view: Awaited<ReturnType<typeof renderView>>): Promise<void> {
  const map = view.getByRole("application");
  fireEvent.keyDown(map, { key: "s" });
  walkTo(map, 5, 5);
  fireEvent.keyDown(map, { key: "Enter" });
  await view.host.clock.advance(0);
}

describe("the map's UI API in the map view", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
    record.results = [];
    record.settings = [];
  });

  test("an overlay is listed by group, switched on by the person, and its words reach the cursor and the status bar", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("button", { name: /Overlays/ }));
    const item = await view.findByRole("menuitemcheckbox", { name: /NPC spots/ });
    expect(item.getAttribute("aria-checked")).toBe("false");
    expect(view.getByText("Gameplay")).toBeTruthy();
    await view.user.click(item);
    fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
    await view.host.clock.advance(0);
    const map = view.getByRole("application");
    walkTo(map, 2, 2);
    await waitFor(() => expect(view.container.querySelector("[data-overlay-words]")?.textContent).toBe("Baker works here"));
    expect(view.host.preferences("project", "core.map").overlays).toEqual({ "acme.npc:spots": true });
  });

  test("a view setting sits beside the view's own and reaches the module's overlay as the map's settings", async () => {
    const view = await renderMap();
    const night = view.getByRole("button", { name: "Night preview" });
    expect(night.getAttribute("aria-pressed")).toBe("false");
    await view.user.click(view.getByRole("button", { name: /Overlays/ }));
    await view.user.click(await view.findByRole("menuitemcheckbox", { name: /NPC spots/ }));
    fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
    await view.user.click(night);
    expect(night.getAttribute("aria-pressed")).toBe("true");
    walkTo(view.getByRole("application"), 2, 2);
    await waitFor(() => expect(view.container.querySelector("[data-overlay-words]")?.textContent).toBe("Baker sleeps here"));
    expect(record.settings).toContain(true);
  });

  test("an overlay that throws is switched off with a note in the menu, reported against its module, and the map goes on", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("button", { name: /Overlays/ }));
    await view.user.click(await view.findByRole("menuitemcheckbox", { name: /Broken overlay/ }));
    fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
    await view.host.clock.advance(0);
    await waitFor(() => expect(view.host.contributionFailures.some((failure) => failure.key.startsWith("acme.npc:broken"))).toBe(true));
    expect(view.getByRole("application")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: /Overlays/ }));
    const item = await view.findByRole("menuitemcheckbox", { name: /Broken overlay/ });
    expect(item.textContent).toContain("Stopped working, switched off");
    expect(item.getAttribute("aria-disabled")).toBe("true");
  });

  test("a tool joins the rail in its own group with its free key, places through the host as one labeled step", async () => {
    const view = await renderMap();
    const rail = view.getByRole("toolbar", { name: "Tools" });
    const group = within(rail).getByRole("group", { name: "Tools from modules" });
    expect(within(group).getByRole("button", { name: "Place NPC spot (N)" })).toBeTruthy();
    // A tool whose kinds no module declares is not shown; a key the map uses is never taken.
    expect(within(group).queryAllByRole("button").length).toBe(3);
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "n" });
    await view.host.clock.advance(0);
    await waitFor(() => expect(within(group).getByRole("button", { name: "Place NPC spot (N)" }).getAttribute("aria-pressed")).toBe("true"));
    walkTo(map, 6, 7);
    await view.host.clock.advance(0);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const created = sentObjects(view);
    expect(created.map((op) => op.kind)).toEqual(["objects.create"]);
    const object = created[0]?.data.object as Record<string, unknown>;
    expect(object.type).toBe("npc_spot");
    expect(object.shape).toBe("point");
    expect(object.name).toBe("Baker");
    expect(object.properties).toEqual([{ name: "facing", type: "string", value: "up" }]);
    expect(record.results[0]?.ok).toBe(true);
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Placed NPC spot in Places" })).toBeTruthy());
    await waitFor(() => expect(view.container.querySelector("[data-hint]")?.textContent).toBe("Placed"));
    expect(view.host.shortcutsOf(view.documentId)?.some((group) => group.title === "Tools from modules" && group.shortcuts.some((each) => each.keys === "N"))).toBe(true);
  });

  test("a value that does not fit the kind's schema is refused with words, and nothing is sent", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "m" });
    await view.host.clock.advance(0);
    walkTo(map, 6, 7);
    await view.host.clock.advance(0);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect(sentObjects(view)).toEqual([]);
    const result = record.results[0];
    expect(result?.ok).toBe(false);
    expect(result !== undefined && !result.ok ? result.refusal : "").toBe("Facing: This is not one of the choices.");
  });

  test("a tool that throws is switched off, reported, and the person is back on the tool before", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    fireEvent.keyDown(map, { key: "j" });
    await view.host.clock.advance(0);
    walkTo(map, 3, 3);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(0);
    const rail = view.getByRole("toolbar", { name: "Tools" });
    await waitFor(() => expect(within(rail).getByRole("button", { name: "Broken tool: stopped working, switched off" }).hasAttribute("disabled")).toBe(true));
    expect(within(rail).getByRole("button", { name: "Select objects (S)" }).getAttribute("aria-pressed")).toBe("true");
    expect(view.host.contributionFailures.some((failure) => failure.key.startsWith("acme.npc:broken"))).toBe(true);
    expect(sentObjects(view)).toEqual([]);
  });

  test("an inspector section shows for objects of its kind, acts through the host, and a broken one is contained", async () => {
    const view = await renderMap();
    await selectSpot(view);
    const section = await view.findByRole("region", { name: "Schedule" });
    await waitFor(() => expect(within(section).getByText("Schedule of Baker, facing down")).toBeTruthy());
    const broken = view.getByRole("region", { name: "Broken section" });
    await waitFor(() => expect(within(broken).getByText("This section stopped working and was switched off.")).toBeTruthy());
    // The kind's schema types its properties before the class's.
    expect(view.getByText("Properties of NPC spot")).toBeTruthy();
    expect(view.getByRole("heading", { name: "Baker (NPC spot)" })).toBeTruthy();
    await view.user.click(within(section).getByRole("button", { name: "Face left" }));
    await view.host.clock.advance(100);
    const changed = sentObjects(view).at(-1);
    expect(changed?.kind).toBe("objects.update");
    expect((changed?.data.changes as Record<string, unknown>).properties).toEqual([{ name: "facing", type: "string", value: "left" }]);
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Changed Baker" })).toBeTruthy());
  });

  test("an action is offered for a selection of its kinds, runs through the host, and the status bar shows module facts", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("button", { name: "Actions from modules" }));
    const offered = await view.findByRole("menuitem", { name: /Face up/ });
    expect(offered.getAttribute("aria-disabled")).toBe("true");
    expect(offered.textContent).toContain("Select objects first");
    fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
    await selectSpot(view);
    await view.user.click(view.getByRole("button", { name: "Actions from modules" }));
    await view.user.click(await view.findByRole("menuitem", { name: /Face up/ }));
    await view.host.clock.advance(100);
    await waitFor(() => expect((sentObjects(view).at(-1)?.data.changes as Record<string, unknown> | undefined)?.properties).toEqual([{ name: "facing", type: "string", value: "up" }]));
    await waitFor(() => expect(view.container.querySelector("[data-contributed-status]")?.textContent).toBe("Biome meadow at 5, 5"));
  });

  test("an action whose run fails after it returned is reported against its module, and the person hears of it", async () => {
    const view = await renderMap();
    await view.user.click(view.getByRole("button", { name: "Actions from modules" }));
    await view.user.click(await view.findByRole("menuitem", { name: /Count later/ }));
    await view.host.clock.advance(100);
    await waitFor(() => expect(view.host.contributionFailures.some((failure) => failure.key.startsWith("acme.npc:late"))).toBe(true));
  });

  test("the insert tools place objects of a kind, and its points show the kind's icon in the places list", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    // I picks the point tool only from an object tool; from the look tools it reads the cell.
    fireEvent.keyDown(map, { key: "s" });
    fireEvent.keyDown(map, { key: "i" });
    await view.host.clock.advance(0);
    const bar = view.getByRole("toolbar", { name: "Object options" });
    await view.user.click(within(bar).getByRole("combobox", { name: "Kind" }));
    await view.user.click(await view.findByRole("option", { name: "NPC spot" }));
    walkTo(map, 8, 8);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const created = sentObjects(view).at(-1);
    expect((created?.data.object as Record<string, unknown>).type).toBe("npc_spot");
    expect(view.container.querySelector('[data-icon="user-round"]')).toBeTruthy();
  });

  test("a kind chosen while objects are selected turns those objects into it, as one step that undoes", async () => {
    const view = await renderMap();
    await selectSpot(view);
    const bar = view.getByRole("toolbar", { name: "Object options" });
    // The select tool offers the kind of what is selected, not of new objects.
    const kind = within(bar).getByRole("combobox", { name: "Kind" });
    expect(kind.textContent).toContain("NPC spot");
    await view.user.click(kind);
    await view.user.click(await view.findByRole("option", { name: "Plain object" }));
    await view.host.clock.advance(100);
    const plain = sentObjects(view).at(-1);
    expect(plain?.kind).toBe("objects.update");
    expect((plain?.data.changes as Record<string, unknown>).type).toBe("");
    await waitFor(() => expect(view.getByRole("button", { name: "Undo: Set the kind of 1 object to Plain object" })).toBeTruthy());
    await view.user.click(within(bar).getByRole("combobox", { name: "Kind" }));
    await view.user.click(await view.findByRole("option", { name: "NPC spot" }));
    await view.host.clock.advance(100);
    expect((sentObjects(view).at(-1)?.data.changes as Record<string, unknown>).type).toBe("npc_spot");
  });

  test("a kind chosen right after placing an object turns that object into it, and new ones too", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    fireEvent.keyDown(map, { key: "i" });
    await view.host.clock.advance(0);
    walkTo(map, 8, 8);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const placed = sentObjects(view).at(-1);
    expect((placed?.data.object as Record<string, unknown>).type).toBeUndefined();
    const bar = view.getByRole("toolbar", { name: "Object options" });
    await view.user.click(within(bar).getByRole("combobox", { name: "Kind" }));
    await view.user.click(await view.findByRole("option", { name: "NPC spot" }));
    await view.host.clock.advance(100);
    const changed = sentObjects(view).at(-1);
    expect(changed?.kind).toBe("objects.update");
    expect(changed?.data.id).toBe(placed?.data.id);
    expect((changed?.data.changes as Record<string, unknown>).type).toBe("npc_spot");
    fireEvent.keyDown(map, { key: "Escape" });
    walkTo(map, 9, 9);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    expect((sentObjects(view).at(-1)?.data.object as Record<string, unknown>).type).toBe("npc_spot");
  });

  test("the inspector offers the kinds that fit an object as its class", async () => {
    const view = await renderMap();
    const map = view.getByRole("application");
    fireEvent.keyDown(map, { key: "s" });
    fireEvent.keyDown(map, { key: "i" });
    await view.host.clock.advance(0);
    walkTo(map, 8, 8);
    fireEvent.keyDown(map, { key: "Enter" });
    await view.host.clock.advance(100);
    const form = await view.findByRole("form", { name: /object/i });
    const field = within(form).getByRole("combobox", { name: "Class" });
    await view.user.clear(field);
    await view.user.click(field);
    expect(await view.findByRole("option", { name: /NPC spot/ })).toBeTruthy();
  });
});

describe("the provided components in another module's view", () => {
  afterEach(() => {
    cleanup();
    localStorage.clear();
  });

  /**
   * Renders the contributor's view with the map module installed and the map in the project.
   *
   * @param component - the view to render
   * @param extra - further objects of the map, by id
   * @returns the rendered view
   */
  async function renderNpc(component: () => ReactElement = NpcView, extra: Readonly<Record<string, unknown>> = {}): Promise<Awaited<ReturnType<typeof renderView>>> {
    const host = createFakeHost({
      modules: [definition],
      assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }],
      extensions: { "core.map/object-kinds@1": [SPOT_KIND] },
      references: { "core.map/location": { [`${MAP_ID}#${DOOR}`]: { inUse: true, documents: [{ id: "q1", module: "acme.quest", type: "quest", name: "Bakery", location: "" }], inTrash: false } } },
    });
    const view = await renderView(component, {
      documentType: NPC,
      content: {},
      module: npcModule,
      host,
      projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content: content(extra) }],
    });
    await view.host.clock.advance(0);
    return view;
  }

  test("the stage shows the map read only, and a pick by the keyboard reaches the embedder", async () => {
    const view = await renderNpc();
    const stage = await view.findByRole("application", { name: "Harbor stage" });
    fireEvent.keyDown(stage, { key: "ArrowRight" });
    fireEvent.keyDown(stage, { key: "Enter" });
    await waitFor(() => expect(view.getByLabelText("picked").textContent).not.toBe("nothing"));
    expect(view.host.live.sent(MAP_ID)).toEqual([]);
  });

  test("a drag with the right button pans the stage and picks nothing", async () => {
    const view = await renderNpc();
    const stage = await view.findByRole("application", { name: "Harbor stage" });
    const click = async (): Promise<readonly number[]> => {
      fireEvent.pointerDown(stage, { pointerId: 1, button: 0, clientX: 160, clientY: 120 });
      fireEvent.pointerUp(stage, { pointerId: 1, button: 0, clientX: 160, clientY: 120 });
      await waitFor(() => expect(view.getByLabelText("picked").textContent).not.toBe("nothing"));
      return (view.getByLabelText("picked").textContent ?? "").split(",").map(Number);
    };
    const before = await click();
    fireEvent.pointerDown(stage, { pointerId: 2, button: 2, clientX: 160, clientY: 120 });
    fireEvent.pointerMove(stage, { pointerId: 2, button: 2, clientX: 96, clientY: 120 });
    fireEvent.pointerUp(stage, { pointerId: 2, button: 2, clientX: 96, clientY: 120 });
    expect(view.getByLabelText("picked").textContent).toBe(before.join(","));
    const after = await click();
    expect(after[1]).toBe(before[1]);
    expect(after[0]).toBeGreaterThan(before[0] ?? 0);
  });

  test("a camera that follows a point with the zoom kept keeps the zoom the person chose", async () => {
    /**
     * A view whose stage starts at zoom 1 and follows a point that a button moves, keeping the zoom.
     *
     * @returns the view
     */
    function FollowView(): ReactElement {
      const [x, setX] = useState(200);
      const [picked, setPicked] = useState("nothing");
      return (
        <StageEnvironmentContext value={fakeStage()}>
          <ProvidedOutlet
            slot="core.map/stage@1"
            props={{ map: MAP_ID, label: "Following stage", interactive: "pick", camera: { center: { x, y: 200 }, zoom: x === 200 ? 1 : "keep" }, onPick: (pick) => setPicked(String(pick.cell.x)) }}
          />
          <button type="button" onClick={() => setX(264)}>
            Walk on
          </button>
          <output aria-label="picked">{picked}</output>
        </StageEnvironmentContext>
      );
    }
    const view = await renderNpc(FollowView);
    const stage = await view.findByRole("application", { name: "Following stage" });
    const click = async (): Promise<number> => {
      const was = view.getByLabelText("picked").textContent;
      fireEvent.pointerDown(stage, { pointerId: 1, button: 0, clientX: 288, clientY: 120 });
      fireEvent.pointerUp(stage, { pointerId: 1, button: 0, clientX: 288, clientY: 120 });
      await waitFor(() => expect(view.getByLabelText("picked").textContent).not.toBe(was));
      return Number(view.getByLabelText("picked").textContent);
    };
    const plain = await click();
    // The test's DOM gives a wheel event no pointer position, so the person zooms in with the key instead.
    fireEvent.keyDown(stage, { key: "+" });
    const zoomed = await click();
    expect(zoomed).not.toBe(plain);
    fireEvent.click(view.getByRole("button", { name: "Walk on" }));
    // Centered on 264 the spot 128 view pixels right of the middle is cell 24 at zoom 1; zoomed in, it lies nearer.
    const center = view.getByLabelText("picked").textContent;
    fireEvent.pointerDown(stage, { pointerId: 3, button: 0, clientX: 160, clientY: 120 });
    fireEvent.pointerUp(stage, { pointerId: 3, button: 0, clientX: 160, clientY: 120 });
    await waitFor(() => expect(view.getByLabelText("picked").textContent).not.toBe(center));
    expect(Number(view.getByLabelText("picked").textContent)).toBe(16);
    const walked = await click();
    expect(walked).toBeLessThan(24);
  });

  test("a live drawing of the embedder that throws is reported against the embedder, and the stage stays", async () => {
    /**
     * A view whose drawing on the stage throws.
     *
     * @returns the view
     */
    function Throwing(): ReactElement {
      return (
        <StageEnvironmentContext value={fakeStage()}>
          <ProvidedOutlet
            slot="core.map/stage@1"
            props={{
              map: MAP_ID,
              label: "Cutscene stage",
              interactive: "none",
              drawLive: () => {
                throw new Error("the actors broke");
              },
            }}
            fallback={<p>The stage failed</p>}
          />
        </StageEnvironmentContext>
      );
    }
    const errors = vi.spyOn(console, "error").mockImplementation(() => undefined);
    try {
      const view = await renderNpc(Throwing);
      await view.findByRole("img", { name: "Cutscene stage" });
      const blamed = (): number => errors.mock.calls.filter((call) => String(call[0]) === "[module acme.npc] a callback it passed to core.map/stage@1 failed").length;
      await waitFor(() => expect(blamed()).toBe(1));
      expect(view.queryByText("The stage failed")).toBeNull();
      expect(view.host.contributionFailures.some((failure) => failure.module === "core.map")).toBe(false);
    } finally {
      errors.mockRestore();
    }
  });

  test("the location field names the place and its map, says where it is used, and a keyboard pick changes it", async () => {
    const view = await renderNpc();
    const field = await view.findByRole("group", { name: "Home" });
    await waitFor(() => expect(within(field).getByText("Bakery door")).toBeTruthy());
    // The name has a line of its own; its class and map follow below.
    expect(within(field).getByText("Door · Sonnenbach")).toBeTruthy();
    await waitFor(() => expect(within(field).getByText("Used in 1 document")).toBeTruthy());
    await view.user.click(within(field).getByRole("button", { name: "Change" }));
    const search = await view.findByRole("combobox", { name: "Search places" });
    // The kind's name finds its places as well as their own names do.
    await view.user.type(search, "npc");
    await waitFor(() => expect(view.getAllByRole("option").map((option) => option.textContent)).toEqual(["Baker"]));
    expect(within(view.getByRole("group", { name: /NPC spot/ })).getByRole("option", { name: "Baker" })).toBeTruthy();
    fireEvent.keyDown(search, { key: "ArrowDown" });
    fireEvent.keyDown(search, { key: "Enter" });
    await waitFor(() => expect(view.getByLabelText("home").textContent).toBe(`${MAP_ID}#${SPOT}`));
  });

  test("the place picker groups places by class with their icons, places without a class last and folded", async () => {
    const well = "019a0000-0000-7000-8000-0000000000e2";
    const view = await renderNpc(NpcView, { [well]: { x: 120, y: 40, tmxId: 5, order: "00004", name: "Old well", shape: "point" } });
    const field = await view.findByRole("group", { name: "Home" });
    await waitFor(() => expect(within(field).getByText("Bakery door")).toBeTruthy());
    await view.user.click(within(field).getByRole("button", { name: "Change" }));
    const list = await view.findByRole("listbox", { name: "Search places" });
    await waitFor(() => expect(within(list).getAllByRole("group").map((group) => group.getAttribute("aria-label"))).toEqual(["Door", "Landmark", "NPC spot"]));
    const spots = within(list).getByRole("group", { name: "NPC spot" });
    expect(spots.querySelector('[data-icon="user-round"]')).toBeTruthy();
    expect(within(list).queryByRole("option", { name: "Old well" })).toBeNull();
    const fold = view.getByRole("button", { name: /Without a class/ });
    expect(fold.getAttribute("aria-expanded")).toBe("false");
    expect(list.contains(fold)).toBe(false);
    await view.user.click(fold);
    expect(within(list).getAllByRole("group").map((group) => group.getAttribute("aria-label"))).toEqual(["Door", "Landmark", "NPC spot", "Without a class"]);
    expect(within(list).getByRole("option", { name: "Old well" })).toBeTruthy();
  });

  test("the focus goes back to the location field when the picker closes, by Cancel and by choosing", async () => {
    const view = await renderNpc();
    const field = await view.findByRole("group", { name: "Home" });
    await waitFor(() => expect(within(field).getByText("Bakery door")).toBeTruthy());
    await view.user.click(within(field).getByRole("button", { name: "Change" }));
    await view.findByRole("combobox", { name: "Search places" });
    await view.user.click(view.getByRole("button", { name: "Cancel" }));
    await waitFor(() => expect(document.activeElement).toBe(within(field).getByRole("button", { name: "Change" })));
    await view.user.click(within(field).getByRole("button", { name: "Change" }));
    const search = await view.findByRole("combobox", { name: "Search places" });
    await view.user.type(search, "npc");
    await waitFor(() => expect(view.getAllByRole("option").length).toBe(1));
    fireEvent.keyDown(search, { key: "ArrowDown" });
    fireEvent.keyDown(search, { key: "Enter" });
    await waitFor(() => expect(view.getByLabelText("home").textContent).toBe(`${MAP_ID}#${SPOT}`));
    await waitFor(() => expect(document.activeElement).toBe(within(field).getByRole("button", { name: "Change" })));
  });

  test("the picker shows the current place when it has no class, and its fold is no button inside the list", async () => {
    const view = await renderNpc(WellNpcView, { [WELL]: { x: 120, y: 40, tmxId: 5, order: "00004", name: "Old well", shape: "point" } });
    const field = await view.findByRole("group", { name: "Home" });
    await waitFor(() => expect(within(field).getByText("Old well")).toBeTruthy());
    await view.user.click(within(field).getByRole("button", { name: "Change" }));
    const list = await view.findByRole("listbox", { name: "Search places" });
    const current = await within(list).findByRole("option", { name: "Old well" });
    expect(current.getAttribute("aria-selected")).toBe("true");
    const search = view.getByRole("combobox", { name: "Search places" });
    expect(search.getAttribute("aria-activedescendant")).toBe(current.id);
    expect(list.querySelector("button")).toBeNull();
  });

  test("the focus moves to Choose a place after Clear, and a value set elsewhere after a cancel takes no focus", async () => {
    const view = await renderNpc();
    const field = await view.findByRole("group", { name: "Home" });
    await waitFor(() => expect(within(field).getByText("Bakery door")).toBeTruthy());
    await view.user.click(within(field).getByRole("button", { name: "Clear Home" }));
    await waitFor(() => expect(document.activeElement).toBe(within(field).getByRole("button", { name: "Choose a place" })));

    const remote = await renderNpc(RemoteNpcView);
    const empty = (await remote.findAllByRole("group", { name: "Home" })).at(-1);
    if (empty === undefined) {
      throw new Error("no field");
    }
    await remote.user.click(within(empty).getByRole("button", { name: "Choose a place" }));
    await remote.findByRole("combobox", { name: "Search places" });
    await remote.user.click(remote.getByRole("button", { name: "Cancel" }));
    await waitFor(() => expect(document.activeElement).toBe(within(empty).getByRole("button", { name: "Choose a place" })));
    (document.activeElement as HTMLElement).blur();
    fireEvent.click(remote.getAllByRole("button", { name: "Set from elsewhere" }).at(-1) as HTMLElement);
    await waitFor(() => expect(within(empty).getByRole("button", { name: "Change" })).toBeTruthy());
    expect(document.activeElement).toBe(document.body);
  });

  test("the focus reaches the field's Change button when a first choice arrives after the picker closed", async () => {
    const view = await renderNpc(LateNpcView);
    const field = await view.findByRole("group", { name: "Home" });
    await view.user.click(within(field).getByRole("button", { name: "Choose a place" }));
    const search = await view.findByRole("combobox", { name: "Search places" });
    await view.user.type(search, "npc");
    await waitFor(() => expect(view.getAllByRole("option").length).toBe(1));
    fireEvent.keyDown(search, { key: "ArrowDown" });
    fireEvent.keyDown(search, { key: "Enter" });
    await waitFor(() => expect(view.getByLabelText("home").textContent).toBe(`${MAP_ID}#${SPOT}`));
    await waitFor(() => expect(document.activeElement).toBe(within(field).getByRole("button", { name: "Change" })));
  });
});
