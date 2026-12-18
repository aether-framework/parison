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
 * Walks through the schedule editor as a person uses it: a plan set with a condition, stops that arrive by a time with
 * the leave time worked out, plans reordered, another plan reused, a loop refused, and a half-made stop dropped with
 * Escape while the stored ones stay as they are.
 *
 * @packageDocumentation
 */

import { defineModule, defineProvidedComponent, documentType, provideComponent } from "@parison/module-sdk";
import type { ProvidedProps } from "@parison/module-sdk";
import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import { act, cleanup, waitFor, within } from "@testing-library/react";
import { useEffect, useState } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";

import { ALWAYS, findPlan, stopsOf } from "./model/schedule.ts";
import type { PlanJson, ScheduleJson, StopJson } from "./model/schedule.ts";
import type { ExplainOutput, SimulatedDayJson, SimulateOutput } from "./model/wire.ts";
import { ScheduleEditor } from "./ScheduleEditor.tsx";

/** The edited character. */
const MIRA = "019a0000-0000-7000-8000-000000000001";

/** Another character, whose plan "Work" may be reused. */
const TOM = "019a0000-0000-7000-8000-000000000002";

/** The cast. */
const CAST = "019a0000-0000-7000-8000-000000000003";

/** The place the stand-in location field picks. */
const MARKET = { map: { document: "019a0000-0000-7000-8000-0000000000a1" }, object: "019a0000-0000-7000-8000-0000000000b1" };

/** The condition the stand-in condition field stores. */
const RAIN = { term: "core.world.weather", subject: "here", params: { is: "rain" } };

/** Tom's schedule. */
const TOM_SCHEDULE: ScheduleJson = {
  planSets: [
    {
      id: "tom-set",
      name: "Always",
      when: ALWAYS,
      onNoPlan: "STAY_HOME",
      plans: [{ id: "work", name: "Work", when: ALWAYS, body: { stops: [{ id: "t1", at: MARKET, time: { leaveAt: 480 } }] } }],
    },
  ],
};

/**
 * A stand-in for the world module's condition field: one button that sets the rain condition.
 *
 * @param props - the field's properties
 * @returns the field
 */
function FakeCondition(props: ProvidedProps<"core.world/condition-field@1">): ReactElement {
  return (
    <div role="group" aria-label={props.question}>
      <button type="button" onClick={() => props.onChange(RAIN)}>
        {props.value !== null && typeof props.value === "object" && "term" in props.value ? "When it rains" : "Always"}
      </button>
    </div>
  );
}

/**
 * A stand-in for the map module's location field: one button that picks the market and names the place.
 *
 * @param props - the field's properties
 * @returns the field
 */
function FakeLocation(props: ProvidedProps<"core.map/location-field@1">): ReactElement {
  return (
    <button type="button" aria-label={props.label} disabled={props.disabled} data-near={(props.nearMaps ?? []).join(",")} onClick={() => props.onChange(MARKET)}>
      {props.value === null ? "Choose a place" : "Market square"}
    </button>
  );
}

const world = defineModule({
  id: "core.world",
  views: [],
  slots: [defineProvidedComponent("core.world/condition-field@1")],
  contributions: [provideComponent("core.world/condition-field@1", async () => FakeCondition)],
});

const map = defineModule({
  id: "core.map",
  views: [],
  slots: [defineProvidedComponent("core.map/location-field@1")],
  contributions: [provideComponent("core.map/location-field@1", async () => FakeLocation)],
});

const PROBE = documentType<unknown>("core.npc", "probe");

type View = Awaited<ReturnType<typeof renderView>>;

/** The schedule as last stored, for the stand-in simulation to read like the server reads stored data. */
let storedNow: ScheduleJson | undefined;

/**
 * Works out a day the way the stand-in server does: the first plan of the first set, walking 25 minutes to every stop
 * that arrives by a time.
 *
 * @returns the simulation's answer
 */
function simulate(): SimulateOutput {
  const set = storedNow?.planSets[0];
  const plan = set?.plans[0];
  const spans = stopsOf(plan).flatMap((stop) =>
    "arriveBy" in stop.time
      ? [{ walking: true, from: stop.time.arriveBy - 25, until: stop.time.arriveBy, stop: stop.id, late: 0, cost: 25, stretches: [] }]
      : [],
  );
  const day: SimulatedDayJson =
    plan === undefined
      ? { character: MIRA, reused: [], noPlan: "NO_PLAN_SET", outcome: "STAY_HOME", spans: [], misses: [] }
      : { character: MIRA, planSet: set?.id ?? null, plan: plan.id, reused: [], spans, misses: [] };
  return { day: 0, from: 0, until: 1440, values: {}, characters: [day] } as unknown as SimulateOutput;
}

/** The stand-in explanation. */
const EXPLAINED: ExplainOutput = {
  lines: [
    { depth: 0, kind: "DAY", text: "Day 1" },
    { depth: 1, kind: "PLAN_SET", truth: "TRUE", text: "Every day applies" },
  ],
};

/** Whether the probe's store turns the next change down, as a person answering "no" to a question does. */
const answer = { decline: false };

/** The map of Mira's home the next probe hands the editor, or `undefined` for a character without a home. */
let miraHomeMap: string | undefined;

/** The map of Mira's home in Sonnenbach. */
const HOME_MAP = "019a0000-0000-7000-8000-0000000000a9";

/** Stores a schedule as another person would; the probe sets the function. */
const outside: { store: (schedule: ScheduleJson) => void } = { store: () => undefined };

/**
 * Builds the probe: the editor as a character editor mounts it, holding the stored schedule and showing it.
 *
 * @param initial - the schedule stored at the start
 * @returns the probe
 */
function probe(initial: ScheduleJson | undefined): () => ReactElement {
  storedNow = initial;
  return function Probe(): ReactElement {
    const [value, setValue] = useState<ScheduleJson | undefined>(initial);
    const [shown, setShown] = useState(true);
    useEffect(() => {
      outside.store = setValue;
    }, []);
    return (
      <>
        <button type="button" onClick={() => setShown((now) => !now)}>
          Section
        </button>
        {shown ? <ScheduleEditor
          value={value}
          onChange={(next) => {
            if (answer.decline) return false;
            storedNow = next;
            setValue(next);
            return true;
          }}
          characterName="Mira"
          documentId={MIRA}
          {...(miraHomeMap === undefined ? {} : { homeMap: miraHomeMap })}
        /> : null}
        <output aria-label="stored">{value === undefined ? "none" : JSON.stringify(value)}</output>
      </>
    );
  };
}

/**
 * Renders the editor with Tom and a cast of one activity.
 *
 * @param initial - the schedule stored at the start
 * @param options - the host's answers: whether the person agrees when asked (by default yes), the simulated day to
 *   answer with instead of working it out, a counter of the times the day is worked out, and Tom's schedule
 * @returns the view
 */
async function render(initial: ScheduleJson | undefined, options: { readonly confirm?: boolean; readonly day?: SimulatedDayJson; readonly runs?: { count: number }; readonly tom?: ScheduleJson } = {}): Promise<View> {
  const host = createFakeHost({ modules: [definition, world, map], confirm: options.confirm ?? true });
  host.setAction("core.npc.simulate", () => {
    if (options.runs !== undefined) options.runs.count += 1;
    return options.day === undefined ? simulate() : { day: 0, from: 0, until: 1440, values: {}, characters: [options.day] };
  });
  host.setAction("core.npc.explain", () => EXPLAINED);
  return renderView(probe(initial), {
    documentType: PROBE,
    content: {},
    module: definition,
    host,
    projectWork: [
      { id: TOM, module: "core.npc", type: "character", name: "Tom", content: { key: "tom", values: { schedule: options.tom ?? TOM_SCHEDULE } } },
      { id: CAST, module: "core.npc", type: "cast", name: "Cast", content: { activities: [{ id: "bake", key: "baking", name: "Baking" }] } },
    ],
  });
}

/**
 * Reads the stored schedule.
 *
 * @param view - the view
 * @returns the stored schedule, or `undefined`
 */
function stored(view: View): ScheduleJson | undefined {
  const text = view.getByLabelText("stored").textContent ?? "none";
  return text === "none" ? undefined : (JSON.parse(text) as ScheduleJson);
}

/**
 * Finds a stored plan by name.
 *
 * @param view - the view
 * @param name - the plan's name
 * @returns the plan
 */
function planNamed(view: View, name: string): PlanJson {
  const plan = stored(view)?.planSets.flatMap((set) => set.plans).find((each) => each.name === name);
  expect(plan, `the plan ${name}`).toBeDefined();
  return plan as PlanJson;
}

/**
 * Chooses an option of a choice.
 *
 * @param view - the view
 * @param choice - the choice's accessible name
 * @param option - the option's accessible name
 * @param scope - where to look for the choice
 */
async function choose(view: View, choice: string, option: string | RegExp, scope: HTMLElement = document.body): Promise<void> {
  await view.user.click(within(scope).getByRole("combobox", { name: choice }));
  await view.user.click(await view.findByRole("option", { name: option }));
}

/**
 * Adds a plan by name to the only plan set.
 *
 * @param view - the view
 * @param name - the plan's name
 */
async function addPlan(view: View, name: string): Promise<void> {
  await view.user.click(view.getByRole("button", { name: "Add a plan" }));
  const field = view.getByRole("textbox", { name: "Name of the new plan" });
  // The name of the field stands on the page for everyone, not only in an attribute.
  expect((field as HTMLInputElement).labels?.[0]?.textContent).toBe("Name of the new plan");
  await view.user.type(field, `${name}{Enter}`);
  await view.findByDisplayValue(name);
}

/**
 * Builds a stop.
 *
 * @param id - the stop's id
 * @param time - the stop's time
 * @returns the stop
 */
function stop(id: string, time: StopJson["time"]): StopJson {
  return { id, at: MARKET, time };
}

/**
 * Builds a schedule of one plan set.
 *
 * @param plans - the set's plans
 * @returns the schedule
 */
function schedule(...plans: PlanJson[]): ScheduleJson {
  return { planSets: [{ id: "set", name: "Every day", when: ALWAYS, onNoPlan: "STAY_HOME", plans }] };
}

afterEach(() => {
  cleanup();
  miraHomeMap = undefined;
});

describe("ScheduleEditor", () => {
  test("a schedule is built the way a person thinks it through, and Escape drops only the half-made stop", async () => {
    const view = await render(undefined);
    expect(view.getByRole("heading", { name: "Mira has no schedule yet" })).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Start a schedule" }));
    expect(stored(view)?.planSets.map((set) => set.name)).toEqual(["Every day"]);

    // The plan set applies only when it rains.
    const setWhen = await view.findByRole("group", { name: "When does this plan set apply?" });
    await view.user.click(within(setWhen).getByRole("button", { name: "Always" }));
    expect(stored(view)?.planSets[0]?.when).toEqual(RAIN);

    // A plan with a stop that must be reached by nine; the leave time comes from the day's walk.
    await addPlan(view, "Market day");
    await view.user.click(view.getByRole("button", { name: "Add a stop" }));
    const form = view.getByRole("form", { name: "New stop" });
    // Focus follows into the new form instead of falling to the page.
    await waitFor(() => expect(document.activeElement).toBe(within(form).getByRole("textbox", { name: "Clock time" })));
    const add = within(form).getByRole("button", { name: "Add stop" });
    expect(add.getAttribute("aria-disabled") === "true" || add.hasAttribute("disabled")).toBe(true);
    await view.user.type(within(form).getByRole("textbox", { name: "Clock time" }), "09:00");
    await view.user.click(await within(form).findByRole("button", { name: "Place" }));
    await choose(view, "Doing", "Baking", form);
    await view.user.click(within(form).getByRole("button", { name: "Add stop" }));
    const market = planNamed(view, "Market day");
    expect(stopsOf(market)).toHaveLength(1);
    // Focus is on the time of the stop just added.
    await waitFor(() => expect((document.activeElement as HTMLInputElement | null)?.value).toBe("09:00"));
    expect(stopsOf(market)[0]).toMatchObject({ at: MARKET, time: { arriveBy: 540 }, activity: { cast: { document: CAST }, activity: "bake" } });
    expect(await view.findByText("Leaves at 08:35")).toBeTruthy();
    expect(await view.findByText(/Mira follows “Market day” from “Every day”\./)).toBeTruthy();

    // A second plan, moved above the first.
    await addPlan(view, "Rainy day");
    expect(stored(view)?.planSets[0]?.plans.map((plan) => plan.name)).toEqual(["Market day", "Rainy day"]);
    await view.user.click(view.getByRole("button", { name: "Move plan “Rainy day” up" }));
    expect(stored(view)?.planSets[0]?.plans.map((plan) => plan.name)).toEqual(["Rainy day", "Market day"]);

    // "Rainy day" reuses Tom's work, then Mira's own market day.
    await choose(view, "What happens in “Rainy day”?", "The same as another plan");
    await choose(view, "Plan that “Rainy day” reuses", "Work · Tom");
    expect(planNamed(view, "Rainy day").body).toEqual({ reuse: { character: { document: TOM }, plan: "work" } });
    await choose(view, "Plan that “Rainy day” reuses", "Market day · Mira");
    expect(planNamed(view, "Rainy day").body).toEqual({ reuse: { character: { document: MIRA }, plan: market.id } });

    // "Market day" cannot reuse "Rainy day": that would go in a circle. Nothing is stored by looking.
    const before = JSON.stringify(stored(view));
    await choose(view, "What happens in “Market day”?", "The same as another plan");
    await view.user.click(view.getByRole("combobox", { name: "Plan that “Market day” reuses" }));
    const loop = await view.findByRole("option", { name: /Rainy day · Mira/ });
    expect(loop.getAttribute("aria-disabled")).toBe("true");
    expect(loop.textContent).toContain("Would go in a circle");
    await view.user.keyboard("{Escape}");
    await choose(view, "What happens in “Market day”?", "Its own stops");
    expect(JSON.stringify(stored(view))).toBe(before);

    // A half-made stop goes with Escape; the stored stop stays as it was.
    await view.user.click(view.getByRole("button", { name: "Add a stop" }));
    const draft = view.getByRole("form", { name: "New stop" });
    await view.user.type(within(draft).getByRole("textbox", { name: "Clock time" }), "10:00");
    await view.user.click(await within(draft).findByRole("button", { name: "Place" }));
    await view.user.keyboard("{Escape}");
    expect(view.queryByRole("form", { name: "New stop" })).toBeNull();
    await waitFor(() => expect(document.activeElement?.textContent).toBe("Add a stop"));
    expect(JSON.stringify(stored(view))).toBe(before);
    expect(stopsOf(findPlan(stored(view), market.id))).toEqual(stopsOf(market));
  });

  test("a plan's stops go away for a reuse only when the person agrees", async () => {
    const initial = schedule(
      { id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { arriveBy: 540 }), stop("s2", { leaveAt: 720 })] } },
      { id: "rest", name: "Rest", when: ALWAYS, body: { stops: [] } },
    );
    const refused = await render(initial, { confirm: false });
    await choose(refused, "What happens in “Work”?", "The same as another plan");
    await choose(refused, "Plan that “Work” reuses", "Rest · Mira");
    expect(stored(refused)).toEqual(initial);
    cleanup();

    const agreed = await render(initial, { confirm: true });
    await choose(agreed, "What happens in “Work”?", "The same as another plan");
    await choose(agreed, "Plan that “Work” reuses", "Rest · Mira");
    await waitFor(() => expect(planNamed(agreed, "Work").body).toEqual({ reuse: { character: { document: MIRA }, plan: "rest" } }));
  });

  test("removing a plan or a plan set names who reuses it, and keeps it when the person does not agree", async () => {
    const reuse = { reuse: { character: { document: MIRA }, plan: "bake" } };
    const tom: ScheduleJson = { planSets: [{ id: "ts", name: "Always", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "help", name: "Helping", when: ALWAYS, body: reuse }] }] };
    const initial: ScheduleJson = {
      planSets: [
        { id: "s1", name: "Week", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "bake", name: "Baking", when: ALWAYS, body: { stops: [] } }] },
        { id: "s2", name: "Feast", when: ALWAYS, onNoPlan: "STAY_HOME", plans: [{ id: "feast", name: "Feast day", when: ALWAYS, body: reuse }] },
      ],
    };
    const view = await render(initial, { confirm: false, tom });
    await waitFor(() => expect(view.getByRole("button", { name: "Remove plan “Baking”" })).toBeTruthy());
    await view.user.click(view.getByRole("button", { name: "Remove plan “Baking”" }));
    await waitFor(() => expect(view.host.confirmations).toHaveLength(1));
    const asked = String(view.host.confirmations[0]?.description);
    expect(asked).toContain("Feast day (Mira)");
    expect(asked).toContain("Helping (Tom)");
    await view.user.click(view.getByRole("button", { name: "Remove plan set “Week”" }));
    await waitFor(() => expect(view.host.confirmations).toHaveLength(2));
    expect(String(view.host.confirmations[1]?.description)).toContain("Helping (Tom)");
    expect(stored(view)).toEqual(initial);
  });

  test("a day whose plans reuse each other in a circle says so in words, and what happens instead", async () => {
    const initial = schedule(
      { id: "a", name: "Market day", when: ALWAYS, body: { reuse: { character: { document: TOM }, plan: "work" } } },
    );
    const view = await render(initial, {
      day: { character: MIRA, planSet: "set", reused: [], noPlan: "REUSE_CYCLE", outcome: "STAY_HOME", spans: [], misses: [] },
    });
    expect(
      await view.findByText("The plans reuse each other in a circle, so none of them can be followed. Mira stays home."),
    ).toBeTruthy();
    expect(view.getByText("Every day applies")).toBeTruthy();
    expect(view.getByText("applies")).toBeTruthy();
  });

  test("a stop's place picker opens on the map of the stop above, else on the map of Mira's home", async () => {
    miraHomeMap = HOME_MAP;
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 540 })] } });
    const view = await render(initial);
    const first = await view.findByRole("button", { name: "Place" });
    expect(first.getAttribute("data-near")).toBe(HOME_MAP);
    await view.user.click(view.getByRole("button", { name: "Add a stop" }));
    const form = view.getByRole("form", { name: "New stop" });
    const next = await within(form).findByRole("button", { name: "Place" });
    expect(next.getAttribute("data-near")).toBe(`${MARKET.map.document},${HOME_MAP}`);
  });

  test("without a home, a stop's place picker is told only the stop above", async () => {
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 540 })] } });
    const view = await render(initial);
    expect((await view.findByRole("button", { name: "Place" })).getAttribute("data-near")).toBe("");
    await view.user.click(view.getByRole("button", { name: "Add a stop" }));
    const form = view.getByRole("form", { name: "New stop" });
    expect((await within(form).findByRole("button", { name: "Place" })).getAttribute("data-near")).toBe(MARKET.map.document);
  });

  test("stops keep the order the person gives them, and one earlier than the stop above is pointed out", async () => {
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 720 }), stop("s2", { leaveAt: 540 })] } });
    const view = await render(initial);
    expect(view.getByText("Earlier than the stop above")).toBeTruthy();
    await view.user.click(view.getByRole("button", { name: "Move stop at 09:00 up" }));
    expect(stopsOf(planNamed(view, "Work")).map((each) => each.id)).toEqual(["s2", "s1"]);
    expect(view.queryByText("Earlier than the stop above")).toBeNull();
  });

  test("a change the person declines leaves nothing behind for the next change to carry", async () => {
    answer.decline = false;
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 720 }), stop("s2", { leaveAt: 540 }), stop("s3", { leaveAt: 600 })] } });
    const view = await render(initial);
    answer.decline = true;
    await view.user.click(view.getByRole("button", { name: "Move stop at 09:00 up" }));
    expect(stored(view)).toEqual(initial);
    answer.decline = false;
    await view.user.click(view.getByRole("button", { name: "Move stop at 10:00 up" }));
    expect(stopsOf(planNamed(view, "Work")).map((each) => each.id)).toEqual(["s1", "s3", "s2"]);
  });

  test("the day is worked out again when a stored character changes, not only the edited schedule", async () => {
    const runs = { count: 0 };
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 540 })] } }), { runs });
    await waitFor(() => expect(runs.count).toBeGreaterThan(0));
    const before = runs.count;
    act(() => {
      view.host.server.edit(TOM, (content) => ({ ...(content as object), values: { schedule: TOM_SCHEDULE, homes: [] } }));
    });
    await waitFor(() => expect(runs.count).toBeGreaterThan(before), { timeout: patience(3000) });
  });

  test("a plan set's condition carries one heading, its own question", async () => {
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 540 })] } }));
    await view.findByRole("group", { name: "When does this plan set apply?" });
    expect(view.queryAllByText("When does this plan set apply?")).toHaveLength(0);
  });

  test("a time that is no time of day is never stored", async () => {
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 540 })] } });
    const view = await render(initial);
    const clock = view.getByRole("textbox", { name: "Clock time" });
    await view.user.clear(clock);
    await view.user.type(clock, "25:00{Enter}");
    expect(view.getByText("This is no time of day. Write a time such as 07:30.")).toBeTruthy();
    await view.user.tab();
    expect(stored(view)).toEqual(initial);
    await view.user.clear(clock);
    await view.user.type(clock, "10:15{Enter}");
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 615 });
  });

  test("a stop time typed and left without leaving the field is stored when the page goes away", async () => {
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 900 })] } }));
    const clock = view.getByRole("textbox", { name: "Clock time" });
    await view.user.clear(clock);
    await view.user.type(clock, "16:00");
    expect(document.activeElement).toBe(clock);
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 900 });
    // The tab closes or reloads while the field still has focus.
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 960 });
  });

  test("a stop time typed and left by switching away from the editor is stored", async () => {
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 900 })] } }));
    const clock = view.getByRole("textbox", { name: "Clock time" });
    await view.user.clear(clock);
    await view.user.type(clock, "16:00");
    const before = storedNow;
    view.unmount();
    expect(before === undefined ? undefined : stopsOf(findPlan(before, "work") as PlanJson)[0]?.time).toEqual({ leaveAt: 900 });
    expect(stopsOf(findPlan(storedNow as ScheduleJson, "work") as PlanJson)[0]?.time).toEqual({ leaveAt: 960 });
  });

  test("a half-typed stop time is not stored as garbage and stays visible with its error", async () => {
    const initial = schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 900 })] } });
    const view = await render(initial);
    const clock = view.getByRole("textbox", { name: "Clock time" });
    await view.user.clear(clock);
    await view.user.type(clock, "1");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(stored(view)).toEqual(initial);
    expect((view.getByRole("textbox", { name: "Clock time" }) as HTMLInputElement).value).toBe("1");
    expect(view.getByText("Not stored yet: finish the time, such as 07:30, and leave the field.")).toBeTruthy();
    // Leaving the field is the person's word that "1" is meant: one in the morning.
    await view.user.tab();
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 60 });
  });

  test("a renamed plan is stored when the page goes away while the name still has focus", async () => {
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: 900 })] } }));
    const name = view.getByDisplayValue("Work");
    await view.user.click(name);
    await view.user.clear(name);
    await view.user.type(name, "Market day");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(planNamed(view, "Market day").id).toBe("work");
  });

  test("names and a stop begun but not added are there after another section, and what is turned down stays", async () => {
    const view = await render(schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [] } }));
    const section = view.getByRole("button", { name: "Section" });
    await view.user.click(view.getByRole("button", { name: "Add a plan" }));
    await view.user.type(view.getByRole("textbox", { name: "Name of the new plan" }), "Market day");
    await view.user.click(view.getByRole("button", { name: "Add a stop" }));
    await view.user.type(within(view.getByRole("form", { name: "New stop" })).getByRole("textbox", { name: "Clock time" }), "07:15");
    await view.user.click(section);
    expect(view.document.handle.saveState.status).toBe("pending");
    await view.user.click(section);
    expect(within(view.getByRole("form", { name: "New stop" })).getByRole("textbox", { name: "Clock time" })).toHaveProperty("value", "07:15");
    const name = view.getByRole("textbox", { name: "Name of the new plan" });
    expect(name).toHaveProperty("value", "Market day");
    answer.decline = true;
    await view.user.type(name, "{Enter}");
    expect(view.getByRole("textbox", { name: "Name of the new plan" })).toHaveProperty("value", "Market day");
    answer.decline = false;
    await view.user.type(name, "{Enter}");
    expect(planNamed(view, "Market day")).toBeTruthy();
  });

  test("a stop time typed while someone stores another is kept, and stored only once the person chooses it", async () => {
    const at = (minute: number): ScheduleJson => schedule({ id: "work", name: "Work", when: ALWAYS, body: { stops: [stop("s1", { leaveAt: minute })] } });
    const view = await render(at(900));
    const clock = view.getByRole("textbox", { name: "Clock time" });
    await view.user.clear(clock);
    await view.user.type(clock, "16:00");
    act(() => outside.store(at(600)));
    expect(clock).toHaveProperty("value", "16:00");
    const section = view.getByRole("button", { name: "Section" });
    await view.user.click(section);
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 600 });
    await view.user.click(section);
    expect(view.getByRole("textbox", { name: "Clock time" })).toHaveProperty("value", "16:00");
    expect(view.getByRole("alert").textContent).toContain("10:00");
    await view.user.click(view.getByRole("button", { name: "Store mine" }));
    expect(stopsOf(planNamed(view, "Work"))[0]?.time).toEqual({ leaveAt: 960 });
    expect(view.queryByRole("alert")).toBeNull();
  });
});
