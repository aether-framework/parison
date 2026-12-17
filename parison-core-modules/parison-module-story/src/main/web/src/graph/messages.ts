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
 * The strings of the story's graph, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const GRAPH_CATALOGS = {
  en: {
    graph: {
      label: "How the story hangs together",
      threads: "Threads", people: "People", rows: "Rows",
      picture: "Picture", list: "List", shape: "Show as",
      thread: "Thread", person: "Person", flag: "Flag",
      allThreads: "All threads", allPeople: "Everyone", allFlags: "All flags",
      count_one: "{{count}} moment", count_other: "{{count}} moments",
      shown: "{{shown}} of {{count}} moments", clear: "Show all",
      nothing: "No moment fits all of that.",
      noThread: "In no thread yet", nobody: "Nobody in it yet", noPart: "In no part yet",
      unknownPart: "A part from another version",
      unnamed: "A moment without words yet", unnamedThread: "A thread without a name", inThreads: "Threads",
      gonePerson: "Someone who was deleted or whom you cannot see", hiddenPerson: "Someone, while Characters is off",
      hiddenFlag: "A flag, while World is off or not read yet",
      next: "What happens next", then: "then", after: "after",
      opens: "What makes a later moment possible", makes: "makes possible", needs: "possible through",
      quiet: "quiet for {{count}} moments",
      loose: { flag: "Needs “{{flag}}”, which no other moment you can see sets", flagGone: "A flag cannot be found", slotGone: "Its part is no longer there", threadGone: "A thread is no longer there", personGone: "Someone in it cannot be found" },
      empty_one: "The thread {{names}} has no moment yet.", empty_other: "These threads have no moment yet: {{names}}.",
      quoted: "“{{name}}”",
      incomplete: "Not every moment could be read. Some are missing here.", again: "Read again",
      begin: { none: "Nothing happens in your story yet", one: "One moment is the start", text: "As soon as you have written down two moments, you see here how they hang together: who meets whom, where a thread goes quiet, and what has to happen before something else can.", from: "It draws itself from your moments. There is nothing to arrange.", open: "Open “{{title}}”" },
    },
  },
  de: {
    graph: {
      label: "Wie die Geschichte zusammenhängt",
      threads: "Stränge", people: "Figuren", rows: "Zeilen",
      picture: "Bild", list: "Liste", shape: "Anzeigen als",
      thread: "Strang", person: "Figur", flag: "Flag",
      allThreads: "Alle Stränge", allPeople: "Alle Figuren", allFlags: "Alle Flags",
      count_one: "{{count}} Moment", count_other: "{{count}} Momente",
      shown: "{{shown}} von {{count}} Momenten", clear: "Alle zeigen",
      nothing: "Kein Moment passt zu all dem.",
      noThread: "Noch in keinem Strang", nobody: "Noch niemand dabei", noPart: "Noch in keinem Abschnitt",
      unknownPart: "Ein Abschnitt aus einer anderen Version",
      unnamed: "Ein Moment noch ohne Worte", unnamedThread: "Ein Strang ohne Namen", inThreads: "Stränge",
      gonePerson: "Eine Figur, die du nicht sehen kannst oder die gelöscht wurde", hiddenPerson: "Eine Figur, während Figuren ausgeschaltet ist",
      hiddenFlag: "Ein Flag, während Welt aus ist oder noch nicht gelesen wurde",
      next: "Was danach passiert", then: "danach", after: "nach",
      opens: "Was einen späteren Moment möglich macht", makes: "macht möglich:", needs: "möglich durch",
      quiet: "{{count}} Momente lang still",
      loose: { flag: "Braucht „{{flag}}“, aber kein anderer Moment, den du sehen kannst, setzt es", flagGone: "Ein Flag ist nicht zu finden", slotGone: "Seinen Abschnitt gibt es nicht mehr", threadGone: "Einen Strang gibt es nicht mehr", personGone: "Eine Figur darin ist nicht zu finden" },
      empty_one: "Der Strang {{names}} hat noch keinen Moment.", empty_other: "Diese Stränge haben noch keinen Moment: {{names}}.",
      quoted: "„{{name}}“",
      incomplete: "Nicht jeder Moment ließ sich lesen. Hier fehlen welche.", again: "Noch einmal lesen",
      begin: { none: "In deiner Geschichte passiert noch nichts", one: "Ein Moment ist der Anfang", text: "Sobald du zwei Momente aufgeschrieben hast, siehst du hier, wie sie zusammenhängen: wer wem begegnet, wo ein Strang still wird und was passieren muss, bevor etwas anderes möglich ist.", from: "Das Bild entsteht aus deinen Momenten. Du musst nichts anordnen.", open: "„{{title}}“ öffnen" },
    },
  },
  ja: {
    graph: {
      label: "物語のつながり",
      threads: "筋", people: "人物", rows: "行",
      picture: "図", list: "一覧", shape: "表示方法",
      thread: "筋", person: "人物", flag: "フラグ",
      allThreads: "すべての筋", allPeople: "すべての人物", allFlags: "すべてのフラグ",
      count_other: "出来事{{count}}件",
      shown: "出来事{{count}}件中{{shown}}件", clear: "すべて表示",
      nothing: "すべてに当てはまる出来事はありません。",
      noThread: "まだどの筋にも属していない", nobody: "まだ誰もいない", noPart: "まだどの場面にも入っていない",
      unknownPart: "別のバージョンの場面",
      unnamed: "まだ言葉のない出来事", unnamedThread: "名前のない筋", inThreads: "筋",
      gonePerson: "見ることができないか、削除された人物", hiddenPerson: "人物（キャラクターがオフです）",
      hiddenFlag: "フラグ（ワールドがオフか、まだ読み込まれていません）",
      next: "次に起こること", then: "次：", after: "前：",
      opens: "後の出来事を可能にすること", makes: "可能にする：", needs: "可能にしたのは：",
      quiet: "出来事{{count}}件のあいだ静か",
      loose: { flag: "「{{flag}}」が必要ですが、見える出来事の中にほかに立てるものがありません", flagGone: "見つからないフラグがあります", slotGone: "入っていた場面がなくなりました", threadGone: "なくなった筋があります", personGone: "見つからない人物がいます" },
      empty_other: "まだ出来事のない筋：{{names}}",
      quoted: "「{{name}}」",
      incomplete: "読み込めなかった出来事があり、ここには表示されていません。", again: "もう一度読み込む",
      begin: { none: "物語ではまだ何も起こっていません", one: "一つの出来事が始まりです", text: "出来事を二つ書くと、そのつながりがここに見えてきます。誰と誰が出会うのか、どこで筋が静かになるのか、何が起きれば次へ進めるのか。", from: "図は出来事から自動で作られます。並べる必要はありません。", open: "「{{title}}」を開く" },
    },
  },
} as const;

/** The strings, with typed keys. */
export const graphMessages = defineMessages(GRAPH_CATALOGS, { namespace: "core.story/graph" });
