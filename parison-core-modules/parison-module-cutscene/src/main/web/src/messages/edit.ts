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
 * What edits are called in the undo history, and why one is not done.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const EDIT = {
  en: {
    add: "Add a step",
    addLine: "Write a line",
    change: "Change a step",
    note: "Write a note",
    move_one: "Move a step",
    move_other: "Move {{count}} steps",
    together: "Let a step start together with another",
    apart: "Let a step start on its own",
    remove_one: "Delete a step",
    remove_other: "Delete {{count}} steps",
    dissolve: "Dissolve a block",
    paste_one: "Paste a step",
    paste_other: "Paste {{count}} steps",
    cut_one: "Cut a step",
    cut_other: "Cut {{count}} steps",
    addAnswer: "Add an answer",
    removeAnswer: "Delete an answer",
    moveAnswer: "Move an answer",
    cast: "Add somebody to the scene",
    changeCast: "Change somebody in the scene",
    removeCast: "Take somebody out of the scene",
    moment: "Insert a moment",
    trigger: "Change when the scene starts",
    map: "Choose where the scene plays",
    settings: "Change the scene",
    refused: {
      gone: "That step is no longer there. Somebody deleted it.",
      intoItself: "A step cannot lie in itself.",
      tooDeep: "That lies too deep already. Eight steps inside one another are the most.",
      tooManySteps: "This scene has 2,000 steps, the most there can be. Start another scene for what comes next.",
      tooManyAnswers: "A choice has eight answers at most.",
      notTogether: "Only steps right below one another in the same place can start together.",
      nobody: "They are no longer in the scene. Somebody took them out.",
      changed: "Somebody changed this in the meantime. Look at it once more.",
    },
  },
  de: {
    add: "Schritt hinzufügen",
    addLine: "Satz schreiben",
    change: "Schritt ändern",
    note: "Notiz schreiben",
    move_one: "Schritt verschieben",
    move_other: "{{count}} Schritte verschieben",
    together: "Schritt zusammen mit einem anderen beginnen lassen",
    apart: "Schritt allein beginnen lassen",
    remove_one: "Schritt löschen",
    remove_other: "{{count}} Schritte löschen",
    dissolve: "Block auflösen",
    paste_one: "Schritt einfügen",
    paste_other: "{{count}} Schritte einfügen",
    cut_one: "Schritt ausschneiden",
    cut_other: "{{count}} Schritte ausschneiden",
    addAnswer: "Antwort hinzufügen",
    removeAnswer: "Antwort löschen",
    moveAnswer: "Antwort verschieben",
    cast: "Jemanden in die Szene aufnehmen",
    changeCast: "Jemanden in der Szene ändern",
    removeCast: "Jemanden aus der Szene nehmen",
    moment: "Moment einfügen",
    trigger: "Ändern, wann die Szene beginnt",
    map: "Wählen, wo die Szene spielt",
    settings: "Szene ändern",
    refused: {
      gone: "Diesen Schritt gibt es nicht mehr. Jemand hat ihn gelöscht.",
      intoItself: "Ein Schritt kann nicht in sich selbst liegen.",
      tooDeep: "Das liegt schon zu tief. Höchstens acht Schritte können ineinander liegen.",
      tooManySteps: "Diese Szene hat 2.000 Schritte, mehr gehen nicht. Beginne für das Weitere eine neue Szene.",
      tooManyAnswers: "Eine Entscheidung hat höchstens acht Antworten.",
      notTogether: "Nur Schritte, die am selben Ort direkt untereinander stehen, können zusammen beginnen.",
      nobody: "Diese Person ist nicht mehr in der Szene. Jemand hat sie herausgenommen.",
      changed: "Jemand hat das inzwischen geändert. Sieh es dir noch einmal an.",
    },
  },
  ja: {
    add: "ステップを追加",
    addLine: "セリフを書く",
    change: "ステップを変更",
    note: "メモを書く",
    move_other: "{{count}}個のステップを移動",
    together: "ステップを別のステップと同時に開始",
    apart: "ステップを単独で開始",
    remove_other: "{{count}}個のステップを削除",
    dissolve: "ブロックを解除",
    paste_other: "{{count}}個のステップを貼り付け",
    cut_other: "{{count}}個のステップを切り取り",
    addAnswer: "選択肢を追加",
    removeAnswer: "選択肢を削除",
    moveAnswer: "選択肢を移動",
    cast: "シーンに人物を追加",
    changeCast: "シーンの人物を変更",
    removeCast: "シーンから人物を外す",
    moment: "場面のひな形を挿入",
    trigger: "シーンの開始条件を変更",
    map: "シーンの舞台を選ぶ",
    settings: "シーンを変更",
    refused: {
      gone: "このステップはもうありません。誰かが削除しました。",
      intoItself: "ステップを自分自身の中に入れることはできません。",
      tooDeep: "これ以上深くは入れられません。入れ子は8段までです。",
      tooManySteps: "このシーンには上限の2,000ステップがあります。続きは新しいシーンに書いてください。",
      tooManyAnswers: "選択肢は8つまでです。",
      notTogether: "同時に開始できるのは、同じ場所で隣り合うステップだけです。",
      nobody: "この人物はもうシーンにいません。誰かが外しました。",
      changed: "その間に誰かが変更しました。もう一度確認してください。",
    },
  },
} as const;
