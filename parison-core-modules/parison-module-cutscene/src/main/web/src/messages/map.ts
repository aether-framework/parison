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
 * The strings of the question where a scene plays.
 *
 * @packageDocumentation
 */

/** The strings of the question where a scene plays, by language. */
export const MAP = {
  en: {
    question: "Where does it play?",
    open: "not chosen yet",
    choose: "Choose a map",
    failed: "The maps could not be loaded. What is stored stays.",
    none: "The project has no map yet. You can write the scene without one.",
    absent: "The Maps module is turned off. You can write the scene without a map.",
    kept: "on a map that cannot be shown now",
    leaveOpen: "Leave it open",
    gone: "The map is deleted or hidden from you. Restore it or choose another.",
    again: "Try again",
    here: "{{name}}?",
    same: "{{map}}, like “{{scene}}”",
    move: "Move the scene to {{name}}?",
    allAlong: "Every place of the scene has one of the same name there.",
    notAlong: "Places with the same name go along. These have none there, so you choose them again:",
    unread: "The places of the two maps could not be compared. You can change only the map; every place stays on the old one until you choose it again.",
    startOf: "Where {{name}} is at the start",
    trigger: "The place that starts the scene",
    more_one: "and {{count}} more",
    more_other: "and {{count}} more",
    stay: "Stay here",
    onlyMap: "Change only the map",
    doMove: "Move",
  },
  de: {
    question: "Wo spielt sie?",
    open: "noch nicht gewählt",
    choose: "Karte wählen",
    failed: "Die Karten konnten nicht geladen werden. Was gespeichert ist, bleibt.",
    none: "Das Projekt hat noch keine Karte. Du kannst die Szene auch ohne schreiben.",
    absent: "Das Modul Karten ist ausgeschaltet. Du kannst die Szene auch ohne Karte schreiben.",
    kept: "auf einer Karte, die sich gerade nicht zeigen lässt",
    leaveOpen: "Offen lassen",
    gone: "Die Karte ist gelöscht oder für dich verborgen. Stelle sie wieder her oder wähle eine andere.",
    again: "Noch einmal versuchen",
    here: "{{name}}?",
    same: "{{map}}, wie „{{scene}}“",
    move: "Szene nach {{name}} verlegen?",
    allAlong: "Jeden Ort der Szene gibt es dort unter demselben Namen.",
    notAlong: "Orte mit demselben Namen gehen mit. Für diese gibt es dort keinen, du wählst sie neu:",
    unread: "Die Orte der beiden Karten ließen sich nicht vergleichen. Du kannst nur die Karte ändern; jeder Ort bleibt auf der alten, bis du ihn neu wählst.",
    startOf: "Wo {{name}} am Anfang ist",
    trigger: "Der Ort, der die Szene auslöst",
    more_one: "und {{count}} weiterer",
    more_other: "und {{count}} weitere",
    stay: "Hier bleiben",
    onlyMap: "Nur die Karte ändern",
    doMove: "Verlegen",
  },
  ja: {
    question: "どこが舞台ですか？",
    open: "まだ選ばれていません",
    choose: "マップを選択",
    failed: "マップを読み込めませんでした。保存済みの内容はそのままです。",
    none: "プロジェクトにはまだマップがありません。なくてもシーンは書けます。",
    absent: "マップモジュールが無効です。マップなしでもシーンは書けます。",
    kept: "今は表示できないマップ",
    leaveOpen: "未定にする",
    gone: "マップは削除されたか、表示できません。復元するか、別のマップを選んでください。",
    again: "再試行",
    here: "{{name}}？",
    same: "{{map}}（「{{scene}}」と同じ）",
    move: "シーンを{{name}}に移しますか？",
    allAlong: "シーンの場所はすべて、移動先に同じ名前のものがあります。",
    notAlong: "同じ名前の場所は引き継がれます。次のものは移動先にないため、選び直してください。",
    unread: "2つのマップの場所を比較できませんでした。マップだけ変更できます。場所は選び直すまで元のマップのままです。",
    startOf: "{{name}}の開始位置",
    trigger: "シーンが始まる場所",
    more_other: "ほか{{count}}件",
    stay: "移さない",
    onlyMap: "マップだけ変更",
    doMove: "移す",
  },
} as const;
