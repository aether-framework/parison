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
 * The texts of the status of a story, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const STATUS_CATALOGS = {
  en: {
    status: {
      title: "Where does the story stand?",
      why: "Counted from what you can see here. It reports and leaves the judging to you.",
      empty: "Nothing to count yet. Once there is a shape or a first moment, you will see here how far it is.",
      unread: "Some documents could not be read, so these numbers may be missing something.",
      retry: "Read again",
      states: "How settled are the moments?",
      total_one: "One moment.",
      total_other: "{{figure}} moments.",
      idea: "Just an idea",
      drafted: "Worked out",
      agreed: "Settled",
      other: "In a state of a newer version",
      parts: "Which parts are still open?",
      noShape: "No shape is chosen yet.",
      filled: "Answered",
      later: "Put off for later",
      open: "Still open",
      inPart_one: "one moment",
      inPart_other: "{{figure}} moments",
      inPartNone: "no moment yet",
      notes: "What is left loose?",
      noNotes: "Nothing is left loose.",
      openShort: "Open",
      openMoment: "Open “{{moment}}”",
      untitled: "A moment without a title",
      someone: "Someone",
      note: {
        "flag-not-set": "“{{moment}}” needs “{{name}}”, which no moment sets.",
        "flag-not-needed": "“{{moment}}” sets “{{name}}”, which no moment needs.",
        "flag-gone": "A flag in “{{moment}}” cannot be found.",
        "point-loose": "“{{moment}}” stands in no part and no thread.",
        "slot-gone": "The part of “{{moment}}” is no longer there.",
        "thread-gone": "A thread of “{{moment}}” is no longer there.",
        "thread-one-point": "The thread “{{name}}” has one moment so far.",
        "person-without-arc": "{{name}} is in “{{moment}}” and has no arc yet.",
        "person-in-no-point": "{{name}} has an arc and is in no moment yet.",
        "person-gone": "Someone in “{{moment}}” cannot be found.",
        "arc-person-gone": "An arc belongs to a character who cannot be found.",
      },
      untouched: "What has nobody touched for a while?",
      untouchedWhy: "Moments not changed for {{days}} days or more, the longest first.",
      noUntouched: "Every moment was changed in the last {{days}} days.",
      days_one: "not changed for one day",
      days_other: "not changed for {{figure}} days",
      more_one: "and one more",
      more_other: "and {{figure}} more",
    },
  },
  de: {
    status: {
      title: "Wo steht die Geschichte?",
      why: "Gezählt aus dem, was du hier sehen kannst. Es berichtet und überlässt das Urteil dir.",
      empty: "Noch gibt es nichts zu zählen. Sobald es eine Form oder einen ersten Moment gibt, siehst du hier, wie weit sie ist.",
      unread: "Einige Dokumente ließen sich nicht lesen, deshalb kann diesen Zahlen etwas fehlen.",
      retry: "Erneut lesen",
      states: "Wie fest sind die Momente?",
      total_one: "Ein Moment.",
      total_other: "{{figure}} Momente.",
      idea: "Nur eine Idee",
      drafted: "Ausgearbeitet",
      agreed: "Steht fest",
      other: "In einem Stand einer neueren Version",
      parts: "Welche Abschnitte sind noch offen?",
      noShape: "Noch ist keine Form gewählt.",
      filled: "Beantwortet",
      later: "Auf später verschoben",
      open: "Noch offen",
      inPart_one: "ein Moment",
      inPart_other: "{{figure}} Momente",
      inPartNone: "noch kein Moment",
      notes: "Was ist noch lose?",
      noNotes: "Nichts ist lose.",
      openShort: "Öffnen",
      openMoment: "„{{moment}}“ öffnen",
      untitled: "Ein Moment ohne Titel",
      someone: "Jemand",
      note: {
        "flag-not-set": "„{{moment}}“ braucht „{{name}}“, aber kein Moment setzt es.",
        "flag-not-needed": "„{{moment}}“ setzt „{{name}}“, aber kein Moment braucht es.",
        "flag-gone": "Ein Flag in „{{moment}}“ ist nicht zu finden.",
        "point-loose": "„{{moment}}“ steht in keinem Abschnitt und keinem Strang.",
        "slot-gone": "Den Abschnitt von „{{moment}}“ gibt es nicht mehr.",
        "thread-gone": "Einen Strang von „{{moment}}“ gibt es nicht mehr.",
        "thread-one-point": "Der Strang „{{name}}“ hat bisher einen Moment.",
        "person-without-arc": "{{name}} ist in „{{moment}}“ und hat noch keinen Bogen.",
        "person-in-no-point": "{{name}} hat einen Bogen und ist noch in keinem Moment.",
        "person-gone": "Eine Figur in „{{moment}}“ ist nicht zu finden.",
        "arc-person-gone": "Ein Bogen gehört zu einer Figur, die nicht zu finden ist.",
      },
      untouched: "Was hat länger niemand angefasst?",
      untouchedWhy: "Momente, die seit {{days}} Tagen oder länger nicht geändert wurden, die ältesten zuerst.",
      noUntouched: "Jeder Moment wurde in den letzten {{days}} Tagen geändert.",
      days_one: "seit einem Tag nicht geändert",
      days_other: "seit {{figure}} Tagen nicht geändert",
      more_one: "und einer mehr",
      more_other: "und {{figure}} mehr",
    },
  },
  ja: {
    status: {
      title: "ストーリーは今どこまで進んでいる？",
      why: "ここで見られる内容から数えています。報告するだけで、判断はあなたに任せます。",
      empty: "まだ数えるものがありません。形か最初の出来事ができると、ここで進み具合がわかります。",
      unread: "読めなかったドキュメントがあるため、数が足りない可能性があります。",
      retry: "もう一度読む",
      states: "出来事はどこまで決まっている？",
      total_other: "出来事 {{figure}} 件。",
      idea: "まだ思いつき",
      drafted: "練ってある",
      agreed: "決まり",
      other: "新しいバージョンの状態",
      parts: "まだ空いている場面は？",
      noShape: "まだ形が選ばれていません。",
      filled: "答えてある",
      later: "後回し",
      open: "まだ空いている",
      inPart_other: "出来事 {{figure}} 件",
      inPartNone: "出来事はまだなし",
      notes: "つながっていないものは？",
      noNotes: "つながっていないものはありません。",
      openShort: "開く",
      openMoment: "「{{moment}}」を開く",
      untitled: "タイトルのない出来事",
      someone: "誰か",
      note: {
        "flag-not-set": "「{{moment}}」は「{{name}}」を必要としますが、それを立てる出来事がありません。",
        "flag-not-needed": "「{{moment}}」は「{{name}}」を立てますが、それを必要とする出来事がありません。",
        "flag-gone": "「{{moment}}」のフラグが見つかりません。",
        "point-loose": "「{{moment}}」はどの場面にもどの筋にも入っていません。",
        "slot-gone": "「{{moment}}」が入っていた場面がなくなりました。",
        "thread-gone": "「{{moment}}」の筋の一つがなくなりました。",
        "thread-one-point": "筋「{{name}}」の出来事は今のところ一つです。",
        "person-without-arc": "{{name}}は「{{moment}}」に出ていますが、まだアークがありません。",
        "person-in-no-point": "{{name}}にはアークがありますが、まだどの出来事にも出ていません。",
        "person-gone": "「{{moment}}」の人物が見つかりません。",
        "arc-person-gone": "見つからない人物のアークがあります。",
      },
      untouched: "しばらく誰も触れていないものは？",
      untouchedWhy: "{{days}} 日以上変更されていない出来事です。古いものから並べています。",
      noUntouched: "どの出来事もこの {{days}} 日以内に変更されています。",
      days_other: "{{figure}} 日間変更なし",
      more_other: "ほか {{figure}} 件",
    },
  },
} as const;

/** Translates them. */
export const statusMessages = defineMessages(STATUS_CATALOGS, { namespace: "core.story/status" });
