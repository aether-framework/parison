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
 * Tests of the life of an embedded stage in another module's view: it shows a map's base variants, keeps its picture
 * while a saved map is read again, follows a change of the person's motion setting, comes back after the browser took
 * its canvas, and draws nothing while nothing moves.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { StrictMode, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { MapStageProps } from "../../api.ts";
import definition from "../../index.ts";
import type { MapRenderer } from "../../render/renderer.ts";
import type { StageEnvironment } from "../../view/canvas/stage.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

/** The map document of the tests. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** The embedding module's own document type. */
const SCENE = documentType<unknown>("acme.scene", "scene");

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/** What a frame showed. */
interface Frame {
  /** The value of the ground's cell 2, 2, or `null` while its chunk is not there. */
  readonly ground: number | null;
  /** The images drawn. */
  readonly drawn: number;
  /** The map's width in cells, from its head. */
  readonly width: number;
}

/** A stage environment that records its renderers and frames. */
interface Recording {
  /** The environment. */
  readonly env: StageEnvironment;
  /** The renderers made. */
  readonly renderers: MapRenderer[];
  /** The frames drawn. */
  readonly frames: Frame[];
}

/**
 * Makes a stage environment that records what every frame showed.
 *
 * @returns the recording
 */
function recording(): Recording {
  const base = fakeStage();
  const renderers: MapRenderer[] = [];
  const frames: Frame[] = [];
  const env: StageEnvironment = {
    ...base,
    renderer: (options) => {
      const renderer = base.renderer(options);
      let map = options.map;
      const setMap = renderer.setMap.bind(renderer);
      const render = renderer.render.bind(renderer);
      renderer.setMap = (next) => {
        map = next;
        setMap(next);
      };
      renderer.render = (...args) => {
        const stats = render(...args);
        const ground = map.layers.find((layer) => layer.id === "ground");
        frames.push({ ground: ground?.kind === "tiles" ? (ground.cells.chunk(0, 0)?.[2 * 32 + 2] ?? null) : null, drawn: stats.drawn, width: map.width });
        return stats;
      };
      renderers.push(renderer);
      return renderer;
    },
  };
  return { env, renderers, frames };
}

/**
 * Changes the stage's properties from outside.
 *
 * @param props - the properties that change
 */
let change = (props: Partial<MapStageProps>): void => {
  void props;
};

/**
 * Renders a stage in another module's view.
 *
 * @param props - the stage's properties beside its map and label
 * @param content - the map
 * @param strict - whether React mounts everything twice
 * @returns the view and the recording
 */
async function renderStage(props: Partial<MapStageProps> = {}, content: unknown = MAP_CONTENT, strict = false): Promise<Recording & { readonly view: Awaited<ReturnType<typeof renderView>> }> {
  const made = recording();
  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement {
    const [extra, setExtra] = useState(props);
    change = (next) => act(() => setExtra((current) => ({ ...current, ...next })));
    const outlet = (
      <StageEnvironmentContext value={made.env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...extra }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    );
    return strict ? <StrictMode>{outlet}</StrictMode> : outlet;
  }
  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(SceneView, {
    documentType: SCENE,
    content: {},
    module: sceneModule,
    host,
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content }],
  });
  await view.host.clock.advance(0);
  return { ...made, view };
}

/**
 * Waits a moment, for a stage whose time runs and which thus draws all the time.
 */
async function settle(): Promise<void> {
  await act(() => new Promise((resolve) => setTimeout(resolve, 200)));
}

/**
 * Waits until no frame was drawn for a while.
 *
 * @param frames - the frames
 */
async function quiet(frames: readonly Frame[]): Promise<void> {
  let before = -1;
  while (before !== frames.length) {
    before = frames.length;
    await act(() => new Promise((resolve) => setTimeout(resolve, 60)));
  }
}

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("what an embedded stage shows", () => {
  test("a layer bound to a variant's base shows, and one bound to another value does not", async () => {
    const head = MAP_CONTENT.head;
    const bound = (value: string): unknown => ({
      head: { ...head, layers: [{ id: "ground", kind: "TILES", name: "Ground", width: 40, height: 40, variant: { dimension: "season", value } }] },
      parts: { "tiles/ground/0,0": MAP_CONTENT.parts["tiles/ground/0,0"] },
    });
    const summer = await renderStage({}, bound("summer"));
    await waitFor(() => expect(summer.frames.at(-1)?.drawn).toBeGreaterThan(0));
    cleanup();
    const winter = await renderStage({}, bound("winter"));
    await waitFor(() => expect(winter.frames.length).toBeGreaterThan(0));
    await settle();
    // Not drawn, and not even read: the base does not show it.
    expect(winter.frames.at(-1)?.drawn).toBe(0);
    expect(winter.frames.at(-1)?.ground).toBeNull();
  });

  test("a map renders under strict mode, which mounts everything twice", async () => {
    const { frames } = await renderStage({}, MAP_CONTENT, true);
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
  });
});

describe("a map saved while it is shown", () => {
  test("no frame misses the ground while the new cells are read, and the camera stays", async () => {
    const { view, frames, renderers } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    const stage = await view.findByRole("application", { name: "Stage" });
    fireEvent.keyDown(stage, { key: "+" });
    fireEvent.keyDown(stage, { key: "ArrowRight" });
    await settle();
    const cameras: unknown[] = [];
    const renderer = renderers[0] as MapRenderer;
    const render = renderer.render;
    renderer.render = (...args) => {
      cameras.push(args[1]);
      return render(...args);
    };
    frames.length = 0;
    act(() => view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ [2 * 32 + 2]: 7 })));
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(7));
    await settle();
    expect(new Set(frames.map((frame) => frame.ground))).toEqual(new Set([3, 7]));
    expect(new Set(cameras.map((camera) => JSON.stringify(camera))).size).toBe(1);
    expect(renderers).toHaveLength(1);
  });

  test("the new head is drawn with the new cells, never with the old ones", async () => {
    const { view, frames } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    await settle();
    act(() => {
      view.host.server.editPart(MAP_ID, "@head", (head) => ({ ...(head as object), width: 50 }));
      view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ [2 * 32 + 2]: 7 }));
    });
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(7));
    await waitFor(() => expect(frames.at(-1)?.width).toBe(50));
    expect(new Set(frames.slice(frames.findIndex((frame) => frame.ground === 3)).map((frame) => `${String(frame.width)}/${String(frame.ground)}`))).toEqual(new Set(["40/3", "50/7"]));
  });
});

describe("motion", () => {
  test("a change of the person's motion setting is followed while the stage shows, both ways", async () => {
    const { view, renderers, frames } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    const renderer = renderers[0] as MapRenderer;
    expect(renderer.animation.playing).toBe(true);
    act(() => view.host.setTheme({ reducedMotion: true }));
    await waitFor(() => expect(renderer.animation.playing).toBe(false));
    act(() => view.host.setTheme({ reducedMotion: false }));
    await waitFor(() => expect(renderer.animation.playing).toBe(true));
  });
});

describe("a stage that does not play", () => {
  test("draws nothing while nothing changes, and what changes at once", async () => {
    const drawn: string[] = [];
    const { frames, renderers } = await renderStage({ playing: false, drawLive: () => drawn.push("first") });
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    await quiet(frames);
    frames.length = 0;
    await act(() => new Promise((resolve) => setTimeout(resolve, 1000)));
    expect(frames).toHaveLength(0);
    change({ drawLive: () => drawn.push("second") });
    await quiet(frames);
    expect(drawn.at(-1)).toBe("second");
    expect((renderers[0] as MapRenderer).animation.playing).toBe(false);
    frames.length = 0;
    change({ playing: true });
    await waitFor(() => expect(frames.length).toBeGreaterThan(10));
  });
});

describe("a map that cannot be read again", () => {
  test("stays shown, and shows the change once it can be read", async () => {
    const { view, frames } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    view.host.server.failNext("parts", { problem: "server", message: "Away" });
    act(() => view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ [2 * 32 + 2]: 7 })));
    await settle();
    expect(frames.at(-1)?.ground).toBe(3);
    expect(view.getByRole("application", { name: "Stage" })).toBeTruthy();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(7), { timeout: patience(6000) });
  });

  test("says that it is gone once it was deleted", async () => {
    const { view, frames } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    act(() => view.host.server.remove(MAP_ID));
    await view.findByText("This map isn't there, or you can't see it.");
  });
});

describe("the memory of the page", () => {
  test("two stages share it, and the one left has all of it again", async () => {
    const bytes = (made: Recording): unknown => Reflect.get(made.renderers[0] as MapRenderer, "budget");
    const first = await renderStage();
    await waitFor(() => expect(first.frames.at(-1)?.ground).toBe(3));
    const whole = bytes(first) as number;
    const second = await renderStage();
    await waitFor(() => expect(second.frames.at(-1)?.ground).toBe(3));
    expect([bytes(first), bytes(second)]).toEqual([whole / 2, whole / 2]);
    second.view.unmount();
    expect(bytes(first)).toBe(whole);
  });
});

describe("a canvas the browser took", () => {
  test("the stage says so after a while, until the canvas is back", async () => {
    const { view, frames } = await renderStage();
    await waitFor(() => expect(frames.at(-1)?.ground).toBe(3));
    const canvas = view.container.querySelector("canvas") as HTMLCanvasElement;
    vi.useFakeTimers();
    try {
      act(() => void canvas.dispatchEvent(new Event("contextlost")));
      act(() => vi.advanceTimersByTime(4900));
      expect(view.queryByText(/picture memory/)).toBeNull();
      act(() => vi.advanceTimersByTime(200));
      expect(view.getByText(/picture memory/)).toBeTruthy();
      act(() => void canvas.dispatchEvent(new Event("contextrestored")));
      expect(view.queryByText(/picture memory/)).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });
});
