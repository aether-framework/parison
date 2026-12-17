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
 * Tests of strings that belong to another module's document and of the speaker field, rendered against the SDK's fake
 * host: the lock and the sentence that explains it, edits next to an owned string, a save the server refuses, picking
 * a speaker, and names that follow a rename.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, waitFor, within } from "@testing-library/react";

import { contribute, defineModule } from "@parison/module-sdk";
import { DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeDocumentSeed, FakeModule } from "@parison/module-sdk/testing";

import type { SpeakerChoice, SpeakerField } from "../api.ts";
import definition, { tableEditor } from "../index.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";

afterEach(() => {
  cleanup();
});

/**
 * Makes a valid id from a number.
 *
 * @param n - the number
 * @returns the id
 */
function id(n: number): string {
  return `01900000-0000-7000-8000-${n.toString(16).padStart(12, "0")}`;
}

/** The character the owned string belongs to. */
const MIRA = id(100);

/** Another character. */
const BRAM = id(101);

/** A table with a character's name as an owned string, then two strings of the table's own. */
const TABLE: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de"],
  entries: [
    {
      id: id(1),
      key: "npc.mira.name",
      texts: { en: { text: "Mira" } },
      owner: { document: MIRA, slot: "name", module: "core.npc" },
    } as TranslationEntry,
    { id: id(2), key: "dialogue.greet", texts: { en: { text: "Welcome!" } }, speaker: "Guard" },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beenden" } } },
  ],
};

/** The characters the fake Characters module offers; a test renames them through {@link rename}. */
let characters: readonly SpeakerChoice[] = [];

/** Who listens to {@link characters}. */
const listeners = new Set<() => void>();

/**
 * Renames the characters the fake module offers, as a rename in its own editor would.
 *
 * @param next - the characters now
 */
function rename(next: readonly SpeakerChoice[]): void {
  characters = next;
  listeners.forEach((listener) => listener());
}

/** A fake Characters module that offers its characters as speakers. */
const CHARACTERS: FakeModule = {
  definition: defineModule({
    id: "core.npc",
    views: [],
    contributions: [
      contribute("core.translation/speaker-field@1", "characters", {
        load: async () => ({
          useSpeakers: () =>
            useSyncExternalStore(
              (listener) => {
                listeners.add(listener);
                return () => listeners.delete(listener);
              },
              () => characters,
            ),
        }),
      } satisfies SpeakerField),
    ],
  }),
  displayName: "Characters",
};

/** The same module without speakers: it only names itself. */
const SILENT_CHARACTERS: FakeModule = {
  definition: defineModule({ id: "core.npc", views: [] }),
  displayName: "Characters",
};

/** Mira as a document of the project. */
const MIRA_DOCUMENT: FakeDocumentSeed = { id: MIRA, module: "core.npc", type: "core.npc/character", name: "Mira", content: {} };

/**
 * Renders the editor and switches it to the grid.
 *
 * @param options - the content, other modules and the project's other documents
 * @returns the rendered view
 */
async function render(
  options: { readonly content?: TranslationTable; readonly modules?: readonly FakeModule[]; readonly projectWork?: readonly FakeDocumentSeed[] } = {},
) {
  const view = await renderView(tableEditor, {
    content: options.content ?? TABLE,
    module: definition,
    modules: options.modules,
    projectWork: options.projectWork,
  });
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
 * Opens the details panel on a string.
 *
 * @param view - the view
 * @param row - the entry id
 * @returns the panel
 */
async function openPanel(view: View, row: string): Promise<HTMLElement> {
  await view.user.click(cell(view, row, "text:en"));
  await view.user.keyboard("{Alt>}{Enter}{/Alt}");
  return view.getByRole("complementary", { name: /Details/ });
}

/**
 * Returns a stored string.
 *
 * @param view - the view
 * @param n - its number
 * @returns the string as the view holds it
 */
function stored(view: View, n: number): TranslationEntry | undefined {
  return view.content().entries.find((each) => each.id === id(n));
}

describe("a string that belongs to a character", () => {
  test("shows a lock and its character's name, explained in one sentence without an id", async () => {
    characters = [{ id: MIRA, name: "Mira", detail: "Smith" }];
    const view = await render({ modules: [CHARACTERS] });
    const source = cell(view, id(1), "text:en");
    await waitFor(() => expect(source.textContent).toContain("Mira"));
    const sentence = "Belongs to Mira in Characters. The key stays, and the string goes only together with Mira.";
    expect(source.textContent).toContain(sentence);
    expect(view.container.textContent).not.toContain(MIRA);
    expect(view.container.textContent).not.toContain("core.npc");
    expect(cell(view, id(2), "text:en").textContent).not.toContain("Belongs to");
  });

  test("names its character from the project and its module by name when no module offers speakers", async () => {
    const view = await render({ modules: [SILENT_CHARACTERS], projectWork: [MIRA_DOCUMENT] });
    await waitFor(() => expect(cell(view, id(1), "text:en").textContent).toContain("Belongs to Mira in Characters."));
  });

  test("says what it can when nothing names the character, never its id", async () => {
    const view = await render();
    expect(cell(view, id(1), "text:en").textContent).toContain("Belongs to another document.");
    expect(view.container.textContent).not.toContain(MIRA);
  });

  test("keeps its key and offers no removal in the panel", async () => {
    characters = [{ id: MIRA, name: "Mira" }];
    const view = await render({ modules: [CHARACTERS] });
    const panel = await openPanel(view, id(1));
    const key = within(panel).getByRole("textbox", { name: "Key" }) as HTMLInputElement;
    expect(key.readOnly).toBe(true);
    await waitFor(() => expect(panel.textContent).toContain("Belongs to Mira in Characters."));
    expect(within(panel).queryByRole("button", { name: "Delete string" })).toBeNull();
    await view.user.type(key, "x{Enter}");
    expect(stored(view, 1)?.key).toBe("npc.mira.name");

    // The panel follows the focus.
    await view.user.click(cell(view, id(3), "text:en"));
    const other = view.getByRole("complementary", { name: /Details/ });
    await waitFor(() => expect((within(other).getByRole("textbox", { name: "Key" }) as HTMLInputElement).value).toBe("menu.quit"));
    expect((within(other).getByRole("textbox", { name: "Key" }) as HTMLInputElement).readOnly).toBe(false);
    expect(within(other).getByRole("button", { name: "Delete string" })).toBeTruthy();
  });

  test("its lock in the panel leads to the character's editor", async () => {
    characters = [{ id: MIRA, name: "Mira" }];
    const view = await render({ modules: [CHARACTERS] });
    const panel = await openPanel(view, id(1));
    await view.user.click(await within(panel).findByRole("button", { name: "Open Mira" }));
    expect(view.host.openedDocuments.at(-1)?.documentId).toBe(MIRA);

    await view.user.click(cell(view, id(3), "text:en"));
    const other = view.getByRole("complementary", { name: /Details/ });
    await waitFor(() => expect((within(other).getByRole("textbox", { name: "Key" }) as HTMLInputElement).value).toBe("menu.quit"));
    expect(within(other).queryByRole("button", { name: /^Open / })).toBeNull();
  });

  test("with a line of its own shows where it is said, and takes speaker and limit from there", async () => {
    const line = { ...TABLE.entries[0], context: "Mira, at the gate", speaker: "Mira", maxLength: 80 } as TranslationEntry;
    const view = await render({ content: { ...TABLE, entries: [line, ...TABLE.entries.slice(1)] }, projectWork: [MIRA_DOCUMENT] });
    const panel = await openPanel(view, id(1));
    expect(panel.textContent).toContain("Mira, at the gate");
    expect((within(panel).getByRole("textbox", { name: "Speaker" }) as HTMLInputElement).readOnly).toBe(true);
    expect((within(panel).getByRole("textbox", { name: "Maximum length" }) as HTMLInputElement).readOnly).toBe(true);
    expect((within(panel).getByRole("textbox", { name: "Note for translators" }) as HTMLInputElement).readOnly).toBe(false);
  });

  test.each([
    ["owner-trashed", "comes back if Mira is restored", false],
    ["slot-gone", "Mira no longer has this line.", true],
    ["owner-removed", "was deleted for good", false],
  ])("set aside as %s says what is true of it", async (reason, words, opens) => {
    const owner = { document: MIRA, slot: "name", module: "core.npc", retired: true, aside: [reason] };
    const entry = { ...TABLE.entries[0], owner } as unknown as TranslationEntry;
    const view = await render({ content: { ...TABLE, entries: [entry, ...TABLE.entries.slice(1)] }, projectWork: [MIRA_DOCUMENT] });
    const panel = await openPanel(view, id(1));
    await waitFor(() => expect(panel.textContent).toContain(words));
    expect(within(panel).queryByRole("button", { name: "Open Mira" }) !== null).toBe(opens);
  });

  test("its texts stay writable, and editing the next string never touches it", async () => {
    const view = await render();
    const before = stored(view, 1);
    await view.user.click(cell(view, id(2), "text:de"));
    await view.user.keyboard("Willkommen!{Enter}");
    expect(stored(view, 2)?.texts["de"]?.text).toBe("Willkommen!");
    expect(stored(view, 1)).toEqual(before);

    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("Mira{Enter}");
    expect(stored(view, 1)?.texts["de"]?.text).toBe("Mira");
    expect(stored(view, 1)?.key).toBe("npc.mira.name");
    expect(stored(view, 1)?.["owner"]).toEqual({ document: MIRA, slot: "name", module: "core.npc" });
  });

  test("a save the server refuses keeps the typed text and says why", async () => {
    const view = await render();
    const reason = "This string belongs to a document you may not change.";
    view.host.server.failNext("save", { problem: "rejected", status: 409, message: reason });
    await view.user.click(cell(view, id(1), "text:de"));
    await view.user.keyboard("Mira die Schmiedin{Enter}");
    await act(async () => {
      await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs);
    });
    await waitFor(() => expect(view.document.handle.saveState.status).toBe("failed"));
    const state = view.document.handle.saveState;
    expect(state.status === "failed" ? state.message : "").toContain(reason);
    expect(stored(view, 1)?.texts["de"]?.text).toBe("Mira die Schmiedin");
    expect(cell(view, id(1), "text:de").textContent).toContain("Mira die Schmiedin");
    const onServer = (view.host.server.get(view.documentId)?.content as TranslationTable).entries[0];
    expect(onServer?.texts["de"]).toBeUndefined();
  });
});

describe("the speaker field", () => {
  test("lists the characters, and picking one writes only who speaks", async () => {
    characters = [
      { id: MIRA, name: "Mira", detail: "Smith" },
      { id: BRAM, name: "Bram" },
    ];
    const view = await render({ modules: [CHARACTERS] });
    const before = view.content();
    const panel = await openPanel(view, id(2));
    const field = await within(panel).findByRole("combobox", { name: "Speaker" });
    await view.user.click(field);
    await view.user.click(await view.findByRole("option", { name: /Mira/ }));

    const after = view.content();
    expect(after.entries[1]?.["speakerRef"]).toEqual({ speaker: { document: MIRA } });
    expect(after.entries[1]?.speaker).toBe("Mira");
    const rest = (entry: TranslationEntry | undefined): Record<string, unknown> =>
      Object.fromEntries(Object.entries(entry ?? {}).filter(([name]) => name !== "speaker" && name !== "speakerRef"));
    expect(rest(after.entries[1])).toEqual(rest(before.entries[1]));
    expect(after.entries[0]).toEqual(before.entries[0]);
    expect(after.entries[2]).toEqual(before.entries[2]);
    expect(after.locales).toEqual(before.locales);
  });

  test("takes a typed name, which lets go of the character", async () => {
    characters = [{ id: MIRA, name: "Mira" }];
    const content: TranslationTable = {
      ...TABLE,
      entries: TABLE.entries.map((entry) => (entry.id === id(2) ? { ...entry, speaker: "Mira", speakerRef: { speaker: { document: MIRA } } } : entry)),
    };
    const view = await render({ content, modules: [CHARACTERS] });
    const panel = await openPanel(view, id(2));
    const field = await within(panel).findByRole("combobox", { name: "Speaker" });
    await view.user.clear(field);
    await view.user.type(field, "Narrator{Enter}");
    expect(stored(view, 2)?.speaker).toBe("Narrator");
    expect(stored(view, 2)?.["speakerRef"]).toBeUndefined();
  });

  test("shows a speaker by the character's current name, following a rename", async () => {
    characters = [{ id: MIRA, name: "Mira" }];
    const content: TranslationTable = {
      ...TABLE,
      entries: TABLE.entries.map((entry) => (entry.id === id(2) ? { ...entry, speaker: "Mira", speakerRef: { speaker: { document: MIRA } } } : entry)),
    };
    const view = await render({ content, modules: [CHARACTERS] });
    await waitFor(() => expect(cell(view, id(2), "text:en").textContent).toContain("· Mira"));
    act(() => rename([{ id: MIRA, name: "Mira Vale" }]));
    await waitFor(() => expect(cell(view, id(2), "text:en").textContent).toContain("· Mira Vale"));
    expect(cell(view, id(1), "text:en").textContent).toContain("Belongs to Mira Vale in Characters.");
    expect(stored(view, 2)?.speaker, "showing a name writes nothing").toBe("Mira");
  });

  test("without a module that offers speakers, the field takes a typed name as before", async () => {
    const view = await render();
    const panel = await openPanel(view, id(3));
    await view.user.type(within(panel).getByRole("textbox", { name: "Speaker" }), "Mira{Enter}");
    expect(stored(view, 3)?.speaker).toBe("Mira");
  });
});
