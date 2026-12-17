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
 * The strings of the example conversations in English, German and Japanese.
 *
 * @packageDocumentation
 */

/** The strings by language; `messages.ts` puts them into the module's catalogs. */
export const EXAMPLE_STRINGS = {
  en: {
    example: {
      title: "Or begin with an example",
      hint: "An example is copied into this conversation with its cast and its words, and then it is yours to change. Nothing is added before you copy it.",
      greeting: "Greeting at the gate",
      greetingWhat: "A guard and the player trade a few lines, one after another.",
      quest: "The lost lamp",
      questWhat: "A request the player can accept or refuse. Accepting moves the time to the evening, and what is said next depends on the hour.",
      hub: "At the inn",
      hubWhat: "The innkeeper offers topics. The player comes back to them until saying good night, and one topic can be asked only once.",
      copy: "Copy",
      copyNamed: "Copy “{{title}}”",
      copying: "Copying…",
      done: "“{{title}}” is now in this conversation.",
      failed: "“{{title}}” was not copied. {{reason}}",
      unsure: "It is unclear whether “{{title}}” was copied. {{reason}} Look at the conversation before you copy it again, or it may be there twice.",
    },
  },
  de: {
    example: {
      title: "Oder fang mit einem Beispiel an",
      hint: "Ein Beispiel wird mit seiner Besetzung und seinen Worten in dieses Gespräch kopiert, danach kannst du es ändern wie alles andere. Vor dem Kopieren kommt nichts dazu.",
      greeting: "Begrüßung am Tor",
      greetingWhat: "Eine Torwache und der Spieler wechseln ein paar Sätze, einer nach dem anderen.",
      quest: "Die verlorene Laterne",
      questWhat: "Eine Bitte, die der Spieler annehmen oder ablehnen kann. Nimmt er an, wird es Abend, und was danach gesagt wird, hängt von der Uhrzeit ab.",
      hub: "Im Gasthaus",
      hubWhat: "Die Wirtin bietet Themen an. Der Spieler kommt zu ihnen zurück, bis er gute Nacht sagt, und ein Thema lässt sich nur einmal fragen.",
      copy: "Kopieren",
      copyNamed: "„{{title}}“ kopieren",
      copying: "Wird kopiert …",
      done: "„{{title}}“ steht jetzt in diesem Gespräch.",
      failed: "„{{title}}“ wurde nicht kopiert. {{reason}}",
      unsure: "Unklar, ob „{{title}}“ kopiert wurde. {{reason}} Sieh dir das Gespräch an, bevor du es noch einmal kopierst, sonst steht es vielleicht zweimal da.",
    },
  },
  ja: {
    example: {
      title: "または例から始める",
      hint: "例は登場人物とセリフごとこの会話にコピーされ、その後は自由に変更できます。コピーするまでは何も追加されません。",
      greeting: "門でのあいさつ",
      greetingWhat: "門番とプレイヤーが順番に短いセリフを交わします。",
      quest: "なくしたランタン",
      questWhat: "プレイヤーが引き受けるか断るかを選べる頼みごと。引き受けると時間が夕方に進み、その後のセリフは時刻によって変わります。",
      hub: "宿屋にて",
      hubWhat: "宿の主人が話題を示します。プレイヤーはおやすみを言うまで話題に戻ってこられ、一度しか聞けない話題もあります。",
      copy: "コピー",
      copyNamed: "「{{title}}」をコピー",
      copying: "コピー中…",
      done: "「{{title}}」がこの会話に入りました。",
      failed: "「{{title}}」はコピーされませんでした。{{reason}}",
      unsure: "「{{title}}」がコピーされたかどうか分かりません。{{reason}} もう一度コピーする前に会話を確認してください。二重になるおそれがあります。",
    },
  },
} as const;
