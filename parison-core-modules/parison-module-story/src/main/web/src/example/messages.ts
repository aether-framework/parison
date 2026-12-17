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
 * The texts of the example story, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const EXAMPLE_CATALOGS = {
  en: {
    example: {
      title: "What can a finished story look like?",
      why: "A short sample for a diving game, to read and take apart. It is not part of your project.",
      shape: "Built on the shape “{{shape}}”: {{game}}.",
      moments: "Its moments",
      copy: "Copy into my story",
      copying: "Copying…",
      what: "Copying adds these {{count}} moments after your last moment, each in your part of the same name if your story has one, as “Just an idea”. Your answers, your shape and your other moments stay as they are. Copying again adds them again.",
      done: "{{count}} moments were added after your last moment.",
      show: "Show my moments",
      failed: "The example was not copied. {{reason}}",
      unsure: "It is unclear whether the example was copied. {{reason}} Trying again does not copy it twice.",
      again: "Try again",
      readOnly: "You can only read this story, so the example cannot be copied into it.",
    },
  },
  de: {
    example: {
      title: "Wie kann eine fertige Geschichte aussehen?",
      why: "Ein kurzes Beispiel für ein Tauchspiel, zum Lesen und Auseinandernehmen. Es gehört nicht zu deinem Projekt.",
      shape: "Gebaut auf der Form „{{shape}}“: {{game}}.",
      moments: "Seine Momente",
      copy: "In meine Geschichte kopieren",
      copying: "Wird kopiert …",
      what: "Kopieren fügt diese {{count}} Momente nach deinem letzten Moment ein, jeden in deinen Abschnitt mit demselben Namen, falls deine Geschichte einen hat, als „Nur eine Idee“. Deine Antworten, deine Form und deine anderen Momente bleiben, wie sie sind. Noch einmal kopieren fügt sie noch einmal ein.",
      done: "{{count}} Momente wurden nach deinem letzten Moment eingefügt.",
      show: "Meine Momente zeigen",
      failed: "Das Beispiel wurde nicht kopiert. {{reason}}",
      unsure: "Unklar, ob das Beispiel kopiert wurde. {{reason}} Ein neuer Versuch kopiert es nicht doppelt.",
      again: "Erneut versuchen",
      readOnly: "Du kannst diese Geschichte nur lesen, deshalb lässt sich das Beispiel nicht hineinkopieren.",
    },
  },
  ja: {
    example: {
      title: "完成したストーリーはどんな形になる？",
      why: "ダイビングゲームの短い見本です。読んだり分解したりできます。あなたのプロジェクトには含まれていません。",
      shape: "形「{{shape}}」で作っています：{{game}}。",
      moments: "この見本の出来事",
      copy: "自分のストーリーにコピー",
      copying: "コピー中…",
      what: "コピーすると、この {{count}} 件の出来事があなたの最後の出来事のあとに「まだ思いつき」として追加されます。同じ名前の場面があれば、それぞれその場面に入ります。答え、形、ほかの出来事はそのままです。もう一度コピーすると、もう一度追加されます。",
      done: "最後の出来事のあとに {{count}} 件の出来事を追加しました。",
      show: "自分の出来事を見る",
      failed: "見本はコピーされませんでした。{{reason}}",
      unsure: "見本がコピーされたかどうかわかりません。{{reason}} もう一度試しても二重にはコピーされません。",
      again: "もう一度試す",
      readOnly: "このストーリーは読むだけなので、見本をコピーすることはできません。",
    },
  },
} as const;

/** Translates them. */
export const exampleMessages = defineMessages(EXAMPLE_CATALOGS, { namespace: "core.story/example" });
