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
 * The strings of languages a person may only read, of texts the server refused to store for that reason, and of
 * agents' suggestions: the proposal beside the text, accepting and rejecting it, and what became of it.
 *
 * @packageDocumentation
 */

/** The strings in English, German and Japanese, under the `agents` key of the module's catalog. */
export const AGENTS = {
  en: {
    scope: {
      column: "Read only for you",
      reason_one: "You may change only {{languages}} in this table. To change more, ask a project owner.",
      reason_other: "You may change only {{languages}} in this table. To change more, ask a project owner.",
      reasonNone: "You may read this table but change none of its languages. To change one, ask a project owner.",
      cell: "{{language}} is read only for you. {{reason}}",
      strings: "Strings, their keys, notes and limits belong to every language, so they are read only for you. {{reason}}",
    },
    refused: {
      mark: "Not saved",
      hint: "You may not change {{language}}, so your text wasn’t saved. Decide at the top of the document.",
      note: "You may not change {{language}} here, so your text wasn’t saved. It stays here until you choose.",
      copy: "Copy mine",
      copied: "Your text is copied.",
      copyFailed: "Your text couldn’t be copied: this browser doesn’t allow it here.",
      useSaved: "Use the saved one",
      tryAgain: "Try mine again",
      saved: "Saved:",
      nothingSaved: "Nothing saved yet",
    },
    suggestion: {
      by: "{{agent}} suggests",
      removal: "Remove this text",
      reason: "Why: {{reason}}",
      outdated: "Outdated",
      outdatedHint: "The text changed after this suggestion, so it can’t be accepted as it is.",
      accept: "Accept",
      reject: "Reject",
      dismiss: "Dismiss",
      described: "Suggestion by {{agent}}: {{text}}",
      describedOutdated: "Outdated suggestion by {{agent}}: {{text}}",
      accepted: "Suggestion of {{agent}} accepted.",
      rejected: "Suggestion of {{agent}} rejected.",
      stale: "The text changed since {{agent}} suggested this; the suggestion is marked outdated.",
      refused: "Not accepted: {{reason}}",
      failed: "The suggestion couldn’t be decided. Check the connection and try again.",
      none: "No suggestion on this text.",
      keyAccept: "Accept the suggestion",
      keyReject: "Reject the suggestion",
      keys: "Alt+Shift+Y accepts, Alt+Shift+N rejects.",
    },
  },
  de: {
    scope: {
      column: "Für dich nur lesbar",
      reason_one: "Du darfst in dieser Tabelle nur {{languages}} ändern. Für mehr frag einen Projektinhaber.",
      reason_other: "Du darfst in dieser Tabelle nur {{languages}} ändern. Für mehr frag einen Projektinhaber.",
      reasonNone: "Du darfst diese Tabelle lesen, aber keine ihrer Sprachen ändern. Für eine Sprache frag einen Projektinhaber.",
      cell: "{{language}} ist für dich nur lesbar. {{reason}}",
      strings: "Texte mit ihren Schlüsseln, Notizen und Grenzen gehören zu allen Sprachen und sind für dich daher nur lesbar. {{reason}}",
    },
    refused: {
      mark: "Nicht gespeichert",
      hint: "Du darfst {{language}} nicht ändern, daher wurde dein Text nicht gespeichert. Entscheide oben im Dokument.",
      note: "Du darfst {{language}} hier nicht ändern, daher wurde dein Text nicht gespeichert. Er bleibt hier, bis du wählst.",
      copy: "Meins kopieren",
      copied: "Dein Text ist kopiert.",
      copyFailed: "Dein Text ließ sich nicht kopieren: Der Browser erlaubt es hier nicht.",
      useSaved: "Gespeichertes nehmen",
      tryAgain: "Meins noch mal versuchen",
      saved: "Gespeichert:",
      nothingSaved: "Noch nichts gespeichert",
    },
    suggestion: {
      by: "Vorschlag von {{agent}}",
      removal: "Diesen Text entfernen",
      reason: "Warum: {{reason}}",
      outdated: "Veraltet",
      outdatedHint: "Der Text hat sich nach diesem Vorschlag geändert, daher lässt er sich so nicht übernehmen.",
      accept: "Übernehmen",
      reject: "Ablehnen",
      dismiss: "Verwerfen",
      described: "Vorschlag von {{agent}}: {{text}}",
      describedOutdated: "Veralteter Vorschlag von {{agent}}: {{text}}",
      accepted: "Vorschlag von {{agent}} übernommen.",
      rejected: "Vorschlag von {{agent}} abgelehnt.",
      stale: "Der Text hat sich geändert, seit {{agent}} das vorgeschlagen hat; der Vorschlag ist als veraltet markiert.",
      refused: "Nicht übernommen: {{reason}}",
      failed: "Über den Vorschlag ließ sich nicht entscheiden. Prüf die Verbindung und versuch es noch mal.",
      none: "Kein Vorschlag zu diesem Text.",
      keyAccept: "Vorschlag übernehmen",
      keyReject: "Vorschlag ablehnen",
      keys: "Alt+Umschalt+Y übernimmt, Alt+Umschalt+N lehnt ab.",
    },
  },
  ja: {
    scope: {
      column: "閲覧のみ",
      reason_one: "この表で変更できるのは{{languages}}だけです。ほかの言語はプロジェクトのオーナーに依頼してください。",
      reason_other: "この表で変更できるのは{{languages}}だけです。ほかの言語はプロジェクトのオーナーに依頼してください。",
      reasonNone: "この表は閲覧できますが、どの言語も変更できません。変更が必要ならプロジェクトのオーナーに依頼してください。",
      cell: "{{language}}は閲覧のみです。{{reason}}",
      strings: "文字列とそのキー・メモ・文字数制限はすべての言語に関わるため、閲覧のみです。{{reason}}",
    },
    refused: {
      mark: "未保存",
      hint: "{{language}}を変更する権限がないため、テキストは保存されませんでした。ドキュメント上部で選んでください。",
      note: "ここで{{language}}を変更する権限がないため、テキストは保存されませんでした。選ぶまでここに残ります。",
      copy: "自分の訳をコピー",
      copied: "テキストをコピーしました。",
      copyFailed: "テキストをコピーできませんでした。このブラウザーではここでのコピーが許可されていません。",
      useSaved: "保存済みの訳にする",
      tryAgain: "自分の訳でもう一度試す",
      saved: "保存済み：",
      nothingSaved: "まだ保存されていません",
    },
    suggestion: {
      by: "{{agent}}の提案",
      removal: "このテキストを削除",
      reason: "理由：{{reason}}",
      outdated: "古い提案",
      outdatedHint: "提案の後でテキストが変わったため、このままでは採用できません。",
      accept: "採用",
      reject: "却下",
      dismiss: "破棄",
      described: "{{agent}}の提案：{{text}}",
      describedOutdated: "{{agent}}の古い提案：{{text}}",
      accepted: "{{agent}}の提案を採用しました。",
      rejected: "{{agent}}の提案を却下しました。",
      stale: "{{agent}}の提案の後でテキストが変わったため、提案は古いものとして表示されます。",
      refused: "採用できませんでした：{{reason}}",
      failed: "提案を処理できませんでした。接続を確認して、もう一度お試しください。",
      none: "このテキストへの提案はありません。",
      keyAccept: "提案を採用",
      keyReject: "提案を却下",
      keys: "Alt+Shift+Yで採用、Alt+Shift+Nで却下します。",
    },
  },
};
