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
 * Tests exporting a scene from the panel about it: the formats, the download, a refusal with the way to its steps,
 * the yes to strong flashing that holds for exactly that flashing, the notes, and the button that stays reachable
 * while it works.
 *
 * @packageDocumentation
 */

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import { cleanup, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";

import definition from "../index.ts";
import type { SceneContent } from "../scene/document.ts";
import type { ExportedFiles, ExportFormats, ExportScene } from "./requests.ts";

const SCENE = { key: "fest", cast: [], steps: [{ id: "a", step: { $payload: "core.cutscene:wait", version: 1, data: { millis: 500 } } }] } as unknown as SceneContent;

const FORMATS: ExportFormats = {
  formats: [
    { name: "parison-scene", title: { en: "Open JSON", de: "Offenes JSON" }, description: { en: "Every step for any engine." } },
    { name: "toy", title: { en: "Toy engine" }, description: {} },
  ],
};

const WRITTEN: ExportedFiles = {
  format: "parison-scene",
  files: [
    { path: "scene.json", encoding: "utf-8", content: JSON.stringify({ format: "parison.scene", problems: [{ code: "text-missing", severity: "warning", steps: ["a"], message: { en: "A line has no words." } }] }) },
    { path: "strings/en.json", encoding: "utf-8", content: "{}" },
  ],
  refused: null,
};

/** What the download was handed, by file name. */
let downloads: string[] = [];

/**
 * Opens the panel about the scene with a server that answers the export with the given answers in turn.
 *
 * @param answers - what each export answers; a function for a slow or failing one
 * @param formats - what the list of formats answers, or an error
 * @returns the view and the host
 */
async function open(answers: readonly (ExportedFiles | (() => Promise<ExportedFiles>))[], formats: ExportFormats | Error = FORMATS) {
  const entry = definition.views.find((each) => each.id === "scene");
  if (entry === undefined) throw new Error("no scene view");
  const host = createFakeHost({ modules: [definition] });
  let run = 0;
  host.setAction("core.cutscene.export", () => {
    const answer = answers[Math.min(run, answers.length - 1)];
    run += 1;
    return typeof answer === "function" ? answer() : answer;
  });
  host.setAction("core.cutscene.export_formats", () => {
    if (formats instanceof Error) throw formats;
    return formats;
  });
  const view = await renderView(entry, { content: SCENE, module: definition, host });
  await view.user.click(await view.findByRole("button", { name: "About this scene" }));
  const panel = within(view.getByRole("region", { name: "About this scene" }));
  const asked = (): readonly ExportScene[] => host.actionRuns("core.cutscene.export") as readonly ExportScene[];
  return { view, host, panel, asked };
}

beforeEach(() => {
  localStorage.clear();
  downloads = [];
  URL.createObjectURL = vi.fn(() => "blob:export");
  URL.revokeObjectURL = vi.fn();
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (this: HTMLAnchorElement) {
    downloads.push(this.download);
  });
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

test("offers the open format first and every other one, and downloads the files with their notes", async () => {
  const { view, panel, asked } = await open([WRITTEN]);
  const open_ = await panel.findByRole("radio", { name: /Open JSON/u });
  expect(open_).toHaveProperty("checked", true);
  expect(panel.getByText("Every step for any engine.")).toBeTruthy();
  expect(panel.getByRole("radio", { name: /Toy engine/u })).toBeTruthy();

  await view.user.click(panel.getByRole("button", { name: "Export" }));

  await waitFor(() => expect(downloads).toEqual(["fest-parison-scene.zip"]));
  expect(asked()).toHaveLength(1);
  expect(asked()[0]).toMatchObject({ format: "parison-scene" });
  // The server takes no null for a yes that was not given: the field is left out.
  expect(asked()[0]).not.toHaveProperty("flashing");
  expect(typeof asked()[0]?.scene).toBe("string");
  expect(panel.getByText("Downloaded. What a reader of the files should know:")).toBeTruthy();
  expect(panel.getByText("A line has no words.")).toBeTruthy();
  expect(panel.getByRole("button", { name: /^Go to: / })).toBeTruthy();
});

test("a refusal is said in words, names its steps with a way there, and offers the open format", async () => {
  const refused: ExportedFiles = { format: "toy", files: [], refused: { reason: { en: "Toy engine cannot play step 1." }, instead: "parison-scene", flashing: null, steps: ["a", "gone"] } };
  const { view, panel, asked } = await open([refused, WRITTEN]);
  await view.user.click(await panel.findByRole("radio", { name: /Toy engine/u }));
  await view.user.click(panel.getByRole("button", { name: "Export" }));

  const alert = await panel.findByRole("alert");
  expect(within(alert).getByText("Toy engine cannot write this scene")).toBeTruthy();
  expect(within(alert).getByText("Toy engine cannot play step 1.")).toBeTruthy();
  expect(within(alert).getAllByRole("button", { name: /^Go to: / })).toHaveLength(1);
  expect(within(alert).getByText(/a step that no longer exists/u)).toBeTruthy();
  expect(downloads).toEqual([]);

  await view.user.click(within(alert).getByRole("button", { name: "Export as Open JSON instead" }));
  await waitFor(() => expect(downloads).toEqual(["fest-parison-scene.zip"]));
  expect(asked().map((each) => each.format)).toEqual(["toy", "parison-scene"]);
});

test("strong flashing is asked in words with the reason, the yes holds for that flashing, and new flashing is asked again", async () => {
  const flashing = (token: string): ExportedFiles => ({ format: "parison-scene", files: [], refused: { reason: { en: "Step 1 flashes 5 times a second." }, instead: null, flashing: token, steps: [] } });
  const { view, panel, asked } = await open([flashing("t1"), WRITTEN, WRITTEN, flashing("t2")]);
  await view.user.click(await panel.findByRole("button", { name: "Export" }));

  const ask = await panel.findByRole("group", { name: "This scene flashes strongly" });
  expect(within(ask).getByText(/more than three times a second/u)).toBeTruthy();
  expect(within(ask).getByText("Step 1 flashes 5 times a second.")).toBeTruthy();
  expect(downloads).toEqual([]);
  await view.user.click(within(ask).getByRole("button", { name: "I know, export anyway" }));
  await waitFor(() => expect(downloads).toHaveLength(1));
  expect(asked().map((each) => each.flashing)).toEqual([undefined, "t1"]);

  await view.user.click(panel.getByRole("button", { name: "Export" }));
  await waitFor(() => expect(downloads).toHaveLength(2));
  expect(asked().map((each) => each.flashing)).toEqual([undefined, "t1", "t1"]);

  await view.user.click(panel.getByRole("button", { name: "Export" }));
  const again = await panel.findByRole("group", { name: "This scene flashes strongly" });
  expect(within(again).getByText("The flashing changed since you agreed, so you are asked again.")).toBeTruthy();
  await view.user.click(within(again).getByRole("button", { name: "Do not export" }));
  expect(panel.queryByRole("group", { name: "This scene flashes strongly" })).toBeNull();
  expect(downloads).toHaveLength(2);
});

test("while it works the button stays reachable and does not export twice", async () => {
  let finish: (answer: ExportedFiles) => void = () => undefined;
  const slow = (): Promise<ExportedFiles> => new Promise((resolve) => (finish = resolve));
  const { view, panel, asked } = await open([slow]);
  const button = await panel.findByRole("button", { name: "Export" });
  await view.user.click(button);

  await waitFor(() => expect(panel.getByRole("button", { name: "Exporting…" }).getAttribute("aria-disabled")).toBe("true"));
  const busy = panel.getByRole("button", { name: "Exporting…" });
  expect(busy).toHaveProperty("disabled", false);
  busy.focus();
  expect(document.activeElement).toBe(busy);
  await view.user.click(busy);
  expect(asked()).toHaveLength(1);

  finish(WRITTEN);
  await waitFor(() => expect(downloads).toHaveLength(1));
});

test("when the server cannot be reached it says so, and without the list the open format still works", async () => {
  const { view, panel } = await open([() => Promise.reject(new TypeError("Failed to fetch"))], new Error("offline"));
  expect(await panel.findByText("The other formats could not be read. The open format works all the same.")).toBeTruthy();
  expect(panel.getAllByRole("radio")).toHaveLength(1);
  await view.user.click(panel.getByRole("button", { name: "Export" }));
  expect(await panel.findByText("The export did not reach the server. Try again.")).toBeTruthy();
});
