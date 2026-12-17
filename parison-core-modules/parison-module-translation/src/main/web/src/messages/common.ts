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
 * The strings the Work view and the grid share, in English, German and Japanese: the rules of a table, the names of
 * places in it and the labels of the undo history.
 *
 * @remarks
 * Composed with the other parts in `../messages.ts`, which is what views import.
 *
 * @packageDocumentation
 */

/**
 * The shared strings, by language.
 */
export const COMMON = {
  en: {
    change: {
      text: "Edit text",
      clearText: "Clear text",
      note: "Edit note",
      rename: "Rename key",
      add: "Add entry",
      remove: "Remove entry",
      restore: "Restore entry",
      addLanguage: "Add language",
      removeLanguage: "Remove language",
      source: "Change source language",
      confirm: "Confirm text",
      approve: "Approve text",
      sendBack: "Send text back",
      dismiss: "Dismiss warning",
      speaker: "Set speaker",
      maxLength: "Set maximum length",
    },
    place: {
      text: "{{key}} · {{language}}",
      note: "{{key}} · note",
      key: "{{key}} · key",
      entry: "{{key}}",
      languages: "the languages",
      source: "the source language",
      table: "the table",
    },
    problem: {
      malformed: "The content is not a translation table",
      noLocales: "A translation table needs at least one locale",
      invalidLocale: "\"{{value}}\" is not a locale; use a language tag such as en, de or pt-BR",
      duplicateLocale: "The locale {{value}} is listed twice",
      unknownSourceLocale: "The source locale {{value}} is not one of the locales",
      invalidId: "\"{{value}}\" is not a valid entry id",
      duplicateId: "The entry id {{value}} is used twice",
      invalidKey: "\"{{value}}\" is not a valid key; use 1 to {{max}} ASCII letters, digits and . _ - : /",
      duplicateKey: "The key {{value}} is used twice",
      unknownTextLocale: "A text is in {{value}}, which is not one of the locales",
      invalidTextObject: "The text in {{value}} cannot be read",
      invalidHash: "\"{{value}}\" is not a valid text hash",
      basisOnSource: "The source text in {{value}} is marked as a translation",
      invalidMaxLength: "The maximum length {{value}} is not valid; use a whole number from 1 to 10,000",
      invalidSpeaker: "\"{{value}}\" is not a valid speaker; use 1 to 100 characters without line breaks",
      unknownEntry: "There is no entry with the id {{value}}",
      unknownLocale: "The table has no locale {{value}}",
      removeSourceLocale: "The source locale {{value}} cannot be removed",
      ownedRow: "The string {{value}} belongs to another document; its key stays and it goes only with that document",
    },
  },
  de: {
    change: {
      text: "Text bearbeiten",
      clearText: "Text leeren",
      note: "Notiz bearbeiten",
      rename: "Schlüssel umbenennen",
      add: "Eintrag hinzufügen",
      remove: "Eintrag entfernen",
      restore: "Eintrag wiederherstellen",
      addLanguage: "Sprache hinzufügen",
      removeLanguage: "Sprache entfernen",
      source: "Quellsprache ändern",
      confirm: "Text bestätigen",
      approve: "Text freigeben",
      sendBack: "Text zurückgeben",
      dismiss: "Warnung ausblenden",
      speaker: "Sprecher festlegen",
      maxLength: "Höchstlänge festlegen",
    },
    place: {
      text: "{{key}} · {{language}}",
      note: "{{key}} · Notiz",
      key: "{{key}} · Schlüssel",
      entry: "{{key}}",
      languages: "die Sprachen",
      source: "die Quellsprache",
      table: "die Tabelle",
    },
    problem: {
      malformed: "Der Inhalt ist keine Übersetzungstabelle",
      noLocales: "Eine Übersetzungstabelle braucht mindestens eine Sprache",
      invalidLocale: "„{{value}}“ ist kein Sprachkürzel; verwende ein Kürzel wie en, de oder pt-BR",
      duplicateLocale: "Die Sprache {{value}} steht doppelt in der Liste",
      unknownSourceLocale: "Die Quellsprache {{value}} gehört nicht zu den Sprachen",
      invalidId: "„{{value}}“ ist keine gültige Eintrags-ID",
      duplicateId: "Die Eintrags-ID {{value}} kommt doppelt vor",
      invalidKey: "„{{value}}“ ist kein gültiger Schlüssel; erlaubt sind 1 bis {{max}} ASCII-Buchstaben, Ziffern und . _ - : /",
      duplicateKey: "Der Schlüssel {{value}} kommt doppelt vor",
      unknownTextLocale: "Ein Text ist auf {{value}}, das nicht zu den Sprachen gehört",
      invalidTextObject: "Der Text auf {{value}} lässt sich nicht lesen",
      invalidHash: "„{{value}}“ ist kein gültiger Text-Hash",
      basisOnSource: "Der Quelltext auf {{value}} ist als Übersetzung markiert",
      invalidMaxLength: "Die Höchstlänge {{value}} ist ungültig; erlaubt ist eine ganze Zahl von 1 bis 10.000",
      invalidSpeaker: "„{{value}}“ ist keine gültige Sprecherangabe; erlaubt sind 1 bis 100 Zeichen ohne Zeilenumbruch",
      unknownEntry: "Es gibt keinen Eintrag mit der ID {{value}}",
      unknownLocale: "Die Tabelle hat keine Sprache {{value}}",
      removeSourceLocale: "Die Quellsprache {{value}} kann nicht entfernt werden",
      ownedRow: "Der Text {{value}} gehört zu einem anderen Dokument; sein Schlüssel bleibt, und er geht nur mit diesem Dokument",
    },
  },
  ja: {
    change: {
      text: "テキストを編集",
      clearText: "テキストを消去",
      note: "メモを編集",
      rename: "キーの名前を変更",
      add: "項目を追加",
      remove: "項目を削除",
      restore: "項目を復元",
      addLanguage: "言語を追加",
      removeLanguage: "言語を削除",
      source: "原文の言語を変更",
      confirm: "テキストを確定",
      approve: "テキストを承認",
      sendBack: "テキストを差し戻し",
      dismiss: "警告を無視",
      speaker: "話者を設定",
      maxLength: "最大文字数を設定",
    },
    place: {
      text: "{{key}}・{{language}}",
      note: "{{key}}・メモ",
      key: "{{key}}・キー",
      entry: "{{key}}",
      languages: "言語の一覧",
      source: "原文の言語",
      table: "表",
    },
    problem: {
      malformed: "内容が翻訳表の形式ではありません",
      noLocales: "翻訳表には言語が1つ以上必要です",
      invalidLocale: "「{{value}}」は言語タグではありません。en、de、pt-BR のようなタグを使ってください",
      duplicateLocale: "言語 {{value}} が重複しています",
      unknownSourceLocale: "原文の言語 {{value}} が言語の一覧にありません",
      invalidId: "「{{value}}」は有効な項目IDではありません",
      duplicateId: "項目ID {{value}} が重複しています",
      invalidKey: "「{{value}}」は有効なキーではありません。ASCIIの英字・数字と . _ - : / を1～{{max}}文字で使ってください",
      duplicateKey: "キー {{value}} が重複しています",
      unknownTextLocale: "言語の一覧にない {{value}} のテキストがあります",
      invalidTextObject: "{{value}} のテキストを読み込めません",
      invalidHash: "「{{value}}」は有効なテキストのハッシュではありません",
      basisOnSource: "{{value}} の原文が翻訳として記録されています",
      invalidMaxLength: "最大文字数 {{value}} は無効です。1～10,000 の整数を使ってください",
      invalidSpeaker: "「{{value}}」は有効な話者ではありません。改行を含まない1～100文字で入力してください",
      unknownEntry: "ID {{value}} の項目はありません",
      unknownLocale: "この表には言語 {{value}} がありません",
      removeSourceLocale: "原文の言語 {{value}} は削除できません",
      ownedRow: "テキスト {{value}} は別のドキュメントのものです。キーは変わらず、そのドキュメントと一緒にのみ削除されます",
    },
  },
} as const;
