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
 * The strings of the person's own changes, of the changes drawer that "Since your last visit" opens, of selecting a
 * whole queue, and of the keyboard shortcuts the view lists in the shortcut sheet.
 *
 * @packageDocumentation
 */

/** The strings in English, German and Japanese, under the `changes` key of the module's catalog. */
export const CHANGES = {
  en: {
    byYou: "Changed by you · {{time}}",
    shift: "Shift",
    ctrl: "Ctrl",
    space: "Space",
    onlyMine: "Only my changes",
    showEveryone: "Show every string",
    selected: "Selected",
    noneMine: "You have not changed any of these strings.",
    selectAll: "Select all {{n}}",
    selectAllLabel: "Select all {{n}} strings in {{queue}}",
    drawer: {
      title: "Changes",
      titleBy: "Changes by {{name}}",
      since: "Since {{time}}",
      empty: "Nothing in this document changed since then.",
      go: "Go to “{{text}}”",
      removed: "A string removed since",
      whose: "Whose changes",
      everyone: "Everyone",
    },
    keys: {
      work: "Work view",
      grid: "Grid",
      selection: "Selected strings",
      switchView: "Switch between Work and Grid",
      regions: "Move between the parts of the view",
      confirm: "Confirm the text and go on",
      next: "Next string",
      history: "History of the string",
      list: "Back to the list of strings",
      nextWork: "Next string with work",
      select: "Select the string",
      selectAll: "Select every string shown",
      details: "Details of the string",
      newString: "New string",
      search: "Search",
      bulkConfirm: "Confirm the selected drafts",
      bulkKeep: "Keep the selected translations",
      bulkApprove: "Approve the selected texts",
      clearSelection: "Clear the selection",
    },
  },
  de: {
    byYou: "Von dir geändert · {{time}}",
    shift: "Umschalt",
    ctrl: "Strg",
    space: "Leertaste",
    onlyMine: "Nur meine Änderungen",
    showEveryone: "Alle Texte zeigen",
    selected: "Ausgewählt",
    noneMine: "Du hast keinen dieser Texte geändert.",
    selectAll: "Alle {{n}} auswählen",
    selectAllLabel: "Alle {{n}} Texte in {{queue}} auswählen",
    drawer: {
      title: "Änderungen",
      titleBy: "Änderungen von {{name}}",
      since: "Seit {{time}}",
      empty: "In diesem Dokument hat sich seitdem nichts geändert.",
      go: "Zu „{{text}}“",
      removed: "Ein seitdem entfernter Text",
      whose: "Wessen Änderungen",
      everyone: "Alle",
    },
    keys: {
      work: "Arbeitsansicht",
      grid: "Tabelle",
      selection: "Ausgewählte Texte",
      switchView: "Zwischen Arbeitsansicht und Tabelle wechseln",
      regions: "Zwischen den Bereichen der Ansicht wechseln",
      confirm: "Text bestätigen und weiter",
      next: "Nächster Text",
      history: "Verlauf des Textes",
      list: "Zurück zur Liste der Texte",
      nextWork: "Nächster Text mit Arbeit",
      select: "Text auswählen",
      selectAll: "Alle gezeigten Texte auswählen",
      details: "Angaben zum Text",
      newString: "Neuer Text",
      search: "Suchen",
      bulkConfirm: "Ausgewählte Entwürfe bestätigen",
      bulkKeep: "Ausgewählte Übersetzungen behalten",
      bulkApprove: "Ausgewählte Texte freigeben",
      clearSelection: "Auswahl aufheben",
    },
  },
  ja: {
    byYou: "自分が変更 · {{time}}",
    shift: "Shift",
    ctrl: "Ctrl",
    space: "スペース",
    onlyMine: "自分の変更のみ",
    showEveryone: "すべてのテキストを表示",
    selected: "選択済み",
    noneMine: "これらのテキストはまだ変更していません。",
    selectAll: "{{n}}件をすべて選択",
    selectAllLabel: "{{queue}}の{{n}}件をすべて選択",
    drawer: {
      title: "変更",
      titleBy: "{{name}}さんの変更",
      since: "{{time}}以降",
      empty: "それ以降、このドキュメントに変更はありません。",
      go: "「{{text}}」へ移動",
      removed: "その後削除されたテキスト",
      whose: "誰の変更",
      everyone: "全員",
    },
    keys: {
      work: "作業ビュー",
      grid: "グリッド",
      selection: "選択したテキスト",
      switchView: "作業ビューとグリッドを切り替え",
      regions: "ビューの領域間を移動",
      confirm: "テキストを確定して次へ",
      next: "次のテキスト",
      history: "テキストの履歴",
      list: "テキスト一覧に戻る",
      nextWork: "作業が残る次のテキスト",
      select: "テキストを選択",
      selectAll: "表示中のテキストをすべて選択",
      details: "テキストの詳細",
      newString: "新しいテキスト",
      search: "検索",
      bulkConfirm: "選択した下書きを確定",
      bulkKeep: "選択した翻訳を維持",
      bulkApprove: "選択したテキストを承認",
      clearSelection: "選択を解除",
    },
  },
} as const;
