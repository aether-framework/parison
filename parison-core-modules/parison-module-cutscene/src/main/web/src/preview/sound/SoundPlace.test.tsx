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
 * The preview's sound in the open scene: captions for every sound, off until the first Play, then heard and remembered.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";

import definition from "../../index.ts";
import type { SceneContent } from "../../scene/document.ts";
import type { TimedStep, Timeline } from "../../timeline/timeline.ts";

const START = (id: string, data: object) => ({ id, step: { $payload: "core.cutscene:sound-start", version: 1, data } });
const SCENE = { key: "k", cast: [], steps: [START("a", { file: { asset: "waltz" }, loops: true }), START("b", { channel: "door", file: { asset: "gone" } })] } as unknown as SceneContent;

const timed = (millis: number): TimedStep => ({ from: { known: true as const, stretch: 0, millis: 0 }, to: { known: true as const, stretch: 0, millis }, length: { known: true as const, millis }, reached: true, waitsFor: [], ways: [], before: {}, assumes: [], rests: [] });
const TIMELINE: Timeline = {
  of: "sound",
  steps: { a: timed(0), b: timed(0) },
  order: ["a", "b"],
  stretches: [{ length: { known: true, millis: 60_000 }, taken: true }],
  end: { known: true, stretch: 0, millis: 60_000 },
  rests: [],
  start: { people: {}, facts: {}, camera: { zoom: 1 }, sounds: {}, variant: {}, unsure: [] },
  after: {},
};

/** The `<audio>` elements made, in place of the browser's. */
const made: FakeAudio[] = [];

/** An `<audio>` element that only remembers what was done to it. */
class FakeAudio {
  src: string;
  loop = false;
  preload = "";
  volume = 1;
  currentTime = 0;
  readyState = 4;
  paused = true;

  constructor(src: string) {
    this.src = src;
    made.push(this);
  }

  addEventListener(): void {}

  play(): Promise<void> {
    this.paused = false;
    return Promise.resolve();
  }

  pause(): void {
    this.paused = true;
  }

  removeAttribute(): void {
    this.src = "";
  }

  load(): void {}
}

beforeEach(() => {
  localStorage.clear();
  made.length = 0;
  vi.stubGlobal("Audio", FakeAudio);
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

/** Opens the scene with its sound files; `gone` is missing. */
async function open(): Promise<void> {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition], assets: [{ id: "waltz", name: "waltz.ogg", durationMs: 8_000 }] });
  host.setAction("core.cutscene.replay", () => TIMELINE);
  await renderView(entry, { content: SCENE, module: definition, host });
}

test("every sound has its caption, also with sound off and for a missing file", async () => {
  await open();
  const captions = await screen.findByRole("list", { name: "Heard now" });
  await waitFor(() => expect(captions.textContent).toContain("waltzon music, plays on"));
  expect(captions.textContent).toContain("Sound file missingon door");
  expect(screen.getByRole("button", { name: "Sound off" }).getAttribute("aria-pressed")).toBe("false");
  expect(screen.getByText("Comes on with the first Play")).toBeTruthy();
  expect(made).toHaveLength(0);
});

test("the first Play turns sound on and plays the file; turning it off stops it and is remembered", async () => {
  await open();
  await screen.findByText("waltz");
  fireEvent.click(screen.getByRole("button", { name: "Play" }));
  const toggle = await screen.findByRole("button", { name: "Sound on" });
  expect(toggle.getAttribute("aria-pressed")).toBe("true");
  await waitFor(() => expect(made.filter((audio) => audio.src !== "" && !audio.paused)).toHaveLength(1));
  expect(made[0]?.loop).toBe(true);
  fireEvent.click(toggle);
  await screen.findByRole("button", { name: "Sound off" });
  expect(made.every((audio) => audio.src === "")).toBe(true);
  expect(screen.queryByText("Comes on with the first Play")).toBeNull();
});
