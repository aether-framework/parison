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
 * The strings of the questions before a structural change by someone whose work it is not, in English, German and
 * Japanese: approving without reviewing, renaming a key and creating a string without writing the source.
 *
 * @remarks
 * Composed under `structural` in `../messages.ts`. Each question says what the change does and what follows for the
 * others; `count` picks the plural form, `language` names the working language in the interface language.
 *
 * @packageDocumentation
 */

/**
 * The strings of the structural questions, by language.
 */
export const STRUCTURAL = {
  en: {
    cancel: "Cancel",
    approve: {
      title_one: "Approve {{count}} {{language}} text without a review?",
      title_other: "Approve {{count}} {{language}} texts without a review?",
      text: "Approving is the reviewers' step, and reviewing is not among what you do in this project.",
      consequence_one: "The text counts as final and leaves Needs review, so no reviewer looks at it again.",
      consequence_other: "The texts count as final and leave Needs review, so no reviewer looks at them again.",
      confirm_one: "Approve",
      confirm_other: "Approve {{count}}",
    },
    rename: {
      title: "Rename {{from}} to {{to}}?",
      text: "The game finds its texts by their keys. Keys belong to the people who write the source and the code.",
      consequence: "The game's code asks for {{from}} until a developer changes it, and shows no text there until then.",
      confirm: "Rename key",
      keep: "Keep the key",
    },
    create: {
      title: "Add a new string?",
      text: "New strings come from the people who write the source, and writing it is not among what you do in this project.",
      consequence: "Every language gets one more text to translate, and the game shows it only once a developer uses its key.",
      confirm: "Add string",
    },
  },
  de: {
    cancel: "Abbrechen",
    approve: {
      title_one: "{{count}} Text auf {{language}} ohne Prüfung freigeben?",
      title_other: "{{count}} Texte auf {{language}} ohne Prüfung freigeben?",
      text: "Freigeben ist der Schritt der Prüfer, und Prüfen gehört nicht zu dem, was du in diesem Projekt machst.",
      consequence_one: "Der Text gilt als fertig und verlässt „Zu prüfen“, niemand aus der Prüfung sieht ihn noch einmal an.",
      consequence_other: "Die Texte gelten als fertig und verlassen „Zu prüfen“, niemand aus der Prüfung sieht sie noch einmal an.",
      confirm_one: "Freigeben",
      confirm_other: "{{count}} freigeben",
    },
    rename: {
      title: "{{from}} in {{to}} umbenennen?",
      text: "Das Spiel findet seine Texte über ihre Schlüssel. Schlüssel gehören denen, die den Ausgangstext und den Code schreiben.",
      consequence: "Der Code des Spiels fragt nach {{from}}, bis jemand aus der Entwicklung ihn ändert, und zeigt dort bis dahin keinen Text.",
      confirm: "Schlüssel umbenennen",
      keep: "Schlüssel behalten",
    },
    create: {
      title: "Neuen Text anlegen?",
      text: "Neue Texte kommen von denen, die den Ausgangstext schreiben, und das gehört nicht zu dem, was du in diesem Projekt machst.",
      consequence: "Jede Sprache bekommt einen Text mehr zu übersetzen, und das Spiel zeigt ihn erst, wenn jemand aus der Entwicklung seinen Schlüssel verwendet.",
      confirm: "Text anlegen",
    },
  },
  ja: {
    cancel: "キャンセル",
    approve: {
      title_one: "{{language}}のテキスト {{count}} 件をレビューなしで承認しますか？",
      title_other: "{{language}}のテキスト {{count}} 件をレビューなしで承認しますか？",
      text: "承認はレビュー担当の作業です。このプロジェクトであなたはレビューを担当していません。",
      consequence_one: "このテキストは完成扱いになって「要レビュー」から外れ、レビュー担当がもう一度見ることはありません。",
      consequence_other: "これらのテキストは完成扱いになって「要レビュー」から外れ、レビュー担当がもう一度見ることはありません。",
      confirm_one: "承認",
      confirm_other: "{{count}} 件を承認",
    },
    rename: {
      title: "{{from}} を {{to}} に変更しますか？",
      text: "ゲームはキーでテキストを探します。キーは原文とコードを書く人が管理します。",
      consequence: "開発者がコードを変更するまで、ゲームは {{from}} を探し続け、その場所にはテキストが表示されません。",
      confirm: "キーを変更",
      keep: "キーを変更しない",
    },
    create: {
      title: "新しいテキストを追加しますか？",
      text: "新しいテキストは原文を書く人が追加します。このプロジェクトであなたは原文の作成を担当していません。",
      consequence: "すべての言語で翻訳するテキストが 1 件増え、開発者がキーを使うまでゲームには表示されません。",
      confirm: "テキストを追加",
    },
  },
};
