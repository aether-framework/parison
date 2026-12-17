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
 * The strings of the story's shape, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const SHAPE_CATALOGS = {
  en: {
    pick: {
      title: "Which shape suits your story?",
      why: "A shape splits a story into a few parts and asks one question about each. It is a help, not a rule: you can leave parts empty and take another shape at any time. No answer is lost.",
      change: "Take another shape",
      changeWhy: "Your answers stay, whichever shape you take. Parts the new shape does not have are kept below it.",
      nobody: "Nobody has chosen a shape for this story yet.",
      parts: "Parts of “{{name}}”",
      game: "For example: {{game}}.",
      fitsEnding: "Fits the ending you chose",
      unsure: "A good one to begin with",
      now: "Your shape now",
      take: "Take this shape",
      takeNamed: "Take the shape “{{name}}”",
      stay: "Keep the shape as it is",
      did: "Shape of the story chosen",
    },
    parts: {
      title: "The shape of your story",
      now: "{{name}}, {{answered}} of {{count}} parts answered. {{fits}}",
      change: "Take another shape",
      changed: "The shape is now “{{name}}”. Every answer from before is still here.",
      list: "Parts of the story",
      example: "For example:",
      later: "Ask me later",
      notLater: "Take it up again",
      isLater: "Put off for later.",
      did: "Part “{{name}}”",
      twice: "This part is here twice, because two people chose the shape at the same time.",
      remove: "Remove this empty one",
      removed: "Empty part removed",
      unknown: "This story has a shape from a newer version of Parison. Its answers are below, and nothing of it is changed here.",
      missing: "Some parts of this shape are missing in the story.",
      addMissing: "Add the missing parts",
      stopped: "Nothing you change in this story is saved at the moment.",
    },
    moments: {
      title: "Moments in this part",
      reading: "The moments are being read …",
      unread: "Not every moment could be read, so some may be missing here.",
      readAgain: "Read them again",
      add: "Add a story point here",
      goOn: "Go on writing your moment here",
      question: "What happens in “{{name}}”?",
      enter: "Press Enter to write it down, Esc to stop.",
      write: "Write it down",
      stop: "Done",
      tooLong: "This sentence is too long to be saved. Shorten it first.",
      coming: "Being saved",
      stuck: "Not saved yet. {{reason}}",
      toList: "See it in “What happens”",
      unnamed: "A moment still without words",
    },
    earlier: {
      title: "From an earlier shape",
      why: "The shape you have now does not ask for this. It all stays here until you need it.",
      from: "from “{{name}}”",
      unknown: "A part from another version",
      nothing: "Nothing is written here.",
      copy: "Copy into a part …",
      copyNamed: "Copy the answer of “{{name}}” into a part",
      copied: "Copied into “{{name}}”. The answer is still here, too.",
      notCopied: "It could not be copied into “{{name}}”. Nothing was changed.",
      did: "Answer copied",
    },
  },
  de: {
    pick: {
      title: "Welche Form passt zu deiner Geschichte?",
      why: "Eine Form teilt eine Geschichte in ein paar Abschnitte und stellt zu jedem eine Frage. Sie ist eine Hilfe und keine Regel: Du kannst Abschnitte leer lassen und jederzeit eine andere Form nehmen. Keine Antwort geht verloren.",
      change: "Eine andere Form nehmen",
      changeWhy: "Deine Antworten bleiben, egal welche Form du nimmst. Abschnitte, die es in der neuen Form nicht gibt, bleiben darunter stehen.",
      nobody: "Für diese Geschichte hat noch niemand eine Form gewählt.",
      parts: "Abschnitte von „{{name}}“",
      game: "Zum Beispiel: {{game}}.",
      fitsEnding: "Passt zum Ende, das du gewählt hast",
      unsure: "Gut für den Anfang",
      now: "Deine Form im Moment",
      take: "Diese Form nehmen",
      takeNamed: "Die Form „{{name}}“ nehmen",
      stay: "Die Form so lassen",
      did: "Form der Geschichte gewählt",
    },
    parts: {
      title: "Die Form deiner Geschichte",
      now: "{{name}}, {{answered}} von {{count}} Abschnitten beantwortet. {{fits}}",
      change: "Eine andere Form nehmen",
      changed: "Die Form ist jetzt „{{name}}“. Alle Antworten von vorher sind noch da.",
      list: "Abschnitte der Geschichte",
      example: "Zum Beispiel:",
      later: "Frag mich später",
      notLater: "Wieder aufnehmen",
      isLater: "Auf später verschoben.",
      did: "Abschnitt „{{name}}“",
      twice: "Diesen Abschnitt gibt es doppelt, weil zwei Leute gleichzeitig die Form gewählt haben.",
      remove: "Diesen leeren entfernen",
      removed: "Leerer Abschnitt entfernt",
      unknown: "Diese Geschichte hat eine Form aus einer neueren Version von Parison. Ihre Antworten stehen unten, und hier wird nichts davon geändert.",
      missing: "Ein paar Abschnitte dieser Form fehlen in der Geschichte.",
      addMissing: "Fehlende Abschnitte ergänzen",
      stopped: "Im Moment wird nichts gespeichert, was du an dieser Geschichte änderst.",
    },
    moments: {
      title: "Momente in diesem Abschnitt",
      reading: "Die Momente werden gelesen …",
      unread: "Nicht jeder Moment ließ sich lesen, deshalb können hier welche fehlen.",
      readAgain: "Noch einmal lesen",
      add: "Hier einen Storypunkt hinzufügen",
      goOn: "Deinen Moment hier weiterschreiben",
      question: "Was passiert in „{{name}}“?",
      enter: "Mit Enter schreibst du es auf, mit Esc hörst du auf.",
      write: "Aufschreiben",
      stop: "Fertig",
      tooLong: "Dieser Satz ist zu lang zum Speichern. Kürze ihn erst.",
      coming: "Wird gespeichert",
      stuck: "Noch nicht gespeichert. {{reason}}",
      toList: "Unter „Was passiert“ ansehen",
      unnamed: "Ein Moment noch ohne Worte",
    },
    earlier: {
      title: "Aus einer früheren Form",
      why: "Die Form, die du jetzt hast, fragt nicht danach. Es bleibt alles hier, bis du es brauchst.",
      from: "aus „{{name}}“",
      unknown: "Ein Abschnitt aus einer anderen Version",
      nothing: "Hier steht noch nichts.",
      copy: "In einen Abschnitt kopieren …",
      copyNamed: "Die Antwort aus „{{name}}“ in einen Abschnitt kopieren",
      copied: "Nach „{{name}}“ kopiert. Die Antwort steht auch hier noch.",
      notCopied: "Das ließ sich nicht nach „{{name}}“ kopieren. Es wurde nichts geändert.",
      did: "Antwort kopiert",
    },
  },
  ja: {
    pick: {
      title: "あなたの物語にはどの形が合いますか?",
      why: "形は、物語をいくつかの場面に分けて、それぞれに一つずつ質問します。決まりではなく手助けです。空のままの場面があってもかまいませんし、いつでも別の形に変えられます。答えはなくなりません。",
      change: "別の形にする",
      changeWhy: "どの形を選んでも、答えはそのまま残ります。新しい形にない場面は、その下に残ります。",
      nobody: "この物語の形はまだ誰も選んでいません。",
      parts: "「{{name}}」の場面",
      game: "たとえば: {{game}}",
      fitsEnding: "選んだ結末に合います",
      unsure: "最初の一つにおすすめ",
      now: "今の形",
      take: "この形にする",
      takeNamed: "「{{name}}」の形にする",
      stay: "今の形のままにする",
      did: "物語の形を選択",
    },
    parts: {
      title: "あなたの物語の形",
      now: "{{name}}: {{count}}個の場面のうち{{answered}}個に答えました。{{fits}}",
      change: "別の形にする",
      changed: "形は「{{name}}」になりました。前の答えはすべて残っています。",
      list: "物語の場面",
      example: "たとえば:",
      later: "後で聞いて",
      notLater: "もう一度取り上げる",
      isLater: "後回しにしています。",
      did: "場面「{{name}}」",
      twice: "二人が同時に形を選んだため、この場面は二つあります。",
      remove: "この空の場面を外す",
      removed: "空の場面を外しました",
      unknown: "この物語の形は、Parisonの新しいバージョンのものです。答えは下にあります。ここでは何も変更されません。",
      missing: "この形の場面のうち、物語に足りないものがあります。",
      addMissing: "足りない場面を加える",
      stopped: "今、このストーリーへの変更は保存されていません。",
    },
    moments: {
      title: "この場面の出来事",
      reading: "出来事を読み込んでいます…",
      unread: "読み込めなかった出来事があるため、ここに足りないものがあるかもしれません。",
      readAgain: "もう一度読み込む",
      add: "ここに出来事を加える",
      goOn: "書きかけの出来事をここで続ける",
      question: "「{{name}}」では何が起こりますか?",
      enter: "Enterキーで書き留め、Escキーで終わります。",
      write: "書き留める",
      stop: "終わる",
      tooLong: "この文は長すぎて保存できません。先に短くしてください。",
      coming: "保存しています",
      stuck: "まだ保存されていません。{{reason}}",
      toList: "「起こること」で見る",
      unnamed: "まだ言葉のない出来事",
    },
    earlier: {
      title: "前の形から",
      why: "今の形では聞かれないものです。必要になるまで、すべてここに残ります。",
      from: "「{{name}}」から",
      unknown: "別のバージョンの場面",
      nothing: "まだ何も書かれていません。",
      copy: "場面にコピー…",
      copyNamed: "「{{name}}」の答えを場面にコピー",
      copied: "「{{name}}」にコピーしました。元の答えもここに残っています。",
      notCopied: "「{{name}}」にコピーできませんでした。何も変わっていません。",
      did: "答えをコピー",
    },
  },
} as const;

/** Translates them. */
export const shapeMessages = defineMessages(SHAPE_CATALOGS, { namespace: "core.story/shape" });
