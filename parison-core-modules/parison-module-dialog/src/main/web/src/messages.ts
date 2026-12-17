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
 * The strings of the Dialogs module's UI in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

import { EXAMPLE_STRINGS } from "./example/strings.ts";
import { OUTLINE_STRINGS } from "./outline/strings.ts";
import { PLAY_STRINGS } from "./play/strings.ts";
import { TEXTS_STRINGS } from "./texts/strings.ts";

/** The module's strings by language, as written. */
export const CATALOGS = {
  en: {
    ...OUTLINE_STRINGS.en,
    ...TEXTS_STRINGS.en,
    ...PLAY_STRINGS.en,
    ...EXAMPLE_STRINGS.en,
    module: {
      title: "Dialogs",
      description: "The conversations of a game: who speaks, what the player can answer and what follows from it",
    },
    script: {
      intro: "Who speaks, what the player can answer and what follows. The words themselves are in Translation.",
      readOnly: "Here you can read the conversation but not change it.",
      flow: "The conversation {{name}}",
      empty: "Nobody says anything yet",
      emptyHint: "This conversation has no lines. Once it has some, they stand here in the order they are spoken.",
      loose: "Nobody gets here",
      looseHint: "These parts hang on an answer or a condition that no longer exists, so no player ever reaches them.",
      needsWorld: "The World module is turned off, so this cannot be shown.",
    },
    problem: {
      key: "The name the game knows this conversation by is damaged.",
      note: "The note on this conversation is damaged.",
      cast: "The cast of this conversation is damaged.",
      nodes: "The parts of this conversation are damaged.",
      castShape: "Cast member {{number}} is damaged.",
      castId: 'Cast member {{number}} has the id "{{id}}". An id has 1 to 36 lower-case letters, digits, underscores and hyphens and starts with a letter or a digit.',
      castTwice: 'Cast members {{first}} and {{number}} both have the id "{{id}}". Each needs an id of its own.',
      nodeShape: "Part {{number}} of the conversation is damaged.",
      nodeId: 'Part {{number}} of the conversation has the id "{{id}}". An id has 1 to 36 lower-case letters, digits, underscores and hyphens and starts with a letter or a digit.',
      nodeTwice: 'Parts {{first}} and {{number}} of the conversation both have the id "{{id}}". Each needs an id of its own.',
      name: "The name of part {{number}} of the conversation is damaged.",
      place: "Where part {{number}} of the conversation belongs is damaged.",
    },
    speaker: {
      player: "The player",
      narrator: "Narrator",
      loading: "Loading…",
      missing: "A character that is gone or hidden from you",
      unreadable: "A character that cannot be read",
      failed: "A character that could not be loaded",
      absent: "A character; the Characters module is turned off",
      unnamed: "A character without a name",
      unknown: "Somebody this version does not know",
      stranger: "Somebody who is not in the cast",
    },
    node: {
      line: "Line {{number}}",
      choice: "Choice {{number}}",
      answer: "Answer {{number}}",
      place: "a part without a name",
      voice: "Recorded",
      chooses: "The player chooses",
      once: "Can be given only once",
      when: "Only under a condition",
      whenQuestion: "When can the player give this answer?",
      changes_one: "Changes one thing in the game",
      changes_other: "Changes {{count}} things in the game",
      changesNothing: "Changes nothing in the game yet",
      changesQuestion: "What changes in the game?",
      if: "Depends on a condition",
      ifQuestion: "What does it depend on?",
      then: "If it holds",
      otherwise: "Otherwise",
      inside: "Within it",
      jump: "Goes on at “{{place}}”",
      jumpLost: "Goes on at a part that no longer exists",
      callWaits: "A scene plays, and the conversation goes on after it",
      call: "A scene starts while the conversation goes on",
      end: "The conversation ends",
      added: "A part of a module that is turned off or missing",
      unknown: "A part this version cannot show. It stays as it is.",
    },
  },
  de: {
    ...OUTLINE_STRINGS.de,
    ...TEXTS_STRINGS.de,
    ...PLAY_STRINGS.de,
    ...EXAMPLE_STRINGS.de,
    module: {
      title: "Dialoge",
      description: "Die Gespräche eines Spiels: wer spricht, was der Spieler antworten kann und was daraus folgt",
    },
    script: {
      intro: "Wer spricht, was der Spieler antworten kann und was daraus folgt. Die Worte selbst stehen in der Übersetzung.",
      readOnly: "Hier kannst du das Gespräch lesen, aber nicht ändern.",
      flow: "Das Gespräch {{name}}",
      empty: "Noch sagt niemand etwas",
      emptyHint: "Dieses Gespräch hat keine Zeilen. Sobald es welche hat, stehen sie hier in der Reihenfolge, in der sie gesprochen werden.",
      loose: "Hierher kommt niemand",
      looseHint: "Diese Teile hängen an einer Antwort oder Bedingung, die es nicht mehr gibt. Kein Spieler erreicht sie.",
      needsWorld: "Das Modul Welt ist ausgeschaltet, deshalb lässt sich das nicht anzeigen.",
    },
    problem: {
      key: "Der Name, unter dem das Spiel dieses Gespräch kennt, ist beschädigt.",
      note: "Die Notiz zu diesem Gespräch ist beschädigt.",
      cast: "Die Besetzung dieses Gesprächs ist beschädigt.",
      nodes: "Die Teile dieses Gesprächs sind beschädigt.",
      castShape: "Mitwirkender {{number}} ist beschädigt.",
      castId: "Mitwirkender {{number}} hat die ID „{{id}}“. Eine ID hat 1 bis 36 Kleinbuchstaben, Ziffern, Unterstriche und Bindestriche und beginnt mit einem Buchstaben oder einer Ziffer.",
      castTwice: "Mitwirkender {{first}} und Mitwirkender {{number}} haben beide die ID „{{id}}“. Jeder braucht eine eigene.",
      nodeShape: "Teil {{number}} des Gesprächs ist beschädigt.",
      nodeId: "Teil {{number}} des Gesprächs hat die ID „{{id}}“. Eine ID hat 1 bis 36 Kleinbuchstaben, Ziffern, Unterstriche und Bindestriche und beginnt mit einem Buchstaben oder einer Ziffer.",
      nodeTwice: "Teil {{first}} und Teil {{number}} des Gesprächs haben beide die ID „{{id}}“. Jeder braucht eine eigene.",
      name: "Der Name von Teil {{number}} des Gesprächs ist beschädigt.",
      place: "Wohin Teil {{number}} des Gesprächs gehört, ist beschädigt gespeichert.",
    },
    speaker: {
      player: "Der Spieler",
      narrator: "Erzähler",
      loading: "Wird geladen…",
      missing: "Eine Figur, die es nicht mehr gibt oder die du nicht sehen darfst",
      unreadable: "Eine Figur, die sich nicht lesen lässt",
      failed: "Eine Figur, die sich nicht laden ließ",
      absent: "Eine Figur; das Modul Figuren ist ausgeschaltet",
      unnamed: "Eine Figur ohne Namen",
      unknown: "Jemand, den diese Version nicht kennt",
      stranger: "Jemand, der nicht zur Besetzung gehört",
    },
    node: {
      line: "Zeile {{number}}",
      choice: "Auswahl {{number}}",
      answer: "Antwort {{number}}",
      place: "ein Teil ohne Namen",
      voice: "Aufgenommen",
      chooses: "Der Spieler wählt",
      once: "Kann nur einmal gegeben werden",
      when: "Nur unter einer Bedingung",
      whenQuestion: "Wann kann der Spieler diese Antwort geben?",
      changes_one: "Ändert eine Sache im Spiel",
      changes_other: "Ändert {{count}} Sachen im Spiel",
      changesNothing: "Ändert noch nichts im Spiel",
      changesQuestion: "Was ändert sich im Spiel?",
      if: "Hängt von einer Bedingung ab",
      ifQuestion: "Wovon hängt es ab?",
      then: "Wenn sie gilt",
      otherwise: "Sonst",
      inside: "Darin",
      jump: "Weiter bei „{{place}}“",
      jumpLost: "Weiter bei einem Teil, den es nicht mehr gibt",
      callWaits: "Eine Szene läuft, danach geht das Gespräch weiter",
      call: "Eine Szene beginnt, während das Gespräch weitergeht",
      end: "Das Gespräch endet",
      added: "Ein Teil eines Moduls, das ausgeschaltet ist oder fehlt",
      unknown: "Ein Teil, den diese Version nicht zeigen kann. Er bleibt, wie er ist.",
    },
  },
  ja: {
    ...OUTLINE_STRINGS.ja,
    ...TEXTS_STRINGS.ja,
    ...PLAY_STRINGS.ja,
    ...EXAMPLE_STRINGS.ja,
    module: {
      title: "会話",
      description: "ゲームの会話：誰が話し、プレイヤーが何と答えられ、その後どうなるか",
    },
    script: {
      intro: "誰が話し、プレイヤーが何と答えられ、その後どうなるか。セリフの文章は翻訳にあります。",
      readOnly: "ここでは会話を読めますが、変更はできません。",
      flow: "会話「{{name}}」",
      empty: "まだ誰も話していません",
      emptyHint: "この会話にはセリフがありません。追加されると、話される順にここに並びます。",
      loose: "たどり着けない部分",
      looseHint: "もう存在しない答えや条件につながっているため、プレイヤーがたどり着くことはありません。",
      needsWorld: "ワールドモジュールがオフのため、表示できません。",
    },
    problem: {
      key: "ゲームがこの会話を識別する名前が壊れています。",
      note: "この会話のメモが壊れています。",
      cast: "この会話の配役が壊れています。",
      nodes: "この会話の各部分が壊れています。",
      castShape: "登場人物{{number}}のデータが壊れています。",
      castId: "登場人物{{number}}のIDは「{{id}}」です。IDは英小文字、数字、アンダースコア、ハイフンの1～36文字で、英小文字か数字で始めます。",
      castTwice: "登場人物{{first}}と登場人物{{number}}のIDがどちらも「{{id}}」です。それぞれ別のIDが必要です。",
      nodeShape: "会話の部分{{number}}のデータが壊れています。",
      nodeId: "会話の部分{{number}}のIDは「{{id}}」です。IDは英小文字、数字、アンダースコア、ハイフンの1～36文字で、英小文字か数字で始めます。",
      nodeTwice: "会話の部分{{first}}と部分{{number}}のIDがどちらも「{{id}}」です。それぞれ別のIDが必要です。",
      name: "会話の部分{{number}}の名前が壊れています。",
      place: "会話の部分{{number}}の置き場所のデータが壊れています。",
    },
    speaker: {
      player: "プレイヤー",
      narrator: "ナレーター",
      loading: "読み込み中…",
      missing: "削除されたか、表示する権限のないキャラクター",
      unreadable: "読み取れないキャラクター",
      failed: "読み込めなかったキャラクター",
      absent: "キャラクター（キャラクターモジュールがオフです）",
      unnamed: "名前のないキャラクター",
      unknown: "このバージョンでは扱えない人物",
      stranger: "配役にいない人物",
    },
    node: {
      line: "セリフ {{number}}",
      choice: "選択肢 {{number}}",
      answer: "答え {{number}}",
      place: "名前のない部分",
      voice: "録音あり",
      chooses: "プレイヤーが選びます",
      once: "一度だけ選べます",
      when: "条件つき",
      whenQuestion: "プレイヤーはいつこの答えを選べますか？",
      changes_one: "ゲームの中で{{count}}つのことが変わります",
      changes_other: "ゲームの中で{{count}}つのことが変わります",
      changesNothing: "まだ何も変わりません",
      changesQuestion: "ゲームの中で何が変わりますか？",
      if: "条件によって変わります",
      ifQuestion: "何によって変わりますか？",
      then: "条件を満たすとき",
      otherwise: "それ以外のとき",
      inside: "この中",
      jump: "「{{place}}」に続きます",
      jumpLost: "もう存在しない部分に続きます",
      callWaits: "シーンが再生され、終わると会話が続きます",
      call: "会話を続けながらシーンが始まります",
      end: "会話が終わります",
      added: "オフになっているか、見つからないモジュールの部分",
      unknown: "このバージョンでは表示できない部分です。そのまま残ります。",
    },
  },
} as const;

/** The module's strings. */
export const messages = defineMessages(CATALOGS);
