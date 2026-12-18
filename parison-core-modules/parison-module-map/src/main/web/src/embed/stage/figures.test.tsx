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
 * Tests of the figures of an embedded stage: who asks for them and when, where they stand, and that a person moves one
 * by its picture with the one drag the marks have.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { StrictMode, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, test, vi } from "vitest";

import type { MapStageHandle, MapStageProps, PaintImage, StageDepthFound, StageFigure, StageFrame, StageMark, StageMarkEvent } from "../../api.ts";
import definition from "../../index.ts";
import type { MapRenderer } from "../../render/renderer.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

/** The map of the tests, on a stage of 320 by 240 that shows its top left. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000a1";

/** A role that sorts figures among the objects of the map's layer "Places". */
const ROLE = { contributor: "acme.scene", data: { name: "actors", names: ["places"], layerKinds: ["objects"], figures: "sorted" } };

/** The picture of an actor. */
const SHEET_OF_MIRA = { width: 16, height: 32 } as unknown as PaintImage;

/** Mira, whose picture covers 80, 64 to 96, 96. */
const MIRA: StageFigure = { id: "mira", foot: { x: 88, y: 96 }, image: SHEET_OF_MIRA, name: "Mira" };

/** Jon, whose picture covers Mira's lower half and reaches below it. */
const JON: StageFigure = { id: "jon", foot: { x: 88, y: 112 }, image: SHEET_OF_MIRA, name: "Jon" };

/** The marks of both, far from their pictures' heads. */
const MARKS: readonly StageMark[] = [
  { id: "mira", at: { x: 88, y: 96 }, label: "Mira starts here", movable: true },
  { id: "jon", at: { x: 88, y: 112 }, label: "Jon starts here", movable: true },
];

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/** A rendered stage. */
interface Rendered {
  /** The view. */
  readonly view: Awaited<ReturnType<typeof renderView>>;
  /** What the embedder heard of the marks. */
  readonly heard: StageMarkEvent[];
  /** The renderers made. */
  readonly renderers: readonly MapRenderer[];
  /** Counts the frames drawn. */
  readonly frames: { count: number };
  /**
   * Returns the stage's handle.
   *
   * @returns the handle
   */
  readonly stage: () => MapStageHandle;
  /**
   * Returns the stage's box.
   *
   * @returns the box
   */
  readonly box: () => HTMLElement;
  /**
   * Changes the stage's properties.
   *
   * @param props - the properties that change
   */
  readonly change: (props: Partial<MapStageProps>) => void;
}

/**
 * Renders a stage in another module's view.
 *
 * @param props - the stage's properties beside its map and label
 * @param strict - whether React mounts everything twice
 * @returns the stage
 */
async function renderFigures(props: Partial<MapStageProps>, strict = false): Promise<Rendered> {
  const made = fakeStage();
  const renderers: MapRenderer[] = [];
  const frames = { count: 0 };
  const env: typeof made = {
    ...made,
    renderer: (options) => {
      const renderer = made.renderer(options);
      const render = renderer.render.bind(renderer);
      renderer.render = (...given) => {
        frames.count++;
        return render(...given);
      };
      renderers.push(renderer);
      return renderer;
    },
  };
  const heard: StageMarkEvent[] = [];
  let handle: MapStageHandle | null = null;
  let update: (props: Partial<MapStageProps>) => void = () => undefined;
  const given: Partial<MapStageProps> = {
    camera: { center: { x: 160, y: 120 }, zoom: 1 },
    onMark: (event) => heard.push(event),
    ...props,
    onStage: (stage) => {
      handle = stage ?? handle;
      props.onStage?.(stage);
    },
  };
  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement {
    const [extra, setExtra] = useState(given);
    update = (next) => setExtra((current) => ({ ...current, ...next }));
    const outlet = (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...extra }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    );
    return strict ? <StrictMode>{outlet}</StrictMode> : outlet;
  }
  const view = await renderView(SceneView, {
    documentType: documentType<unknown>("acme.scene", "scene"),
    content: {},
    module: sceneModule,
    host: createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }], extensions: { "core.map/layer-roles@1": [ROLE] } }),
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Village", parted: true, content: MAP_CONTENT }],
  });
  await view.host.clock.advance(0);
  await waitFor(() => expect(handle?.toScreen({ x: 10, y: 20 })).toEqual({ x: 10, y: 20 }), { timeout: patience(5000) });
  return {
    view,
    heard,
    renderers,
    frames,
    stage: () => {
      if (handle === null) {
        throw new Error("no stage");
      }
      return handle;
    },
    box: () => view.getByLabelText("Stage"),
    change: (next) => act(() => update(next)),
  };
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
 * Sends a pointer event of a mouse.
 *
 * @param type - what happens
 * @param element - where it happens
 * @param at - the point
 * @param button - the button
 */
function mouse(type: "pointerDown" | "pointerMove" | "pointerUp", element: Element, at: readonly [number, number], button = 0): void {
  const buttons = type === "pointerUp" ? 0 : button === 0 ? 1 : 2;
  fireEvent[type](element, { pointerId: 1, pointerType: "mouse", isPrimary: true, button, buttons, clientX: at[0], clientY: at[1] });
}

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("the figures of a stage", () => {
  test.each([false, true])("are asked for with every frame of a playing stage, by the newest function (strict mode: %s)", async (strict) => {
    const asked: StageFrame[] = [];
    const { change, renderers } = await renderFigures({ figures: (frame) => (asked.push(frame), [MIRA]) }, strict);
    await waitFor(() => expect(asked.length).toBeGreaterThan(5));
    expect(asked.at(-1)).toMatchObject({ view: { x: 0, y: 0, width: 320, height: 240 }, reducedMotion: false });
    expect(renderers.at(-1)?.figuresAt({ x: 88, y: 70 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]);
    const second = vi.fn(() => [JON]);
    change({ figures: second });
    await waitFor(() => expect(second.mock.calls.length).toBeGreaterThan(5));
    const before = asked.length;
    await wait();
    expect(asked).toHaveLength(before);
    change({ figures: undefined });
    await wait();
    const calls = second.mock.calls.length;
    await wait();
    expect(second.mock.calls).toHaveLength(calls);
    expect(renderers.at(-1)?.figuresAt({ x: 88, y: 100 }, { x: 0, y: 0, zoom: 1 })).toEqual([]);
  });

  test("cost no frame while a stage that does not play rests, and a new function or `redraw` shows at once", async () => {
    const first = vi.fn(() => [MIRA]);
    const { change, frames, stage } = await renderFigures({ playing: false, figures: first });
    await waitFor(() => expect(first).toHaveBeenCalled());
    await wait(500);
    frames.count = 0;
    await wait(500);
    expect(frames.count).toBe(0);
    const second = vi.fn(() => [JON]);
    change({ figures: second });
    await waitFor(() => expect(second).toHaveBeenCalled());
    await wait(300);
    second.mockClear();
    stage().redraw();
    await waitFor(() => expect(second).toHaveBeenCalled());
  });

  test("that throw are reported once and not asked again, until another function is given", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => undefined);
    const broken = vi.fn(() => {
      throw new Error("no actors");
    });
    const { change, view } = await renderFigures({ figures: broken });
    await waitFor(() => expect(broken).toHaveBeenCalled());
    await wait();
    expect(broken).toHaveBeenCalledTimes(1);
    expect(warn.mock.calls.filter(([, error]) => (error as Error | undefined)?.message === "no actors")).toHaveLength(1);
    expect(view.queryByText("The stage failed")).toBeNull();
    const sound = vi.fn(() => [MIRA]);
    change({ figures: sound });
    await waitFor(() => expect(sound.mock.calls.length).toBeGreaterThan(3));
  });

  test("stand among the layers whose role says so, or the ones the embedder names, and the handle tells which", async () => {
    const { change, stage } = await renderFigures({ figures: () => [MIRA] });
    await waitFor(() => expect(stage().depth).toEqual({ from: "role", sorted: ["places"] }));
    change({ depth: { sorted: ["ground"] } });
    await waitFor(() => expect(stage().depth).toEqual({ from: "caller", sorted: [] }));
    change({ depth: { sorted: ["gone"] } });
    await waitFor(() => expect(stage().depth?.from).toBe("role"));
    change({ depth: undefined, figures: undefined });
    await waitFor(() => expect(stage().depth).toBeNull());
  });

  test("tell the handle's depth as null until it is known, and then every change of it", async () => {
    const told: (StageDepthFound | null)[] = [];
    const atStage: (StageDepthFound | null | undefined)[] = [];
    const { change, stage } = await renderFigures({ figures: () => [MIRA], onDepth: (depth) => told.push(depth), onStage: (handle) => atStage.push(handle?.depth) });
    await waitFor(() => expect(told.at(-1)).toEqual({ from: "role", sorted: ["places"] }));
    expect(told.filter((depth) => depth?.from === "none")).toEqual([]);
    expect(atStage[0]).toBeNull();
    change({ depth: { sorted: ["ground"] } });
    await waitFor(() => expect(told.at(-1)).toEqual({ from: "caller", sorted: [] }));
    change({ depth: undefined, figures: undefined });
    await waitFor(() => expect(told.at(-1)).toBeNull());
    expect(stage().depth).toBeNull();
  });

  test("hear of a person who asks for less motion", async () => {
    let less: boolean | undefined;
    const { view } = await renderFigures({ figures: ({ reducedMotion }) => ((less = reducedMotion), [MIRA]) });
    await waitFor(() => expect(less).toBe(false));
    act(() => view.host.setTheme({ reducedMotion: true }));
    await waitFor(() => expect(less).toBe(true));
  });
});

describe("a figure with a mark", () => {
  test.each(["none", "pan", "pick"] as const)("is moved by its picture as by its mark, and ends once (a stage for %s)", async (interactive) => {
    const onPick = vi.fn();
    const { box, heard, renderers, stage, view } = await renderFigures({ figures: () => [MIRA], marks: MARKS, interactive, onPick });
    await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 70 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]));
    mouse("pointerDown", box(), [88, 70]);
    expect(document.activeElement).toBe(view.getByRole("button", { name: "Mira starts here" }));
    for (const x of [90, 100, 104]) {
      mouse("pointerMove", box(), [x, 70]);
    }
    expect(heard.at(-1)).toMatchObject({ type: "move", id: "mira", to: { cell: { x: 6, y: 5 } } });
    mouse("pointerUp", box(), [104, 70]);
    expect(heard.map(({ type }) => type)).toEqual(["move", "drop"]);
    expect(stage().toScreen({ x: 0, y: 0 })).toEqual({ x: 0, y: 0 });
    expect(onPick).not.toHaveBeenCalled();
    heard.length = 0;
    mouse("pointerDown", box(), [88, 70]);
    mouse("pointerMove", box(), [120, 70]);
    fireEvent.keyDown(document.body, { key: "Escape" });
    mouse("pointerUp", box(), [120, 70]);
    expect(heard.map(({ type }) => type)).toEqual(["move", "cancel"]);
  });

  test("is moved from where its figure stands, also when its mark is out of view", async () => {
    const far: readonly StageMark[] = [{ id: "mira", at: { x: 900, y: 900 }, label: "Mira starts here", movable: true }];
    const near: readonly StageMark[] = [{ id: "mira", at: { x: 88, y: 96 }, label: "Mira starts here", movable: true }];
    const dropOf = async (marks: readonly StageMark[]): Promise<StageMarkEvent | undefined> => {
      const { box, heard, renderers } = await renderFigures({ figures: () => [MIRA], marks });
      await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 70 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]));
      mouse("pointerDown", box(), [88, 70]);
      mouse("pointerMove", box(), [100, 70]);
      mouse("pointerUp", box(), [100, 70]);
      cleanup();
      return heard.at(-1);
    };
    const [seen, away] = [await dropOf(near), await dropOf(far)];
    expect(seen).toMatchObject({ type: "drop", id: "mira" });
    expect(away).toEqual(seen);
  });

  test("lets a press pass a figure that is not shown", async () => {
    const hidden: StageFigure = { ...JON, style: { opacity: 0 } };
    const { box, heard, renderers } = await renderFigures({ figures: () => [hidden, MIRA], marks: MARKS });
    await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 90 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]));
    mouse("pointerDown", box(), [88, 90]);
    mouse("pointerUp", box(), [88, 90]);
    expect(heard).toEqual([{ type: "select", id: "mira" }]);
  });

  test("is selected by a click on its picture, the one in front where two overlap", async () => {
    const { box, heard, renderers } = await renderFigures({ figures: () => [JON, MIRA], marks: MARKS });
    await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 90 }, { x: 0, y: 0, zoom: 1 })).toEqual(["jon", "mira"]));
    for (const at of [[88, 90], [88, 70]] as const) {
      mouse("pointerDown", box(), at);
      mouse("pointerUp", box(), at);
    }
    expect(heard).toEqual([{ type: "select", id: "jon" }, { type: "select", id: "mira" }]);
  });

  test("leaves the right button to the map, and so does the main button on a figure without a mark", async () => {
    const { box, change, heard, renderers, stage } = await renderFigures({ figures: () => [MIRA], marks: MARKS });
    await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 70 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]));
    mouse("pointerDown", box(), [88, 70], 2);
    mouse("pointerMove", box(), [68, 60], 2);
    mouse("pointerUp", box(), [68, 60], 2);
    expect(stage().toScreen({ x: 20, y: 10 })).toEqual({ x: 0, y: 0 });
    change({ marks: MARKS.slice(1) });
    await wait();
    mouse("pointerDown", box(), [68, 60]);
    mouse("pointerMove", box(), [58, 60]);
    mouse("pointerUp", box(), [58, 60]);
    expect(stage().toScreen({ x: 30, y: 10 })).toEqual({ x: 0, y: 0 });
    expect(heard).toEqual([]);
  });

  test("shows a hand over its picture only", async () => {
    const { box, change, renderers } = await renderFigures({ figures: () => [MIRA], marks: MARKS, interactive: "none" });
    await waitFor(() => expect(renderers.at(-1)?.figuresAt({ x: 88, y: 70 }, { x: 0, y: 0, zoom: 1 })).toEqual(["mira"]));
    const move = (x: number): void => void fireEvent.pointerMove(box(), { pointerId: 1, pointerType: "mouse", buttons: 0, clientX: x, clientY: 70 });
    move(88);
    expect(box().style.cursor).toBe("grab");
    move(200);
    expect(box().style.cursor).toBe("default");
    change({ onMark: undefined });
    move(88);
    expect(box().style.cursor).toBe("pointer");
  });
});
