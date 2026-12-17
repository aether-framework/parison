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
 * How the shell names a place of a scene for people, in its list of problems and in its notices: a cast member by name,
 * a step by its number.
 *
 * @packageDocumentation
 */

/** The words in each language. */
export const PLACE = {
  en: {
    member: "{{name}} in the cast",
    character: "A character",
    step: "Step {{number}}",
    map: "The scene's map",
    trigger: "What starts the scene",
    key: "The scene's name in the game",
    world: "What the scene assumes of the world",
    scene: "The scene",
  },
  de: {
    member: "{{name}} in der Besetzung",
    character: "Eine Figur",
    step: "Schritt {{number}}",
    map: "Die Karte der Szene",
    trigger: "Was die Szene startet",
    key: "Der Name der Szene im Spiel",
    world: "Was die Szene von der Welt annimmt",
    scene: "Die Szene",
  },
  ja: {
    member: "出演者の{{name}}",
    character: "あるキャラクター",
    step: "ステップ{{number}}",
    map: "シーンのマップ",
    trigger: "シーンを始めるもの",
    key: "ゲーム内でのシーン名",
    world: "シーンが想定する世界の状態",
    scene: "シーン",
  },
} as const;
