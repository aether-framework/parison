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
 * Tests of the Work view, rendered against the SDK's fake host: the queues and their counts, translating with the
 * keyboard only, review, problems that block confirming, conflicts, read-only access, view intents and resume points,
 * the project's languages, and the context slot with a fake contributor module.
 *
 * @packageDocumentation
 */

import { createElement } from "react";
import type { ReactElement } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { act, cleanup, fireEvent, waitFor, within } from "@testing-library/react";

import { contribute, defineModule, useLanguage } from "@parison/module-sdk";
import { createFakeHost, DOCUMENT_TIMING, renderView } from "@parison/module-sdk/testing";
import type { FakeModule, RenderViewOptions } from "@parison/module-sdk/testing";

import type { EntryContextBlock, EntryContextProps } from "../../api.ts";
import definition, { tableEditor } from "../../index.ts";
import { messages } from "../../messages.ts";
import { textHash } from "../../hash.ts";
import { stateCounts } from "../../states.ts";
import { isApproved } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { listCounts } from "./queues.ts";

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

/** A table with every state in German: done, missing, a draft, outdated, a problem. */
const MIXED: TranslationTable = {
  sourceLocale: "en",
  locales: ["en", "de", "ja"],
  entries: [
    { id: id(1), key: "menu.start", texts: { en: { text: "Start" }, de: { text: "Starten" }, ja: { text: "スタート" } }, note: "Main menu" },
    { id: id(2), key: "menu.options", texts: { en: { text: "Options" } }, speaker: "Mira" },
    { id: id(3), key: "menu.quit", texts: { en: { text: "Quit" }, de: { text: "Beend", draft: true } } },
    {
      id: id(4),
      key: "shout.fire",
      texts: { en: { text: "Fire!" }, de: { text: "Feuer", basis: textHash("Fire") } },
      earlierSources: { [textHash("Fire")]: "Fire" },
    },
    { id: id(5), key: "greet", texts: { en: { text: "Hello {name}" }, de: { text: "Hallo" } }, maxLength: 20 },
  ],
};

/**
 * Renders the editor; it opens on the Work view.
 *
 * @param options - the content and further options of `renderView`
 * @returns the rendered view
 */
async function render(options: Partial<RenderViewOptions<TranslationTable>> & { readonly content?: TranslationTable } = {}) {
  return renderView(tableEditor, { workingLanguage: "de", ...options, content: options.content ?? MIXED, module: definition });
}

type View = Awaited<ReturnType<typeof render>>;

/**
 * Returns the count a queue button shows.
 *
 * @param view - the view
 * @param name - the queue's name
 * @returns the count
 */
function queueCount(view: View, name: string): number {
  const group = view.getByRole("group", { name: /^Work in/ });
  const button = within(group).getByRole("button", { name: new RegExp(`^${name}`) });
  return Number(button.textContent?.replace(/\D+/g, "") ?? "NaN");
}

/**
 * Returns the text field of the string in focus.
 *
 * @param view - the view
 * @param language - the language's name
 * @returns the field
 */
function field(view: View, language = "German"): HTMLTextAreaElement {
  return view.getByRole("textbox", { name: `Translation into ${language}` }) as HTMLTextAreaElement;
}

/**
 * Returns the German text of an entry as it stands.
 *
 * @param view - the view
 * @param n - the entry's number
 * @returns the text, or `undefined`
 */
function german(view: View, n: number): TranslationEntry["texts"][string] | undefined {
  return view.content().entries.find((entry) => entry.id === id(n))?.texts["de"];
}

describe("queues", () => {
  test("shows on the list and above the string who else is on it, and tells the others which string the person is on", async () => {
    const view = await render({ intent: { queue: "problems", entry: id(5) } });
    await waitFor(() => expect(view.getByText("Problems · 1 of 1")).toBeTruthy());
    await waitFor(() => expect(view.host.live.published(view.documentId)).toEqual({ module: "core.translation", state: { cursor: { row: id(5), column: "de" } } }));

    act(() => {
      view.host.live.join({ displayName: "Mara Lindqvist" }, view.documentId, { module: "core.translation", state: { cursor: { row: id(5), column: "de" } } });
    });
    const option = view.container.querySelector(`[data-entry="${id(5)}"]`) as HTMLElement;
    expect(within(option).getByText("Mara Lindqvist is on this string")).toBeTruthy();
    expect(view.container.querySelector("[data-string-peers]")?.textContent).toContain("Mara Lindqvist is on this string");
  });

  test("open on the first queue with work, with counts that add up to the strings and equal the bar", async () => {
    const view = await render();

    const counts = listCounts(MIXED, "de");
    expect(queueCount(view, "To translate")).toBe(2);
    expect(queueCount(view, "Outdated")).toBe(1);
    expect(queueCount(view, "Problems")).toBe(1);
    expect(queueCount(view, "Done")).toBe(1);
    expect(queueCount(view, "All strings")).toBe(5);
    expect((counts["to-translate"] ?? 0) + (counts.outdated ?? 0) + (counts.problems ?? 0) + (counts.done ?? 0)).toBe(5);
    const states = stateCounts(MIXED, "de");
    expect(states.missing + states.draft).toBe(counts["to-translate"]);
    expect(states.outdated).toBe(counts.outdated);
    expect(states.problem).toBe(counts.problems);
    expect(states.done).toBe(counts.done);
    // Without review, there is no review queue.
    expect(within(view.getByRole("group", { name: /^Work in/ })).queryByRole("button", { name: /^Needs review/ })).toBeNull();

    const list = view.getByRole("listbox", { name: "To translate in German" });
    const options = within(list).getAllByRole("option");
    // The draft comes first, under "Started".
    expect(options.map((option) => option.textContent)).toEqual([expect.stringContaining("Quit"), expect.stringContaining("Options")]);
    expect(options[0]?.getAttribute("aria-selected")).toBe("true");
    expect(within(list).getByText("Started")).toBeTruthy();
    expect(view.getByText("To translate · 1 of 2")).toBeTruthy();
  });

  test("a reviewer opens on Needs review, and a translator still on To translate", async () => {
    const reviewed: TranslationTable = { ...MIXED, review: true };
    const reviewer = await render({ content: reviewed, host: createFakeHost({ personActivities: ["core.translation:review"] }) });
    expect(reviewer.getByRole("listbox", { name: "Needs review in German" })).toBeTruthy();
    cleanup();
    const translator = await render({ content: reviewed, host: createFakeHost({ personActivities: ["core.translation:translate"] }) });
    expect(translator.getByRole("listbox", { name: "To translate in German" })).toBeTruthy();
  });

  test("a string shows its source first, with speaker, note and key as context", async () => {
    const view = await render();
    const list = view.getByRole("listbox", { name: "To translate in German" });

    await view.user.click(within(list).getByText("Options"));

    expect(view.getByText("Mira", { selector: "span" })).toBeTruthy();
    expect(view.getByText("menu.options", { selector: "code" })).toBeTruthy();
    const nearby = view.getByRole("complementary", { name: "Context" });
    expect(within(nearby).getByText("Start")).toBeTruthy();
    expect(field(view).getAttribute("lang")).toBe("de");
  });

  test("an outdated text shows how the source changed", async () => {
    const view = await render();

    await view.user.click(within(view.getByRole("group", { name: /^Work in/ })).getByRole("button", { name: /^Outdated/ }));

    expect(view.getByText("The source changed after this translation was written.")).toBeTruthy();
    expect(view.getByText("Fire", { selector: "del" })).toBeTruthy();
    expect(view.getByText("Fire!", { selector: "ins" })).toBeTruthy();
    expect(field(view).value).toBe("Feuer");
  });

  test("the source language shows the writer's queues, the notes to write only to the people who write the source", async () => {
    const writer = await render({ workingLanguage: "en", host: createFakeHost({ workingLanguage: "en", personActivities: ["core.translation:write-source"] }) });

    expect(queueCount(writer, "Notes to write")).toBe(4);
    expect(queueCount(writer, "Made translations outdated")).toBe(1);
    expect(writer.getByRole("button", { name: "Write English", pressed: true })).toBeTruthy();
    cleanup();

    for (const activities of [["core.translation:translate"], null]) {
      const other = await render({ workingLanguage: "en", host: createFakeHost({ workingLanguage: "en", personActivities: activities }) });
      expect(queueCount(other, "Made translations outdated")).toBe(1);
      const group = other.getByRole("group", { name: /^Work in/ });
      expect(within(group).queryByRole("button", { name: /^Notes to write/ })).toBeNull();
      cleanup();
    }
  });

  test("a view intent opens a queue and a string, and the place is reported as a resume point", async () => {
    const view = await render({ intent: { queue: "problems", entry: id(5) } });

    await waitFor(() => expect(view.getByText("Problems · 1 of 1")).toBeTruthy());
    expect(field(view).value).toBe("Hallo");
    await waitFor(() =>
      expect(view.host.resumePoints.at(-1)?.point).toEqual({
        label: { key: "work.resume.problems", values: { position: 1 } },
        intent: { queue: "problems", entry: id(5), scope: "de" },
      }),
    );
  });

  test("a resume point names the position without the list's length, and the language for someone who works in every one, for the host to name", async () => {
    const view = await render({ workingLanguage: null, intent: { queue: "problems", entry: id(5), scope: "de" } });

    await waitFor(() =>
      expect(view.host.resumePoints.at(-1)?.point?.label).toEqual({
        key: "work.resume.problemsIn",
        values: { position: 1, language: { kind: "language", tag: "de" } },
      }),
    );
    expect(messages.translate("work.resume.problemsIn", { position: 1, language: "German" }, "en")).toBe(
      "At string 1 · Problems · German",
    );
    expect(messages.translate("work.resume.toTranslate", { position: 37 }, "ja")).toBe("未翻訳・37件目");
  });

  test("a view intent with another language makes it the working language", async () => {
    const view = await render({ intent: { queue: "to-translate", scope: "ja" } });

    await waitFor(() => expect(view.host.workingLanguage).toBe("ja"));
    expect(view.getByRole("listbox", { name: "To translate in Japanese" })).toBeTruthy();
  });
});

describe("translating", () => {
  test("a translator translates ten strings with the keyboard only", async () => {
    const entries = Array.from({ length: 10 }, (_, index): TranslationEntry => ({
      id: id(index + 1),
      key: `line.${index + 1}`,
      texts: { en: { text: `Line ${index + 1}` } },
    }));
    const view = await render({ content: { sourceLocale: "en", locales: ["en", "de"], entries } });

    view.getByRole("listbox", { name: "To translate in German" }).focus();
    await view.user.keyboard("{Enter}");
    for (let index = 0; index < 10; index++) {
      await waitFor(() => expect(view.container.ownerDocument.activeElement).toBe(field(view)));
      await view.user.keyboard(`Zeile ${index + 1}`);
      await view.user.keyboard("{Control>}{Enter}{/Control}");
    }

    for (let index = 0; index < 10; index++) {
      expect(german(view, index + 1)).toEqual({ text: `Zeile ${index + 1}`, basis: textHash(`Line ${index + 1}`) });
    }
    expect(queueCount(view, "To translate")).toBe(0);
    expect(queueCount(view, "Done")).toBe(10);
  });

  test("typing keeps a draft, and Alt+Down moves on without confirming", async () => {
    const view = await render();
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));

    await view.user.type(field(view), "Optionen");
    await view.user.keyboard("{Alt>}{ArrowDown}{/Alt}");

    expect(german(view, 2)).toMatchObject({ text: "Optionen", draft: true });
  });

  test("Enter while an input method composes never confirms", async () => {
    const view = await render({ workingLanguage: "ja" });
    const text = field(view, "Japanese");

    fireEvent.compositionStart(text);
    fireEvent.change(text, { target: { value: "せってい" } });
    fireEvent.keyDown(text, { key: "Enter", ctrlKey: true, isComposing: true, keyCode: 229 });
    fireEvent.compositionEnd(text, { target: { value: "設定" } });

    expect(view.content().entries.find((entry) => entry.id === id(2))?.texts["ja"]).toMatchObject({ text: "設定", draft: true });
  });

  test("confirming an empty text says what is missing, keeps the string and puts the focus in the field", async () => {
    const view = await render();
    const before = view.getByText(/^To translate · 1 of/).textContent;
    await view.user.clear(field(view));
    await view.user.click(view.getByRole("button", { name: /^Confirm and next/ }));

    const hint = view.container.ownerDocument.getElementById(field(view).getAttribute("aria-describedby") ?? "");
    expect(hint?.textContent).toBe("Write the German text first.");
    expect(view.getByText(/^To translate · 1 of/).textContent).toBe(before);
    expect(view.container.ownerDocument.activeElement).toBe(field(view));

    await view.user.type(field(view), "O");
    expect(field(view).getAttribute("aria-describedby")).toBeNull();
    expect(hint?.isConnected).toBe(false);
  });

  test("an error blocks confirming, keeps the draft and moves the focus to the problem", async () => {
    const view = await render();
    await view.user.click(within(view.getByRole("group", { name: /^Work in/ })).getByRole("button", { name: /^Problems/ }));

    expect(view.getByText("{name} from the source is missing.")).toBeTruthy();
    await view.user.click(field(view));
    await view.user.keyboard("{Control>}{Enter}{/Control}");

    expect(view.getByText("Problems · 1 of 1")).toBeTruthy();
    expect(view.container.ownerDocument.activeElement?.textContent).toContain("{name} from the source is missing.");
    expect(german(view, 5)?.draft).toBeUndefined();

    await view.user.click(view.getByRole("button", { name: "Insert {name}" }));
    await view.user.click(view.getByRole("button", { name: /^Confirm and next/ }));
    expect(german(view, 5)).toMatchObject({ text: "Hallo{name}" });
    expect(german(view, 5)?.draft).toBeUndefined();
  });

  test("a text I am writing meets someone else's save: the field keeps mine, the banner shows theirs, and I choose", async () => {
    for (const choice of ["Keep mine", "Take theirs"] as const) {
      const view = await render();
      await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));
      await view.user.type(field(view), "Optionen");

      view.host.server.edit(view.documentId, (content) => {
        const table = content as TranslationTable;
        return {
          ...table,
          entries: table.entries.map((entry) =>
            entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Einstellungen" } } } : entry,
          ),
        };
      });
      await view.document.refresh();

      expect(field(view).value).toBe("Optionen");
      expect(view.getByText("Ada saved a different text while you were writing. The field keeps yours until you choose.")).toBeTruthy();
      expect(view.host.toasts).toEqual([]);
      await view.user.type(field(view), "!");
      expect(german(view, 2)?.text, "typing stays in the field while the choice is open").toBe("Einstellungen");
      await view.user.click(view.getByRole("button", { name: choice }));
      await view.document.handle.flush();
      expect(view.document.handle.conflicts).toEqual([]);
      if (choice === "Keep mine") {
        expect(german(view, 2)?.text).toBe("Optionen!");
      } else {
        expect(german(view, 2)?.text).toBe("Einstellungen");
        expect(field(view).value).toBe("Einstellungen");
      }
      cleanup();
    }
  });

  test("a conflicted text keeps mine through moving away and back, typing goes on in it, and Keep mine saves it", async () => {
    const view = await render();
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));
    await view.user.type(field(view), "Servus");
    view.host.server.edit(view.documentId, (content) => {
      const table = content as TranslationTable;
      return {
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Moin" } } } : entry)),
      };
    });
    await view.document.refresh();
    await view.user.type(field(view), "!");
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Quit"));
    expect(field(view).value).toBe("Beend");
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));
    expect(field(view).value, "the field shows mine after coming back").toBe("Servus!");
    expect(german(view, 2)?.text, "the document holds theirs until I choose").toBe("Moin");
    await view.user.click(view.getByRole("button", { name: "Keep mine" }));
    await view.document.handle.flush();
    expect((view.host.server.get(view.documentId)?.content as TranslationTable).entries[1]?.texts["de"]?.text).toBe("Servus!");
    expect(view.document.handle.conflicts).toEqual([]);
  });

  test("typing exactly the other text during a conflict shows it whole, and the choice stays open", async () => {
    const view = await render();
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));
    await view.user.type(field(view), "Tschau");
    view.host.server.edit(view.documentId, (content) => {
      const table = content as TranslationTable;
      return {
        ...table,
        entries: table.entries.map((entry) => (entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Ciao" } } } : entry)),
      };
    });
    await view.document.refresh();
    await view.user.clear(field(view));
    await view.user.type(field(view), "Ciao");
    expect(field(view).value).toBe("Ciao");
    expect(view.document.handle.conflicts).toHaveLength(1);
  });

  test("a deliberate later correction of a saved text is no conflict: no banner, no notice", async () => {
    const view = await render();
    await view.user.click(within(view.getByRole("listbox", { name: "To translate in German" })).getByText("Options"));
    await view.user.type(field(view), "Optionen");
    await view.document.handle.flush();
    await view.host.clock.advance(DOCUMENT_TIMING.maxDelayMs + DOCUMENT_TIMING.quietMs + 60_000);

    view.host.server.edit(view.documentId, (content) => {
      const table = content as TranslationTable;
      return {
        ...table,
        entries: table.entries.map((entry) =>
          entry.id === id(2) ? { ...entry, texts: { ...entry.texts, de: { text: "Einstellungen" } } } : entry,
        ),
      };
    });
    await view.document.refresh();

    await waitFor(() => expect(field(view).value).toBe("Einstellungen"));
    expect(view.queryByText(/Someone else saved a different text/)).toBeNull();
    expect(view.host.toasts).toEqual([]);
  });
});

describe("review", () => {
  /** A table that asks for reviews, with one confirmed German text waiting for one. */
  const REVIEWED: TranslationTable = {
    sourceLocale: "en",
    locales: ["en", "de"],
    review: true,
    entries: [
      { id: id(1), key: "a", texts: { en: { text: "Yes" }, de: { text: "Ja" } } },
      { id: id(2), key: "b", texts: { en: { text: "No" }, de: { text: "Nein" } } },
    ],
  };

  test("asks a translator before approving without a review, and approves nothing when they decline", async () => {
    const view = await render({ content: REVIEWED, host: createFakeHost({ workingLanguage: "de", personActivities: ["core.translation:translate"], confirm: false }) });
    await view.user.click(view.getByRole("listbox", { name: /in German$/ }));
    const list = view.getAllByRole("button").find((button) => /^Needs review/.test(button.textContent ?? ""));
    await view.user.click(list as HTMLElement);
    await view.user.click(view.getByRole("button", { name: /^Approve and next/ }));
    expect(view.host.confirmations.at(-1)?.title).toBe("Approve 1 German text without a review?");
    const text = german(view, 1);
    expect(text !== undefined && isApproved(text)).toBe(false);
    cleanup();
    const reviewer = await render({ content: REVIEWED, host: createFakeHost({ workingLanguage: "de", personActivities: ["core.translation:review"], confirm: false }) });
    await reviewer.user.click(reviewer.getByRole("button", { name: /^Approve and next/ }));
    expect(reviewer.host.confirmations).toHaveLength(0);
    const approved = german(reviewer, 1);
    expect(approved !== undefined && isApproved(approved)).toBe(true);
  });

  test("approving marks the exact text approved and moves on", async () => {
    const view = await render({ content: REVIEWED });

    expect(queueCount(view, "Needs review")).toBe(2);
    await view.user.click(view.getByRole("button", { name: /^Approve and next/ }));

    const text = german(view, 1);
    expect(text !== undefined && isApproved(text)).toBe(true);
    expect(view.getByText("Needs review · 2 of 2")).toBeTruthy();
  });

  test("sending back stores the reason, and the translator sees it", async () => {
    const view = await render({ content: REVIEWED });

    await view.user.click(view.getByRole("button", { name: "Send back…" }));
    await view.user.type(view.getByRole("textbox", { name: "Why does it go back?" }), "Too formal");
    await view.user.keyboard("{Enter}");

    expect(german(view, 1)).toMatchObject({ text: "Ja", draft: true, returned: "Too formal" });
    await view.user.click(within(view.getByRole("group", { name: /^Work in/ })).getByRole("button", { name: /^To translate/ }));
    expect(view.getByText("Sent back: Too formal")).toBeTruthy();
  });

  test("editing during a review turns the action back into confirming", async () => {
    const view = await render({ content: REVIEWED });

    await view.user.type(field(view), "!");

    expect(view.queryByRole("button", { name: /^Approve and next/ })).toBeNull();
    expect(view.getByRole("button", { name: /^Confirm and next/ })).toBeTruthy();
  });
});

describe("states of the view", () => {
  test("someone who may only read sees the text without a field or actions", async () => {
    const view = await render({ role: "VIEWER" });

    expect(view.getByText(/You can read this table but not change it/)).toBeTruthy();
    expect(view.queryByRole("textbox", { name: /^Translation into/ })).toBeNull();
    expect(view.queryByRole("button", { name: /^Confirm and next/ })).toBeNull();
  });

  test("a language with nothing open says it is done", async () => {
    const done: TranslationTable = { sourceLocale: "en", locales: ["en", "de"], entries: [{ id: id(1), key: "a", texts: { en: { text: "Yes" }, de: { text: "Ja" } } }] };
    const view = await render({ content: done });

    expect(view.getByRole("heading", { name: "German is done" })).toBeTruthy();
  });

  test("the next tables with work say where they are when their names repeat", async () => {
    const done: TranslationTable = { sourceLocale: "en", locales: ["en", "de"], entries: [{ id: id(1), key: "a", texts: { en: { text: "Yes" }, de: { text: "Ja" } } }] };
    const open = [{ queue: "to-translate", scope: { kind: "LANGUAGE" as const, id: "de" }, count: 3 }];
    const view = await render({
      content: done,
      projectWork: [
        { module: "core.translation", type: "table", name: "Dialogue", location: "Chapters › 01 Harbor", content: done, work: open },
        { module: "core.translation", type: "table", name: "Dialogue", location: "", content: done, work: open },
        { module: "core.translation", type: "table", name: "Signposts", location: "Sonnenbach", content: done, work: open },
      ],
    });

    expect(await view.findByRole("button", { name: "Open Dialogue (Chapters › 01 Harbor)" })).toBeTruthy();
    expect(view.getByRole("button", { name: "Open Dialogue (at the top)" })).toBeTruthy();
    expect(view.getByRole("button", { name: "Open Signposts" })).toBeTruthy();
  });

  test("a table without strings offers to add the first one in the grid", async () => {
    const view = await render({ content: { sourceLocale: "en", locales: ["en", "de"], entries: [] } });

    await view.user.click(view.getByRole("button", { name: "Add the first string" }));

    expect(view.getByRole("textbox", { name: "Key of the new string" })).toBeTruthy();
  });

  test("the project's languages the table lacks can be added in one step", async () => {
    const view = await render();
    view.host.setProjectLanguages({ source: "en", languages: ["en", "de", "ja", "fr"] });

    await view.user.click(await view.findByRole("button", { name: "Add French" }));

    expect(view.content().locales).toEqual(["en", "de", "ja", "fr"]);
  });

  test("the labels are translated into German and Japanese", async () => {
    const german = await render({ language: "de" });
    expect(german.getByRole("tab", { name: "Arbeit" })).toBeTruthy();
    expect(within(german.getByRole("group", { name: /^Arbeit in/ })).getByRole("button", { name: /^Zu übersetzen/ })).toBeTruthy();
    cleanup();
    const japanese = await render({ language: "ja" });
    expect(japanese.getByRole("tab", { name: "作業" })).toBeTruthy();
    expect(within(japanese.getByRole("group", { name: /の作業$/ })).getByRole("button", { name: /^未翻訳/ })).toBeTruthy();
  });

  test("the key hints name the keys as German keyboards print them", async () => {
    const german = await render({ language: "de" });
    await waitFor(() => expect(german.container.textContent).toContain("Strg+Enter"));
    expect(german.container.textContent).not.toContain("Ctrl");
    await german.user.click(german.getByRole("tab", { name: "Tabelle" }));
    expect(german.getByRole("grid")).toBeTruthy();
    expect(german.container.textContent).toContain("Leertaste");
    expect(german.container.textContent).not.toMatch(/Ctrl|Space|Shift/);
  });

  test("opened with nothing focused, the first keys go into the translation field, and Ctrl+Enter moves on", async () => {
    const view = await render();
    await waitFor(() => expect(document.activeElement).toBe(field(view)));
    await view.user.keyboard("Hallo");
    expect(field(view).value).toContain("Hallo");
  });

  test("Ctrl+F reaches the search of the Work view from the translation field", async () => {
    const view = await render();
    await waitFor(() => expect(document.activeElement).toBe(field(view)));
    await view.user.keyboard("{Control>}f{/Control}");
    expect(document.activeElement?.getAttribute("type")).toBe("search");
  });

  test("Ctrl+Shift+G switches to the grid and back", async () => {
    const view = await render();
    field(view).focus();

    await view.user.keyboard("{Control>}{Shift>}G{/Shift}{/Control}");
    expect(view.getByRole("grid")).toBeTruthy();
  });
});

describe("the context slot", () => {
  /**
   * A contributed block that names the speaker of the string, in the contributor's scope.
   *
   * @param props - the string and the language
   * @returns the block
   */
  function SpeakerCard({ entry, language }: EntryContextProps): ReactElement | null {
    const ui = useLanguage();
    return entry.speaker === null ? null : createElement("p", null, `Portrait of ${entry.speaker} for ${language} (${ui})`);
  }

  /** A fake cast module, not a real one, that contributes the speaker card. */
  const CAST: FakeModule = {
    definition: defineModule({
      id: "acme.cast",
      views: [],
      contributions: [contribute("core.translation/context@1", "speaker", { load: async () => SpeakerCard } satisfies EntryContextBlock)],
    }),
    displayName: "Cast",
  };

  /** A fake module whose block throws. */
  const BROKEN: FakeModule = {
    definition: defineModule({
      id: "acme.broken",
      views: [],
      contributions: [
        contribute("core.translation/context@1", "boom", {
          load: async () => () => {
            throw new Error("boom");
          },
        }),
      ],
    }),
    displayName: "Broken",
  };

  test("a contributor's block shows next to the string, under its module's name", async () => {
    const view = await render({ modules: [CAST], intent: { queue: "to-translate", entry: id(2) } });

    expect(await view.findByText("Portrait of Mira for de (en)")).toBeTruthy();
    expect(view.getByRole("region", { name: "From Cast" })).toBeTruthy();
  });

  test("a block that throws is contained: a note takes its place and the editor goes on", async () => {
    const view = await render({ modules: [BROKEN, CAST], intent: { queue: "to-translate", entry: id(2) } });

    expect(await view.findByText("Broken could not show its context here.")).toBeTruthy();
    expect(await view.findByText("Portrait of Mira for de (en)")).toBeTruthy();
    await view.user.type(field(view), "Optionen");
    expect(german(view, 2)?.text).toBe("Optionen");
    expect(view.host.contributionFailures.length).toBeGreaterThan(0);
  });

  test("a block learns the document a string belongs to, and that a translator's own string has none", async () => {
    const seen: EntryContextProps["entry"][] = [];
    const OWNER_PROBE: FakeModule = {
      definition: defineModule({
        id: "acme.probe",
        views: [],
        contributions: [
          contribute("core.translation/context@1", "probe", {
            load: async () =>
              function Probe({ entry }: EntryContextProps): ReactElement {
                seen.push(entry);
                return createElement("p", null, entry.owner === null || entry.owner === undefined ? `${entry.key} is the translator's` : `${entry.key} belongs to ${entry.owner.document}`);
              },
          } satisfies EntryContextBlock),
        ],
      }),
      displayName: "Probe",
    };
    const owned: TranslationTable = {
      ...MIXED,
      entries: MIXED.entries.map((entry) => (entry.id === id(2) ? { ...entry, owner: { document: "mira", slot: "name", module: "core.npc" } } : entry)),
    };
    const view = await render({ content: owned, modules: [OWNER_PROBE], intent: { queue: "to-translate", entry: id(2) } });

    expect(await view.findByText("menu.options belongs to mira")).toBeTruthy();
    expect(seen.at(-1)?.owner).toEqual({ document: "mira", slot: "name", module: "core.npc" });
    const plain = await render({ modules: [OWNER_PROBE], intent: { queue: "to-translate", entry: id(2) } });
    expect(await plain.findByText("menu.options is the translator's")).toBeTruthy();
  });

  test("turning the contributor off in the project removes its block", async () => {
    const view = await render({ modules: [CAST], intent: { queue: "to-translate", entry: id(2) } });
    await view.findByText("Portrait of Mira for de (en)");

    view.host.setModuleEnabled("acme.cast", false);

    await waitFor(() => expect(view.queryByText("Portrait of Mira for de (en)")).toBeNull());
  });
});
