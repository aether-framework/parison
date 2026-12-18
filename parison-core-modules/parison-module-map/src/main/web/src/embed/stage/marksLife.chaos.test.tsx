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
 * Seeded tests of the marks on an embedded stage while everything else happens too: drags by pointer and keyboard on
 * two marks, interleaved with Escape, the right button, marks that go away or are fixed, a state that changes, saves,
 * a stage that is taken away and shown again, and a map that is deleted.
 *
 * @remarks
 * The rules, checked with every event the embedder hears and after every step:
 *
 * - `once`: every move that started ends with exactly one `drop` or `cancel`; nothing ends that did not start, and no
 *   mark is selected in the middle of its own move.
 * - `closed`: a move whose mark went away, can no longer move, or whose stage or map is gone has ended.
 * - `quiet`: a stage that is gone tells nothing once it ended its moves, and a mark that is gone moves no more.
 * - `pans`: the right button on a mark pans the map and tells nothing.
 * - `unwritten`: dragging and showing marks writes nothing to the map; only the test's saves do.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterAll, afterEach, beforeAll, describe, expect, test } from "vitest";

import type { MapStageHandle, MapStageProps, StageMark, StageMarkEvent } from "../../api.ts";
import { report, seeded, sequenceOf, shrink } from "../../chaos.test-support.ts";
import type { Failure } from "../../chaos.test-support.ts";
import definition from "../../index.ts";
import { StageEnvironmentContext } from "../../view/context.ts";
import { chunk, fakeStage, MAP_CONTENT, SHEET } from "../../view/fixture.test-support.ts";

const SEEDS = process.env["PARISON_SEEDS"] === "all" ? 200 : 20;

/** How many steps a run has. */
const LENGTH = 16;

/** The map of the tests, 640 by 640 world pixels in cells of 16, on a stage of 320 by 240 that shows its top left. */
const MAP_ID = "019a0000-0000-7000-8000-0000000000c1";

/** The part that holds the ground. */
const GROUND = "tiles/ground/0,0";

/** The embedding module. */
const sceneModule = defineModule({ id: "acme.scene", views: [], contributions: [] });

/** The two marks at their first places. */
const FIRST: readonly StageMark[] = [
  { id: "mira", at: { x: 88, y: 96 }, label: "Mira walks here", movable: true },
  { id: "jon", at: { x: 200, y: 160 }, label: "Jon waits here", kind: "via", movable: true },
];

/** What can happen. */
type Step = "press" | "move" | "letGo" | "arrow" | "enter" | "escape" | "pan" | "remove" | "fix" | "state" | "save" | "hide" | "show" | "delete";

/** The steps with their weights. */
const STEPS: readonly (readonly [Step, number])[] = [
  ["press", 4], ["move", 3], ["letGo", 3], ["arrow", 3], ["enter", 2], ["escape", 2], ["pan", 1.5],
  ["remove", 1], ["fix", 1], ["state", 1.5], ["save", 1], ["hide", 0.7], ["show", 1.5], ["delete", 0.2],
];

/** What the runs heard all together, so that a run that never drags cannot pass for one that keeps the rules. */
const seen: Record<StageMarkEvent["type"], number> = { select: 0, move: 0, drop: 0, cancel: 0 };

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
 * @param seed - picks the mark each step is about
 * @returns the first broken rule, or `null`
 */
async function played(steps: readonly Step[], seed: number): Promise<Failure | null> {
  const random = seeded(seed * 31337);
  /** The marks as the embedder has them. */
  let marks: StageMark[] = [...FIRST];
  /** The moves that started and did not end, by mark. */
  const open = new Set<string>();
  let shown = true;
  let deleted = false;
  let saves = 0;
  let winter = false;
  /** Whether the test holds the left button down. */
  let pressed = false;
  /** Where the pointer is. */
  let pointer: readonly [number, number] = [0, 0];
  let heard = 0;
  let broken: Broken | null = null;
  const fail = (rule: string, message: string): void => {
    broken ??= new Broken(rule, message);
  };
  let handle: MapStageHandle | null = null;
  let update: (props: Partial<MapStageProps>) => void = () => undefined;
  let setShown: (shown: boolean) => void = () => undefined;

  const onMark = (event: StageMarkEvent): void => {
    heard++;
    seen[event.type]++;
    const mark = marks.find(({ id }) => id === event.id);
    if (!shown) fail("quiet", `${event.type} ${event.id} from a stage that is gone`);
    if (event.type === "move") {
      if (mark?.movable !== true) fail("quiet", `${event.id} moved while it ${mark === undefined ? "is gone" : "cannot move"}`);
      open.add(event.id);
    } else if (event.type === "drop" || event.type === "cancel") {
      if (!open.delete(event.id)) fail("once", `${event.type} ${event.id} without a move that started`);
      if (event.type === "drop" && mark !== undefined && random() < 0.6) {
        // The embedder takes most drops: the mark stands where it was set down.
        marks = marks.map((each) => (each.id === event.id ? { ...each, at: event.to.at } : each));
        update({ marks });
      }
    } else if (open.has(event.id)) {
      fail("once", `${event.id} selected in the middle of its move`);
    }
  };
  const env = fakeStage();

  /**
   * The embedder's view.
   *
   * @returns the view
   */
  function SceneView(): ReactElement | null {
    const [extra, setExtra] = useState<Partial<MapStageProps>>({ marks });
    const [visible, setVisible] = useState(true);
    update = (next) => setExtra((current) => ({ ...current, ...next }));
    setShown = setVisible;
    return visible ? (
      <StageEnvironmentContext value={env}>
        <ProvidedOutlet
          slot="core.map/stage@1"
          props={{ map: MAP_ID, label: "Stage", camera: { center: { x: 160, y: 120 }, zoom: 1 }, onMark, onStage: (stage) => (handle = stage ?? handle), ...extra }}
          fallback={<p>The stage failed</p>}
        />
      </StageEnvironmentContext>
    ) : null;
  }

  const host = createFakeHost({ modules: [definition], assets: [{ id: SHEET, name: "meadow.png", width: 64, height: 64 }] });
  const view = await renderView(SceneView, {
    documentType: documentType<unknown>("acme.scene", "scene"),
    content: {},
    module: sceneModule,
    host,
    projectWork: [{ id: MAP_ID, module: "core.map", type: "map", name: "Village", parted: true, content: MAP_CONTENT }],
  });
  const { server } = view.host;
  const firstVersion = server.get(MAP_ID)?.summary.version ?? 0;
  await view.host.clock.advance(0);
  await waitFor(() => expect(handle?.toScreen({ x: 10, y: 20 })).not.toBeNull(), { timeout: patience(5000) });

  /**
   * Picks one of the marks the embedder has, and finds its button.
   *
   * @returns the mark and its button, or `null` when there is none to be seen
   */
  const someMark = (): { readonly mark: StageMark; readonly button: HTMLElement } | null => {
    const mark = marks[Math.floor(random() * marks.length)];
    if (mark === undefined) return null;
    const button = view.queryByRole("button", { name: mark.label });
    return button === null ? null : { mark, button };
  };

  /**
   * Returns where a mark's button stands on the screen.
   *
   * @param button - the button
   * @returns the point
   */
  const placeOf = (button: HTMLElement): readonly [number, number] => {
    const [x, y] = button.style.translate.split(" ").map((part) => Number.parseFloat(part));
    return [Number.isFinite(x) ? (x ?? 0) : 0, Number.isFinite(y) ? (y ?? 0) : 0];
  };

  /** Checks the rules that hold after a step. */
  const check = async (): Promise<void> => {
    if (broken !== null) throw broken;
    if (firstVersion + saves !== (server.get(MAP_ID)?.summary.version ?? firstVersion + saves)) {
      throw new Broken("unwritten", `the map has version ${String(server.get(MAP_ID)?.summary.version)} after ${String(saves)} saves`);
    }
    const ended = (id: string): string | null => {
      const mark = marks.find((each) => each.id === id);
      if (!shown) return "its stage is gone";
      if (deleted) return "its map is gone";
      if (mark === undefined) return "it is gone";
      return mark.movable === true ? null : "it cannot move";
    };
    try {
      await waitFor(() => {
        const left = [...open].filter((id) => ended(id) !== null);
        if (left.length > 0) throw new Error(left.map((id) => `the move of ${id} is open while ${String(ended(id))}`).join("; "));
      }, { timeout: patience(1500) });
    } catch (error) {
      throw new Broken("closed", (error as Error).message);
    }
    if (broken !== null) throw broken;
  };

  /**
   * Takes a step.
   *
   * @param step - the step
   */
  const take = async (step: Step): Promise<void> => {
    switch (step) {
      case "press": {
        const found = pressed ? null : someMark();
        if (found === null) return;
        const [x, y] = placeOf(found.button);
        const to: readonly [number, number] = [x + (x > 260 ? -16 : 16), y];
        fireEvent.pointerDown(found.button, { pointerId: 1, pointerType: "mouse", isPrimary: true, button: 0, buttons: 1, clientX: x, clientY: y });
        fireEvent.pointerMove(found.button, { pointerId: 1, pointerType: "mouse", isPrimary: true, buttons: 1, clientX: to[0], clientY: to[1] });
        pressed = true;
        pointer = to;
        return;
      }
      case "move":
        if (!pressed) return;
        pointer = [pointer[0] + (pointer[0] > 260 ? -16 : 16), pointer[1] + (pointer[1] > 200 ? -16 : 16)];
        fireEvent.pointerMove(document.body, { pointerId: 1, pointerType: "mouse", isPrimary: true, buttons: 1, clientX: pointer[0], clientY: pointer[1] });
        return;
      case "letGo":
        if (!pressed) return;
        fireEvent.pointerUp(document.body, { pointerId: 1, pointerType: "mouse", isPrimary: true, button: 0, buttons: 0, clientX: pointer[0], clientY: pointer[1] });
        pressed = false;
        return;
      case "arrow": {
        const found = someMark();
        if (found === null) return;
        act(() => found.button.focus());
        fireEvent.keyDown(found.button, { key: random() < 0.5 ? "ArrowRight" : "ArrowDown" });
        return;
      }
      case "enter": {
        const focused = document.activeElement;
        if (focused instanceof HTMLElement && focused.tagName === "BUTTON") fireEvent.keyDown(focused, { key: "Enter" });
        return;
      }
      case "escape":
        fireEvent.keyDown(document.activeElement ?? document.body, { key: "Escape" });
        return;
      case "pan": {
        const found = pressed ? null : someMark();
        if (found === null) return;
        const before = heard;
        const [x, y] = placeOf(found.button);
        fireEvent.pointerDown(found.button, { pointerId: 2, pointerType: "mouse", isPrimary: true, button: 2, buttons: 2, clientX: x, clientY: y });
        fireEvent.pointerMove(found.button, { pointerId: 2, pointerType: "mouse", isPrimary: true, buttons: 2, clientX: x - 24, clientY: y - 12 });
        fireEvent.pointerUp(found.button, { pointerId: 2, pointerType: "mouse", isPrimary: true, button: 2, buttons: 0, clientX: x - 24, clientY: y - 12 });
        if (heard !== before) throw new Broken("pans", `the right button on ${found.mark.id} told ${String(heard - before)} events`);
        return;
      }
      case "remove":
        marks = marks.some(({ id }) => id === "mira") ? marks.filter(({ id }) => id !== "mira") : [...marks, FIRST[0] as StageMark];
        update({ marks });
        return;
      case "fix":
        marks = marks.map((mark) => (mark.id === "jon" ? { ...mark, movable: mark.movable !== true } : mark));
        update({ marks });
        return;
      case "state":
        winter = !winter;
        update({ state: { variant: { season: winter ? "winter" : "summer" } } });
        return;
      case "save":
        if (deleted) return;
        saves++;
        act(() => server.editPart(MAP_ID, GROUND, () => chunk({ 0: 3 + (saves % 10) })));
        return;
      case "hide":
        // Taking the stage away ends the moves under way; after that it tells nothing.
        act(() => setShown(false));
        shown = false;
        pressed = false;
        return;
      case "show":
        if (shown) return;
        shown = true;
        act(() => setShown(true));
        await act(() => new Promise((resolve) => setTimeout(resolve, 0)));
        return;
      default:
        if (deleted) return;
        deleted = true;
        act(() => server.remove(MAP_ID));
        return;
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
    // Whatever was still under way ends with the stage.
    await take("letGo");
    await take("hide");
    await check();
    const after = heard;
    await act(() => new Promise((resolve) => setTimeout(resolve, 20)));
    if (heard !== after) throw new Broken("quiet", "a stage that is gone told something later");
    return null;
  } catch (error) {
    if (error instanceof Broken) return { rule: error.rule, step: at, message: error.message };
    throw error;
  } finally {
    cleanup();
  }
}

// The stage's code is loaded when a stage is first shown, which takes long on a busy machine.
beforeAll(() => import("../MapStageEmbed.tsx"), patience(60_000));

afterEach(cleanup);

afterAll(() => {
  // Every kind of event happened in some run: the steps reach what the rules are about.
  expect(Object.values(seen).every((count) => count > 0), JSON.stringify(seen)).toBe(true);
});

describe("the marks of an embedded stage through whatever happens", () => {
  test.each(Array.from({ length: SEEDS }, (_, index) => index + 1))("keep their rules, seed %i", async (seed) => {
    const steps = sequenceOf(seeded(seed * 7907), LENGTH, STEPS);
    const play = (some: readonly Step[]): Promise<Failure | null> => played(some, seed);
    const failure = await play(steps);
    if (failure !== null) {
      expect.fail(report("the marks of a stage", seed, failure, await shrink(steps, failure, play, 15)));
    }
  }, patience(300_000));
});
