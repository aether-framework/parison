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
 * Tests of the project chaos: a scene whose lines are rows of another document holds every rule, the sequences known
 * to lose data are spelled out, and planted faults are found and shortened.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { documentType } from "../../define/define.ts";
import { seedRange, seedsTitle } from "../seeds.ts";
import type { ChaosRandom, ProjectChaos, ProjectChaosOptions, ProjectChaosResult, ProjectChaosRule, ProjectChaosStep } from "./contract.ts";
import { createProjectChaos, createProjectChaosFollowing } from "./projectChaos.ts";
import { createTextOutbox, followRow, type ChaosTextLink, type ChaosTextOutbox } from "./texts.ts";

/** A step of the scene; a group holds steps of its own. */
interface SceneStep {
  /** The id. */
  readonly id: string;
  /** How long it takes. */
  readonly seconds: number;
  /** The steps of a group; absent, the step is a line with a text. */
  readonly steps?: readonly SceneStep[];
}

/** The scene. */
interface Scene {
  /** The steps. */
  readonly steps: readonly SceneStep[];
}

/** The seeds of the runs that must hold. */
const SEEDS = seedRange(1, 400, 25);

/**
 * Lists the steps at every depth.
 *
 * @param steps - the steps of one level
 * @returns all steps
 */
function every(steps: readonly SceneStep[]): readonly SceneStep[] {
  return steps.flatMap((step) => [step, ...every(step.steps ?? [])]);
}

/**
 * Replaces the steps of one level: the scene's, or those of a group.
 *
 * @param steps - the scene's steps
 * @param group - the group, or `null` for the scene
 * @param update - the change
 * @returns the steps
 */
function at(steps: readonly SceneStep[], group: string | null, update: (level: readonly SceneStep[]) => readonly SceneStep[]): readonly SceneStep[] {
  return group === null ? update(steps) : steps.map((step) => (step.id === group ? { ...step, steps: update(step.steps ?? []) } : step));
}

/**
 * Makes a random edit of the scene.
 *
 * @param scene - the scene
 * @param random - the choices
 * @returns the edited scene
 */
function edit(scene: Scene, random: ChaosRandom): Scene {
  const groups = [null, ...scene.steps.filter((step) => step.steps !== undefined).map((step) => step.id)];
  const group = random.pick(groups);
  const level = group === null ? scene.steps : (scene.steps.find((step) => step.id === group)?.steps ?? []);
  const place = random.int(level.length + 1);
  const added: SceneStep = { id: random.id(), seconds: 1, ...(group === null && random.chance(0.3) ? { steps: [] } : {}) };
  const step = level.length === 0 ? null : random.pick(level);
  const kind = step === null ? 0 : random.int(5);
  return {
    steps: at(scene.steps, group, (steps) => {
      switch (kind) {
        case 2:
          return steps.filter((each) => each !== step);
        case 3:
          return steps.map((each) => (each === step ? { ...each, seconds: 2 + random.int(90) } : each));
        case 4: {
          const others = steps.filter((each) => each !== step);
          return [...others.slice(0, place), step as SceneStep, ...others.slice(place)];
        }
        default:
          return [...steps.slice(0, place), added, ...steps.slice(place)];
      }
    }),
  };
}

/** The scene and its texts. */
const OPTIONS: ProjectChaosOptions<Scene> = {
  documentType: documentType<Scene>("chaos.scene", "scene"),
  initial: { steps: [{ id: "s1", seconds: 1 }, { id: "g1", seconds: 1, steps: [{ id: "s2", seconds: 1 }] }, { id: "s3", seconds: 1 }] },
  edit,
  parts: (scene) => every(scene.steps).map((step) => step.id),
  slots: (scene) => every(scene.steps).filter((step) => step.steps === undefined).map((step) => `line.${step.id}`),
};

/**
 * Makes the step in which a person deletes a step of the scene's first level.
 *
 * @param who - the person
 * @param id - the step to delete
 * @returns the step of the run
 */
function remove(who: number, id: string): ProjectChaosStep<Scene> {
  return { t: "change", who, change: (scene) => ({ steps: scene.steps.filter((step) => step.id !== id) }) };
}

/**
 * Replays steps that must hold every rule.
 *
 * @param steps - the steps
 * @returns the outcome
 */
async function holds(...steps: readonly ProjectChaosStep<Scene>[]): Promise<ProjectChaosResult<Scene>> {
  const result = await createProjectChaos(OPTIONS).replay(steps);
  assert.equal(result.failure, null);
  return result;
}

/** Everything that waits is delivered, request by request, as far as six deliveries reach. */
const DELIVER: readonly ProjectChaosStep<Scene>[] = Array.from({ length: 6 }, () => ({ t: "net", action: "deliver", pick: 0 }));

describe("project chaos", () => {
  test(`two people writing one scene lose nothing, ${seedsTitle(SEEDS, 400)}`, async () => {
    const stats = await createProjectChaos(OPTIONS).check(SEEDS);
    for (const [what, count] of Object.entries(stats)) {
      assert.ok(count > 0, `no run had any ${what}`);
    }
    assert.equal(stats.undoneAll, SEEDS.length, "every run compares an undo of everything");
  });

  test("three people writing one scene lose nothing", async () => {
    await createProjectChaos({ ...OPTIONS, people: 3 }).check(seedRange(1_001, 100, 6));
  });

  test("the same seed makes the same run, and its steps replay it", async () => {
    const chaos = createProjectChaos(OPTIONS);
    const first = await chaos.run(7);
    assert.deepEqual(await chaos.run(7), first);
    assert.deepEqual(await chaos.replay(first.steps), first);
  });
});

describe("project chaos, sequences known to lose data", () => {
  test("a translated line is deleted, saved, undone, redone and undone", async () => {
    const result = await holds({ t: "rest" }, remove(0, "s1"), { t: "flush", who: 0 }, ...DELIVER, { t: "undo", who: 0 }, { t: "flush", who: 0 }, ...DELIVER,
      { t: "redo", who: 0 }, { t: "flush", who: 0 }, ...DELIVER, { t: "undoAll", who: 0 }, { t: "rest" }, { t: "redoAll", who: 0 });
    assert.equal(result.stats.undoneAll, 1);
    assert.ok(result.stats.saves >= 4);
  });

  test("a text arrives after someone else deleted its step", async () => {
    await holds({ t: "type", who: 0, slot: "line.s1", text: "late" }, remove(1, "s1"), { t: "flush", who: 1 }, { t: "net", action: "deliver", pick: 1 }, ...DELIVER);
  });

  test("undo leaves alone a text someone else changed since", async () => {
    const result = await holds({ t: "type", who: 0, slot: "line.s1", text: "Ada's" }, ...DELIVER, { t: "type", who: 1, slot: "line.s1", text: "Ben's" }, ...DELIVER, { t: "undo", who: 0 });
    assert.equal(result.stats.leftAlone, 1);
  });

  test("texts typed offline survive a reload, and the answer to a stored one is lost", async () => {
    const result = await holds({ t: "offline", who: 0, on: true }, { t: "type", who: 0, slot: "line.s1", text: "one" }, { t: "type", who: 0, slot: "line.s2", text: "two" }, { t: "edit", who: 0, seed: 1 },
      { t: "reload", who: 0 }, { t: "offline", who: 0, on: false }, ...DELIVER, { t: "type", who: 0, slot: "line.s3", text: "three" }, { t: "net", action: "process", pick: 0 }, { t: "net", action: "drop", pick: 0 }, { t: "reload", who: 0 });
    assert.ok(result.stats.texts >= 3);
  });

  test("a request that was slow does not bring back a text that was undone meanwhile", async () => {
    // The first request stays on its way; the outbox sends the text again, and the undo is stored before it arrives.
    await holds({ t: "rest" }, { t: "type", who: 0, slot: "line.s1", text: "slow" }, { t: "tick", ms: 15_000 }, { t: "net", action: "deliver", pick: 1 }, { t: "undoAll", who: 0 },
      { t: "net", action: "deliver", pick: 2 }, { t: "net", action: "deliver", pick: 3 }, { t: "net", action: "deliver", pick: 0 });
  });
});

describe("project chaos, undo while a save is on its way", () => {
  test("an undo is stored once the answer is there", async () => {
    await holds(remove(0, "s1"), { t: "flush", who: 0 }, { t: "undo", who: 0 }, ...DELIVER);
  });

  test("a text typed again after it was sent meets what someone else wrote in between", async () => {
    // Ada's "one" is stored and its answer waits; Ben, who read it, writes "two"; Ada types "three" and undoes that.
    const result = await holds({ t: "type", who: 0, slot: "line.s1", text: "one" }, { t: "net", action: "process", pick: 0 }, { t: "net", action: "deliver", pick: 2 },
      { t: "type", who: 1, slot: "line.s1", text: "two" }, { t: "net", action: "deliver", pick: 2 }, { t: "type", who: 0, slot: "line.s1", text: "three" }, { t: "undo", who: 0 });
    assert.equal(result.stats.decisions, 1);
  });

  // Ada deletes s1, undoes that and reloads while the save of the deletion is on its way. The deletion is stored
  // before the new page opens, and the server names no save: its author and content tell that it is Ada's own.
  test("an undo survives a reload that overtakes the save of what it took back", async () => {
    await holds(remove(0, "s1"), { t: "flush", who: 0 }, { t: "undo", who: 0 }, { t: "reload", who: 0 });
  });

  // The save of the deletion is so slow that the page gives up on it; it is stored after the undo, and Ada's next
  // save does not reach the server. The read that follows must not take the deletion for someone else's.
  test("an undo survives a save that is stored after the page gave up on it", async () => {
    await holds({ t: "edit", who: 0, seed: 8 }, { t: "flush", who: 0 }, { t: "undo", who: 0 }, { t: "tick", ms: 20_000 }, { t: "net", action: "deliver", pick: 0 }, { t: "edit", who: 0, seed: 29 },
      { t: "flush", who: 0 }, { t: "edit", who: 0, seed: 38 }, { t: "tick", ms: 800 }, { t: "offline", who: 0, on: true }, { t: "edit", who: 0, seed: 45 }, { t: "flush", who: 0 });
  });
});

describe("project chaos, known defects of the document's store", () => {
  // The deletion is stored after the reload; Ada undoes the restored changes before her page has read that.
  test("an undo of restored changes survives the read of an own late save", { todo: "the undo leads to the content before the save, which counts as saved until the read" }, async () => {
    await holds(remove(0, "s1"), { t: "flush", who: 0 }, { t: "edit", who: 0, seed: 9 }, { t: "reload", who: 0 }, { t: "net", action: "deliver", pick: 0 }, { t: "offline", who: 0, on: true }, { t: "flush", who: 0 }, { t: "undo", who: 0 });
  });
});

describe("project chaos, planted faults", () => {
  /**
   * Makes an outbox with a fault in it.
   *
   * @param change - returns the faulty functions from the sound outbox and its link
   * @returns the factory
   */
  const broken = (change: (sound: ChaosTextOutbox, link: ChaosTextLink) => Partial<ChaosTextOutbox>) => (link: ChaosTextLink): ChaosTextOutbox => {
    const sound = createTextOutbox(link);
    return { ...sound, ...change(sound, link) };
  };

  /**
   * Runs seeds until one fails, and checks the rule and that few steps are left.
   *
   * @param chaos - the chaos with the fault
   * @param rule - the rule that must break
   * @param most - the most steps the shortened run may have
   */
  async function finds(chaos: ProjectChaos<Scene>, rule: ProjectChaosRule, most: number): Promise<void> {
    for (let seed = 1; seed <= 200; seed++) {
      const result = await chaos.run(seed);
      if (result.failure !== null) {
        const short = await chaos.shorten(result);
        assert.equal(short.failure?.rule, rule, short.failure?.detail ?? "the shortened run breaks no rule");
        assert.ok(short.steps.length <= most, `${String(short.steps.length)} steps: ${JSON.stringify(short.steps)}`);
        await assert.rejects(chaos.check([seed]), (error: Error) => error.message.startsWith(`${rule}: `) && error.message.includes(`seed ${String(seed)}, shortened to`));
        return;
      }
    }
    assert.fail("no seed finds the fault");
  }

  test("an outbox that forgets its texts on a reload", async () => {
    await finds(createProjectChaos({
      ...OPTIONS,
      outbox: (link) => {
        const kept = new Map<string, string>();
        return createTextOutbox({ ...link, storage: { getItem: (key: string) => kept.get(key) ?? null, setItem: (key: string, value: string) => void kept.set(key, value) } as unknown as Storage });
      },
    }), "text-lost", 4);
  });

  test("an undo that takes back a text someone else wrote since", async () => {
    await finds(createProjectChaos({
      ...OPTIONS,
      outbox: broken((sound) => ({
        type: (slot, text) => {
          const before = sound.shown(slot);
          sound.type(slot, text);
          return { label: null, undo: () => (sound.type(slot, before), true), redo: () => (sound.type(slot, text), true) };
        },
      })),
    }), "undo-took-others", 15);
  });

  test("a server that drops the translations of a line whose step was deleted", async () => {
    await finds(createProjectChaosFollowing(OPTIONS, (row, slots) => (slots.has(row.slot) ? followRow(row, slots) : { ...row, aside: true, translations: {} })), "undo-incomplete", 8);
  });

  test("a server that leaves a line aside when its step comes back", async () => {
    await finds(createProjectChaosFollowing(OPTIONS, (row, slots) => (row.aside ? row : followRow(row, slots))), "row-out-of-step", 8);
  });
});
