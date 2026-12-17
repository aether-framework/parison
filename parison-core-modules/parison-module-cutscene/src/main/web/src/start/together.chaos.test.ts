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
 * Seeded tests of two people who choose who is in a scene, what starts it, where it plays and what its steps do, at the
 * same time: nobody's step or cast member is lost, a value never lands where nobody put it, and what belongs together is
 * never half of one person's choice and half of the other's.
 *
 * @packageDocumentation
 */

import { describe, test } from "node:test";

import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { ChaosRandom, ProjectChaosOptions } from "@parison/module-sdk/testing";

import type { SceneStepJson } from "../api.ts";
import { changeData, changeWhen } from "../details/kindData.ts";
import { adoptStranger } from "../details/problems/problems.ts";
import { answersOf } from "../edit/answers.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { randomEdit, STRANGE } from "../edit/randomEdit.ts";
import { changeStart } from "../edit/steps.ts";
import { castFor } from "../list/speaker.ts";
import { CORE_KINDS } from "../scene/coreKinds.ts";
import { isObject, SCENE_DOCUMENT } from "../scene/document.ts";
import type { SceneContent } from "../scene/document.ts";
import { changeMember, removeMember } from "./cast.ts";
import type { Leaving } from "./cast.ts";
import { changeMap } from "./changeMap.ts";
import { addMoment, MOMENTS, stepsOf } from "./moments.ts";
import { changeTrigger, chooseTrigger, TRIGGERS, triggerOf } from "./trigger.ts";
import { sceneMap } from "./useMaps.ts";

/** The kinds of steps by type. */
const KINDS = new Map(CORE_KINDS.map((kind) => [kind.type, kind]));

/**
 * Makes a step.
 *
 * @param id - its id
 * @param kind - its kind
 * @param data - what it does
 * @returns the step
 */
function step(id: string, kind: string, data: unknown): SceneStepJson {
  return { id, step: { $payload: `core.cutscene:${kind}`, version: 1, data } };
}

/** The scene every run starts with. */
const INITIAL = {
  key: "letter",
  map: { document: "village" },
  trigger: { kind: "talk", who: "mira" },
  cast: [
    { id: "mira", who: { character: { document: "doc-mira" } } },
    { id: "tom", who: { extra: "Tom" }, from: { at: "near", who: "mira" } },
    { id: "me", who: { player: true } },
  ],
  steps: [
    step("go", "walk", { who: "mira", to: { at: "near", who: "tom" } }),
    step("look", "camera", { to: { at: "near", who: "mira" }, zoom: 1 }),
    step("turn", "turn", { who: "tom", toward: { at: "near", who: "mira" } }),
    step("then", "memory", { looks: { mira: "young" }, places: { tom: { at: "near", who: "mira" } } }),
    step("say", "line", { speaker: "mira" }),
    step("check", "if", {}),
    { id: "sky", step: STRANGE },
  ],
} as unknown as SceneContent;

/**
 * Makes a spot that is told apart from every other.
 *
 * @param scene - the scene
 * @param random - the choices
 * @returns the spot
 */
function spot(scene: SceneContent, random: ChaosRandom): object {
  if (scene.cast.length > 0 && random.chance(0.4)) return { at: "near", who: random.pick(scene.cast).id, direction: { x: random.int(1_000), y: 0 } };
  return { at: "place", location: { map: { document: random.pick(["village", "house"]) }, object: random.id() } };
}

/** Something a person does. */
interface Chosen {
  /** The edit. */
  readonly edit: SceneEdit;
  /** How every place begins that the edit may change; empty when it may change the whole scene. */
  readonly only: string;
}

/**
 * Picks something a person does on the first screen, in the cast or in a form.
 *
 * @param scene - the scene
 * @param random - the choices
 * @returns the edit
 */
function chosen(scene: SceneContent, random: ChaosRandom): Chosen {
  // Mostly the same few steps, so that the two meet.
  const { id, step: payload } = random.pick(random.chance(0.7) ? scene.steps.slice(0, 4) : scene.steps);
  const type = payload?.$payload ?? "";
  const member = scene.cast.length === 0 ? "nobody" : random.pick(scene.cast).id;
  const other = scene.cast.length === 0 ? "nobody" : random.pick(scene.cast).id;
  const trigger = triggerOf(scene);
  const when = { left: random.id(), right: random.int(9) };
  switch (random.int(18)) {
    case 0:
      return { edit: changeMember(member, "who", random.pick([{ extra: random.id() }, { character: { document: random.id() } }, { player: true }])), only: `cast ${member} ` };
    case 1:
      return { edit: changeMember(member, "from", random.pick([{ schedule: true }, undefined, spot(scene, random)])), only: `cast ${member} ` };
    case 2:
      return { edit: changeMember(member, random.pick(["look", "after"] as const), random.pick(["back", "stays", undefined])), only: `cast ${member} ` };
    case 3: {
      const [adds] = castFor(scene, { is: "named", name: random.id() }, () => random.id()).edits;
      return { edit: adds ?? changeMember(member, "look", random.id()), only: "cast " };
    }
    case 4:
      return { edit: removeMember(member, random.pick<Leaving>([{ steps: "open" }, { steps: "delete" }, { steps: "to", to: other }]), KINDS), only: "" };
    case 5:
      return { edit: chooseTrigger(random.pick([...TRIGGERS, null])), only: "trigger" };
    case 6:
      return { only: "trigger", edit: trigger !== null ? changeTrigger(trigger.kind, random.pick(["place", "who"] as const), random.chance(0.5) ? member : spot(scene, random)) : chooseTrigger("talk") };
    case 7:
      return { edit: changeMap(sceneMap(scene), random.pick(["village", "house", null]), KINDS, new Map()), only: "" };
    case 8:
      return { edit: changeWhen(id, random.pick([undefined, when])), only: `step ${id} when` };
    case 9:
      return { edit: addMoment(stepsOf(random.pick(MOMENTS), KINDS, () => random.id())), only: "" };
    case 10:
      return { edit: changeStart(id, { [random.chance(0.5) ? "with" : "after"]: random.pick(scene.steps).id, delay: random.int(900) }), only: `step ${id} start` };
    case 11:
      return { edit: adoptStranger(random.chance(0.5) ? "mira" : "tom", other, KINDS), only: "" };
    default:
      return { edit: form(id, type, scene, random), only: `step ${id} ` };
  }
}

/**
 * Picks a change in the form of a step.
 *
 * @param id - the step
 * @param type - its kind
 * @param scene - the scene
 * @param random - the choices
 * @returns the edit
 */
function form(id: string, type: string, scene: SceneContent, random: ChaosRandom): SceneEdit {
  const member = scene.cast.length === 0 ? "nobody" : random.pick(scene.cast).id;
  const set = (path: readonly string[], value: unknown): SceneEdit => changeData(id, type, { path, value });
  switch (type) {
    case "core.cutscene:walk":
      return random.chance(0.5) ? set(["to"], spot(scene, random)) : set(["who"], member);
    case "core.cutscene:camera":
      return random.chance(0.5) ? set(["to"], spot(scene, random)) : set(["zoom"], random.int(1_000));
    case "core.cutscene:turn":
      return random.chance(0.5) ? set(["facing"], random.id()) : set(["toward"], spot(scene, random));
    case "core.cutscene:memory":
      return random.chance(0.5) ? set(["looks"], { [member]: random.id() }) : set(["places"], { [member]: spot(scene, random) });
    case "core.cutscene:if":
      return set(["when"], { left: random.id(), right: random.int(9) });
    default:
      return changeWhen(id, { left: random.id(), right: 1 });
  }
}

/**
 * Lists everything a person chose in a scene, each under its place. What belongs together is one entry.
 *
 * @param scene - the scene
 * @returns the choices as text
 */
function choices(scene: SceneContent): readonly string[] {
  const all: [string, unknown][] = [["trigger", triggerOf(scene)], ["map", sceneMap(scene)]];
  for (const member of scene.cast) {
    const { who, from, look, after } = member as unknown as Record<string, unknown>;
    all.push([`cast ${member.id} who`, who], [`cast ${member.id} from`, from], [`cast ${member.id} look`, look], [`cast ${member.id} after`, after]);
  }
  for (const { id, step: payload, start, when, in: place } of scene.steps as readonly (SceneStepJson & Record<string, unknown>)[]) {
    all.push([`step ${id} start`, start], [`step ${id} when`, when], [`step ${id} in`, place]);
    const data = isObject(payload?.data) ? payload.data : {};
    const { to, zoom, facing, toward, looks, places, ...others } = data;
    all.push([`step ${id} to`, payload?.$payload === "core.cutscene:camera" ? { to, zoom } : to], [`step ${id} facing`, { facing, toward }]);
    for (const [name, entries] of Object.entries({ looks, places })) if (isObject(entries)) for (const [member, value] of Object.entries(entries)) all.push([`step ${id} ${name} ${member}`, value]);
    for (const [name, value] of Object.entries(others)) if (name !== "answers") all.push([`step ${id} ${name}`, value]);
  }
  return all.filter(([, value]) => value !== undefined).map(([at, value]) => `${at} = ${sorted(value)}`);
}

/**
 * Writes a value as text, whatever the order of its fields.
 *
 * @param value - the value
 * @returns the text
 */
function sorted(value: unknown): string {
  return JSON.stringify(value, (_name, inner: unknown) => (isObject(inner) ? Object.fromEntries(Object.entries(inner).sort(([left], [right]) => (left < right ? -1 : 1))) : inner));
}

/** What anybody ever chose, of all runs. Ids of runs tell apart what they hold, and what starts each run stays. */
const ever = new Set(choices(INITIAL));

/**
 * Remembers what a person chose.
 *
 * @param scene - the scene after their edit
 * @returns the scene
 */
function known(scene: SceneContent): SceneContent {
  for (const choice of choices(scene)) ever.add(choice);
  return scene;
}

/** The scene and the two people of the runs. */
const OPTIONS: ProjectChaosOptions<SceneContent> = {
  documentType: SCENE_DOCUMENT,
  initial: INITIAL,
  edit: (content, random) => {
    for (const choice of choices(content)) if (!ever.has(choice)) throw new Error(`Nobody chose this: ${choice}`);
    const sky = content.steps.find((each) => each.id === "sky");
    if (sky !== undefined && sorted(sky.step) !== sorted(STRANGE)) throw new Error("A step of a module that is not there changed.");
    const other = random.chance(0.2) ? randomEdit(content, random).apply(content) : null;
    // The random edit writes a speaker into any step, which the editor offers for lines only.
    const speaks = other?.steps.find((each) => each.id === "sky");
    if (other !== null && (speaks === undefined || sorted(speaks.step) === sorted(STRANGE))) return known(other);
    const { edit, only } = chosen(content, random);
    const after = edit.apply(content);
    const before = new Set(choices(content));
    for (const choice of choices(after)) if (!before.has(choice) && !choice.startsWith(only)) throw new Error(`An edit of ${only} put this elsewhere: ${choice}`);
    return known(after);
  },
  parts: (content) => [...content.steps.flatMap((each) => [each.id, ...answersOf(each).map((answer) => `${each.id}/${answer.id}`)]), ...content.cast.map((member) => `cast ${member.id}`)],
  slots: () => [],
  people: 2,
};

describe("two people who choose in one scene", () => {
  const seeds = seedRange(1, 300, 30);

  test(`lose nothing, and nothing stands where nobody put it ${seedsTitle(seeds, 300)}`, async () => {
    await createProjectChaos(OPTIONS).check(seeds);
  });
});
