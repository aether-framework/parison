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
 * Seeded tests of the life of an embedded stage: whatever the person, the scene, the server and the browser do in
 * whatever order, the stage ends up showing the newest map from where its leader wants, and leaves nothing behind.
 *
 * @remarks
 * The rules, each checked with every frame or after every step:
 *
 * - `newest`: once the server answers, the stage shows the newest saved map; no frame goes back to an older one and
 *   none is empty after the map showed.
 * - `camera`: while the scene leads, the camera is at the newest shot; once the person moved the map, nothing but the
 *   person or the way back moves the camera.
 * - `idle`: a stage that does not play stops asking for frames.
 * - `end`: a stage that is gone asks for no frame, reads no shot and draws nothing.
 * - `unwritten`: looking at a map changes nothing on the server.
 *
 * Frames are handed out by the test, so a run does not depend on how fast the machine is.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, createEvent, fireEvent } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, beforeAll, describe, expect, test } from "vitest";

import type { MapStageProps, StageShot } from "../../api.ts";
import { report, seeded, sequenceOf, shrink } from "../../chaos.test-support.ts";
import type { Failure } from "../../chaos.test-support.ts";
import definition from "../../index.ts";
import type { Camera } from "../../render/geometry.ts";
import type { StageEnvironment } from "../../view/canvas/stage.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

/** How many steps a run has; each save shows the next tile of the sheet, which has 13 left. */
const LENGTH = 12;

/** The map of the tests, 640 by 640 world pixels, on a stage of 320 by 240. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000b1";

/** The part that holds the ground. */
const GROUND = "tiles/ground/0,0";

/** The cell that tells the saved maps apart. */
const CELL = 2 * 32 + 2;

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/** What can happen to a stage. */
type Step = "pan" | "wheel" | "back" | "shot" | "play" | "save" | "failingSave" | "hold" | "answer" | "take" | "giveBack" | "hide" | "show" | "escape" | "motion" | "delete";

/** The steps with their weights. */
const STEPS: readonly (readonly [Step, number])[] = [
  ["pan", 3], ["wheel", 2], ["back", 3], ["shot", 4], ["play", 2], ["save", 4], ["failingSave", 0.3], ["hold", 2], ["answer", 2],
  ["take", 1], ["giveBack", 2], ["hide", 1.5], ["show", 3], ["escape", 1], ["motion", 1], ["delete", 0.3],
];

/** How things must be. */
interface Model {
  /** Whether the embedder shows the stage. */
  shown: boolean;
  /** Whether the map is gone. */
  deleted: boolean;
  /** Whether the browser took the canvas. */
  lost: boolean;
  /** Whether time runs. */
  playing: boolean;
  /** Whether the person asked for less motion. */
  less: boolean;
  /** Who leads the camera: the scene, or the person, whose camera must stay. */
  person: Camera | null;
  /** Where the shot's middle is. */
  shot: number;
  /** The ground of the newest saved map. */
  ground: number;
  /** How many times the test saved the map. */
  saves: number;
}

/** A rule that was broken; thrown to end a run. */
class Broken extends Error {
  /** The rule. */
  readonly rule: string;

  /**
   * Names the rule.
   *
   * @param rule - the rule
   * @param message - what was seen
   */
  constructor(rule: string, message: string) {
    super(message);
    this.rule = rule;
  }
}

/**
 * Plays steps on a fresh stage.
 *
 * @param steps - the steps; one that makes no sense at its place does nothing
 * @returns the first broken rule, or `null`
 */
async function played(steps: readonly Step[]): Promise<Failure | null> {
  const model: Model = { shown: true, deleted: false, lost: false, playing: true, less: false, person: null, shot: 300, ground: 3, saves: 0 };
  const base = fakeStage();
  /** The frames the stage asked for and did not get yet. */
  const asked = new Map<number, () => void>();
  let handles = 0;
  let shots = 0;
  /** The last frame of the stage that shows now. */
  let last: { readonly camera: Camera; readonly ground: number | null } | null = null;
  let frames = 0;
  let broken: Broken | null = null;
  const fail = (rule: string, message: string): void => {
    broken ??= new Broken(rule, message);
  };
  const env: StageEnvironment = {
    ...base,
    frame: (callback) => {
      asked.set(++handles, callback);
      return handles;
    },
    cancel: (handle) => void asked.delete(handle),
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
        const layer = map.layers.find(({ id }) => id === "ground");
        const ground = layer?.kind === "tiles" ? (layer.cells.chunk(0, 0)?.[CELL] ?? null) : null;
        if (!model.shown) {
          fail("end", "a stage that is gone drew");
        }
        if (last !== null && last.ground !== null && (ground === null || ground < last.ground)) {
          fail("newest", `a frame showed ${String(ground)} after ${String(last.ground)}`);
        }
        last = { camera: args[1], ground };
        frames++;
        return render(...args);
      };
      return renderer;
    },
  };
  const shotAt = (x: number): (() => StageShot) => () => {
    shots++;
    return { center: { x, y: 250 }, zoom: 2 };
  };
  let change = (props: Partial<MapStageProps>): void => void props;
  let show = (shown: boolean): void => void shown;

  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement | null {
    const [props, setProps] = useState<Partial<MapStageProps>>({ shot: shotAt(model.shot), playing: true });
    const [shown, setShown] = useState(true);
    change = (next) => act(() => setProps((current) => ({ ...current, ...next })));
    show = (next) => act(() => setShown(next));
    return shown ? (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet slot="core.map/stage@1" props={{ map: MAP_ID, label: "Stage", ...props }} fallback={<p>The stage failed</p>} />
      </StageEnvironmentContext>
    ) : null;
  }

  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(SceneView, {
    documentType: documentType<unknown>("acme.scene", "scene"),
    content: {},
    module: sceneModule,
    host,
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Sonnenbach", parted: true, content: MAP_CONTENT }],
  });
  const { server } = view.host;
  const firstVersion = server.get(MAP_ID)?.summary.version ?? 0;
  /** Lets the answers through that wait, or `null` while none is held. */
  let answer: (() => void) | null = null;

  /**
   * Hands out the frames asked for so far and lets replies arrive.
   *
   * @returns when they have
   */
  const tick = (): Promise<void> =>
    act(async () => {
      const due = [...asked];
      asked.clear();
      for (const [, callback] of due) {
        callback();
      }
      await new Promise((resolve) => setTimeout(resolve, 0));
    });

  /**
   * Hands out frames until something holds.
   *
   * @param rule - the rule that is broken when it never does
   * @param holds - says what is still wrong, or `null`
   */
  const until = async (rule: string, holds: () => string | null): Promise<void> => {
    // Generous, as it only ends a run that is broken: a failed read is tried again after three seconds.
    const end = performance.now() + patience(15_000);
    for (;;) {
      await tick();
      if (broken !== null) {
        throw broken;
      }
      const wrong = holds();
      if (wrong === null) {
        return;
      }
      if (performance.now() > end) {
        throw new Broken(rule, wrong);
      }
    }
  };

  /** Checks every rule that can be checked now. */
  const check = async (): Promise<void> => {
    if (model.saves + firstVersion !== (server.get(MAP_ID)?.summary.version ?? model.saves + firstVersion)) {
      throw new Broken("unwritten", `the map has version ${String(server.get(MAP_ID)?.summary.version)} after ${String(model.saves)} saves`);
    }
    if (!model.shown) {
      const before = { frames, shots };
      await tick();
      await tick();
      if (asked.size > 0 || frames !== before.frames || shots !== before.shots) {
        throw new Broken("end", `${String(asked.size)} frames asked for, ${String(frames - before.frames)} drawn and ${String(shots - before.shots)} shots read after the end`);
      }
      return;
    }
    if (model.deleted) {
      if (answer !== null) {
        // A stage shown again while the server is silent cannot know yet; it must once the answer is there.
        await tick();
        return;
      }
      await until("newest", () => (view.queryByText("This map isn't there, or you can't see it.") === null ? "a deleted map is not said to be gone" : null));
      return;
    }
    if (answer !== null || model.lost) {
      // Frames go on with what is there; the rules of every frame hold them.
      await tick();
      await tick();
    } else {
      await until("newest", () => (last?.ground === model.ground ? null : `the ground shows ${String(last?.ground)} instead of ${String(model.ground)}`));
    }
    if (last === null || model.lost) {
      return;
    }
    const { person, shot } = model;
    await until("camera", () => {
      const camera = last?.camera;
      const wanted = person ?? { x: shot - 80, y: 190, zoom: 2 };
      return camera !== undefined && near(camera, wanted) ? null : `the camera is ${JSON.stringify(camera)} instead of ${JSON.stringify(wanted)} of ${person === null ? "the shot" : "the person"}`;
    });
    if (!model.playing && answer === null) {
      await until("idle", () => (asked.size === 0 ? null : "a stage that does not play asks for frames without end"));
    }
  };

  /**
   * Moves the map as the person and remembers where it went.
   *
   * @param move - the input
   */
  const moved = async (move: (box: HTMLElement) => void): Promise<void> => {
    const box = view.queryByRole("application", { name: "Stage" });
    const before = last?.camera;
    if (box === null || before === undefined || model.lost) {
      return;
    }
    act(() => move(box));
    await until("camera", () => (last !== null && !near(last.camera, before) ? null : "the person's move does not move the map"));
    model.person = last?.camera ?? null;
  };

  /** Saves the map with the next ground. */
  const save = (): void => {
    model.ground++;
    model.saves++;
    act(() => server.editPart(MAP_ID, GROUND, () => chunk({ [CELL]: model.ground })));
  };

  /**
   * Takes a step.
   *
   * @param step - the step
   * @returns when it is taken
   */
  const take = async (step: Step): Promise<void> => {
    const alive = model.shown && !model.deleted;
    const canvas = view.container.querySelector("canvas");
    switch (step) {
      case "pan":
        return moved((box) => {
          fireEvent.pointerDown(box, { pointerId: 1, button: 2, buttons: 2, clientX: 100, clientY: 100 });
          fireEvent.pointerMove(box, { pointerId: 1, button: 2, buttons: 2, clientX: 90, clientY: 96 });
          fireEvent.pointerUp(box, { pointerId: 1, button: 2, clientX: 90, clientY: 96 });
        });
      case "wheel":
        return moved((box) => {
          const turned = createEvent.wheel(box, { deltaY: (last?.camera.zoom ?? 1) > 2 ? 120 : -120 });
          // The test's browser leaves out where the pointer is, which every real one tells.
          Object.defineProperties(turned, { clientX: { value: 40 }, clientY: { value: 30 } });
          fireEvent(box, turned);
        });
      case "back": {
        const button = view.queryByRole("button", { name: "Back to the scene" });
        if (alive && (button !== null) !== (model.person !== null)) {
          throw new Broken("camera", `the way back is ${button === null ? "missing" : "shown"} while ${model.person === null ? "the scene" : "the person"} leads`);
        }
        if (button !== null) {
          fireEvent.click(button);
          model.person = null;
        }
        return undefined;
      }
      case "shot":
        model.shot = model.shot >= 400 ? 200 : model.shot + 20;
        return change({ shot: shotAt(model.shot) });
      case "play":
        model.playing = !model.playing;
        return change({ playing: model.playing });
      case "save":
        return model.deleted ? undefined : save();
      case "failingSave":
        if (alive && answer === null) {
          server.failNext("parts", { problem: "server", message: "Away" });
          save();
        }
        return undefined;
      case "hold":
        answer ??= server.hold("parts");
        return undefined;
      case "answer":
        act(() => answer?.());
        answer = null;
        return undefined;
      case "take":
        if (canvas !== null && !model.lost) {
          model.lost = true;
          act(() => void canvas.dispatchEvent(new Event("contextlost")));
        }
        return undefined;
      case "giveBack":
        if (canvas !== null && model.lost) {
          model.lost = false;
          act(() => void canvas.dispatchEvent(new Event("contextrestored")));
        }
        return undefined;
      case "hide":
        model.shown = false;
        show(false);
        model.lost = false;
        model.person = null;
        last = null;
        return undefined;
      case "show":
        model.shown = true;
        return show(true);
      case "escape": {
        const box = view.queryByRole("application", { name: "Stage" });
        return box === null ? undefined : void fireEvent.keyDown(box, { key: "Escape" });
      }
      case "motion":
        model.less = !model.less;
        return act(() => view.host.setTheme({ reducedMotion: model.less }));
      default:
        if (!model.deleted && model.shown && answer === null) {
          model.deleted = true;
          model.lost = false;
          model.person = null;
          act(() => server.remove(MAP_ID));
        }
        return undefined;
    }
  };

  let at = 0;
  try {
    await check();
    for (const step of steps) {
      await take(step);
      await check();
      at++;
    }
    // Whatever was still under way ends well too.
    for (const step of ["answer", "giveBack", "show", "back", "hide"] as const) {
      await take(step);
      await check();
    }
    return null;
  } catch (error) {
    if (error instanceof Broken) {
      return { rule: error.rule, step: at, message: error.message };
    }
    throw error;
  } finally {
    act(() => answer?.());
    cleanup();
  }
}

/**
 * Returns whether two cameras show the same.
 *
 * @param a - one camera
 * @param b - the other
 * @returns `true` when they do
 */
function near(a: Camera, b: Camera): boolean {
  return Math.abs(a.x - b.x) < 1e-6 && Math.abs(a.y - b.y) < 1e-6 && Math.abs(a.zoom - b.zoom) < 1e-9;
}

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(cleanup);

describe("an embedded stage through whatever happens", () => {
  test.each(Array.from({ length: SEEDS }, (_, index) => index + 1))("keeps its rules, seed %i", async (seed) => {
    const steps = sequenceOf(seeded(seed * 104729), LENGTH, STEPS);
    const failure = await played(steps);
    if (failure !== null) {
      expect.fail(report("the life of a stage", seed, failure, await shrink(steps, failure, played, 15)));
    }
  }, patience(300_000));
});
