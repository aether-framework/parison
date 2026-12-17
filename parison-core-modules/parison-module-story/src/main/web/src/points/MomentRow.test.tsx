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
 * Tests that a long list of moments draws only what changed: a change of one moment, by the person or by somebody
 * else, must not cost a drawing of all the others.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test, vi } from "vitest";

import type { PointJson, StoryJson } from "../api.ts";
import definition from "../index.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { addPoint, playPointActions, storedPoints } from "../testing/pointActions.ts";
import type * as Marks from "../threads/ThreadMark.tsx";

const { drawn } = vi.hoisted(() => ({ drawn: { rows: 0 } }));

// Every moment of the test belongs to a thread, so each drawn row draws one mark.
vi.mock("../threads/ThreadMark.tsx", async (original) => {
  const { ThreadMark } = await original<typeof Marks>();
  return {
    ThreadMark: (props: Marks.ThreadMarkProps) => {
      drawn.rows += 1;
      return ThreadMark(props);
    },
  };
});

const [storyView] = definition.views;

/** The story the moments belong to. */
const STORY: StoryJson = { ...EMPTY_STORY, threads: [{ id: "th1", name: "The stranger", color: "sky", question: "" }] };

/** How many moments the list has. */
const COUNT = 300;

describe("a long list of moments", () => {
  afterEach(() => {
    cleanup();
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  test("a moment a colleague changed, and one that is written, leave the others as they are drawn", async () => {
    if (storyView === undefined) throw new Error("the module declares no view of the story");
    const host = createFakeHost();
    for (let at = 0; at < COUNT; at += 1) addPoint(host, `p${String(at)}`, { title: `Moment ${String(at)}.`, rank: `V${String(10_000 + at)}V`, threads: [{ id: "th1" }] });
    playPointActions(host);
    const view = await renderView(storyView, { content: STORY, module: definition, host, intent: { tab: "moments" } });
    const settle = async (): Promise<void> => {
      for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
    };
    await settle();
    expect(drawn.rows, "every row was drawn").toBeGreaterThanOrEqual(COUNT);

    drawn.rows = 0;
    act(() => host.server.edit("p7", (content) => ({ ...(content as PointJson), title: "Another seventh." })));
    await settle();
    expect(view.getByText("Another seventh.")).toBeTruthy();
    expect(drawn.rows, "a colleague's change").toBeLessThan(10);

    drawn.rows = 0;
    await view.user.click(view.getByRole("textbox"));
    await view.user.paste("The last one.");
    await view.user.keyboard("{Enter}");
    await settle();
    expect(storedPoints(host)).toHaveLength(COUNT + 1);
    expect(drawn.rows, "an own sentence").toBeLessThan(10);
  });
});
