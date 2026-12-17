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
 * Tests the picture of the preview in the scene view: the map's place, a scene without a map, a memory, and the one
 * switch for camera moves, which is the stage's.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { MapStageProps } from "@parison-api/core.map";
import { cleanup, fireEvent, screen } from "@testing-library/react";
import type { ReactElement } from "react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";

import TIMELINE from "../../../../../test/resources/replay/timeline.json";
import definition from "../../index.ts";
import type { SceneContent } from "../../scene/document.ts";

/** A wait step. */
const WAIT = { $payload: "core.cutscene:wait", version: 1, data: { millis: 500 } };

/** A scene whose first step is a memory. */
const MEMORY = {
  key: "k",
  cast: [],
  steps: [
    { id: "free", step: { $payload: "core.cutscene:memory", version: 1, data: { name: "Ten years ago" } } },
    { id: "look", in: { step: "free", outcome: "inside" }, step: WAIT },
  ],
} as unknown as SceneContent;

/** A scene of one wait. */
const PLAIN = { key: "k", cast: [], steps: [{ id: "free", step: WAIT }] } as unknown as SceneContent;

/**
 * Opens the scene view with the server's timeline.
 *
 * @param content - the scene
 * @param timeline - what the server works out
 * @param reducedMotion - whether the person asked for less motion
 * @param host - the host to open it in again, else a new one
 * @returns the fake host
 */
async function open(content: SceneContent, timeline: unknown = TIMELINE, reducedMotion = false, host = createFakeHost({ modules: [definition], theme: { reducedMotion } })): Promise<ReturnType<typeof createFakeHost>> {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  host.setAction("core.cutscene.replay", () => timeline);
  await renderView(entry, { content, module: definition, host });
  return host;
}

beforeEach(() => localStorage.clear());
afterEach(() => cleanup());

test("the scene's map has its place, and says so when the Maps module is off", async () => {
  await open(PLAIN);
  const picture = await screen.findByRole("group", { name: "The picture of the scene" });
  expect(picture.textContent).toContain("The Maps module is turned off");
  expect(screen.queryByRole("checkbox", { name: "Play camera moves" })).toBeNull();
});

test("a narrow window still shows the scene's picture, small, above the words", async () => {
  const wide = vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockReturnValue(new DOMRect(0, 0, 390, 800));
  try {
    await open(PLAIN);
    const picture = await screen.findByRole("group", { name: "The picture of the scene" });
    expect(picture.textContent).toContain("The Maps module is turned off");
    expect(screen.getByRole("button", { name: "From the beginning" })).toBeTruthy();
  } finally {
    wide.mockRestore();
  }
});

test("a scene without a map plays in front of an empty stage", async () => {
  const start = { ...TIMELINE.start, map: undefined };
  await open(PLAIN, { ...TIMELINE, start });
  expect(await screen.findByText("No map yet, so the scene plays in front of an empty stage.")).toBeTruthy();
  expect(screen.getByRole("button", { name: "From the beginning" })).toBeTruthy();
});

test("inside a memory a band names it, beside the picture", async () => {
  await open(MEMORY);
  fireEvent.click(await screen.findByRole("button", { name: "From the beginning" }));
  expect(await screen.findByText("Memory: Ten years ago. Your game's world stands still.")).toBeTruthy();
});

/** Hears what the stand-in stage is handed. */
const handed = vi.fn<(props: MapStageProps) => void>();

/**
 * A stand-in for the map's stage: like the real one it offers the switch for camera moves to a person who asked for
 * less motion, and it keeps what it was handed.
 *
 * @param props - what the scene hands the stage
 * @returns the stand-in
 */
function StandInStage(props: MapStageProps): ReactElement {
  handed(props);
  return (
    <label>
      <input type="checkbox" />
      Play camera moves
    </label>
  );
}

/** The Maps module, with only its stage. */
const maps = defineModule({
  id: "core.map",
  views: [],
  slots: [defineProvidedComponent("core.map/stage@1")],
  contributions: [provideComponent("core.map/stage@1", async () => StandInStage as never)],
});

test("with less motion the camera switch is the stage's alone, and the shot cuts as the stage asks", async () => {
  handed.mockClear();
  const start = { ...TIMELINE.start, camera: { at: { x: 24, y: 72 }, zoom: 2 } };
  await open(PLAIN, { ...TIMELINE, start }, true, createFakeHost({ modules: [definition, maps], theme: { reducedMotion: true } }));
  await screen.findByRole("checkbox", { name: "Play camera moves" });
  expect(screen.getAllByRole("checkbox", { name: "Play camera moves" })).toHaveLength(1);
  const stage = handed.mock.lastCall?.[0];
  const view = { x: 0, y: 0, width: 100, height: 100 };
  const cut = stage?.shot?.({ view, time: 0, reducedMotion: true });
  const moving = stage?.shot?.({ view, time: 0, reducedMotion: false });
  expect(cut?.center).toEqual({ x: 24, y: 72 });
  expect(cut?.frame).toEqual({ width: 240, height: 135 });
  expect(moving).toEqual(cut);
});

/** A scene that fades out and then waits. */
const FADED = {
  key: "k",
  cast: [],
  steps: [
    { id: "free", step: { $payload: "core.cutscene:fade", version: 1, data: { covers: true, color: "#102030" } } },
    { id: "look", step: WAIT },
  ],
} as unknown as SceneContent;

/** What the server works out for {@link FADED}: the fade, then a wait. */
const FADED_TIMELINE = {
  ...TIMELINE,
  steps: {
    free: { ...TIMELINE.steps.free, length: { known: true, millis: 1000 }, to: { known: true, stretch: 0, millis: 1000 }, route: undefined, assumes: [] },
    look: { ...TIMELINE.steps.look, from: { known: true, stretch: 0, millis: 1000 }, to: { known: true, stretch: 0, millis: 1500 }, length: { known: true, millis: 500 }, before: { since: "free" }, route: undefined, assumes: [] },
  },
  order: ["free", "look"],
  stretches: [{ length: { known: true, millis: 1500 }, taken: true }],
  end: { known: true, stretch: 0, millis: 1500 },
  after: { since: "look" },
};

test("after a fade the picture stays faded, drawn over the map and told in words", async () => {
  await open(FADED, FADED_TIMELINE);
  fireEvent.click(await screen.findByRole("button", { name: "From the beginning" }));
  fireEvent.click(await screen.findByRole("button", { name: "Next" }));
  const layer = await screen.findByTestId("stage-overlay");
  const cover = layer.querySelector<HTMLElement>("[data-part=cover]");
  expect(cover?.style.opacity).toBe("1");
  expect(cover?.style.backgroundColor).not.toBe("");
  expect(layer.getAttribute("aria-hidden")).toBe("true");
  expect(screen.getByRole("group", { name: "The picture of the scene" }).textContent).toContain("The picture is faded out.");
});
