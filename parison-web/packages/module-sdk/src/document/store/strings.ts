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
 * The texts of the document stores' own notices, in English, German and Japanese.
 *
 * @remarks
 * Internal to the SDK. The registry registers them with the host under {@link DOCUMENT_STRINGS_NAMESPACE}, and the
 * stores translate them through the bridge into the interface language, so the notices follow a language switch like
 * the shell's own texts. Plural keys follow i18next's suffixes.
 *
 * @packageDocumentation
 */

import type { CatalogsByLanguage, MessageValues } from "../../contracts/messages.ts";
import type { HostBridge } from "../../contracts/host.ts";

/**
 * The namespace of the stores' texts.
 */
export const DOCUMENT_STRINGS_NAMESPACE = "parison.documents";

/**
 * The stores' texts per language.
 */
export const DOCUMENT_STRINGS: CatalogsByLanguage = Object.freeze({
  en: {
    someone: "someone else",
    root: "the document",
    undoSkipped: "Couldn’t undo the change to {{place}}: {{person}} changed it since.",
    undoSkippedMany_one: "Couldn’t undo the changes to {{place}} and {{count}} other place: {{person}} changed them since.",
    undoSkippedMany_other: "Couldn’t undo the changes to {{place}} and {{count}} other places: {{person}} changed them since.",
    redoSkipped: "Couldn’t redo the change to {{place}}: {{person}} changed it since.",
    redoSkippedMany_one: "Couldn’t redo the changes to {{place}} and {{count}} other place: {{person}} changed them since.",
    redoSkippedMany_other: "Couldn’t redo the changes to {{place}} and {{count}} other places: {{person}} changed them since.",
    undoLeftAlone: "Couldn’t undo “{{step}}”: someone changed it since.",
    undoLeftAloneUnnamed: "Couldn’t undo the last step: someone changed it since.",
    redoLeftAlone: "Couldn’t redo “{{step}}”: someone changed it since.",
    redoLeftAloneUnnamed: "Couldn’t redo the last step: someone changed it since.",
    backupFull: "Unsaved changes to “{{document}}” aren’t backed up in this browser: its storage is full.",
    partsBackupFull: "Unsaved changes to “{{document}}” aren’t all backed up in this browser: there is no room left for them. Keep this tab open until they’re saved.",
    restoreLabel: "Restore unsaved changes",
    keptMineLabel: "Keep your version of {{place}}",
    replaced: "{{person}} replaced your value of {{place}}: “{{mine}}” is now “{{theirs}}”.",
    replacedRemoved: "{{person}} removed your value of {{place}}, which was “{{mine}}”.",
    undo: "Undo",
    putBackLabel: "Put your value of {{place}} back",
    decideFirst: "Nothing changed: {{place}} has an open conflict. Keep your version or take the other one first.",
    discardingFirst: "Nothing changed: your unsaved changes are being discarded. Try again in a moment.",
    showConflicts: "Show conflict",
    restoreFailed: "Couldn’t restore the unsaved changes to “{{document}}”: {{detail}}",
    failedNetwork: "Couldn’t reach the server. Trying again shortly.",
    failedServer: "The server couldn’t save the changes. Trying again shortly.",
    failedRejected: "The server refused the changes: {{detail}}",
    failedForbidden: "The server didn’t accept the changes. Checking your permissions and trying again shortly.",
    failedRefused: "The server refused the changes, and your values are kept here: {{detail}}",
    refusedHeld: "You may not change {{place}}. Your value is kept: copy it or take the saved one. Everything else is being saved.",
    refusedHeldMany_one: "You may not change {{place}} and {{count}} other place. Your values are kept: copy them or take the saved ones. Everything else is being saved.",
    refusedHeldMany_other: "You may not change {{place}} and {{count}} other places. Your values are kept: copy them or take the saved ones. Everything else is being saved.",
    validateFailed: "The editor couldn’t check the merged changes: {{detail}}",
  },
  de: {
    someone: "jemand anderes",
    root: "das Dokument",
    undoSkipped: "Die Änderung an {{place}} ließ sich nicht rückgängig machen: {{person}} hat sie inzwischen geändert.",
    undoSkippedMany_one: "Die Änderungen an {{place}} und {{count}} weiteren Stelle ließen sich nicht rückgängig machen: {{person}} hat sie inzwischen geändert.",
    undoSkippedMany_other: "Die Änderungen an {{place}} und {{count}} weiteren Stellen ließen sich nicht rückgängig machen: {{person}} hat sie inzwischen geändert.",
    redoSkipped: "Die Änderung an {{place}} ließ sich nicht wiederherstellen: {{person}} hat sie inzwischen geändert.",
    redoSkippedMany_one: "Die Änderungen an {{place}} und {{count}} weiteren Stelle ließen sich nicht wiederherstellen: {{person}} hat sie inzwischen geändert.",
    redoSkippedMany_other: "Die Änderungen an {{place}} und {{count}} weiteren Stellen ließen sich nicht wiederherstellen: {{person}} hat sie inzwischen geändert.",
    undoLeftAlone: "„{{step}}“ ließ sich nicht rückgängig machen: Jemand hat inzwischen etwas daran geändert.",
    undoLeftAloneUnnamed: "Der letzte Schritt ließ sich nicht rückgängig machen: Jemand hat inzwischen etwas daran geändert.",
    redoLeftAlone: "„{{step}}“ ließ sich nicht wiederherstellen: Jemand hat inzwischen etwas daran geändert.",
    redoLeftAloneUnnamed: "Der letzte Schritt ließ sich nicht wiederherstellen: Jemand hat inzwischen etwas daran geändert.",
    backupFull: "Ungespeicherte Änderungen an „{{document}}“ werden in diesem Browser nicht gesichert: sein Speicher ist voll.",
    partsBackupFull: "Ungespeicherte Änderungen an „{{document}}“ werden in diesem Browser nicht alle gesichert: Es ist kein Platz mehr für sie. Lass diesen Tab offen, bis sie gespeichert sind.",
    restoreLabel: "Ungespeicherte Änderungen wiederherstellen",
    keptMineLabel: "Deine Fassung von {{place}} behalten",
    replaced: "{{person}} hat deinen Wert für {{place}} ersetzt: „{{mine}}“ ist jetzt „{{theirs}}“.",
    replacedRemoved: "{{person}} hat deinen Wert für {{place}} entfernt; er war „{{mine}}“.",
    undo: "Rückgängig",
    putBackLabel: "Deinen Wert für {{place}} zurückholen",
    decideFirst: "Nichts geändert: Bei {{place}} ist ein Konflikt offen. Behalte zuerst deine Fassung oder nimm die andere.",
    discardingFirst: "Nichts geändert: Deine ungespeicherten Änderungen werden gerade verworfen. Versuch es gleich noch einmal.",
    showConflicts: "Konflikt zeigen",
    restoreFailed: "Die ungespeicherten Änderungen an „{{document}}“ ließen sich nicht wiederherstellen: {{detail}}",
    failedNetwork: "Der Server ist nicht erreichbar. Gleich folgt ein neuer Versuch.",
    failedServer: "Der Server konnte die Änderungen nicht speichern. Gleich folgt ein neuer Versuch.",
    failedRejected: "Der Server hat die Änderungen abgelehnt. Seine Meldung, auf Englisch: {{detail}}",
    failedForbidden: "Der Server hat die Änderungen nicht angenommen. Deine Berechtigungen werden geprüft, gleich folgt ein neuer Versuch.",
    failedRefused: "Der Server hat die Änderungen abgelehnt; deine Werte bleiben hier erhalten. Seine Meldung, auf Englisch: {{detail}}",
    refusedHeld: "Du darfst {{place}} nicht ändern. Dein Wert bleibt erhalten: kopiere ihn oder nimm den gespeicherten. Alles andere wird gespeichert.",
    refusedHeldMany_one: "Du darfst {{place}} und {{count}} weitere Stelle nicht ändern. Deine Werte bleiben erhalten: kopiere sie oder nimm die gespeicherten. Alles andere wird gespeichert.",
    refusedHeldMany_other: "Du darfst {{place}} und {{count}} weitere Stellen nicht ändern. Deine Werte bleiben erhalten: kopiere sie oder nimm die gespeicherten. Alles andere wird gespeichert.",
    validateFailed: "Der Editor konnte die zusammengeführten Änderungen nicht prüfen: {{detail}}",
  },
  ja: {
    someone: "他のユーザー",
    root: "ドキュメント",
    undoSkipped: "{{place}} への変更を元に戻せませんでした。{{person}}がその後に変更しています。",
    undoSkippedMany_other: "{{place}} ほか {{count}} 箇所への変更を元に戻せませんでした。{{person}}がその後に変更しています。",
    redoSkipped: "{{place}} への変更をやり直せませんでした。{{person}}がその後に変更しています。",
    redoSkippedMany_other: "{{place}} ほか {{count}} 箇所への変更をやり直せませんでした。{{person}}がその後に変更しています。",
    undoLeftAlone: "「{{step}}」を元に戻せませんでした。その後に他のユーザーが変更しています。",
    undoLeftAloneUnnamed: "直前の操作を元に戻せませんでした。その後に他のユーザーが変更しています。",
    redoLeftAlone: "「{{step}}」をやり直せませんでした。その後に他のユーザーが変更しています。",
    redoLeftAloneUnnamed: "直前の操作をやり直せませんでした。その後に他のユーザーが変更しています。",
    backupFull: "「{{document}}」の未保存の変更は、このブラウザーの保存領域がいっぱいのためバックアップされていません。",
    partsBackupFull: "「{{document}}」の未保存の変更は、このブラウザーに空きがないため、すべてはバックアップされていません。保存されるまでこのタブを開いたままにしてください。",
    restoreLabel: "未保存の変更を復元",
    keptMineLabel: "{{place}} を自分の版にする",
    replaced: "{{person}}が {{place}} のあなたの値を置き換えました:「{{mine}}」は今「{{theirs}}」です。",
    replacedRemoved: "{{person}}が {{place}} のあなたの値（「{{mine}}」）を削除しました。",
    undo: "元に戻す",
    putBackLabel: "{{place}} の自分の値を戻す",
    decideFirst: "変更されていません。{{place}} に未解決の競合があります。先に自分の版を残すか、相手の版を採用してください。",
    discardingFirst: "変更されていません。未保存の変更を破棄しています。しばらくしてからもう一度お試しください。",
    showConflicts: "競合を表示",
    restoreFailed: "「{{document}}」の未保存の変更を復元できませんでした: {{detail}}",
    failedNetwork: "サーバーに接続できません。まもなく再試行します。",
    failedServer: "サーバーが変更を保存できませんでした。まもなく再試行します。",
    failedRejected: "サーバーが変更を拒否しました（サーバーからのメッセージ、英語）: {{detail}}",
    failedForbidden: "サーバーが変更を受け付けませんでした。権限を確認し、まもなく再試行します。",
    failedRefused: "サーバーが変更を拒否しました。入力した値はここに残っています（サーバーからのメッセージ、英語）: {{detail}}",
    refusedHeld: "{{place}} を変更する権限がありません。入力した値は残っています。コピーするか、保存済みの値を使ってください。ほかの変更は保存されます。",
    refusedHeldMany_other: "{{place}}（ほか {{count}} 箇所）を変更する権限がありません。入力した値は残っています。コピーするか、保存済みの値を使ってください。ほかの変更は保存されます。",
    validateFailed: "エディターが統合された変更を確認できませんでした: {{detail}}",
  },
});

/**
 * Translates one of the stores' texts into the interface language through the bridge.
 *
 * @param bridge - the bridge
 * @param key - the key
 * @param values - the placeholders; `count` selects the plural form
 * @returns the text
 */
export function storeText(bridge: HostBridge, key: string, values?: MessageValues): string {
  return bridge.translate(DOCUMENT_STRINGS_NAMESPACE, key, values);
}
