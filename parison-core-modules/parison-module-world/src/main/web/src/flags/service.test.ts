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
 * Tests that the flags service shows the world's flags with their references, and tells a project without flags from
 * one that is not read yet.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { WorldSettingsJson } from "../api.ts";
import { EMPTY_SETTINGS } from "../model/time.ts";
import { createWorldFlags } from "./service.ts";

/**
 * Waits until pending promise callbacks have run.
 *
 * @returns a promise
 */
async function settle(): Promise<void> {
  for (let round = 0; round < 5; round++) await Promise.resolve();
}

/**
 * Creates a world with one flag.
 *
 * @param key - the flag's key
 * @returns the world
 */
const worldWith = (key: string): WorldSettingsJson => ({ ...EMPTY_SETTINGS, flags: [{ id: "f1", key, description: "The lamp burns", start: false }] });

test("the flags carry the reference a document stores, and follow the world", async () => {
  let documents: unknown[] = [{ id: "w", name: "World", content: worldWith("lamp_lit") }];
  let changed: () => void = () => undefined;
  let heard = 0;
  const flags = createWorldFlags({
    documents: async () => documents as never,
    subscribe: (listener) => {
      changed = listener;
      return () => undefined;
    },
  });
  assert.equal(flags.flags(), null, "nothing is known before the first read");
  const stop = flags.subscribe(() => heard++);
  await settle();
  const first = flags.flags();
  assert.deepEqual(first, [{ ref: { world: { document: "w" }, flag: "f1" }, key: "lamp_lit", description: "The lamp burns", start: false }]);
  documents = [{ id: "w", name: "World", content: { ...worldWith("lamp_lit"), variables: [] } }];
  changed();
  await settle();
  assert.equal(flags.flags(), first, "a change of something else keeps the object and wakes nobody");
  assert.equal(heard, 1);
  documents = [{ id: "w", name: "World", content: worldWith("lamp_burns") }];
  changed();
  await settle();
  assert.equal(flags.flags()?.[0]?.key, "lamp_burns");
  documents = [{ id: "w", name: "World", content: { flags: "broken" } }];
  changed();
  await settle();
  assert.equal(flags.flags()?.[0]?.key, "lamp_burns", "a world that cannot be read takes no flags away");
  documents = [];
  changed();
  await settle();
  assert.deepEqual(flags.flags(), [], "a world that is gone has none");
  assert.equal(heard, 3);
  stop();
});

test("a project without a world has no flags, which is not the same as not knowing", async () => {
  const flags = createWorldFlags({ documents: async () => [], subscribe: () => () => undefined });
  await settle();
  assert.deepEqual(flags.flags(), []);
});
