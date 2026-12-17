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
 * Tests of a translator limited to some languages, in both views: the other languages read-only with the reason,
 * texts the server refused held with the person's words and the decision offered, and the agent named where another
 * person's agent changed a text.
 *
 * @packageDocumentation
 */

import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, within } from "@testing-library/react";

import type { EffectiveAccessView, UserReferenceView } from "@parison/module-sdk";
import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { RenderViewOptions } from "@parison/module-sdk/testing";

import definition, { tableEditor } from "../../index.ts";
import { textHash } from "../../hash.ts";
import { textOf, validateTable } from "../../table.ts";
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

/** English source, German and Japanese; the second string's German is a draft, its Japanese missing. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } } },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" }, de: { text: "Opt", draft: true } } },
  ],
};

/**
 * The access of a translator who may change only some languages.
 *
 * @param languages - the languages
 * @returns the access
 */
function only(...languages: string[]): EffectiveAccessView {
  return { role: "EDITOR", modules: { [MODULE_ID]: { access: "CHANGE", scopes: { language: languages } } } };
}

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
 * Switches to the grid.
 *
 * @param view - the view
 */
async function toGrid(view: View): Promise<void> {
  await view.user.click(view.getAllByRole("tab")[1] as HTMLElement);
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
 * Lets the store save.
 *
 * @param view - the view
 */
async function settle(view: View): Promise<void> {
  await act(async () => {
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
    await view.host.clock.advance(DOCUMENT_TIMING.quietMs);
  });
}

describe("languages the person may only read", () => {
  test("the grid heads them read only with the reason, marks their cells, and Enter there says why instead of editing", async () => {
    const view = await render();
    act(() => view.host.setEffectiveAccess(only("ja")));
    await toGrid(view);
    const headers = within(view.getByRole("grid")).getAllByRole("columnheader");
    const german = headers.find((header) => header.textContent?.startsWith("German")) as HTMLElement;
    const japanese = headers.find((header) => header.textContent?.startsWith("Japanese")) as HTMLElement;
    expect(german.textContent).toContain("Read only for you");
    expect(german.textContent).toContain("You may change only Japanese in this table. To change more, ask a project owner.");
    expect(japanese.textContent).not.toContain("Read only for you");
    expect(cell(view, id(1), "text:de").getAttribute("aria-readonly")).toBe("true");
    expect(cell(view, id(1), "text:en").getAttribute("aria-readonly")).toBe("true");
    expect(cell(view, id(1), "text:ja").getAttribute("aria-readonly")).toBeNull();

    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Enter}");
    expect(view.queryByRole("textbox")).toBeNull();
    expect(view.getByRole("status").textContent).toBe("German is read only for you. You may change only Japanese in this table. To change more, ask a project owner.");
    await view.user.keyboard("x{Delete}");
    expect(view.queryByRole("textbox")).toBeNull();
    expect(textOf(view.content().entries[0] as never, "de")).toBe("Starten");

    await view.user.keyboard("{ArrowRight}{Enter}");
    expect(view.getByRole("textbox", { name: /Japanese/ })).toBeTruthy();
  });

  test("the language strip marks them with a lock, says so in their names and gives the reason", async () => {
    const view = await render();
    const strip = view.getByRole("navigation", { name: "Languages" });
    expect(strip.querySelector("[data-strip-read-only]")).toBeNull();
    act(() => view.host.setEffectiveAccess(only("ja")));
    const german = within(strip).getByRole("button", { name: /^German/ });
    const japanese = within(strip).getByRole("button", { name: /^Japanese/ });
    const source = within(strip).getByRole("button", { name: /English/ });
    expect(german.textContent).toContain("Read only for you");
    expect(german.getAttribute("title")).toBe("You may change only Japanese in this table. To change more, ask a project owner.");
    const described = view.container.ownerDocument.getElementById(german.getAttribute("aria-describedby") ?? "");
    expect(described?.textContent).toBe("You may change only Japanese in this table. To change more, ask a project owner.");
    expect(japanese.textContent).not.toContain("Read only for you");
    expect(japanese.getAttribute("aria-describedby")).toBeNull();
    // The source is not hers either: it is offered for reading, not for writing.
    expect(source.textContent).toContain("English source");
    expect(source.textContent).toContain("Read only for you");
    act(() => view.host.setEffectiveAccess(null));
    expect(strip.querySelector("[data-strip-read-only]")).toBeNull();
  });

  test("a rule lifted or tightened shows at once, without a reload", async () => {
    const view = await render();
    await toGrid(view);
    expect(view.container.querySelector("[data-read-only]")).toBeNull();
    act(() => view.host.setEffectiveAccess(only()));
    expect(view.container.querySelectorAll("[data-read-only]")).toHaveLength(3);
    expect(view.container.querySelector("[data-read-only]")?.textContent).toContain("You may read this table but change none of its languages.");
    act(() => view.host.setEffectiveAccess(null));
    expect(view.container.querySelector("[data-read-only]")).toBeNull();
  });

  test("a narrowed person is offered no language or source changes and no new string where the source is not theirs", async () => {
    const view = await render();
    act(() => view.host.setEffectiveAccess(only("ja")));
    await toGrid(view);
    await view.user.click(view.getByRole("button", { name: "Options for Japanese" }));
    expect(view.queryByRole("menuitem", { name: /source/i })).toBeNull();
    expect(view.queryByRole("menuitem", { name: /Remove/i })).toBeNull();
    await view.user.keyboard("{Escape}");
    await view.user.click(cell(view, id(1), "text:ja"));
    await view.user.keyboard("{Control>}{Enter}{/Control}");
    expect(view.content().entries).toHaveLength(2);
    expect(view.getByRole("status").textContent).toContain("English is read only for you.");
  });

  test("strings, keys and notes belong to every language: someone narrowed even to the source may not add or change them", async () => {
    const view = await render();
    act(() => view.host.setEffectiveAccess(only("en", "de", "ja")));
    await toGrid(view);
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Control>}{Enter}{/Control}");
    expect(view.content().entries).toHaveLength(2);
    expect(view.getByRole("status").textContent).toBe(
      "Strings, their keys, notes and limits belong to every language, so they are read only for you. You may change only English, German, and Japanese in this table. To change more, ask a project owner.",
    );
    await view.user.keyboard("{Alt>}{Enter}{/Alt}");
    expect((view.getByRole("textbox", { name: "Key" }) as HTMLInputElement).readOnly).toBe(true);
    await view.user.keyboard("{Escape}");
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("{Enter}");
    expect(view.getByRole("textbox", { name: /German/ })).toBeTruthy();
  });

  test("the Work view keeps the text in a read-only field with the reason, and offers no confirming", async () => {
    const view = await render();
    act(() => view.host.setEffectiveAccess(only("ja")));
    const field = view.getByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement;
    expect(field.readOnly).toBe(true);
    const note = view.getByRole("note");
    expect(note.textContent).toBe("German is read only for you. You may change only Japanese in this table. To change more, ask a project owner.");
    expect(field.getAttribute("aria-describedby")).toBe(note.id);
    expect(view.queryByRole("button", { name: /Confirm and next/ })).toBeNull();
    await view.user.type(field, "ionen");
    expect(field.value).toBe("Opt");
    expect(textOf(view.content().entries[1] as never, "de")).toBe("Opt");
  });
});

describe("the language a narrowed person starts in", () => {
  test("is the first one they may change, until they choose", async () => {
    const view = await renderView(tableEditor, { content: TABLE, module: definition });
    expect(view.getByRole("textbox", { name: "Translation into German" })).toBeTruthy();
    act(() => view.host.setEffectiveAccess(only("ja")));
    expect(view.getByRole("textbox", { name: "Translation into Japanese" })).toBeTruthy();
  });
});

describe("a text the server refused", () => {
  test("typed on after the rule changed: the words stay, the note says why, and the saved text can be taken", async () => {
    const view = await render();
    const field = view.getByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement;
    await view.user.type(field, "io");
    // The rule changes on the server first; the browser learns it later.
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/de/"));
    await view.user.type(field, "nen");
    await settle(view);
    expect(field.value).toBe("Optionen");
    const note = view.container.querySelector<HTMLElement>("[data-refused]");
    expect(note?.textContent).toContain("You may not change German here, so your text wasn’t saved. It stays here until you choose.");
    expect(note?.textContent).toContain("Saved: Opt");
    expect(textOf((view.host.server.get(view.documentId)?.content as TranslationTable).entries[1] as never, "de")).toBe("Opt");

    // Typing on goes into the held text, never into its draft mark or basis.
    act(() => view.host.setEffectiveAccess(null));
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/de/"));
    await view.user.type(field, "!");
    for (const conflict of view.document.handle.conflicts) {
      if (conflict.path[4] === "basis" || conflict.path[4] === "draft") {
        expect(String(conflict.mine)).not.toContain("Optionen");
      }
    }

    act(() => view.host.setEffectiveAccess(only("ja")));
    expect(field.readOnly).toBe(true);
    expect(field.value).toBe("Optionen!");
    await view.user.click(within(note as HTMLElement).getByRole("button", { name: "Use the saved one" }));
    expect(view.document.handle.conflicts).toHaveLength(0);
    expect(field.value).toBe("Opt");
  });

  test("typing on goes into the held text, never into the held basis beside it", async () => {
    // An outdated draft: typing writes the text and moves its basis to the current source, and the server refuses
    // both, the basis first.
    const outdated: TranslationTable = {
      sourceLocale: "en",
      locales: ["en", "de"],
      entries: [
        {
          id: id(3),
          key: "menu.quit",
          texts: { en: { text: "Quit" }, de: { basis: textHash("Leave"), text: "Beend", draft: true } },
          earlierSources: { [textHash("Leave")]: "Leave" },
        },
      ],
    };
    const view = await render({ content: outdated });
    const field = view.getByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement;
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/de/"));
    await view.user.type(field, "en");
    await settle(view);
    expect(view.document.handle.conflicts.map((conflict) => conflict.path.at(-1))).toEqual(["basis", "text"]);
    await view.user.type(field, "!");
    const byLeaf = new Map(view.document.handle.conflicts.map((conflict) => [conflict.path.at(-1), conflict.mine]));
    expect(byLeaf.get("text")).toBe("Beenden!");
    expect(byLeaf.get("basis")).toBe(textHash("Quit"));
    expect(field.value).toBe("Beenden!");
    expect(validateTable(view.content())).toEqual([]);
  });

  test("the first Japanese text of a string, refused, stays in the field, is stored nowhere, and the save goes on", async () => {
    const view = await render({ workingLanguage: "ja" });
    const field = view.getByRole("textbox", { name: "Translation into Japanese" }) as HTMLTextAreaElement;
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/ja/"));
    await view.user.type(field, "設定");
    await settle(view);
    expect(field.value).toBe("設定");
    expect(view.container.querySelector("[data-refused]")?.textContent).toContain("Nothing saved yet");
    const stored = view.host.server.get(view.documentId)?.content as TranslationTable;
    expect(Object.keys(stored.entries[1]?.texts ?? {})).toEqual(["en", "de"]);
    expect(view.document.handle.saveState.status).not.toBe("failed");
    view.host.server.restrict(view.documentId, null);
    await view.user.click(within(view.container.querySelector<HTMLElement>("[data-refused]") as HTMLElement).getByRole("button", { name: "Try mine again" }));
    await settle(view);
    expect(textOf((view.host.server.get(view.documentId)?.content as TranslationTable).entries[1] as never, "ja")).toBe("設定");
  });

  test("“Try mine again” stores it once the language is the person's again", async () => {
    const view = await render();
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/de/"));
    await view.user.type(view.getByRole("textbox", { name: "Translation into German" }), "ionen");
    await settle(view);
    view.host.server.restrict(view.documentId, null);
    const note = view.container.querySelector<HTMLElement>("[data-refused]") as HTMLElement;
    await view.user.click(within(note).getByRole("button", { name: "Try mine again" }));
    await settle(view);
    expect(view.container.querySelector("[data-refused]")).toBeNull();
    expect(textOf((view.host.server.get(view.documentId)?.content as TranslationTable).entries[1] as never, "de")).toBe("Optionen");
  });

  test("the grid marks it “Not saved” with the reason, never as someone else's change", async () => {
    const view = await render();
    await toGrid(view);
    view.host.server.restrict(view.documentId, (path) => path.includes("/texts/de/"));
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("{Enter}ionen{Enter}");
    await settle(view);
    const held = cell(view, id(2), "text:de");
    expect(held.querySelector("[data-refused]")).not.toBeNull();
    expect(held.textContent).toContain("Optionen");
    expect(held.textContent).toContain("Not saved");
    expect(held.textContent).toContain("You may not change German, so your text wasn’t saved. Decide at the top of the document.");
    expect(held.textContent).not.toMatch(/someone|saved another/i);
  });
});

/**
 * Has someone's agent save a German text of the second string on the server, then the person type into it, so the
 * person's save meets the agent's and holds a conflict.
 *
 * @param view - the view
 * @param field - the person's field
 * @param by - who saved, with the agent
 */
async function meetAgent(view: View, field: HTMLTextAreaElement, by: UserReferenceView): Promise<void> {
  view.host.server.edit(
    view.documentId,
    (content) => {
      const table = content as TranslationTable;
      return { ...table, entries: table.entries.map((entry, index) => (index === 1 ? { ...entry, texts: { ...entry.texts, de: { text: "Einstellungen", draft: true } } } : entry)) };
    },
    by,
  );
  await view.user.type(field, "ionen");
  await settle(view);
}

describe("agents in conflict notes", () => {
  test("a text another person's agent saved while the person typed names the agent with its person", async () => {
    const view = await render();
    const field = view.getByRole("textbox", { name: "Translation into German" }) as HTMLTextAreaElement;
    await meetAgent(view, field, { username: "ada", displayName: "Ada", agent: { connectionId: "c-1", name: "Claude", ownParticipant: false, personId: "user-ada", personName: "Ada" } });
    expect(view.container.textContent).toContain("Ada (via Claude) saved a different text while you were writing. The field keeps yours until you choose.");
    expect(field.value).toBe("Optionen");
  });

  test("in Japanese the person is addressed, the agent never", async () => {
    const view = await render({ language: "ja" });
    const field = view.container.querySelector("textarea") as HTMLTextAreaElement;
    await meetAgent(view, field, { username: "jonas", displayName: "Jonas", agent: { connectionId: "c-2", name: "Lektor-Bot", ownParticipant: true, personId: "user-jonas", personName: "Jonas" } });
    expect(view.container.textContent).toContain("入力中にLektor-Bot（Jonasさんの代理）が別のテキストを保存しました。選ぶまで欄にはあなたの訳が残ります。");
  });
});

describe("agents on the table", () => {
  test("the person's own agent counts as someone else on a row, named with the person; the person in another tab does not", async () => {
    const view = await render();
    await toGrid(view);
    act(() => {
      view.host.live.join(
        { displayName: "Mira", username: "mira", agent: { connectionId: "c-9", name: "Claude", ownParticipant: false, personId: "user-mira", personName: "Mira" } },
        view.documentId,
        { module: MODULE_ID, state: { cursor: { row: id(2), column: "text:de" } } },
      );
      view.host.live.join({ displayName: "Mira", username: "mira" }, view.documentId, { module: MODULE_ID, state: { cursor: { row: id(1), column: "text:de" } } });
    });
    expect(view.container.querySelector("[data-peer-line]")?.textContent).toBe("Mira (via Claude) on row 2");
    expect(view.container.querySelector(`[data-row-id="${id(2)}"] [data-row-peer]`)).not.toBeNull();
    expect(view.container.querySelector(`[data-row-id="${id(1)}"] [data-row-peer]`)).toBeNull();
  });
});
