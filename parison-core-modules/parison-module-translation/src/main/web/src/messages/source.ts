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
 * The strings of the developer's view of a changed source text, in English, German and Japanese: what changed, where
 * translations are outdated by it, the ways to settle it, and the notice that follows a source edit.
 *
 * @remarks
 * Composed under `source` in `../messages.ts`. `language` and `languages` name languages in the interface language;
 * `key` is the string's key, shown where the notice must say which string it means.
 *
 * @packageDocumentation
 */

/**
 * The developer's view's strings, by language.
 */
export const SOURCE = {
  en: {
    title: "This change outdated translations",
    titleSeveral: "Changes to this source outdated translations",
    before: "Before",
    now: "Now",
    outdatedIn: "Outdated in",
    keep_one: "Keep translation",
    keep_other: "Keep translations",
    keepHint: "Keep the translations when the change keeps the meaning, as for a typo, punctuation or casing. Otherwise leave them for the translators.",
    restore: "Restore previous text",
    restoreThis: "Restore this text",
    leave: "Leave outdated for translators",
    kept_one: "Kept {{count}} translation; it counts as current.",
    kept_other: "Kept {{count}} translations; they count as current.",
    restored: "Put the previous source text back; its translations are current again.",
    left: "Left outdated: translators find it in Outdated.",
    edited_one: "{{key}}: {{count}} translation is outdated by this change.",
    edited_other: "{{key}}: {{count}} translations are outdated by this change.",
    keepAction: "Keep translations",
    removed: "removed:",
    added: "added:",
    undo: "Undo",
    kind: {
      casing: "Only the casing changed; the translations probably still fit.",
      punctuation: "Only the punctuation changed; the translations probably still fit.",
      whitespace: "Only spaces or line breaks changed; the translations probably still fit.",
    },
    change: {
      keep: "Keep translations",
      restore: "Restore source text",
    },
  },
  de: {
    title: "Durch diese Änderung sind Übersetzungen veraltet",
    titleSeveral: "Durch Änderungen an dieser Quelle sind Übersetzungen veraltet",
    before: "Vorher",
    now: "Jetzt",
    outdatedIn: "Veraltet in",
    keep_one: "Übersetzung behalten",
    keep_other: "Übersetzungen behalten",
    keepHint: "Behalte die Übersetzungen, wenn die Änderung den Sinn nicht ändert, etwa bei Tippfehlern, Satzzeichen oder Groß- und Kleinschreibung. Sonst überlass sie den Übersetzern.",
    restore: "Vorherigen Text wiederherstellen",
    restoreThis: "Diesen Text wiederherstellen",
    leave: "Für Übersetzer veraltet lassen",
    kept_one: "{{count}} Übersetzung behalten; sie gilt als aktuell.",
    kept_other: "{{count}} Übersetzungen behalten; sie gelten als aktuell.",
    restored: "Vorherige Quelle wiederhergestellt; ihre Übersetzungen sind wieder aktuell.",
    left: "Veraltet gelassen: Übersetzer finden den Text unter „Veraltet“.",
    edited_one: "{{key}}: {{count}} Übersetzung ist durch diese Änderung veraltet.",
    edited_other: "{{key}}: {{count}} Übersetzungen sind durch diese Änderung veraltet.",
    keepAction: "Übersetzungen behalten",
    removed: "entfernt:",
    added: "hinzugefügt:",
    undo: "Rückgängig",
    kind: {
      casing: "Nur die Groß- und Kleinschreibung hat sich geändert; die Übersetzungen passen wahrscheinlich noch.",
      punctuation: "Nur die Satzzeichen haben sich geändert; die Übersetzungen passen wahrscheinlich noch.",
      whitespace: "Nur Leerzeichen oder Zeilenumbrüche haben sich geändert; die Übersetzungen passen wahrscheinlich noch.",
    },
    change: {
      keep: "Übersetzungen behalten",
      restore: "Quelltext wiederherstellen",
    },
  },
  ja: {
    title: "この変更で翻訳が古くなりました",
    titleSeveral: "この原文の変更で翻訳が古くなりました",
    before: "変更前",
    now: "現在",
    outdatedIn: "要更新の言語",
    keep_other: "翻訳を維持",
    keepHint: "誤字・句読点・大文字小文字など、意味が変わらない変更なら翻訳を維持します。そうでなければ翻訳者に任せます。",
    restore: "以前のテキストに戻す",
    restoreThis: "このテキストに戻す",
    leave: "翻訳者に任せる",
    kept_other: "翻訳{{count}}件を維持しました。最新として扱われます。",
    restored: "以前の原文に戻しました。その翻訳は再び最新です。",
    left: "古いままにしました。翻訳者は「要更新」で見つけられます。",
    edited_other: "{{key}}：この変更で翻訳{{count}}件が古くなりました。",
    keepAction: "翻訳を維持",
    removed: "削除：",
    added: "追加：",
    undo: "元に戻す",
    kind: {
      casing: "大文字・小文字だけが変わりました。翻訳はおそらくそのままで問題ありません。",
      punctuation: "句読点だけが変わりました。翻訳はおそらくそのままで問題ありません。",
      whitespace: "空白や改行だけが変わりました。翻訳はおそらくそのままで問題ありません。",
    },
    change: {
      keep: "翻訳を維持",
      restore: "原文を戻す",
    },
  },
} as const;
