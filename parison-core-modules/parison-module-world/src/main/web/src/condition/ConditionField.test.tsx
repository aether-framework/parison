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
 * Walks through the condition field as an author uses it inside another module's editor: build "a weekday, after
 * 18:00 and a flag set", read why it would hold, cancel a picker with Esc, and lose nothing that was typed.
 *
 * @packageDocumentation
 */

import { defineModule, documentType, ProvidedOutlet } from "@parison/module-sdk";
import { createFakeHost, patience, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import { useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { ConditionJson, WorldSettingsJson } from "../api.ts";
import definition from "../index.ts";
import { PLAIN_CALENDAR } from "../model/time.ts";

/** The id of the project's world document. */
const WORLD_ID = "world-1";

/** The world the walkthrough plays in: a plain week and one flag. */
const SETTINGS: WorldSettingsJson = {
  calendar: PLAIN_CALENDAR,
  flags: [{ id: "f1", key: "met_mayor", description: "Met the mayor", start: false }],
  variables: [],
  bindings: [],
};

/** The embedding module's document type. */
const NPC = documentType<unknown>("acme.npc", "npc");

/** A document type of the World module itself, for a view of its own that embeds the field. */
const OWN = documentType<unknown>("core.world", "probe");

/**
 * Creates the embedding view, which keeps the condition the field hands it and shows it.
 *
 * @param initial - the stored condition
 * @param question - the question the embedder asks in place of the field's own, if any
 * @returns the view
 */
function embedder(initial: unknown, question?: string): () => ReactElement {
  return function NpcView(): ReactElement {
    const [value, setValue] = useState<unknown>(initial);
    return (
      <>
        <ProvidedOutlet slot="core.world/condition-field@1" props={{ value, onChange: setValue, ...(question === undefined ? {} : { question }) }} absent={<p>No world module</p>} />
        <output aria-label="stored">{JSON.stringify(value) ?? "none"}</output>
      </>
    );
  };
}

/** The embedding module. */
const npcModule = defineModule({ id: "acme.npc", views: [] });

/**
 * Renders the field inside an embedding view, with the evaluate action answering what the test tells it.
 *
 * @param initial - the stored condition
 * @param inWorld - whether the view is one of the World module's own, else one of another module
 * @param question - the question the embedder asks in place of the field's own, if any
 * @param language - the person's language
 * @returns the rendered view and the inputs the action received
 */
async function renderField(initial: unknown = undefined, inWorld = false, question?: string, language = "en"): Promise<{ view: Awaited<ReturnType<typeof renderView>>; asked: unknown[] }> {
  const host = createFakeHost({ modules: [definition, npcModule], confirm: true, language });
  const asked: unknown[] = [];
  host.setAction("core.world.evaluate", (input) => {
    asked.push(input);
    return {
      explanation: {
        truth: "FALSE",
        reason: { text: "Not all parts hold", translations: { de: "Nicht alle Teile gelten" } },
        parts: [
          { truth: "TRUE", reason: { text: "It is Monday", translations: {} }, term: "core.world/weekday", parts: [] },
          { truth: "FALSE", reason: { text: "It is 09:00, before 18:00", translations: {} }, term: "core.world/time", parts: [] },
          { truth: "UNKNOWN", reason: { text: "The flag is not known here", translations: {} }, term: "core.world/flag", parts: [] },
        ],
      },
    };
  });
  const view = await renderView(embedder(initial, question), {
    documentType: inWorld ? OWN : NPC,
    content: {},
    module: inWorld ? definition : npcModule,
    host,
    projectWork: [{ id: WORLD_ID, module: "core.world", type: "world", name: "World", content: SETTINGS }],
  });
  await view.findByRole("group", { name: question ?? "When does this hold?" });
  return { view, asked };
}

/**
 * Reads the stored condition.
 *
 * @param view - the rendered view
 * @returns the stored condition
 */
function stored(view: Awaited<ReturnType<typeof renderView>>): unknown {
  const text = view.getByLabelText("stored").textContent ?? "none";
  return text === "none" ? undefined : JSON.parse(text);
}

/**
 * Adds a test by the picker.
 *
 * @param view - the rendered view
 * @param name - the question's words in the picker
 */
async function addTest(view: Awaited<ReturnType<typeof renderView>>, name: string): Promise<void> {
  await view.user.click(view.getByRole("button", { name: "Add a test" }));
  await view.user.click(await view.findByRole("menuitem", { name }));
}

describe("the condition field", () => {
  afterEach(cleanup);

  test("offers the weekdays nobody renamed in the person's language", async () => {
    const { view } = await renderField({ term: "core.world/weekday", subject: "here", params: { weekdays: [] } }, true, "Wann?", "de");
    await view.user.click(await view.findByRole("button", { name: "Montag" }));
    expect(stored(view)).toEqual({ all: [{ term: "core.world/weekday", subject: "here", params: { weekdays: ["monday"] } }] });
  });

  test("builds weekday, after 18:00 and a flag set, explains why, and Esc on the picker keeps everything", async () => {
    const { view, asked } = await renderField(undefined, true);
    expect(view.getByText("Always")).toBeTruthy();

    await addTest(view, "Day of the week");
    await view.user.click(await view.findByRole("button", { name: "Monday" }));
    await addTest(view, "Time of day");
    const from = view.getByLabelText("From") as HTMLInputElement;
    await view.user.clear(from);
    await view.user.type(from, "18:00");
    await addTest(view, "A flag is on");

    const expected: ConditionJson = {
      all: [
        { term: "core.world/weekday", subject: "here", params: { weekdays: ["monday"] } },
        { term: "core.world/time", subject: "here", params: { from: 1080, to: 1440 } },
        { term: "core.world/flag", subject: "here", params: { flag: { world: { document: WORLD_ID }, flag: "f1" } } },
      ],
    };
    expect(stored(view)).toEqual(expected);

    const why = view.getByRole("region", { name: "Would it hold right now?" });
    await within(why).findByText("It is 09:00, before 18:00");
    expect(within(why).getAllByText("Does not hold")).toHaveLength(2);
    expect(within(why).getByText("Holds")).toBeTruthy();
    expect(within(why).getByText("Cannot tell")).toBeTruthy();
    await waitFor(() => expect(asked.at(-1)).toMatchObject({ condition: expected, flags: { f1: false } }));

    await view.user.click(view.getByRole("button", { name: "Add a test" }));
    await view.findByRole("menuitem", { name: "Day of the week" });
    await view.user.keyboard("{Escape}");
    await waitFor(() => expect(view.queryByRole("menu")).toBeNull());
    expect(stored(view)).toEqual(expected);
    expect((view.getByLabelText("From") as HTMLInputElement).value).toBe("18:00");
  });

  test("asks the embedder's own question, so one condition carries one heading", async () => {
    const { view } = await renderField(undefined, false, "When does this plan set apply?");
    expect(view.getAllByText("When does this plan set apply?")).toHaveLength(1);
    expect(view.queryByText("When does this hold?")).toBeNull();
  });

  test("in another module's view the field edits and explains as the World module", async () => {
    const { view } = await renderField();
    await addTest(view, "Day of the week");
    await view.user.click(await view.findByRole("button", { name: "Monday" }));
    expect(stored(view)).toEqual({ all: [{ term: "core.world/weekday", subject: "here", params: { weekdays: ["monday"] } }] });
    const why = view.getByRole("region", { name: "Would it hold right now?" });
    await within(why).findByText("It is 09:00, before 18:00");
    expect(within(why).queryByText(/^Could not check/)).toBeNull();
  });

  test("a time that is not one yet stays in its box while other rows change", async () => {
    const { view } = await renderField();
    await addTest(view, "Day of the week");
    await addTest(view, "Time of day");
    const from = view.getByLabelText("From") as HTMLInputElement;
    await view.user.clear(from);
    await view.user.type(from, "25:99");
    expect(view.getByText("Type a time like 06:00.")).toBeTruthy();
    const before = stored(view) as { all: ConditionJson[] };
    expect(before.all[1]).toMatchObject({ params: { from: 1080 } });

    const rows = view.getAllByRole("button", { name: "Remove this test" });
    await view.user.click(rows[0] as HTMLElement);
    expect((view.getByLabelText("From") as HTMLInputElement).value).toBe("25:99");
    await view.user.tab();
    expect((view.getByLabelText("From") as HTMLInputElement).value).toBe("25:99");
    expect((stored(view) as { all: ConditionJson[] }).all).toHaveLength(1);
  });

  test("a time typed and not finished counts as unsaved, stays in its box when the page goes away, and a finished one is stored", async () => {
    const { view } = await renderField();
    await addTest(view, "Time of day");
    const from = view.getByLabelText("From") as HTMLInputElement;
    await view.user.clear(from);
    await view.user.type(from, "2");
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(from.value).toBe("2");
    expect((stored(view) as { all: ConditionJson[] }).all[0]).toMatchObject({ params: { from: 1080 } });
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.type(from, "1:30");
    expect((stored(view) as { all: ConditionJson[] }).all[0]).toMatchObject({ params: { from: 1290 } });
    expect(view.document.handle.saveState.status).not.toBe("pending");
  });

  test("a condition this editor cannot read is kept until the author confirms starting over", async () => {
    const strange = { every: ["something"] };
    const { view } = await renderField(strange);
    expect(view.getByText(/stored in a form this editor does not know/)).toBeTruthy();
    expect(stored(view)).toEqual(strange);
    await view.user.click(view.getByRole("button", { name: "Start over" }));
    await waitFor(() => expect(stored(view)).toEqual({ all: [] }));
  });

  const SEEDS = seedRange(1, 200, 6);

  // One test per seed, so each seed has its own time bound and a slow machine cannot fail the whole range.
  for (const seed of SEEDS) {
    test(`seed ${String(seed)} of ${seedsTitle(SEEDS, 200)}: random edits never make a typed test vanish`, async () => {
      let state = seed >>> 0;
      const next = (): number => {
        state = (state + 0x6d2b79f5) >>> 0;
        let t = state;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
      };
      const { view } = await renderField();
      const drafts: string[] = [];
      let count = 0;
      for (let step = 0; step < 14; step++) {
        const action = Math.floor(next() * 4);
        const context = `seed ${seed}, step ${step}, action ${action}`;
        if (action === 0 || count === 0) {
          await addTest(view, "Time of day");
          drafts.push("18:00");
          count++;
        } else if (action === 1) {
          const index = Math.floor(next() * count);
          const box = view.getAllByLabelText("From")[index] as HTMLInputElement;
          const text = next() < 0.5 ? "7:3" : `${String(10 + Math.floor(next() * 10))}:15`;
          await view.user.clear(box);
          await view.user.type(box, text);
          drafts[index] = text;
        } else if (action === 2) {
          const index = Math.floor(next() * count);
          await view.user.click(view.getAllByRole("button", { name: "Remove this test" })[index] as HTMLElement);
          drafts.splice(index, 1);
          count--;
        } else {
          const index = Math.floor(next() * count);
          const down = view.queryAllByRole("button", { name: "Move down" })[index];
          if (index < count - 1 && down !== undefined) {
            await view.user.click(down);
            const [moved] = drafts.splice(index, 1);
            drafts.splice(index + 1, 0, moved as string);
          }
        }
        const boxes = view.queryAllByLabelText("From") as HTMLInputElement[];
        expect(boxes.map((box) => box.value), context).toEqual(drafts);
        expect(((stored(view) as { all?: unknown[] } | undefined)?.all ?? []).length, context).toBe(count);
      }
      cleanup();
    }, patience(30_000));
  }
});
