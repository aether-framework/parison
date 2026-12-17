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
 * Tests of the threads: begun with one press, written like any other text, and deleted only when no moment needs them.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeHost, RenderViewOptions } from "@parison/module-sdk/testing";
import { act, cleanup, within } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import type { StoryJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { addPoint, playPointActions } from "../testing/pointActions.ts";

const [storyView] = definition.views;

/** A story with two threads, the first of which a moment carries. */
const STORY: StoryJson = { ...EMPTY_STORY, threads: [{ id: "th1", name: "The stranger", color: "sky", question: "" }, { id: "th2", name: "The lamp", color: "rose", question: "Who lights it?" }] };

/**
 * Opens the story at its threads.
 *
 * @param content - the story
 * @param host - the host with the moments
 * @param options - the role, the language and what else differs
 * @returns the rendered view
 */
async function open(content: StoryJson, host: FakeHost = createFakeHost(), options: Partial<RenderViewOptions<unknown>> = {}) {
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  playPointActions(host);
  const view = await renderView(storyView, { content, module: definition, host, intent: { tab: "threads" }, ...options });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  return { ...view, story: () => view.content() as StoryJson };
}

describe("the threads", () => {
  afterEach(cleanup);

  test("without any, one question and one button; the new thread waits for its name", async () => {
    const view = await open(EMPTY_STORY);

    expect(view.getByRole("heading", { level: 1 }).textContent).toBe("Is there something in your story that keeps coming back?");
    expect(within(view.getByRole("tabpanel")).queryAllByRole("textbox")).toEqual([]);
    await view.user.click(view.getByRole("button", { name: "Begin a thread" }));
    expect(document.activeElement).toBe(view.getByRole("textbox", { name: "What is it called?" }));
    await view.user.keyboard("The lamp");
    await view.user.click(view.getByRole("radio", { name: "Petrol" }));

    expect(view.story().threads).toEqual([{ id: view.story().threads[0]?.id, name: "The lamp", color: "teal", question: "" }]);
  });

  test("a thread names the moments it comes back in, and one leads there", async () => {
    const host = createFakeHost();
    addPoint(host, "p1", { title: "A knock at the door.", rank: "B", threads: [{ id: "th1" }] });
    const view = await open(STORY, host);

    await view.user.click(within(view.getByRole("region", { name: "The stranger" })).getByRole("button", { name: "A knock at the door." }));

    expect(host.openedDocuments.at(-1)?.documentId).toBe("p1");
    expect(within(view.getByRole("region", { name: "The lamp" })).getByText("No moment belongs to it yet.")).toBeTruthy();
  });

  test("a thread a moment carries is not deleted and says why; another one is, and comes back with undo", async () => {
    const host = createFakeHost();
    addPoint(host, "p1", { title: "A knock", rank: "B", threads: [{ id: "th1" }] });
    const view = await open(STORY, host);

    await view.user.click(within(view.getByRole("region", { name: "The stranger" })).getByRole("button", { name: "Delete thread" }));
    expect(view.getByText(/One moment belongs to it\. Take the thread out there first/)).toBeTruthy();
    expect(view.story().threads).toHaveLength(2);

    await view.user.click(within(view.getByRole("region", { name: "The lamp" })).getByRole("button", { name: "Delete thread" }));
    await view.user.click(view.getByRole("button", { name: "Delete anyway" }));
    expect(view.story().threads.map((thread) => thread.id)).toEqual(["th1"]);
    act(() => view.document.handle.history.undo());
    expect(view.story()).toEqual(STORY);
  });

  test.each([
    ["en", 2, "Delete thread", "Delete anyway", "“The lamp” stays: 2 moments you cannot see still belong to it, in folders closed to you or in the trash. Nothing was deleted."],
    ["de", 1, "Strang löschen", "Trotzdem löschen", "„The lamp“ bleibt: Ein Moment, den du nicht sehen kannst, gehört noch dazu, in einem Ordner, der dir verschlossen ist, oder im Papierkorb. Nichts wurde gelöscht."],
    ["ja", 3, "筋を削除", "それでも削除", "「The lamp」は残ります。あなたに見えない出来事が3個、まだこの筋に入っています(閉じたフォルダーかごみ箱の中です)。何も削除されていません。"],
  ] as const)("a thread only unseen moments carry comes back with the reason in words (%s) and the story saves again", async (language, count, remove, yes, said) => {
    const host = createFakeHost();
    const view = await open(STORY, host, { language });
    const refusal = `The thread "The lamp" is still moved by ${count} ${count === 1 ? "moment" : "moments"} you cannot see, in folders closed to you or in the trash, so it stays. Nothing was changed.`;
    host.server.failNext("save", { problem: "rejected", status: 409, message: refusal });

    await view.user.click(within(view.getByRole("region", { name: "The lamp" })).getByRole("button", { name: remove }));
    await view.user.click(view.getByRole("button", { name: yes }));
    for (let round = 0; round < 8; round += 1) await act(() => host.clock.advance(1000));

    expect(view.story().threads.map((thread) => thread.id)).toEqual(["th1", "th2"]);
    expect(view.getAllByText(said).length).toBeGreaterThan(0);
    expect(view.document.handle.saveState.status).toBe("saved");
    expect((host.server.get(view.documentId)?.content as StoryJson).threads.map((thread) => thread.id)).toEqual(["th1", "th2"]);
  });

  test("a thread with a name or a question asks before it goes, and stays when the person keeps it", async () => {
    const view = await open(STORY);

    await view.user.click(within(view.getByRole("region", { name: "The lamp" })).getByRole("button", { name: "Delete thread" }));
    expect(view.getByText(/Its name and its question are deleted with it/)).toBeTruthy();
    expect(view.story().threads).toHaveLength(2);
    await view.user.click(view.getByRole("button", { name: "Keep it" }));

    expect(view.queryByText(/Its name and its question/)).toBeNull();
    expect(view.story().threads).toHaveLength(2);
  });

  test("a thread is not deleted while a moment could not be read", async () => {
    const host = createFakeHost();
    addPoint(host, "p1", { title: "A knock", rank: "B" });
    host.server.failNext("read", { problem: "server" });
    const view = await open(STORY, host);

    await view.user.click(within(view.getByRole("region", { name: "The lamp" })).getByRole("button", { name: "Delete thread" }));

    expect(view.getByText("It cannot be deleted as long as not every moment could be read.")).toBeTruthy();
    expect(view.story().threads).toHaveLength(2);
  });

  test("somebody who may only read cannot change anything", async () => {
    const view = await open(STORY, createFakeHost(), { role: "VIEWER" });

    expect(view.getAllByRole("textbox").every((field) => (field as HTMLTextAreaElement).readOnly)).toBe(true);
    expect(view.queryByRole("button", { name: /thread/ })).toBeNull();
    expect(view.getAllByText(/only read/)).toHaveLength(1);
  });
});
