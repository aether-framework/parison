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
 * The strings of the first questions and of what their answers add up to, in English, German and Japanese.
 *
 * @remarks
 * The questions themselves, their hints and their examples are not here but in the module's catalog.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const START_CATALOGS = {
  en: {
    start: {
      welcome: "You do not need a story yet. One sentence per question is plenty, and you can skip any of them.",
      stopped: "Nothing in this story is saved at the moment.",
      steps: "The first questions",
      step: "Question {{number}}: {{question}}",
      stepAnswered: "answered",
      stepOpen: "still open",
      stepWaiting: "needs your choice between two versions",
      progress: "{{number}} of {{count}}",
      example: "For example",
      back: "Back",
      later: "Ask me later",
      next: "Next question",
      last: "See my answers",
    },
    recap: {
      title: "What you know about your story",
      none: "Nothing yet, and that is fine. Any question is a good one to begin with.",
      open_one: "One question is still open. It can stay that way until you have an idea.",
      open_other: "{{count}} questions are still open. They can stay that way until you have an idea.",
      all: "You have answered every first question. You can change each answer at any time.",
      answers: "Your answers",
      openTitle: "Still open",
      change: "Change",
      changeLabel: "Change the answer to: {{question}}",
      answer: "Answer",
      answerLabel: "Answer: {{question}}",
      begin: "Answer an open question",
      waiting: "Two versions, waiting for your choice",
      newerEnding: "An ending from a newer version",
      readOnly: "You can only read this story right now.",
      onWhy: "From here you can find a shape for your story or write about its characters. Both can wait.",
      onShape: "Find a shape for it",
      onCast: "Write about the characters",
      nobody: "Nobody has written anything here yet.",
    },
    pick: {
      label: "Take a character of the project",
      empty: "No character has this name.",
      make: "Make a new character",
      added: "{{name}} is in your answer now.",
      there: "{{name}} is in your answer already.",
      notAdded: "{{name}} could not be added, because the story cannot be changed right now.",
    },
  },
  de: {
    start: {
      welcome: "Du brauchst noch keine Geschichte. Ein Satz pro Frage reicht, und jede Frage lässt sich überspringen.",
      stopped: "An dieser Geschichte wird gerade nichts gespeichert.",
      steps: "Die ersten Fragen",
      step: "Frage {{number}}: {{question}}",
      stepAnswered: "beantwortet",
      stepOpen: "noch offen",
      stepWaiting: "wartet auf deine Wahl zwischen zwei Fassungen",
      progress: "{{number}} von {{count}}",
      example: "Zum Beispiel",
      back: "Zurück",
      later: "Später fragen",
      next: "Nächste Frage",
      last: "Meine Antworten ansehen",
    },
    recap: {
      title: "Was du über deine Geschichte weißt",
      none: "Noch nichts, und das ist in Ordnung. Du kannst mit jeder Frage anfangen.",
      open_one: "Eine Frage ist noch offen. Das darf so bleiben, bis dir etwas einfällt.",
      open_other: "{{count}} Fragen sind noch offen. Das darf so bleiben, bis dir etwas einfällt.",
      all: "Du hast alle ersten Fragen beantwortet. Jede Antwort kannst du jederzeit ändern.",
      answers: "Deine Antworten",
      openTitle: "Noch offen",
      change: "Ändern",
      changeLabel: "Antwort ändern auf: {{question}}",
      answer: "Beantworten",
      answerLabel: "Beantworten: {{question}}",
      begin: "Eine offene Frage beantworten",
      waiting: "Zwei Fassungen, die auf deine Wahl warten",
      newerEnding: "Ein Ende aus einer neueren Version",
      readOnly: "Du kannst diese Story gerade nur lesen.",
      onWhy: "Von hier aus kannst du eine Form für deine Story finden oder über ihre Figuren schreiben. Beides kann warten.",
      onShape: "Eine Form dafür finden",
      onCast: "Über die Figuren schreiben",
      nobody: "Hier hat noch niemand etwas geschrieben.",
    },
    pick: {
      label: "Eine Figur des Projekts nehmen",
      empty: "Keine Figur heißt so.",
      make: "Eine neue Figur anlegen",
      added: "{{name}} steht jetzt in deiner Antwort.",
      there: "{{name}} steht schon in deiner Antwort.",
      notAdded: "{{name}} konnte nicht ergänzt werden, weil sich die Story gerade nicht ändern lässt.",
    },
  },
  ja: {
    start: {
      welcome: "物語はまだなくて大丈夫です。質問ごとに一文で十分です。どの質問も飛ばせます。",
      stopped: "この物語の変更は今、何も保存されていません。",
      steps: "最初の質問",
      step: "質問{{number}}：{{question}}",
      stepAnswered: "回答済み",
      stepOpen: "未回答",
      stepWaiting: "二つの内容のどちらかを選んでください",
      progress: "{{count}}問中{{number}}問目",
      example: "たとえば",
      back: "戻る",
      later: "あとで答える",
      next: "次の質問",
      last: "回答を見る",
    },
    recap: {
      title: "物語について決まっていること",
      none: "まだ何もありませんが、大丈夫です。どの質問から始めてもかまいません。",
      open_other: "まだ答えていない質問が{{count}}つあります。思いつくまでそのままで大丈夫です。",
      all: "最初の質問にすべて答えました。どの回答もいつでも変更できます。",
      answers: "あなたの回答",
      openTitle: "まだ答えていない質問",
      change: "変更",
      changeLabel: "回答を変更：{{question}}",
      answer: "答える",
      answerLabel: "答える：{{question}}",
      begin: "まだ答えていない質問に答える",
      waiting: "二つの内容があります。どちらかを選んでください",
      newerEnding: "新しいバージョンの結末",
      readOnly: "いまはこのストーリーの閲覧のみできます。",
      onWhy: "次は、物語の形を選ぶか、登場人物について書くことができます。どちらも後回しにできます。",
      onShape: "物語の形を選ぶ",
      onCast: "登場人物について書く",
      nobody: "まだ誰も何も書いていません。",
    },
    pick: {
      label: "プロジェクトのキャラクターを選ぶ",
      empty: "この名前のキャラクターはいません。",
      make: "新しいキャラクターを作る",
      added: "{{name}}を回答に加えました。",
      there: "{{name}}はすでに回答に入っています。",
      notAdded: "いまはストーリーを変更できないため、{{name}}を加えられませんでした。",
    },
  },
} as const;

/** The strings, with typed keys. */
export const startMessages = defineMessages(START_CATALOGS, { namespace: "core.story/start" });
