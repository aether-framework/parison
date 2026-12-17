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
 * Tests that what one person writes down stays theirs when others use the same browser.
 *
 * @packageDocumentation
 */

import { createFakeBrowser, playPersonChanges, renderView, seedRange, seedsTitle } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, describe, expect, test } from "vitest";

import definition from "../index.ts";
import type { StoryPoint } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { CREATE_POINTS } from "../service/actions.ts";
import type { PointToCreate } from "../service/actions.ts";
import { STORY_DOCUMENT } from "../service/documents.ts";

import { SEND_AGAIN_MS } from "./momentQueue.ts";
import { useNewMoments } from "./useNewMoments.ts";
import type { NewMoments } from "./useNewMoments.ts";

const SEEDS = seedRange(1, 400, 12);

/** The story has no moments yet. */
const NONE: readonly StoryPoint[] = [];

/**
 * Reads the sentences of a request.
 *
 * @param input - the action's input
 * @returns the sentences
 */
const wordsOf = (input: unknown): readonly string[] => (input as { readonly points: readonly PointToCreate[] }).points.map((point) => point.title);

/**
 * Opens the one story of a browser in a page.
 *
 * @param host - the page's host
 * @param stories - remembers the story's document
 * @returns what the view has in hand, and how to leave it
 */
async function openStory(host: FakeHost, stories: { id?: string }) {
  let writing: NewMoments | null = null;
  /**
   * Holds the queue as the story's view does.
   *
   * @returns nothing to see
   */
  const Probe = (): null => {
    writing = useNewMoments(NONE);
    return null;
  };
  const view = await renderView({ id: "probe", documentType: STORY_DOCUMENT, load: () => Promise.resolve(Probe) }, { content: EMPTY_STORY, module: definition, host, ...(stories.id === undefined ? {} : { reopen: stories.id }) });
  stories.id = view.documentId;
  return {
    close: () => view.unmount(),
    now: (): NewMoments => {
      if (writing === null) throw new Error("the story is not open");
      return writing;
    },
    unsent: (): readonly string[] => writing?.queue.filter((entry) => entry.state !== "saved").map((entry) => entry.title) ?? [],
  };
}

describe("moments in a browser that several people use", () => {
  afterEach(() => {
    cleanup();
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  for (const tabs of [1, 2] as const) {
    test(`no sentence is stored under another name, shown to another person or lost, ${String(tabs)} tab(s), ${seedsTitle(SEEDS, 400)}`, async () => {
      for (const seed of SEEDS) {
        const stories: { id?: string } = {};
        const faults = await playPersonChanges({
          seed,
          tabs,
          action: CREATE_POINTS.id,
          wordsOf,
          pauseMs: SEND_AGAIN_MS,
          act: async (run) => {
            await act(run);
          },
          open: async (host) => {
            const story = await openStory(host, stories);
            return { write: (words) => story.now().write([words]), shown: story.unsent, close: story.close };
          },
        });
        expect(faults).toEqual([]);
      }
    }, 30_000 + SEEDS.length * 4_000);
  }

  test("the text in the field stays with its writer, and signing out asks about it but not about the place alone", async () => {
    const browser = createFakeBrowser();
    const tab = browser.openTab();
    const stories: { id?: string } = {};
    const anna = await openStory(tab.signIn("anna"), stories);
    await act(async () => anna.now().setAfter({ rank: "M", slotId: "", title: "A knock" }));
    expect(tab.host?.person.waiting()).toBe(0);
    await act(async () => anna.now().setText("The lamp goes out."));
    expect(tab.signOut()).toBe(false);

    browser.expireSession();
    anna.close();
    const ben = await openStory(tab.signIn("ben"), stories);
    expect(ben.now().text).toBe("");
    expect(ben.now().after).toBeNull();
    expect(tab.signOut()).toBe(true);
    ben.close();

    const again = await openStory(tab.signIn("anna"), stories);
    expect(again.now().text).toBe("The lamp goes out.");
    expect(again.now().after?.title).toBe("A knock");
    await act(async () => void tab.signOut({ discard: true }));
    again.close();
    const last = await openStory(tab.signIn("anna"), stories);
    expect(last.now().text).toBe("");
    last.close();
  });
});
