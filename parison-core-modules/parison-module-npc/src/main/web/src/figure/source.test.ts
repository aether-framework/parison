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
 * Tests that a character of a newer version is told apart from the others, which stay as they were: one that was not
 * read is never shown as missing.
 *
 * @packageDocumentation
 */

import { HostProblemError } from "@parison/module-sdk";
import type { DocumentTypeRef, ServiceContext, ServiceDocument } from "@parison/module-sdk";
import assert from "node:assert/strict";
import test from "node:test";

import { DocumentSource } from "./source.ts";
import type { Parsed } from "./source.ts";

/** A character that can be read. */
const MIRA = "019a0000-0000-7000-8000-00000000a001";

/** A character of a newer version. */
const NEWER = "019a0000-0000-7000-8000-00000000a002";

/** The type the source reads. */
const TYPE = { module: "core.npc", name: "character" } as unknown as DocumentTypeRef<Parsed<string>>;

/**
 * Waits for the source's work to settle.
 *
 * @returns a promise that resolves after a while
 */
const settle = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 20));

/**
 * Makes a context over a project in which a character of a newer version may appear.
 *
 * @param state - whether the newer character is there
 * @returns the context
 */
function project(state: { newer: boolean }): ServiceContext {
  const mira: ServiceDocument<Parsed<string>> = { id: MIRA, name: "Mira", content: { content: "mira" } };
  return {
    documents: () => state.newer
      ? Promise.reject(new HostProblemError("data-version", 409, "newer", NEWER))
      : Promise.resolve([mira]),
    parts: (_type: unknown, id: string) => id === MIRA || state.newer ? Promise.resolve({}) : Promise.resolve(null),
  } as unknown as ServiceContext;
}

test("a character of a newer version is unreadable and the one read before is never shown as missing", async () => {
  const state = { newer: false };
  const source = new DocumentSource<string>(project(state), TYPE, () => undefined, 0);
  source.get(MIRA);
  await settle();
  assert.equal(source.get(MIRA).state, "ready");
  state.newer = true;
  source.refresh();
  await settle();
  assert.equal(source.get(NEWER).state, "unreadable");
  assert.equal(source.get(MIRA).state, "ready");
});

test("a first read that names one unreadable character is not ready and empty for the others", async () => {
  const source = new DocumentSource<string>(project({ newer: true }), TYPE, () => undefined, 0);
  source.get(NEWER);
  await settle();
  assert.equal(source.get(NEWER).state, "unreadable");
  assert.notEqual(source.get(MIRA).state, "missing");
  assert.notEqual(source.list().state, "ready");
});
