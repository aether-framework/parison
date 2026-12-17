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
 * Tests of who leads the camera of an embedded stage, against a model: whatever is played, saved, resized or asked,
 * the person's view stays until the camera is given back, and the shot's is exact while it leads.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { report, seeded, sequenceOf, shrink } from "../../chaos.test-support.ts";
import type { Failure } from "../../chaos.test-support.ts";
import type { StageCameraState, StageShot } from "../../stage-api/camera.ts";
import { panBy, viewRect, zoomAbout } from "../../view/canvas/camera.ts";
import { MapStage } from "../../view/canvas/stage.ts";
import { fakeStage } from "../../view/fixture.test-support.ts";
import { CameraLead, RETURN_MS } from "./cameraLead.ts";

/** What can happen to a stage. */
type Step =
  | "frame" | "shot" | "none" | "throws" | "keep" | "picture" | "pan" | "wheel" | "return" | "pause" | "play" | "less" | "moves" | "resize" | "point" | "later" | "without" | "with";

/** The steps and how often each happens. */
const STEPS: readonly (readonly [Step, number])[] = [
  ["frame", 8], ["shot", 6], ["none", 1], ["throws", 1], ["keep", 1], ["picture", 2], ["pan", 2], ["wheel", 2], ["return", 2], ["pause", 1],
  ["play", 1], ["less", 1], ["moves", 1], ["resize", 1], ["point", 2], ["later", 3], ["without", 1], ["with", 2],
];

/**
 * Runs steps on a real stage and its lead.
 *
 * @param steps - the steps
 * @param seed - the seed of the shots' places
 * @returns the first rule that was broken, or `null`
 */
function run(steps: readonly Step[], seed: number): Failure | null {
  const random = seeded(seed);
  let time = 0;
  const stage = new MapStage({ ...fakeStage(), frame: () => 1, cancel: () => undefined });
  stage.resize({ width: 960, height: 540 }, 1);
  stage.setCamera({ x: 0, y: 0, zoom: 1 });
  const lead = new CameraLead(stage, () => time);
  let shot: StageShot | null = { center: { x: 500, y: 500 }, zoom: "keep" };
  let asks: Parameters<CameraLead["ask"]>[0] = { playing: true, reducedMotion: false, playMoves: false };
  const heard: StageCameraState[] = [];
  const answer = (): StageShot | null => shot;
  const onCamera = (state: StageCameraState): void => void heard.push(state);
  const ask = (change: Partial<typeof asks>): void => {
    asks = { ...asks, ...change };
    lead.ask(asks);
  };
  ask({ shot: answer, onCamera });
  let person = false;
  let mine = JSON.stringify(stage.camera);
  const frame = (): void => {
    lead.before();
    lead.after();
  };
  for (const [index, step] of steps.entries()) {
    const fail = (rule: string, message: string): Failure => ({ rule, step: index, message });
    switch (step) {
      case "frame":
        time += 16;
        frame();
        break;
      case "later":
        time += 1000;
        frame();
        break;
      case "shot":
        shot = { ...(shot ?? {}), center: { x: random() * 4000, y: random() * 4000 } };
        break;
      case "keep":
        shot = { center: { x: random() * 4000, y: random() * 4000 }, zoom: "keep" };
        break;
      case "picture":
        shot = { center: { x: random() * 4000, y: random() * 4000 }, frame: { width: 480, height: 270 } };
        break;
      case "none":
        shot = null;
        break;
      case "throws":
        // What the SDK's guard makes of a callback that throws.
        shot = undefined as unknown as null;
        break;
      case "pan":
        lead.moved();
        stage.setCamera(panBy(stage.camera ?? { x: 0, y: 0, zoom: 1 }, 40, -25));
        person = true;
        break;
      case "wheel": {
        const before = lead.state().by;
        lead.zoomed();
        const current = stage.camera ?? { x: 0, y: 0, zoom: 1 };
        stage.setCamera(zoomAbout(current, current.zoom < 1 ? 1.7 : 0.8, { x: 10, y: 10 }));
        if (before === "person" && lead.state().by !== "person") {
          return fail("zooming keeps the camera the person's", "the shot took it");
        }
        person = lead.state().by === "person";
        break;
      }
      case "return":
        lead.returnToShot();
        person = person && asks.shot === undefined;
        break;
      case "pause":
        ask({ playing: false });
        break;
      case "play":
        ask({ playing: true });
        break;
      case "less":
        ask({ reducedMotion: !asks.reducedMotion });
        break;
      case "moves":
        ask({ playMoves: !asks.playMoves });
        break;
      case "resize":
        stage.resize({ width: 600 + Math.floor(random() * 600), height: 540 }, 1);
        break;
      case "point":
        // The embedder's `camera` property changes: it may only move a camera that no shot leads and nobody took.
        lead.place();
        break;
      case "without":
        asks = { playing: asks.playing, reducedMotion: asks.reducedMotion, playMoves: asks.playMoves, onCamera };
        lead.ask(asks);
        break;
      case "with":
        ask({ shot: answer });
        break;
    }
    if (person !== (lead.state().by === "person")) {
      return fail("the one who leads is the one who should", `it is ${lead.state().by}`);
    }
    const now = JSON.stringify(stage.camera);
    if (person && now !== mine && step !== "pan" && step !== "wheel" && step !== "resize") {
      return fail("only the person moves their view", `${step} moved it from ${mine} to ${now}`);
    }
    mine = now;
    if (step === "later") {
      frame();
      const told = heard.at(-1);
      const view = stage.camera === null ? null : viewRect(stage.camera, stage.viewSize);
      if (JSON.stringify(told?.view) !== JSON.stringify(view) || told?.by !== lead.state().by) {
        return fail("the embedder knows the camera", JSON.stringify(told));
      }
      if (!person && asks.shot !== undefined && shot !== null && shot !== undefined) {
        const middle = { x: (view?.x ?? 0) + (view?.width ?? 0) / 2, y: (view?.y ?? 0) + (view?.height ?? 0) / 2 };
        if (Math.abs(middle.x - shot.center.x) > 0.01 || Math.abs(middle.y - shot.center.y) > 0.01) {
          return fail("a shot at rest is shown", `${JSON.stringify(middle)} instead of ${JSON.stringify(shot.center)}`);
        }
      }
    }
    if (person && lead.state().picture !== null) {
      return fail("nothing is dimmed while the person looks around", JSON.stringify(lead.state()));
    }
  }
  const count = heard.length;
  frame();
  frame();
  time += RETURN_MS * 4;
  frame();
  const settled = heard.length;
  frame();
  frame();
  return heard.length === settled ? null : { rule: "a camera that stands is told once", step: steps.length, message: `${String(count)} to ${String(heard.length)}` };
}

describe("who leads the camera", () => {
  test("the person's view stays until it is given back, and the shot's is exact (seeded)", async () => {
    for (let seed = 1; seed <= (process.env["PARISON_SEEDS"] === "all" ? 200 : 20); seed++) {
      const steps = sequenceOf(seeded(seed), 120, STEPS);
      const failure = run(steps, seed);
      if (failure !== null) {
        const shrunk = await shrink(steps, failure, (shorter) => Promise.resolve(run(shorter, seed)));
        assert.fail(report("who leads the camera", seed, failure, shrunk));
      }
    }
  });
});
