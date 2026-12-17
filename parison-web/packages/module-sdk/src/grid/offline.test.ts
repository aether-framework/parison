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
 * Tests of the live model over the real live channel client while the connection drops: a stroke painted offline on
 * a layer someone deleted meanwhile is sent after the reconnect, refused, and its cells reach the refusal listeners,
 * nothing is taken back, and nothing is sent again.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { HostBridge } from "../contracts/host.ts";
import type { PartsReadRequest, PartsReadResult } from "../contracts/parts.ts";
import { createLiveChannel, LIVE_TIMING, type LiveSocket, type LiveSocketEvents } from "../host/live.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { GRID_CHUNK_CELLS, encodeGridChunk } from "./chunks.ts";
import { LivePartsModel, SLICE_MS } from "./model.ts";
import type { GridCell } from "./model.ts";

/** A socket the test plays the server of. */
class Socket implements LiveSocket {
  /** The frames sent, parsed. */
  readonly sent: Record<string, unknown>[] = [];
  /** What the socket reports to. */
  readonly events: LiveSocketEvents;

  /**
   * Creates a socket.
   *
   * @param events - what it reports to
   */
  constructor(events: LiveSocketEvents) {
    this.events = events;
  }

  /**
   * Records a frame.
   *
   * @param data - the frame
   */
  send(data: string): void {
    this.sent.push(JSON.parse(data) as Record<string, unknown>);
  }

  /** Records nothing: the test ends connections with {@link Socket.drop}. */
  close(): void {
    // Nothing to do.
  }

  /**
   * Delivers a message from the server.
   *
   * @param message - the message
   */
  receive(message: Record<string, unknown>): void {
    this.events.message(JSON.stringify(message));
  }

  /** Ends the connection from the server's side. */
  drop(): void {
    this.events.close(1006);
  }

  /**
   * Returns the frames of one type.
   *
   * @param type - the type
   * @returns the frames
   */
  frames(type: string): Record<string, unknown>[] {
    return this.sent.filter((frame) => frame["t"] === type);
  }
}

/**
 * Lets promise reactions run.
 */
async function settle(): Promise<void> {
  for (let turn = 0; turn < 20; turn++) {
    await Promise.resolve();
  }
}

/**
 * Builds a model on the live channel client and scripted sockets, with one stored chunk.
 *
 * @returns the model, the sockets, the clock and the toasts
 */
async function rig(): Promise<{ readonly model: LivePartsModel; readonly sockets: Socket[]; readonly clock: ReturnType<typeof createFakeHost>["clock"]; readonly toasts: string[] }> {
  const clock = createFakeHost().clock;
  const sockets: Socket[] = [];
  const toasts: string[] = [];
  const live = createLiveChannel({
    url: () => "ws://parison.test/api/v1/live?csrf=t",
    open: (_url, _protocol, events) => {
      const socket = new Socket(events);
      sockets.push(socket);
      return socket;
    },
    clock,
    random: () => 0.5,
    sessionEnded: () => undefined,
  });
  const chunk = new Uint32Array(GRID_CHUNK_CELLS);
  const bridge = {
    hasMessages: () => true,
    registerMessages: () => undefined,
    translate: (_namespace: string, key: string, values?: Readonly<Record<string, string | number>>) => `${key}${values === undefined ? "" : ` ${JSON.stringify(values)}`}`,
    toast: (toast: { readonly message: string }) => toasts.push(toast.message),
    clock,
    currentUser: () => ({ username: "me", displayName: "Me", administrator: false }),
    readParts: (_project: string, _document: string, request: PartsReadRequest): Promise<PartsReadResult> =>
      Promise.resolve({
        kind: "parts",
        read: { summary: {} as never, dataVersion: 1, head: null, parts: request.keys.map((key) => ({ key, content: { cells: encodeGridChunk(chunk) }, revision: 1, hash: "h" })), absent: [], omitted: [] },
      }),
    live: () => live,
  } as unknown as HostBridge;
  const model = new LivePartsModel(bridge, "p1", "d1");
  const socket = sockets.at(-1) as Socket;
  socket.receive({ t: "welcome", v: 1, connection: "c-me", heartbeatMs: 20_000 });
  socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
  model.wantGrid(Symbol("view"), "tiles", "ground", { x: 0, y: 0, width: 32, height: 32 });
  await settle();
  return { model, sockets, clock, toasts };
}

describe("a stroke painted offline on a layer someone deleted meanwhile", () => {
  for (const resync of [false, true]) {
    test(`is sent after the reconnect${resync ? " that cannot catch up" : ""}, refused, and its cells reach the listeners, nothing taken back`, async () => {
      const { model, sockets, clock, toasts } = await rig();
      const refused: { reason: string; cells: readonly GridCell[] }[] = [];
      model.onRefused((_target, reason, detail) => refused.push({ reason, cells: detail.cells }));
      (sockets.at(-1) as Socket).drop();
      const stroke = model.beginStroke("tiles", "ground", "Painted");
      stroke.paint([[3, 0, 4], [4, 0, 5]]);
      stroke.end();
      await clock.advance(SLICE_MS);
      assert.equal(model.cell("tiles", "ground", 3, 0), 4, "the cells show while offline");
      await clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
      const socket = sockets.at(-1) as Socket;
      socket.receive({ t: "welcome", v: 1, connection: "c-me2", heartbeatMs: 20_000 });
      socket.receive({ t: "subscribed", doc: "d1", epoch: resync ? "e2" : "e1", seq: 0, resync, peers: [] });
      await settle();
      const ops = socket.frames("op");
      assert.equal(ops.length, 1, "the stroke goes out once after the reconnect");
      socket.receive({ t: "nack", doc: "d1", id: ops[0]?.["id"], reason: "unknown-layer" });
      await settle();
      await clock.advance(1000);
      assert.deepEqual(refused, [{ reason: "unknown-layer", cells: [[3, 0, 4], [4, 0, 5]] }]);
      assert.equal(socket.frames("op").length, 1, "nothing is sent to take the stroke back");
      assert.ok(toasts.some((toast) => toast.startsWith("stoppedGone")), toasts.join(" | "));
    });
  }
});
