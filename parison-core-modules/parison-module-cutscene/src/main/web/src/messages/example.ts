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
 * The strings of the example scene, which a person reads and copies into the project.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const EXAMPLE = {
  en: {
    open: "See an example scene",
    title: "An example scene",
    why: "Two people talk at a pier in the evening. Copy it to see how a finished scene looks, then change it or throw it away.",
    steps: "What happens",
    wait: "{{text}}",
    what: "A copy adds three things to your project: this scene, a small map of the pier it plays on, and Mira and Tom as characters, shown in gray until they get a look of their own. Its lines come in English, German and Japanese.",
    copy: "Copy the example",
    copying: "Copying…",
    again: "Try again",
    done: "The example is in your project.",
    show: "Open the scene",
    failed: "Nothing was copied: {{reason}}",
    unsure: "It is not clear whether the copy worked: {{reason}} Trying again will not copy it twice.",
    wordsFailed: "The scene is there, but its words are not yet: {{reason}} Trying again stores them.",
    readOnly: "You can read the example here. Only people who may edit this project can copy it.",
    close: "Close",
  },
  de: {
    open: "Eine Beispielszene ansehen",
    title: "Eine Beispielszene",
    why: "Zwei Leute reden abends an einem Anleger. Kopiere sie, um zu sehen, wie eine fertige Szene aussieht, und ändere oder verwirf sie dann.",
    steps: "Was passiert",
    wait: "{{text}}",
    what: "Eine Kopie legt drei Dinge in deinem Projekt an: diese Szene, eine kleine Karte des Anlegers, auf dem sie spielt, und Mira und Tom als Figuren, grau dargestellt, bis sie ein eigenes Aussehen bekommen. Ihre Sätze gibt es auf Englisch, Deutsch und Japanisch.",
    copy: "Beispiel kopieren",
    copying: "Kopiere …",
    again: "Nochmal versuchen",
    done: "Das Beispiel ist in deinem Projekt.",
    show: "Szene öffnen",
    failed: "Es wurde nichts kopiert: {{reason}}",
    unsure: "Es ist nicht klar, ob das Kopieren geklappt hat: {{reason}} Ein neuer Versuch kopiert nicht doppelt.",
    wordsFailed: "Die Szene ist da, ihre Worte aber noch nicht: {{reason}} Ein neuer Versuch speichert sie.",
    readOnly: "Du kannst das Beispiel hier lesen. Kopieren dürfen es nur Personen, die dieses Projekt bearbeiten dürfen.",
    close: "Schließen",
  },
  ja: {
    open: "サンプルシーンを見る",
    title: "サンプルシーン",
    why: "夕暮れの桟橋で二人が話します。コピーすると完成したシーンの姿がわかります。あとで変更も削除もできます。",
    steps: "できごと",
    wait: "{{text}}",
    what: "コピーすると、このシーン、舞台となる桟橋の小さなマップ、キャラクターのミラとトムの三つがプロジェクトに追加されます。二人は見た目が決まるまで灰色で表示されます。セリフは英語、ドイツ語、日本語で入っています。",
    copy: "サンプルをコピー",
    copying: "コピー中…",
    again: "もう一度試す",
    done: "サンプルをプロジェクトに追加しました。",
    show: "シーンを開く",
    failed: "何もコピーされませんでした：{{reason}}",
    unsure: "コピーできたかどうか不明です：{{reason}} もう一度試しても二重にはコピーされません。",
    wordsFailed: "シーンはできましたが、セリフはまだです：{{reason}} もう一度試すと保存されます。",
    readOnly: "サンプルはここで読めます。コピーできるのは、このプロジェクトを編集できる人だけです。",
    close: "閉じる",
  },
} as const;
