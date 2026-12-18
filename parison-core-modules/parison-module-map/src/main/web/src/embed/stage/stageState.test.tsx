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
 * Tests of the state of an embedded stage: a scene in winter and at night shows on this stage only, the newest state
 * wins whatever answers late, and the embedder hears of exactly the state that is drawn.
 *
 * @packageDocumentation
 */

import { contribute, defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor } from "@testing-library/react";
import { StrictMode, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { MapInfo, MapOverlayImplementation, MapStageProps } from "../../api.ts";
import definition from "../../index.ts";
import { layerShows } from "../../render/layers/layers.ts";
import type { RenderLayer } from "../../render/layers/layers.ts";
import type { StageEnvironment } from "../../view/canvas/stage.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

/** The map document of the tests. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** The embedding module's own document type. */
const SCENE = documentType<unknown>("acme.scene", "scene");

/** The maps the overlay was given, the newest last. */
const given: MapInfo[] = [];

/** An overlay that keeps every map it is given. */
const watching: MapOverlayImplementation<MapInfo> = {
  /**
   * Keeps the map it is given.
   *
   * @param map - the map
   * @returns the map
   */
  useData: (map) => {
    if (given.at(-1) !== map) {
      given.push(map);
    }
    return map;
  },
};

/**
 * Hands over the code of the late overlay; it is loaded once, so one test only can wait for it.
 *
 * @returns nothing
 */
let deliver: () => void = () => undefined;

/** Ends once the late overlay's code is handed over. */
const delivered = new Promise<void>((resolve) => {
  deliver = resolve;
});

/** The embedding module, with an overlay and the settings the overlay reads. */
const sceneModule = defineModule({
  id: "acme.scene",
  views: [],
  contributions: [
    contribute("core.map/overlays@1", "watch", { title: "watch", group: "gameplay", load: async () => watching as MapOverlayImplementation<unknown> }),
    contribute("core.map/overlays@1", "late", { title: "late", group: "gameplay", load: () => delivered.then(() => ({ ...watching }) as MapOverlayImplementation<unknown>) }),
    contribute("core.map/view-settings@1", "lights", { kind: "switch", title: "lights", initial: false }),
  ],
});

/** The fake server's side of the host, which its public type leaves out: how parts are read and everything that writes. */
interface ServerSide {
  /** Answers a read of parts. */
  readParts: (documentId: string, request: { readonly keys: readonly string[] }, signal: AbortSignal | undefined) => Promise<unknown>;
  /** Saves parts. */
  readonly saveParts: () => unknown;
  /** Saves a whole document. */
  readonly save: () => unknown;
  /** Takes live changes. */
  readonly applyLive: () => unknown;
}

/** A rendered stage. */
interface Rendered {
  /** The view. */
  readonly view: Awaited<ReturnType<typeof renderView>>;
  /** What every frame showed: the value of cell 2, 2 of each layer that shows, or `null` while it is not there. */
  readonly frames: Readonly<Record<string, number | null>>[];
  /** The part keys read. */
  readonly reads: string[];
  /** How many times the embedder heard that its state shows, with the last frame's picture each time. */
  readonly told: (Readonly<Record<string, number | null>> | undefined)[];
  /** Holds every later read of a layer's parts; the returned function answers or fails them. */
  readonly hold: (layerId: string) => (how?: "answer" | "fail") => void;
  /** Changes the stage's properties. */
  readonly change: (props: Partial<MapStageProps>) => void;
}

/**
 * Names what a frame showed.
 *
 * @param layers - the map's layers
 * @param variants - the selected variants
 * @param bases - their bases
 * @returns the value of cell 2, 2 by layer
 */
function pictureOf(layers: readonly RenderLayer[], variants: ReadonlyMap<string, string>, bases: ReadonlyMap<string, string>): Record<string, number | null> {
  const out: Record<string, number | null> = {};
  for (const layer of layers) {
    if (layer.kind === "tiles" && layerShows(layer, variants, bases)) {
      out[layer.id] = layer.cells.chunk(0, 0)?.[2 * 32 + 2] ?? null;
    }
  }
  return out;
}

/**
 * Renders a stage in another module's view.
 *
 * @param props - the stage's properties beside its map and label
 * @param content - the map
 * @param strict - whether React mounts everything twice
 * @returns the stage
 */
async function renderStage(props: Partial<MapStageProps> = {}, content: unknown = MAP_CONTENT, strict = false): Promise<Rendered> {
  const base = fakeStage();
  const frames: Rendered["frames"] = [];
  const reads: string[] = [];
  const told: Rendered["told"] = [];
  const env: StageEnvironment = {
    ...base,
    renderer: (options) => {
      const renderer = base.renderer(options);
      let layers = options.map.layers;
      let variants = options.variants ?? new Map<string, string>();
      let bases = options.variantBases ?? new Map<string, string>();
      const { setMap, setVariants, render } = { setMap: renderer.setMap.bind(renderer), setVariants: renderer.setVariants.bind(renderer), render: renderer.render.bind(renderer) };
      renderer.setMap = (next) => {
        layers = next.layers;
        setMap(next);
      };
      renderer.setVariants = (next, nextBases) => {
        variants = next;
        bases = nextBases ?? bases;
        setVariants(next, nextBases);
      };
      renderer.render = (...args) => {
        frames.push(pictureOf(layers, variants, bases));
        return render(...args);
      };
      return renderer;
    },
  };
  let change: Rendered["change"] = () => undefined;
  const onShown = (): void => void told.push(frames.at(-1));
  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement {
    const [extra, setExtra] = useState<Partial<MapStageProps>>({ playing: false, onShown, ...props });
    change = (next) => act(() => setExtra((current) => ({ ...current, ...next })));
    const outlet = (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...extra }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    );
    return strict ? <StrictMode>{outlet}</StrictMode> : outlet;
  }
  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const holds: { readonly layerId: string; readonly wait: Promise<"answer" | "fail"> }[] = [];
  const server = host.server as unknown as ServerSide;
  const readParts = server.readParts.bind(server);
  server.readParts = async (documentId, request, signal) => {
    reads.push(...request.keys);
    const held = holds.find(({ layerId }) => request.keys.some((key) => key.split("/")[1] === layerId));
    if (held !== undefined && (await held.wait) === "fail") {
      throw new Error("offline");
    }
    return readParts(documentId, request, signal);
  };
  const view = await renderView(SceneView, {
    documentType: SCENE,
    content: {},
    module: sceneModule,
    host,
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content }],
  });
  await view.host.clock.advance(0);
  return {
    view,
    frames,
    reads,
    told,
    hold: (layerId) => {
      let settle: (how: "answer" | "fail") => void = () => undefined;
      const hold = { layerId, wait: new Promise<"answer" | "fail">((resolve) => (settle = resolve)) };
      holds.push(hold);
      return (how = "answer") => {
        holds.splice(holds.indexOf(hold), 1);
        settle(how);
      };
    },
    change: (next) => change(next),
  };
}

/**
 * Waits until no frame was drawn for a while.
 *
 * @param made - the stage
 */
async function quiet(made: Rendered): Promise<void> {
  let before = -1;
  while (before !== made.frames.length) {
    before = made.frames.length;
    await act(() => new Promise((resolve) => setTimeout(resolve, 80)));
  }
}

/** The stage in winter. */
const WINTER: Partial<MapStageProps> = { state: { variant: { season: "winter" } } };

/** The stage in summer, which is the base. */
const SUMMER: Partial<MapStageProps> = { state: { variant: { season: "summer" } } };

afterEach(() => {
  cleanup();
  given.length = 0;
  vi.restoreAllMocks();
});

describe("the state of a stage", () => {
  test("a variant shows its layers, and back again is the same picture without a read", async () => {
    const made = await renderStage(SUMMER);
    await waitFor(() => expect(made.told).toHaveLength(1));
    const summer = made.frames.at(-1);
    expect(summer).toEqual({ ground: 3 });
    expect(made.reads.some((key) => key.startsWith("tiles/snow/"))).toBe(false);
    made.reads.length = 0;
    made.change(WINTER);
    await waitFor(() => expect(made.told).toHaveLength(2));
    expect(made.frames.at(-1)).toEqual({ ground: 3, snow: 4 });
    expect(new Set(made.reads.map((key) => key.split("/")[1]))).toEqual(new Set(["snow"]));
    made.reads.length = 0;
    made.change(SUMMER);
    await waitFor(() => expect(made.told).toHaveLength(3));
    expect(made.frames.at(-1)).toEqual(summer);
    expect(made.reads).toEqual([]);
  });

  test("nothing of a state is written to the map", async () => {
    const made = await renderStage();
    await waitFor(() => expect(made.told).toHaveLength(1));
    const server = made.view.host.server as unknown as ServerSide;
    const stored = (): string => JSON.stringify(made.view.host.server.get(MAP_ID));
    const writes = [vi.spyOn(server, "saveParts"), vi.spyOn(server, "save"), vi.spyOn(server, "applyLive")];
    const before = stored();
    made.change({ state: { variant: { season: "winter" }, show: { ground: false }, settings: { "acme.scene:lights": true }, moment: { minute: 1320 } } });
    await waitFor(() => expect(made.told).toHaveLength(2));
    await quiet(made);
    expect(made.frames.at(-1)).toEqual({ snow: 4 });
    writes.forEach((write) => expect(write).not.toHaveBeenCalled());
    expect(before).toContain("Sonnenbach");
    expect(stored()).toBe(before);
  });

  test("overlays get the variant, their settings and the moment of the scene", async () => {
    const made = await renderStage({ overlays: ["acme.scene:watch"] });
    await waitFor(() => expect(made.told).toHaveLength(1));
    expect(given.at(-1)).toMatchObject({ variant: { season: "summer" }, settings: { lights: false } });
    expect(given.at(-1)?.moment).toBeUndefined();
    made.change({ state: { variant: { season: "winter" }, settings: { "acme.scene:lights": true }, moment: { day: 3, minute: 1320, flags: { feast: true } } } });
    await waitFor(() => expect(made.told).toHaveLength(2));
    expect(given.at(-1)).toMatchObject({ variant: { season: "winter" }, settings: { lights: true }, moment: { day: 3, minute: 1320, flags: { feast: true } } });
    const count = given.length;
    made.change({ state: { moment: { flags: { feast: true }, minute: 1320, day: 3 }, settings: { "acme.scene:lights": true }, variant: { season: "winter" } } });
    await quiet(made);
    expect(given).toHaveLength(count);
    expect(made.told).toHaveLength(2);
  });

  test("what the map does not have is said once in the console, and the rest shows", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    const made = await renderStage({ state: { variant: { season: "winter", weather: "rain" }, show: { gone: true } } });
    await waitFor(() => expect(made.told).toHaveLength(1));
    made.change({ state: { variant: { season: "winter", weather: "rain" }, show: { gone: true, ground: false } } });
    await waitFor(() => expect(made.told).toHaveLength(2));
    expect(made.frames.at(-1)).toEqual({ snow: 4 });
    expect(warn.mock.calls.map(([text]) => String(text)).filter((text) => text.includes("map stage"))).toHaveLength(2);
  });
});

describe("when the embedder hears that its state shows", () => {
  test("only for the newest state, and only once it is drawn", async () => {
    const made = await renderStage();
    await waitFor(() => expect(made.told).toHaveLength(1));
    const answer = made.hold("snow");
    made.change(WINTER);
    await quiet(made);
    expect(made.told).toHaveLength(1);
    made.change(SUMMER);
    await waitFor(() => expect(made.told).toHaveLength(2));
    act(() => answer());
    await quiet(made);
    // The late answer of winter is no news to a stage in summer, neither in the picture nor to the embedder.
    expect(made.told).toHaveLength(2);
    expect(made.frames.at(-1)).toEqual({ ground: 3 });
    made.change(WINTER);
    await waitFor(() => expect(made.told).toHaveLength(3));
    expect(made.told.at(-1)).toEqual({ ground: 3, snow: 4 });
  });

  test("not while a read fails; the person is told, and both end with the next attempt", async () => {
    const made = await renderStage();
    await waitFor(() => expect(made.told).toHaveLength(1));
    const settle = made.hold("snow");
    made.change(WINTER);
    await quiet(made);
    expect(made.view.queryByText(/couldn't be loaded/)).toBeNull();
    act(() => settle("fail"));
    await made.view.findByText("Part of the map couldn't be loaded. Trying again…");
    expect(made.told).toHaveLength(1);
    await waitFor(() => expect(made.told).toHaveLength(2), { timeout: patience(6000) });
    expect(made.frames.at(-1)?.["snow"]).toBe(4);
    expect(made.view.queryByText(/couldn't be loaded/)).toBeNull();
  });

  test("a damaged part is said to be damaged and not waited for, and a missing one is just empty", async () => {
    const damaged = await renderStage(WINTER, { ...MAP_CONTENT, parts: { ...MAP_CONTENT.parts, "tiles/snow/0,0": { cells: "!" } } });
    await waitFor(() => expect(damaged.told).toHaveLength(1));
    expect(damaged.view.getByText("Part of the map is damaged and can't be shown.")).toBeTruthy();
    damaged.change(SUMMER);
    await waitFor(() => expect(damaged.view.queryByText(/is damaged/)).toBeNull());
    cleanup();
    const missing = await renderStage(WINTER, { ...MAP_CONTENT, parts: Object.fromEntries(Object.entries(MAP_CONTENT.parts).filter(([key]) => key !== "tiles/snow/0,0")) });
    await waitFor(() => expect(missing.told).toHaveLength(1));
    expect(missing.frames.at(-1)).toEqual({ ground: 3, snow: null });
    expect(missing.view.queryByText(/Part of the map/)).toBeNull();
  });

  test("it waits for the first data of the overlays", async () => {
    const made = await renderStage({ overlays: ["acme.scene:late"] });
    await waitFor(() => expect(made.frames.at(-1)?.["ground"]).toBe(3));
    await quiet(made);
    expect(made.told).toHaveLength(0);
    act(() => deliver());
    await waitFor(() => expect(made.told).toHaveLength(1));
  });

  test("saving the map says nothing, and neither does a stage that is gone", async () => {
    const made = await renderStage();
    await waitFor(() => expect(made.told).toHaveLength(1));
    act(() => made.view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ [2 * 32 + 2]: 7 })));
    await waitFor(() => expect(made.frames.at(-1)?.["ground"]).toBe(7));
    await quiet(made);
    expect(made.told).toHaveLength(1);
    const answer = made.hold("snow");
    made.change(WINTER);
    made.view.unmount();
    answer();
    await act(() => new Promise((resolve) => setTimeout(resolve, 100)));
    expect(made.told).toHaveLength(1);
  });

  test("it is called once under strict mode, and a stage at rest draws nothing after it", async () => {
    const made = await renderStage(WINTER, MAP_CONTENT, true);
    await waitFor(() => expect(made.told).toHaveLength(1));
    await quiet(made);
    const count = made.frames.length;
    // A new object that says the same is no news.
    made.change({ state: { variant: { season: "winter" } } });
    await act(() => new Promise((resolve) => setTimeout(resolve, 500)));
    expect(made.frames).toHaveLength(count);
    expect(made.told).toHaveLength(1);
  });
});
