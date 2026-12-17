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
 * Tests of `useComments` against the fake host: typed anchors, live changes of others, the person's own actions, the
 * role, refusals, and a host without comments.
 *
 * @packageDocumentation
 */

import { cleanup, waitFor } from "@testing-library/react";
import { useState, type ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";

import { useComments, type CommentAnchorType, type CommentsView } from "./comments.ts";
import type { CommentThreadData, HostComments } from "../contracts/comments.ts";
import { documentType } from "../define/define.ts";
import { createFakeHost, fakeHostBridge } from "../testing/fakeHost.ts";
import { renderView } from "../testing/renderView.ts";

afterEach(() => {
  cleanup();
});

/** The test module's document type. */
const QUEST = documentType<{ readonly title: string }>("acme.quest", "quest");

/** The test anchor: a step of a quest. */
const STEP: CommentAnchorType = { type: "acme.quest:step", version: 2 };

/** The anchor's data. */
interface Step {
  /** The step's key. */
  readonly step: string;
}

/** The document the views show. */
const DOCUMENT = "document-1";

/**
 * Renders a view that shows the comments and hands them out.
 *
 * @param host - the fake host
 * @returns the rendered view and a getter of the latest comments
 */
async function show(host: ReturnType<typeof createFakeHost>): Promise<{ readonly latest: () => CommentsView<Step>; readonly text: () => string }> {
  let latest: CommentsView<Step> | null = null;
  /**
   * Shows the threads as text.
   *
   * @returns the line
   */
  function Threads(): ReactElement {
    const comments = useComments<Step>(DOCUMENT, { anchor: STEP });
    latest = comments;
    const lines = comments.threads.map((thread) => `${thread.resolved ? "done" : "open"}:${thread.anchor?.step ?? "-"}:${thread.comments.map((comment) => comment.body).join("+")}`);
    return <output aria-label="threads">{`${comments.status}|${String(comments.canComment)}|${lines.join(",")}`}</output>;
  }
  const view = await renderView(Threads, { content: { title: "" }, host, documentType: QUEST });
  return {
    latest: () => {
      if (latest === null) {
        throw new Error("not rendered");
      }
      return latest;
    },
    text: () => view.getByLabelText("threads").textContent ?? "",
  };
}


/** A host answer held back until the test lets it go. */
interface Held<T> {
  /** Lets the answer arrive. */
  readonly release: () => void;
  /** The answer, read when the request was made. */
  readonly answer: Promise<T>;
}

/**
 * Wraps the fake host's comments so the answers of some requests arrive only when the test lets them, each read at
 * the moment of its request, as a slow connection answers with what the server had then.
 *
 * @param host - the fake host
 * @returns the requests held so far, by kind
 */
function holdAnswers(host: ReturnType<typeof createFakeHost>): { readonly threads: Held<CommentThreadData | null>[]; readonly creates: Held<CommentThreadData>[]; readonly writes: Held<CommentThreadData>[] } {
  const bridge = fakeHostBridge(host);
  const original = (bridge.comments as () => HostComments)();
  const held = { threads: [] as Held<CommentThreadData | null>[], creates: [] as Held<CommentThreadData>[], writes: [] as Held<CommentThreadData>[] };
  /**
   * Holds an answer.
   *
   * @param read - reads the answer now
   * @param into - where the held answer goes
   * @returns the answer once released
   */
  function hold<T>(read: Promise<T>, into: Held<T>[]): Promise<T> {
    let release = (): void => undefined;
    const gate = new Promise<void>((resolve) => {
      release = resolve;
    });
    // A copy of what the host had then: the fake host's own objects may change afterwards.
    const answer = read.then((value) => JSON.parse(JSON.stringify(value)) as T).then(async (value) => {
      await gate;
      return value;
    });
    into.push({ release, answer });
    return answer;
  }
  const wrapped: HostComments = {
    ...original,
    list: (...args) => original.list(...args),
    subscribe: (...args) => original.subscribe(...args),
    attach: (...args) => original.attach(...args),
    reply: (...args) => original.reply(...args),
    setResolved: (...args) => hold(original.setResolved(...args), held.writes),
    edit: (...args) => original.edit(...args),
    remove: (...args) => original.remove(...args),
    thread: (...args) => hold(original.thread(...args), held.threads),
    create: (...args) => hold(original.create(...args), held.creates),
  };
  Object.defineProperty(bridge, "comments", { value: () => wrapped });
  return held;
}

describe("useComments", () => {
  test("reads threads with their typed anchors, open ones first, and follows changes of others live", async () => {
    const host = createFakeHost();
    const aiko = { username: "aiko", displayName: "Aiko" };
    host.comments.post(DOCUMENT, aiko, { body: "Too long", anchor: { $payload: STEP.type, version: 2, data: { step: "s1" } } });
    host.comments.post(DOCUMENT, aiko, { body: "Old", anchor: { $payload: STEP.type, version: 1, data: { key: "s0" } } });
    const view = await show(host);

    await waitFor(() => expect(view.text()).toBe("ready|true|open:s1:Too long,open:-:Old"));
    const first = view.latest().threads[0];
    expect(view.latest().threads[1]?.storedAnchor?.version).toBe(1);

    host.comments.resolveAs(DOCUMENT, first?.id ?? "", aiko, true);
    await waitFor(() => expect(view.text()).toBe("ready|true|open:-:Old,done:s1:Too long"));
    expect(view.latest().open).toBe(1);
    expect(view.latest().resolved).toBe(1);
    expect(view.latest().lastChange?.change).toBe("resolved");
    expect(view.latest().lastChange?.by.username).toBe("aiko");
  });

  test("starts, replies to, resolves, edits and removes the person's own comments", async () => {
    const host = createFakeHost();
    const view = await show(host);
    await waitFor(() => expect(view.text()).toBe("ready|true|"));

    const thread = await view.latest().create({ body: "Bridge too short", anchor: { step: "s3" }, images: [{ asset: "sketch" }] });
    expect(thread.anchor).toEqual({ step: "s3" });
    expect(thread.storedAnchor).toEqual({ $payload: STEP.type, version: 2, data: { step: "s3" } });
    await waitFor(() => expect(view.text()).toBe("ready|true|open:s3:Bridge too short"));
    await view.latest().reply(thread.id, { body: "Fixed" });
    await view.latest().resolve(thread.id);
    await waitFor(() => expect(view.text()).toBe("ready|true|done:s3:Bridge too short+Fixed"));
    await view.latest().reopen(thread.id);
    const edited = await view.latest().edit(thread.id, thread.id, { body: "Bridge one tile short" });
    expect(edited.comments[0]?.editedAt).not.toBeNull();
    const reply = edited.comments[1]?.id ?? "";
    await view.latest().remove(thread.id, reply);
    const gone = await view.latest().remove(thread.id, thread.id);
    expect(gone).toBeNull();
    await waitFor(() => expect(view.text()).toBe("ready|true|"));
    expect(host.comments.requests.map((request) => request.action)).toEqual(["create", "reply", "resolve", "reopen", "edit", "remove", "remove"]);
    expect(view.latest().lastChange).toBeNull();
  });

  test("reads again what the server refused once the window is active again, as after the person agreed to its texts", async () => {
    const host = createFakeHost();
    const aiko = { username: "aiko", displayName: "Aiko" };
    const known = host.comments.post(DOCUMENT, aiko, { body: "First" });
    const bridge = fakeHostBridge(host);
    const original = (bridge.comments as () => HostComments)();
    let refusing = true;
    let lists = 0;
    const wrapped: HostComments = {
      ...original,
      list: (...args) => {
        lists += 1;
        return refusing ? Promise.reject(new Error("Agree first")) : original.list(...args);
      },
      subscribe: (...args) => original.subscribe(...args),
      thread: (...args) => (refusing ? Promise.reject(new Error("Agree first")) : original.thread(...args)),
    };
    Object.defineProperty(bridge, "comments", { value: () => wrapped });
    const view = await show(host);
    await waitFor(() => expect(view.text()).toBe("failed|true|"));
    expect(lists).toBe(1);

    refusing = false;
    host.emitActivity("focus");
    await waitFor(() => expect(view.text()).toBe("ready|true|open:-:First"));
    host.emitActivity("focus");
    expect(lists, "a list that was read is left alone").toBe(2);

    // A change whose thread could not be read leaves the list behind, until it is read again.
    refusing = true;
    host.comments.resolveAs(DOCUMENT, known.id, aiko, true);
    await waitFor(() => expect(view.latest().lastChange?.change).toBe("resolved"));
    expect(view.text()).toBe("ready|true|open:-:First");
    refusing = false;
    host.emitActivity("focus");
    await waitFor(() => expect(view.text()).toBe("ready|true|done:-:First"));
  });

  test("lets viewers read but not write, and rejects with the server's reason", async () => {
    const host = createFakeHost({ role: "VIEWER" });
    host.comments.post(DOCUMENT, { username: "aiko", displayName: "Aiko" }, { body: "Hello" });
    const view = await show(host);
    await waitFor(() => expect(view.text()).toBe("ready|false|open:-:Hello"));
    await expect(view.latest().create({ body: "Mine" })).rejects.toThrow("The project role is below COMMENTER");

    host.setRole("COMMENTER");
    await waitFor(() => expect(view.latest().canComment).toBe(true));
    host.comments.failNext("The module is turned off");
    await expect(view.latest().create({ body: "Mine" })).rejects.toThrow("The module is turned off");
    await expect(view.latest().create({ body: " " })).rejects.toThrow();
    const image = await view.latest().attach(new Blob(["x"], { type: "image/png" }), "sketch.png");
    expect(image.name).toBe("sketch.png");
    await expect(view.latest().attach(new Blob(["x"], { type: "text/plain" }), "notes.txt")).rejects.toThrow();
  });

  test("writes no anchor without an anchor type, and answers unavailable on a host without comments", async () => {
    const host = createFakeHost();
    let latest: CommentsView<unknown> | null = null;
    /**
     * Reads comments without an anchor type.
     *
     * @returns the status
     */
    function Plain(): ReactElement {
      const comments = useComments(DOCUMENT);
      latest = comments;
      return <output aria-label="status">{comments.status}</output>;
    }
    const view = await renderView(Plain, { content: { title: "" }, host, documentType: QUEST });
    await waitFor(() => expect(view.getByLabelText("status").textContent).toBe("ready"));
    await expect((latest as CommentsView<unknown> | null)?.create({ body: "x", anchor: { step: "s1" } })).rejects.toThrow("options.anchor");
    cleanup();

    const bare = createFakeHost();
    Object.defineProperty(fakeHostBridge(bare), "comments", { value: undefined });
    const again = await renderView(Plain, { content: { title: "" }, host: bare, documentType: QUEST });
    expect(again.getByLabelText("status").textContent).toBe("unavailable");
    expect(latest !== null && (latest as CommentsView<unknown>).canComment).toBe(false);
  });
  test("keeps the newest state of a thread when an older answer arrives late", async () => {
    const host = createFakeHost();
    const aiko = { username: "aiko", displayName: "Aiko" };
    const thread = host.comments.post(DOCUMENT, aiko, { body: "Bridge" });
    const held = holdAnswers(host);
    const view = await show(host);
    await waitFor(() => expect(view.text()).toBe("ready|true|open:-:Bridge"));

    host.comments.resolveAs(DOCUMENT, thread.id, aiko, false);
    await waitFor(() => expect(held.threads.length).toBe(1));
    const resolving = view.latest().resolve(thread.id);
    await waitFor(() => expect(held.threads.length).toBe(2));
    held.writes[0]?.release();
    await resolving;
    held.threads[1]?.release();
    await held.threads[1]?.answer;
    await waitFor(() => expect(view.text()).toBe("ready|true|done:-:Bridge"));
    held.threads[0]?.release();
    await Promise.all(held.threads.map((each) => each.answer));
    // React renders what the late answers set on its own schedule; a task later it has.
    await new Promise((resolve) => setTimeout(resolve, 10));

    expect(view.text()).toBe("ready|true|done:-:Bridge");
  });

  test("leaves a thread out of another document when its creation answers after the view moved on", async () => {
    const host = createFakeHost();
    const held = holdAnswers(host);
    let latest: CommentsView<Step> | null = null;
    let move = (): void => undefined;
    /**
     * Shows the comments of the document chosen now.
     *
     * @returns the line
     */
    function Following(): ReactElement {
      const [document, setDocument] = useState("document-a");
      move = () => setDocument("document-b");
      const comments = useComments<Step>(document, { anchor: STEP });
      latest = comments;
      return <output aria-label="threads">{`${document}|${comments.status}|${comments.threads.map((thread) => thread.comments[0]?.body ?? "").join(",")}`}</output>;
    }
    const view = await renderView(Following, { content: { title: "" }, host, documentType: QUEST });
    await waitFor(() => expect(view.getByLabelText("threads").textContent).toBe("document-a|ready|"));

    const created = (latest as CommentsView<Step> | null)?.create({ body: "For A" });
    await waitFor(() => expect(held.creates.length).toBe(1));
    move();
    await waitFor(() => expect(view.getByLabelText("threads").textContent).toBe("document-b|ready|"));
    held.creates[0]?.release();
    await created;

    await new Promise((resolve) => setTimeout(resolve, 10));
    expect(view.getByLabelText("threads").textContent).toBe("document-b|ready|");
  });
  test("keeps a newer read over the answer of an own write that was sent before it", async () => {
    const host = createFakeHost();
    const aiko = { username: "aiko", displayName: "Aiko" };
    const thread = host.comments.post(DOCUMENT, aiko, { body: "Bridge" });
    const held = holdAnswers(host);
    const view = await show(host);
    await waitFor(() => expect(view.text()).toBe("ready|true|open:-:Bridge"));

    const resolving = view.latest().resolve(thread.id);
    await waitFor(() => expect(held.threads.length).toBe(1));
    host.comments.resolveAs(DOCUMENT, thread.id, aiko, false);
    await waitFor(() => expect(held.threads.length).toBe(2));
    held.threads[0]?.release();
    held.threads[1]?.release();
    await Promise.all(held.threads.map((each) => each.answer));
    held.writes[0]?.release();
    await resolving;
    await new Promise((resolve) => setTimeout(resolve, 10));

    expect(view.text()).toBe("ready|true|open:-:Bridge");
  });
});
