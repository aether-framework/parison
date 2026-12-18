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
 * Tests of the place where the story leaves as a file, with a person at the keyboard and a server that answers late,
 * out of order, or not at all.
 *
 * @packageDocumentation
 */

import { createFakeHost, patience, renderView } from "@parison/module-sdk/testing";
import type { FakeHost } from "@parison/module-sdk/testing";
import { act, cleanup, fireEvent, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, test, vi } from "vitest";

import definition from "../index.ts";
import { EMPTY_POINT } from "../model/points.ts";
import { EMPTY_STORY } from "../model/story.ts";
import { POINT_DOCUMENT } from "../service/documents.ts";

import { EXPORT_STORY } from "./requests.ts";
import type { ExportRequest, WrittenFile } from "./requests.ts";

/** What the person's downloads hold: the name and the text of each file. */
const downloads: { readonly name: string; readonly text: Promise<string> }[] = [];

beforeEach(() => {
  downloads.length = 0;
  const blobs = new Map<string, Blob>();
  vi.spyOn(URL, "createObjectURL").mockImplementation((blob) => {
    const address = `blob:${String(blobs.size)}`;
    blobs.set(address, blob as Blob);
    return address;
  });
  vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => undefined);
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function save(this: HTMLAnchorElement) {
    const blob = blobs.get(this.href);
    if (blob !== undefined) downloads.push({ name: this.download, text: blob.text() });
  });
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

/**
 * Writes a file as the server would, in short.
 *
 * @param input - the request
 * @param words - what the story says
 * @returns the file
 */
function written(input: unknown, words = "The lamp goes out"): WrittenFile {
  const { file, language } = input as ExportRequest;
  return { name: file === "bible" ? "story-bible.md" : `${file}.md`, text: `# ${file} ${language}\n\n${words}\n`, complete: true };
}

/**
 * Opens the export of a story with one moment.
 *
 * @param answer - how the server writes a file
 * @param options - the language of the interface and what is called the tab
 * @returns the view and its host
 */
async function open(answer: (input: unknown) => unknown, { language = "en", tab = "Export" } = {}) {
  const host: FakeHost = createFakeHost();
  host.server.add({ id: "p1", module: POINT_DOCUMENT.module, type: POINT_DOCUMENT.name, name: "Lamp", content: { ...EMPTY_POINT, rank: "A", title: "Lamp" } });
  host.setAction(EXPORT_STORY.id, answer);
  const [story] = definition.views;
  if (story === undefined) throw new Error("the module declares no view of the story");
  const view = await renderView(story, { content: EMPTY_STORY, module: definition, host, language });
  for (let round = 0; round < 4; round += 1) await act(() => host.clock.advance(0));
  await view.user.click(view.getByRole("tab", { name: tab }));
  return { ...view, host };
}

describe("the story as a file", () => {
  test("the download button of a running save stays focusable, says it is busy and saves once", async () => {
    const view = await open((input) => written(input));
    await view.findByRole("article", { name: "Preview of pitch.md" });
    const button = view.getByRole("button", { name: "Download pitch.md" });
    fireEvent.click(button);
    fireEvent.click(button);
    expect(button.getAttribute("aria-disabled")).toBe("true");
    expect(button.hasAttribute("disabled")).toBe(false);
    await view.findByText("pitch.md is downloaded.");
    expect(downloads).toHaveLength(1);
  });

  test("the person reads the file before downloading it, and gets exactly what is shown", async () => {
    const view = await open((input) => written(input, "Ada \\*knows\\* &lt;b&gt;"));
    const preview = await view.findByRole("article", { name: "Preview of pitch.md" });
    expect(preview.textContent).toBe("pitch enAda *knows* <b>");
    expect(preview.querySelector("b")).toBeNull();
    await view.user.click(view.getByRole("button", { name: "Download pitch.md" }));
    await view.findByText("pitch.md is downloaded.");
    expect(downloads.map((file) => file.name)).toEqual(["pitch.md"]);
    expect(await downloads[0]?.text).toBe("# pitch en\n\nAda \\*knows\\* &lt;b&gt;\n");
  });

  test("another file and another language are written at once and remembered", async () => {
    const view = await open((input) => written(input));
    await view.findByRole("article", { name: "Preview of pitch.md" });
    await view.user.click(view.getByRole("radio", { name: "Story bible" }));
    await view.findByRole("article", { name: "Preview of story-bible.md" });
    await view.user.click(view.getByRole("combobox", { name: "Language of the headings" }));
    await view.user.click(await view.findByRole("option", { name: "日本語" }));
    await view.findByText("bible ja");
    await view.user.click(view.getByRole("tab", { name: "Threads" }));
    await view.user.click(view.getByRole("tab", { name: "Export" }));
    await view.findByText("bible ja");
    expect(view.getByRole("radio", { name: "Story bible" }).matches(":checked")).toBe(true);
  });

  test("a German interface begins with German headings, and only the overview asks for the days", async () => {
    const view = await open((input) => written(input), { language: "de" });
    await view.findByText("pitch de");
    await view.user.click(view.getByRole("radio", { name: "Stand der Geschichte" }));
    await view.findByText("status de");
    const runs = view.host.actionRuns(EXPORT_STORY.id) as readonly ExportRequest[];
    expect(runs.find((run) => run.file === "pitch")?.changed).toEqual([]);
    expect(runs.find((run) => run.file === "status")?.changed).toEqual([{ id: "p1", day: expect.stringMatching(/^\d{4}-\d\d-\d\d$/) as string }]);
  });

  test("an answer that comes late never replaces the file chosen after it", async () => {
    const waiting: (() => void)[] = [];
    const view = await open((input) => (input as ExportRequest).file === "pitch" ? new Promise((resolve) => waiting.push(() => resolve(written(input)))) : written(input));
    await waitFor(() => expect(waiting.length).toBeGreaterThan(0));
    expect(view.getByRole("button", { name: "Download" }).matches(":disabled")).toBe(true);
    await view.user.click(view.getByRole("radio", { name: "Story bible" }));
    await view.findByText("bible en");
    await act(async () => {
      waiting.forEach((answer) => answer());
      await Promise.resolve();
    });
    expect(view.getByRole("article").textContent).toContain("bible en");
    expect(view.queryByText("pitch en")).toBeNull();
  });

  test("the download holds what changed since the preview was written, and the preview shows it too", async () => {
    let words = "The lamp goes out";
    const view = await open((input) => written(input, words));
    await view.findByText("The lamp goes out");
    words = "Someone knocks";
    await view.user.click(view.getByRole("button", { name: "Download pitch.md" }));
    await view.findByText("Someone knocks");
    await waitFor(() => expect(downloads).toHaveLength(1));
    expect(await downloads[0]?.text).toBe("# pitch en\n\nSomeone knocks\n");
  });

  test.each([["a change of the story", "Export"], ["another choice", "Story bible"]])("%s during a download does not swallow it", async (_, next) => {
    let words = "The lamp goes out";
    const waiting: (() => void)[] = [];
    let slow = false;
    const view = await open((input) => {
      const file = written(input, words);
      if (!slow) return file;
      slow = false;
      return new Promise((resolve) => waiting.push(() => resolve(file)));
    });
    await view.findByText("The lamp goes out");
    slow = true;
    await view.user.click(view.getByRole("button", { name: "Download pitch.md" }));
    words = "Someone knocks";
    if (next === "Export") {
      view.host.server.edit("p1", (content) => ({ ...(content as object), title: "Someone knocks" }));
      await act(() => view.host.clock.advance(60_000));
    } else {
      await view.user.click(view.getByRole("radio", { name: next }));
    }
    await view.findByText("Someone knocks", {}, { timeout: patience(5000) });
    expect(downloads).toEqual([]);
    act(() => waiting.forEach((answer) => answer()));
    await view.findByText("pitch.md is downloaded.");
    expect(await downloads[0]?.text).toBe("# pitch en\n\nThe lamp goes out\n");
    expect(view.getByRole("article").textContent).toContain("Someone knocks");
  });

  test("a change of the story is in the preview a moment later", async () => {
    let words = "The lamp goes out";
    const view = await open((input) => written(input, words));
    await view.findByText("The lamp goes out");
    words = "Someone knocks";
    view.host.server.edit("p1", (content) => ({ ...(content as object), title: "Someone knocks" }));
    await act(() => view.host.clock.advance(60_000));
    await view.findByText("Someone knocks", {}, { timeout: patience(5000) });
  });

  test("a file that cannot be written is never downloaded, and the person can try again", async () => {
    let works = false;
    const view = await open((input) => {
      if (!works) throw new Error("The server is busy.");
      return written(input);
    });
    const again = await view.findByRole("button", { name: /again/i });
    expect(view.getByRole("button", { name: "Download" }).matches(":disabled")).toBe(true);
    works = true;
    await view.user.click(again);
    await view.findByText("pitch en");
    works = false;
    await view.user.click(view.getByRole("button", { name: "Download pitch.md" }));
    await view.findByText("The preview could not be updated. It may lack the latest changes.");
    await view.findByText("The file could not be written, so nothing was downloaded. Try again.");
    expect(view.queryByText("pitch.md is downloaded.")).toBeNull();
    expect(downloads).toEqual([]);
  });

  test("a file with something missing in it says so beside the preview", async () => {
    const view = await open((input) => ({ ...written(input), complete: false }));
    await view.findByText("Something is missing in this file. Its beginning says what.");
  });

  test("a very long file is shown up to a limit and downloaded whole", async () => {
    const long = Array.from({ length: 4000 }, (_, index) => `Moment ${String(index)} goes on and on`).join("\n\n");
    const view = await open((input) => written(input, long));
    await view.findByText("The preview ends here. pitch.md goes on.");
    expect(view.getByRole("article").querySelectorAll("p").length).toBeLessThan(3000);
    await view.user.click(view.getByRole("button", { name: "Download pitch.md" }));
    await waitFor(() => expect(downloads).toHaveLength(1));
    expect(await downloads[0]?.text).toContain("Moment 3999");
  });
});
