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
 * The strings of the question who is in a scene.
 *
 * @packageDocumentation
 */

/** The strings of the question who is in a scene, by language. */
export const CAST = {
  en: {
    question: "Who is in it?",
    nobody: "Nobody yet",
    add: "Add somebody",
    somebody: "Somebody",
    joins: "Joins the scene",
    swaps: "Instead, in the whole scene",
    told: "Is {{name}} in it?",
    hint: "Pick a character, or type any name. A name can become a character later, everywhere at once.",
    absent: "Type any name. The Characters module is turned off, so there are no characters to pick.",
    went: "This person was taken out of the scene meanwhile.",
    is: "Who this is",
    everywhere: "Another choice takes their place in the whole scene.",
    broken: "This character is deleted or cannot be read. Restore it, choose somebody else, or type a name to go on without a character.",
    look: "How they look",
    from: "Where they are when the scene starts",
    from_unset: "Comes in with a step",
    from_schedule: "Where their day has them",
    from_wherever: "Wherever they happen to be",
    from_spot: "At a place",
    after: "When the scene is over",
    after_unset: "Up to the game",
    after_back: "Goes back to where they were",
    after_stays: "Stays where the scene leaves them",
    remove: "Take {{name}} out of the scene",
    removeTitle: "Take {{name}} out?",
    used_one: "{{name}} is in {{count}} step. Say what happens to it.",
    used_other: "{{name}} is in {{count}} steps. Say what happens to them.",
    unused: "No step uses {{name}}. The character itself stays in the project.",
    theirSteps: "Their steps",
    leaveOpen: "Keep them and leave open who it is",
    takesOver: "{{name}} takes over",
    deleteSteps_one: "Delete the {{count}} step they do",
    deleteSteps_other: "Delete the {{count}} steps they do",
    keep: "Keep",
    doRemove: "Take out",
  },
  de: {
    question: "Wer kommt vor?",
    nobody: "Noch niemand",
    add: "Jemanden hinzufügen",
    somebody: "Jemand",
    joins: "Kommt neu in die Szene",
    swaps: "Stattdessen, in der ganzen Szene",
    told: "Kommt {{name}} vor?",
    hint: "Wähle eine Figur oder tippe irgendeinen Namen. Aus einem Namen kann später eine Figur werden, überall auf einmal.",
    absent: "Tippe irgendeinen Namen. Das Modul Figuren ist ausgeschaltet, deshalb gibt es keine Figuren zur Auswahl.",
    went: "Diese Person wurde inzwischen aus der Szene genommen.",
    is: "Wer das ist",
    everywhere: "Eine andere Wahl nimmt in der ganzen Szene diesen Platz ein.",
    broken: "Diese Figur ist gelöscht oder nicht lesbar. Stelle sie wieder her, wähle jemand anderen, oder tippe einen Namen, um ohne Figur weiterzumachen.",
    look: "Aussehen",
    from: "Wo sie ist, wenn die Szene beginnt",
    from_unset: "Kommt durch einen Schritt dazu",
    from_schedule: "Wo der Tagesablauf sie hinführt",
    from_wherever: "Wo sie gerade ist",
    from_spot: "An einem Ort",
    after: "Wenn die Szene vorbei ist",
    after_unset: "Das entscheidet das Spiel",
    after_back: "Geht dorthin zurück, wo sie war",
    after_stays: "Bleibt, wo die Szene endet",
    remove: "{{name}} aus der Szene nehmen",
    removeTitle: "{{name}} herausnehmen?",
    used_one: "{{name}} kommt in {{count}} Schritt vor. Sag, was damit geschieht.",
    used_other: "{{name}} kommt in {{count}} Schritten vor. Sag, was damit geschieht.",
    unused: "Kein Schritt braucht {{name}}. Die Figur selbst bleibt im Projekt.",
    theirSteps: "Die Schritte",
    leaveOpen: "Behalten und offen lassen, wer es ist",
    takesOver: "{{name}} übernimmt",
    deleteSteps_one: "{{count}} eigenen Schritt löschen",
    deleteSteps_other: "{{count}} eigene Schritte löschen",
    keep: "Behalten",
    doRemove: "Herausnehmen",
  },
  ja: {
    question: "誰が出ますか？",
    nobody: "まだ誰もいません",
    add: "人を追加",
    somebody: "誰か",
    joins: "シーンに加わります",
    swaps: "シーン全体で代わりに",
    told: "{{name}}は出ますか？",
    hint: "キャラクターを選ぶか、名前を入力してください。名前は後からまとめてキャラクターに変えられます。",
    absent: "名前を入力してください。キャラクターモジュールが無効のため、選べるキャラクターはありません。",
    went: "この人はその間にシーンから外されました。",
    is: "この人は",
    everywhere: "別の人を選ぶと、シーン全体で入れ替わります。",
    broken: "このキャラクターは削除されたか、読み込めません。復元するか、別の人を選ぶか、名前を入力してキャラクターなしで続けてください。",
    look: "見た目",
    from: "開始時の居場所",
    from_unset: "ステップで登場する",
    from_schedule: "日課でいる場所",
    from_wherever: "その時いる場所",
    from_spot: "決まった場所",
    after: "シーンが終わったら",
    after_unset: "ゲームに任せる",
    after_back: "元の場所に戻る",
    after_stays: "シーンが終わった場所に残る",
    remove: "{{name}}をシーンから外す",
    removeTitle: "{{name}}を外しますか？",
    used_other: "{{name}}は{{count}}個のステップに出ています。それらをどうするか選んでください。",
    unused: "{{name}}を使うステップはありません。キャラクター自体はプロジェクトに残ります。",
    theirSteps: "その人のステップ",
    leaveOpen: "残して、誰かは未定にする",
    takesOver: "{{name}}が引き継ぐ",
    deleteSteps_other: "その人の{{count}}個のステップを削除",
    keep: "残す",
    doRemove: "外す",
  },
} as const;
