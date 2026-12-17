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
 * The strings of the panel about the whole scene.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const SETTINGS = {
  en: { label: "About this scene", close: "Close", skippable: "Players may skip it", skippableHint: "What is different afterward happens all the same.", key: "Name in the game", keyHint: "The game finds the scene by it. Change it only when no script uses it." , project: { heading: "Every scene of this project", player: "Who stands in for the player", playerPick: "Pick a character", nobody: "Nobody", noSize: "no size", nobodyHint: "Nobody chosen yet. The preview shows a gray figure; your game puts in the real player.", playerGone: "This character is not in the project anymore. The preview shows a gray figure.", noCharacters: "Turn on Characters in this project to choose somebody.", charactersLoading: "Reading the characters…", picture: "How much your game shows", width: "Width in pixels", height: "Height in pixels", pixels: "pixels", badSize: "Type whole pixels from 1 to {{largest}}.", chosen: "Chosen for this project.", forget: "Forget this size", engine: "{{engine}} shows this much.", assumed: "Not known how much your game shows. Scenes assume 16:9 until you type a size or an engine add-on says it.", offer: "Use {{engine}}: {{width}} × {{height}}", sameTime: "{{name}} changed this at the same time: {{theirs}}.", someone: "Someone", keepMine: "Keep mine", takeTheirs: "Take theirs", reading: "Reading the project's settings…", failed: "The project's settings could not be read.", retry: "Try again", none: "This project has no scene settings, maybe they are in the trash. Scenes work all the same: 16:9 and a gray figure for the player.", changePicture: "Change the picture size", changePlayer: "Change who stands in for the player" } },
  de: { label: "Über diese Szene", close: "Schließen", skippable: "Der Spieler darf sie überspringen", skippableHint: "Was danach anders ist, geschieht trotzdem.", key: "Name im Spiel", keyHint: "Darüber findet das Spiel die Szene. Ändere ihn nur, wenn kein Skript ihn benutzt." , project: { heading: "Alle Szenen dieses Projekts", player: "Wer für den Spieler steht", playerPick: "Figur wählen", nobody: "Niemand", noSize: "keine Größe", nobodyHint: "Noch niemand gewählt. Die Vorschau zeigt eine graue Figur; dein Spiel setzt den echten Spieler ein.", playerGone: "Diese Figur ist nicht mehr im Projekt. Die Vorschau zeigt eine graue Figur.", noCharacters: "Schalte Figuren in diesem Projekt ein, um jemanden zu wählen.", charactersLoading: "Die Figuren werden gelesen …", picture: "Wie viel dein Spiel zeigt", width: "Breite in Pixeln", height: "Höhe in Pixeln", pixels: "Pixel", badSize: "Gib ganze Pixel von 1 bis {{largest}} ein.", chosen: "Für dieses Projekt gewählt.", forget: "Diese Größe vergessen", engine: "{{engine}} zeigt so viel.", assumed: "Nicht bekannt, wie viel dein Spiel zeigt. Szenen nehmen 16:9 an, bis du eine Größe eingibst oder ein Engine-Add-on sie nennt.", offer: "{{engine}} übernehmen: {{width}} × {{height}}", sameTime: "{{name}} hat das gleichzeitig geändert: {{theirs}}.", someone: "Jemand", keepMine: "Meins behalten", takeTheirs: "Das andere nehmen", reading: "Die Einstellungen des Projekts werden gelesen …", failed: "Die Einstellungen des Projekts konnten nicht gelesen werden.", retry: "Erneut versuchen", none: "Dieses Projekt hat keine Szeneneinstellungen, vielleicht liegen sie im Papierkorb. Szenen funktionieren trotzdem: 16:9 und eine graue Figur für den Spieler.", changePicture: "Bildgröße ändern", changePlayer: "Ändern, wer für den Spieler steht" } },
  ja: { label: "このシーンについて", close: "閉じる", skippable: "プレイヤーはスキップできる", skippableHint: "スキップしても、終わった後の変化は起こります。", key: "ゲーム内の名前", keyHint: "ゲームはこの名前でシーンを探します。スクリプトで使われていないときだけ変更してください。" , project: { heading: "このプロジェクトのすべてのシーン", player: "プレイヤーの代役", playerPick: "キャラクターを選択", nobody: "なし", noSize: "大きさなし", nobodyHint: "まだ選ばれていません。プレビューには灰色の人物が表示され、ゲームでは本物のプレイヤーが入ります。", playerGone: "このキャラクターはもうプロジェクトにありません。プレビューには灰色の人物が表示されます。", noCharacters: "選ぶには、このプロジェクトでキャラクターをオンにしてください。", charactersLoading: "キャラクターを読み込み中…", picture: "ゲーム画面の大きさ", width: "幅（ピクセル）", height: "高さ（ピクセル）", pixels: "ピクセル", badSize: "1～{{largest}}の整数のピクセル数を入力してください。", chosen: "このプロジェクト用に選択されています。", forget: "この大きさを取り消す", engine: "{{engine}}はこの大きさを表示します。", assumed: "ゲーム画面の大きさは不明です。大きさを入力するか、エンジンのアドオンが指定するまで、シーンは16:9とみなします。", offer: "{{engine}}を使う：{{width}} × {{height}}", sameTime: "{{name}}さんが同時にこれを変更しました：{{theirs}}。", someone: "誰か", keepMine: "自分の変更を残す", takeTheirs: "相手の変更にする", reading: "プロジェクトの設定を読み込み中…", failed: "プロジェクトの設定を読み込めませんでした。", retry: "再試行", none: "このプロジェクトにはシーンの設定がありません。ゴミ箱にあるかもしれません。それでもシーンは動作します：16:9、プレイヤーは灰色の人物です。", changePicture: "画面の大きさを変更", changePlayer: "プレイヤーの代役を変更" } },
} as const;
