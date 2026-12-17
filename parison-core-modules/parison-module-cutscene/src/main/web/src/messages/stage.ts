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
 * The strings of the picture.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const STAGE = {
  en: { label: "The scene so far", next: "Next", back: "Back", begin: "From the beginning", end: "That is the end of the scene.", position: "Step {{number}} of {{count}}", playFromHere: "Play from here", skip: "Skip like a player", backToScene: "Back to the scene", memory: "Memory. Your game's world stands still.", actOut: "Act it out", answers: "What does the player answer?", decided: "For this look", picture: "The picture of the scene", memoryNamed: "Memory: {{name}}. Your game's world stands still.", noMap: "No map yet, so the scene plays in front of an empty stage.", mapOff: "The Maps module is turned off, so the scene plays in front of an empty stage.", walksHere: "{{name}} walks here", cameraHere: "The camera looks here", toldFaded: "The picture is faded out.", toldBars: "The black bars are in.", toldFlash: "The picture flashes.", toldFlashSoft: "The picture flashes softly, as you asked for less motion.", toldFlashSlowed: "The picture flashes, slower than stored: more than three flashes a second can trigger seizures." },
  de: { label: "Die Szene bis hierher", next: "Weiter", back: "Zurück", begin: "Von Anfang an", end: "Hier endet die Szene.", position: "Schritt {{number}} von {{count}}", playFromHere: "Ab hier abspielen", skip: "Überspringen wie ein Spieler", backToScene: "Zurück zur Szene", memory: "Erinnerung. Die Welt deines Spiels steht still.", actOut: "Vormachen", answers: "Was antwortet der Spieler?", decided: "Für diesen Blick", picture: "Das Bild der Szene", memoryNamed: "Erinnerung: {{name}}. Die Welt deines Spiels steht still.", noMap: "Noch keine Karte, darum spielt die Szene vor einer leeren Bühne.", mapOff: "Das Modul Karten ist ausgeschaltet, darum spielt die Szene vor einer leeren Bühne.", walksHere: "{{name}} geht hierhin", cameraHere: "Die Kamera schaut hierhin", toldFaded: "Das Bild ist ausgeblendet.", toldBars: "Die schwarzen Balken sind da.", toldFlash: "Das Bild blitzt auf.", toldFlashSoft: "Das Bild blitzt sanft auf, weil du weniger Bewegung eingestellt hast.", toldFlashSlowed: "Das Bild blitzt auf, langsamer als gespeichert: mehr als drei Blitze pro Sekunde können Anfälle auslösen." },
  ja: { label: "ここまでのシーン", next: "次へ", back: "戻る", begin: "最初から", end: "シーンはここで終わりです。", position: "{{count}}ステップ中{{number}}", playFromHere: "ここから再生", skip: "プレイヤーのようにスキップ", backToScene: "シーンの視点に戻る", memory: "回想中。ゲームの世界は止まっています。", actOut: "動かして記録", answers: "プレイヤーは何と答えますか？", decided: "この表示では", picture: "シーンの画面", memoryNamed: "回想：{{name}}。ゲームの世界は止まっています。", noMap: "マップがまだないため、シーンは空の舞台で再生されます。", mapOff: "マップモジュールがオフのため、シーンは空の舞台で再生されます。", walksHere: "{{name}}はここへ歩く", cameraHere: "カメラはここを映す", toldFaded: "画面はフェードアウトしています。", toldBars: "黒帯が出ています。", toldFlash: "画面が光ります。", toldFlashSoft: "動きを減らす設定のため、画面はやわらかく光ります。", toldFlashSlowed: "画面が光ります。保存された速さより遅くしています。1秒に3回を超える点滅は発作を起こすことがあります。" },
} as const;
