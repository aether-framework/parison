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
 * Tests of the Grid view of the translation table editor, rendered against the SDK's fake host: the columns and the
 * states of the cells, keyboard movement and F8, editing and undo, the details panel, strings and languages, the
 * search and the queue chips, selection, read-only access, notices about other people's changes, windowing, and the
 * columns other modules contribute.
 *
 * @packageDocumentation
 */

import { createElement } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";

import { contribute, defineMessages, defineModule, useLanguage } from "@parison/module-sdk";
import { DOCUMENT_TIMING, createFakeHost, renderView } from "@parison/module-sdk/testing";
import type { FakeLivePeer, FakeModule } from "@parison/module-sdk/testing";

import type { EntryCellProps, EntryColumn, EntryColumnImplementation } from "../api.ts";
import definition, { tableEditor } from "../index.ts";
import type { TranslationEntry, TranslationTable, TranslationText } from "../table.ts";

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

/** A small table: English source, German and Japanese with gaps. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" }, ja: { text: "設定" } }, note: "Main menu" },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden" } } },
  ],
};

/** Who deletes. */
const JONA = { id: "u-jona", username: "jona", displayName: "Jona", role: "USER" } as const;

/** The options of {@link render}. */
interface RenderOptions {
  /** The content. */
  readonly content?: TranslationTable;
  /** The person's role. */
  readonly role?: "VIEWER" | "EDITOR";
  /** The interface language. */
  readonly language?: string;
  /** The working language. */
  readonly workingLanguage?: string;
  /** Other modules present in the project. */
  readonly modules?: readonly FakeModule[];
  /** The project's languages; none by default. */
  readonly projectLanguages?: { readonly source: string | null; readonly languages: readonly string[] };
  /** The person's chosen activities; none chosen by default. */
  readonly personActivities?: readonly string[] | null;
  /** How the host answers questions; yes by default. */
  readonly confirm?: boolean;
}

/**
 * Renders the editor and switches it to the grid.
 *
 * @param options - the content, the role, the languages and other modules
 * @returns the rendered view
 */
async function render(options: RenderOptions = {}) {
  const view = await renderView(tableEditor, {
    content: options.content ?? TABLE,
    module: definition,
    role: options.role,
    language: options.language,
    workingLanguage: options.workingLanguage,
    modules: options.modules,
    host:
      options.projectLanguages === undefined && options.personActivities === undefined && options.confirm === undefined
        ? undefined
        : createFakeHost({
            role: options.role,
            language: options.language,
            workingLanguage: options.workingLanguage,
            projectLanguages: options.projectLanguages,
            personActivities: options.personActivities,
            confirm: options.confirm,
          }),
  });
  // The editor opens on the Work view; these tests are about the grid, the second view.
  const grid = view.getAllByRole("tab")[1];
  if (grid === undefined) {
    throw new Error("no Grid tab");
  }
  await view.user.click(grid);
  return view;
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Finds a cell by its row and column.
 *
 * @param view - the view
 * @param row - the entry id
 * @param column - the column id, such as `text:de`
 * @returns the cell
 */
function cell(view: View, row: string, column: string): HTMLElement {
  const found = view.container.ownerDocument.querySelector<HTMLElement>(`[data-cell="${row} ${column}"]`);
  if (found === null) {
    throw new Error(`no cell ${row} ${column}`);
  }
  return found;
}

/**
 * Returns the cell that has the DOM focus.
 *
 * @param view - the view
 * @returns the `data-cell` of the focused element, or `null`
 */
function focused(view: View): string | null {
  return view.container.ownerDocument.activeElement?.getAttribute("data-cell") ?? null;
}

/**
 * Returns the keys of the rows the grid shows, in order.
 *
 * @param view - the view
 * @returns the keys, read from the source cells' second line
 */
function shownKeys(view: View): string[] {
  return [...view.container.querySelectorAll<HTMLElement>('[role="row"][data-row-id]')].map(
    (row) => row.querySelector<HTMLElement>("p[title]")?.getAttribute("title") ?? "",
  );
}

/**
 * Returns the texts of the column headers, after the selection column.
 *
 * @param view - the view
 * @returns the texts
 */
function headers(view: View): string[] {
  return within(view.getByRole("grid"))
    .getAllByRole("columnheader")
    .slice(1)
    .map((header) => header.textContent ?? "");
}

describe("the grid", () => {
  test.each([
    ["en", "Translations of Document"],
    ["de", "Übersetzungen von Document"],
    ["ja", "Documentの翻訳"],
  ])("is named after its table in %s", async (language, name) => {
    const view = await render({ language });
    expect(view.getByRole("grid", { name })).toBeTruthy();
  });

  test("leads with the source and the working language, without number, key or note columns", async () => {
    const view = await render();
    const grid = view.getByRole("grid");
    expect(grid.getAttribute("aria-rowcount")).toBe("4");
    const texts = headers(view);
    expect(texts).toHaveLength(3);
    expect(texts[0]).toContain("English");
    expect(texts[0]).toContain("source");
    expect(texts[1]).toContain("German");
    expect(texts[1]).toContain("Deutsch");
    expect(texts[2]).toContain("Japanese");
    expect(texts.join(" ")).not.toMatch(/Key|Note|#/);
    expect(within(grid).queryAllByRole("rowheader")).toHaveLength(0);

    const japaneseFirst = await (async () => {
      cleanup();
      return render({ workingLanguage: "ja" });
    })();
    expect(headers(japaneseFirst)[1]).toContain("Japanese");
    expect(headers(japaneseFirst)[2]).toContain("German");
  });

  test("puts the key under the source text and the note behind an icon", async () => {
    const view = await render();
    const source = cell(view, id(2), "text:en");
    expect(source.textContent).toContain("Options");
    expect(source.textContent).toContain("menu.options");
    expect(within(source).getByText("Note: Main menu")).toBeTruthy();
    expect(within(source).getByTitle("menu.options")).toBeTruthy();
  });

  test("names the state of every open text, and marks finished ones with a check only", async () => {
    const table: TranslationTable = {
      ...TABLE,
      entries: [
        ...TABLE.entries,
        { id: id(4), key: "menu.load", texts: { en: { text: "Load" }, de: { text: "Laden", draft: true } } },
      ],
    };
    const view = await render({ content: table });
    expect(cell(view, id(2), "text:de").textContent).toBe("Missing");
    expect(cell(view, id(2), "text:de").querySelector('svg[data-state="missing"]')).not.toBeNull();
    expect(cell(view, id(4), "text:de").textContent).toBe("LadenDraft");
    expect(cell(view, id(1), "text:de").textContent).toBe("Starten");
    expect(within(cell(view, id(1), "text:de")).getByRole("img", { name: "Done" })).toBeTruthy();
  });

  test("heads every language with its bar and its most urgent open count", async () => {
    const view = await render();
    const german = within(view.getByRole("grid")).getAllByRole("columnheader")[2] as HTMLElement;
    expect(within(german).getByRole("img", { name: /To translate: 1/ })).toBeTruthy();
    expect(within(german).getAllByRole("img").some((each) => each.getAttribute("aria-label")?.includes("2 of 3 done"))).toBe(true);
  });

  test("moves the focus with the arrow keys, Home, End and Ctrl+End, with one tab stop", async () => {
    const view = await render();
    const tabStops = view.container.querySelectorAll('[role="grid"] [data-cell][tabindex="0"]');
    expect(tabStops).toHaveLength(1);
    await view.user.click(cell(view, id(1), "text:en"));
    expect(focused(view)).toBe(`${id(1)} text:en`);
    await view.user.keyboard("{ArrowRight}{ArrowDown}");
    expect(focused(view)).toBe(`${id(2)} text:de`);
    await view.user.keyboard("{End}");
    expect(focused(view)).toBe(`${id(2)} text:ja`);
    await view.user.keyboard("{Home}");
    expect(focused(view)).toBe(`${id(2)} text:en`);
    await view.user.keyboard("{Control>}{End}{/Control}");
    expect(focused(view)).toBe(`${id(3)} text:ja`);
    expect(view.container.querySelectorAll('[role="grid"] [data-cell][tabindex="0"]')).toHaveLength(1);
  });

  test("jumps to the next and previous text that needs work in the working language with F8, and says when it wrapped", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{F8}");
    expect(focused(view)).toBe(`${id(2)} text:de`);
    await view.user.keyboard("{F8}");
    expect(focused(view)).toBe(`${id(2)} text:de`);
    expect(view.getByRole("status").textContent).toBe("Continued from the top");
    await view.user.keyboard("{Shift>}{F8}{/Shift}");
    expect(focused(view)).toBe(`${id(2)} text:de`);
    expect(view.getByRole("status").textContent).toBe("Continued from the bottom");
    cleanup();

    const japanese = await render({ workingLanguage: "ja" });
    await japanese.user.click(cell(japanese, id(1), "text:en"));
    await japanese.user.keyboard("{F8}");
    expect(focused(japanese)).toBe(`${id(3)} text:ja`);
  });

  test("says so when nothing needs work in the working language", async () => {
    const entry = { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" } } };
    const view = await render({ content: { sourceLocale: "en", locales: ["en", "de"], entries: [entry] } });
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{F8}");
    expect(focused(view)).toBe(`${id(1)} text:en`);
    expect(view.getByRole("status").textContent).toBe("Nothing left to do in German");
  });

  test("tells the row's place in the table", async () => {
    const view = await render();
    expect(view.getByText("3 strings")).toBeTruthy();
    await view.user.click(cell(view, id(2), "text:de"));
    expect(view.getByText("Row 2 of 3")).toBeTruthy();
  });

  test("shows who else is on which row, and tells the others where the person is", async () => {
    const view = await render();
    const live = view.host.live;
    const peers: FakeLivePeer[] = [];
    act(() => {
      peers.push(live.join({ displayName: "Ada" }, view.documentId, { module: "core.translation", state: { cursor: { row: id(3), column: "text:de" } } }));
      peers.push(live.join({ displayName: "Ben" }, view.documentId, { module: "core.translation", state: { cursor: { row: id(1), column: "text:en" } } }));
    });
    const row3 = view.container.querySelector(`[data-row-id="${id(3)}"]`);
    expect(row3?.querySelector("[data-row-peer]")?.textContent).toBe("AD");
    expect(within(row3 as HTMLElement).getByText("Ada is on this row")).toBeTruthy();
    expect(view.container.querySelector("[data-peer-line]")?.textContent).toBe("Ben on row 1, Ada on row 3");

    await view.user.click(cell(view, id(2), "text:de"));
    expect(live.published(view.documentId)).toEqual({ module: "core.translation", state: { cursor: { row: id(2), column: "text:de" } } });

    act(() => {
      peers[0]?.move({ cursor: { row: id(1), column: "text:ja" } });
    });
    const row1 = view.container.querySelector(`[data-row-id="${id(1)}"]`) as HTMLElement;
    expect(within(row1).getByText("Ada and Ben are on this row")).toBeTruthy();
    expect(view.container.querySelector(`[data-row-id="${id(3)}"] [data-row-peer]`)).toBeNull();
    act(() => {
      for (const peer of peers) {
        peer.leave();
      }
    });
    expect(view.container.querySelector("[data-peer-line]")).toBeNull();
    expect(view.container.querySelector("[data-row-peer]")).toBeNull();
  });
});

describe("editing", () => {
  test("edits a text with Enter, commits with Enter and moves down, as one undo step", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}");
    const field = view.getByRole("textbox", { name: "menu.options in German" });
    expect(view.container.ownerDocument.activeElement).toBe(field);
    await view.user.keyboard("Optionen{Enter}");
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
    expect(focused(view)).toBe(`${id(3)} text:de`);
    await view.user.keyboard("{Control>}z{/Control}");
    expect(view.content().entries[1]?.texts["de"]).toBeUndefined();
    expect(view.document.handle.history.canUndo).toBe(false);
    await view.user.keyboard("{Control>}y{/Control}");
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
  });

  test("pins the source above a translation, with the length and the source's placeholders below", async () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [{ id: id(1), key: "greet", texts: { en: { text: "Hello {name}" } }, maxLength: 20 }],
    };
    const view = await render({ content: table });
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Enter}Hallo ");
    const editor = cell(view, id(1), "text:de");
    expect(editor.textContent).toContain("Hello {name}");
    expect(editor.textContent).toContain("6 of 20 characters");
    await view.user.click(view.getByRole("button", { name: "Insert {name}" }));
    expect((view.getByRole("textbox", { name: "greet in German" }) as HTMLTextAreaElement).value).toBe("Hallo {name}");
    await view.user.keyboard("{Enter}");
    expect(view.content().entries[0]?.texts["de"]?.text).toBe("Hallo {name}");
  });

  test("confirms a draft with Enter, unchanged", async () => {
    const table: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [{ id: id(1), key: "a", texts: { en: { text: "Load" }, de: { text: "Laden", draft: true } } }],
    };
    const view = await render({ content: table });
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Enter}{Enter}");
    expect(view.content().entries[0]?.texts["de"]?.draft).toBeUndefined();
  });

  test("starts editing with the typed character, replacing the text", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("Los{Tab}");
    expect(view.content().entries[0]?.texts["de"]?.text).toBe("Los");
    expect(focused(view)).toBe(`${id(1)} text:ja`);
  });

  test("keeps line breaks from Shift+Enter, and F2 edits with the caret after the text", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{F2} now{Shift>}{Enter}{/Shift}again{Enter}");
    expect(view.content().entries[0]?.texts["en"]?.text).toBe("Start now\nagain");
  });

  test("cancels an edit with Escape and gives the cell the focus back", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Enter}xyz{Escape}");
    expect(view.content()).toEqual(TABLE);
    expect(focused(view)).toBe(`${id(1)} text:de`);
  });

  test("clears a text with Delete", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:ja"));
    await view.user.keyboard("{Delete}");
    expect(view.content().entries[0]?.texts["ja"]).toBeUndefined();
  });
});

describe("typing that is not stored yet", () => {
  test("a text typed and not committed is not shown as saved and is stored when the page goes away", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}");
    await view.user.keyboard("Optionen");
    expect(view.content().entries[1]?.texts["de"]).toBeUndefined();
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
  });

  test("a text typed and left by switching to the Work view is stored", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}");
    await view.user.keyboard("Optionen");
    const work = view.getAllByRole("tab")[0];
    if (work === undefined) throw new Error("no Work tab");
    // The tab switches on the press, which moves no focus: the field goes away without a blur.
    fireEvent.mouseDown(work);
    await view.host.clock.advance(0);
    expect(view.queryByRole("textbox", { name: "menu.options in German" })).toBeNull();
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
  });

  test("the key of a new string typed and not committed adds no string, stays in its field and keeps the page unsaved", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Control>}{Enter}{/Control}");
    const keyField = view.getByRole("textbox", { name: "Key of the new string" });
    await view.user.keyboard("menu.continue");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content().entries.map((entry) => entry.key)).toEqual(["menu.start", "menu.options", "menu.quit"]);
    expect((keyField as HTMLInputElement).value).toBe("menu.continue");
    expect(view.document.handle.saveState.status).toBe("pending");
  });

  test("a note typed in the details panel is stored when the page goes away; a length that is no length stays with its words", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.type(view.getByRole("textbox", { name: "Note for translators" }), "Button on the title screen");
    expect(view.document.handle.saveState.status).toBe("pending");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content().entries[0]?.note).toBe("Button on the title screen");
    const max = view.getByRole("textbox", { name: "Maximum length" });
    await view.user.type(max, "0");
    act(() => view.host.emitActivity("hidden"));
    await view.host.clock.advance(0);
    expect(view.content().entries[0]?.maxLength).toBeUndefined();
    expect((max as HTMLInputElement).value).toBe("0");
    expect(view.getByRole("alert").textContent).toBe("Use a whole number from 1 to 10,000.");
    expect(view.document.handle.saveState.status).toBe("pending");
  });
});

describe("the details panel", () => {
  test("opens with Alt+Enter, follows the focus, and closes with Escape back to the grid", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    const panel = view.getByRole("complementary", { name: /Details/ });
    expect((within(panel).getByRole("textbox", { name: "Key" }) as HTMLInputElement).value).toBe("menu.start");
    await view.user.click(cell(view, id(2), "text:de"));
    expect((within(panel).getByRole("textbox", { name: "Key" }) as HTMLInputElement).value).toBe("menu.options");
    expect((within(panel).getByRole("textbox", { name: "Note for translators" }) as HTMLTextAreaElement).value).toBe("Main menu");
    await view.user.click(within(panel).getByRole("textbox", { name: "Key" }));
    await view.user.keyboard("{Escape}");
    expect(view.queryByRole("complementary", { name: /Details/ })).toBeNull();
    expect(focused(view)).toBe(`${id(2)} text:de`);
  });

  test("renames a key and refuses a key that is taken", async () => {
    const view = await render();
    await view.user.click(cell(view, id(3), "text:en"));
    await view.user.click(view.getByRole("button", { name: "Details" }));
    const key = view.getByRole("textbox", { name: "Key" });
    await view.user.clear(key);
    await view.user.type(key, "menu.start{Enter}");
    expect(view.getByRole("alert").textContent).toBe("Another string already has this key.");
    expect(view.content().entries[2]?.key).toBe("menu.quit");
    await view.user.clear(key);
    await view.user.type(key, "menu.exit{Enter}");
    expect(view.content().entries[2]?.key).toBe("menu.exit");
    expect(view.content().entries[2]?.id).toBe(id(3));
  });

  test("edits the note, the speaker and the maximum length, and refuses a length that is not one", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.type(view.getByRole("textbox", { name: "Note for translators" }), "Button on the title screen");
    await view.user.type(view.getByRole("textbox", { name: "Speaker" }), "Mira{Enter}");
    expect(view.content().entries[0]?.note).toBe("Button on the title screen");
    expect(view.content().entries[0]?.speaker).toBe("Mira");
    const max = view.getByRole("textbox", { name: "Maximum length" });
    await view.user.type(max, "0{Enter}");
    expect(view.getByRole("alert").textContent).toBe("Use a whole number from 1 to 10,000.");
    expect(view.content().entries[0]?.maxLength).toBeUndefined();
    await view.user.clear(max);
    await view.user.type(max, "12{Enter}");
    expect(view.content().entries[0]?.maxLength).toBe(12);
    expect(cell(view, id(1), "text:en").textContent).toContain("Mira");
  });

  test.each([
    ["Note for translators", "Button on the title screen", { note: "Button on the title screen" }],
    ["Speaker", "Mira", { speaker: "Mira" }],
    ["Maximum length", "12", { maxLength: 12 }],
    ["Key", "menu.begin", { key: "menu.begin" }],
  ])("a colleague deletes the string while its field %s is typed in: the text is kept with the string, to bring back or let go", async (field, text, values) => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    const box = view.getByRole("textbox", { name: field });
    await view.user.clear(box);
    await view.user.type(box, text);
    view.host.server.edit(view.documentId, (content) => ({ ...(content as TranslationTable), entries: (content as TranslationTable).entries.slice(1) }), JONA);
    await view.document.refresh();
    const [conflict, ...others] = view.document.handle.conflicts;
    expect(others).toEqual([]);
    expect(conflict?.mine).toEqual({ ...TABLE.entries[0], ...values });
    expect(view.host.toasts.at(-1)?.message).toContain(text);
    act(() => conflict?.keepMine());
    expect(view.content().entries).toEqual([{ ...TABLE.entries[0], ...values }, ...TABLE.entries.slice(1)]);
  });

  test("a colleague deletes the string after one field was left and while the next is typed in: both texts are kept", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.type(view.getByRole("textbox", { name: "Note for translators" }), "Button");
    await view.user.type(view.getByRole("textbox", { name: "Speaker" }), "Mira");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as TranslationTable), entries: (content as TranslationTable).entries.slice(1) }), JONA);
    await view.document.refresh();
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual([{ ...TABLE.entries[0], note: "Button", speaker: "Mira" }]);
  });

  test("a colleague deletes the string while a field holds what cannot be stored: the person reads what they typed", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    const box = view.getByRole("textbox", { name: "Key" });
    await view.user.clear(box);
    await view.user.type(box, "menu.quit");
    view.host.server.edit(view.documentId, (content) => ({ ...(content as TranslationTable), entries: (content as TranslationTable).entries.slice(1) }), JONA);
    await view.document.refresh();
    expect(view.document.handle.conflicts).toEqual([]);
    expect(view.host.toasts.at(-1)?.message).toBe("“menu.start” was removed while you were typing. Your “menu.quit” could not be stored as it was, so it is not kept.");
  });

  test("deletes a string, and puts it back from the toast's Undo", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:en"));
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    await view.user.click(view.getByRole("button", { name: "Delete string" }));
    expect(view.content().entries.map((entry) => entry.key)).toEqual(["menu.start", "menu.quit"]);
    const toast = view.host.toasts.at(-1);
    expect(toast?.message).toBe("Deleted menu.options");
    toast?.action?.run();
    expect(view.content()).toEqual(TABLE);
  });
});

describe("strings", () => {
  test("adds a string after the current one with Ctrl+Enter, then edits its source text", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Control>}{Enter}{/Control}");
    const keyField = view.getByRole("textbox", { name: "Key of the new string" });
    expect(view.content().entries).toHaveLength(3);
    // The field says it takes the key, and a text typed into it is told apart from the key it needs.
    expect(keyField.getAttribute("placeholder")).toBe("Key, such as menu.start");
    await view.user.keyboard("Welcome to the harbor{Enter}");
    expect(view.getByRole("alert").textContent).toBe(
      "This is the key, the name your game finds the string by, such as menu.start: only letters A–Z, digits and . _ - : /. You write the text itself next, in its cell.",
    );
    await view.user.clear(keyField);
    await view.user.keyboard("menu.continue{Enter}");
    const entries = view.content().entries;
    expect(entries.map((entry) => entry.key)).toEqual(["menu.start", "menu.continue", "menu.options", "menu.quit"]);
    expect(entries[1]?.id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    await view.user.keyboard("Continue{Enter}");
    expect(view.content().entries[1]?.texts["en"]?.text).toBe("Continue");
  });

  test("drops a new string on Escape", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.click(view.getByRole("button", { name: "New string" }));
    await view.user.keyboard("menu.x{Escape}");
    expect(view.content()).toEqual(TABLE);
    expect(view.getByRole("grid").getAttribute("aria-rowcount")).toBe("4");
  });

  test("offers New string as the view's only filled primary action to the person writing the source", async () => {
    const view = await render({ workingLanguage: "en" });
    const primary = view.getByRole("button", { name: "New string" });
    expect(primary.className).toContain("bg-primary");
    const tabPanel = view.getByRole("tabpanel");
    const filled = [...tabPanel.querySelectorAll("button")].filter((button) => /(^|\s)bg-primary(\s|$)/.test(button.className));
    expect(filled).toEqual([primary]);
  });

  test("fills no action for a person translating, and still offers New string", async () => {
    const view = await render({ workingLanguage: "ja" });
    const tabPanel = view.getByRole("tabpanel");
    const filled = [...tabPanel.querySelectorAll("button")].filter((button) => /(^|\s)bg-primary(\s|$)/.test(button.className));
    expect(filled).toEqual([]);
    expect(view.getByRole("button", { name: "New string" }).className).not.toContain("bg-primary");
  });
});

describe("languages", () => {
  test("adds no language of its own, takes in the project's, and leads to the Languages page for the rest", async () => {
    const view = await render({ projectLanguages: { source: "en", languages: ["en", "de", "ja", "fr"] } });
    expect(view.queryByRole("button", { name: "Add language" })).toBeNull();
    const strip = view.getByRole("navigation", { name: "Languages" });
    await view.user.click(within(strip).getByRole("button", { name: "Add French" }));
    expect(view.content().locales).toEqual(["en", "de", "ja", "fr"]);
    await view.user.click(within(strip).getByRole("button", { name: "Languages" }));
    expect(view.host.openedPlaces).toEqual(["languages"]);
  });

  test("lets the column menu only follow the project's languages", async () => {
    const view = await render({ content: { ...TABLE, locales: ["en", "de", "ja", "fr"] }, projectLanguages: { source: "ja", languages: ["ja", "en", "de"] } });
    await view.user.click(view.getByRole("button", { name: "Options for German" }));
    expect(view.queryByRole("menuitem", { name: "Remove language…" })).toBeNull();
    expect(view.queryByRole("menuitem", { name: "Make source language" })).toBeNull();
    await view.user.keyboard("{Escape}");
    await view.user.click(view.getByRole("button", { name: "Options for French" }));
    expect(await view.findByRole("menuitem", { name: "Remove language…" })).toBeTruthy();
    expect(view.queryByRole("menuitem", { name: "Make source language" })).toBeNull();
    await view.user.keyboard("{Escape}");
    await view.user.click(view.getByRole("button", { name: "Options for Japanese" }));
    expect(await view.findByRole("menuitem", { name: "Make source language" })).toBeTruthy();
  });

  test("removes a language after confirming, naming the texts that are lost", async () => {
    const view = await render();
    await view.user.click(view.getByRole("button", { name: "Options for German" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Remove language…" }));
    await view.host.clock.advance(0);
    expect(view.host.confirmations.at(-1)?.description).toBe("The 2 texts in German will be deleted with the column.");
    expect(view.host.confirmations.at(-1)?.confirmLabel).toBe("Remove German");
    expect(view.content().locales).toEqual(["en", "ja"]);
    expect(view.content().entries[0]?.texts).toEqual({ en: { text: "Start" }, ja: { text: "スタート" } });
  });

  test("makes another language the source", async () => {
    const view = await render();
    await view.user.click(view.getByRole("button", { name: "Options for Japanese" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Make source language" }));
    expect(view.content().sourceLocale).toBe("ja");
    expect(headers(view)[0]).toContain("Japanese");
  });

  test("hides and shows a column, listing languages by name", async () => {
    const view = await render();
    await view.user.click(view.getByRole("button", { name: "Options for Japanese" }));
    await view.user.click(await view.findByRole("menuitem", { name: "Hide column" }));
    expect(view.container.querySelector(`[data-cell="${id(1)} text:ja"]`)).toBeNull();
    await view.user.click(view.getByRole("button", { name: /Columns/ }));
    const item = await view.findByRole("menuitemcheckbox", { name: /Japanese/ });
    expect(item.textContent).toContain("日本語");
    expect(item.textContent).not.toMatch(/\bja\b/);
    await view.user.click(item);
    expect(cell(view, id(1), "text:ja").textContent).toContain("スタート");
  });
});

describe("the search and the queue chips", () => {
  test("narrows the rows to keys, texts and notes that contain the search", async () => {
    const view = await render();
    await view.user.type(view.getByRole("searchbox", { name: "Search texts, keys and notes" }), "main menu");
    expect(shownKeys(view)).toEqual(["menu.options"]);
    expect(view.getByText("1 of 3 shown")).toBeTruthy();
    await view.user.keyboard("{Escape}");
    expect(shownKeys(view)).toHaveLength(3);
  });

  test("offers the working language's queues with their counts, and shows one", async () => {
    const view = await render({ workingLanguage: "ja" });
    const chips = within(view.getByRole("group", { name: "Show" }));
    expect(chips.getByRole("button", { name: /^All strings\s*3$/ }).getAttribute("aria-pressed")).toBe("true");
    expect(chips.getByRole("button", { name: /^Done\s*2$/ })).toBeTruthy();
    expect(chips.queryByRole("button", { name: /^Outdated/ })).toBeNull();
    await view.user.click(chips.getByRole("button", { name: /^To translate\s*1$/ }));
    expect(shownKeys(view)).toEqual(["menu.quit"]);
  });

  test("keeps a row that was just translated on screen, and its emptied chip, until the chip changes", async () => {
    const view = await render();
    const chips = (): ReturnType<typeof within> => within(view.getByRole("group", { name: "Show" }));
    await view.user.click(chips().getByRole("button", { name: /^To translate/ }));
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Optionen{Enter}");
    expect(cell(view, id(2), "text:de").textContent).toContain("Optionen");
    expect(chips().getByRole("button", { name: /^To translate\s*0$/ }).getAttribute("aria-pressed")).toBe("true");
    await view.user.click(chips().getByRole("button", { name: /^All strings/ }));
    expect(chips().queryByRole("button", { name: /^To translate/ })).toBeNull();
  });

  test("tells what to do when nothing matches", async () => {
    const view = await render();
    await view.user.type(view.getByRole("searchbox"), "zzz");
    expect(view.getByText("No strings match “zzz”.")).toBeTruthy();
    const [, inEmptyState] = view.getAllByRole("button", { name: "Clear search" });
    await view.user.click(inEmptyState as HTMLElement);
    expect(view.getByRole("grid")).toBeTruthy();
  });
});

describe("selection", () => {
  test("selects with Space, extends with Shift+↓, selects all with Ctrl+A and clears with Escape", async () => {
    const view = await render();
    const row = (n: number): HTMLElement => cell(view, id(n), "text:en").closest('[role="row"]') as HTMLElement;
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard(" ");
    expect(row(1).getAttribute("aria-selected")).toBe("true");
    expect(view.getByText("1 selected")).toBeTruthy();
    await view.user.keyboard("{Shift>}{ArrowDown}{/Shift}");
    expect(row(2).getAttribute("aria-selected")).toBe("true");
    expect(focused(view)).toBe(`${id(2)} text:de`);
    await view.user.keyboard("{Escape}");
    expect(row(1).getAttribute("aria-selected")).toBe("false");
    await view.user.keyboard("{Control>}a{/Control}");
    expect(view.getByText("3 selected")).toBeTruthy();
    expect(view.getByRole("checkbox", { name: "Select all shown strings" }).getAttribute("aria-checked")).toBe("true");
    await view.user.click(view.getByRole("button", { name: "Clear selection" }));
    expect(view.queryByText(/selected$/)).toBeNull();
  });

  test("toggles a row from its box in the selection column", async () => {
    const view = await render();
    await view.user.click(view.getByRole("checkbox", { name: "Select menu.quit" }));
    expect(view.getByRole("checkbox", { name: "Select menu.quit" }).getAttribute("aria-checked")).toBe("true");
    expect(view.getByRole("checkbox", { name: "Select all shown strings" }).getAttribute("aria-checked")).toBe("mixed");
  });
});

describe("working language", () => {
  test("switches only through the language strip, in the grid as in the Work view", async () => {
    const view = await render({ workingLanguage: "de" });
    expect(view.queryByRole("combobox")).toBeNull();
    const strip = view.getByRole("navigation", { name: "Languages" });
    const japanese = within(strip).getByRole("button", { name: /^Japanese/ });
    expect(japanese.getAttribute("aria-pressed")).toBe("false");
    expect(japanese.querySelector("[lang=ja]")?.textContent).toBe("日本語");
    await view.user.click(japanese);
    expect(view.host.workingLanguage).toBe("ja");
    expect(within(strip).getByRole("button", { name: /^Japanese/ }).getAttribute("aria-pressed")).toBe("true");
    expect(headers(view)[1]).toContain("Japanese");
  });
});

describe("keys", () => {
  test("leaves ? to the shortcut sheet instead of starting to edit the cell", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("?");
    expect(view.queryByRole("textbox")).toBeNull();
    await view.user.keyboard("x");
    expect(view.getByRole("textbox")).toBeTruthy();
  });
});

describe("structural changes", () => {
  const translator = ["core.translation:translate"];

  test("asks a translator before a new string, saying what it means, and starts none when they decline", async () => {
    const view = await render({ personActivities: translator, confirm: false });
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.click(view.getByRole("button", { name: "New string" }));
    expect(view.host.confirmations.at(-1)?.title).toBe("Add a new string?");
    expect(view.host.confirmations.at(-1)?.consequence).toBe(
      "Every language gets one more text to translate, and the game shows it only once a developer uses its key.",
    );
    expect(view.queryByRole("textbox", { name: "Key of the new string" })).toBeNull();
    expect(view.getByRole("grid").getAttribute("aria-rowcount")).toBe("4");
  });

  test("starts the new string once the translator says yes, and asks nobody who writes the source or leads", async () => {
    const yes = await render({ personActivities: translator, confirm: true });
    await yes.user.click(cell(yes, id(1), "text:en"));
    await yes.user.click(yes.getByRole("button", { name: "New string" }));
    expect(await yes.findByRole("textbox", { name: "Key of the new string" })).toBeTruthy();
    cleanup();
    const writer = await render({ personActivities: ["core.translation:write-source"], confirm: false });
    await writer.user.click(cell(writer, id(1), "text:en"));
    await writer.user.click(writer.getByRole("button", { name: "New string" }));
    expect(writer.host.confirmations).toHaveLength(0);
    expect(await writer.findByRole("textbox", { name: "Key of the new string" })).toBeTruthy();
  });

  test("asks a translator before renaming a key, and puts the key back when they decline", async () => {
    const view = await render({ personActivities: translator, confirm: false });
    await view.user.click(cell(view, id(3), "text:en"));
    await view.user.click(view.getByRole("button", { name: "Details" }));
    const key = view.getByRole("textbox", { name: "Key" });
    await view.user.clear(key);
    await view.user.type(key, "menu.exit{Enter}");
    await waitFor(() => expect((key as HTMLInputElement).value).toBe("menu.quit"));
    expect(view.host.confirmations).toHaveLength(1);
    expect(view.host.confirmations[0]?.title).toBe("Rename menu.quit to menu.exit?");
    expect(view.content().entries[2]?.key).toBe("menu.quit");
  });
});

describe("read-only access", () => {
  test("lets a viewer move, copy and read the details but not edit", async () => {
    const view = await render({ role: "VIEWER" });
    expect(view.queryByRole("button", { name: "New string" })).toBeNull();
    expect(view.queryByRole("button", { name: "Add language" })).toBeNull();
    expect(view.getByRole("grid").getAttribute("aria-readonly")).toBe("true");
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{ArrowRight}{Enter}x{Delete}");
    expect(view.queryByRole("textbox")).toBeNull();
    expect(focused(view)).toBe(`${id(1)} text:de`);
    expect(view.getByRole("status").textContent).toBe("This table is read-only for you.");
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    expect(view.getByRole("textbox", { name: "Key" }).hasAttribute("readonly")).toBe(true);
    expect(view.queryByRole("button", { name: "Delete string" })).toBeNull();
    expect(view.content()).toEqual(TABLE);
  });
});

describe("other people's changes", () => {
  /**
   * Saves another German text of the second string as Ada.
   *
   * @param view - the view
   * @param text - Ada's text
   */
  function adaSaves(view: View, text: string): void {
    view.host.server.edit(view.documentId, (content) => {
      const table = content as TranslationTable;
      return {
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text } } } : entry)),
      };
    });
  }

  test("the same cell: Ada's text stays, mine waits in the cell; Enter there keeps mine, saved as a change of mine", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Optionen{Enter}");
    adaSaves(view, "Einstellungen");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const stored = (): unknown => (view.host.server.get(view.documentId)?.content as TranslationTable).entries[1]?.texts["de"]?.text;
    expect(stored(), "nothing Ada saved is written over unseen").toBe("Einstellungen");
    expect(cell(view, id(2), "text:de").textContent, "the cell shows my unsaved text").toContain("Optionen");
    expect(cell(view, id(2), "text:de").textContent, "the cell says that it waits for a decision").toContain("Decide");
    expect(view.document.handle.conflicts.map((conflict) => [conflict.place, conflict.mine])).toEqual([["menu.options · German", "Optionen"]]);
    expect(view.host.toasts).toEqual([]);
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}");
    expect((view.getByRole("textbox", { name: "menu.options in German" }) as HTMLTextAreaElement).value).toBe("Optionen");
    expect(view.getByText("Changed to “Einstellungen” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
    await view.user.keyboard("{Enter}");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(stored()).toBe("Optionen");
    expect(view.document.handle.conflicts).toEqual([]);
    expect(cell(view, id(2), "text:de").textContent).not.toContain("Decide");
  });

  test("the same cell: Escape in it takes Ada's text, and nothing of mine is saved", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Optionen{Enter}");
    adaSaves(view, "Einstellungen");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}{Escape}");
    expect(view.document.handle.conflicts).toEqual([]);
    const saves = view.host.server.saves.length;
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    expect(view.host.server.saves.length).toBe(saves);
    expect(cell(view, id(2), "text:de").textContent).toContain("Einstellungen");
  });

  test("different cells: both texts are kept without a word", async () => {
    const view = await render();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("Neu{Enter}");
    adaSaves(view, "Einstellungen");
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    const entries = (view.host.server.get(view.documentId)?.content as TranslationTable).entries;
    expect([entries[0]?.texts["de"]?.text, entries[1]?.texts["de"]?.text]).toEqual(["Neu", "Einstellungen"]);
    expect(view.document.handle.conflicts).toEqual([]);
    expect(view.host.toasts).toEqual([]);
  });

  test("a cell being typed in says when someone else saved it meanwhile; leaving decides nothing and keeps the text as a conflict", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Opti");
    view.host.server.edit(view.documentId, (content) => {
      const table = content as TranslationTable;
      return {
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Einstellungen" } } } : entry)),
      };
    });
    await view.document.refresh();
    expect(view.getByText("Changed to “Einstellungen” meanwhile. Enter keeps yours, Escape takes it.")).toBeTruthy();
    await view.user.keyboard("onen");
    await view.user.click(cell(view, id(1), "text:de"));
    // Nothing was decided: the document keeps the other text, and the person's waits, shown in the cell and marked.
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Einstellungen");
    expect(view.document.handle.conflicts.map((conflict) => conflict.mine)).toEqual(["Optionen"]);
    expect(cell(view, id(2), "text:de").textContent).toContain("Optionen");
    expect(cell(view, id(2), "text:de").querySelector("[data-conflict]")).not.toBeNull();
    expect(view.host.toasts).toEqual([]);
    act(() => view.document.handle.conflicts[0]?.keepMine());
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
    expect(view.document.handle.conflicts).toEqual([]);
  });

  test("saves after the typing pause", async () => {
    const view = await render();
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Optionen{Enter}");
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    expect((view.host.server.get(view.documentId)?.content as TranslationTable).entries[1]?.texts["de"]?.text).toBe("Optionen");
  });
});

describe("languages of the interface", () => {
  test("speaks German and Japanese", async () => {
    const german = await render({ language: "de" });
    expect(german.getByRole("searchbox", { name: "Texte, Schlüssel, Notizen suchen" })).toBeTruthy();
    expect(german.getByRole("button", { name: "Neuer Text" })).toBeTruthy();
    expect(cell(german, id(2), "text:de").textContent).toBe("Fehlt");
    cleanup();
    const japanese = await render({ language: "ja" });
    expect(japanese.getByText("3件")).toBeTruthy();
    expect(cell(japanese, id(2), "text:de").textContent).toBe("未翻訳");
    expect(japanese.getByRole("button", { name: "新しい文字列" })).toBeTruthy();
  });
});

describe("large tables", () => {
  test("renders only the rows near the viewport of 5,000 strings, and still reaches the last one", async () => {
    const entries: TranslationEntry[] = Array.from({ length: 5000 }, (_, index) => ({
      id: id(index + 1),
      key: `line.${index}`,
      texts: index % 7 === 0 ? { en: { text: `Line ${index}` } } : ({ en: { text: `Line ${index}` }, de: { text: `Zeile ${index}` } } as Record<string, TranslationText>),
    }));
    const view = await render({ content: { sourceLocale: "en", locales: ["en", "de"], entries } });
    const grid = view.getByRole("grid");
    expect(grid.getAttribute("aria-rowcount")).toBe("5001");
    expect(view.container.querySelectorAll('[role="row"][data-row-id]').length).toBeLessThan(80);
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{Control>}{End}{/Control}");
    expect(focused(view)).toBe(`${id(5000)} text:de`);
    expect(cell(view, id(5000), "text:de").closest('[role="row"]')?.getAttribute("aria-rowindex")).toBe("5001");
  });
});

describe("the column slot", () => {
  /** A fake cast module's column, not a real one: the speaker of each line, in the contributor's scope. */
  const speakerColumn: EntryColumnImplementation<string> = {
    useTitle: () => "Speaker",
    useData: () => useLanguage(),
    Cell: ({ entry, data }: EntryCellProps<string>): ReactElement | null =>
      entry.speaker === null ? null : createElement("span", null, `${entry.speaker} (${data})`),
  };

  /** A fake cast module that contributes the speaker column. */
  const CAST: FakeModule = {
    definition: defineModule({
      id: "acme.cast",
      views: [],
      contributions: [
        contribute("core.translation/columns@1", "speaker", {
          width: "narrow",
          load: async () => speakerColumn,
        } satisfies EntryColumn),
      ],
    }),
    displayName: "Cast",
  };

  /** A fake module whose column throws while gathering its data. */
  const BROKEN: FakeModule = {
    definition: defineModule({
      id: "acme.broken",
      views: [],
      contributions: [
        contribute("core.translation/columns@1", "boom", {
          load: async () => ({
            useTitle: () => "Boom",
            useData: (): unknown => {
              throw new Error("boom");
            },
            Cell: () => null,
          }),
        } satisfies EntryColumn),
      ],
    }),
    displayName: "Broken",
  };

  /** A table whose second line has a speaker. */
  const SPOKEN: TranslationTable = {
    ...TABLE,
    entries: TABLE.entries.map((entry) => (entry.id === id(2) ? { ...entry, speaker: "Mira" } : entry)),
  };

  test("a contributor's column follows the languages, titled and filled in its own scope", async () => {
    const view = await render({ content: SPOKEN, modules: [CAST] });
    await waitFor(() => expect(headers(view)[3]).toContain("Speaker"));
    await waitFor(() => expect(cell(view, id(2), "slot:acme.cast:speaker").textContent).toBe("Mira (en)"));
    expect(cell(view, id(1), "slot:acme.cast:speaker").textContent).toBe("");
    await view.user.click(cell(view, id(2), "text:ja"));
    await view.user.keyboard("{ArrowRight}");
    expect(focused(view)).toBe(`${id(2)} slot:acme.cast:speaker`);
  });

  test("a column that throws is contained: its cells show a dash, its header says so, and the grid goes on", async () => {
    const view = await render({ content: SPOKEN, modules: [BROKEN, CAST] });
    expect(await view.findByText("The Broken column could not be shown.")).toBeTruthy();
    await waitFor(() => expect(cell(view, id(2), "slot:acme.cast:speaker").textContent).toBe("Mira (en)"));
    expect(cell(view, id(1), "slot:acme.broken:boom").textContent).toBe("—");
    expect(view.host.contributionFailures.length).toBeGreaterThan(0);
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Optionen{Enter}");
    expect(view.content().entries[1]?.texts["de"]?.text).toBe("Optionen");
  });

  test("turning the contributor off in the project removes its column", async () => {
    const view = await render({ content: SPOKEN, modules: [CAST] });
    await waitFor(() => expect(headers(view)[3]).toContain("Speaker"));

    view.host.setModuleEnabled("acme.cast", false);

    await waitFor(() => expect(headers(view)).toHaveLength(3));
    expect(view.container.querySelector(`[data-cell="${id(2)} slot:acme.cast:speaker"]`)).toBeNull();
  });

  test("a column titled by a key of its contributor's strings shows the title in the interface language at once", async () => {
    let loaded!: (implementation: EntryColumnImplementation<ReadonlyMap<string, number>>) => void;
    const pending = new Promise<EntryColumnImplementation<ReadonlyMap<string, number>>>((resolve) => {
      loaded = resolve;
    });
    const scenes: FakeModule = {
      definition: defineModule({
        id: "acme.scenes",
        views: [],
        messages: defineMessages({ en: { column: { scene: "Scene" } }, de: { column: { scene: "Szene" } } }),
        contributions: [contribute("core.translation/columns@1", "scene", { title: "column.scene", load: () => pending })],
      }),
      displayName: "Scenes",
    };
    const view = await render({ content: SPOKEN, modules: [scenes], language: "de" });

    await waitFor(() => expect(headers(view)[3]).toContain("Szene"));

    const scenesByEntry: ReadonlyMap<string, number> = new Map([[id(2), 3]]);
    loaded({ useData: () => scenesByEntry, Cell: ({ entry, data }) => createElement("span", null, String(data.get(entry.id) ?? "")) });
    await waitFor(() => expect(cell(view, id(2), "slot:acme.scenes:scene").textContent).toBe("3"));
    expect(headers(view)[3]).toContain("Szene");
  });

  test("a contributed column can be hidden in the column menu", async () => {
    const view = await render({ content: SPOKEN, modules: [CAST] });
    await waitFor(() => expect(headers(view)[3]).toContain("Speaker"));
    await view.user.click(view.getByRole("button", { name: /Columns/ }));
    await view.user.click(await view.findByRole("menuitemcheckbox", { name: "Speaker" }));
    await view.user.keyboard("{Escape}");
    expect(headers(view)).toHaveLength(3);
  });
});
