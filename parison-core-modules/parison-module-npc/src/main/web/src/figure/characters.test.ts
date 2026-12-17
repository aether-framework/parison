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
 * Tests of what other modules learn of characters: missing, unreadable and out of reach stay apart whatever happens
 * to the documents and the connection, what was read stays while a later read fails, and a figure wears what its
 * character inherits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import test from "node:test";

import { HostProblemError } from "@parison/module-sdk";
import type { AssetBitmap, Loadable, PartsRead, ServiceContext, ServiceDocument } from "@parison/module-sdk";

import type { RigJson } from "../appearance/compose/compose.ts";

import { charactersOf } from "./characters.ts";
import { SpriteCache } from "./model/sprites.ts";
import type { SpriteIo } from "./model/sprites.ts";
import type { CharactersService } from "./types.ts";

/** A stored document and whether this page can read it. */
interface Doc {
  /** Its type's name. */
  readonly type: string;
  /** Its content. */
  content: unknown;
  /** Whether it is of a newer version, which the server refuses to give. */
  newer?: boolean;
}

/** A rig of one frame. */
const RIG = {
  frameWidth: 1, frameHeight: 1, columns: 2, foot: { x: 0, y: 0, width: 1, height: 1 },
  directions: [{ key: "south", name: "South" }],
  animations: [{ key: "idle", name: "Idle", first: 0, frames: 2, durations: [100], directions: ["south"], loop: true }],
  bodyTypes: [], slots: [], parts: [], rules: [], palettes: [],
} as unknown as RigJson;

/**
 * Makes a look drawn from one sheet.
 *
 * @param asset - the sheet
 * @returns the look
 */
const look = (asset: string): unknown => ({ sheet: { rig: { rig: { document: "rig" } }, sheet: { asset }, recolors: {} } });

/**
 * Makes a character with a usual look and a winter coat.
 *
 * @param asset - the sheet of its usual look
 * @returns the content
 */
const dressed = (asset: string): unknown => ({
  key: "c", values: { appearance: { look: look(asset), variants: [{ id: "winter", name: "Winter coat", when: { all: [] }, precedence: 0, weight: 1, look: look("coat") }] } },
});

/** A project with its server, as the service's context reaches it. */
class Project {
  /** The documents by id. */
  readonly documents = new Map<string, Doc>();

  /** The images that are not simply there, by asset. */
  readonly images = new Map<string, Loadable<AssetBitmap>>();

  /** Whether the server is in reach. */
  online = true;

  /** Whether the project's listing is known, so that reads out of reach leave documents out instead of failing. */
  listed = true;

  /** How often every document of a type was read. */
  reads = 0;

  /** The listeners of the documents and the images. */
  readonly listeners = new Set<() => void>();

  /** The bitmaps by asset. */
  private readonly bitmaps = new Map<string, Loadable<AssetBitmap>>();

  /** The service over the project. */
  readonly service: CharactersService;

  constructor() {
    const subscribe = (listener: () => void): (() => void) => {
      this.listeners.add(listener);
      return () => this.listeners.delete(listener);
    };
    const context: ServiceContext = {
      projectId: "p", moduleId: "core.npc", subscribe,
      documents: async (type) => {
        this.reads += 1;
        await Promise.resolve();
        if (!this.online && !this.listed) throw new Error("The documents of project p could not be listed");
        return [...this.documents].flatMap(([id, doc]): ServiceDocument<never>[] => {
          if (!this.online || doc.type !== type.name || doc.newer === true) return [];
          return [{ id, name: id, content: type.options.parse?.(structuredClone(doc.content)) as never }];
        });
      },
      parts: async (_type, id): Promise<PartsRead | null> => {
        await Promise.resolve();
        const doc = this.documents.get(id);
        const problem = !this.online ? new HostProblemError("network", 0, `The parts of document ${id} could not be read`, id)
          : doc === undefined ? null
            : doc.newer === true ? new HostProblemError("data-version", 409, `The parts of document ${id} could not be read`, id)
              : new HostProblemError("rejected", 422, `The parts of document ${id} could not be read`, id);
        if (problem !== null) throw problem;
        return null;
      },
      assets: {
        subscribe, sound: () => ({ state: "missing" }),
        bitmap: (ref) => {
          if (ref === null) return { state: "missing" };
          if (!this.bitmaps.has(ref.asset)) this.bitmaps.set(ref.asset, { state: "ready", value: { bitmap: { name: ref.asset }, revision: 1 } as unknown as AssetBitmap });
          return this.images.get(ref.asset) ?? (this.bitmaps.get(ref.asset) as Loadable<AssetBitmap>);
        },
      },
    };
    const io: SpriteIo<ImageBitmap> = { pixels: () => ({ words: new Uint32Array(2), width: 2 }), render: () => ({}) as HTMLCanvasElement };
    this.service = charactersOf(context, new SpriteCache(), io, 0);
  }

  /** Tells that something changed and waits until everything is read. */
  async settle(): Promise<void> {
    for (const listener of [...this.listeners]) listener();
    await quiet();
  }
}

/** Waits until every answer on its way has come. */
async function quiet(): Promise<void> {
  for (let turn = 0; turn < 4; turn++) await new Promise((resolve) => setImmediate(resolve));
}

/**
 * Makes a project with the rig, one dressed character and a listener.
 *
 * @returns the project
 */
function village(): Project {
  const project = new Project();
  project.documents.set("rig", { type: "rig", content: RIG });
  project.documents.set("mira", { type: "character", content: dressed("body") });
  project.service.subscribe(() => undefined);
  return project;
}

/**
 * Asks for something until the answer no longer loads, as a listener does at every change; one step of a chain of
 * documents is read per question, and no chain here is longer than eight.
 *
 * @param ask - asks
 * @returns the answer
 */
async function answer<T>(ask: () => Loadable<T>): Promise<Loadable<T>> {
  let found = ask();
  for (let turn = 0; turn < 8 && found.state === "loading"; turn++) {
    await quiet();
    found = ask();
  }
  return found;
}

/**
 * Takes the value of a ready answer.
 *
 * @param found - the answer
 * @returns the value
 */
function ready<T>(found: Loadable<T>): T {
  assert.equal(found.state, "ready");
  return (found as Extract<Loadable<T>, { state: "ready" }>).value;
}

test("missing, damaged, newer and out of reach are four answers a caller can tell apart", async () => {
  const project = village();
  project.documents.set("damaged", { type: "character", content: 7 });
  project.documents.set("newer", { type: "character", content: {}, newer: true });
  project.documents.set("odd", { type: "character", content: { key: "odd", values: { appearance: { look: 5, variants: 3 } } } });
  const { service } = project;
  assert.equal(service.figure("mira").state, "loading");
  for (const ask of [(id: string): Loadable<unknown> => service.get(id), (id: string): Loadable<unknown> => service.figure(id)]) {
    assert.equal((await answer(() => ask("mira"))).state, "ready");
    assert.equal((await answer(() => ask("nobody"))).state, "missing");
    assert.equal((await answer(() => ask("damaged"))).state, "unreadable");
    assert.equal((await answer(() => ask("newer"))).state, "unreadable");
  }
  assert.equal((await answer(() => service.figure("odd"))).state, "unreadable");
  project.online = false;
  const lost = await answer(() => service.figure("stranger"));
  assert.equal(lost.state, "failed");
  project.online = true;
  project.documents.set("stranger", { type: "character", content: dressed("body") });
  if (lost.state === "failed") lost.retry();
  assert.equal(service.figure("stranger").state, "loading");
  assert.equal((await answer(() => service.figure("stranger"))).state, "ready");
});

test("a project out of reach is never reported as one without characters", async () => {
  for (const listed of [true, false]) {
    const project = new Project();
    Object.assign(project, { online: false, listed });
    const { service } = project;
    service.subscribe(() => undefined);
    const lost = await answer(service.list);
    assert.equal(lost.state, "failed");
    project.online = true;
    if (lost.state === "failed") lost.retry();
    assert.equal(service.list().state, "loading");
    assert.deepEqual(ready(await answer(service.list)), []);
  }
});

test("an answer is the same object until something changes, also after a change elsewhere in the project", async () => {
  const project = village();
  const { service } = project;
  const figure = await answer(() => service.figure("mira"));
  const list = await answer(service.list);
  await project.settle();
  assert.equal(service.figure("mira"), figure);
  assert.equal(service.list(), list);
  project.documents.set("mira", { type: "character", content: dressed("other") });
  await project.settle();
  assert.notEqual(service.figure("mira"), figure);
});

test("what a figure shows stays while a change to it loads, and gives way to what became of it", async () => {
  const project = village();
  const { service } = project;
  const before = await answer(() => service.figure("mira"));
  for (const [state, shown] of [["loading", "ready"], ["unreadable", "unreadable"], ["failed", "failed"]] as const) {
    project.images.set("body", (state === "failed" ? { state, retry: () => undefined } : { state }) as Loadable<AssetBitmap>);
    await project.settle();
    const now = service.figure("mira");
    assert.equal(now.state, shown);
    if (state === "loading") assert.equal(now, before);
  }
  project.images.set("body", { state: "missing" });
  await project.settle();
  const gone = ready(service.figure("mira"));
  assert.equal(gone.gap, "pictures");
  assert.equal(gone.at({ animation: null, facing: "SOUTH" }, 0).image, null);
});

test("a figure wears what its character inherits, in the outfit asked for", async () => {
  const project = village();
  project.documents.set("guard", { type: "archetype", content: dressed("uniform") });
  project.documents.set("tom", { type: "character", content: { key: "tom", inherits: { archetype: { document: "guard" } } } });
  const { service } = project;
  const usual = ready(await answer(() => service.figure("tom")));
  const winter = ready(await answer(() => service.figure("tom", { outfit: "winter" })));
  const gone = ready(await answer(() => service.figure("tom", { outfit: "summer" })));
  assert.deepEqual([usual.outfit, winter.outfit, gone.outfit], [null, "winter", null]);
  const image = (figure: typeof usual): unknown => figure.at({ animation: null, facing: "SOUTH" }, 0).image;
  assert.notEqual(image(winter), image(usual));
  assert.equal(image(gone), image(usual));
  assert.deepEqual(ready(await answer(() => service.get("tom"))).outfits, [{ id: "winter", name: "Winter coat" }]);
});

test("a look in an archetype that cannot be read is not a character without a look", async () => {
  const project = village();
  project.documents.set("guard", { type: "archetype", content: {}, newer: true });
  project.documents.set("tom", { type: "character", content: { key: "tom", inherits: { archetype: { document: "guard" } } } });
  assert.equal((await answer(() => project.service.figure("tom"))).state, "unreadable");
  project.documents.delete("guard");
  await project.settle();
  assert.equal(ready(project.service.figure("tom")).gap, "look");
  project.documents.delete("rig");
  await project.settle();
  assert.equal(ready(await answer(() => project.service.figure("mira"))).gap, "rig");
});

test("a character names its expressions by the cast and keeps a portrait the cast no longer lists", async () => {
  const project = village();
  project.documents.set("cast", { type: "cast", content: { expressions: [{ id: "happy", key: "happy", name: "Happy" }, { id: "sad", key: "sad", name: "Sad" }] } });
  project.documents.set("ada", { type: "character", content: { key: "ada", values: { portraits: { sad: { asset: "sad" }, old: { asset: "old" } } } } });
  const ada = ready(await answer(() => project.service.get("ada")));
  assert.deepEqual(ada.face, { asset: "sad" });
  assert.deepEqual(ada.expressions, [
    { id: "happy", name: "Happy", portrait: null },
    { id: "sad", name: "Sad", portrait: { asset: "sad" } },
    { id: "old", name: null, portrait: { asset: "old" } },
  ]);
});

test("after the last listener left, the next question reads the documents again", async () => {
  const project = village();
  const stop = project.service.subscribe(() => undefined);
  await answer(project.service.list);
  stop();
  assert.ok(project.listeners.size > 0);
  const quietProject = new Project();
  const leave = quietProject.service.subscribe(() => undefined);
  await answer(quietProject.service.list);
  leave();
  assert.equal(quietProject.listeners.size, 0);
  quietProject.documents.set("new", { type: "character", content: { key: "new" } });
  // The question starts the reads, the cast's after the characters'; what was known answers until they are done.
  for (let turn = 0; turn < 3; turn++) {
    quietProject.service.list();
    await quiet();
  }
  assert.equal(ready(await answer(quietProject.service.list)).length, 1);
  const { reads } = quietProject;
  await answer(quietProject.service.list);
  assert.equal(quietProject.reads, reads);
});

test("whatever happens to the documents and the connection, no answer claims more than is known", async () => {
  for (let seed = 1; seed <= 40; seed++) {
    let state = seed;
    const random = (below: number): number => {
      state = (Math.imul(state, 1103515245) + 12345) >>> 0;
      return (state >>> 16) % below;
    };
    const project = village();
    const ids = ["mira", "a", "b", "c"];
    const said: string[] = [];
    // What the service knew when the server was last in reach.
    let known = new Map<string, string>();
    for (let step = 0; step < 30; step++) {
      const id = ids[random(ids.length)] as string;
      const act = random(7);
      if (act === 0) project.documents.delete(id);
      if (act === 1) project.documents.set(id, { type: "character", content: dressed(`sheet${String(random(3))}`) });
      if (act === 2) project.documents.set(id, { type: "character", content: 7 });
      if (act === 3) project.documents.set(id, { type: "character", content: {}, newer: true });
      if (act === 4) project.online = !project.online;
      if (act === 5) project.listed = !project.listed;
      said.push(`${String(act)}:${id}`);
      await project.settle();
      for (const each of ids) await answer(() => project.service.figure(each));
      const where = `seed ${String(seed)}: ${said.join(" ")}`;
      const truth = new Map(ids.map((each) => {
        const doc = project.documents.get(each);
        return [each, doc === undefined ? "missing" : doc.newer === true || doc.content === 7 ? "unreadable" : "ready"];
      }));
      if (project.online) known = truth;
      for (const each of ids) {
        const found = project.service.figure(each).state;
        assert.equal(found, known.get(each) ?? "failed", `${each} after ${where}`);
      }
      // A list that was ready stays while what a new character needs is read.
      for (let turn = 0; turn < 3; turn++) {
        project.service.list();
        await quiet();
      }
      const list = project.service.list();
      if (project.online) assert.deepEqual(ready(list).map((each) => each.id).sort(), ids.filter((each) => truth.get(each) === "ready").sort(), where);
    }
  }
});
