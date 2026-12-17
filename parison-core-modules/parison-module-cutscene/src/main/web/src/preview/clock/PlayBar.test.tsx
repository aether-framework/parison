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
 * The play bar in the open scene: it asks the server as the scene is, offers the answers at a choice, asks again for
 * another answer, and says when it plays on the last answer offline.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, fireEvent, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, test } from "vitest";

import TIMELINE from "../../../../../test/resources/replay/timeline.json";
import definition from "../../index.ts";
import type { SceneContent } from "../../scene/document.ts";

const SCENE = { key: "k", cast: [], steps: [{ id: "a", step: { $payload: "core.cutscene:wait", version: 1, data: { millis: 1_000 } } }] } as unknown as SceneContent;

/**
 * Opens the scene with a server that times it as the server's own example, or fails.
 *
 * @param fails - whether the server is out of reach after its first answer
 * @returns the host
 */
async function open(fails = false): Promise<ReturnType<typeof createFakeHost>> {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition] });
  let runs = 0;
  host.setAction("core.cutscene.replay", () => {
    runs += 1;
    if (fails && runs > 1) throw new TypeError("Failed to fetch");
    return TIMELINE;
  });
  await renderView(entry, { content: SCENE, module: definition, host });
  return host;
}

beforeEach(() => localStorage.clear());
afterEach(() => cleanup());

test("asks the server about the scene as it is, and plays on its answer", async () => {
  const host = await open();
  await waitFor(() => expect(screen.getByText("0:00.0 of at least 0:03.1")).toBeTruthy());
  const asked = host.actionRuns("core.cutscene.replay") as readonly { readonly content: SceneContent; readonly answers: object }[];
  expect(asked).toHaveLength(1);
  expect(asked[0]?.content.steps.map((step) => step.id)).toEqual(["a"]);
  expect(asked[0]?.answers).toEqual({});
});

test("waits at a choice with its answers, and another answer is worked out by the server at once", async () => {
  const host = await open();
  await waitFor(() => expect(screen.getByText("0:00.0 of at least 0:03.1")).toBeTruthy());
  fireEvent.click(screen.getByRole("button", { name: "Skip like a player" }));
  const answers = await screen.findByRole("group", { name: "The player answers" });
  const picks = answers.querySelectorAll("button");
  expect(picks).toHaveLength(2);
  fireEvent.click(picks[1] as HTMLButtonElement);
  await waitFor(() => expect(host.actionRuns("core.cutscene.replay")).toHaveLength(2));
  expect((host.actionRuns("core.cutscene.replay")[1] as { readonly answers: object }).answers).toEqual({ ask: "go" });
});

test("offline it plays on the last answer and says when that was worked out", async () => {
  await open(true);
  await waitFor(() => expect(screen.getByText("0:00.0 of at least 0:03.1")).toBeTruthy());
  fireEvent.click(screen.getByRole("checkbox"));
  fireEvent.click(screen.getByRole("button", { name: "Skip like a player" }));
  fireEvent.click((await screen.findByRole("group", { name: "The player answers" })).querySelectorAll("button")[1] as HTMLButtonElement);
  expect(await screen.findByText(/^Offline\. Ways and effects as of/)).toBeTruthy();
  expect(screen.getByText("0:02.9 of at least 0:03.1")).toBeTruthy();
});
