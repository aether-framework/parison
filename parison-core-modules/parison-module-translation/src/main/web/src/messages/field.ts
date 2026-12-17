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
 * The strings of the field a line is typed in inside another module's view, and of the question when someone deletes
 * that line meanwhile, in English, German and Japanese.
 *
 * @remarks
 * Composed under `field` in `../messages.ts`. `label` is the field's name in the embedding view, such as "Line", and
 * `person` the name of a person. A sentence says only what is known: "not saved yet" and not "lost", and no person
 * where none is known.
 *
 * @packageDocumentation
 */

/**
 * The strings of the field, by language.
 */
export const FIELD = {
  en: {
    saving: "Saving",
    saved: "Saved",
    notSaved: "Not saved yet",
    offline: "No connection",
    offlineHint: "Your text is kept in this browser and is saved when the connection is back.",
    offlineUnkept: "Your text is not saved yet, and this browser cannot keep it. Leave this page open or copy the text.",
    refusedHint: "Your text stays here.",
    retry: "Try again",
    loading: "Loading the text",
    loadFailed: "The texts could not be loaded.",
    unconfirmed: "The server did not confirm that it has this text.",
    unread: "This browser keeps text you typed earlier that this page cannot read. Reload the page; until then the text stays in this browser.",
    damaged: "This browser keeps text you typed earlier that is damaged and cannot be read. It stays in this browser.",
    reload: "Reload",
    two: "Two versions",
    asked: "Someone changed this text while you were writing. Both versions are here until you choose.",
    theirs: "The other text",
    theirsEmpty: "The other person emptied the text.",
    keepMine: "Keep mine",
    takeTheirs: "Take the other one",
    missing: "Missing: {{languages}}",
    missingMany: "Missing in {{count}} languages",
    outdated: "Out of date: {{languages}}",
    outdatedMany: "Out of date in {{count}} languages",
    undo: "Write “{{label}}”",
    bringBackStep: "Bring the line back",
    deletedBy: "{{person}} deleted this line while you were writing.",
    deletedBySomeone: "This line was deleted while you were writing.",
    deletedYourself: "You deleted this line while another text waited for your choice.",
    deletedHint: "Your text stays here, and you can go on writing. Bring the line back with its text and translations, or let it go.",
    deletedLocked: "You can only read this document now, so the line cannot be brought back. Copy your text if you need it.",
    deletedNoPlace: "The place of this line is gone too, so it cannot be brought back. Copy your text if you need it.",
    bringBack: "Bring it back",
    letGo: "Let it go",
    copy: "Copy text",
    copied: "Copied",
  },
  de: {
    saving: "Wird gespeichert",
    saved: "Gespeichert",
    notSaved: "Noch nicht gespeichert",
    offline: "Keine Verbindung",
    offlineHint: "Dein Text bleibt in diesem Browser und wird gespeichert, sobald die Verbindung wieder da ist.",
    offlineUnkept: "Dein Text ist noch nicht gespeichert, und dieser Browser kann ihn nicht aufheben. Lass die Seite offen oder kopiere den Text.",
    refusedHint: "Dein Text bleibt hier.",
    retry: "Noch einmal versuchen",
    loading: "Der Text wird geladen",
    loadFailed: "Die Texte konnten nicht geladen werden.",
    unconfirmed: "Der Server hat nicht bestätigt, dass er diesen Text hat.",
    unread: "In diesem Browser liegt noch Text von dir, den diese Seite nicht lesen kann. Lade die Seite neu; bis dahin bleibt er in diesem Browser.",
    damaged: "In diesem Browser liegt noch Text von dir, der beschädigt ist und sich nicht lesen lässt. Er bleibt in diesem Browser.",
    reload: "Neu laden",
    two: "Zwei Fassungen",
    asked: "Jemand hat diesen Text geändert, während du geschrieben hast. Beide Fassungen bleiben hier, bis du dich entscheidest.",
    theirs: "Der andere Text",
    theirsEmpty: "Die andere Person hat den Text geleert.",
    keepMine: "Meinen behalten",
    takeTheirs: "Den anderen nehmen",
    missing: "Fehlt: {{languages}}",
    missingMany: "Fehlt in {{count}} Sprachen",
    outdated: "Veraltet: {{languages}}",
    outdatedMany: "Veraltet in {{count}} Sprachen",
    undo: "„{{label}}“ schreiben",
    bringBackStep: "Zeile zurückholen",
    deletedBy: "{{person}} hat diese Zeile gelöscht, während du geschrieben hast.",
    deletedBySomeone: "Diese Zeile wurde gelöscht, während du geschrieben hast.",
    deletedYourself: "Du hast diese Zeile gelöscht, während ein anderer Text auf deine Wahl gewartet hat.",
    deletedHint: "Dein Text bleibt hier, und du kannst weiterschreiben. Hol die Zeile mit Text und Übersetzungen zurück oder lass sie gehen.",
    deletedLocked: "Du kannst dieses Dokument gerade nur lesen, deshalb lässt sich die Zeile nicht zurückholen. Kopiere deinen Text, wenn du ihn brauchst.",
    deletedNoPlace: "Auch die Stelle dieser Zeile ist weg, deshalb lässt sie sich nicht zurückholen. Kopiere deinen Text, wenn du ihn brauchst.",
    bringBack: "Zurückholen",
    letGo: "Gehen lassen",
    copy: "Text kopieren",
    copied: "Kopiert",
  },
  ja: {
    saving: "保存中",
    saved: "保存済み",
    notSaved: "まだ保存されていません",
    offline: "接続なし",
    offlineHint: "テキストはこのブラウザに残り、接続が戻ると保存されます。",
    offlineUnkept: "テキストはまだ保存されておらず、このブラウザには残せません。ページを開いたままにするか、テキストをコピーしてください。",
    refusedHint: "テキストはここに残ります。",
    retry: "もう一度試す",
    loading: "テキストを読み込み中",
    loadFailed: "テキストを読み込めませんでした。",
    unconfirmed: "サーバーがこのテキストを保存したことを確認できませんでした。",
    unread: "以前入力したテキストがこのブラウザに残っていますが、このページでは読み取れません。ページを再読み込みしてください。それまでテキストはこのブラウザに残ります。",
    damaged: "以前入力したテキストがこのブラウザに残っていますが、破損していて読み取れません。テキストはこのブラウザに残ります。",
    reload: "再読み込み",
    two: "2つの版",
    asked: "入力中に、ほかの人がこのテキストを変更しました。選ぶまで両方の版がここに残ります。",
    theirs: "もう一方のテキスト",
    theirsEmpty: "相手がテキストを空にしました。",
    keepMine: "自分の版を残す",
    takeTheirs: "もう一方を使う",
    missing: "未翻訳: {{languages}}",
    missingMany: "{{count}} 言語で未翻訳",
    outdated: "要更新: {{languages}}",
    outdatedMany: "{{count}} 言語で要更新",
    undo: "「{{label}}」の入力",
    bringBackStep: "行を元に戻す",
    deletedBy: "入力中に{{person}}さんがこの行を削除しました。",
    deletedBySomeone: "入力中にこの行が削除されました。",
    deletedYourself: "別のテキストが選択を待っている間に、この行を削除しました。",
    deletedHint: "テキストはここに残り、入力を続けられます。行をテキストと翻訳ごと元に戻すか、そのまま手放してください。",
    deletedLocked: "今はこのドキュメントを閲覧のみできるため、行を元に戻せません。必要ならテキストをコピーしてください。",
    deletedNoPlace: "この行があった場所もなくなったため、元に戻せません。必要ならテキストをコピーしてください。",
    bringBack: "元に戻す",
    letGo: "手放す",
    copy: "テキストをコピー",
    copied: "コピーしました",
  },
};
