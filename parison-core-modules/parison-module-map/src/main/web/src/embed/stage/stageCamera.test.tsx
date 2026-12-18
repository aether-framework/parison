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
 * Tests of an embedded stage whose camera a scene leads: the person may always look around and finds the way back, the
 * picture shakes without its marks, less motion turns moves into cuts, and the handle works exactly as long as the
 * stage it belongs to.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { StrictMode, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, test, vi } from "vitest";

import type { MapStageHandle, MapStageProps, StageCameraState, StageFrame, StageShot } from "../../api.ts";
import definition from "../../index.ts";
import type { Camera } from "../../render/geometry.ts";
import type { StageEnvironment } from "../../view/canvas/stage.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

/** The map of the tests, 640 by 640 world pixels, on a stage of 320 by 240. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** Another map. */
const OTHER_ID = "019a0000-0000-7000-8000-0000000000a2";

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/**
 * Changes the stage's properties from outside.
 *
 * @param props - the properties that change
 */
let change = (props: Partial<MapStageProps>): void => {
  void props;
};

/**
 * Shows the stage or takes it away.
 *
 * @param shown - whether it is shown
 */
let show = (shown: boolean): void => {
  void shown;
};

/** What a stage was asked to draw. */
interface Rendered {
  /** The cameras of the frames. */
  readonly cameras: Camera[];
  /** The view. */
  readonly view: Awaited<ReturnType<typeof renderView>>;
}

/**
 * Renders a stage in another module's view.
 *
 * @param props - the stage's properties beside its map and label
 * @param options - whether React mounts everything twice, and whether the person asked for less motion
 * @returns the cameras of the frames and the view
 */
async function renderStage(props: Partial<MapStageProps>, options: { readonly strict?: boolean; readonly less?: boolean } = {}): Promise<Rendered> {
  const base = fakeStage();
  const cameras: Camera[] = [];
  const env: StageEnvironment = {
    ...base,
    renderer: (made) => {
      const renderer = base.renderer(made);
      const render = renderer.render.bind(renderer);
      renderer.render = (...args) => {
        cameras.push(args[1]);
        return render(...args);
      };
      return renderer;
    },
  };
  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement | null {
    const [extra, setExtra] = useState(props);
    const [shown, setShown] = useState(true);
    change = (next) => act(() => setExtra((current) => ({ ...current, ...next })));
    show = (next) => act(() => setShown(next));
    const outlet = shown ? (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...extra }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    ) : null;
    return options.strict === true ? <StrictMode>{outlet}</StrictMode> : outlet;
  }
  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  if (options.less === true) {
    host.setTheme({ reducedMotion: true });
  }
  const view = await renderView(SceneView, {
    documentType: documentType<unknown>("acme.scene", "scene"),
    content: {},
    module: sceneModule,
    host,
    projectWork: [MAP_ID, OTHER_ID].map((id) => ({ id, module: "core.map", type: "map", name: id, parted: true, content: MAP_CONTENT })),
  });
  await view.host.clock.advance(0);
  await waitFor(() => expect(cameras.length).toBeGreaterThan(0), { timeout: patience(5000) });
  return { cameras, view };
}

/**
 * Waits a moment.
 *
 * @param ms - how long, in milliseconds
 */
async function wait(ms = 100): Promise<void> {
  await act(() => new Promise((resolve) => setTimeout(resolve, ms)));
}

/**
 * Returns the middle of what a camera shows.
 *
 * @param camera - the camera
 * @returns the middle
 */
function middle(camera: Camera | undefined): { readonly x: number; readonly y: number } {
  return camera === undefined ? { x: Number.NaN, y: Number.NaN } : { x: camera.x + 160 / camera.zoom, y: camera.y + 120 / camera.zoom };
}

/**
 * Drags the map.
 *
 * @param box - the stage's box
 * @param button - the mouse button
 */
function drag(box: HTMLElement, button: number): void {
  fireEvent.pointerDown(box, { pointerId: 1, button, buttons: 1, clientX: 100, clientY: 100 });
  fireEvent.pointerMove(box, { pointerId: 1, button, buttons: 1, clientX: 60, clientY: 80 });
  fireEvent.pointerUp(box, { pointerId: 1, button, clientX: 60, clientY: 80 });
}

/** A shot of a spot. */
const SPOT: StageShot = { center: { x: 300, y: 250 }, zoom: 2 };

/** The button's words. */
const BACK = { name: "Back to the scene" };

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("the person and the shot", () => {
  test.each([0, 1, 2])("dragging with button %i takes the camera during play, and the button gives it back", async (button) => {
    let x = 300;
    const { cameras, view } = await renderStage({ shot: () => ({ center: { x, y: 250 }, zoom: 2 }) });
    await waitFor(() => expect(middle(cameras.at(-1))).toEqual({ x: 300, y: 250 }));
    expect(view.queryByRole("button", BACK)).toBeNull();
    const box = view.getByRole("application", { name: "Stage" });
    drag(box, button);
    const back = await view.findByRole("button", BACK);
    x = 400;
    await wait();
    expect(middle(cameras.at(-1))).toEqual({ x: 320, y: 260 });
    expect(view.getByText(/The view stays where you put it/)).toBeTruthy();
    fireEvent.click(back);
    expect(view.queryByRole("button", BACK)).toBeNull();
    expect(document.activeElement).toBe(box);
    await waitFor(() => expect(middle(cameras.at(-1))).toEqual({ x: 400, y: 250 }));
  });

  test("the wheel only zooms where the shot leaves the zoom, and takes the camera where it does not", async () => {
    const { cameras, view } = await renderStage({ shot: () => ({ center: { x: 300, y: 250 }, zoom: "keep" }) });
    const box = view.getByRole("application", { name: "Stage" });
    await waitFor(() => expect(middle(cameras.at(-1)).x).toBeCloseTo(300));
    const before = cameras.at(-1)?.zoom ?? 0;
    fireEvent.wheel(box, { deltaY: -200, clientX: 0, clientY: 0 });
    await wait();
    expect(cameras.at(-1)?.zoom).toBeGreaterThan(before);
    expect(middle(cameras.at(-1)).x).toBeCloseTo(300);
    expect(view.queryByRole("button", BACK)).toBeNull();
    change({ shot: () => SPOT });
    await wait();
    fireEvent.wheel(box, { deltaY: -200, clientX: 0, clientY: 0 });
    expect(await view.findByRole("button", BACK)).toBeTruthy();
  });

  test("a saved map, another camera property and a new shot leave the person's view", async () => {
    const { cameras, view } = await renderStage({ shot: () => SPOT });
    await wait();
    const box = view.getByRole("application", { name: "Stage" });
    fireEvent.keyDown(box, { key: "ArrowRight" });
    await wait();
    const mine = cameras.at(-1);
    change({ shot: () => ({ center: { x: 100, y: 100 }, zoom: 1 }), camera: { center: { x: 10, y: 10 }, zoom: 4 } });
    act(() => view.host.server.editPart(MAP_ID, "tiles/ground/0,0", () => chunk({ 5: 7 })));
    change({ playing: false });
    await wait();
    change({ playing: true });
    await wait();
    expect(cameras.at(-1)).toEqual(mine);
  });

  test("the first frame shows the shot, so that a large map is not read whole", async () => {
    const { cameras } = await renderStage({ shot: () => SPOT });
    expect(middle(cameras[0])).toEqual({ x: 300, y: 250 });
  });

  test("the embedder's words stand on the button, and a picture is dimmed around", async () => {
    const { view } = await renderStage({ shot: () => ({ center: { x: 300, y: 250 }, frame: { width: 160, height: 60 } }), shotLabel: "Follow Mira" });
    await waitFor(() => expect(document.querySelector("[data-stage-plate] > div")?.getAttribute("style")).toContain("width: 320px; height: 120px"));
    drag(view.getByRole("application", { name: "Stage" }), 2);
    expect(await view.findByRole("button", { name: "Follow Mira" })).toBeTruthy();
    expect(document.querySelector("[data-stage-plate]")).toBeNull();
  });

  test("a shot that throws leaves the camera, and the stage goes on", async () => {
    vi.spyOn(console, "error").mockImplementation(() => undefined);
    const { cameras, view } = await renderStage({ shot: () => SPOT });
    await wait();
    change({
      shot: () => {
        throw new Error("no camera track");
      },
    });
    await wait();
    const { length } = cameras;
    await wait();
    expect(cameras.length).toBeGreaterThan(length);
    expect(cameras.at(-1)).toEqual(cameras[0]);
    expect(view.queryByText("The stage failed")).toBeNull();
  });

  test("a stage that does not play draws nothing while nothing changes, and follows a new shot", async () => {
    const { cameras } = await renderStage({ playing: false, shot: () => SPOT });
    await wait(600);
    const { length } = cameras;
    await wait(500);
    expect(cameras).toHaveLength(length);
    change({ shot: () => ({ center: { x: 200, y: 200 }, zoom: 2 }) });
    await waitFor(() => expect(middle(cameras.at(-1))).toEqual({ x: 200, y: 200 }));
  });
});

describe("shake and less motion", () => {
  test("the picture shakes, the camera told and points on screen do not", async () => {
    const heard: StageCameraState[] = [];
    let stage: MapStageHandle | null = null;
    const { cameras } = await renderStage({ shot: () => ({ ...SPOT, shake: { x: 4, y: -2 } }), onCamera: (camera) => heard.push(camera), onStage: (next) => (stage = next) });
    await waitFor(() => expect(middle(cameras.at(-1))).toEqual({ x: 296, y: 252 }));
    expect(heard.at(-1)).toEqual({ center: { x: 300, y: 250 }, zoom: 2, view: { x: 220, y: 190, width: 160, height: 120 }, by: "shot" });
    expect((stage as MapStageHandle | null)?.toScreen({ x: 300, y: 250 })).toEqual({ x: 160, y: 120 });
    const told = heard.length;
    await wait();
    expect(heard).toHaveLength(told);
  });

  test("less motion shakes nothing and cuts, until the person asks for the moves, which is remembered", async () => {
    let start = 0;
    const asked: StageFrame[] = [];
    const shot = (frame: StageFrame): StageShot => {
      asked.push(frame);
      start = start === 0 ? frame.time : start;
      return { center: { x: 250 + Math.min(30, (frame.time - start) / 10), y: 250 }, zoom: 2, shake: { x: 5, y: 5 } };
    };
    const first = await renderStage({ shot }, { less: true });
    await wait(900);
    expect(new Set(first.cameras.map((camera) => middle(camera).x)).size).toBeLessThanOrEqual(3);
    expect(middle(first.cameras.at(-1))).toEqual({ x: 280, y: 250 });
    expect(asked.at(-1)?.reducedMotion).toBe(true);
    fireEvent.click(first.view.getByRole("checkbox", { name: "Play camera moves" }));
    start = 0;
    first.cameras.length = 0;
    await wait(500);
    expect(asked.at(-1)?.reducedMotion).toBe(false);
    expect(new Set(first.cameras.map((camera) => middle(camera).x)).size).toBeGreaterThan(5);
    expect(middle(first.cameras.at(-1)).y).toBe(250);
    show(false);
    show(true);
    await waitFor(() => expect(first.view.getByRole("checkbox", { name: "Play camera moves" }).getAttribute("aria-checked")).toBe("true"));
  });

  test("the switch is only there for a person who asked for less motion", async () => {
    const { view } = await renderStage({ shot: () => SPOT });
    expect(view.queryByRole("checkbox")).toBeNull();
    act(() => view.host.setTheme({ reducedMotion: true }));
    expect(await view.findByRole("checkbox", { name: "Play camera moves" })).toBeTruthy();
    change({ shot: undefined } as unknown as Partial<MapStageProps>);
    expect(view.queryByRole("checkbox")).toBeNull();
  });
});

describe("the handle", () => {
  test.each([false, true])("is handed over while the stage shows and answers nothing afterwards (strict mode: %s)", async (strict) => {
    const heard: (MapStageHandle | null)[] = [];
    const { view } = await renderStage({ shot: () => SPOT, onStage: (stage) => heard.push(stage) }, { strict });
    await wait();
    const stage = heard.at(-1);
    expect(stage?.toWorld({ x: 160, y: 120 })).toEqual({ x: 300, y: 250 });
    expect(stage?.footOf({ x: 2, y: 3 })).toEqual({ x: 40, y: 64 });
    drag(view.getByRole("application", { name: "Stage" }), 0);
    await view.findByRole("button", BACK);
    act(() => stage?.returnToShot());
    expect(view.queryByRole("button", BACK)).toBeNull();
    change({ map: OTHER_ID });
    await waitFor(() => expect(heard.at(-1)).not.toBe(stage));
    await waitFor(() => expect(heard.at(-1)).not.toBeNull());
    expect(heard.at(-2)).toBeNull();
    expect(stage?.toScreen({ x: 0, y: 0 })).toBeNull();
    expect(stage?.footOf({ x: 0, y: 0 })).toBeNull();
    act(() => view.host.server.remove(OTHER_ID));
    await waitFor(() => expect(heard.at(-1)).toBeNull());
    const { length } = heard;
    show(false);
    expect(heard).toHaveLength(length);
  });

  test("a pinned element follows its point, hides without one, and has its own styles back at the end", async () => {
    let stage: MapStageHandle | null = null;
    let at: { x: number; y: number } | null = { x: 300, y: 250 };
    const { view } = await renderStage({ shot: () => SPOT, onStage: (next) => (stage = next ?? stage) });
    const bubble = document.createElement("div");
    bubble.style.translate = "1px 2px";
    const handle = stage as unknown as MapStageHandle;
    const release = handle.pin(bubble, () => at);
    expect(bubble.style.visibility).toBe("hidden");
    await waitFor(() => expect(bubble.style.translate).toBe("160px 120px"));
    expect(bubble.style.visibility).toBe("");
    drag(view.getByRole("application", { name: "Stage" }), 2);
    await waitFor(() => expect(bubble.style.translate).toBe("120px 100px"));
    at = null;
    await waitFor(() => expect(bubble.style.visibility).toBe("hidden"));
    release();
    release();
    expect(bubble.style.translate).toBe("1px 2px");
    expect(bubble.style.visibility).toBe("");
    handle.pin(bubble, () => ({ x: 0, y: 0 }));
    await wait();
    show(false);
    expect(bubble.style.translate).toBe("1px 2px");
    handle.pin(bubble, () => ({ x: 0, y: 0 }));
    expect(bubble.style.visibility).toBe("");
  });

  test("a pin whose place cannot be told is let go, and the others stay", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    let stage: MapStageHandle | null = null;
    await renderStage({ shot: () => SPOT, onStage: (next) => (stage = next ?? stage) });
    const handle = stage as unknown as MapStageHandle;
    const broken = document.createElement("div");
    const sound = document.createElement("div");
    handle.pin(broken, () => {
      throw new Error("no such figure");
    });
    handle.pin(sound, () => ({ x: 300, y: 250 }));
    await waitFor(() => expect(sound.style.translate).toBe("160px 120px"));
    await wait();
    expect(warn).toHaveBeenCalledTimes(1);
    expect(broken.style.visibility).toBe("hidden");
  });
});
