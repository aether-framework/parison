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
 * The strings of playing a scene in the preview.
 *
 * @packageDocumentation
 */

/** The strings of playing a scene, by language. */
export const CLOCK = {
  en: {
    label: "Play the scene",
    fromTop: "From the top",
    back: "Step back",
    forward: "Step forward",
    play: "Play",
    pause: "Pause",
    goOn: "Go on",
    skip: "Skip like a player",
    byItself: "Go on by itself",
    answers: "The player answers",
    noWords: "An answer without words",
    workingWay: "Working out that way …",
    time: "{{now}} of {{all}}",
    timeOpen: "{{now}} of at least {{all}}",
    none: "Not worked out yet",
    working: "Working out the timing …",
    offline: "Offline. Ways and effects as of {{time}}.",
    offlineFirst: "Offline. The timing could not be worked out yet.",
    refused: "Cannot be timed: {{words}}",
    end: "The end",
    knownUpTo: "Known up to here",
    why: {
      "module-off": "A step needs a module that is off in this project.",
      "not-set": "A step misses something it needs.",
      "no-way": "No way is taken here.",
      "no-map": "A step plays on a map you cannot see.",
      "cannot-tell": "How long a step takes cannot be told.",
      "map-shape": "A walk crosses a map the timing cannot read.",
      "map-size": "A walk crosses a map too large to work out.",
      "too-long": "The scene runs longer than can be worked out.",
      other: "What follows cannot be worked out here.",
    },
    asIf: "As if",
    asIfChanged: "As if: the world is changed",
    asIfTitle: "Play as if the world were so",
    asIfHint: "Only this preview plays in it. The project and its scenes stay as they are.",
    asIfReset: "Back to the project's world",
  },
  de: {
    label: "Szene abspielen",
    fromTop: "Von vorn",
    back: "Schritt zurück",
    forward: "Schritt vor",
    play: "Abspielen",
    pause: "Pause",
    goOn: "Weiter",
    skip: "Wie ein Spieler überspringen",
    byItself: "Von selbst weiter",
    answers: "Der Spieler antwortet",
    noWords: "Eine Antwort ohne Worte",
    workingWay: "Dieser Weg wird berechnet …",
    time: "{{now}} von {{all}}",
    timeOpen: "{{now}} von mindestens {{all}}",
    none: "Noch nicht berechnet",
    working: "Der Ablauf wird berechnet …",
    offline: "Offline. Wege und Wirkungen mit dem Stand von {{time}}.",
    offlineFirst: "Offline. Der Ablauf ließ sich noch nicht berechnen.",
    refused: "Lässt sich nicht berechnen: {{words}}",
    end: "Ende",
    knownUpTo: "Bis hier bekannt",
    why: {
      "module-off": "Ein Schritt braucht ein Modul, das in diesem Projekt aus ist.",
      "not-set": "Einem Schritt fehlt etwas, das er braucht.",
      "no-way": "Hier wird kein Weg genommen.",
      "no-map": "Ein Schritt spielt auf einer Karte, die du nicht sehen kannst.",
      "cannot-tell": "Wie lange ein Schritt dauert, lässt sich nicht sagen.",
      "map-shape": "Ein Weg führt über eine Karte, die sich nicht lesen lässt.",
      "map-size": "Ein Weg führt über eine Karte, die zu groß zum Berechnen ist.",
      "too-long": "Die Szene läuft länger, als sich berechnen lässt.",
      other: "Was folgt, lässt sich hier nicht berechnen.",
    },
    asIf: "Als ob",
    asIfChanged: "Als ob: die Welt ist geändert",
    asIfTitle: "Abspielen, als ob die Welt so wäre",
    asIfHint: "Nur diese Vorschau spielt darin. Das Projekt und seine Szenen bleiben, wie sie sind.",
    asIfReset: "Zurück zur Welt des Projekts",
  },
  ja: {
    label: "シーンを再生",
    fromTop: "最初から",
    back: "1ステップ戻る",
    forward: "1ステップ進む",
    play: "再生",
    pause: "一時停止",
    goOn: "続ける",
    skip: "プレイヤーのようにスキップ",
    byItself: "自動で続ける",
    answers: "プレイヤーの答え",
    noWords: "言葉のない答え",
    workingWay: "その道筋を計算しています…",
    time: "{{now}} / {{all}}",
    timeOpen: "{{now}} / 少なくとも {{all}}",
    none: "まだ計算されていません",
    working: "タイミングを計算しています…",
    offline: "オフラインです。{{time}} 時点の道筋と効果です。",
    offlineFirst: "オフラインです。タイミングをまだ計算できていません。",
    refused: "タイミングを計算できません: {{words}}",
    end: "終わり",
    knownUpTo: "ここまで分かっています",
    why: {
      "module-off": "このプロジェクトで無効なモジュールを必要とするステップがあります。",
      "not-set": "必要なものが欠けているステップがあります。",
      "no-way": "ここではどの道筋も選ばれません。",
      "no-map": "あなたが見られないマップで行われるステップがあります。",
      "cannot-tell": "ステップの長さが分かりません。",
      "map-shape": "読み取れないマップを通る移動があります。",
      "map-size": "計算するには大きすぎるマップを通る移動があります。",
      "too-long": "シーンが計算できる長さを超えています。",
      other: "この先はここでは計算できません。",
    },
    asIf: "もしも",
    asIfChanged: "もしも: 世界が変更されています",
    asIfTitle: "世界がこうだったら、として再生",
    asIfHint: "このプレビューだけがその世界で再生されます。プロジェクトとシーンはそのままです。",
    asIfReset: "プロジェクトの世界に戻す",
  },
} as const;
