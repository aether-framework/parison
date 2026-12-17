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
 * Tests of the shell's read-only data view: the outline, its disclosures and pages, and the JSON.
 *
 * @packageDocumentation
 */

import { cleanup, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it } from "vitest";

import "@/i18n/i18n";
import { DATA_PAGE_SIZE, DataView, humanize } from "@/modules/view/DataView";

afterEach(cleanup);

/**
 * Renders the data view under a heading that names it.
 *
 * @param content - the document's content
 * @returns the region of the outline
 */
function show(content: unknown): HTMLElement {
  render(
    <>
      <h1 id="name">Items</h1>
      <DataView content={content} labeledBy="name" />
    </>,
  );
  return screen.getByRole("region", { name: "Items" });
}

describe("DataView", () => {
  it("says that only the head of a document read with its head alone is shown", () => {
    render(
      <>
        <h1 id="name">Master</h1>
        <DataView content={{ head: { width: 9 }, parts: {} }} labeledBy="name" headOnly />
      </>,
    );
    expect(screen.getByText(/Only the head is shown/)).toBeTruthy();
    cleanup();
    show({ head: { width: 9 }, parts: {} });
    expect(screen.queryByText(/Only the head is shown/)).toBeNull();
  });

  it("lists the top level and opens nested values on demand", async () => {
    const region = show({ title: "Sword", damage: 12, rare: false, owner: null, tags: ["iron", "blade"] });
    expect(screen.getByText("5 fields")).toBeTruthy();
    expect(within(region).getByText('Sword')).toBeTruthy();
    expect(within(region).getByText("12")).toBeTruthy();
    expect(within(region).getByText("No")).toBeTruthy();
    expect(within(region).getByText("Empty")).toBeTruthy();
    expect(within(region).queryByText('iron')).toBeNull();

    await userEvent.click(within(region).getByText("Tags"));
    expect(within(region).getByText('iron')).toBeTruthy();
    expect(within(region).getByText('blade')).toBeTruthy();
  });

  it("names the closed elements of an array by their name, key, title, label or id", () => {
    const region = show([{ id: "a1", key: "menu.start" }, { title: "Second" }, { size: 3 }, {}]);
    expect(screen.getByText("4 items")).toBeTruthy();
    expect(within(region).getByText("menu.start")).toBeTruthy();
    expect(within(region).getByText("Second")).toBeTruthy();
    expect(within(region).getAllByText("1 field")).toHaveLength(2);
    expect(within(region).getByText("no fields")).toBeTruthy();
  });

  it("shows long lists a page at a time", async () => {
    const values = Array.from({ length: DATA_PAGE_SIZE + 30 }, (_, index) => `value ${index}`);
    const region = show(values);
    expect(within(region).getByText('value 99')).toBeTruthy();
    expect(within(region).queryByText('value 100')).toBeNull();

    await userEvent.click(within(region).getByRole("button", { name: "Show 30 more of 30" }));
    expect(within(region).getByText('value 129')).toBeTruthy();
    expect(within(region).queryByRole("button", { name: /more/ })).toBeNull();
  });

  it("shows a document that is a single value", () => {
    const region = show("just text");
    expect(screen.getByText("a single value")).toBeTruthy();
    expect(within(region).getByText('just text')).toBeTruthy();
  });

  it("switches to the JSON and back", async () => {
    show({ title: "Sword" });
    const json = screen.getByRole("button", { name: "JSON" });
    expect(json.getAttribute("aria-pressed")).toBe("false");

    await userEvent.click(json);
    expect(json.getAttribute("aria-pressed")).toBe("true");
    expect(screen.queryByRole("region")).toBeNull();
    expect(screen.getByText(/"title": "Sword"/)).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "Outline" }));
    expect(screen.getByRole("region", { name: "Items" })).toBeTruthy();
  });

  it("says why the data is only to be read, and offers nothing to change", () => {
    show({ title: "Sword" });
    expect(screen.getByRole("heading", { name: "No editor for this content yet" })).toBeTruthy();
    expect(screen.getByText(/you can read it here but not change it/)).toBeTruthy();
    expect(screen.queryByText(/Saved|Saving|Unsaved/)).toBeNull();
  });

  it("takes the heading, the reason and the actions it is given", () => {
    render(
      <>
        <h1 id="name">Items</h1>
        <DataView content={{}} labeledBy="name" title="Own title" reason="Own reason." actions={<button type="button">Reload</button>} />
      </>,
    );
    expect(screen.getByRole("heading", { name: "Own title" })).toBeTruthy();
    expect(screen.getByText("Own reason.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Reload" })).toBeTruthy();
  });

  it("shows field names the way people read them, with the stored key as the tooltip", () => {
    const region = show({ maxLength: 12, menu_title: "x", "menu.start": "y", list: [{ a: 1 }] });
    expect(within(region).getByText("Max length").getAttribute("title")).toBe("maxLength");
    expect(within(region).getByText("Menu title")).toBeTruthy();
    expect(within(region).getByText("menu.start")).toBeTruthy();
  });

  it("numbers the elements of an array from one", async () => {
    const region = show({ list: [{ a: 1 }] });
    await userEvent.click(within(region).getByText("List"));
    expect(within(region).getByText("Item 1")).toBeTruthy();
  });

  it("writes empty texts and truth values in words", () => {
    const region = show({ note: "", on: true });
    expect(within(region).getByText("Empty text")).toBeTruthy();
    expect(within(region).getByText("Yes")).toBeTruthy();
  });
});

describe("humanize", () => {
  it("splits camel, snake and kebab case and leaves data keys alone", () => {
    expect(humanize("maxLength")).toBe("Max length");
    expect(humanize("max_length")).toBe("Max length");
    expect(humanize("max-length")).toBe("Max length");
    expect(humanize("id")).toBe("Id");
    expect(humanize("menu.start")).toBe("menu.start");
    expect(humanize("Already Fine")).toBe("Already Fine");
    expect(humanize("名前")).toBe("名前");
    expect(humanize("3d")).toBe("3d");
  });
});
