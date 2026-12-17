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
 * The strings of a string's history: the History button, the drawer, the filter and the words for each change.
 *
 * @packageDocumentation
 */

/** The history strings in English, German and Japanese, under the `history` key of the module's catalog. */
export const HISTORY = {
  en: {
    button: "History ({{count}})",
    buttonMore: "History ({{count}}+)",
    buttonEmpty: "History",
    shortcut: "Alt+Shift+H",
    title: "History — {{language}} · {{text}}",
    titleEntry: "History",
    tabDetails: "Details",
    tabHistory: "History ({{count}})",
    lastChange: "{{name}} · {{time}}",
    formerMember: "A former member",
    filter: {
      label: "Show",
      language: "This language",
      all: "All languages",
      source: "Source",
      everything: "Everything",
    },
    event: {
      restored: "Restored an earlier version",
      imported: "Read from a file",
      sourceChanged: "changed the source",
      created: "Added the string",
      removed: "Removed the string",
      key: "Changed the key",
      note: "Changed the note",
      speaker: "Changed the speaker",
      maxLength: "Changed the maximum length",
      returned: "Sent back: {{reason}}",
      older: "From an earlier version of the module, so it cannot be restored.",
    },
    restored: "Restored the {{language}} text of {{time}}.",
    undo: "Undo",
    change: "Restore text",
    emptyLanguage: "Nobody has changed this text yet.",
  },
  de: {
    button: "Verlauf ({{count}})",
    buttonMore: "Verlauf ({{count}}+)",
    buttonEmpty: "Verlauf",
    shortcut: "Alt+Umschalt+H",
    title: "Verlauf — {{language}} · {{text}}",
    titleEntry: "Verlauf",
    tabDetails: "Angaben",
    tabHistory: "Verlauf ({{count}})",
    lastChange: "{{name}} · {{time}}",
    formerMember: "Ein ehemaliges Mitglied",
    filter: {
      label: "Zeigen",
      language: "Diese Sprache",
      all: "Alle Sprachen",
      source: "Quelltext",
      everything: "Alles",
    },
    event: {
      restored: "Eine frühere Fassung wiederhergestellt",
      imported: "Aus einer Datei gelesen",
      sourceChanged: "hat den Quelltext geändert",
      created: "Den String angelegt",
      removed: "Den String gelöscht",
      key: "Den Schlüssel geändert",
      note: "Die Notiz geändert",
      speaker: "Den Sprecher geändert",
      maxLength: "Die Höchstlänge geändert",
      returned: "Zurückgegeben: {{reason}}",
      older: "Aus einer früheren Version des Moduls, darum nicht wiederherstellbar.",
    },
    restored: "Der Text in {{language}} von {{time}} ist wiederhergestellt.",
    undo: "Rückgängig",
    change: "Text wiederherstellen",
    emptyLanguage: "Diesen Text hat noch niemand geändert.",
  },
  ja: {
    button: "履歴（{{count}}）",
    buttonMore: "履歴（{{count}}+）",
    buttonEmpty: "履歴",
    shortcut: "Alt+Shift+H",
    title: "履歴 — {{language}} · {{text}}",
    titleEntry: "履歴",
    tabDetails: "詳細",
    tabHistory: "履歴（{{count}}）",
    lastChange: "{{name}} · {{time}}",
    formerMember: "以前のメンバー",
    filter: {
      label: "表示",
      language: "この言語",
      all: "すべての言語",
      source: "原文",
      everything: "すべて",
    },
    event: {
      restored: "以前の版に戻しました",
      imported: "ファイルから読み込みました",
      sourceChanged: "が原文を変更しました",
      created: "文字列を追加しました",
      removed: "文字列を削除しました",
      key: "キーを変更しました",
      note: "メモを変更しました",
      speaker: "話者を変更しました",
      maxLength: "最大文字数を変更しました",
      returned: "差し戻し：{{reason}}",
      older: "以前のバージョンのモジュールによる変更のため、戻せません。",
    },
    restored: "{{time}} の{{language}}のテキストに戻しました。",
    undo: "元に戻す",
    change: "テキストを戻す",
    emptyLanguage: "このテキストはまだ誰も変更していません。",
  },
} as const;
