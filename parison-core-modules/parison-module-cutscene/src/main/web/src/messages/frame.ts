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
 * The strings of the editor around its places.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const FRAME = {
  en: { about: "About this scene", listWidth: "Width of the list", stripHeight: "Height of the timing", timing: "Timing", colleagueThere_one: "{{names}} is working on this. Delete it anyway?", colleagueThere_other: "{{names}} are working on this. Delete it anyway?", colleagueHint: "What they write meanwhile is kept as a step without a place. You can undo it.", remove: "Delete", keep: "Keep", movedToEnd: "The place it was meant for is gone. It now stands at the end of the scene." },
  de: { about: "Über diese Szene", listWidth: "Breite der Liste", stripHeight: "Höhe des Ablaufs", timing: "Ablauf", colleagueThere_one: "{{names}} arbeitet gerade daran. Trotzdem löschen?", colleagueThere_other: "{{names}} arbeiten gerade daran. Trotzdem löschen?", colleagueHint: "Was dort gerade geschrieben wird, bleibt als Schritt ohne Platz erhalten. Du kannst es rückgängig machen.", remove: "Löschen", keep: "Behalten", movedToEnd: "Den vorgesehenen Platz gibt es nicht mehr. Es steht jetzt am Ende der Szene." },
  ja: { about: "このシーンについて", listWidth: "リストの幅", stripHeight: "タイミングの高さ", timing: "タイミング", colleagueThere_other: "{{names}}さんが作業中です。それでも削除しますか？", colleagueHint: "その間に書かれた内容は、行き場のないステップとして残ります。元に戻すこともできます。", remove: "削除", keep: "残す", movedToEnd: "入れる場所がなくなったため、シーンの最後に入れました。" },
} as const;
