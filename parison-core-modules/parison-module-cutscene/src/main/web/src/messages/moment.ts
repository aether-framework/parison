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
 * The strings of the moments a scene is begun with.
 *
 * @packageDocumentation
 */

/** The strings of the moments a scene is begun with, by language. */
export const MOMENT = {
  en: {
    label: "Or begin with a moment",
    arrives: "Somebody arrives",
    arrivesHint: "Somebody walks in and says something.",
    speaks: "Somebody speaks",
    speaksHint: "Somebody turns and says something.",
    look: "A look at something",
    lookHint: "The camera goes close, waits, and comes back.",
    dark: "It goes dark",
    darkHint: "The picture goes dark and comes back.",
    conversation: "Two people talk",
    conversationHint: "Two people turn to each other and take turns speaking.",
    reveal: "Somebody is suddenly there",
    revealHint: "The camera goes close, somebody appears, and speaks.",
    farewell: "A farewell",
    farewellHint: "Somebody says goodbye, walks off, and is gone.",
    memory: "A memory",
    memoryHint: "The picture goes dark, and what follows happened before.",
    elsewhere: "Meanwhile elsewhere",
    elsewhereHint: "The picture goes dark and comes back on another map.",
  },
  de: {
    label: "Oder beginne mit einem Moment",
    arrives: "Jemand kommt an",
    arrivesHint: "Jemand kommt herein und sagt etwas.",
    speaks: "Jemand spricht",
    speaksHint: "Jemand dreht sich um und sagt etwas.",
    look: "Ein Blick auf etwas",
    lookHint: "Die Kamera geht nah heran, wartet und kehrt zurück.",
    dark: "Es wird dunkel",
    darkHint: "Das Bild wird dunkel und kommt zurück.",
    conversation: "Zwei reden miteinander",
    conversationHint: "Zwei drehen sich zueinander und sprechen abwechselnd.",
    reveal: "Jemand ist plötzlich da",
    revealHint: "Die Kamera geht nah heran, jemand erscheint und spricht.",
    farewell: "Ein Abschied",
    farewellHint: "Jemand verabschiedet sich, geht weg und ist fort.",
    memory: "Eine Erinnerung",
    memoryHint: "Das Bild wird dunkel, und was folgt, geschah früher.",
    elsewhere: "Währenddessen anderswo",
    elsewhereHint: "Das Bild wird dunkel und kommt auf einer anderen Karte zurück.",
  },
  ja: {
    label: "または場面のひな形から始める",
    arrives: "誰かが来る",
    arrivesHint: "誰かが歩いてきて話します。",
    speaks: "誰かが話す",
    speaksHint: "誰かが向きを変えて話します。",
    look: "何かを映す",
    lookHint: "カメラが寄り、少し待って戻ります。",
    dark: "暗くなる",
    darkHint: "画面が暗くなり、また戻ります。",
    conversation: "二人が話す",
    conversationHint: "二人が向かい合い、交互に話します。",
    reveal: "突然誰かが現れる",
    revealHint: "カメラが寄り、誰かが現れて話します。",
    farewell: "別れ",
    farewellHint: "誰かが別れを告げ、歩き去ります。",
    memory: "回想",
    memoryHint: "画面が暗くなり、続きは過去の出来事です。",
    elsewhere: "その頃別の場所で",
    elsewhereHint: "画面が暗くなり、別のマップで戻ります。",
  },
} as const;
