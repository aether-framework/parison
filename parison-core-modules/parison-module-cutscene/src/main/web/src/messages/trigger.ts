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
 * The strings of the question what starts a scene.
 *
 * @packageDocumentation
 */

/** The strings of the question what starts a scene, by language. */
export const TRIGGER = {
  en: {
    question: "What starts the scene",
    enter: "the player steps somewhere",
    arrive: "the player comes to the map",
    talk: "the player talks to somebody",
    after: "another scene is over",
    named: "the game starts it itself",
    missing: "still open",
    strange: "something another version knows",
    strangeHint: "This version does not know what starts the scene here. It stays until you choose something else.",
    namedHint: "Your game starts the scene by its key, which stands in the settings of the scene.",
    place: "Which place",
    who: "Who is talked to",
    nobody: "Nobody but the player is in the scene yet.",
    scene: "After which scene",
    when: "Only if",
    once: "Only once in a game",
  },
  de: {
    question: "Was die Szene auslöst",
    enter: "der Spieler einen Ort betritt",
    arrive: "der Spieler auf die Karte kommt",
    talk: "der Spieler jemanden anspricht",
    after: "eine andere Szene vorbei ist",
    named: "das Spiel sie selbst startet",
    missing: "noch offen",
    strange: "etwas, das eine andere Version kennt",
    strangeHint: "Diese Version kennt nicht, was die Szene hier auslöst. Es bleibt, bis du etwas anderes wählst.",
    namedHint: "Dein Spiel startet die Szene über ihren Schlüssel, der in den Einstellungen der Szene steht.",
    place: "Welcher Ort",
    who: "Wer angesprochen wird",
    nobody: "Außer dem Spieler ist noch niemand in der Szene.",
    scene: "Nach welcher Szene",
    when: "Nur wenn",
    once: "Nur einmal im Spiel",
  },
  ja: {
    question: "シーンのきっかけ",
    enter: "プレイヤーがある場所に入る",
    arrive: "プレイヤーがマップに来る",
    talk: "プレイヤーが誰かに話しかける",
    after: "別のシーンが終わる",
    named: "ゲームが自分で開始する",
    missing: "未定",
    strange: "別のバージョンの条件",
    strangeHint: "現在のバージョンではこのきっかけは不明です。別のものを選ぶまで保持されます。",
    namedHint: "ゲームはシーン設定にあるキーを使ってシーンを開始します。",
    place: "どの場所",
    who: "話しかける相手",
    nobody: "シーンにはまだプレイヤー以外いません。",
    scene: "どのシーンの後",
    when: "次の場合のみ",
    once: "ゲーム中に一度だけ",
  },
} as const;
