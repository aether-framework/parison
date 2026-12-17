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
 * Holds the types of a timeline against an answer the server's own code gave.
 *
 * @remarks
 * `replay/timeline.json` among the server's test files is what `Timelines` writes for a scene with a walk, a camera, a
 * change, sounds, a choice, lines, a map the person may not see, a blocked way and a step of a module that is off; a
 * Java test pins it. `replay/moments.json` beside it holds the whole moments it stands for.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

import { applied } from "./timeline.ts";
import type { Assumption, CameraMoment, MomentChange, StartedSound, KnownLength, KnownTime, PersonMoment, SceneMoment, ScenePoint, SoundMoment, Stretch, TimedStep, TimedWay, Timeline, Unknown, UnknownReason } from "./timeline.ts";

/** Checks a value, and says where it stands. */
type Check = (value: unknown, at: string) => void;

/** A check for every member of a type, with whether the server may leave it out; one too many or too few does not compile. */
type Members<T> = { readonly [K in keyof T]-?: object extends Pick<T, K> ? readonly [Check, "optional"] : readonly [Check] };

/** Every reason this version names; the server may not send another. */
const REASONS: Readonly<Record<string, true>> = {
  player: true,
  "module-off": true,
  "not-set": true,
  "no-way": true,
  "no-map": true,
  "cannot-tell": true,
  "map-shape": true,
  "map-size": true,
  "too-long": true,
} satisfies Partial<Record<UnknownReason, true>>;

/** Everything this version names as taken for granted; the server may not send another. */
const ASSUMPTIONS: Readonly<Record<string, true>> = { plays: true, way: true, answer: true, pace: true } satisfies Partial<Record<Assumption, true>>;

/** Everything that can be said about where somebody is. */
const PLACES: Readonly<Record<PersonMoment["where"], true>> = { here: true, away: true, anywhere: true, unknown: true };

/** The members the answer had, so that what it never shows is noticed. */
const met = new Set<string>();

/**
 * Makes a check for a simple type.
 *
 * @param type - the type
 * @returns the check
 */
function is(type: "string" | "number" | "boolean"): Check {
  return (value, at) => assert.equal(typeof value, type, at);
}

/**
 * Makes a check for a word out of some.
 *
 * @param words - the words
 * @returns the check
 */
function oneOf(words: Readonly<Record<string, true>>): Check {
  return (value, at) => assert.ok(typeof value === "string" && Object.hasOwn(words, value), `${at}: ${String(value)}`);
}

/**
 * Makes a check for a list.
 *
 * @param each - checks an element
 * @returns the check
 */
function listOf(each: Check): Check {
  return (value, at) => {
    assert.ok(Array.isArray(value), at);
    value.forEach((one, index) => each(one, `${at}[${String(index)}]`));
  };
}

/**
 * Makes a check for values by name.
 *
 * @param each - checks a value
 * @returns the check
 */
function byName(each: Check): Check {
  return (value, at) => {
    assert.ok(typeof value === "object" && value !== null && !Array.isArray(value), at);
    for (const [name, one] of Object.entries(value)) each(one, `${at}.${name}`);
  };
}

/**
 * Makes a check for an object with exactly the members of a type.
 *
 * @param type - its name
 * @param members - the checks of its members
 * @returns the check
 */
function shaped<T>(type: string, members: Members<T>): Check {
  return (value, at) => {
    assert.ok(typeof value === "object" && value !== null && !Array.isArray(value), at);
    const all = members as Readonly<Record<string, readonly [Check, "optional"?]>>;
    for (const name of Object.keys(value)) assert.ok(Object.hasOwn(all, name), `${at} has ${name}, which ${type} does not know`);
    for (const [name, [check, optional]] of Object.entries(all)) {
      if (Object.hasOwn(value, name)) {
        met.add(`${type}.${name}`);
        check((value as Readonly<Record<string, unknown>>)[name], `${at}.${name}`);
      } else assert.equal(optional, "optional", `${at} has no ${name}`);
    }
  };
}

const unknown = { known: [is("boolean")], why: [oneOf(REASONS)], step: [is("string")] } as const;
const time: Check = (value, at) =>
  (value as { readonly known: unknown }).known === true
    ? shaped<KnownTime>("KnownTime", { known: [is("boolean")], stretch: [is("number")], millis: [is("number")] })(value, at)
    : shaped<Unknown>("Unknown", { ...unknown, stretch: [is("number"), "optional"] })(value, at);
const length: Check = (value, at) =>
  (value as { readonly known: unknown }).known === true
    ? shaped<KnownLength>("KnownLength", { known: [is("boolean")], millis: [is("number")] })(value, at)
    : shaped<Omit<Unknown, "stretch">>("Unknown", unknown)(value, at);
const point = shaped<ScenePoint>("ScenePoint", { x: [is("number")], y: [is("number")] });
const person = shaped<PersonMoment>("PersonMoment", {
  where: [oneOf(PLACES)],
  map: [is("string"), "optional"],
  at: [point, "optional"],
  facing: [is("string"), "optional"],
  look: [is("string"), "optional"],
});
const fact: Check = (value, at) => assert.ok(value !== null && typeof value === "object", at);
const camera = shaped<CameraMoment>("CameraMoment", { at: [point, "optional"], zoom: [is("number")] });
const sound = shaped<SoundMoment>("SoundMoment", { file: [is("string")], volume: [is("number")], known: [is("boolean")] });
const moment = shaped<SceneMoment>("SceneMoment", {
  map: [is("string"), "optional"],
  people: [byName(person)],
  facts: [byName(fact)],
  camera: [camera],
  sounds: [byName(sound)],
  variant: [byName(is("string"))],
  unsure: [listOf(is("string"))],
});
const change = shaped<MomentChange>("MomentChange", {
  since: [is("string"), "optional"],
  map: [is("string"), "optional"],
  camera: [camera, "optional"],
  unsure: [listOf(is("string")), "optional"],
  people: [byName(person), "optional"],
  facts: [byName(fact), "optional"],
  sounds: [byName(sound), "optional"],
  variant: [byName(is("string")), "optional"],
  gone: [listOf(is("string")), "optional"],
});
const assumptions = listOf(oneOf(ASSUMPTIONS));
const way = shaped<TimedWay>("TimedWay", { outcome: [is("string")], taken: [is("boolean")], steps: [listOf(is("string"))], from: [time], to: [time], rests: [assumptions] });
const started = shaped<StartedSound>("StartedSound", { channel: [is("string")], file: [is("string")], volume: [is("number")], loops: [is("boolean")] });
const step = shaped<TimedStep>("TimedStep", {
  from: [time],
  to: [time],
  length: [length],
  reached: [is("boolean")],
  waitsFor: [listOf(is("string"))],
  ways: [listOf(way)],
  before: [change],
  route: [listOf(point), "optional"],
  blocked: [point, "optional"],
  assumes: [assumptions],
  rests: [assumptions],
  sound: [started, "optional"],
  reading: [is("number"), "optional"],
});
const stretch = shaped<Stretch>("Stretch", { opened: [length, "optional"], length: [length], taken: [is("boolean")] });
const timeline = shaped<Timeline>("Timeline", {
  of: [is("string")],
  steps: [byName(step)],
  order: [listOf(is("string"))],
  stretches: [listOf(stretch)],
  end: [time],
  rests: [assumptions],
  start: [moment],
  after: [change],
});

/**
 * Reads the answer.
 *
 * @returns it, unchecked
 */
function answer(): Timeline {
  return JSON.parse(readFileSync(new URL(`${REPLAY}timeline.json`, import.meta.url), "utf8")) as Timeline;
}

/** Where the server's test files of a timeline lie. */
const REPLAY = "../../../../test/resources/replay/";

/**
 * Reads the whole moments the answer stands for.
 *
 * @returns the moment before each step, and the one after the scene
 */
function moments(): { readonly before: Readonly<Record<string, SceneMoment>>; readonly after: SceneMoment } {
  return JSON.parse(readFileSync(new URL(`${REPLAY}moments.json`, import.meta.url), "utf8")) as never;
}

test("the server's answer has exactly the members the types name", () => {
  timeline(answer(), "timeline");
  for (const name of ["Unknown.stretch", "PersonMoment.map", "PersonMoment.look", "MomentChange.since", "MomentChange.gone", "TimedStep.route", "TimedStep.blocked", "TimedStep.sound", "TimedStep.reading", "Stretch.opened"]) {
    assert.ok(met.has(name), `the answer shows no ${name}`);
  }
});

test("the stretches that are played come first, and a missing place is not the same as being away", () => {
  const { stretches, steps } = answer();
  const taken = stretches.map((each) => each.taken);
  assert.deepEqual(taken, [...taken].sort((left, right) => Number(right) - Number(left)));
  assert.ok(taken.includes(false));
  const people = moments().before.hidden?.people;
  assert.equal(people?.bo?.where, "here");
  assert.equal(people.bo.at, undefined);
  assert.equal(people.guest?.where, "away");
  assert.ok(steps.hidden !== undefined);
});

test("applying every change in one pass gives the whole moments the server stands for", () => {
  const timeline = answer();
  const whole = moments();
  const known = new Map<string, SceneMoment>();
  const base = (since: string | undefined): SceneMoment => (since === undefined ? timeline.start : (known.get(since) ?? assert.fail(`${since} comes later`)));
  for (const id of timeline.order) {
    const before = timeline.steps[id]?.before ?? assert.fail(id);
    known.set(id, applied(base(before.since), before));
    assert.deepEqual(known.get(id), whole.before[id], id);
  }
  assert.deepEqual(applied(base(timeline.after.since), timeline.after), whole.after);
});

test("a change takes away what is gone before it puts the rest in, and keeps what it does not know", () => {
  const start: SceneMoment = { map: "a", people: {}, facts: { "flag:x": { integer: 1 }, "flag:y": { integer: 0 } }, camera: { zoom: 1 }, sounds: {}, variant: {}, unsure: [] };
  const next = applied(start, { gone: ["facts:flag:x", "map"], facts: { "flag:z": { integer: 2 } }, future: 3 } as MomentChange);
  assert.deepEqual(next.facts, { "flag:y": { integer: 0 }, "flag:z": { integer: 2 } });
  assert.equal(next.map, undefined);
  assert.equal((next as unknown as { readonly future: number }).future, 3);
  assert.equal(start.map, "a");
});
