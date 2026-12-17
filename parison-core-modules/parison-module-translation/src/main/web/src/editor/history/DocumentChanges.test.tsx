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
 * Tests of the work that the history makes possible: the changes drawer that "Since your last visit" opens, the
 * person's own changes and the filter for them, the newest source change first in *Made translations outdated*, and
 * selecting a whole queue for the bulk actions with their keys.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { cleanup, waitFor, within } from "@testing-library/react";

import { createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { RenderViewOptions } from "@parison/module-sdk/testing";

import definition, { tableEditor } from "../../index.ts";
import { textHash } from "../../hash.ts";
import type { TranslationTable } from "../../table.ts";

afterEach(() => {
  cleanup();
});

/**
 * Makes a valid entry id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** Three drafts and one outdated German text. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten", draft: true } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" }, de: { text: "Optionen", draft: true } } },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden", draft: true } } },
    { id: id(4), key: "shout.fire", texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: textHash("Fire") } }, earlierSources: { [textHash("Fire")]: "Fire" } },
    { id: id(5), key: "shout.ice", texts: { en: { text: "Ice!" }, de: { text: "Eis", basis: textHash("Ice") } }, earlierSources: { [textHash("Ice")]: "Ice" } },
  ],
};

/** The signed-in person. */
const ME = { username: "erik", displayName: "Erik" };

/** Mara, another member. */
const MARA = { username: "mara", displayName: "Mara" };

/**
 * Renders the editor on the Work view.
 *
 * @param options - further options of `renderView`
 * @returns the rendered view
 */
function render(options: Partial<RenderViewOptions<TranslationTable>> = {}) {
  return renderView(tableEditor, { workingLanguage: "de", host: createFakeHost({ user: ME }), ...options, content: TABLE, module: definition });
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Adds changes to the fake server's history and lets the view read them.
 *
 * @param view - the view
 * @param changes - the changes
 */
async function seed(view: View, changes: readonly Parameters<View["host"]["server"]["addHistory"]>[1][]): Promise<void> {
  for (const change of changes) {
    view.host.server.addHistory(view.documentId, change);
  }
  view.host.server.edit(view.documentId, (content) => content);
  await view.document.refresh();
}

describe("the changes since a visit", () => {
  test("open from the start page's intent on one person's changes since then, and lead to the string", async () => {
    const now = Date.now();
    const visit = new Date(now - 60 * 60 * 1000).toISOString();
    const view = await render();
    await seed(view, [
      { path: ["entries", { id: id(3) }, "texts", "de", "text"], before: "Ende", after: "Beenden", at: now - 2 * 60 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(2) }, "texts", "de", "text"], before: "Optione", after: "Optionen", at: now - 10 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(1) }, "texts", "de", "text"], before: "Start", after: "Starten", at: now - 5 * 60 * 1000 },
    ]);
    view.host.openDocument(view.documentId, { historyBy: "mara", historySince: visit });

    const drawer = await view.findByRole("complementary", { name: "Changes by Mara" });
    expect(within(drawer).getByText(/^Since /)).toBeTruthy();
    const go = await within(drawer).findByRole("button", { name: "Go to “Options”" });
    expect(within(drawer).queryByRole("button", { name: "Go to “Quit”" })).toBeNull();
    expect(within(drawer).queryByRole("button", { name: "Go to “Start”" })).toBeNull();
    await view.user.click(go);
    expect(view.getByRole("textbox", { name: "Translation into German" })).toHaveProperty("value", "Optionen");
    expect(view.getByText("All strings · 2 of 5")).toBeTruthy();
    await view.user.click(within(drawer).getByRole("button", { name: /^Close/ }));
    expect(view.queryByRole("complementary", { name: /^Changes/ })).toBeNull();
  });

  test("switch from one person to everyone in the same time span, and back", async () => {
    const now = Date.now();
    const visit = new Date(now - 60 * 60 * 1000).toISOString();
    const view = await render();
    await seed(view, [
      { path: ["entries", { id: id(3) }, "texts", "de", "text"], before: "Ende", after: "Beenden", at: now - 2 * 60 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(2) }, "texts", "de", "text"], before: "Optione", after: "Optionen", at: now - 10 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(1) }, "texts", "de", "text"], before: "Start", after: "Starten", at: now - 5 * 60 * 1000, by: ME },
    ]);
    view.host.openDocument(view.documentId, { historyBy: "mara", historySince: visit });

    const drawer = await view.findByRole("complementary", { name: "Changes by Mara" });
    const whose = within(drawer).getByRole("group", { name: "Whose changes" });
    await waitFor(() => expect(within(whose).getByRole("button", { name: "Mara" }).getAttribute("aria-pressed")).toBe("true"));
    expect(within(drawer).queryByRole("button", { name: "Go to “Start”" })).toBeNull();

    await view.user.click(within(whose).getByRole("button", { name: "Everyone" }));
    const everyone = await view.findByRole("complementary", { name: "Changes" });
    expect(within(everyone).getByText(/^Since /)).toBeTruthy();
    expect(await within(everyone).findByRole("button", { name: "Go to “Start”" })).toBeTruthy();
    expect(within(everyone).getByRole("button", { name: "Go to “Options”" })).toBeTruthy();
    // The time span stays: a change before the visit is still left out.
    expect(within(everyone).queryByRole("button", { name: "Go to “Quit”" })).toBeNull();
    expect(within(everyone).getByRole("button", { name: "Everyone" }).getAttribute("aria-pressed")).toBe("true");

    await view.user.click(within(everyone).getByRole("button", { name: "Mara" }));
    const again = await view.findByRole("complementary", { name: "Changes by Mara" });
    await waitFor(() => expect(within(again).queryByRole("button", { name: "Go to “Start”" })).toBeNull());
  });

  test("offer no choice of person when opened on everyone's changes", async () => {
    const view = await renderView(tableEditor, { workingLanguage: "de", content: TABLE, module: definition, intent: { historySince: "2020-01-01T00:00:00Z" } });
    const drawer = await view.findByRole("complementary", { name: "Changes" });
    expect(within(drawer).queryByRole("group", { name: "Whose changes" })).toBeNull();
  });

  test("show in the grid's panel place too", async () => {
    const view = await renderView(tableEditor, { workingLanguage: "de", content: TABLE, module: definition, intent: { historySince: "2020-01-01T00:00:00Z" } });
    await view.user.click(view.getByRole("tab", { name: "Grid" }));
    const drawer = await view.findByRole("complementary", { name: "Changes" });
    expect(within(drawer).getByText(/^Since /)).toBeTruthy();
  });
});

describe("an agent's changes", () => {
  test("narrow the drawer to one agent's changes, keep every agent offered, and go back to everyone", async () => {
    const now = Date.now();
    const claude = { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "u-mara", personName: "Mara" };
    const lektor = { connectionId: "c-2", name: "Lektor-Bot", ownParticipant: true, personId: "u-erik", personName: "Erik" };
    const view = await renderView(tableEditor, { workingLanguage: "de", content: TABLE, module: definition, host: createFakeHost({ user: ME }),
      intent: { historySince: new Date(now - 60 * 60 * 1000).toISOString() } });
    await seed(view, [
      { path: ["entries", { id: id(1) }, "texts", "de", "text"], before: "Start", after: "Starten", at: now - 30 * 60 * 1000, by: { ...MARA, agent: claude } },
      { path: ["entries", { id: id(2) }, "texts", "de", "text"], before: "Optione", after: "Optionen", at: now - 20 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(3) }, "texts", "de", "text"], before: "Ende", after: "Beenden", at: now - 10 * 60 * 1000, by: { ...ME, agent: lektor } },
    ]);
    const drawer = await view.findByRole("complementary", { name: "Changes" });
    expect(await within(drawer).findByRole("button", { name: "Go to “Options”" })).toBeTruthy();
    const picker = within(drawer).getByRole("combobox", { name: "Changes by" });

    await view.user.click(picker);
    await view.user.click(await view.findByRole("option", { name: "Mara (via Claude)" }));
    await waitFor(() => expect(within(drawer).queryByRole("button", { name: "Go to “Options”" })).toBeNull());
    expect(within(drawer).getByRole("button", { name: "Go to “Start”" })).toBeTruthy();
    expect(within(drawer).queryByRole("button", { name: "Go to “Quit”" })).toBeNull();

    // The other agent is still offered although the narrowed list no longer holds its change.
    await view.user.click(within(drawer).getByRole("combobox", { name: "Changes by" }));
    await view.user.click(await view.findByRole("option", { name: "Lektor-Bot (for Erik)" }));
    expect(await within(drawer).findByRole("button", { name: "Go to “Quit”" })).toBeTruthy();
    await waitFor(() => expect(within(drawer).queryByRole("button", { name: "Go to “Start”" })).toBeNull());

    await view.user.click(within(drawer).getByRole("combobox", { name: "Changes by" }));
    await view.user.click(await view.findByRole("option", { name: "Everyone’s changes" }));
    expect(await within(drawer).findByRole("button", { name: "Go to “Options”" })).toBeTruthy();
    expect(within(drawer).getByRole("button", { name: "Go to “Start”" })).toBeTruthy();
  });

  test("offer no agent filter while no agent changed anything", async () => {
    const view = await renderView(tableEditor, { workingLanguage: "de", content: TABLE, module: definition, intent: { historySince: "2020-01-01T00:00:00Z" } });
    const drawer = await view.findByRole("complementary", { name: "Changes" });
    expect(within(drawer).queryByRole("combobox", { name: "Changes by" })).toBeNull();
  });
});

describe("the person's own changes", () => {
  test("say who changed a string and when, and filter the list to them", async () => {
    const view = await render();
    await seed(view, [{ path: ["entries", { id: id(2) }, "texts", "de", "text"], before: "Optione", after: "Optionen", at: Date.now() - 60_000, by: ME }]);
    const list = view.getByRole("listbox", { name: "To translate in German" });
    await waitFor(() => expect(within(list).getByText(/^Changed by you · /)).toBeTruthy());
    await view.user.click(view.getByRole("button", { name: "Only my changes" }));
    expect(within(view.getByRole("listbox", { name: "To translate in German" })).getAllByRole("option")).toHaveLength(1);
    expect(view.getByRole("button", { name: "Only my changes" }).getAttribute("aria-pressed")).toBe("true");
  });

  test("have a chip in the grid that combines with the queues", async () => {
    const view = await render();
    await seed(view, [{ path: ["entries", { id: id(4) }, "texts", "de", "text"], before: "Feu", after: "Feuer", at: Date.now() - 60_000, by: ME }]);
    await view.user.click(view.getByRole("tab", { name: "Grid" }));
    const chip = await view.findByRole("button", { name: /^Only my changes/ });
    await view.user.click(chip);
    expect(chip.getAttribute("aria-pressed")).toBe("true");
    expect(view.getByText("1 of 5 shown", { exact: false })).toBeTruthy();
  });
});

describe("made translations outdated", () => {
  test("lists the newest source change first", async () => {
    const view = await render({ workingLanguage: "en" });
    await seed(view, [
      { path: ["entries", { id: id(4) }, "texts", "en", "text"], before: "Fire", after: "Fire!", at: Date.now() - 60 * 60 * 1000, by: MARA },
      { path: ["entries", { id: id(5) }, "texts", "en", "text"], before: "Ice", after: "Ice!", at: Date.now() - 60 * 1000, by: MARA },
    ]);
    await view.user.click(within(view.getByRole("group", { name: /^Work in/ })).getByRole("button", { name: /^Made translations outdated/ }));
    const list = view.getByRole("listbox", { name: /^Made translations outdated/ });
    await waitFor(() => expect(within(list).getAllByRole("option").map((option) => option.textContent?.slice(0, 4))).toEqual(["Ice!", "Fire"]));
  });
});

describe("a whole queue at once", () => {
  test("is selected from the queue, and the frequent actions have keys", async () => {
    const view = await render();
    await view.user.click(view.getByRole("button", { name: "Select all 3 strings in To translate" }));
    const bar = view.getByRole("group", { name: /selected strings|Bulk/i });
    expect(within(bar).getByText("3 selected")).toBeTruthy();
    const confirm = within(bar).getByRole("button", { name: /^Confirm/ });
    expect(confirm.getAttribute("aria-keyshortcuts")).toBe("Alt+Shift+Enter");
    view.getByRole("listbox", { name: "To translate in German" }).focus();
    await view.user.keyboard("{Alt>}{Shift>}{Enter}{/Shift}{/Alt}");
    expect(view.content().entries.slice(0, 3).every((entry) => entry.texts["de"]?.draft !== true)).toBe(true);
    expect(view.host.toasts.at(-1)?.message).toMatch(/^Confirmed 3/);
  });
});
