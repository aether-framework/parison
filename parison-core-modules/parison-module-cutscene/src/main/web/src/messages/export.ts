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
 * The words of exporting a scene, in the panel about the scene.
 *
 * @packageDocumentation
 */

/** The words by language. */
export const EXPORT = {
  en: {
    heading: "Export",
    intro: "Files for your engine. Your edits are saved first, and everything stored goes along, also what is not finished.",
    format: "Format",
    loading: "Reading the formats…",
    noList: "The other formats could not be read. The open format works all the same.",
    open: "Open JSON",
    openHint: "Every step as Parison stores it, with what it changes, and the words of every language. Any engine can read it.",
    run: "Export",
    running: "Exporting…",
    downloading: "{{file}} is downloading.",
    failed: "The export did not reach the server. Try again.",
    refused: "{{format}} cannot write this scene",
    step: "Go to: {{step}}",
    gone: "a step that no longer exists",
    instead: "Export as {{format}} instead",
    flashing: "This scene flashes strongly",
    flashingWhy: "Light that flashes more than three times a second, or flashing saturated red, can cause seizures in people with photosensitive epilepsy (WCAG 2.2, 2.3.1). Parison counts the flashes it plays itself; pictures made elsewhere are not measured.",
    flashingAgain: "The flashing changed since you agreed, so you are asked again.",
    flashingYes: "I know, export anyway",
    flashingNo: "Do not export",
    flashingKept: "Your yes holds for this flashing. When it changes, you are asked again.",
    notes: "Downloaded. What a reader of the files should know:",
    noNotes: "Downloaded. Nothing is missing.",
  },
  de: {
    heading: "Exportieren",
    intro: "Dateien für deine Engine. Deine Änderungen werden vorher gespeichert, und alles Gespeicherte geht mit, auch Unfertiges.",
    format: "Format",
    loading: "Die Formate werden gelesen …",
    noList: "Die anderen Formate konnten nicht gelesen werden. Das offene Format funktioniert trotzdem.",
    open: "Offenes JSON",
    openHint: "Jeder Schritt so, wie Parison ihn speichert, mit dem, was er ändert, und den Texten aller Sprachen. Jede Engine kann es lesen.",
    run: "Exportieren",
    running: "Wird exportiert …",
    downloading: "{{file}} wird heruntergeladen.",
    failed: "Der Export hat den Server nicht erreicht. Versuche es noch einmal.",
    refused: "{{format}} kann diese Szene nicht schreiben",
    step: "Gehe zu: {{step}}",
    gone: "ein Schritt, den es nicht mehr gibt",
    instead: "Stattdessen als {{format}} exportieren",
    flashing: "Diese Szene blitzt stark",
    flashingWhy: "Licht, das öfter als dreimal pro Sekunde blitzt, oder blitzendes sattes Rot kann bei Menschen mit fotosensitiver Epilepsie Anfälle auslösen (WCAG 2.2, 2.3.1). Parison zählt die Blitze, die es selbst abspielt; anderswo gemachte Bilder werden nicht gemessen.",
    flashingAgain: "Das Blitzen hat sich geändert, seit du zugestimmt hast, darum wirst du noch einmal gefragt.",
    flashingYes: "Ich weiß, trotzdem exportieren",
    flashingNo: "Nicht exportieren",
    flashingKept: "Dein Ja gilt für dieses Blitzen. Wenn es sich ändert, wirst du noch einmal gefragt.",
    notes: "Heruntergeladen. Was jemand wissen sollte, der die Dateien liest:",
    noNotes: "Heruntergeladen. Es fehlt nichts.",
  },
  ja: {
    heading: "エクスポート",
    intro: "エンジン用のファイルです。編集内容は先に保存され、保存されているものはすべて含まれます。未完成のものも含みます。",
    format: "形式",
    loading: "形式を読み込み中…",
    noList: "ほかの形式を読み込めませんでした。オープン形式はそのまま使えます。",
    open: "オープンJSON",
    openHint: "Parisonが保存しているとおりのすべてのステップと、その変化、すべての言語のテキスト。どのエンジンでも読めます。",
    run: "エクスポート",
    running: "エクスポート中…",
    downloading: "{{file}}をダウンロードしています。",
    failed: "エクスポートがサーバーに届きませんでした。もう一度お試しください。",
    refused: "{{format}}ではこのシーンを書き出せません",
    step: "移動：{{step}}",
    gone: "もう存在しないステップ",
    instead: "代わりに{{format}}でエクスポート",
    flashing: "このシーンは強く点滅します",
    flashingWhy: "1秒に3回より多く点滅する光や、彩度の高い赤の点滅は、光過敏性てんかんのある人に発作を起こすことがあります（WCAG 2.2、2.3.1）。Parisonは自分で再生する点滅を数えますが、ほかで作られた画像は測定しません。",
    flashingAgain: "同意したときから点滅が変わったため、もう一度確認します。",
    flashingYes: "理解したうえでエクスポートする",
    flashingNo: "エクスポートしない",
    flashingKept: "この点滅への同意は保たれます。点滅が変わると、もう一度確認します。",
    notes: "ダウンロードしました。ファイルを読む人が知っておくべきこと：",
    noNotes: "ダウンロードしました。足りないものはありません。",
  },
} as const;
