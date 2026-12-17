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
 * Tests of the shell's contribution registry with a map editor sketch and a cast module.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { ModuleUiDefinition } from "@parison/module-sdk";

import type { ModuleInfo } from "../../api/types.ts";
import type { LoadedModule, ModuleSource } from "./loader.ts";
import { createProjectContributions, enabledModules, type EnabledModule } from "./registry.ts";

/** The map editor's definition: it opens the object types slot. */
const TILEMAP: ModuleUiDefinition = Object.freeze({ id: "acme.tilemap", views: [], slots: [{ id: "acme.tilemap/object-types@1" }] });

/** The cast module's definition: it contributes a spawn point to the map editor and a place to the shell. */
const NPC: ModuleUiDefinition = Object.freeze({
  id: "acme.npc",
  views: [],
  contributions: [
    { slot: "acme.tilemap/object-types@1", id: "spawn-point", value: "spawn" },
    { slot: "shell/places@1", id: "cast", value: "cast" },
  ],
});

/**
 * Builds the server's info of a module with a UI.
 *
 * @param id - the module id
 * @param displayName - its name
 * @param ui - whether it has a UI
 * @returns the info
 */
function info(id: string, displayName: string, ui = true): ModuleInfo {
  return {
    file: `${id}.jar`,
    state: "ACTIVE",
    id,
    version: "1.0.0",
    displayName,
    problems: [],
    icon: null,
    documents: [],
    warnings: [],
    ui: ui ? { entry: `/modules/${id}/1.0.0-a/entry.js`, styles: [], sdk: "0.1.0", development: false, documents: {} } : null,
    sha256: null,
    installedAt: null,
  };
}

/**
 * Builds an enabled module.
 *
 * @param module - the server's info
 * @returns the module with its source
 */
function enabled(module: ModuleInfo): EnabledModule {
  return { info: module, source: enabledModules({ modules: [module.id ?? ""] }, [module], new Map())[0]?.source ?? null };
}

/**
 * A loader whose loads the test settles by hand.
 *
 * @param definitions - the definitions by module id
 * @returns the loader, the sources it was asked for, and functions that settle a module's load
 */
function manualLoader(definitions: Readonly<Record<string, ModuleUiDefinition>>): {
  readonly load: (source: ModuleSource) => Promise<LoadedModule>;
  readonly asked: string[];
  readonly resolve: (id: string) => Promise<void>;
  readonly reject: (id: string, error: Error) => Promise<void>;
} {
  const pending = new Map<string, { resolve: (module: LoadedModule) => void; reject: (error: Error) => void; source: ModuleSource }>();
  const asked: string[] = [];
  const settled = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));
  return {
    asked,
    load(source) {
      asked.push(source.id);
      return new Promise((resolve, reject) => pending.set(source.id, { resolve, reject, source }));
    },
    async resolve(id) {
      const entry = pending.get(id);
      const definition = definitions[id];
      assert.ok(entry !== undefined && definition !== undefined, `nothing loads ${id}`);
      entry.resolve({ source: entry.source, definition, documentView: 1 });
      await settled();
    },
    async reject(id, error) {
      pending.get(id)?.reject(error);
      await settled();
    },
  };
}

describe("createProjectContributions", () => {
  it("loads every enabled module at once and resolves in either load order", async () => {
    for (const first of ["acme.tilemap", "acme.npc"]) {
      const loader = manualLoader({ "acme.tilemap": TILEMAP, "acme.npc": NPC });
      const registry = createProjectContributions({ load: loader.load });
      registry.open("p1", [enabled(info("acme.tilemap", "Maps")), enabled(info("acme.npc", "Cast"))]);
      assert.deepEqual(loader.asked, ["acme.tilemap", "acme.npc"]);
      assert.equal(registry.slots.snapshot().settled, false);
      await loader.resolve(first);
      assert.deepEqual(registry.slots.snapshot().contributions("acme.tilemap/object-types@1"), []);
      await loader.resolve(first === "acme.tilemap" ? "acme.npc" : "acme.tilemap");
      const snapshot = registry.slots.snapshot();
      assert.equal(snapshot.settled, true);
      assert.deepEqual(snapshot.contributions("acme.tilemap/object-types@1").map((entry) => entry.key), ["acme.npc:spawn-point"]);
      assert.deepEqual(snapshot.contributions("shell/places@1").map((entry) => entry.key), ["acme.npc:cast"]);
      assert.equal(snapshot.projectId, "p1");
    }
  });

  it("contributes nothing from a module the project has not enabled, and drops one turned off at once", async () => {
    const loader = manualLoader({ "acme.tilemap": TILEMAP, "acme.npc": NPC });
    const registry = createProjectContributions({ load: loader.load });
    const installed = [info("acme.tilemap", "Maps"), info("acme.npc", "Cast")];
    registry.open("p1", enabledModules({ modules: ["acme.tilemap"] }, installed, new Map()));
    await loader.resolve("acme.tilemap");
    assert.deepEqual(loader.asked, ["acme.tilemap"]);
    assert.equal(registry.slots.snapshot().presence("acme.npc"), null);

    registry.open("p1", enabledModules({ modules: ["acme.tilemap", "acme.npc"] }, installed, new Map()));
    await loader.resolve("acme.npc");
    assert.equal(registry.slots.snapshot().contributions("acme.tilemap/object-types@1").length, 1);

    registry.open("p1", enabledModules({ modules: ["acme.tilemap"] }, installed, new Map()));
    assert.deepEqual(registry.slots.snapshot().contributions("acme.tilemap/object-types@1"), []);
    assert.equal(registry.slots.snapshot().presence("acme.tilemap")?.displayName, "Maps");
  });

  it("keeps a loaded module's contributions without a gap when the project is opened again", async () => {
    const loader = manualLoader({ "acme.tilemap": TILEMAP, "acme.npc": NPC });
    const registry = createProjectContributions({ load: loader.load });
    const modules = [enabled(info("acme.tilemap", "Maps")), enabled(info("acme.npc", "Cast"))];
    registry.open("p1", modules);
    await loader.resolve("acme.tilemap");
    await loader.resolve("acme.npc");
    const before = registry.slots.snapshot();
    registry.open("p1", modules);
    assert.equal(registry.slots.snapshot(), before);
    registry.open("p2", modules);
    assert.deepEqual(loader.asked, ["acme.tilemap", "acme.npc"]);
    assert.equal(registry.slots.snapshot().contributions("acme.tilemap/object-types@1").length, 1);
    assert.equal(registry.slots.snapshot().projectId, "p2");
  });

  it("leaves a module whose entry failed out, reports it, and ignores a load that finishes after the project closed", async () => {
    const loader = manualLoader({ "acme.tilemap": TILEMAP, "acme.npc": NPC });
    const registry = createProjectContributions({ load: loader.load });
    registry.open("p1", [enabled(info("acme.tilemap", "Maps")), enabled(info("acme.npc", "Cast"))]);
    await loader.resolve("acme.tilemap");
    const error = new Error("unreachable");
    await loader.reject("acme.npc", error);
    assert.deepEqual(registry.slots.snapshot().failedModules, [{ id: "acme.npc", error }]);
    assert.deepEqual(registry.slots.snapshot().contributions("acme.tilemap/object-types@1"), []);

    const late = manualLoader({ "acme.npc": NPC });
    const other = createProjectContributions({ load: late.load });
    other.open("p1", [enabled(info("acme.npc", "Cast"))]);
    other.close();
    await late.resolve("acme.npc");
    assert.equal(other.slots.snapshot().projectId, null);
    assert.equal(other.slots.snapshot().presence("acme.npc"), null);
  });

  it("makes a module without a UI present without loading anything", () => {
    const loader = manualLoader({});
    const registry = createProjectContributions({ load: loader.load });
    registry.open("p1", [enabled(info("acme.audio", "Audio", false))]);
    assert.deepEqual(loader.asked, []);
    assert.equal(registry.slots.snapshot().presence("acme.audio")?.displayName, "Audio");
    assert.equal(registry.slots.snapshot().settled, true);
  });

  it("tells its listeners when a contribution is switched off", async () => {
    const loader = manualLoader({ "acme.tilemap": TILEMAP, "acme.npc": NPC });
    let now = 0;
    const failures: string[] = [];
    const registry = createProjectContributions({ load: loader.load, now: () => now, onFailure: (failure) => failures.push(failure.key) });
    const switched: string[] = [];
    const stop = registry.subscribeSwitchedOff((failure) => switched.push(`${failure.module} ${failure.slot}`));
    registry.open("p1", [enabled(info("acme.tilemap", "Maps")), enabled(info("acme.npc", "Cast"))]);
    await loader.resolve("acme.tilemap");
    await loader.resolve("acme.npc");
    const [spawn] = registry.slots.snapshot().contributions("acme.tilemap/object-types@1");
    assert.ok(spawn !== undefined);
    for (let index = 0; index < 5; index++) {
      registry.slots.report(spawn, new Error("cell"));
      now += 1_000;
    }
    stop();
    assert.deepEqual(switched, ["acme.npc acme.tilemap/object-types@1"]);
    assert.equal(failures.length, 5);
  });
});

describe("enabledModules", () => {
  it("lists the project's modules in its order, without the ones that are not installed", () => {
    const installed = [info("acme.tilemap", "Maps"), info("acme.npc", "Cast")];
    const modules = enabledModules({ modules: ["acme.npc", "acme.gone", "acme.tilemap"] }, installed, new Map());
    assert.deepEqual(modules.map((module) => [module.info.id, module.source?.entry]), [
      ["acme.npc", "/modules/acme.npc/1.0.0-a/entry.js"],
      ["acme.tilemap", "/modules/acme.tilemap/1.0.0-a/entry.js"],
    ]);
  });

  it("takes a development override instead of the jar's UI", () => {
    const modules = enabledModules({ modules: ["acme.npc"] }, [info("acme.npc", "Cast")], new Map([
      ["acme.npc", { id: "acme.npc", entry: "http://localhost:5331/src/index.ts", sdk: "0.1.0" }],
    ]));
    assert.equal(modules[0]?.source?.entry, "http://localhost:5331/src/index.ts");
    assert.equal(modules[0]?.source?.development, true);
  });
});
