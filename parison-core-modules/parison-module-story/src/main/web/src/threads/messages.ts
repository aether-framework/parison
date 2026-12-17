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
 * The strings of the threads, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const THREAD_CATALOGS = {
  en: {
    threads: {
      title: "Threads",
      why: "A thread is something that keeps coming back: a riddle, a friendship, a feud. Moments that belong to it carry its name.",
      none: "Is there something in your story that keeps coming back?",
      nobody: "Nobody has begun a thread yet.",
      add: "Begin a thread",
      name: "What is it called?",
      question: "What do the players want to know about it?",
      color: "Color",
      unnamed: "A thread without a name",
      empty: "No moment belongs to it yet.",
      moments: "It comes back in",
      momentUnnamed: "A moment without words yet",
      unread: "Not every moment could be read, so some may be missing here.",
      remove: "Delete thread",
      confirm: "Its name and its question are deleted with it. Delete it anyway?",
      confirmYes: "Delete anyway",
      confirmNo: "Keep it",
      removed: "Thread “{{name}}” deleted",
      inUse_one: "One moment belongs to it. Take the thread out there first, then it can be deleted.",
      inUse_other: "{{count}} moments belong to it. Take the thread out there first, then it can be deleted.",
      cannotTell: "It cannot be deleted as long as not every moment could be read.",
      unseen: "“{{name}}” stays: moments you cannot see still belong to it, in folders closed to you or in the trash. Nothing was deleted.",
      unseenCount_one: "“{{name}}” stays: a moment you cannot see still belongs to it, in a folder closed to you or in the trash. Nothing was deleted.",
      unseenCount_other: "“{{name}}” stays: {{count}} moments you cannot see still belong to it, in folders closed to you or in the trash. Nothing was deleted.",
      keptLabel: "Thread “{{name}}” kept",
      recolored: "Color of a thread",
    },
    colors: { coral: "Coral", sky: "Sky blue", ochre: "Ochre", violet: "Violet", teal: "Petrol", rose: "Rose", indigo: "Indigo", stone: "Stone gray" },
  },
  de: {
    threads: {
      title: "Stränge",
      why: "Ein Strang ist etwas, das immer wiederkehrt: ein Rätsel, eine Freundschaft, eine Fehde. Momente, die dazugehören, tragen seinen Namen.",
      none: "Gibt es etwas in deiner Geschichte, das immer wiederkehrt?",
      nobody: "Hier hat noch niemand einen Strang begonnen.",
      add: "Einen Strang beginnen",
      name: "Wie heißt er?",
      question: "Was wollen die Spieler darüber wissen?",
      color: "Farbe",
      unnamed: "Ein Strang ohne Namen",
      empty: "Noch gehört kein Moment dazu.",
      moments: "Er kehrt wieder in",
      momentUnnamed: "Ein Moment noch ohne Worte",
      unread: "Nicht jeder Moment ließ sich lesen, deshalb können hier welche fehlen.",
      remove: "Strang löschen",
      confirm: "Sein Name und seine Frage werden mit gelöscht. Trotzdem löschen?",
      confirmYes: "Trotzdem löschen",
      confirmNo: "Behalten",
      removed: "Strang „{{name}}“ gelöscht",
      inUse_one: "Ein Moment gehört dazu. Nimm den Strang erst dort heraus, dann lässt er sich löschen.",
      inUse_other: "{{count}} Momente gehören dazu. Nimm den Strang erst dort heraus, dann lässt er sich löschen.",
      cannotTell: "Er lässt sich nicht löschen, solange nicht jeder Moment gelesen werden konnte.",
      unseen: "„{{name}}“ bleibt: Momente, die du nicht sehen kannst, gehören noch dazu, in Ordnern, die dir verschlossen sind, oder im Papierkorb. Nichts wurde gelöscht.",
      unseenCount_one: "„{{name}}“ bleibt: Ein Moment, den du nicht sehen kannst, gehört noch dazu, in einem Ordner, der dir verschlossen ist, oder im Papierkorb. Nichts wurde gelöscht.",
      unseenCount_other: "„{{name}}“ bleibt: {{count}} Momente, die du nicht sehen kannst, gehören noch dazu, in Ordnern, die dir verschlossen sind, oder im Papierkorb. Nichts wurde gelöscht.",
      keptLabel: "Strang „{{name}}“ behalten",
      recolored: "Farbe eines Strangs",
    },
    colors: { coral: "Koralle", sky: "Himmelblau", ochre: "Ocker", violet: "Violett", teal: "Petrol", rose: "Rosenrot", indigo: "Indigo", stone: "Steingrau" },
  },
  ja: {
    threads: {
      title: "筋",
      why: "筋とは、何度も戻ってくるものです。謎、友情、因縁など。それに属する出来事には筋の名前が付きます。",
      none: "あなたの物語に、何度も戻ってくるものはありますか?",
      nobody: "まだ誰も筋を始めていません。",
      add: "筋を始める",
      name: "何という名前ですか?",
      question: "プレイヤーはそれについて何を知りたいですか?",
      color: "色",
      unnamed: "名前のない筋",
      empty: "まだどの出来事も入っていません。",
      moments: "戻ってくる出来事",
      momentUnnamed: "まだ言葉のない出来事",
      unread: "読み込めなかった出来事があるので、ここに足りないものがあるかもしれません。",
      remove: "筋を削除",
      confirm: "名前と問いも一緒に削除されます。それでも削除しますか?",
      confirmYes: "それでも削除",
      confirmNo: "残す",
      removed: "筋「{{name}}」を削除しました",
      inUse_other: "{{count}}個の出来事が入っています。先にそちらで筋を外すと、削除できます。",
      cannotTell: "すべての出来事を読み込めるまで、削除できません。",
      unseen: "「{{name}}」は残ります。あなたに見えない出来事が、まだこの筋に入っています(閉じたフォルダーかごみ箱の中です)。何も削除されていません。",
      unseenCount_other: "「{{name}}」は残ります。あなたに見えない出来事が{{count}}個、まだこの筋に入っています(閉じたフォルダーかごみ箱の中です)。何も削除されていません。",
      keptLabel: "筋「{{name}}」を残しました",
      recolored: "筋の色",
    },
    colors: { coral: "コーラル", sky: "空色", ochre: "黄土色", violet: "すみれ色", teal: "青緑", rose: "ローズ", indigo: "藍色", stone: "石の灰色" },
  },
} as const;

/** Translates the strings of the threads. */
export const threadMessages = defineMessages(THREAD_CATALOGS, { namespace: "core.story/threads" });
