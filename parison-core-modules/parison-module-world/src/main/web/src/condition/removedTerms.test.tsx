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
 * Tests that a test of a condition someone else deletes stays with what the person types in it, inside another
 * module's editor that only hands the condition over, and goes back to its place when they keep it.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet, useDocument } from "@parison/module-sdk";
import { createFakeHost, patience, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { ConditionJson, TermConditionJson, WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { PLAIN_CALENDAR } from "../model/time.ts";

/** The embedding module's document. */
interface Scene {
  /** When the scene plays. */
  readonly when?: ConditionJson;
}

/** Who deletes. */
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

const SCENE = documentType<Scene>("acme.scenes", "scene", { parse: (content) => content as Scene });

/** The embedding module. */
const scenes = defineModule({ id: "acme.scenes", views: [] });

const SETTINGS: WorldSettingsJson = { calendar: PLAIN_CALENDAR, flags: [], variables: [], bindings: [] };

/**
 * Makes a test of the time of day, until midnight.
 *
 * @param from - the minute it starts
 * @returns the test
 */
const time = (from: number): TermConditionJson => ({ term: "core.world/time", subject: "here", params: { from, to: 1440 } });

const MONDAY: TermConditionJson = { term: "core.world/weekday", subject: "here", params: { weekdays: ["monday"] } };
const TUESDAY: TermConditionJson = { term: "core.world/weekday", subject: "here", params: { weekdays: ["tuesday"] } };

/**
 * Makes a random number generator that gives the same numbers for the same seed.
 *
 * @param seed - the seed
 * @returns a function that gives a whole number from 0 below its argument
 */
function numbers(seed: number): (below: number) => number {
  let state = seed >>> 0;
  return (below) => {
    state = (state + 0x6d2b79f5) >>> 0;
    let t = state;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return Math.floor((((t ^ (t >>> 14)) >>> 0) / 4294967296) * below);
  };
}

/**
 * An editor of another module, with the condition on a page the person can leave.
 *
 * @returns the editor
 */
function SceneView(): ReactElement {
  const scene = useDocument(SCENE);
  const [open, setOpen] = useState(true);
  return (
    <>
      <button type="button" onClick={() => setOpen(!open)}>Other page</button>
      {open ? (
        <ProvidedOutlet
          slot="core.world/condition-field@1"
          props={{ value: scene.content?.when, onChange: (when: unknown) => scene.change((old) => ({ ...old, when: when as ConditionJson })), place: "when" }}
          absent={<p>No world module</p>}
        />
      ) : null}
    </>
  );
}

/** The rendered view. */
type View = Awaited<ReturnType<typeof renderView<Scene>>>;

/**
 * Renders the editor with a condition.
 *
 * @param when - the condition
 * @param language - the person's language
 * @returns the view
 */
async function open(when: ConditionJson, language = "en"): Promise<View> {
  const host = createFakeHost({ modules: [definition, scenes], confirm: true, language });
  const view = await renderView(SceneView, {
    documentType: SCENE,
    content: { when },
    module: scenes,
    host,
    projectWork: [{ id: "world-1", module: "core.world", type: "world", name: "World", content: SETTINGS }],
  });
  await view.findAllByRole("textbox");
  return view as View;
}

/**
 * Lets Jona change the stored condition, and the change arrive.
 *
 * @param view - the view
 * @param change - what Jona does
 */
async function jona(view: View, change: (when: ConditionJson | undefined) => ConditionJson | undefined): Promise<void> {
  await act(async () => void (await view.document.handle.flush()));
  view.host.server.edit(view.documentId, (content) => ({ ...(content as Scene), when: change((content as Scene).when) }), JONA);
  await view.document.refresh();
}

/**
 * Returns what the server has once everything is saved.
 *
 * @param view - the view
 * @returns the condition
 */
async function saved(view: View): Promise<unknown> {
  await act(async () => void (await view.document.handle.flush()));
  return (view.host.server.get(view.documentId)?.content as Scene).when;
}

/**
 * Types a text that is no time yet into a box.
 *
 * @param view - the view
 * @param shows - what the box shows before
 * @param text - the text
 * @returns the box
 */
async function type(view: View, shows: string, text: string): Promise<HTMLInputElement> {
  const box = view.getByDisplayValue(shows) as HTMLInputElement;
  await view.user.clear(box);
  await view.user.type(box, text);
  return box;
}

const QUESTION = "Jona deleted this while you were working on it.";

describe("typing in a test someone else deletes", () => {
  afterEach(cleanup);

  test("the text stays, typing goes on, and keeping it stores the test with all of it at its place", async () => {
    const view = await open({ all: [MONDAY, time(1080), TUESDAY] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [MONDAY, TUESDAY] }));
    expect(box.isConnected).toBe(true);
    expect(view.getByText(QUESTION)).toBeTruthy();
    await view.user.type(box, "9:30");
    expect(await saved(view)).toEqual({ all: [MONDAY, TUESDAY] });
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(await saved(view)).toEqual({ all: [MONDAY, time(1170), TUESDAY] });
    expect(view.queryByText(QUESTION)).toBeNull();
    expect(view.getAllByRole("listitem")).toHaveLength(3);
  });

  test("leaving it deleted stores nothing, and the keyboard has a place to go on", async () => {
    const view = await open({ all: [MONDAY, time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [MONDAY] }));
    await view.user.click(view.getByRole("button", { name: "Leave it deleted" }));
    expect(box.isConnected).toBe(false);
    expect(document.activeElement).toBe(view.getByRole("button", { name: "Add a test" }));
    expect(await saved(view)).toEqual({ all: [MONDAY] });
    expect(view.document.handle.saveState.status).toBe("saved");
  });

  test("the whole condition removed: the test stays with the question", async () => {
    const view = await open({ all: [time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => undefined);
    expect(box.isConnected).toBe(true);
    await view.user.type(box, "9:30");
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(await saved(view)).toEqual({ all: [time(1170)] });
  });

  test("a test nobody types in goes without a question, and a change of another test moves no text", async () => {
    const view = await open({ all: [MONDAY, time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [TUESDAY, time(1080)] }));
    expect(box.isConnected).toBe(true);
    expect(box.value).toBe("1");
    await jona(view, () => ({ all: [time(1080)] }));
    expect(view.queryByText(QUESTION)).toBeNull();
    expect(box.isConnected).toBe(true);
    expect(box.value).toBe("1");
    expect(view.getAllByRole("listitem")).toHaveLength(1);
  });

  test("tests put in another order keep what is typed in each", async () => {
    const view = await open({ all: [time(600), time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [time(1080), MONDAY, time(600)] }));
    expect(box.isConnected).toBe(true);
    expect(box.value).toBe("1");
    expect((view.getAllByLabelText("From") as HTMLInputElement[]).map((each) => each.value)).toEqual(["1", "10:00"]);
  });

  test("a test in alternatives is kept there, and alternatives deleted as a whole come back as a whole", async () => {
    const inner = await open({ all: [MONDAY, { any: [time(1080), TUESDAY] }] });
    const first = await type(inner, "18:00", "1");
    await jona(inner, () => ({ all: [MONDAY, { any: [TUESDAY] }] }));
    await inner.user.type(first, "9:30");
    await inner.user.click(inner.getByRole("button", { name: "Keep it with my text" }));
    expect(await saved(inner)).toEqual({ all: [MONDAY, { any: [time(1170), TUESDAY] }] });
    cleanup();

    const outer = await open({ all: [MONDAY, { any: [time(1080), TUESDAY] }] });
    const second = await type(outer, "18:00", "1");
    await jona(outer, () => ({ all: [MONDAY] }));
    expect(second.isConnected).toBe(true);
    expect(outer.getAllByText(QUESTION)).toHaveLength(1);
    await outer.user.type(second, "9:30");
    await outer.user.click(outer.getByRole("button", { name: "Keep it with my text" }));
    expect(await saved(outer)).toEqual({ all: [MONDAY, { any: [time(1170), TUESDAY] }] });
  });

  test("a test that comes back by an undo is one test again, with what was typed", async () => {
    const view = await open({ all: [MONDAY, time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [MONDAY] }));
    await view.user.type(box, "9:30");
    await jona(view, () => ({ all: [MONDAY, time(1080)] }));
    expect(view.queryByText(QUESTION)).toBeNull();
    expect(view.getAllByRole("listitem")).toHaveLength(2);
    expect(await saved(view)).toEqual({ all: [MONDAY, time(1170)] });
  });

  test("the test still waits when the person comes back to the page", async () => {
    const view = await open({ all: [MONDAY, time(1080)] });
    const box = await type(view, "18:00", "1");
    await jona(view, () => ({ all: [MONDAY] }));
    await view.user.type(box, "9:30");
    await view.user.click(view.getByRole("button", { name: "Other page" }));
    expect(view.queryByText(QUESTION)).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Other page" }));
    expect(view.getByText(QUESTION)).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Keep it with my text" }));
    expect(await saved(view)).toEqual({ all: [MONDAY, time(1170)] });
  });

  test("the question is asked in the language of the person", async () => {
    const view = await open({ all: [MONDAY, time(1080)] }, "de");
    await type(view, "18:00", "1");
    await jona(view, () => ({ all: [MONDAY] }));
    expect(view.getByText("Jona hat das gelöscht, während du daran gearbeitet hast.")).toBeTruthy();
  });

  const SEEDS = seedRange(1, 60, 6);

  for (const seed of SEEDS) {
    test(`seed ${String(seed)} of ${seedsTitle(SEEDS, 60)}: whatever someone else does to the tests, the typed text stays and is stored once`, async () => {
      const pick = numbers(seed);
      const fresh = (): ConditionJson => structuredClone([time(60 * pick(17)), MONDAY, TUESDAY, { not: time(60 * pick(17)) }][pick(4)] as ConditionJson);
      const view = await open({ all: [fresh(), time(1080), fresh()] });
      const box = await type(view, "18:00", "1");
      const isMine = (part: ConditionJson): boolean => JSON.stringify(part) === JSON.stringify(time(1080));
      let parts: readonly ConditionJson[] = [];
      for (let step = 0; step < 8; step++) {
        await jona(view, (when) => {
          const old = (when as { readonly all: readonly ConditionJson[] }).all;
          const at = pick(old.length);
          const action = pick(5);
          if (action === 0) parts = old.filter((_, index) => index !== at);
          else if (action === 1) parts = [...old.slice(0, at), fresh(), ...old.slice(at)];
          else if (action === 2) parts = old.toReversed();
          else if (action === 3) parts = old.filter((part) => !isMine(part));
          else parts = old.some(isMine) ? old : [...old.slice(0, at), time(1080), ...old.slice(at)];
          return { all: parts };
        });
        const context = `step ${String(step)}: ${JSON.stringify(parts)}`;
        expect(box.isConnected, context).toBe(true);
        expect(box.value, context).toBe("1");
        expect(view.getAllByRole("listitem").length, context).toBe(parts.length + (parts.some(isMine) ? 0 : 1));
      }
      await view.user.type(box, "9:30");
      const keep = view.queryByRole("button", { name: "Keep it with my text" });
      expect(keep === null).toBe(parts.some(isMine));
      if (keep !== null) await view.user.click(keep);
      const stored = ((await saved(view)) as { readonly all: readonly ConditionJson[] }).all;
      const typed = JSON.stringify(time(1170));
      expect(stored.filter((part) => JSON.stringify(part) === typed)).toHaveLength(1);
      expect(stored.filter((part) => JSON.stringify(part) !== typed)).toEqual(parts.filter((part) => !isMine(part)));
    }, patience(30_000));
  }
});
