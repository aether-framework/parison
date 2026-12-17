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
 * The strings of the rows around the steps.
 *
 * @packageDocumentation
 */

/** The strings of the rows around the steps, by language. */
export const START = {
  en: {
    startsWhen: "Starts when …",
    undecided: "not decided yet",
    afterward: "Afterward",
    nothing: "nothing is different yet",
    changes_one: "{{count}} thing is different",
    changes_other: "{{count}} things are different",
    nothingHint: "What the player learns or sets off here can be remembered by the game, such as that the letter was read.",
    unknown: "{{step}}. What it changes is not known here.",
    stays: "{{name}} stays where the scene leaves them.",
    addChange: "Something changes",
  },
  de: {
    startsWhen: "Beginnt, wenn …",
    undecided: "noch nicht entschieden",
    afterward: "Danach",
    nothing: "ist noch nichts anders",
    changes_one: "ist {{count}} Sache anders",
    changes_other: "sind {{count}} Dinge anders",
    nothingHint: "Das Spiel kann sich merken, was der Spieler hier erfährt oder auslöst, etwa dass der Brief gelesen ist.",
    unknown: "{{step}}. Was er ändert, ist hier nicht bekannt.",
    stays: "{{name}} bleibt, wo die Szene endet.",
    addChange: "Etwas ändert sich",
  },
  ja: {
    startsWhen: "開始の条件",
    undecided: "まだ決まっていません",
    afterward: "終わった後",
    nothing: "まだ何も変わりません",
    changes_other: "{{count}}件が変わります",
    nothingHint: "手紙を読んだことなど、プレイヤーがここで知ったことや起こしたことをゲームに記憶させられます。",
    unknown: "{{step}}。何を変えるかはここでは不明です。",
    stays: "{{name}}はシーンが終わった場所に残ります。",
    addChange: "何かを変える",
  },
} as const;
