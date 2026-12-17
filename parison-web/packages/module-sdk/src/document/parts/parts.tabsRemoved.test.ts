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
 * Tests of two tabs of one person: what the first tab added or moved stays when the second removes the group or object
 * it went into without having seen it.
 *
 * Tab 1 changes something and its save hangs before it reaches the server; tab 2 opens the document; tab 1 is left, or
 * tab 2 takes over; tab 2 removes the group or object and saves; the hanging save goes on.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../../contracts/host.ts";
import { DOCUMENT_TIMING } from "../../contracts/protocol.ts";
import { createFakeHost, FAKE_PROJECT_ID, fakeHostBridge } from "../../testing/fakeHost.ts";
import { PartsStore } from "./parts.ts";

/** A layer or a group. */
interface Layer {
  readonly id: string;
  readonly layers?: readonly Layer[];
}

/** The head. */
interface Head {
  readonly layers: readonly Layer[];
}

/** A part: objects with steps. */
interface Part {
  readonly objects: readonly { readonly id: string; readonly steps: readonly { readonly id: number; readonly text: string }[] }[];
}

/** The document at the start: layer `b` beside group `h`, and an object with a step. */
const START: { readonly head: Head; readonly parts: Record<string, Part> } = {
  head: { layers: [{ id: "a" }, { id: "g", layers: [{ id: "b" }, { id: "h", layers: [{ id: "c" }] }] }] },
  parts: { "objects/1": { objects: [{ id: "o1", steps: [{ id: 1, text: "Hello" }] }, { id: "o2", steps: [] }] } },
};

/**
 * Plays the script.
 *
 * @param gives - how tab 1 gives up writing
 * @param first - what tab 1 does
 * @param second - what tab 2 does
 * @returns the stored document and what is listed as set aside at the next open, as JSON text
 */
async function played(gives: "leave" | "takeOver", first: (store: PartsStore<Head, Part>) => boolean, second: (store: PartsStore<Head, Part>) => boolean): Promise<string> {
  const hostOne = createFakeHost();
  const hostTwo = createFakeHost({ peer: hostOne });
  hostOne.server.add({ id: "board", module: "acme.board", type: "board", content: START, parted: true, version: 3 });
  const real = fakeHostBridge(hostOne);
  let release: () => void = () => undefined;
  const held = new Promise<void>((resolve) => {
    release = resolve;
  });
  let isFirst = true;
  const bridge: HostBridge = {
    ...real,
    savePartChanges: async (...request) => {
      if (isFirst) {
        isFirst = false;
        await held;
      }
      return real.savePartChanges(...request);
    },
  };
  const advance = async (ms: number): Promise<void> => {
    await hostOne.clock.advance(ms);
    if (hostTwo.clock !== hostOne.clock) {
      await hostTwo.clock.advance(ms);
    }
  };
  const one = new PartsStore<Head, Part>(bridge, FAKE_PROJECT_ID, "board");
  await advance(0);
  one.want(Symbol("one"), ["objects/1"]);
  await advance(0);
  assert.equal(first(one), true);
  const saving = one.flush();
  await advance(0);
  const two = new PartsStore<Head, Part>(fakeHostBridge(hostTwo), FAKE_PROJECT_ID, "board");
  const opened = two.setReading(true);
  await advance(0);
  two.want(Symbol("two"), ["objects/1"]);
  await advance(0);
  await opened;
  const givingUp = gives === "leave" ? one.close() : one.setReading(true);
  await advance(0);
  const taking = two.setReading(false);
  await advance(0);
  await taking;
  assert.equal(second(two), true);
  await advance(DOCUMENT_TIMING.quietMs + 100);
  release();
  await advance(DOCUMENT_TIMING.retryMaxMs);
  await Promise.all([saving, givingUp]);
  for (let round = 0; round < 6; round++) {
    await advance(DOCUMENT_TIMING.retryMaxMs);
  }
  await two.close();
  await one.close();
  // What was set aside is listed wherever the person opens the document next.
  const later = new PartsStore<Head, Part>(fakeHostBridge(createFakeHost({ peer: hostOne })), FAKE_PROJECT_ID, "board");
  await advance(0);
  await later.started;
  await advance(DOCUMENT_TIMING.retryMaxMs);
  const text = JSON.stringify([hostOne.server.get("board")?.content, later.getSnapshot().conflicts]);
  await later.close();
  return text;
}

/**
 * Changes what group `h` holds and what lies beside it.
 *
 * @param head - the head
 * @param beside - the layers beside `h` in `g`
 * @param inside - the layers in `h`, or `null` without `h`
 * @returns the new head
 */
function withLayers(head: Head, beside: readonly Layer[], inside: readonly Layer[] | null): Head {
  return { ...head, layers: [{ id: "a" }, { id: "g", layers: [...beside, ...(inside === null ? [] : [{ id: "h", layers: inside }])] }] };
}

for (const gives of ["leave", "takeOver"] as const) {
  describe(`removed in a second tab while the save of the first hangs (${gives === "leave" ? "the first is left" : "the second takes over"})`, () => {
    const removeGroup = (store: PartsStore<Head, Part>): boolean => store.editHead((head) => withLayers(head, [{ id: "b" }], null));

    test("a layer added to the group is kept or listed", async () => {
      const text = await played(gives, (store) => store.editHead((head) => withLayers(head, [{ id: "b" }], [{ id: "c" }, { id: "new" }])), removeGroup);
      assert.match(text, /"id":"new"/);
    });

    test("a layer moved into the group stays, since the second tab showed it outside", async () => {
      const text = await played(gives, (store) => store.editHead((head) => withLayers(head, [], [{ id: "c" }, { id: "b" }])), removeGroup);
      assert.match(text, /"id":"b"/);
    });

    test("a step added to the object is kept or listed", async () => {
      const text = await played(
        gives,
        (store) =>
          store.editPart("objects/1", (part) => ({
            objects: (part?.objects ?? []).map((each) => (each.id === "o1" ? { ...each, steps: [...each.steps, { id: 2, text: "new step" }] } : each)),
          })),
        (store) => store.editPart("objects/1", (part) => ({ objects: (part?.objects ?? []).filter(({ id }) => id !== "o1") })),
      );
      assert.match(text, /new step/);
    });
  });
}
