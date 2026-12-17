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
 * Tests of the grid's bulk bar, rendered in the table editor against the SDK's fake host: every action with its
 * count, its one undo step and the Undo in its notice, the questions before the destructive ones, the dialogs that
 * ask for a value, read-only access, and the bar in German and Japanese.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { cleanup, within } from "@testing-library/react";

import { createFakeHost, renderView } from "@parison/module-sdk/testing";

import { textHash } from "../../hash.ts";
import definition, { tableEditor } from "../../index.ts";
import { textState } from "../../states.ts";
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

/** The hash of the earlier source "Fire". */
const FIRE = textHash("Fire");

/** A table with review on and one German string in every open state. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  review: true,
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten", draft: true }, ja: { text: "スタート" } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" }, ja: { text: "設定" } } },
    {
      id: id(3),
      key: "menu.fire",
      texts: { en: { text: "Fire!" }, de: { text: "Feuer!", basis: FIRE }, ja: { text: "火！", basis: FIRE } },
      earlierSources: { [FIRE]: "Fire" },
    },
    { id: id(4), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden", basis: textHash("Quit") } } },
  ],
};

/** The options of {@link render}. */
interface RenderOptions {
  /** The content. */
  readonly content?: TranslationTable;
  /** The person's role. */
  readonly role?: "VIEWER" | "EDITOR";
  /** The interface language. */
  readonly language?: string;
  /** The answer to every confirmation. */
  readonly confirm?: boolean;
}

/**
 * Renders the editor in German as the working language and switches it to the grid.
 *
 * @param options - the content, the role, the language and the answer to confirmations
 * @returns the rendered view
 */
async function render(options: RenderOptions = {}) {
  const host = createFakeHost({ confirm: options.confirm ?? true, role: options.role, language: options.language });
  const view = await renderView(tableEditor, { content: options.content ?? TABLE, module: definition, host, workingLanguage: "de" });
  const grid = view.getAllByRole("tab")[1];
  if (grid === undefined) {
    throw new Error("no Grid tab");
  }
  await view.user.click(grid);
  return view;
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Selects strings by their keys from their boxes in the selection column.
 *
 * @param view - the view
 * @param keys - the keys
 */
async function select(view: View, ...keys: string[]): Promise<void> {
  for (const key of keys) {
    await view.user.click(view.getByRole("checkbox", { name: `Select ${key}` }));
  }
}

/**
 * Returns the bulk bar.
 *
 * @param view - the view
 * @returns the bar
 */
function bar(view: View): HTMLElement {
  return view.getByRole("group", { name: "Change the selected strings" });
}

/**
 * Opens the bar's More menu.
 *
 * @param view - the view
 */
async function more(view: View): Promise<void> {
  await view.user.click(within(bar(view)).getByRole("button", { name: "More" }));
}

/**
 * Runs the Undo of the latest notice.
 *
 * @param view - the view
 */
function undoFromToast(view: View): void {
  const toast = view.host.toasts.at(-1);
  expect(toast?.action?.label).toBe("Undo");
  toast?.action?.run();
}

describe("the bar", () => {
  test("appears with a selection, counts it, offers each action with its count, and has no primary", async () => {
    const view = await render();
    expect(view.queryByRole("group", { name: "Change the selected strings" })).toBeNull();
    await select(view, "menu.start", "menu.options", "menu.fire", "menu.quit");
    const strip = bar(view);
    expect(within(strip).getByText("4 selected")).toBeTruthy();
    const names = within(strip).getAllByRole("button").map((button) => button.getAttribute("aria-label") ?? button.textContent);
    expect(names).toEqual(["Confirm 1 German draft", "Keep all translations of 1 string", "Approve 1 German text", "More", "Clear selection"]);
    expect([...strip.querySelectorAll("button")].filter((button) => /(^|\s)bg-primary(\s|$)/.test(button.className))).toEqual([]);
  });

  test("hides an action that applies to none of the selected strings", async () => {
    const view = await render();
    await select(view, "menu.options");
    expect(within(bar(view)).queryByRole("button", { name: /Confirm/ })).toBeNull();
    expect(within(bar(view)).queryByRole("button", { name: /Keep/ })).toBeNull();
    await more(view);
    expect(await view.findByRole("menuitem", { name: "Copy source into 1 empty text" })).toBeTruthy();
    expect(view.queryByRole("menuitem", { name: /Clear/ })).toBeNull();
  });

  test("clears the selection from its close button", async () => {
    const view = await render();
    await select(view, "menu.start");
    await view.user.click(within(bar(view)).getByRole("button", { name: "Clear selection" }));
    expect(view.queryByRole("group", { name: "Change the selected strings" })).toBeNull();
  });
});

describe("actions", () => {
  test("Confirm drafts confirms them as one undo step, and the notice's Undo puts them back", async () => {
    const view = await render();
    await select(view, "menu.start", "menu.options");
    await view.user.click(within(bar(view)).getByRole("button", { name: "Confirm 1 German draft" }));
    expect(view.content().entries[0]?.texts["de"]?.draft).toBeUndefined();
    expect(view.host.toasts.at(-1)?.message).toBe("Confirmed 1 draft in German.");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("one Ctrl+Z undoes a whole bulk action", async () => {
    const view = await render();
    await select(view, "menu.start", "menu.options", "menu.fire", "menu.quit");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Set speaker…" }));
    await view.user.type(view.getByRole("textbox", { name: "Speaker" }), "Mira{Enter}");
    expect(view.content().entries.every((entry) => entry.speaker === "Mira")).toBe(true);
    const cell = view.container.querySelector<HTMLElement>(`[data-cell="${id(2)} text:de"]`);
    await view.user.click(cell as HTMLElement);
    await view.user.keyboard("{Control>}z{/Control}");
    expect(view.content()).toEqual(TABLE);
  });

  test("Keep translations makes the outdated strings current in every language", async () => {
    const view = await render();
    await select(view, "menu.fire", "menu.quit");
    await view.user.click(within(bar(view)).getByRole("button", { name: "Keep all translations of 1 string" }));
    const table = view.content();
    const fire = table.entries[2];
    expect(fire === undefined ? null : [textState(table, fire, "de"), textState(table, fire, "ja")]).toEqual(["review", "review"]);
    expect(fire?.earlierSources).toBeUndefined();
    expect(view.host.toasts.at(-1)?.message).toBe("Kept the translations of 1 string; they count as current.");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("Approve approves the texts waiting for a review", async () => {
    const view = await render();
    await select(view, "menu.quit");
    await view.user.click(within(bar(view)).getByRole("button", { name: "Approve 1 German text" }));
    const table = view.content();
    const quit = table.entries[3];
    expect(quit === undefined ? null : textState(table, quit, "de")).toBe("done");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("Copy source fills the empty texts of the working language", async () => {
    const view = await render();
    await select(view, "menu.options", "menu.start");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Copy source into 1 empty text" }));
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Options");
    expect(view.content().entries[0]?.texts["de"]?.text).toBe("Starten");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("Set maximum length asks for a whole number, starts from the shared value and removes the limit when empty", async () => {
    const view = await render();
    await select(view, "menu.start", "menu.quit");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Set maximum length…" }));
    const field = view.getByRole("textbox", { name: "Characters at most" });
    await view.user.type(field, "0{Enter}");
    expect(view.getByRole("alert").textContent).toBe("Use a whole number from 1 to 10,000, or leave the field empty.");
    expect(view.content()).toEqual(TABLE);
    await view.user.clear(field);
    await view.user.type(field, "12");
    await view.user.click(view.getByRole("button", { name: "Set length" }));
    expect(view.content().entries.map((entry) => entry.maxLength)).toEqual([12, undefined, undefined, 12]);
    expect(view.host.toasts.at(-1)?.message).toBe("2 strings may now be at most 12 characters long.");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Set maximum length…" }));
    const again = view.getByRole("textbox", { name: "Characters at most" });
    expect((again as HTMLInputElement).value).toBe("12");
    await view.user.clear(again);
    await view.user.click(view.getByRole("button", { name: "Remove limit" }));
    expect(view.content()).toEqual(TABLE);
  });

  test("Set speaker refuses a name that is too long and cancels without a change", async () => {
    const view = await render();
    await select(view, "menu.start");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Set speaker…" }));
    await view.user.type(view.getByRole("textbox", { name: "Speaker" }), `${"x".repeat(101)}{Enter}`);
    expect(view.getByRole("alert").textContent).toBe("Use at most 100 characters, without line breaks.");
    await view.user.click(view.getByRole("button", { name: "Cancel" }));
    expect(view.queryByRole("dialog")).toBeNull();
    expect(view.content()).toEqual(TABLE);
  });

  test("Clear translations asks first, naming what is lost, and does nothing when declined", async () => {
    const view = await render({ confirm: false });
    await select(view, "menu.start", "menu.options", "menu.fire");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Clear 2 German texts…" }));
    await view.host.clock.advance(0);
    const asked = view.host.confirmations.at(-1);
    expect(asked?.title).toBe("Clear 2 German texts?");
    expect(asked?.consequence).toBe("2 translations are deleted; Undo in the notice that follows brings them back.");
    expect(asked?.confirmLabel).toBe("Clear 2 texts");
    expect(asked?.destructive).toBe(true);
    expect(view.content()).toEqual(TABLE);
  });

  test("Clear translations clears the working language once confirmed, and Undo brings the texts back", async () => {
    const view = await render();
    await select(view, "menu.start", "menu.fire");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Clear 2 German texts…" }));
    await view.host.clock.advance(0);
    expect(view.content().entries[0]?.texts["de"]).toBeUndefined();
    expect(view.content().entries[2]?.texts["ja"]?.text).toBe("火！");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("Delete strings asks with the count, deletes them in every language, and Undo puts them back in place", async () => {
    const view = await render();
    await select(view, "menu.options", "menu.fire");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Delete 2 strings in every language…" }));
    await view.host.clock.advance(0);
    const asked = view.host.confirmations.at(-1);
    expect(asked?.title).toBe("Delete 2 strings?");
    expect(asked?.consequence).toBe("2 strings and their texts in 3 languages are deleted; Undo in the notice that follows brings them back.");
    expect(view.content().entries.map((entry) => entry.key)).toEqual(["menu.start", "menu.quit"]);
    expect(view.queryByRole("group", { name: "Change the selected strings" })).toBeNull();
    expect(view.host.toasts.at(-1)?.message).toBe("Deleted 2 strings.");
    undoFromToast(view);
    expect(view.content()).toEqual(TABLE);
  });

  test("an Undo keeps a string someone changed since, and says so", async () => {
    const view = await render();
    await select(view, "menu.start", "menu.quit");
    await more(view);
    await view.user.click(await view.findByRole("menuitem", { name: "Set speaker…" }));
    await view.user.type(view.getByRole("textbox", { name: "Speaker" }), "Mira{Enter}");
    const undo = view.host.toasts.at(-1)?.action;
    await view.user.click(view.container.querySelector<HTMLElement>(`[data-cell="${id(4)} text:de"]`) as HTMLElement);
    await view.user.keyboard("{Enter}{Control>}a{/Control}Verlassen{Enter}");
    undo?.run();
    expect(view.content().entries[0]?.speaker).toBeUndefined();
    expect(view.content().entries[3]?.speaker).toBe("Mira");
    expect(view.content().entries[3]?.texts["de"]?.text).toBe("Verlassen");
    expect(view.host.toasts.at(-1)?.message).toBe("Undone, except 1 string someone changed since; it keeps that change.");
  });
});

describe("read-only access", () => {
  test("a viewer can select and clear the selection, but gets no actions", async () => {
    const view = await render({ role: "VIEWER" });
    await select(view, "menu.start", "menu.fire");
    const strip = bar(view);
    expect(within(strip).getByText("Read only: you can select and copy, not change.")).toBeTruthy();
    expect(within(strip).getAllByRole("button").map((button) => button.getAttribute("aria-label"))).toEqual(["Clear selection"]);
    expect(view.content()).toEqual(TABLE);
  });
});

describe("languages", () => {
  test("speaks German", async () => {
    const view = await render({ language: "de" });
    await view.user.click(view.getByRole("checkbox", { name: "menu.start auswählen" }));
    const strip = view.getByRole("group", { name: "Ausgewählte Texte ändern" });
    expect(within(strip).getByRole("button", { name: "1 Entwurf auf Deutsch bestätigen" })).toBeTruthy();
    expect(within(strip).getByRole("button", { name: "Mehr" })).toBeTruthy();
  });

  test("speaks Japanese", async () => {
    const view = await render({ language: "ja" });
    await view.user.click(view.getByRole("checkbox", { name: "menu.startを選択" }));
    const strip = view.getByRole("group", { name: "選択した文字列を変更" });
    expect(within(strip).getByRole("button", { name: "ドイツ語の下書き1件を確定" })).toBeTruthy();
  });
});
