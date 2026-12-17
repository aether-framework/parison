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
 * Tests of agents' suggestions where their text is: the proposal beside the current text in the grid and under the
 * field of the Work view, accepting and rejecting with the pointer and the keyboard, outdated suggestions, and what a
 * person who may only read the language sees.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, within } from "@testing-library/react";

import type { EffectiveAccessView } from "@parison/module-sdk";
import { pathSuggestionFixture, renderView } from "@parison/module-sdk/testing";
import type { RenderViewOptions } from "@parison/module-sdk/testing";

import definition, { tableEditor } from "../../index.ts";
import type { TranslationTable } from "../../table.ts";
import { MODULE_ID } from "../document.ts";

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

/** English source; German done for the first string and missing for the second. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" } } },
  ],
};

/**
 * Renders the editor on the Work view.
 *
 * @param options - further options of `renderView`
 * @returns the view
 */
async function render(options: Partial<RenderViewOptions<TranslationTable>> = {}) {
  return renderView(tableEditor, { workingLanguage: "de", content: TABLE, module: definition, ...options });
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Renders the editor and switches to the grid.
 *
 * @param options - further options of `renderView`
 * @returns the view
 */
async function renderGrid(options: Partial<RenderViewOptions<TranslationTable>> = {}): Promise<View> {
  const view = await render(options);
  await view.user.click(view.getAllByRole("tab")[1] as HTMLElement);
  return view;
}

/**
 * Lets an agent suggest a German text.
 *
 * @param view - the view
 * @param entry - the string's number
 * @param base - the text the agent saw
 * @param proposed - the text it proposes
 * @param suggestion - the suggestion's id
 */
function suggest(view: View, entry: number, base: string | undefined, proposed: string, suggestion = "s1"): void {
  act(() => {
    view.host.suggestions.add(pathSuggestionFixture(`/entries/{${id(entry)}}/texts/de/text`, base, proposed, { id: suggestion, documentId: view.documentId, reason: "Shorter fits the button." }));
  });
}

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
 * Lets pending promises settle, such as a decision's answer.
 */
async function flush(): Promise<void> {
  await act(async () => {
    await Promise.resolve();
    await Promise.resolve();
  });
}

describe("a suggestion in the grid", () => {
  test("stands beside the current text with who proposes it, and its buttons are no tab stops", async () => {
    const view = await renderGrid();
    suggest(view, 1, "Starten", "Los");
    const german = cell(view, id(1), "text:de");
    expect(german.textContent).toContain("Starten");
    const suggestion = german.querySelector<HTMLElement>("[data-suggestion]") as HTMLElement;
    expect(suggestion.textContent).toContain("Aiko (via Claude) suggests");
    expect(suggestion.textContent).toContain("Los");
    const accept = within(suggestion).getByRole("button", { name: "Accept" });
    expect(accept.getAttribute("tabindex")).toBe("-1");
    expect(accept.getAttribute("aria-keyshortcuts")).toBe("Alt+Shift+Y");
    expect(within(suggestion).getByRole("button", { name: "Reject" }).getAttribute("aria-keyshortcuts")).toBe("Alt+Shift+N");
    expect(view.container.querySelectorAll('[role="grid"] [tabindex="0"]')).toHaveLength(1);
  });

  test("Alt+Shift+Y accepts the suggestion of the cell in focus, says so, and keeps the focus on the cell", async () => {
    const view = await renderGrid();
    suggest(view, 1, "Starten", "Los");
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Shift>}Y{/Shift}{/Alt}");
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "accept" }]);
    expect(view.getByRole("status").textContent).toBe("Suggestion of Aiko (via Claude) accepted.");
    expect(focused(view)).toBe(`${id(1)} text:de`);
    expect(cell(view, id(1), "text:de").querySelector("[data-suggestion]")).toBeNull();
  });

  test("Alt+Shift+N rejects it; on a cell without one, both keys say there is none", async () => {
    const view = await renderGrid();
    suggest(view, 2, undefined, "Optionen");
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Shift>}N{/Shift}{/Alt}");
    expect(view.getByRole("status").textContent).toBe("No suggestion on this text.");
    await view.user.keyboard("{ArrowDown}{Alt>}{Shift>}N{/Shift}{/Alt}");
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "reject" }]);
    expect(view.getByRole("status").textContent).toBe("Suggestion of Aiko (via Claude) rejected.");
    expect(view.content().entries[1]?.texts["de"]).toBeUndefined();
  });

  test("a press on Accept decides it and leaves the focus on the cell", async () => {
    const view = await renderGrid();
    suggest(view, 2, undefined, "Optionen");
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.click(within(cell(view, id(2), "text:de")).getByRole("button", { name: "Accept" }));
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "accept" }]);
    expect(focused(view)).toBe(`${id(2)} text:de`);
  });

  test("an outdated one says so with its icon and word, offers only Dismiss, and Alt+Shift+Y explains instead of accepting", async () => {
    const view = await renderGrid();
    suggest(view, 1, "Starten", "Los");
    act(() => view.host.suggestions.markStale("s1"));
    const suggestion = cell(view, id(1), "text:de").querySelector<HTMLElement>("[data-suggestion]") as HTMLElement;
    expect(suggestion.hasAttribute("data-outdated")).toBe(true);
    expect(suggestion.textContent).toContain("Outdated");
    expect(within(suggestion).queryByRole("button", { name: "Accept" })).toBeNull();
    expect(within(suggestion).getByRole("button", { name: "Dismiss" })).toBeTruthy();
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Shift>}Y{/Shift}{/Alt}");
    expect(view.host.suggestions.decisions()).toEqual([]);
    expect(view.getByRole("status").textContent).toBe("The text changed after this suggestion, so it can’t be accepted as it is.");
    await view.user.keyboard("{Alt>}{Shift>}N{/Shift}{/Alt}");
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "reject" }]);
  });

  test("a suggestion whose text moved on since is outdated before the server says so", async () => {
    const view = await renderGrid();
    suggest(view, 1, "Starte", "Los");
    expect(cell(view, id(1), "text:de").querySelector("[data-suggestion]")?.hasAttribute("data-outdated")).toBe(true);
  });

  test("an answer that it went stale or was refused is told in a notice", async () => {
    const view = await renderGrid();
    suggest(view, 1, "Starten", "Los");
    suggest(view, 2, undefined, "Optionen", "s2");
    view.host.suggestions.answerNextAccept("s1", { status: "stale" });
    view.host.suggestions.answerNextAccept("s2", { status: "refused", reason: "Its connection was revoked." });
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Shift>}Y{/Shift}{/Alt}");
    await flush();
    await view.user.keyboard("{ArrowDown}{Alt>}{Shift>}Y{/Shift}{/Alt}");
    await flush();
    const messages = view.host.toasts.map((toast) => toast.message);
    expect(messages).toContain("The text changed since Aiko (via Claude) suggested this; the suggestion is marked outdated.");
    expect(messages).toContain("Not accepted: Its connection was revoked.");
  });

  test("F8 finds a text with a suggestion waiting in the working language, even a finished one", async () => {
    const view = await renderGrid({ content: { ...TABLE, entries: [TABLE.entries[0] as never, { ...TABLE.entries[1], texts: { en: { text: "Options" }, de: { text: "Optionen" } } } as never] } });
    suggest(view, 2, "Optionen", "Einstellungen");
    await view.user.click(cell(view, id(1), "text:en"));
    await view.user.keyboard("{F8}");
    expect(focused(view)).toBe(`${id(2)} text:de`);
  });

  test("someone who may only read the language sees the suggestion without the buttons, and the keys say why", async () => {
    const access: EffectiveAccessView = { role: "EDITOR", modules: { [MODULE_ID]: { access: "CHANGE", scopes: { language: ["ja"] } } } };
    const view = await renderGrid();
    act(() => view.host.setEffectiveAccess(access));
    suggest(view, 1, "Starten", "Los");
    const suggestion = cell(view, id(1), "text:de").querySelector<HTMLElement>("[data-suggestion]") as HTMLElement;
    expect(suggestion.textContent).toContain("Los");
    expect(within(suggestion).queryAllByRole("button")).toHaveLength(0);
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Alt>}{Shift>}Y{/Shift}{/Alt}");
    expect(view.host.suggestions.decisions()).toEqual([]);
    expect(view.getByRole("status").textContent).toContain("German is read only for you.");
  });
});

describe("a suggestion in the Work view", () => {
  test("stands under the field with the agent's reason; Accept is reachable with Tab and gives the focus back to the field", async () => {
    const view = await render();
    suggest(view, 2, undefined, "Optionen");
    const field = view.getByRole("textbox", { name: "Translation into German" });
    const suggestion = view.container.querySelector<HTMLElement>("[data-suggestion]") as HTMLElement;
    expect(suggestion.textContent).toContain("Aiko (via Claude) suggests");
    expect(suggestion.textContent).toContain("Optionen");
    expect(suggestion.textContent).toContain("Why: Shorter fits the button.");
    const accept = within(suggestion).getByRole("button", { name: "Accept" });
    expect(accept.getAttribute("tabindex")).toBeNull();
    expect(view.getByRole("button", { name: /Confirm and next/ }).contains(accept)).toBe(false);
    accept.focus();
    await view.user.keyboard("{Enter}");
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "accept" }]);
    expect(view.container.ownerDocument.activeElement).toBe(field);
  });

  test("typing over the text outdates it, and dismissing it leaves the person's text as it is", async () => {
    const view = await render();
    suggest(view, 2, undefined, "Optionen");
    const field = view.getByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement;
    await view.user.type(field, "Opti");
    const suggestion = view.container.querySelector<HTMLElement>("[data-suggestion]") as HTMLElement;
    expect(suggestion.hasAttribute("data-outdated")).toBe(true);
    await view.user.click(within(suggestion).getByRole("button", { name: "Dismiss" }));
    await flush();
    expect(view.host.suggestions.decisions()).toEqual([{ id: "s1", decision: "reject" }]);
    expect(field.value).toBe("Opti");
    expect(view.container.querySelector("[data-suggestion]")).toBeNull();
  });
});
