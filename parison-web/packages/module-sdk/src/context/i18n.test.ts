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
 * Tests of a module's strings outside React: translating from the catalogs, through an attached host, and the types
 * that check the catalogs.
 *
 * @packageDocumentation
 */

import assert from "node:assert/strict";
import { afterEach, describe, test } from "node:test";

import type { HostBridge } from "../contracts/host.ts";
import type { CatalogsByLanguage, MessageValues, Translate } from "../contracts/messages.ts";
import { defineModule } from "../define/define.ts";
import { attachBridge } from "../host/bridge-helpers.ts";
import { defineMessages, translateFrom } from "./i18n.ts";

/** The strings most tests translate. */
const messages = defineMessages({
  en: {
    title: "Translations",
    greeting: "Hello, {{name}}!",
    spaced: "{{ count }} of {{total}}",
    grid: { entries_one: "{{count}} entry", entries_other: "{{count}} entries", empty: "No entries" },
    onlyEnglish: "Only in English",
    items_zero: "No items",
    items_one: "One item",
    items_other: "{{count}} items",
  },
  de: {
    title: "Übersetzungen",
    greeting: "Hallo, {{name}}!",
    spaced: "{{ count }} von {{total}}",
    grid: { entries_one: "{{count}} Eintrag", entries_other: "{{count}} Einträge", empty: "Keine Einträge" },
    onlyEnglish: "",
    items_one: "Ein Eintrag",
    items_other: "{{count}} Einträge",
  },
  ja: {
    title: "翻訳",
    greeting: "こんにちは、{{name}}さん",
    spaced: "{{ count }} / {{total}}",
    grid: { entries_other: "{{count}}件", empty: "項目なし" },
    onlyEnglish: "英語のみ",
    items_other: "{{count}}個",
  },
});

/** Detaches the bridges a test attached. */
const detachers: (() => void)[] = [];

afterEach(() => {
  for (const detach of detachers.splice(0)) {
    detach();
  }
});

/**
 * Creates a bridge that knows only translation, records its calls and answers from a fixed text.
 *
 * @param registered - the namespaces the bridge has catalogs for
 * @param language - the interface language
 * @returns the bridge and its recorded calls
 */
function translatingBridge(
  registered: readonly string[],
  language = "de",
): { readonly bridge: HostBridge; readonly calls: unknown[][] } {
  const calls: unknown[][] = [];
  const bridge = {
    language: () => language,
    hasMessages: (namespace: string) => registered.includes(namespace),
    translate: (namespace: string, key: string, values?: MessageValues, target?: string) => {
      calls.push([namespace, key, values, target]);
      return `host:${namespace}:${key}:${target ?? "-"}`;
    },
  } as unknown as HostBridge;
  detachers.push(attachBridge(bridge));
  return { bridge, calls };
}

describe("translate without a host", () => {
  test("translates into English by default and into a listed language on request", () => {
    assert.equal(messages.translate("title"), "Translations");
    assert.equal(messages.translate("title", {}, "de"), "Übersetzungen");
    assert.equal(messages.translate("title", undefined, "ja"), "翻訳");
  });

  test("follows nested keys", () => {
    assert.equal(messages.translate("grid.empty", {}, "de"), "Keine Einträge");
  });

  test("fills placeholders, with or without spaces inside the braces, and leaves unknown ones as they are", () => {
    assert.equal(messages.translate("greeting", { name: "Ada" }), "Hello, Ada!");
    assert.equal(messages.translate("spaced", { count: 2, total: 9 } as never, "de"), "2 von 9");
    assert.equal(messages.translate("greeting"), "Hello, {{name}}!");
    assert.equal(messages.translate("greeting", { other: "x" }), "Hello, {{name}}!");
  });

  test("chooses the plural form by the language's plural rules", () => {
    assert.equal(messages.translate("grid.entries", { count: 1 }), "1 entry");
    assert.equal(messages.translate("grid.entries", { count: 2 }), "2 entries");
    assert.equal(messages.translate("grid.entries", { count: 1 }, "de"), "1 Eintrag");
    assert.equal(messages.translate("grid.entries", { count: 5 }, "de"), "5 Einträge");
    assert.equal(messages.translate("grid.entries", { count: 1 }, "ja"), "1件");
    assert.equal(messages.translate("grid.entries", { count: 1.5 }), "1.5 entries");
  });

  test("uses the zero form for a count of 0 where the catalog has one", () => {
    assert.equal(messages.translate("items", { count: 0 }), "No items");
    assert.equal(messages.translate("items", { count: 0 }, "de"), "0 Einträge");
    assert.equal(messages.translate("items", { count: 1 }), "One item");
  });

  test("falls back to the primary subtag, then to English", () => {
    assert.equal(messages.translate("title", {}, "de-AT"), "Übersetzungen");
    assert.equal(messages.translate("title", {}, "fr"), "Translations");
    assert.equal(messages.translate("grid.entries", { count: 1 }, "fr"), "1 entry");
    assert.equal(messages.translate("grid.entries", { count: 3 }, "pt-BR"), "3 entries");
  });

  test("treats an empty text as a text", () => {
    assert.equal(messages.translate("onlyEnglish", {}, "de"), "");
  });

  test("gives the key itself when no catalog has it, and never throws", () => {
    const loose = messages.translate as unknown as (key: string, values?: MessageValues, language?: string) => string;
    assert.equal(loose("missing.key"), "missing.key");
    assert.equal(loose("grid"), "grid");
    assert.equal(loose("title.deeper"), "title.deeper");
    assert.equal(loose("constructor"), "constructor");
    assert.equal(loose("title", {}, "not a language tag"), "Translations");
  });
});

describe("translateFrom", () => {
  test("uses English plural rules for a text that comes from the English fallback", () => {
    const catalogs: CatalogsByLanguage = { en: { files_one: "{{count}} file", files_other: "{{count}} files" }, ar: {} };
    assert.equal(translateFrom(catalogs, "files", { count: 1 }, "ar"), "1 file");
    assert.equal(translateFrom(catalogs, "files", { count: 0 }, "ar"), "0 files");
  });

  test("selects the Russian categories a catalog lists", () => {
    const catalogs: CatalogsByLanguage = {
      en: { files_one: "{{count}} file", files_other: "{{count}} files" },
      ru: { files_one: "{{count}} файл", files_few: "{{count}} файла", files_many: "{{count}} файлов", files_other: "{{count}} файла" },
    };
    assert.equal(translateFrom(catalogs, "files", { count: 1 }, "ru"), "1 файл");
    assert.equal(translateFrom(catalogs, "files", { count: 3 }, "ru"), "3 файла");
    assert.equal(translateFrom(catalogs, "files", { count: 5 }, "ru"), "5 файлов");
  });

  test("uses the plain key when a count is given but no plural form exists", () => {
    assert.equal(translateFrom({ en: { total: "{{count}} in all" } }, "total", { count: 1 }, "en"), "1 in all");
  });
});

describe("translate with a host", () => {
  test("asks the host for a namespace it has, in the interface language by default", () => {
    const kit = defineMessages({ en: { close: "Close" } }, { namespace: "parison.ui" });
    const { calls } = translatingBridge(["parison.ui"], "ja");
    assert.equal(kit.translate("close"), "host:parison.ui:close:ja");
    assert.equal(kit.translate("close", { a: 1 }, "de"), "host:parison.ui:close:de");
    assert.deepEqual(calls, [
      ["parison.ui", "close", undefined, "ja"],
      ["parison.ui", "close", { a: 1 }, "de"],
    ]);
  });

  test("asks the host for a module's strings once the module's definition bound them", () => {
    const strings = defineMessages({ en: { title: "Notes" } });
    const { calls } = translatingBridge(["acme.notes"]);
    assert.equal(strings.translate("title"), "Notes", "not bound yet: read from the catalogs");
    defineModule({ id: "acme.notes", messages: strings, views: [] });
    assert.equal(strings.translate("title"), "host:acme.notes:title:de");
    assert.equal(calls.length, 1);
  });

  test("reads the catalogs in the interface language when the host lacks the namespace", () => {
    const strings = defineMessages({ en: { title: "Notes" }, de: { title: "Notizen" } }, { namespace: "acme.unregistered" });
    const { calls } = translatingBridge([], "de");
    assert.equal(strings.translate("title"), "Notizen");
    assert.equal(calls.length, 0);
  });

  test("falls back to the catalogs when the host throws", () => {
    const strings = defineMessages({ en: { title: "Notes" } }, { namespace: "acme.throwing" });
    detachers.push(
      attachBridge({
        language: () => "en",
        hasMessages: () => true,
        translate: () => {
          throw new Error("broken");
        },
      } as unknown as HostBridge),
    );
    assert.equal(strings.translate("title"), "Notes");
  });

  test("uses the most recently attached bridge and returns to the one before after detaching", () => {
    const kit = defineMessages({ en: { close: "Close" } }, { namespace: "parison.kit" });
    translatingBridge(["parison.kit"], "de");
    const detachSecond = attachBridge({
      language: () => "ja",
      hasMessages: () => true,
      translate: () => "second",
    } as unknown as HostBridge);
    assert.equal(kit.translate("close"), "second");
    detachSecond();
    detachSecond();
    assert.equal(kit.translate("close"), "host:parison.kit:close:de");
  });
});

describe("defineMessages", () => {
  test("freezes the result and the catalogs, and keeps the catalogs as given", () => {
    const catalogs = { en: { title: "Notes", nested: { a: "A" } } };
    const strings = defineMessages(catalogs);
    assert.equal(strings.catalogs, catalogs);
    assert.equal(strings.namespace, null);
    assert.equal(Object.isFrozen(strings), true);
    assert.equal(Object.isFrozen(catalogs.en.nested), true);
  });

  test("keeps a namespace", () => {
    assert.equal(defineMessages({ en: { a: "A" } }, { namespace: "parison.ui" }).namespace, "parison.ui");
  });

  test("refuses catalogs without English and an empty namespace", () => {
    assert.throws(() => defineMessages({} as never), /needs an English catalog/);
    assert.throws(() => defineMessages({ en: "text" } as never), /needs an English catalog/);
    assert.throws(() => defineMessages({ en: { a: "A" } }, { namespace: "" }), /non-empty string/);
  });
});

describe("the catalog types", () => {
  test("refuse a listed language with a missing key, and accept an unlisted language", () => {
    defineMessages({
      en: { title: "Notes", body: "Body" },
      // @ts-expect-error a listed language must have every key
      de: { title: "Notizen" },
    });
    defineMessages({
      en: { title: "Notes", nested: { a: "A" } },
      // @ts-expect-error a listed language must have every nested key too
      de: { title: "Notizen", nested: {} },
    });
    defineMessages({
      en: { title: "Notes" },
      // @ts-expect-error a listed language may not add keys
      de: { title: "Notizen", extra: "Extra" },
    });
    // English alone is complete: every other language falls back to it.
    const englishOnly = defineMessages({ en: { title: "Notes" } });
    assert.equal(englishOnly.translate("title", {}, "ja"), "Notes");
  });

  test("ask a plural family only for its other form in other languages", () => {
    defineMessages({
      en: { files_one: "{{count}} file", files_other: "{{count}} files" },
      ja: { files_other: "{{count}}件" },
      ru: { files_one: "…", files_few: "…", files_many: "…", files_other: "…" },
    });
    defineMessages({
      en: { files_one: "{{count}} file", files_other: "{{count}} files" },
      // @ts-expect-error the other form is required
      ja: { files_one: "{{count}}件" },
    });
  });

  test("refuse dotted keys", () => {
    defineMessages({
      // @ts-expect-error keys never contain dots
      en: { "a.b": "A" },
    });
  });

  test("type the keys of translate and useT", () => {
    const strings = defineMessages({ en: { title: "Notes", files_one: "{{count}} file", files_other: "{{count}} files" } });
    assert.equal(strings.translate("files", { count: 2 }), "2 files");
    assert.equal(strings.translate("files_one"), "{{count}} file");
    // @ts-expect-error a plural base needs a count
    strings.translate("files");
    // @ts-expect-error an unknown key
    strings.translate("titel");
    const t: Translate<{ title: "Notes"; files_one: "x"; files_other: "y" }> = (() => "") as never;
    // @ts-expect-error a plural base needs a count in useT too
    t("files", {});
    t("title");
  });
});
