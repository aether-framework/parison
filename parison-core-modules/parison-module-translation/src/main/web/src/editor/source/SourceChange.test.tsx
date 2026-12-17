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
 * Tests of the developer's flow, rendered in the table editor against the SDK's fake host: a string whose source
 * change outdated translations, kept, restored or left for the translators; the notice that offers keeping the
 * translations right after a source edit, in the Work view and in the grid; read-only access; German and Japanese.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { cleanup, waitFor, within } from "@testing-library/react";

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

/** The hash of the earlier source "fire!", before a casing fix. */
const FIRE = textHash("fire!");

/** Two strings whose source changed after they were translated, and one that is current. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    {
      id: id(1),
      key: "shout.fire",
      texts: { en: { text: "Fire!" }, de: { text: "Feuer!", basis: FIRE }, ja: { text: "火！", basis: FIRE } },
      earlierSources: { [FIRE]: "fire!" },
      note: "Shouted when the beacon is lit",
    },
    {
      id: id(2),
      key: "shout.run",
      texts: { en: { text: "Run!" }, de: { text: "Lauf!", basis: textHash("Run") } },
      earlierSources: { [textHash("Run")]: "Run" },
      note: "Shouted when the bridge falls",
    },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden" }, ja: { text: "終了" } }, note: "Main menu" },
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
}

/**
 * Renders the editor with the source language as the working language, on the first string outdated by a change.
 *
 * @param options - the content, the role and the interface language
 * @returns the rendered view
 */
async function render(options: RenderOptions = {}) {
  const host = createFakeHost({ role: options.role, language: options.language });
  return renderView(tableEditor, {
    content: options.content ?? TABLE,
    module: definition,
    host,
    workingLanguage: "en",
    intent: { queue: "made-outdated", entry: id(1), scope: "en" },
  });
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Returns the block of the changed source.
 *
 * @param view - the view
 * @param name - its heading
 * @returns the block
 */
function block(view: View, name = "This change outdated translations"): HTMLElement {
  return view.getByRole("region", { name });
}

describe("the changed source", () => {
  test("shows what changed, where it outdated translations, and offers Keep translations as the one primary", async () => {
    const view = await render();
    await waitFor(() => expect(block(view)).toBeTruthy());
    const pane = block(view);
    expect(within(pane).getByText("F", { selector: "ins" })).toBeTruthy();
    expect(within(pane).getByText("Outdated in")).toBeTruthy();
    expect(within(pane).getByText("Only the casing changed; the translations probably still fit.")).toBeTruthy();
    expect(within(pane).getByText("German")).toBeTruthy();
    expect(within(pane).getByText("Japanese")).toBeTruthy();
    const keep = within(pane).getByRole("button", { name: "Keep translations" });
    const filled = [...view.container.querySelectorAll("button")].filter((button) => /(^|\s)bg-primary(\s|$)/.test(button.className));
    expect(filled).toEqual([keep]);
  });

  test("Keep translations makes every outdated translation current", async () => {
    const view = await render();
    await waitFor(() => expect(block(view)).toBeTruthy());
    await view.user.click(within(block(view)).getByRole("button", { name: "Keep translations" }));
    const table = view.content();
    const fire = table.entries[0];
    expect(fire === undefined ? null : [textState(table, fire, "de"), textState(table, fire, "ja")]).toEqual(["done", "done"]);
    expect(fire?.earlierSources).toBeUndefined();
    expect(view.host.toasts.at(-1)?.message).toBe("Kept 2 translations; they count as current.");
    await waitFor(() => expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Run!"));
    view.host.toasts.at(-1)?.action?.run();
    expect(view.content()).toEqual(TABLE);
  });

  test("Restore previous text puts the earlier source back and clears outdated", async () => {
    const view = await render();
    await waitFor(() => expect(block(view)).toBeTruthy());
    await view.user.click(within(block(view)).getByRole("button", { name: "Restore previous text" }));
    const table = view.content();
    const fire = table.entries[0];
    expect(fire?.texts["en"]?.text).toBe("fire!");
    expect(fire === undefined ? null : [textState(table, fire, "de"), textState(table, fire, "ja")]).toEqual(["done", "done"]);
    expect(view.queryByText(/someone else saved/i)).toBeNull();
    expect(view.host.toasts.at(-1)?.message).toBe("Put the previous source text back; its translations are current again.");
    await waitFor(() => expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Run!"));
    view.host.toasts.at(-1)?.action?.run();
    expect(view.content()).toEqual(TABLE);
  });

  test("Leave outdated moves on to the next string and changes nothing", async () => {
    const view = await render();
    await waitFor(() => expect(block(view)).toBeTruthy());
    await view.user.click(within(block(view)).getByRole("button", { name: "Leave outdated for translators" }));
    expect(view.content()).toEqual(TABLE);
    await waitFor(() => expect((view.getByRole("textbox") as HTMLTextAreaElement).value).toBe("Run!"));
  });

  test("lists each earlier text with its own restore when languages were outdated by different changes", async () => {
    const content: TranslationTable = {
      ...TABLE,
      entries: [
        {
          id: id(1),
          key: "shout.fire",
          texts: { en: { text: "Fire!!" }, de: { text: "Feuer!", basis: textHash("Fire!") }, ja: { text: "火！", basis: FIRE } },
          earlierSources: { [FIRE]: "fire!", [textHash("Fire!")]: "Fire!" },
          note: "Shouted",
        },
      ],
    };
    const view = await render({ content });
    const pane = await view.findByRole("region", { name: "Changes to this source outdated translations" });
    const restores = within(pane).getAllByRole("button", { name: "Restore this text" });
    expect(restores).toHaveLength(2);
    expect(within(pane).queryByRole("button", { name: "Restore previous text" })).toBeNull();
    await view.user.click(restores[1] as HTMLElement);
    expect(view.content().entries[0]?.texts["en"]?.text).toBe("fire!");
  });

  test("a viewer sees the change without the actions", async () => {
    const view = await render({ role: "VIEWER" });
    await waitFor(() => expect(block(view)).toBeTruthy());
    expect(within(block(view)).queryAllByRole("button")).toEqual([]);
  });
});

describe("after a source edit", () => {
  test("confirming an edited source in the Work view offers to keep the translations it outdated", async () => {
    const content: TranslationTable = {
      ...TABLE,
      entries: [{ id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden" }, ja: { text: "終了" } } }],
    };
    const host = createFakeHost();
    const view = await renderView(tableEditor, {
      content,
      module: definition,
      host,
      workingLanguage: "en",
      intent: { queue: "without-note", entry: id(3), scope: "en" },
    });
    const field = (await view.findByRole("textbox")) as HTMLTextAreaElement;
    await view.user.clear(field);
    await view.user.type(field, "Quit game");
    await view.user.keyboard("{Control>}{Enter}{/Control}");
    const toast = view.host.toasts.at(-1);
    expect(toast?.message).toBe("menu.quit: 2 translations are outdated by this change.");
    expect(toast?.action?.label).toBe("Keep translations");
    toast?.action?.run();
    const table = view.content();
    const quit = table.entries[0];
    expect(quit?.texts["en"]?.text).toBe("Quit game");
    expect(quit === undefined ? null : [textState(table, quit, "de"), textState(table, quit, "ja")]).toEqual(["done", "done"]);
  });

  test("editing a source cell in the grid offers it too, and nothing when no translation is affected", async () => {
    const host = createFakeHost();
    const view = await renderView(tableEditor, { content: TABLE, module: definition, host, workingLanguage: "de" });
    await view.user.click(view.getAllByRole("tab")[1] as HTMLElement);
    const cell = view.container.querySelector<HTMLElement>(`[data-cell="${id(3)} text:en"]`) as HTMLElement;
    await view.user.click(cell);
    await view.user.keyboard("{Enter}{Control>}a{/Control}Quit!{Enter}");
    expect(view.content().entries[2]?.texts["en"]?.text).toBe("Quit!");
    const toast = view.host.toasts.at(-1);
    expect(toast?.message).toBe("menu.quit: 2 translations are outdated by this change.");
    toast?.action?.run();
    const table = view.content();
    const quit = table.entries[2];
    expect(quit === undefined ? null : textState(table, quit, "ja")).not.toBe("outdated");
    const before = view.host.toasts.length;
    const keyCell = view.container.querySelector<HTMLElement>(`[data-cell="${id(3)} text:de"]`) as HTMLElement;
    await view.user.click(keyCell);
    await view.user.keyboard("{Enter}{Control>}a{/Control}Ende{Enter}");
    expect(view.host.toasts.length).toBe(before);
  });
});

describe("languages", () => {
  test("speaks German", async () => {
    const view = await render({ language: "de" });
    const pane = await view.findByRole("region", { name: "Durch diese Änderung sind Übersetzungen veraltet" });
    expect(within(pane).getByRole("button", { name: "Übersetzungen behalten" })).toBeTruthy();
    expect(within(pane).getByText("Veraltet in")).toBeTruthy();
  });

  test("speaks Japanese", async () => {
    const view = await render({ language: "ja" });
    const pane = await view.findByRole("region", { name: "この変更で翻訳が古くなりました" });
    expect(within(pane).getByRole("button", { name: "翻訳を維持" })).toBeTruthy();
    expect(within(pane).getByRole("button", { name: "以前のテキストに戻す" })).toBeTruthy();
  });
});
