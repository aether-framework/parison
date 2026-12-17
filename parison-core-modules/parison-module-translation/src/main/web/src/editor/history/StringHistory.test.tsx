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
 * Tests of a string's history in the editor, against the fake host's journal: the History button and its count, the
 * drawer from focus mode with its keyboard path, a restore that is saved as a restore and can be undone, and the
 * History tab of the entry panel.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { cleanup, within } from "@testing-library/react";

import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";

import definition, { tableEditor } from "../../index.ts";
import type { TranslationTable } from "../../table.ts";

afterEach(() => {
  cleanup();
});

const ENTRY = "01900000-0000-7000-8000-000000000001";

/** One string, not yet in German. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de"],
  entries: [{ id: ENTRY, key: "shout.fire", texts: { en: { text: "Fire!" } } }],
};

/**
 * Renders the editor on the Work view, working in German.
 *
 * @returns the rendered view
 */
function render() {
  return renderView(tableEditor, { content: TABLE, module: definition, workingLanguage: "de" });
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Types a German text into the focus field and lets it save.
 *
 * @param view - the view
 * @param text - the text
 */
async function write(view: View, text: string): Promise<void> {
  const field = view.getByRole("textbox", { name: "Translation into German" });
  await view.user.clear(field);
  await view.user.type(field, text);
  await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
}

describe("the history in focus mode", () => {
  test("counts the changes, opens with Alt+Shift+H and closes with Escape back to its button", async () => {
    const view = await render();
    expect(await view.findByRole("button", { name: "History" })).toBeTruthy();
    await write(view, "Feuer!");
    const button = await view.findByRole("button", { name: "History (1)" });
    expect(button.getAttribute("aria-expanded")).toBe("false");
    await view.user.click(view.getByRole("textbox", { name: "Translation into German" }));
    await view.user.keyboard("{Alt>}{Shift>}H{/Shift}{/Alt}");
    const drawer = view.getByRole("complementary", { name: "History — German · Fire!" });
    const person = view.host.server.history(view.documentId)[0]?.user?.displayName ?? "";
    expect(within(drawer).getByText(person)).toBeTruthy();
    expect(within(drawer).getByText("Draft")).toBeTruthy();
    expect(view.container.ownerDocument.activeElement?.tagName).toBe("H2");
    await view.user.keyboard("{Escape}");
    expect(view.queryByRole("complementary", { name: /^History/ })).toBeNull();
    expect(view.container.ownerDocument.activeElement).toBe(view.getByRole("button", { name: "History (1)" }));
  });

  test("restores an earlier text as one undoable change saved as a restore", async () => {
    const view = await render();
    await write(view, "Feuer!");
    // A later edit, more than ten minutes on, is a change of its own.
    await view.host.clock.advance(11 * 60 * 1000);
    await write(view, "Brand!");
    await view.user.click(await view.findByRole("button", { name: "History (2)" }));
    const drawer = view.getByRole("complementary", { name: /^History/ });
    const restores = within(drawer).getAllByRole("button", { name: "Restore this" });
    expect(restores).toHaveLength(1);
    await view.user.click(restores[0] as HTMLElement);
    await view.host.clock.advance(0);
    expect(view.content().entries[0]?.texts["de"]).toMatchObject({ text: "Feuer!", draft: true });
    expect(view.host.server.saves.at(-1)?.kind).toBe("restore");
    const toast = view.host.toasts.at(-1);
    expect(toast?.message).toMatch(/^Restored the German text of /);
    expect(await within(drawer).findByText("Restored an earlier version")).toBeTruthy();
    toast?.action?.run();
    expect(view.content().entries[0]?.texts["de"]?.text).toBe("Brand!");
  });

  test("shows no Restore to a reader", async () => {
    const view = await renderView(tableEditor, { content: TABLE, module: definition, workingLanguage: "de", role: "VIEWER" });
    view.host.server.edit(view.documentId, (content) => ({
      ...(content as TranslationTable),
      entries: [{ id: ENTRY, key: "shout.fire", texts: { en: { text: "Fire!" }, de: { text: "Feuer" } } }],
    }));
    await view.document.refresh();
    view.host.server.edit(view.documentId, (content) => ({
      ...(content as TranslationTable),
      entries: [{ id: ENTRY, key: "shout.fire", texts: { en: { text: "Fire!" }, de: { text: "Brand" } } }],
    }), { username: "mara", displayName: "Mara" });
    await view.document.refresh();
    await view.user.click(await view.findByRole("button", { name: "History (2)" }));
    const drawer = view.getByRole("complementary", { name: /^History/ });
    expect(within(drawer).getByText("Mara")).toBeTruthy();
    expect(within(drawer).queryByRole("button", { name: "Restore this" })).toBeNull();
  });
});

describe("the History tab of the entry panel", () => {
  test("lists every language's changes of the entry", async () => {
    const view = await render();
    await write(view, "Feuer!");
    await view.user.click(view.getAllByRole("tab")[1] as HTMLElement);
    const cell = view.container.ownerDocument.querySelector<HTMLElement>(`[data-cell="${ENTRY} text:de"]`);
    await view.user.click(cell as HTMLElement);
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    const panel = view.getByRole("complementary", { name: /Details/ });
    await view.user.click(await within(panel).findByRole("tab", { name: "History (1)" }));
    expect(await within(panel).findByText("German")).toBeTruthy();
    expect(within(panel).getByRole("combobox", { name: "Show" })).toBeTruthy();
  });

  test("opens on the history with the focus view's key, Alt+Shift+H", async () => {
    const view = await render();
    await write(view, "Feuer!");
    await view.user.click(view.getAllByRole("tab")[1] as HTMLElement);
    const cell = view.container.ownerDocument.querySelector<HTMLElement>(`[data-cell="${ENTRY} text:de"]`);
    await view.user.click(cell as HTMLElement);
    await view.user.keyboard("{Alt>}{Shift>}H{/Shift}{/Alt}");
    const panel = view.getByRole("complementary", { name: /Details/ });
    expect(within(panel).getByRole("tab", { name: "History (1)" }).getAttribute("aria-selected")).toBe("true");
  });
});
