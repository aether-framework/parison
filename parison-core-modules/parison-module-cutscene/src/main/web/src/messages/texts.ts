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
 * The strings of the fields for what is said.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const TEXTS = {
  en: {
    loading: "Loading the words …",
    elsewhere: "The words stand in Translation. They cannot be shown here.",
    notSaved: "Not saved yet",
    retry: "Try again",
    two: "Two versions",
    keptTitle: "Texts that need you",
    deletedLine: "This line was deleted while you were writing.",
    lostName: "This name was not taken over.",
    lostNameHint: "Its field went away while you were typing. Copy it if you need it.",
    lostNote: "The step of this note was deleted while you were writing.",
    lostHint: "This text is no longer in the scene. Copy it if you need it.",
    locked: "You can only read this document now. This text is not in the scene. Copy it if you need it.",
    lockedLine: "You can only read this document now. Your words are kept in this browser and go to Translation once you may edit again. Copy them if you need them.",
    letGo: "Let it go",
    copy: "Copy text",
    copied: "Copied",
  },
  de: {
    loading: "Worte werden geladen …",
    elsewhere: "Die Worte stehen in der Übersetzung. Hier lassen sie sich nicht zeigen.",
    notSaved: "Noch nicht gespeichert",
    retry: "Noch einmal versuchen",
    two: "Zwei Fassungen",
    keptTitle: "Texte, die dich brauchen",
    deletedLine: "Diese Zeile wurde gelöscht, während du geschrieben hast.",
    lostName: "Dieser Name wurde nicht übernommen.",
    lostNameHint: "Sein Feld ist verschwunden, während du getippt hast. Kopiere ihn, wenn du ihn brauchst.",
    lostNote: "Der Schritt zu dieser Notiz wurde gelöscht, während du geschrieben hast.",
    lostHint: "Dieser Text steht nicht mehr in der Szene. Kopiere ihn, wenn du ihn brauchst.",
    locked: "Du kannst dieses Dokument gerade nur lesen. Dieser Text steht nicht in der Szene. Kopiere ihn, wenn du ihn brauchst.",
    lockedLine: "Du kannst dieses Dokument gerade nur lesen. Deine Worte bleiben in diesem Browser und gehen an Translation, sobald du wieder bearbeiten darfst. Kopiere sie, wenn du sie brauchst.",
    letGo: "Gehen lassen",
    copy: "Text kopieren",
    copied: "Kopiert",
  },
  ja: {
    loading: "言葉を読み込み中…",
    elsewhere: "言葉は翻訳にあります。ここには表示できません。",
    notSaved: "まだ保存されていません",
    retry: "もう一度試す",
    two: "2つの版",
    keptTitle: "確認が必要なテキスト",
    deletedLine: "入力中にこの行が削除されました。",
    lostName: "この名前は反映されませんでした。",
    lostNameHint: "入力中に入力欄がなくなりました。必要ならコピーしてください。",
    lostNote: "入力中に、このメモのステップが削除されました。",
    lostHint: "このテキストはもうシーンにありません。必要ならコピーしてください。",
    locked: "今はこのドキュメントを閲覧のみできます。このテキストはシーンに入っていません。必要ならコピーしてください。",
    lockedLine: "今はこのドキュメントを閲覧のみできます。入力した言葉はこのブラウザに保管され、再び編集できるようになると Translation に送られます。必要ならコピーしてください。",
    letGo: "手放す",
    copy: "テキストをコピー",
    copied: "コピーしました",
  },
} as const;
