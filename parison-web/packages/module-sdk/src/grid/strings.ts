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
 * The texts of live grids and object sets: the quiet notice to a person painted over, and what an undo left alone.
 *
 * @packageDocumentation
 */

import type { CatalogsByLanguage, MessageValues } from "../contracts/messages.ts";
import type { HostBridge } from "../contracts/host.ts";

/** The namespace of the texts. */
export const LIVE_STRINGS_NAMESPACE = "parison.live";

/** The texts in the interface languages. */
export const LIVE_STRINGS: CatalogsByLanguage = Object.freeze({
  en: {
    someone: "Someone",
    paintedOver_one: "{{person}} painted over one of your cells.",
    paintedOver_other: "{{person}} painted over {{count}} of your cells.",
    show: "Show",
    undoSkipped_one: "Undone, except one cell someone else painted since.",
    undoSkipped_other: "Undone, except {{count}} cells someone else painted since.",
    redoSkipped_one: "Redone, except one cell someone else painted since.",
    redoSkipped_other: "Redone, except {{count}} cells someone else painted since.",
    undoLocked: "The layer is locked, so nothing was undone there and nothing changed. Undo again once it’s unlocked.",
    redoLocked: "The layer is locked, so nothing was redone there and nothing changed. Redo again once it’s unlocked.",
    undoNoRights: "You can’t change this layer right now, so nothing was undone there and nothing changed. The step stays to undo.",
    redoNoRights: "You can’t change this layer right now, so nothing was redone there and nothing changed. The step stays to redo.",
    unloadedSkipped_one: "One cell wasn’t loaded, so it was left as it is.",
    unloadedSkipped_other: "{{count}} cells weren’t loaded, so they were left as they are.",
    objectSkipped: "Couldn’t undo the change to this object: someone else changed it since.",
    objectsSkipped_one: "Done, except one object someone else changed since.",
    objectsSkipped_other: "Done, except {{count}} objects someone else changed since.",
    rolledBack_one: "Part of that edit wasn’t saved, so the rest of it was taken back too: one cell.",
    rolledBack_other: "Part of that edit wasn’t saved, so the rest of it was taken back too: {{count}} cells.",
    stoppedGone_one: "The layer was deleted while you painted: one cell of the stroke was saved with it, {{refused}} weren’t.",
    stoppedGone_other: "The layer was deleted while you painted: {{count}} cells of the stroke were saved with it, {{refused}} weren’t.",
    outboxFull: "Your browser’s storage is full: keep this page open until you’re back online, or what you painted offline is lost.",
    undoNotKept: "Your browser’s storage is full: keep this page open until you’re back online, or your undo is lost and what it took back returns.",
    coveredNotKept: "Your browser can’t keep the painting you still have to decide about: its storage is full or turned off. Decide before you close or reload this page, or that painting is lost.",
  },
  de: {
    someone: "Jemand",
    paintedOver_one: "{{person}} hat eine deiner Zellen übermalt.",
    paintedOver_other: "{{person}} hat {{count}} deiner Zellen übermalt.",
    show: "Zeigen",
    undoSkipped_one: "Rückgängig gemacht, bis auf eine Zelle, die inzwischen jemand anderes bemalt hat.",
    undoSkipped_other: "Rückgängig gemacht, bis auf {{count}} Zellen, die inzwischen jemand anderes bemalt hat.",
    redoSkipped_one: "Wiederhergestellt, bis auf eine Zelle, die inzwischen jemand anderes bemalt hat.",
    redoSkipped_other: "Wiederhergestellt, bis auf {{count}} Zellen, die inzwischen jemand anderes bemalt hat.",
    undoLocked: "Die Ebene ist gesperrt, daher wurde dort nichts rückgängig gemacht und nichts geändert. Mach es noch einmal rückgängig, sobald sie entsperrt ist.",
    redoLocked: "Die Ebene ist gesperrt, daher wurde dort nichts wiederhergestellt und nichts geändert. Stell es noch einmal wieder her, sobald sie entsperrt ist.",
    undoNoRights: "Du kannst diese Ebene gerade nicht ändern, daher wurde dort nichts rückgängig gemacht und nichts geändert. Der Schritt bleibt zum Rückgängigmachen.",
    redoNoRights: "Du kannst diese Ebene gerade nicht ändern, daher wurde dort nichts wiederhergestellt und nichts geändert. Der Schritt bleibt zum Wiederherstellen.",
    unloadedSkipped_one: "Eine Zelle war nicht geladen und blieb daher, wie sie ist.",
    unloadedSkipped_other: "{{count}} Zellen waren nicht geladen und blieben daher, wie sie sind.",
    objectSkipped: "Die Änderung an diesem Objekt ließ sich nicht rückgängig machen: jemand anderes hat es inzwischen geändert.",
    objectsSkipped_one: "Erledigt, bis auf ein Objekt, das inzwischen jemand anderes geändert hat.",
    objectsSkipped_other: "Erledigt, bis auf {{count}} Objekte, die inzwischen jemand anderes geändert hat.",
    rolledBack_one: "Ein Teil dieser Änderung wurde nicht gespeichert, daher wurde auch der Rest zurückgenommen: eine Zelle.",
    rolledBack_other: "Ein Teil dieser Änderung wurde nicht gespeichert, daher wurde auch der Rest zurückgenommen: {{count}} Zellen.",
    stoppedGone_one: "Die Ebene wurde gelöscht, während du gemalt hast: Eine Zelle des Strichs ist mit ihr gespeichert, {{refused}} nicht.",
    stoppedGone_other: "Die Ebene wurde gelöscht, während du gemalt hast: {{count}} Zellen des Strichs sind mit ihr gespeichert, {{refused}} nicht.",
    outboxFull: "Der Speicher deines Browsers ist voll: Lass diese Seite offen, bis du wieder online bist, sonst geht verloren, was du offline gemalt hast.",
    undoNotKept: "Der Speicher deines Browsers ist voll: Lass diese Seite offen, bis du wieder online bist, sonst geht dein Rückgängig verloren und das Zurückgenommene kommt wieder.",
    coveredNotKept: "Dein Browser kann das Gemalte, über das du noch entscheiden musst, nicht behalten: Sein Speicher ist voll oder ausgeschaltet. Entscheide, bevor du diese Seite schließt oder neu lädst, sonst geht es verloren.",
  },
  ja: {
    someone: "他のユーザー",
    paintedOver_other: "{{person}}があなたのセル {{count}} 個を上書きしました。",
    show: "表示",
    undoSkipped_other: "元に戻しました。ただし、その後に他のユーザーが塗った {{count}} 個のセルはそのままです。",
    redoSkipped_other: "やり直しました。ただし、その後に他のユーザーが塗った {{count}} 個のセルはそのままです。",
    undoLocked: "レイヤーがロックされているため、元に戻せませんでした。何も変更されていません。ロックが解除されたら、もう一度元に戻してください。",
    redoLocked: "レイヤーがロックされているため、やり直せませんでした。何も変更されていません。ロックが解除されたら、もう一度やり直してください。",
    undoNoRights: "このレイヤーは現在変更できないため、元に戻せませんでした。何も変更されていません。この操作は元に戻せる状態のまま残ります。",
    redoNoRights: "このレイヤーは現在変更できないため、やり直せませんでした。何も変更されていません。この操作はやり直せる状態のまま残ります。",
    unloadedSkipped_other: "{{count}} 個のセルは読み込まれていなかったため、そのままにしました。",
    objectSkipped: "このオブジェクトへの変更を元に戻せませんでした。その後に他のユーザーが変更しています。",
    objectsSkipped_other: "完了しました。ただし、その後に他のユーザーが変更した {{count}} 個のオブジェクトはそのままです。",
    rolledBack_other: "この編集の一部が保存されなかったため、残りの {{count}} セルも元に戻しました。",
    stoppedGone_other: "描画中にレイヤーが削除されました。ストロークの {{count}} セルはレイヤーと一緒に保存され、{{refused}} セルは保存されませんでした。",
    outboxFull: "ブラウザーの保存領域がいっぱいです。オンラインに戻るまでこのページを開いたままにしてください。閉じると、オフラインで描いた内容は失われます。",
    undoNotKept: "ブラウザーの保存領域がいっぱいです。オンラインに戻るまでこのページを開いたままにしてください。閉じると、元に戻した操作が失われ、取り消した内容が再び現れます。",
    coveredNotKept: "まだ決めていない描画をブラウザーに残せません。保存領域がいっぱいか、オフになっています。このページを閉じたり再読み込みしたりする前に決めてください。そうしないと、その描画は失われます。",
  },
});

/**
 * Translates a text of live grids and object sets, registering the texts on first use.
 *
 * @param bridge - the host bridge
 * @param key - the text's key
 * @param values - the values to fill in
 * @returns the text in the interface language
 */
export function liveText(bridge: HostBridge, key: string, values?: MessageValues): string {
  if (!bridge.hasMessages(LIVE_STRINGS_NAMESPACE)) {
    bridge.registerMessages(LIVE_STRINGS_NAMESPACE, LIVE_STRINGS);
  }
  return bridge.translate(LIVE_STRINGS_NAMESPACE, key, values);
}
