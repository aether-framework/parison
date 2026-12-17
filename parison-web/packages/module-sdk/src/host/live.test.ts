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
 * Tests of the live channel client against scripted sockets and the fake host's clock: connecting, presence, the
 * reconnect with its catch-up, heartbeats and the limits.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { describe, test } from "node:test";

import type { LiveAck, LiveCommentChange, LiveStream, LiveStreamEvent } from "../contracts/live.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { createLiveChannel, LIVE_PROTOCOL, LIVE_TIMING, liveUrl, type LiveChannel, type LiveSocket, type LiveSocketEvents } from "./live.ts";

/**
 * A socket the test plays the server of.
 */
class ScriptedSocket implements LiveSocket {
  /** The frames the client sent, parsed. */
  readonly sent: Record<string, unknown>[] = [];
  /** The close the client asked for, or `null`. */
  closedWith: { readonly code: number | undefined; readonly reason: string | undefined } | null = null;
  /** What the socket reports to. */
  readonly events: LiveSocketEvents;

  /** The address it was opened with. */
  readonly url: string;
  /** The subprotocol asked for. */
  readonly protocol: string;

  /**
   * Creates a socket.
   *
   * @param url - the address it was opened with
   * @param protocol - the subprotocol asked for
   * @param events - what the socket reports to
   */
  constructor(url: string, protocol: string, events: LiveSocketEvents) {
    this.url = url;
    this.protocol = protocol;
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

  /**
   * Records the close.
   *
   * @param code - the code
   * @param reason - the reason
   */
  close(code?: number, reason?: string): void {
    this.closedWith = { code, reason };
  }

  /**
   * Delivers a message from the server.
   *
   * @param message - the message
   */
  receive(message: Record<string, unknown>): void {
    this.events.message(JSON.stringify(message));
  }

  /**
   * Ends the connection from the server's side.
   *
   * @param code - the close code
   */
  drop(code = 1006): void {
    this.events.close(code);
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
 * A channel with its sockets and clock.
 */
interface Rig {
  /** The channel. */
  readonly live: LiveChannel;
  /** Every socket opened, in order. */
  readonly sockets: ScriptedSocket[];
  /** The clock. */
  readonly clock: ReturnType<typeof createFakeHost>["clock"];
  /** How often the session was reported ended. */
  readonly ended: { count: number };
}

/**
 * Creates a channel over scripted sockets.
 *
 * @param admission - what the admission check answers, or absent for a channel that never asks
 * @param accessChanged - hears what the server says the person may do with a document, or absent
 * @param suggestionsChanged - hears where the server says suggestions changed, or absent
 * @returns the rig
 */
function rig(
  admission?: () => Promise<number | null>,
  accessChanged?: (projectId: string, documentId: string, access: "read" | "change") => void,
  suggestionsChanged?: (projectId: string, documentId: string | null) => void,
): Rig {
  const clock = createFakeHost().clock;
  const sockets: ScriptedSocket[] = [];
  const ended = { count: 0 };
  const live = createLiveChannel({
    url: () => "ws://parison.test/api/v1/live?csrf=t",
    open: (url, protocol, events) => {
      const socket = new ScriptedSocket(url, protocol, events);
      sockets.push(socket);
      return socket;
    },
    clock,
    random: () => 0.5,
    sessionEnded: () => {
      ended.count += 1;
    },
    ...(admission === undefined ? {} : { admission }),
    ...(accessChanged === undefined ? {} : { accessChanged }),
    ...(suggestionsChanged === undefined ? {} : { suggestionsChanged }),
  });
  return { live, sockets, clock, ended };
}

/**
 * Returns the last socket of a rig.
 *
 * @param setup - the rig
 * @returns the socket
 */
function last(setup: Rig): ScriptedSocket {
  const socket = setup.sockets.at(-1);
  assert.ok(socket !== undefined, "a socket was opened");
  return socket;
}

/** A person as the server names them. */
const ADA = { id: "u-ada", username: "ada", displayName: "Ada" };

/** Another person. */
const BEN = { id: "u-ben", username: "ben", displayName: "Ben" };

/**
 * Welcomes the client on a socket.
 *
 * @param socket - the socket
 */
function welcome(socket: ScriptedSocket): void {
  socket.receive({ t: "welcome", v: 1, connection: "c-me", heartbeatMs: 20_000 });
}

describe("connecting", () => {
  test("opens with the first subscription, asks for the protocol and subscribes after the welcome", () => {
    const setup = rig();
    assert.equal(setup.live.status(), "idle");
    assert.equal(setup.sockets.length, 0);
    const statuses: string[] = [];
    setup.live.subscribeStatus(() => statuses.push(setup.live.status()));
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    assert.equal(socket.protocol, LIVE_PROTOCOL);
    assert.equal(setup.live.status(), "connecting");
    assert.deepEqual(socket.sent, [], "nothing is sent before the welcome");
    welcome(socket);
    assert.equal(setup.live.status(), "online");
    assert.deepEqual(socket.frames("sub"), [{ t: "sub", project: "p1", doc: "d1" }]);
    assert.deepEqual(statuses, ["connecting", "online"]);
  });

  test("subscribes a document and watches a project opened while online, once each", () => {
    const setup = rig();
    setup.live.subscribePeople("p1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    assert.deepEqual(socket.frames("watch"), [{ t: "watch", project: "p1" }]);
    setup.live.subscribePeers("p1", "d1", () => undefined);
    setup.live.subscribePeers("p1", "d1", () => undefined);
    assert.equal(socket.frames("sub").length, 1);
  });

  test("closes a while after the last subscription ended, and goes idle", async () => {
    const setup = rig();
    const stop = setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    stop();
    assert.deepEqual(socket.frames("unsub"), [{ t: "unsub", doc: "d1" }]);
    await setup.clock.advance(LIVE_TIMING.lingerMs - 1);
    assert.equal(socket.closedWith, null, "the connection lingers");
    await setup.clock.advance(1);
    assert.deepEqual(socket.closedWith, { code: 1000, reason: "idle" });
    assert.equal(setup.live.status(), "idle");
  });

  test("builds the address from the page and the token", () => {
    assert.equal(liveUrl({ protocol: "https:", host: "parison.example" }, "a b"), "wss://parison.example/api/v1/live?csrf=a%20b");
    assert.equal(liveUrl({ protocol: "http:", host: "localhost:5173" }, "t"), "ws://localhost:5173/api/v1/live?csrf=t");
    assert.equal(liveUrl({ protocol: "http:", host: "localhost" }, null), null);
    assert.equal(liveUrl({ protocol: "http:", host: "localhost" }, ""), null);
  });
});

describe("comments", () => {
  test("holds the document open, hands each change on, and asks for a fresh read after a reconnect", async () => {
    const setup = rig();
    const heard: (LiveCommentChange | null)[] = [];
    const stop = setup.live.subscribeComments?.("p1", "d1", (change) => heard.push(change));
    const socket = last(setup);
    welcome(socket);
    assert.equal(socket.frames("sub").length, 1);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket.receive({ t: "comments", doc: "d1", thread: "t1", change: "replied", by: ADA });
    socket.receive({ t: "comments", doc: "d2", thread: "t9", change: "created", by: ADA });
    socket.receive({ t: "comments", doc: "d1", thread: "t1" });
    assert.deepEqual(heard, [null, { thread: "t1", change: "replied", by: ADA }]);

    socket.drop();
    await setup.clock.advance(1_000);
    assert.equal(setup.sockets.length, 2, "it reconnected");
    const again = last(setup);
    welcome(again);
    again.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.deepEqual(heard.at(-1), null);
    stop?.();
    assert.equal(again.frames("unsub").length, 1);
  });
});

describe("changes outside the channel", () => {
  test("holds the document open, hears each resync, and asks for a fresh read after every subscription", async () => {
    const setup = rig();
    let heard = 0;
    const stop = setup.live.subscribeChanges?.("p1", "d1", () => {
      heard += 1;
    });
    const socket = last(setup);
    welcome(socket);
    assert.equal(socket.frames("sub").length, 1);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.equal(heard, 1, "a save before the subscription stood is read too");
    socket.receive({ t: "resync", doc: "d1", seq: 1 });
    socket.receive({ t: "resync", doc: "d2", seq: 1 });
    socket.receive({ t: "resync", doc: "d1", seq: 1 });
    assert.equal(heard, 2, "another document's and an old resync are not this document's");

    socket.drop();
    await setup.clock.advance(1_000);
    const again = last(setup);
    welcome(again);
    again.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 1, resync: false, peers: [] });
    assert.equal(heard, 3);
    stop?.();
    assert.equal(again.frames("unsub").length, 1);
  });
});

describe("comments before the first subscription", () => {
  test("asks for a fresh read once the first subscription stands, so nothing written before it is lost", () => {
    const setup = rig();
    const heard: (LiveCommentChange | null)[] = [];
    const stop = setup.live.subscribeComments?.("p1", "d1", (change) => heard.push(change));
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.deepEqual(heard, [null]);
    stop?.();
  });
});

describe("presence", () => {
  test("shows the server's peers sorted by name, and the same array until they change", () => {
    const setup = rig();
    let calls = 0;
    setup.live.subscribePeers("p1", "d1", () => {
      calls += 1;
    });
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 4, resync: false, peers: [] });
    assert.deepEqual(setup.live.peers("p1", "d1"), []);
    socket.receive({
      t: "presence",
      doc: "d1",
      peers: [
        { connection: "c2", person: BEN, states: { "core.translation": { cursor: { row: "r2" } } } },
        { connection: "c1", person: ADA, states: {} },
        { connection: "broken" },
      ],
      left: [],
    });
    const peers = setup.live.peers("p1", "d1");
    assert.deepEqual(peers.map((peer) => peer.person.displayName), ["Ada", "Ben"]);
    assert.deepEqual(peers[1]?.states, { "core.translation": { cursor: { row: "r2" } } });
    assert.equal(setup.live.peers("p1", "d1"), peers);
    assert.equal(calls, 2);
  });

  test("applies what changed: updated peers replace their entry, and those that left go", () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({
      t: "subscribed",
      doc: "d1",
      epoch: "e1",
      seq: 0,
      resync: false,
      peers: [{ connection: "c1", person: ADA, states: {} }, { connection: "c2", person: BEN, states: {} }],
    });
    socket.receive({ t: "presence", doc: "d1", peers: [{ connection: "c1", person: ADA, states: { m: { cursor: 3 } } }], left: [] });
    assert.deepEqual(setup.live.peers("p1", "d1").map((peer) => [peer.connection, peer.states]), [["c1", { m: { cursor: 3 } }], ["c2", {}]]);
    socket.receive({ t: "presence", doc: "d1", peers: [], left: ["c1"] });
    assert.deepEqual(setup.live.peers("p1", "d1").map((peer) => peer.connection), ["c2"]);
  });

  test("keeps each module's presence apart, and withdrawing one leaves the other", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    setup.live.publish("p1", "d1", "core.translation", { cursor: 1 });
    setup.live.publish("p1", "d1", "acme.map", { cursor: 2 });
    setup.live.publish("p1", "d1", "acme.map", null);
    await setup.clock.advance(LIVE_TIMING.presenceMs);
    assert.deepEqual(socket.frames("presence").map((frame) => [frame["module"], frame["state"]]), [
      ["core.translation", { cursor: 1 }],
      ["acme.map", { cursor: 2 }],
      ["acme.map", null],
    ]);
    socket.drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const again = last(setup);
    welcome(again);
    again.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.deepEqual(again.frames("presence").map((frame) => frame["module"]), ["core.translation"], "only the module still published");
  });

  test("sends presence at most every 50 ms per document, and always the last state", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    setup.live.publish("p1", "d1", "core.translation", { cursor: { row: "r0" } });
    assert.equal(socket.frames("presence").length, 0, "nothing goes before the subscription is confirmed");
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.deepEqual(socket.frames("presence"), [{ t: "presence", doc: "d1", module: "core.translation", state: { cursor: { row: "r0" } } }]);
    setup.live.publish("p1", "d1", "core.translation", { cursor: { row: "r1" } });
    setup.live.publish("p1", "d1", "core.translation", { cursor: { row: "r2" } });
    assert.equal(socket.frames("presence").length, 1);
    await setup.clock.advance(LIVE_TIMING.presenceMs);
    assert.deepEqual(socket.frames("presence").map((frame) => frame["state"]), [{ cursor: { row: "r0" } }, { cursor: { row: "r2" } }]);
    setup.live.publish("p1", "d1", "core.translation", null);
    await setup.clock.advance(LIVE_TIMING.presenceMs);
    assert.equal(socket.frames("presence").at(-1)?.["state"], null);
  });

  test("refuses a state over 4 KiB", () => {
    const setup = rig();
    assert.throws(() => setup.live.publish("p1", "d1", "m", { cursor: "x".repeat(LIVE_TIMING.presenceBytes) }), RangeError);
    setup.live.publish("p1", "d1", "m", { cursor: "x".repeat(LIVE_TIMING.presenceBytes - 20) });
  });

  test("follows who else has which document of a project open", () => {
    const setup = rig();
    let calls = 0;
    setup.live.subscribePeople("p1", () => {
      calls += 1;
    });
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "overview", project: "p1", documents: [{ doc: "d1", people: [BEN, ADA] }, { doc: "d2", people: [] }] });
    assert.deepEqual([...setup.live.people("p1").entries()], [["d1", [ADA, BEN]]]);
    assert.equal(calls, 1);
    socket.receive({ t: "refused", project: "p1", reason: "not-found" });
    assert.equal(setup.live.people("p1").size, 0);
  });
});

describe("operations", () => {
  test("are acknowledged with their sequence number, and others' operations reach the stream in order", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => events.push(event));
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 2, resync: false, peers: [] });
    const answer = stream.send("cells.set", { x: 1 });
    const [frame] = socket.frames("op");
    assert.equal(frame?.["kind"], "cells.set");
    assert.deepEqual(frame?.["data"], { x: 1 });
    socket.receive({ t: "op", doc: "d1", seq: 3, id: "other-1", kind: "cells.set", data: { x: 2 }, by: ADA });
    socket.receive({ t: "ack", doc: "d1", id: frame?.["id"], seq: 4 });
    assert.deepEqual(await answer, { status: "accepted", seq: 4 });
    socket.receive({ t: "op", doc: "d1", seq: 4, id: "dup", kind: "cells.set", data: null, by: ADA });
    assert.deepEqual(events, [{ type: "op", op: { seq: 3, id: "other-1", kind: "cells.set", data: { x: 2 }, by: ADA } }]);
  });

  test("are rejected with the server's reason, and refuse an invalid kind or a content over the limit", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const answer = stream.send("cells.set", 1);
    socket.receive({ t: "nack", doc: "d1", id: socket.frames("op")[0]?.["id"], reason: "read-only" });
    assert.deepEqual(await answer, { status: "rejected", reason: "read-only" });
    assert.throws(() => stream.send("Cells", 1), RangeError);
    assert.throws(() => stream.send("", 1), RangeError);
    assert.deepEqual(await stream.send("cells.set", "x".repeat(LIVE_TIMING.opBytes)), { status: "rejected", reason: "too-large" });
  });

  test("end with the stream: waiting ones are rejected as closed", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const answer = stream.send("cells.set", 1);
    stream.close();
    stream.close();
    assert.deepEqual(await answer, { status: "rejected", reason: "closed" });
    assert.deepEqual(await stream.send("cells.set", 1), { status: "rejected", reason: "closed" });
  });

  test("go out again in order under the next run after a busy answer, few at once, and are not refused", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const answers = Array.from({ length: 40 }, (_, at) => stream.send("cells.set", at, `op-${String(at)}`));
    const first = socket.frames("op");
    assert.equal(first.length, LIVE_TIMING.opsOnWay, "the others wait for an answer");
    socket.receive({ t: "ack", doc: "d1", id: "op-0", seq: 1 });
    for (const frame of socket.frames("op").slice(1)) {
      await setup.clock.advance(LIVE_TIMING.busyMs.at(-1) ?? 0);
      assert.equal(socket.frames("op").length, first.length + 1, "nothing goes out before the whole run is answered");
      socket.receive({ t: "nack", doc: "d1", id: frame["id"], reason: "busy" });
    }
    await setup.clock.advance((LIVE_TIMING.busyMs[0] ?? 0) - 1);
    assert.equal(socket.frames("op").length, first.length + 1, "a pause goes by first");
    await setup.clock.advance(1);
    const again = socket.frames("op").slice(first.length + 1);
    assert.deepEqual(again.map((frame) => frame["id"]), ["op-1", "op-2", "op-3", "op-4"]);
    assert.ok(again.every((frame) => frame["run"] === Number(first[0]?.["run"]) + 1));
    for (let at = 1; at < 40; at++) {
      socket.receive({ t: "ack", doc: "d1", id: `op-${String(at)}`, seq: at + 1 });
    }
    assert.deepEqual((await Promise.all(answers)).map((ack) => ack.status), Array.from({ length: 40 }, () => "accepted"));
  });

  test("say that saving waits once the server was busy for a while, until everything is saved", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const told: boolean[] = [];
    const stop = setup.live.subscribeSavingWaits(() => told.push(setup.live.savingWaits("d1")));
    const answers = [stream.send("cells.set", 1, "op-1"), stream.send("cells.set", 2, "op-2")];
    const refuse = (): void => {
      for (const id of ["op-1", "op-2"]) {
        socket.receive({ t: "nack", doc: "d1", id, reason: "busy" });
      }
    };
    refuse();
    await setup.clock.advance(LIVE_TIMING.busyMs[0] ?? 0);
    socket.receive({ t: "ack", doc: "d1", id: "op-1", seq: 1 });
    socket.receive({ t: "ack", doc: "d1", id: "op-2", seq: 2 });
    await setup.clock.advance(LIVE_TIMING.savingWaitsMs * 2);
    assert.deepEqual(told, [], "a short wait is not worth a word");
    answers.push(stream.send("cells.set", 1, "op-1"), stream.send("cells.set", 2, "op-2"));
    refuse();
    await setup.clock.advance(LIVE_TIMING.savingWaitsMs - 1);
    assert.equal(setup.live.savingWaits("d1"), false);
    await setup.clock.advance(1);
    assert.equal(setup.live.savingWaits("d1"), true);
    assert.equal(setup.live.savingWaits("d2"), false, "another document saves");
    refuse();
    await setup.clock.advance(LIVE_TIMING.busyMs.at(-1) ?? 0);
    socket.receive({ t: "ack", doc: "d1", id: "op-1", seq: 3 });
    assert.equal(setup.live.savingWaits("d1"), true, "one still waits");
    socket.receive({ t: "ack", doc: "d1", id: "op-2", seq: 4 });
    assert.deepEqual(told, [true, false]);
    assert.ok((await Promise.all(answers)).every((ack) => ack.status === "accepted"));
    stop();
  });

  test("stop saying that saving waits when the document closes", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    void stream.send("cells.set", 1, "op-1");
    socket.receive({ t: "nack", doc: "d1", id: "op-1", reason: "busy" });
    await setup.clock.advance(LIVE_TIMING.savingWaitsMs);
    let told = 0;
    setup.live.subscribeSavingWaits(() => {
      told += 1;
    });
    assert.equal(setup.live.savingWaits("d1"), true);
    stream.close();
    assert.equal(setup.live.savingWaits("d1"), false);
    assert.equal(told, 1);
  });

  test("say at once that saving still waits when the document is opened again and the server is still busy", async () => {
    const setup = rig();
    const open = (id: string): ReturnType<typeof setup.live.openStream> => {
      const stream = setup.live.openStream("p1", "d1", () => undefined);
      if (id === "op-1") {
        welcome(last(setup));
      }
      last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
      void stream.send("cells.set", 1, id);
      return stream;
    };
    const first = open("op-1");
    last(setup).receive({ t: "nack", doc: "d1", id: "op-1", reason: "busy" });
    await setup.clock.advance(LIVE_TIMING.savingWaitsMs);
    first.close();
    const again = open("op-2");
    assert.equal(setup.live.savingWaits("d1"), false, "the server may take it now");
    last(setup).receive({ t: "nack", doc: "d1", id: "op-2", reason: "busy" });
    assert.equal(setup.live.savingWaits("d1"), true);
    await setup.clock.advance(LIVE_TIMING.busyMs[0] ?? 0);
    last(setup).receive({ t: "ack", doc: "d1", id: "op-2", seq: 1 });
    assert.equal(setup.live.savingWaits("d1"), false);
    again.close();
    open("op-3");
    last(setup).receive({ t: "nack", doc: "d1", id: "op-3", reason: "busy" });
    assert.equal(setup.live.savingWaits("d1"), false, "everything was saved in between, so a short wait is not worth a word");
  });

  test("stop saying that saving waits when the server refuses the document", async () => {
    for (const waited of [LIVE_TIMING.savingWaitsMs, 1]) {
      const setup = rig();
      const stream = setup.live.openStream("p1", "d1", () => undefined);
      const socket = last(setup);
      welcome(socket);
      socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
      void stream.send("cells.set", 1, "op-1");
      socket.receive({ t: "nack", doc: "d1", id: "op-1", reason: "busy" });
      await setup.clock.advance(waited);
      assert.equal(setup.live.savingWaits("d1"), waited === LIVE_TIMING.savingWaitsMs);
      socket.receive({ t: "refused", doc: "d1" });
      assert.equal(setup.live.savingWaits("d1"), false);
      await setup.clock.advance(LIVE_TIMING.savingWaitsMs * 2);
      assert.equal(setup.live.savingWaits("d1"), false, "nothing waits any more");
    }
  });

  test("on a refused document end the stream and reject what waits", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => events.push(event));
    const socket = last(setup);
    welcome(socket);
    const answer = stream.send("cells.set", 1);
    socket.receive({ t: "refused", doc: "d1", reason: "not-found" });
    assert.deepEqual(await answer, { status: "rejected", reason: "not-found" });
    assert.deepEqual(events, [{ type: "refused" }]);
    assert.deepEqual(await stream.send("cells.set", 1), { status: "rejected", reason: "not-found" });
  });
});

describe("a dropped connection", () => {
  test("goes offline, reconnects with growing waits, subscribes again from the last sequence and catches up", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    let peersSeen = 0;
    setup.live.subscribePeers("p1", "d1", () => {
      peersSeen = setup.live.peers("p1", "d1").length;
    });
    const stream = setup.live.openStream("p1", "d1", (event) => events.push(event));
    let socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 5, resync: false, peers: [{ connection: "c1", person: ADA, module: null, state: null }] });
    assert.equal(peersSeen, 1);
    setup.live.publish("p1", "d1", "m", { cursor: 1 });
    socket.drop();
    assert.equal(setup.live.status(), "offline");
    assert.equal(peersSeen, 0, "peers are not current while offline");
    const queued = stream.send("cells.set", { x: 9 });
    assert.equal(socket.frames("op").length, 0);

    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    assert.equal(setup.sockets.length, 2, "the first attempt waits half a second");
    last(setup).drop();
    await setup.clock.advance((LIVE_TIMING.backoffMs[1] ?? 0) - 1);
    assert.equal(setup.sockets.length, 2, "the second attempt waits longer");
    await setup.clock.advance(1);
    socket = last(setup);
    assert.equal(setup.sockets.length, 3);

    welcome(socket);
    assert.equal(setup.live.status(), "online");
    assert.deepEqual(socket.frames("sub"), [{ t: "sub", project: "p1", doc: "d1", since: 5, epoch: "e1" }]);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 7, resync: false, peers: [] });
    const resent = socket.frames("op");
    assert.equal(resent.length, 1, "the queued operation is sent after the subscription");
    assert.equal(resent[0]?.["late"], true, "and says that it waited without a connection");
    assert.deepEqual(socket.frames("presence").map((frame) => frame["state"]), [{ cursor: 1 }], "presence is published again");
    socket.receive({ t: "op", doc: "d1", seq: 6, id: "other-6", kind: "cells.set", data: 6, by: BEN });
    socket.receive({ t: "op", doc: "d1", seq: 7, id: resent[0]?.["id"], kind: "cells.set", data: { x: 9 }, by: ADA });
    assert.deepEqual(await queued, { status: "accepted", seq: 7 }, "an own operation in the catch-up answers it");
    socket.receive({ t: "ack", doc: "d1", id: resent[0]?.["id"], seq: 7 });
    assert.deepEqual(events.map((event) => (event.type === "op" ? event.op.seq : event.type)), [6]);
  });

  test("marks what waited or was on its way as late, and nothing sent while it stands unless the sender says so", () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    let socket = last(setup);
    welcome(socket);
    void stream.send("grid.set", { cells: [0, 0, 1] }, "before");
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    void stream.send("grid.set", { cells: [0, 0, 2] }, "live");
    void stream.send("grid.set", { cells: [0, 0, 3] }, "kept", { late: true });
    const lates = (): (readonly [unknown, unknown])[] => socket.frames("op").map((frame) => [frame["id"], frame["late"]] as const);
    assert.deepEqual(lates().slice(-2), [["live", undefined], ["kept", true]]);
    socket.drop();
    return setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0).then(() => {
      socket = last(setup);
      welcome(socket);
      socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
      assert.ok(lates().some(([id, late]) => id === "live" && late === true), "an answer lost with the connection makes it late");
      assert.ok(lates().every(([, late]) => late === true));
    });
  });

  test("hand on a sequenced resync with its keys, a notice for this person, and the data of an acknowledgment", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => events.push(event));
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 2, resync: false, peers: [] });
    socket.receive({ t: "resync", doc: "d1", seq: 3, keys: ["tiles/ground/0,0", "@head"] });
    socket.receive({ t: "resync", doc: "d1", seq: 3 });
    socket.receive({ t: "resync", doc: "d1", seq: 4 });
    socket.receive({ t: "notice", doc: "d1", kind: "grid.set", data: { cells: 2 }, by: ADA });
    const answer = stream.send("objects.create", { id: "x" });
    const [frame] = socket.frames("op");
    socket.receive({ t: "ack", doc: "d1", id: frame?.["id"], seq: 5, data: { object: { x: 1 } } });
    assert.deepEqual(await answer, { status: "accepted", seq: 5, data: { object: { x: 1 } } });
    assert.deepEqual(events, [
      { type: "resync", keys: ["tiles/ground/0,0", "@head"] },
      { type: "resync" },
      { type: "notice", kind: "grid.set", data: { cells: 2 }, by: ADA },
    ]);
    socket.drop(1001);
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    welcome(last(setup));
    assert.deepEqual(last(setup).frames("sub")[0], { t: "sub", project: "p1", doc: "d1", since: 5, epoch: "e1" });
  });

  test("tells the streams to read again when the server cannot catch up", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    setup.live.openStream("p1", "d1", (event) => events.push(event));
    let socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 5, resync: false, peers: [] });
    socket.drop(1001);
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e2", seq: 1, resync: true, peers: [] });
    assert.deepEqual(events, [{ type: "resync" }]);
    socket.drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[1] ?? 0);
    welcome(last(setup));
    assert.deepEqual(last(setup).frames("sub")[0], { t: "sub", project: "p1", doc: "d1", since: 1, epoch: "e2" });
  });

  test("rejects operations that waited two minutes without a connection", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).drop();
    const answers: LiveAck[] = [];
    void stream.send("cells.set", 1).then((ack) => answers.push(ack));
    await setup.clock.advance(LIVE_TIMING.offlineLimitMs);
    assert.deepEqual(answers, [{ status: "rejected", reason: "offline" }]);
  });

  test("after the session ended stops reconnecting until woken", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).drop(4401);
    assert.equal(setup.ended.count, 1);
    await setup.clock.advance(60_000);
    assert.equal(setup.sockets.length, 1, "no reconnect after the session ended");
    setup.live.wake();
    assert.equal(setup.sockets.length, 2);
  });

  test("is noticed by the heartbeat when the server stays silent", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    await setup.clock.advance(20_000);
    assert.deepEqual(socket.frames("ping"), [{ t: "ping" }]);
    await setup.clock.advance(20_000);
    assert.deepEqual(socket.closedWith, { code: 4408, reason: "no heartbeat" });
    assert.equal(setup.live.status(), "offline");
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    assert.equal(setup.sockets.length, 2);
  });

  test("keeps the heartbeat quiet while the server answers", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    for (let beat = 0; beat < 5; beat += 1) {
      await setup.clock.advance(20_000);
      socket.receive({ t: "pong" });
    }
    assert.equal(socket.closedWith, null);
    assert.equal(socket.frames("ping").length, 5);
  });

  test("dispose closes for good and rejects what waits", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    const answer = stream.send("cells.set", 1);
    setup.live.dispose();
    setup.live.dispose();
    assert.deepEqual(await answer, { status: "rejected", reason: "closed" });
    assert.deepEqual(socket.closedWith, { code: 1000, reason: "closed" });
    assert.equal(setup.live.status(), "idle");
    await setup.clock.advance(60_000);
    assert.equal(setup.sockets.length, 1);
  });
});

describe("reconnecting without a storm", () => {
  test("a connection closed right after its welcome does not start the waits over", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    for (let round = 0; round < 3; round += 1) {
      welcome(last(setup));
      last(setup).drop(4503);
      const before = setup.sockets.length;
      const wait = LIVE_TIMING.backoffMs[round] ?? 0;
      await setup.clock.advance(wait - 1);
      assert.equal(setup.sockets.length, before, `round ${round} waits ${wait} ms`);
      await setup.clock.advance(1);
      assert.equal(setup.sockets.length, before + 1);
    }
  });

  test("a connection that stayed up starts the waits over", async () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    welcome(last(setup));
    await setup.clock.advance(LIVE_TIMING.healthyMs);
    last(setup).receive({ t: "pong" });
    last(setup).drop();
    const before = setup.sockets.length;
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    assert.equal(setup.sockets.length, before + 1, "the first wait again");
  });
});

describe("operations whose answer was lost", () => {
  test("are never sent again after a resync, and settle as unknown", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => events.push(event));
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const lost = stream.send("cells.set", { x: 1 });
    assert.equal(last(setup).frames("op").length, 1, "it reached the server");
    last(setup).drop();
    const queued = stream.send("cells.set", { x: 2 });
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e2", seq: 0, resync: true, peers: [] });
    assert.deepEqual(await lost, { status: "unknown" });
    assert.deepEqual(events, [{ type: "resync" }]);
    const sent = socket.frames("op");
    assert.equal(sent.length, 1, "only the operation that never reached the server goes out");
    assert.deepEqual(sent[0]?.["data"], { x: 2 });
    socket.receive({ t: "ack", doc: "d1", id: sent[0]?.["id"], seq: 1 });
    assert.deepEqual(await queued, { status: "accepted", seq: 1 });
  });

  test("are sent again after a resync where the caller named the id, before what never went out, and tell a repeat", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const lost = stream.send("grid.set", { x: 1 }, "kept-id");
    assert.equal(last(setup).frames("op")[0]?.["id"], "kept-id");
    last(setup).drop();
    void stream.send("grid.set", { x: 2 }, "next-id");
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e2", seq: 0, resync: true, peers: [] });
    assert.deepEqual(socket.frames("op").map((frame) => frame["id"]), ["kept-id", "next-id"]);
    socket.receive({ t: "ack", doc: "d1", id: "kept-id", seq: 0, data: { was: [] }, repeated: true });
    assert.deepEqual(await lost, { status: "accepted", seq: 0, data: { was: [] }, repeated: true });
  });

  test("keep the id the caller named when they are sent anew after two minutes offline", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const lost = stream.send("grid.set", 1, "kept-id");
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.offlineLimitMs);
    assert.deepEqual(await lost, { status: "unknown" });
    void stream.send("grid.set", 1, "kept-id");
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.deepEqual(socket.frames("op").map((frame) => frame["id"]), ["kept-id"], "once, under its id");
  });

  test("are sent again with the same id when the server catches the client up", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 3, resync: false, peers: [] });
    const lost = stream.send("cells.set", 1);
    const id = last(setup).frames("op")[0]?.["id"];
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const socket = last(setup);
    welcome(socket);
    assert.deepEqual(socket.frames("sub")[0], { t: "sub", project: "p1", doc: "d1", since: 3, epoch: "e1" });
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 4, resync: false, peers: [] });
    assert.equal(socket.frames("op")[0]?.["id"], id, "the server answers a repeated id with its first answer");
    socket.receive({ t: "ack", doc: "d1", id, seq: 4 });
    assert.deepEqual(await lost, { status: "accepted", seq: 4 });
  });

  test("learn what their lost answer had said from the catch-up, before what others did later", async () => {
    const setup = rig();
    const seen: string[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => seen.push(event.type));
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 3, resync: false, peers: [] });
    const answers: LiveAck[] = [];
    void stream.send("cells.set", 1).then((ack) => answers.push(ack));
    const id = last(setup).frames("op")[0]?.["id"];
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const socket = last(setup);
    welcome(socket);
    const by = { id: "a1", username: "ada", displayName: "Ada" };
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 5, resync: false, peers: [] });
    socket.receive({ t: "op", doc: "d1", seq: 4, id, kind: "cells.set", data: 1, by, echo: { kept: [1, 2] } });
    await setup.clock.advance(0);
    assert.deepEqual(answers, [{ status: "accepted", seq: 4, data: { kept: [1, 2] } }]);
    assert.deepEqual(seen, []);
    socket.receive({ t: "op", doc: "d1", seq: 5, id: "b1", kind: "cells.set", data: 2, by });
    socket.receive({ t: "ack", doc: "d1", id, seq: 4, data: { kept: [1, 2] } });
    assert.deepEqual(seen, ["op"]);
    assert.equal(answers.length, 1);
  });

  for (const leaves of [false, true]) {
    test(`all go out after busy answers when the document was ${leaves ? "left and opened again during the pause" : "open all the time"}`, async () => {
      const setup = rig();
      setup.live.subscribePeople("p1", () => undefined);
      const open = (): LiveStream => setup.live.openStream("p1", "d1", () => undefined);
      let stream = open();
      const socket = last(setup);
      welcome(socket);
      const subscribed = (): void => socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
      subscribed();
      let answered = 0;
      let seq = 0;
      const answer = (busy: boolean): void => {
        const frames = socket.frames("op").slice(answered);
        answered += frames.length;
        for (const { id } of frames) {
          seq += busy ? 0 : 1;
          socket.receive(busy ? { t: "nack", doc: "d1", id, reason: "busy" } : { t: "ack", doc: "d1", id, seq });
        }
      };
      const willing = async (): Promise<void> => {
        for (let turn = 0; turn < 100; turn += 1) {
          await setup.clock.advance(100);
          answer(false);
        }
      };
      void stream.send("cells.set", 0, "before");
      answer(true);
      if (leaves) {
        stream.close();
        await setup.clock.advance(100);
        stream = open();
        subscribed();
      }
      const accepted: string[] = [];
      const send = (id: string): void => void stream.send("cells.set", 0, id).then((ack) => ack.status === "accepted" && accepted.push(id));
      ["a", "b", "c"].forEach(send);
      answer(true);
      await willing();
      assert.deepEqual(accepted, ["a", "b", "c"]);
      send("d");
      answer(true);
      ["e", "f"].forEach(send);
      await willing();
      assert.deepEqual(accepted, ["a", "b", "c", "d", "e", "f"], "nothing stays behind in silence");
    });
  }

  for (const paused of [false, true]) {
    test(`are all handed over in order when the document is left at once${paused ? " during a busy pause" : ""}`, async () => {
      const setup = rig();
      const stream = setup.live.openStream("p1", "d1", () => undefined);
      const socket = last(setup);
      welcome(socket);
      socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
      const ids = Array.from({ length: 100 }, (_, index) => `undo-${String(index)}`);
      const answers = ids.map((id) => stream.send("objects.move", 0, id));
      if (paused) {
        for (const { id } of socket.frames("op")) {
          socket.receive({ t: "nack", doc: "d1", id, reason: "busy" });
        }
      }
      const busyRun = socket.frames("op")[0]?.["run"];
      stream.close();
      const handed = socket.frames("op").filter((frame) => !paused || frame["run"] !== busyRun);
      assert.deepEqual(handed.map((frame) => frame["id"]), ids);
      assert.equal(socket.sent.at(-1)?.["t"], "unsub", "before the document is left");
      assert.ok((await Promise.all(answers)).every(({ status }) => status === "unknown"), "nobody claims that they did not land");
    });
  }

  test("wait for the answer to the repeat when the catch-up says that it no longer knows it", async () => {
    const setup = rig();
    const seen: string[] = [];
    const stream = setup.live.openStream("p1", "d1", (event) => seen.push(event.type === "op" ? event.op.id : event.type));
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 3, resync: false, peers: [] });
    const answers: LiveAck[] = [];
    void stream.send("cells.set", 1).then((ack) => answers.push(ack));
    const id = last(setup).frames("op")[0]?.["id"];
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    const socket = last(setup);
    welcome(socket);
    const by = { id: "a1", username: "ada", displayName: "Ada" };
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 5, resync: false, peers: [] });
    socket.receive({ t: "op", doc: "d1", seq: 4, id, kind: "cells.set", data: 1, by, again: true });
    socket.receive({ t: "op", doc: "d1", seq: 5, id: "b1", kind: "cells.set", data: 2, by });
    await setup.clock.advance(0);
    assert.deepEqual(answers, [], "its answer is still to come");
    assert.deepEqual(seen, [id, "b1"], "what it did is shown in its place");
    assert.deepEqual(socket.frames("op").map((frame) => frame["id"]), [id], "it was sent again");
    socket.receive({ t: "ack", doc: "d1", id, seq: 4, repeated: true, data: { kept: [1, 2] } });
    await setup.clock.advance(0);
    assert.deepEqual(answers, [{ status: "accepted", seq: 4, data: { kept: [1, 2] }, repeated: true }]);
  });

  test("after two minutes without a connection are unknown, while unsent ones are rejected", async () => {
    const setup = rig();
    const stream = setup.live.openStream("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    const answers: LiveAck[] = [];
    void stream.send("cells.set", 1).then((ack) => answers.push(ack));
    last(setup).drop();
    void stream.send("cells.set", 2).then((ack) => answers.push(ack));
    await setup.clock.advance(LIVE_TIMING.offlineLimitMs);
    assert.deepEqual(answers, [{ status: "unknown" }, { status: "rejected", reason: "offline" }]);
  });
});

describe("a refused handshake", () => {
  test("after failing twice asks whether the session ended, and ends it on 401", async () => {
    let asked = 0;
    const setup = rig(async () => {
      asked += 1;
      return 401;
    });
    setup.live.subscribePeers("p1", "d1", () => undefined);
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    assert.equal(asked, 0, "one failure is not enough");
    last(setup).drop();
    await setup.clock.advance(0);
    assert.equal(asked, 1);
    assert.equal(setup.ended.count, 1);
    await setup.clock.advance(60_000);
    assert.equal(setup.sockets.length, 2, "no more attempts");
  });

  test("stops on 403 until woken, and goes on waiting on 429", async () => {
    let answer: number | null = 403;
    const setup = rig(async () => answer);
    setup.live.subscribePeers("p1", "d1", () => undefined);
    last(setup).drop();
    await setup.clock.advance(LIVE_TIMING.backoffMs[0] ?? 0);
    last(setup).drop();
    await setup.clock.advance(60_000);
    assert.equal(setup.sockets.length, 2, "403 stops the channel");
    assert.equal(setup.ended.count, 0);
    answer = 429;
    setup.live.wake();
    assert.equal(setup.sockets.length, 3);
    last(setup).drop();
    await setup.clock.advance(15_000);
    last(setup).drop();
    await setup.clock.advance(20_000);
    assert.ok(setup.sockets.length >= 5, "429 keeps trying with waits");
    assert.equal(setup.ended.count, 0);
  });

  test("after a session-ended close reconnects at once while the browser is still signed in", async () => {
    const setup = rig(async () => 204);
    setup.live.subscribePeers("p1", "d1", () => undefined);
    welcome(last(setup));
    last(setup).drop(4401);
    await setup.clock.advance(0);
    assert.equal(setup.sockets.length, 2);
    assert.equal(setup.ended.count, 0);
  });
});

/** Ada's agent, as the server names it on every message. */
const ADAS_AGENT = {
  ...ADA,
  participant: "conn-gardener",
  agent: { connectionId: "conn-gardener", name: "Gardener", ownParticipant: false, personId: "u-ada", personName: "Ada" },
};

describe("agents", () => {
  test("an agent is read as a participant of its own beside its person, never as her tab", async () => {
    const setup = rig();
    const events: LiveStreamEvent[] = [];
    setup.live.openStream("p1", "d1", (event) => events.push(event));
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket.receive({
      t: "presence",
      doc: "d1",
      peers: [
        { connection: "c-ada", person: ADA, states: {} },
        { connection: "c-agent", person: ADAS_AGENT, states: {} },
      ],
      left: [],
    });
    const peers = setup.live.peers("p1", "d1");
    assert.equal(peers.length, 2);
    const agent = peers.find((peer) => peer.connection === "c-agent");
    assert.equal(agent?.person.participant, "conn-gardener");
    assert.deepEqual(agent?.person.agent, ADAS_AGENT.agent);
    assert.equal(peers.find((peer) => peer.connection === "c-ada")?.person.participant, undefined);

    socket.receive({ t: "op", doc: "d1", seq: 1, id: "g-1", kind: "grid.set", data: { x: 1 }, by: ADAS_AGENT });
    socket.receive({ t: "notice", doc: "d1", kind: "grid.set", data: { cells: 1 }, by: ADAS_AGENT });
    assert.equal(events.length, 2);
    const [op, notice] = events;
    assert.equal(op?.type === "op" ? op.op.by.agent?.name : null, "Gardener");
    assert.equal(notice?.type === "notice" ? notice.by.participant : null, "conn-gardener");
  });

  test("a participant whose agent does not match it is malformed and dropped", () => {
    const setup = rig();
    setup.live.subscribePeers("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket.receive({
      t: "presence",
      doc: "d1",
      peers: [
        { connection: "c1", person: { ...ADA, participant: "conn-x" }, states: {} },
        { connection: "c2", person: { ...ADA, agent: ADAS_AGENT.agent }, states: {} },
        { connection: "c3", person: { ...ADAS_AGENT, participant: "conn-other" }, states: {} },
        { connection: "c4", person: { ...ADAS_AGENT, id: "u-ben" }, states: {} },
        { connection: "c5", person: { ...ADAS_AGENT, agent: { ...ADAS_AGENT.agent, ownParticipant: "yes" } }, states: {} },
      ],
      left: [],
    });
    assert.deepEqual(setup.live.peers("p1", "d1"), []);
  });

  test("the server's word on access reaches the document's streams and the shell, with the project", () => {
    const told: string[] = [];
    const events: LiveStreamEvent[] = [];
    const setup = rig(undefined, (projectId, documentId, access) => told.push(`${projectId}/${documentId}=${access}`));
    setup.live.openStream("p1", "d1", (event) => events.push(event));
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket.receive({ t: "access", doc: "d1", access: "read" });
    socket.receive({ t: "access", doc: "d1", access: "change" });
    socket.receive({ t: "access", doc: "d1", access: "owner" });
    socket.receive({ t: "access", doc: "d-unknown", access: "read" });
    assert.deepEqual(told, ["p1/d1=read", "p1/d1=change"]);
    assert.deepEqual(events, [{ type: "access", access: "read" }, { type: "access", access: "change" }]);
  });

  test("without a listener the access message is ignored", () => {
    const setup = rig();
    setup.live.openStream("p1", "d1", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    assert.doesNotThrow(() => socket.receive({ t: "access", doc: "d1", access: "read" }));
  });
});

describe("suggestions", () => {
  test("a document's and a watched project's suggestion messages reach the shell, a creation without a document", () => {
    const told: string[] = [];
    const setup = rig(undefined, undefined, (projectId, documentId) => told.push(`${projectId}/${documentId ?? "-"}`));
    setup.live.openStream("p1", "d1", () => undefined);
    setup.live.subscribePeople("p2", () => undefined);
    const socket = last(setup);
    welcome(socket);
    socket.receive({ t: "subscribed", doc: "d1", epoch: "e1", seq: 0, resync: false, peers: [] });
    socket.receive({ t: "suggestions", project: "p1", doc: "d1" });
    // A document nobody here subscribed, announced to the watcher of its project.
    socket.receive({ t: "suggestions", project: "p2", doc: "d9" });
    socket.receive({ t: "suggestions", project: "p2" });
    // Without a project the document's own subscription names it.
    socket.receive({ t: "suggestions", doc: "d1" });
    // Neither a project nor a known document: nothing to tell.
    socket.receive({ t: "suggestions", doc: "d-unknown" });
    assert.deepEqual(told, ["p1/d1", "p2/d9", "p2/-", "p1/d1"]);
  });

  test("before the welcome and without a listener the message is ignored", () => {
    const told: string[] = [];
    const setup = rig(undefined, undefined, (projectId) => told.push(projectId));
    setup.live.subscribePeople("p1", () => undefined);
    const socket = last(setup);
    socket.receive({ t: "suggestions", project: "p1" });
    assert.deepEqual(told, []);
    const quiet = rig();
    quiet.live.subscribePeople("p1", () => undefined);
    welcome(last(quiet));
    assert.doesNotThrow(() => last(quiet).receive({ t: "suggestions", project: "p1", doc: "d1" }));
  });
});
