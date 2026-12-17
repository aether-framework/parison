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
 * Translation's live demos, one per activity: translating a cell, approving a suggestion and writing a source text,
 * each in the real table editor on a small table of a harbor scene.
 *
 * @remarks
 * Contributed to the shell's `shell/demo@1` through the public SDK alone, like any module's demos. Free of React and
 * the kit, so the entry loads it; the editor itself loads only when a demo shows.
 *
 * @packageDocumentation
 */

import { contribute, demo, demoDocument, type DemoContribution } from "@parison/module-sdk";

import { TABLE } from "./editor/document.ts";
import { textHash } from "./hash.ts";
import { messages } from "./messages.ts";
import type { TranslationEntry, TranslationTable } from "./table.ts";

/** The names of the demos, the activity ids the server declares them under. */
export const DEMOS = Object.freeze({ translate: "translate", review: "review", writeSource: "write-source" });

/** The language every demo translates into: demo data, the same for every reader. */
const TARGET = "de";

/**
 * Loads the editor every demo shows.
 *
 * @returns the real table editor
 */
const EDITOR: DemoContribution["load"] = async () => (await import("./editor/TableEditor.tsx")).TableEditor;

/**
 * Makes one string of the demo table.
 *
 * @param id - the string's id
 * @param key - its key
 * @param texts - its texts by locale; an approved text is marked with `true`
 * @returns the string
 */
function entry(id: string, key: string, texts: Readonly<Record<string, readonly [string, boolean?]>>): TranslationEntry {
  const source = texts["en"]?.[0];
  return {
    id,
    key,
    texts: Object.fromEntries(
      Object.entries(texts).map(([locale, [text, approved]]) => [
        locale,
        {
          text,
          ...(locale === "en" || source === undefined ? {} : { basis: textHash(source) }),
          ...(approved === true ? { approved: textHash(text) } : {}),
        },
      ]),
    ),
  };
}

/**
 * Makes the demo table of the harbor scene.
 *
 * @param gate - the texts of the string `harbor.gate`, which each demo changes
 * @param bell - the texts of the string `harbor.bell`
 * @param review - whether translations must be approved
 * @returns the table
 */
function harbor(gate: Readonly<Record<string, readonly [string, boolean?]>>, bell: Readonly<Record<string, readonly [string, boolean?]>>, review: boolean): TranslationTable {
  return {
    sourceLocale: "en",
    locales: ["en", TARGET, "ja"],
    ...(review ? { review: true as const } : {}),
    entries: [
      entry("019a3000-0000-7000-8000-0000000000a1", "harbor.greeting", {
        en: ["Welcome to the harbor."],
        de: ["Willkommen im Hafen.", true],
        ja: ["港へようこそ。", true],
      }),
      entry("019a3000-0000-7000-8000-0000000000a2", "harbor.gate", gate),
      entry("019a3000-0000-7000-8000-0000000000a3", "harbor.bell", bell),
    ],
  };
}

/** The bell's texts where nothing waits on them. */
const BELL = { en: ["Ring the bell twice."], de: ["Läute die Glocke zweimal.", true], ja: ["鐘を二回鳴らして。", true] } as const;

/** What the demo project holds: its languages. */
const PROJECT = { source: "en", languages: ["en", TARGET, "ja"] } as const;

/**
 * The tab that shows the table, by its name in a language.
 *
 * @param language - the language
 * @returns the tab's name
 */
function gridTab(language: string): string {
  return messages.translate("work.toolbar.grid", undefined, language);
}

/**
 * Translate: the German cell of the gate waits empty; the pointer opens it in the table, types the translation and
 * commits it with Enter, and the cell has its text.
 */
export const translateDemo = contribute("shell/demo@1", DEMOS.translate, {
  load: EDITOR,
  document: demoDocument(TABLE, harbor({ en: ["Open the gate."], ja: ["門を開けて。", true] }, BELL, false), "Harbor"),
  projectLanguages: PROJECT,
  workingLanguage: TARGET,
  zoom: 1.5,
  steps: [
    demo.pointTo(demo.role("tab", gridTab)),
    demo.click(),
    demo.pointTo(demo.marker(`harbor.gate@${TARGET}`)),
    demo.click(2),
    demo.type(() => "Öffne das Tor."),
    demo.press("Enter"),
    demo.still(),
    demo.hold(1800),
  ],
});

/**
 * Review: the German suggestion for the gate waits for review in the Work view; the pointer approves it.
 */
export const reviewDemo = contribute("shell/demo@1", DEMOS.review, {
  load: EDITOR,
  document: demoDocument(TABLE, harbor({ en: ["Open the gate."], de: ["Öffne das Tor."], ja: ["門を開けて。", true] }, BELL, true), "Harbor"),
  projectLanguages: PROJECT,
  workingLanguage: TARGET,
  zoom: 1.4,
  steps: [
    demo.pointTo(demo.role("button", "work.focus.approveNext")),
    demo.click(),
    demo.still(),
    demo.hold(1800),
  ],
});

/**
 * Write the source: the bell's row has no text yet; the pointer opens its source cell in the table and writes it.
 */
export const writeSourceDemo = contribute("shell/demo@1", DEMOS.writeSource, {
  load: EDITOR,
  document: demoDocument(TABLE, harbor({ en: ["Open the gate."], de: ["Öffne das Tor.", true], ja: ["門を開けて。", true] }, {}, false), "Harbor"),
  projectLanguages: PROJECT,
  workingLanguage: "en",
  zoom: 1.5,
  steps: [
    demo.pointTo(demo.role("tab", gridTab)),
    demo.click(),
    demo.pointTo(demo.marker("harbor.bell@en")),
    demo.click(2),
    demo.type(() => "Ring the bell twice."),
    demo.press("Enter"),
    demo.still(),
    demo.hold(1800),
  ],
});
