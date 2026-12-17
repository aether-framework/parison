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
 * The strings of one moment, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const POINT_CATALOGS = {
  en: {
    way: {
      back: "All moments",
      place: "Moment {{number}} of {{count}}",
      before: "Before it: {{title}}",
      after: "After it: {{title}}",
      label: "Moments",
    },
    point: {
      stopped: "Nothing in this moment is saved at the moment.",
      more: "What else belongs to it?",
      part: "Where in the story is it?",
      noPart: "No part yet",
      unknownPart: "A part from another version",
      settled: "How sure are you about it?",
      idea: "Just an idea",
      drafted: "Worked out",
      agreed: "Settled",
      otherState: "From another version",
      inGame: "In the game it happens in",
      inGameHidden: "In something you may not see",
    },
    add: { people: "Who is there", threads: "A thread it belongs to", flags: "What it changes or needs", notes: "A note", part: "Its part of the story" },
    people: {
      title: "Who is there?",
      choose: "Choose a character",
      empty: "No other character by that name.",
      none: "There are no characters in this project yet.",
      off: "The characters are switched off in this project. Who is there stays stored.",
      unknown: "A character you cannot see, or who was deleted",
      remove: "Take {{name}} out",
      open: "Open {{name}}",
      added: "Someone is there",
      removed: "Someone is no longer there",
    },
    threads: {
      title: "What keeps coming back here?",
      none: "There is no thread yet. A thread is something that keeps coming back, such as a riddle or a friendship.",
      gone: "A thread that was deleted",
      take: "Take it out",
      unnamed: "A thread without a name",
      create: "Begin a new thread",
      createLabel: "What is the new thread called?",
      begin: "Begin",
      changed: "Thread of a moment",
      unread: "The threads could not be read.",
    },
    flags: {
      title: "What does it change or need?",
      why: "A flag is something the game remembers, such as “the bridge is repaired”.",
      sets: "Afterwards this is true",
      needs: "It only happens if this is true",
      meaning: "What it has to do with the moment",
      fact: "Flag",
      other: "From another version",
      off: "The world is switched off in this project. The flags stay stored.",
      failed: "The flags cannot be shown right now. They stay stored.",
      add: "Another flag",
      remove: "Take the flag out",
      added: "Flag of a moment",
    },
    notes: { title: "Your notes", note: "Note {{number}}", add: "Another note", remove: "Delete note {{number}}", added: "Note", removed: "Note deleted" },
  },
  de: {
    way: {
      back: "Alle Momente",
      place: "Moment {{number}} von {{count}}",
      before: "Davor: {{title}}",
      after: "Danach: {{title}}",
      label: "Momente",
    },
    point: {
      stopped: "An diesem Moment wird gerade nichts gespeichert.",
      more: "Was gehört noch dazu?",
      part: "Wo in der Geschichte ist das?",
      noPart: "Noch kein Abschnitt",
      unknownPart: "Ein Abschnitt aus einer anderen Version",
      settled: "Wie sicher bist du dir damit?",
      idea: "Nur eine Idee",
      drafted: "Ausgearbeitet",
      agreed: "Steht fest",
      otherState: "Aus einer anderen Version",
      inGame: "Im Spiel passiert es in",
      inGameHidden: "In etwas, das du nicht sehen darfst",
    },
    add: { people: "Wer dabei ist", threads: "Ein Strang, zu dem es gehört", flags: "Was es ändert oder braucht", notes: "Eine Notiz", part: "Sein Abschnitt der Geschichte" },
    people: {
      title: "Wer ist dabei?",
      choose: "Figur auswählen",
      empty: "Keine weitere Figur mit diesem Namen.",
      none: "In diesem Projekt gibt es noch keine Figuren.",
      off: "Die Figuren sind in diesem Projekt ausgeschaltet. Wer dabei ist, bleibt gespeichert.",
      unknown: "Eine Figur, die du nicht sehen kannst oder die gelöscht wurde",
      remove: "{{name}} herausnehmen",
      open: "{{name}} öffnen",
      added: "Jemand ist dabei",
      removed: "Jemand ist nicht mehr dabei",
    },
    threads: {
      title: "Was kehrt hier wieder?",
      none: "Es gibt noch keinen Strang. Ein Strang ist etwas, das immer wiederkehrt, etwa ein Rätsel oder eine Freundschaft.",
      gone: "Ein gelöschter Strang",
      take: "Herausnehmen",
      unnamed: "Ein Strang ohne Namen",
      create: "Neuen Strang beginnen",
      createLabel: "Wie heißt der neue Strang?",
      begin: "Beginnen",
      changed: "Strang eines Moments",
      unread: "Die Stränge ließen sich nicht lesen.",
    },
    flags: {
      title: "Was ändert oder braucht es?",
      why: "Ein Schalter ist etwas, das sich das Spiel merkt, etwa „die Brücke ist repariert“.",
      sets: "Danach ist das wahr",
      needs: "Es passiert nur, wenn das wahr ist",
      meaning: "Was es mit dem Moment zu tun hat",
      fact: "Schalter",
      other: "Aus einer anderen Version",
      off: "Die Welt ist in diesem Projekt ausgeschaltet. Die Schalter bleiben gespeichert.",
      failed: "Die Schalter lassen sich gerade nicht anzeigen. Sie bleiben gespeichert.",
      add: "Noch ein Schalter",
      remove: "Den Schalter herausnehmen",
      added: "Schalter eines Moments",
    },
    notes: { title: "Deine Notizen", note: "Notiz {{number}}", add: "Noch eine Notiz", remove: "Notiz {{number}} löschen", added: "Notiz", removed: "Notiz gelöscht" },
  },
  ja: {
    way: {
      back: "すべての出来事",
      place: "{{count}}個中{{number}}番目の出来事",
      before: "前: {{title}}",
      after: "次: {{title}}",
      label: "出来事",
    },
    point: {
      stopped: "この出来事の変更は、今は保存されていません。",
      more: "ほかに何がありますか?",
      part: "物語のどこですか?",
      noPart: "まだ場面はありません",
      unknownPart: "別のバージョンの場面",
      settled: "どのくらい決まっていますか?",
      idea: "まだ思いつき",
      drafted: "練ってある",
      agreed: "決まり",
      otherState: "別のバージョンのもの",
      inGame: "ゲーム内で起こる場所",
      inGameHidden: "あなたには見えないものの中",
    },
    add: { people: "そこにいる人物", threads: "属する筋", flags: "変えることや必要なこと", notes: "メモ", part: "物語の中の場面" },
    people: {
      title: "誰がいますか?",
      choose: "キャラクターを選ぶ",
      empty: "その名前のキャラクターはほかにいません。",
      none: "このプロジェクトにはまだキャラクターがいません。",
      off: "このプロジェクトではキャラクターがオフになっています。登場人物は保存されたままです。",
      unknown: "見ることができないか、削除されたキャラクター",
      remove: "{{name}}を外す",
      open: "{{name}}を開く",
      added: "人物を加える",
      removed: "人物を外す",
    },
    threads: {
      title: "ここで何が戻ってきますか?",
      none: "まだ筋はありません。筋とは、謎や友情のように何度も戻ってくるものです。",
      gone: "削除された筋",
      take: "外す",
      unnamed: "名前のない筋",
      create: "新しい筋を始める",
      createLabel: "新しい筋は何という名前ですか?",
      begin: "始める",
      changed: "出来事の筋",
      unread: "筋を読み込めませんでした。",
    },
    flags: {
      title: "何を変え、何が必要ですか?",
      why: "フラグとは「橋が直っている」のように、ゲームが覚えていることです。",
      sets: "この後、これが本当になる",
      needs: "これが本当のときだけ起こる",
      meaning: "この出来事との関係",
      fact: "フラグ",
      other: "別のバージョンのもの",
      off: "このプロジェクトではワールドがオフになっています。フラグは保存されたままです。",
      failed: "今はフラグを表示できません。保存されたままです。",
      add: "フラグを追加",
      remove: "このフラグを外す",
      added: "出来事のフラグ",
    },
    notes: { title: "あなたのメモ", note: "メモ{{number}}", add: "メモを追加", remove: "メモ{{number}}を削除", added: "メモ", removed: "メモを削除" },
  },
} as const;

/** Translates the strings of a moment. */
export const pointMessages = defineMessages(POINT_CATALOGS, { namespace: "core.story/point" });
