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
 * The texts of the place where the story leaves as a file, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const EXPORT_CATALOGS = {
  en: {
    export: {
      title: "The story as a file",
      why: "Text that opens in any editor, wiki or repository (Markdown). It holds only what you may see here.",
      which: "What is it for?",
      pitch: "Pitch",
      pitchFor: "For people who don't know your game: the idea, who it is about and how it ends.",
      bible: "Story bible",
      bibleFor: "For everyone who works on it: the idea, the parts, threads, characters and every moment.",
      status: "Status overview",
      statusFor: "For planning: what is written, what is still open and which moments are not settled.",
      language: "Language of the headings",
      languageHint: "What you wrote stays as it is.",
      download: "Download {{name}}",
      downloadFirst: "Download",
      downloaded: "{{name}} is downloaded.",
      incomplete: "Something is missing in this file. Its beginning says what.",
      updating: "Updating the preview…",
      notDownloaded: "The file could not be written, so nothing was downloaded. Try again.",
      stale: "The preview could not be updated. It may lack the latest changes.",
      again: "Try again",
      preview: "Preview of {{name}}",
      more: "The preview ends here. {{name}} goes on.",
    },
  },
  de: {
    export: {
      title: "Die Geschichte als Datei",
      why: "Text, den jeder Editor, jedes Wiki und jedes Repository öffnet (Markdown). Er enthält nur, was du hier sehen darfst.",
      which: "Wofür brauchst du sie?",
      pitch: "Pitch",
      pitchFor: "Für Leute, die dein Spiel nicht kennen: die Idee, um wen es geht und wie es ausgeht.",
      bible: "Story-Bibel",
      bibleFor: "Für alle, die daran arbeiten: die Idee, die Teile, Stränge, Figuren und jeder Moment.",
      status: "Stand der Geschichte",
      statusFor: "Zum Planen: was geschrieben ist, was noch offen ist und welche Momente noch nicht feststehen.",
      language: "Sprache der Überschriften",
      languageHint: "Was du geschrieben hast, bleibt, wie es ist.",
      download: "{{name}} herunterladen",
      downloadFirst: "Herunterladen",
      downloaded: "{{name}} ist heruntergeladen.",
      incomplete: "In dieser Datei fehlt etwas. Was, steht an ihrem Anfang.",
      updating: "Vorschau wird aktualisiert …",
      notDownloaded: "Die Datei konnte nicht geschrieben werden, deshalb wurde nichts heruntergeladen. Versuch es noch einmal.",
      stale: "Die Vorschau konnte nicht aktualisiert werden. Vielleicht fehlen die letzten Änderungen.",
      again: "Noch einmal versuchen",
      preview: "Vorschau von {{name}}",
      more: "Hier endet die Vorschau. {{name}} geht weiter.",
    },
  },
  ja: {
    export: {
      title: "ストーリーをファイルにする",
      why: "どのエディターやWiki、リポジトリでも開けるテキスト（Markdown）です。あなたがここで見られる内容だけが入ります。",
      which: "何に使いますか？",
      pitch: "企画の紹介",
      pitchFor: "ゲームを知らない人へ。アイデア、中心となる人物、結末をまとめます。",
      bible: "ストーリーバイブル",
      bibleFor: "制作に関わる全員へ。アイデア、構成、筋、キャラクター、すべての出来事をまとめます。",
      status: "物語の進み具合",
      statusFor: "計画のために。書けたところ、まだのところ、決まっていない出来事が分かります。",
      language: "見出しの言語",
      languageHint: "あなたが書いた文章はそのままです。",
      download: "{{name}}をダウンロード",
      downloadFirst: "ダウンロード",
      downloaded: "{{name}}をダウンロードしました。",
      incomplete: "このファイルには足りないものがあります。何が足りないかは冒頭に書いてあります。",
      updating: "プレビューを更新しています…",
      notDownloaded: "ファイルを書き出せなかったため、ダウンロードされていません。もう一度お試しください。",
      stale: "プレビューを更新できませんでした。最新の変更が入っていないかもしれません。",
      again: "もう一度試す",
      preview: "{{name}}のプレビュー",
      more: "プレビューはここまでです。{{name}}には続きがあります。",
    },
  },
} as const;

/** Translates them. */
export const exportMessages = defineMessages(EXPORT_CATALOGS, { namespace: "core.story/export" });
