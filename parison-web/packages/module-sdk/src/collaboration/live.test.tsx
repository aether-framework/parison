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
 * Tests of the live hooks against the fake host: peers and their states, publishing, the connection's state, and the
 * stream of operations.
 *
 * @packageDocumentation
 */

import { act, cleanup } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import type { LiveAck, LiveStreamEvent, PresenceState } from "../contracts/live.ts";
import type { DocumentViewDefinition } from "../contracts/module.ts";
import type { FakeLivePeer } from "../contracts/testing.ts";
import { defineModule, documentType } from "../define/define.ts";
import { useLiveStatus, useLiveStream, usePresence } from "./live.ts";
import { createFakeHost } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/**
 * Runs a join inside `act`, so the views render the new peer, and hands back the peer.
 *
 * @param run - the join
 * @returns the peer
 */
function join(run: () => FakeLivePeer): FakeLivePeer {
  let peer: FakeLivePeer | null = null;
  act(() => {
    peer = run();
  });
  if (peer === null) {
    throw new Error("The join made no peer");
  }
  return peer;
}

/** A table of rows. */
interface Table {
  /** The row ids. */
  readonly rows: readonly string[];
}

/** Where a person is in the table. */
interface TablePresence extends PresenceState {
  /** The row in focus. */
  readonly cursor?: { readonly row: string };
}

/** The table type. */
const TABLE = documentType<Table>("acme.table", "table");

/** The events the stream heard, across renders. */
const heard: LiveStreamEvent[] = [];

/** The answers to the operations sent. */
const answers: LiveAck[] = [];

/**
 * A table that marks the rows others are on and lets the person move and send.
 *
 * @returns the view
 */
function TableView(): ReactElement {
  const presence = usePresence<TablePresence>();
  const status = useLiveStatus();
  const stream = useLiveStream((event) => heard.push(event));
  const [row, setRow] = useState<string | null>(null);
  return (
    <div>
      <output aria-label="status">{`${status}/${presence.status}/${stream.status}`}</output>
      <output aria-label="people">{presence.people.map((person) => person.displayName).join(",")}</output>
      <output aria-label="participants">
        {presence.people.map((person) => (person.agent === undefined ? person.displayName : `${person.displayName} via ${person.agent.name}`)).join(",")}
      </output>
      <output aria-label="rows">
        {presence.others.map((peer) => `${peer.person.displayName}:${peer.state?.cursor?.row ?? "-"}`).join(",")}
      </output>
      <output aria-label="row">{row ?? ""}</output>
      <button type="button" onClick={() => { setRow("r2"); presence.publish({ cursor: { row: "r2" } }); }}>Row 2</button>
      <button type="button" onClick={() => presence.publish({ cursor: undefined })}>Leave row</button>
      <button type="button" onClick={() => void stream.send("rows.touch", { row: "r2" }).then((ack) => answers.push(ack))}>Touch</button>
    </div>
  );
}

/** The table's view. */
const tableEditor: DocumentViewDefinition<Table> = { id: "table", documentType: TABLE, load: async () => TableView };

/** The table's module. */
const tableModule = defineModule({ id: "acme.table", views: [tableEditor] });

describe("usePresence", () => {
  test("shows the others on the document, and the states of its own module only", async () => {
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: { rows: ["r1", "r2"] }, module: tableModule, host });
    expect(view.getByLabelText("status").textContent).toBe("online/online/online");
    expect(view.getByLabelText("people").textContent).toBe("");
    const ada = join(() => host.live.join({ displayName: "Ada" }, view.documentId, { module: "acme.table", state: { cursor: { row: "r1" } } }));
    act(() => {
      host.live.join({ displayName: "Ben" }, view.documentId, { module: "acme.other", state: { cursor: { row: "r9" } } });
    });
    expect(view.getByLabelText("rows").textContent).toBe("Ada:r1,Ben:-");
    expect(view.getByLabelText("people").textContent).toBe("Ada,Ben");
    act(() => ada.move({ cursor: { row: "r2" } }));
    expect(view.getByLabelText("rows").textContent).toBe("Ada:r2,Ben:-");
    act(() => ada.leave());
    expect(view.getByLabelText("rows").textContent).toBe("Ben:-");
  });

  test("publishes the fields given, clears a field given as undefined, and withdraws on unmount", async () => {
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: { rows: ["r1", "r2"] }, module: tableModule, host });
    await view.user.click(view.getByRole("button", { name: "Row 2" }));
    expect(host.live.published(view.documentId)).toEqual({ module: "acme.table", state: { cursor: { row: "r2" } } });
    await view.user.click(view.getByRole("button", { name: "Leave row" }));
    expect(host.live.published(view.documentId)).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Row 2" }));
    view.unmount();
    expect(host.live.published(view.documentId)).toBeNull();
  });

  test("shows a second tab of the same user as a peer, and empties the peers while offline", async () => {
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: { rows: ["r1"] }, module: tableModule, host });
    const tab = createFakeHost({ peer: host });
    const unsubscribe = join(() => tab.live.join({ displayName: "Ada" }, view.documentId));
    expect(view.getByLabelText("people").textContent).toBe("Ada");
    act(() => host.live.setStatus("offline"));
    expect(view.getByLabelText("status").textContent).toBe("offline/offline/offline");
    expect(view.getByLabelText("people").textContent).toBe("");
    act(() => host.live.setStatus("online"));
    expect(view.getByLabelText("people").textContent).toBe("Ada");
    unsubscribe.leave();
  });
});

describe("usePresence with agents", () => {
  test("lists an agent beside its person, once per participant, and the person's tabs once", async () => {
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: { rows: ["r1"] }, module: tableModule, host });
    const agent = { connectionId: "conn-gardener", name: "Gardener", ownParticipant: false, personId: "user-ada", personName: "Ada" };
    const tab = createFakeHost({ peer: host });
    const ada = join(() => tab.live.join({ displayName: "Ada", id: "user-ada" }, view.documentId));
    const secondTab = join(() => host.live.join({ displayName: "Ada", id: "user-ada" }, view.documentId));
    const gardener = join(() => host.live.join({ displayName: "Ada", id: "user-ada", agent }, view.documentId, { module: "acme.table", state: { cursor: { row: "r1" } } }));
    expect(gardener.person.participant).toBe("conn-gardener");
    expect(view.getByLabelText("participants").textContent).toBe("Ada,Ada via Gardener");
    expect(view.getByLabelText("rows").textContent).toBe("Ada:-,Ada:-,Ada:r1");
    act(() => gardener.leave());
    expect(view.getByLabelText("participants").textContent).toBe("Ada");
    act(() => secondTab.leave());
    ada.leave();
  });
});

describe("useLiveStream", () => {
  test("hears others' operations in order and answers its own, queued while offline", async () => {
    heard.length = 0;
    answers.length = 0;
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: { rows: ["r1"] }, module: tableModule, host });
    const ada = join(() => host.live.join({ displayName: "Ada" }, view.documentId));
    act(() => {
      ada.send("rows.touch", { row: "r1" });
    });
    await view.user.click(view.getByRole("button", { name: "Touch" }));
    expect(answers).toEqual([{ status: "accepted", seq: 2 }]);
    expect(heard.map((event) => (event.type === "op" ? `${event.op.seq}:${event.op.by.displayName}` : event.type))).toEqual(["1:Ada"]);
    act(() => host.live.setStatus("offline"));
    await view.user.click(view.getByRole("button", { name: "Touch" }));
    expect(answers).toHaveLength(1);
    expect(host.live.sent(view.documentId).map((op) => op.seq)).toEqual([2, null]);
    await act(async () => {
      host.live.setStatus("online");
      await Promise.resolve();
    });
    expect(answers).toEqual([{ status: "accepted", seq: 2 }, { status: "accepted", seq: 3 }]);
    host.live.rejectNext("read-only");
    await view.user.click(view.getByRole("button", { name: "Touch" }));
    expect(answers.at(-1)).toEqual({ status: "rejected", reason: "read-only" });
    act(() => host.live.resync(view.documentId));
    expect(heard.at(-1)).toEqual({ type: "resync" });
  });
});
