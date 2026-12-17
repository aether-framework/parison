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
 * The strings of the time of a step.
 *
 * @packageDocumentation
 */

/** The strings of the time of a step, by language. */
export const TIMING = {
  en: {
    starts: "When it starts",
    turn: "After everything above",
    with: "Together with another step",
    after: "After another step",
    withWhich: "Together with which step",
    afterWhich: "After which step",
    goneStep: "A step that is not above this one anymore",
    goneStepHint: "The step it waited for is gone or moved. It now starts in its turn. Choose another step or let it.",
    later: "Seconds later",
    lasts: "How long, in seconds",
    goesOn: "Goes on by itself after, in seconds",
    asLong: "as long as it takes",
    holds: "What follows waits until this is done",
    onlyIf: "Only if",
    askOnlyIf: "Only if …",
  },
  de: {
    starts: "Wann er beginnt",
    turn: "Nach allem darüber",
    with: "Zusammen mit einem anderen Schritt",
    after: "Nach einem anderen Schritt",
    withWhich: "Zusammen mit welchem Schritt",
    afterWhich: "Nach welchem Schritt",
    goneStep: "Ein Schritt, der nicht mehr darüber steht",
    goneStepHint: "Der Schritt, auf den er gewartet hat, ist weg oder verschoben. Er beginnt jetzt, wenn er dran ist. Wähle einen anderen Schritt oder lass es so.",
    later: "Sekunden später",
    lasts: "Wie lange, in Sekunden",
    goesOn: "Geht von selbst weiter nach, in Sekunden",
    asLong: "so lange es dauert",
    holds: "Was folgt, wartet, bis das fertig ist",
    onlyIf: "Nur wenn",
    askOnlyIf: "Nur wenn …",
  },
  ja: {
    starts: "開始のタイミング",
    turn: "上のすべてが終わってから",
    with: "別のステップと同時に",
    after: "別のステップの後",
    withWhich: "どのステップと同時か",
    afterWhich: "どのステップの後か",
    goneStep: "もう上にないステップ",
    goneStepHint: "待っていたステップは削除または移動されました。今は順番に開始します。別のステップを選ぶか、そのままにしてください。",
    later: "何秒後か",
    lasts: "長さ（秒）",
    goesOn: "自動で進むまで（秒）",
    asLong: "かかるだけ",
    holds: "次はこれが終わるまで待つ",
    onlyIf: "次の場合のみ",
    askOnlyIf: "次の場合のみ…",
  },
} as const;
