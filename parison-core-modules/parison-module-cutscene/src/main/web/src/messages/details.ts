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
 * The strings of the details of one step.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const DETAILS = {
  en: { label: "About this step", close: "Close the details", words: "What is said", note: "Note for colleagues", notePlaceholder: "Never shown in the game", together: "Start together with the step above", first: "Nothing stands above it that it could start with.", marked_one: "{{count}} step marked", marked_other: "{{count}} steps marked", pause: "How long, in seconds" },
  de: { label: "Über diesen Schritt", close: "Details schließen", words: "Was gesagt wird", note: "Notiz für Kollegen", notePlaceholder: "Erscheint nie im Spiel", together: "Zusammen mit dem Schritt darüber beginnen", first: "Darüber steht nichts, womit er beginnen könnte.", marked_one: "{{count}} Schritt markiert", marked_other: "{{count}} Schritte markiert", pause: "Wie lange, in Sekunden" },
  ja: { label: "このステップについて", close: "詳細を閉じる", words: "話す言葉", note: "同僚へのメモ", notePlaceholder: "ゲームには表示されません", together: "上のステップと同時に開始", first: "同時に開始できるステップが上にありません。", marked_other: "{{count}}個のステップを選択中", pause: "長さ（秒）" },
} as const;
