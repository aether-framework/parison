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
 * Tests of what the graph of a story costs: it reads the story again only when a document it uses changed, not when
 * somebody saves any other document of the project.
 *
 * @packageDocumentation
 */

import { defineModule } from "@parison/module-sdk";
import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";

import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { messages } from "../messages.ts";
import { preferences } from "../preferences.ts";
import { POINT_DOCUMENT, STORY_DOCUMENT } from "../service/documents.ts";

import { StoryGraph } from "./StoryGraph.tsx";

const reads = vi.hoisted(() => ({ count: 0 }));

vi.mock("./reading.ts", async (original) => {
  const actual = await original<typeof import("./reading.ts")>();
  return { ...actual, readStory: (...input: Parameters<typeof actual.readStory>) => { reads.count += 1; return actual.readStory(...input); } };
});

/** The story module with the graph in its view of the story. */
const definition = defineModule({ id: "core.story", messages, preferences, views: [{ id: "story", documentType: STORY_DOCUMENT, load: async () => StoryGraph }] });

beforeEach(() => {
  vi.spyOn(HTMLElement.prototype, "clientWidth", "get").mockReturnValue(900);
  vi.spyOn(HTMLElement.prototype, "clientHeight", "get").mockReturnValue(600);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

test("saving a document of another module does not read the story again", async () => {
  const host = createFakeHost();
  for (const index of [0, 1, 2]) host.server.add({ id: `p${String(index)}`, module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: `Moment ${String(index)}`, content: { ...EMPTY_POINT, rank: String.fromCharCode(65 + index), title: `Moment ${String(index)}` } });
  const [storyView] = definition.views;
  if (storyView === undefined) throw new Error("the module declares no view of the story");
  await renderView(storyView, { content: EMPTY_STORY, module: definition, host });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  const before = reads.count;
  host.server.add({ id: "m1", module: "core.map", type: "map", name: "A map", content: {} });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  expect(reads.count).toBe(before);
});
