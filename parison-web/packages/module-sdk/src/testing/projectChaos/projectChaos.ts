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
 * Seeded chaos for a document and its texts: two or three people edit one document whose texts are rows of another
 * one, while requests are delayed, reordered, lost and failed, people go offline, reload and undo.
 *
 * @remarks
 * A module hands in its document type, what a random edit is, and which texts a content has; the run watches what
 * must always be true (see {@link ProjectChaosRule}) and shortens a failing run to the few steps that matter. The
 * stores of the document are the SDK's real ones, the outbox of the typed texts is the module's own, and the server
 * between them is a fake that follows the same rules as the real one.
 *
 * @packageDocumentation
 */

import { Rng } from "../../document/chaos/rng.ts";
import { shrink } from "../../document/chaos/shrink.ts";
import type { ProjectChaos, ProjectChaosOptions, ProjectChaosResult, ProjectChaosStats, ProjectChaosStep } from "./contract.ts";
import { followRow, type FollowRow } from "./texts.ts";
import { PEOPLE, World } from "./world.ts";

/**
 * Writes a failed run as a message.
 *
 * @param seed - the seed
 * @param result - the failed run
 * @returns the message
 */
function describe(seed: number, result: ProjectChaosResult<never>): string {
  const steps = result.steps.map((step, index) => {
    const what = JSON.stringify(step, (key, value: unknown) => (typeof value === "function" ? value.toString() : key === "who" ? PEOPLE[value as number] : value));
    return `  ${String(index + 1).padStart(2)} ${what}`;
  });
  return [`${result.failure?.rule ?? "no failure"}: ${result.failure?.detail ?? ""}`, `seed ${String(seed)}, shortened to ${String(steps.length)} steps:`, ...steps].join("\n");
}

/**
 * Makes the chaos with a server whose rows follow the document in a given way, to prove that a wrong one is found.
 *
 * @remarks
 * Internal to the SDK's own tests; {@link createProjectChaos} is the public way.
 *
 * @typeParam C - the content of the document
 * @param options - the document and the texts
 * @param follow - what becomes of the rows when the document changes
 * @returns the chaos
 */
export function createProjectChaosFollowing<C>(options: ProjectChaosOptions<C>, follow: FollowRow): ProjectChaos<C> {
  const play = async (next: (world: World, index: number) => ProjectChaosStep | null): Promise<ProjectChaosResult<C>> => {
    const world = new World(options as unknown as ProjectChaosOptions<unknown>, follow);
    const steps: ProjectChaosStep[] = [];
    try {
      for (let step = next(world, 0); step !== null && world.failure === null; step = next(world, steps.length)) {
        steps.push(step);
        await world.apply(step);
      }
      if (world.failure === null) {
        await world.rest();
      }
    } catch (error: unknown) {
      world.fail("fault", error instanceof Error ? (error.stack ?? error.message) : String(error));
    } finally {
      world.dispose();
    }
    return { steps: steps as unknown as readonly ProjectChaosStep<C>[], stats: { ...world.stats }, failure: world.failure };
  };
  const replay = (steps: readonly ProjectChaosStep<C>[]): Promise<ProjectChaosResult<C>> => play((_world, index) => (steps[index] as ProjectChaosStep | undefined) ?? null);
  const run = (seed: number): Promise<ProjectChaosResult<C>> => {
    const rng = new Rng(seed);
    const together = options.steps ?? 60;
    const alone = 8 + rng.int(12);
    const who = rng.int(options.people ?? 2);
    // After the chaos of everyone, one person works alone, undoes all of it, and does it again.
    const finale: readonly ProjectChaosStep[] = [{ t: "undoAll", who }, { t: "rest" }, { t: "redoAll", who }];
    return play((world, index) => {
      if (index < together) {
        return world.generate(rng, index + 1, null);
      }
      if (index === together) {
        return { t: "rest" };
      }
      return index <= together + alone ? world.generate(rng, index + 1, who) : (finale[index - together - alone - 1] ?? null);
    });
  };
  const shorten = async (result: ProjectChaosResult<C>): Promise<ProjectChaosResult<C>> => {
    const rule = result.failure?.rule;
    return rule === undefined ? result : replay(await shrink(result.steps, async (steps) => (await replay(steps)).failure?.rule === rule));
  };
  return {
    run,
    replay,
    shorten,
    check: async (seeds) => {
      const total: Record<keyof ProjectChaosStats, number> = { saves: 0, texts: 0, decisions: 0, faults: 0, undone: 0, leftAlone: 0, undoneAll: 0 };
      for (const seed of seeds) {
        const result = await run(seed);
        if (result.failure !== null) {
          throw new Error(describe(seed, (await shorten(result)) as unknown as ProjectChaosResult<never>));
        }
        for (const key of Object.keys(total) as (keyof ProjectChaosStats)[]) {
          total[key] += result.stats[key];
        }
      }
      return total;
    },
  };
}

/**
 * Makes seeded chaos for a document whose texts are rows of another document.
 *
 * @example
 * ```ts
 * import { createProjectChaos, seedRange, seedsTitle } from "@parison/module-sdk/testing";
 *
 * const SEEDS = seedRange(1, 200, 10);
 * const chaos = createProjectChaos({
 *   documentType: SCENE,
 *   initial: { steps: [{ id: "s1", kind: "line" }] },
 *   edit: (scene, random) => ({ ...scene, steps: [...scene.steps, { id: random.id(), kind: "line" }] }),
 *   parts: (scene) => scene.steps.map((step) => step.id),
 *   slots: (scene) => scene.steps.map((step) => `line.${step.id}`),
 *   outbox: (link) => createSceneTexts(link),
 * });
 *
 * test(`people writing one scene lose nothing, ${seedsTitle(SEEDS, 200)}`, async () => {
 *   await chaos.check(SEEDS);
 * });
 * ```
 *
 * @typeParam C - the content of the document
 * @param options - the document and the texts
 * @returns the chaos
 * @category Project chaos
 */
export function createProjectChaos<C>(options: ProjectChaosOptions<C>): ProjectChaos<C> {
  return createProjectChaosFollowing(options, followRow);
}
