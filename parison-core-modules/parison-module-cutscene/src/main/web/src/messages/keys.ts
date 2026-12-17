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
 * The strings of the keyboard's help.
 *
 * @packageDocumentation
 */

/** What the keys do. */
export const KEYS = {
  en: { steps: "Steps of the scene", walk: "Go to the step above or below", write: "Write the words of the step", move: "Move the step", together: "Start together with the step above, or on its own", details: "Details of the step", above: "New line above the step", below: "New line below the step", insert: "Everything that can be added, typed in an empty field", play: "Play from the step; Space pauses", inside: "Open what happens in a step, or a deep block on its own; and back out" },
  de: { steps: "Schritte der Szene", walk: "Zum Schritt darüber oder darunter", write: "Worte des Schritts schreiben", move: "Schritt verschieben", together: "Zusammen mit dem Schritt darüber beginnen oder allein", details: "Details des Schritts", above: "Neuer Satz über dem Schritt", below: "Neuer Satz unter dem Schritt", insert: "Alles, was sich hinzufügen lässt, in ein leeres Feld getippt", play: "Ab dem Schritt abspielen; Leertaste hält an", inside: "Aufklappen, was in einem Schritt geschieht, oder einen tiefen Block einzeln öffnen; und zurück" },
  ja: { steps: "シーンのステップ", walk: "上または下のステップへ", write: "ステップの言葉を書く", move: "ステップを移動", together: "上のステップと同時に開始、または単独で開始", details: "ステップの詳細", above: "ステップの上に新しい行", below: "ステップの下に新しい行", insert: "空の欄に入力すると、追加できるものをすべて表示", play: "このステップから再生。スペースで一時停止", inside: "ステップの中身や深いブロックを単独で開く・戻る" },
} as const;
