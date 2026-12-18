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
 * Checks the day on the map: the stage shows the map the character is on at the clock's minute and switches at a door,
 * the figure stands where the simulation puts it, the time can be dragged and a step clicked, the current step is
 * marked, the stage's shot follows her and leaves the way back to the stage, with reduced motion the figure steps, and
 * looking at the day writes nothing.
 *
 * @packageDocumentation
 */

import type { MapPainter, MapStageCamera, MapSummary, StageCameraState, StageFigure, StageFrame, StageShot } from "@parison-api/core.map";
import type { WorldClock, WorldMoment } from "@parison-api/core.world";
import { defineModule, defineProvidedComponent, defineService, documentType, provideComponent } from "@parison/module-sdk";
import type { ProvidedProps } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";

import type { SimulatedDayJson, SimulatedSpanJson } from "./model/wire.ts";
import { ScheduleEditor } from "./ScheduleEditor.tsx";

const MIRA = "019a0000-0000-7000-8000-000000000001";

const HOME = "019a0000-0000-7000-8000-0000000000a1";

const MARKET = "019a0000-0000-7000-8000-0000000000a2";

/**
 * Makes a span.
 *
 * @param over - what differs from a stay
 * @returns the span
 */
function span(over: Partial<SimulatedSpanJson>): SimulatedSpanJson {
  return { walking: false, from: 0, until: 0, late: 0, cost: 0, stretches: [], ...over };
}

/** Sleeps at home till 7:00, walks four cells on the home map and two on the market through the door, sells till 18:00. */
const DAY: SimulatedDayJson = {
  character: MIRA,
  planSet: "set",
  plan: "plan",
  reused: [],
  misses: [],
  spans: [
    span({ from: 0, until: 420, place: `${HOME}#bed`, cell: { x: 1, y: 1 }, facing: "SOUTH" }),
    span({
      walking: true,
      from: 420,
      until: 450,
      stop: "s1",
      stretches: [
        { map: HOME, cells: [{ x: 1, y: 1 }, { x: 2, y: 1 }, { x: 3, y: 1 }, { x: 4, y: 1 }] },
        { map: MARKET, cells: [{ x: 0, y: 4 }, { x: 1, y: 4 }] },
      ],
    }),
    span({ from: 450, until: 1080, stop: "s1", place: `${MARKET}#stall`, cell: { x: 1, y: 4 }, activity: "cast#sell" }),
  ],
};

/**
 * Makes a map summary of 16 pixel cells.
 *
 * @param id - its id
 * @param name - its name
 * @returns the summary
 */
function summary(id: string, name: string): MapSummary {
  return { id, name, orientation: "orthogonal", width: 20, height: 20, tileWidth: 16, tileHeight: 16 } as unknown as MapSummary;
}

const SUMMARIES = new Map([
  [HOME, summary(HOME, "Mira's house")],
  [MARKET, summary(MARKET, "Market")],
]);

/** What the stand-in stage was last told: its map, camera, live drawing, figures, shot and whether time runs. */
const stage: {
  map: string | null;
  camera: MapStageCamera | undefined;
  draw: ((painter: MapPainter, view: unknown, time: number) => void) | undefined;
  figures: ((frame: StageFrame) => readonly StageFigure[]) | undefined;
  shot: ((frame: StageFrame) => StageShot | null) | undefined;
  shotLabel: string | undefined;
  playing: boolean | undefined;
  onCamera: ((camera: StageCameraState) => void) | undefined;
} = { map: null, camera: undefined, draw: undefined, figures: undefined, shot: undefined, shotLabel: undefined, playing: undefined, onCamera: undefined };

/**
 * Records what the stand-in stage was told to show.
 *
 * @param props - the stage's properties
 */
function remember(props: ProvidedProps<"core.map/stage@1">): void {
  stage.map = props.map;
  stage.camera = props.camera;
  stage.draw = props.drawLive as typeof stage.draw;
  stage.figures = props.figures;
  stage.shot = props.shot;
  stage.shotLabel = props.shotLabel;
  stage.playing = props.playing;
  stage.onCamera = props.onCamera;
}

/**
 * The stand-in stage: records what it is told to show.
 *
 * @param props - the stage's properties
 * @returns a box with the stage's name
 */
function FakeStage(props: ProvidedProps<"core.map/stage@1">): ReactElement {
  remember(props);
  return <div role="application" tabIndex={0} aria-label={props.label} data-map={props.map} />;
}

const mapModule = defineModule({
  id: "core.map",
  views: [],
  slots: [defineProvidedComponent("core.map/stage@1"), defineProvidedComponent("core.map/location-field@1")],
  services: [
    defineService("core.map/maps@1", {
      version: "1.0",
      create: () => ({ map: async (id: string) => SUMMARIES.get(id) ?? null, subscribe: () => () => undefined }) as never,
    }),
  ],
  contributions: [provideComponent("core.map/stage@1", async () => FakeStage)],
});

/** A shared clock the test sets, with the times set through it. */
interface TestClock {
  /** The clock. */
  readonly clock: WorldClock;
  /** The minutes set through the clock. */
  readonly set: number[];
  /**
   * Moves the clock and tells its listeners.
   *
   * @param minute - the new minute
   * @param playing - whether it runs
   */
  readonly go: (minute: number, playing?: boolean) => void;
}

/**
 * Makes a shared clock.
 *
 * @param minute - the minute it starts at
 * @returns the clock
 */
function testClock(minute: number): TestClock {
  let moment = { time: { day: 0, minute }, playing: false, speed: 15, flags: {}, variables: {}, inputs: {} } as unknown as WorldMoment;
  const listeners = new Set<() => void>();
  const set: number[] = [];
  const go = (next: number, playing = false): void => {
    moment = { ...moment, time: { day: 0, minute: next }, playing } as WorldMoment;
    for (const listener of listeners) listener();
  };
  const clock = {
    moment: () => moment,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    setTime: (time: { readonly minute: number }) => {
      set.push(time.minute);
      go(time.minute);
    },
    setPlaying: () => undefined,
  } as unknown as WorldClock;
  return { clock, set, go };
}

const PROBE = documentType<unknown>("core.npc", "probe");

/** One thing the stand-in painter was asked to draw. */
interface Drawn {
  /** The painter call. */
  readonly kind: string;
  /** Where. */
  readonly at: { readonly x: number; readonly y: number } | undefined;
  /** Its description. */
  readonly description: string;
}

/**
 * Runs the stage's live drawing once on a stand-in painter.
 *
 * @param time - the wall time
 * @returns what it drew
 */
function drawn(time: number): Drawn[] {
  const calls: Drawn[] = [];
  const painter = {
    image: (_source: unknown, _frame: unknown, at: { x: number; y: number }, options: { description: string }) => calls.push({ kind: "image", at, description: options.description }),
    circle: (at: { x: number; y: number }, _radius: number, options: { description: string }) => calls.push({ kind: "circle", at, description: options.description }),
    path: (_points: unknown, options: { description: string }) => calls.push({ kind: "path", at: undefined, description: options.description }),
    label: (_text: string, at: { x: number; y: number }, options: { description: string }) => calls.push({ kind: "label", at, description: options.description }),
  } as unknown as MapPainter;
  stage.draw?.(painter, {}, time);
  return calls;
}

/**
 * Asks the stand-in stage's figures for Mira at a wall time.
 *
 * @param time - the wall time
 * @returns where her feet stand, or `undefined` when she is not on the stage
 */
function figure(time: number): { readonly x: number; readonly y: number } | undefined {
  return stage.figures?.(frameAt(time)).find((each) => each.id === MIRA)?.foot;
}

/**
 * Makes the moment a stage asks for.
 *
 * @param time - the wall time
 * @returns the frame
 */
function frameAt(time: number): StageFrame {
  return { view: { x: 0, y: 0, width: 320, height: 240 }, time, reducedMotion: false };
}

/**
 * Renders the schedule editor of Mira with a simulated day.
 *
 * @param clock - the shared clock
 * @param reducedMotion - whether the person asked for less motion
 * @returns the view
 */
async function render(clock: TestClock, reducedMotion = false): Promise<Awaited<ReturnType<typeof renderView>>> {
  const world = defineModule({
    id: "core.world",
    views: [],
    slots: [defineProvidedComponent("core.world/time-control@1")],
    services: [defineService("core.world/clock@1", { version: "1.0", create: () => clock.clock })],
  });
  const host = createFakeHost({ modules: [definition, world, mapModule], confirm: true, theme: { reducedMotion } });
  host.setAction("core.npc.simulate", () => ({ day: 0, from: 0, until: 1440, values: {}, characters: [DAY] }));
  host.setAction("core.npc.explain", () => ({ lines: [] }));
  return renderView(
    () => <ScheduleEditor value={{ planSets: [] }} onChange={() => true} characterName="Mira" documentId={MIRA} />,
    {
      documentType: PROBE,
      content: {},
      module: definition,
      host,
      projectWork: [
        { id: MIRA, module: "core.npc", type: "character", name: "Mira", content: { key: "mira", values: {} } },
        { id: "019a0000-0000-7000-8000-000000000003", module: "core.npc", type: "cast", name: "Cast", content: { activities: [{ id: "sell", key: "selling", name: "Selling" }] } },
      ],
    },
  );
}

/**
 * Waits for the stage to show a map with its grid known, so the live drawing puts the figure down.
 *
 * @param map - the map expected
 */
async function stageOn(map: string): Promise<void> {
  await waitFor(() => {
    expect(stage.map).toBe(map);
    expect(figure(0)).toBeDefined();
  }, { timeout: patience(3000) });
}

afterEach(() => {
  cleanup();
  Object.assign(stage, { map: null, camera: undefined, draw: undefined, figures: undefined, shot: undefined, shotLabel: undefined, playing: undefined, onCamera: undefined });
});

describe("the day on the map", () => {
  test("the figure stands where the simulation puts her at the clock's minute", async () => {
    const clock = testClock(100);
    await render(clock);
    await stageOn(HOME);
    // Asleep in bed: the foot of cell (1,1) on 16 pixel cells, the dot above it.
    expect(figure(0)?.x).toBe(24);
    act(() => clock.go(430));
    await stageOn(HOME);
    // Ten minutes into a walk of five steps over thirty: the second cell along.
    expect(figure(0)?.x).toBe(40);
  });

  test("the stage switches maps when she passes the door, and draws only the way on the map it shows", async () => {
    const clock = testClock(430);
    await render(clock);
    await stageOn(HOME);
    expect(drawn(0).some((call) => call.kind === "path")).toBe(true);
    act(() => clock.go(445));
    await stageOn(MARKET);
    // The fifth cell of six, the first beyond the door: (0,4) on the market, her feet on the lower edge of the cell.
    expect(figure(0)?.x).toBe(8);
    expect(figure(0)?.y).toBe(80);
    act(() => clock.go(600));
    await stageOn(MARKET);
  });

  test("dragging the time sets the shared clock, and clicking a step sets it to the step's start", async () => {
    const clock = testClock(100);
    const view = await render(clock);
    await stageOn(HOME);
    fireEvent.change(view.getByRole("slider", { name: /time of the day/i }), { target: { value: "500" } });
    expect(clock.set).toEqual([500]);
    await stageOn(MARKET);
    const steps = view.getByRole("list", { name: "The day, step by step" });
    fireEvent.click(within(steps).getByRole("button", { name: /on the way/i }));
    expect(clock.set).toEqual([500, 420]);
  });

  test("the step the minute falls in is marked as the current one", async () => {
    const clock = testClock(100);
    const view = await render(clock);
    await stageOn(HOME);
    const steps = view.getByRole("list", { name: "The day, step by step" });
    const rows = within(steps).getAllByRole("button");
    expect(rows.map((row) => row.getAttribute("aria-current"))).toEqual(["step", null, null]);
    act(() => clock.go(700));
    await waitFor(() => expect(rows.map((row) => row.getAttribute("aria-current"))).toEqual([null, null, "step"]), { timeout: patience(3000) });
    expect(rows[2]?.textContent).toContain("Selling");
    expect(rows[2]?.textContent).toContain("Market");
  });

  test("the stage's shot follows her, opening close and then keeping the person's zoom, and the way back is the stage's own", async () => {
    const clock = testClock(100);
    const view = await render(clock);
    await stageOn(HOME);
    // Asleep in bed: the shot looks at her feet, close at first.
    expect(stage.shot?.(frameAt(0))).toEqual({ center: { x: 24, y: 32 }, zoom: 2 });
    // The stage offers the way back once the person took the camera; the walk names it and has no button of its own.
    expect(stage.shotLabel).toBe("Follow Mira");
    expect(view.queryByRole("button", { name: "Follow Mira" })).toBeNull();
    // Once the stage shows her close, the zoom is the person's: the wheel zooms without taking the camera.
    act(() => stage.onCamera?.({ center: { x: 24, y: 32 }, zoom: 2, view: { x: 0, y: 0, width: 160, height: 120 }, by: "shot" }));
    await waitFor(() => expect(stage.shot?.(frameAt(0))).toEqual({ center: { x: 24, y: 32 }, zoom: "keep" }), { timeout: patience(3000) });
    act(() => clock.go(430));
    await stageOn(HOME);
    expect(stage.shot?.(frameAt(0))).toEqual({ center: { x: 40, y: 32 }, zoom: "keep" });
  });

  test("time runs on the stage only while the shared clock plays", async () => {
    const clock = testClock(430);
    await render(clock);
    await stageOn(HOME);
    expect(stage.playing).toBe(false);
    act(() => clock.go(431, true));
    await waitFor(() => expect(stage.playing).toBe(true), { timeout: patience(3000) });
    act(() => clock.go(432, false));
    await waitFor(() => expect(stage.playing).toBe(false), { timeout: patience(3000) });
  });

  test("a character without a drawable look still stands on the stage, as a figure without a picture and with her name", async () => {
    const clock = testClock(100);
    await render(clock);
    await stageOn(HOME);
    expect(stage.figures?.(frameAt(0))).toEqual([{ id: MIRA, name: "Mira", foot: { x: 24, y: 32 }, image: null }]);
  });

  test("watching the day, scrubbing it and moving around writes nothing: no document changes, and only the simulation is asked", async () => {
    const clock = testClock(100);
    const view = await render(clock);
    await stageOn(HOME);
    const versions = (): (number | undefined)[] => [MIRA, "019a0000-0000-7000-8000-000000000003"].map((id) => view.host.server.get(id)?.summary.version);
    const before = versions();
    const asked: string[] = [];
    view.host.setAction("core.npc.simulate", () => (asked.push("simulate"), { day: 0, from: 0, until: 1440, values: {}, characters: [DAY] }));
    view.host.setAction("core.npc.explain", () => (asked.push("explain"), { lines: [] }));
    fireEvent.change(view.getByRole("slider", { name: /time of the day/i }), { target: { value: "500" } });
    await stageOn(MARKET);
    act(() => stage.onCamera?.({ center: { x: 0, y: 0 }, zoom: 3, view: { x: 0, y: 0, width: 1, height: 1 }, by: "person" }));
    act(() => clock.go(700, true));
    fireEvent.click(within(view.getByRole("list", { name: "The day, step by step" })).getByRole("button", { name: /on the way/i }));
    await stageOn(HOME);
    expect(versions()).toEqual(before);
    expect(asked.every((name) => name === "simulate" || name === "explain")).toBe(true);
  });

  test("while the clock plays she walks on between ticks, and with reduced motion she steps from cell to cell", async () => {
    const smooth = testClock(430);
    await render(smooth);
    await stageOn(HOME);
    act(() => smooth.go(431, true));
    await stageOn(HOME);
    // Eleven minutes into the walk she is five sixths of the way from the second cell (x 40) to the third (x 56).
    const now = figure(performance.now())?.x ?? 0;
    expect(now).toBeGreaterThan(53);
    expect(now).toBeLessThanOrEqual(56);
    // Half a second at 15 game minutes a second would be seven minutes; she runs ahead by one tick's gap at most.
    expect(figure(performance.now() + 500)?.x).toBeCloseTo(56, 5);
    cleanup();
    stage.map = null;
    stage.figures = undefined;

    const stepped = testClock(430);
    await render(stepped, true);
    await stageOn(HOME);
    act(() => stepped.go(431, true));
    await stageOn(HOME);
    expect(figure(performance.now() + 500)?.x).toBe(40);
  });
});
