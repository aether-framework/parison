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
 * Tests that a place the document type calls one value is asked about as a whole when a save of the person's has no
 * answer, instead of being stored as a mix of two people's values.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { test } from "node:test";

import type { DocumentHandle } from "../../contracts/document.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import type { UserReferenceView } from "../../contracts/protocol.ts";
import { documentType } from "../../define/define.ts";
import { createDocumentStoreRegistry } from "../../host/documents.ts";
import { createFakeHost, fakeHostBridge } from "../../testing/fakeHost.ts";
import { REQUEST_TIMEOUT_MS } from "./store.ts";

/** The test document: a place that only makes sense with both coordinates, and a note. */
interface Spot {
  /** The place. */
  readonly to: { readonly x: number; readonly y: number };
  /** A note. */
  readonly note: string;
}

/** The test document type, whose `to` is one value. */
const SPOT = documentType<Spot>("acme.notes", "spot", { isOneValue: (path) => path.length === 1 && path[0] === "to" });

/** Another person. */
const ADA: UserReferenceView = { username: "ada", displayName: "Ada" };

/**
 * Opens the document with a place, makes a save of the person's change to (8, 5) lose its answer, lets the person go on
 * to another place and a colleague save elsewhere, and lets everything come to rest.
 *
 * @param on - the place the person goes on to
 * @returns the handle and what the server holds
 */
async function afterLostAnswer(on: { readonly x: number; readonly y: number }): Promise<{ readonly handle: DocumentHandle<Spot>; readonly stored: Spot }> {
  const host = createFakeHost();
  host.server.add({ id: "d1", module: "acme.notes", type: "spot", content: { to: { x: 5, y: 5 }, note: "a" } });
  const read = host.server.get("d1");
  assert.ok(read !== null);
  const store = createDocumentStoreRegistry(fakeHostBridge(host)).open("project-1", read, SPOT as never);
  await host.clock.advance(0);
  const handle = (): DocumentHandle<Spot> => store.getSnapshot().handle as DocumentHandle<Spot>;
  const release = host.server.hold("save");
  handle().change((spot) => ({ ...spot, to: { x: 8, y: 5 } }));
  void handle().flush();
  await host.clock.advance(REQUEST_TIMEOUT_MS);
  release();
  await host.clock.advance(0);
  handle().change((spot) => ({ ...spot, to: on }));
  host.server.edit("d1", ((spot: Spot) => ({ ...spot, note: "Ada's" })) as (content: unknown) => unknown, ADA);
  await host.clock.advance(REQUEST_TIMEOUT_MS + DOCUMENT_TIMING.retryMaxMs * 4);
  return { handle: handle(), stored: host.server.get("d1")?.content as Spot };
}

test("a place that is one value, moved on after a save lost its answer, keeps the person's place whole, never a mix", async () => {
  const { handle, stored } = await afterLostAnswer({ x: 5, y: 9 });

  assert.deepEqual(stored.to, { x: 5, y: 9 });
  assert.deepEqual(handle.conflicts, []);
});

test("a place that is one value, taken back after a save lost its answer, is asked about whole", async () => {
  const { handle, stored } = await afterLostAnswer({ x: 5, y: 5 });

  assert.deepEqual(handle.conflicts.map((conflict) => conflict.path), [["to"]], "the place, not x");
  assert.deepEqual(stored.to, { x: 8, y: 5 });
});
