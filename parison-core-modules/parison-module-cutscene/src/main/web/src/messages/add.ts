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
 * The strings of the choice of a step to add.
 *
 * @packageDocumentation
 */

/** The strings of the choice of a step to add, by language. */
export const ADD = {
  en: {
    open: "Everything else …",
    title: "What happens next?",
    find: "Find a step",
    none: "Nothing is called that.",
    loading: "Steps of other modules are still loading.",
    failed: "Steps of other modules could not be loaded.",
    moments: "Moments",
    people: "People",
    picture: "Camera and light",
    sound: "Sound",
    world: "Game and course",
    others: "From other modules",
  },
  de: {
    open: "Alles andere …",
    title: "Was geschieht als Nächstes?",
    find: "Schritt suchen",
    none: "Nichts heißt so.",
    loading: "Schritte anderer Module laden noch.",
    failed: "Schritte anderer Module konnten nicht geladen werden.",
    moments: "Momente",
    people: "Personen",
    picture: "Kamera und Licht",
    sound: "Klang",
    world: "Spiel und Ablauf",
    others: "Aus anderen Modulen",
  },
  ja: {
    open: "その他すべて…",
    title: "次に何が起こりますか？",
    find: "ステップを検索",
    none: "該当するものはありません。",
    loading: "他のモジュールのステップを読み込み中です。",
    failed: "他のモジュールのステップを読み込めませんでした。",
    moments: "場面のひな形",
    people: "人物",
    picture: "カメラと光",
    sound: "音",
    world: "ゲームと流れ",
    others: "他のモジュール",
  },
} as const;
