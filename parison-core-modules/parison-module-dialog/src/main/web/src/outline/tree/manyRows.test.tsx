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
 * Counts what walking through, changing and folding a conversation of two thousand parts draws again.
 *
 * @packageDocumentation
 */

import { patience } from "@parison/module-sdk/testing";
import { act, cleanup } from "@testing-library/react";
import { afterEach, expect, test, vi } from "vitest";

import type { NodeJson } from "../../script/document.ts";
import { openDialog } from "../../testing/openDialog.tsx";

/** How often the words of a line were drawn. */
const drawn = { times: 0 };

vi.mock("../../script/LineText.tsx", () => ({
  LineText: () => {
    drawn.times += 1;
    return null;
  },
}));

/** Two thousand parts: a choice with two answers after every eight lines. */
const NODES: readonly NodeJson[] = Array.from({ length: 2000 }, (_each, at): NodeJson => {
  if (at % 10 === 8) return { id: `n${at}`, kind: "choice", choice: { answers: [{ id: "x" }, { id: "y" }] } };
  return { id: `n${at}`, kind: "line", line: { speaker: "m" }, ...(at % 10 === 9 ? { in: { node: `n${at - 1}`, outcome: "x" } } : {}) };
});

/**
 * Counts what something draws.
 *
 * @param run - does it
 * @returns how often the words of a line were drawn
 */
async function count(run: () => unknown): Promise<number> {
  drawn.times = 0;
  await act(async () => {
    await run();
  });
  return drawn.times;
}

afterEach(() => cleanup());

test("walking draws two rows, and a change draws only what it changes", { timeout: patience(60_000) }, async () => {
  const { view, focus, keys, colleague, ids } = await openDialog({ cast: [{ id: "m", who: { extra: "Mira" } }], nodes: NODES });
  expect(drawn.times).toBeGreaterThanOrEqual(1800);
  expect(keys().length).toBeGreaterThan(2000);
  expect(await count(() => focus("n5"))).toBeLessThanOrEqual(2);
  expect(await count(() => view.user.keyboard("{ArrowDown}"))).toBeLessThanOrEqual(4);
  expect(await count(() => view.user.keyboard("{Alt>}{ArrowDown}{/Alt}"))).toBeLessThanOrEqual(24);
  expect(await count(() => colleague((nodes) => nodes.map((node) => (node.id === "n1500" ? { ...node, name: "Theirs" } : node))))).toBeLessThanOrEqual(6);
  expect(ids()).toHaveLength(2000);
});
