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
 * The strings of the graph of a conversation and of its checks, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const GRAPH_CATALOGS = {
  en: {
    graph: {
      label: "How the conversation branches",
      shape: "Show as", picture: "Picture", list: "List",
      count_one: "{{count}} part", count_other: "{{count}} parts",
      empty: "Nothing to draw yet. Once the conversation has lines, it shows here how they follow each other and where it branches.",
      next: "What follows", then: "then", after: "after",
      branch: "A way through, such as an answer", leadsTo: "leads to", comesFrom: "comes from",
      jump: "A jump", jumpsTo: "goes back to", jumpedFrom: "jumped to from",
      end: "End of the conversation",
      loose: "Without a place",
      gone: "Jumps to a line that is gone",
      unreached: "Nothing leads here",
      astray: "What it stood in is gone",
      calls: "Calls a scene",
      problems_one: "{{count}} problem here", problems_other: "{{count}} problems here",
    },
    checks: {
      title: "Checks",
      none: "The checks found nothing in this conversation.",
      loading: "Checking the conversation…",
      failed: "The checks could not be read. The list shows what was found before.",
      checking: "Checking the latest changes…",
      show: "Show in the graph",
      error: "Error", warning: "Warning", info: "Note",
    },
  },
  de: {
    graph: {
      label: "Wie sich das Gespräch verzweigt",
      shape: "Zeigen als", picture: "Bild", list: "Liste",
      count_one: "{{count}} Teil", count_other: "{{count}} Teile",
      empty: "Noch nichts zu zeichnen. Sobald das Gespräch Zeilen hat, steht hier, wie sie aufeinander folgen und wo es sich verzweigt.",
      next: "Was folgt", then: "dann", after: "nach",
      branch: "Ein Weg hindurch, etwa eine Antwort", leadsTo: "führt zu", comesFrom: "kommt von",
      jump: "Ein Sprung", jumpsTo: "geht zurück zu", jumpedFrom: "angesprungen von",
      end: "Ende des Gesprächs",
      loose: "Ohne Platz",
      gone: "Springt zu einer Zeile, die es nicht mehr gibt",
      unreached: "Hierhin führt nichts",
      astray: "Worin es stand, gibt es nicht mehr",
      calls: "Ruft eine Szene auf",
      problems_one: "{{count}} Problem hier", problems_other: "{{count}} Probleme hier",
    },
    checks: {
      title: "Prüfungen",
      none: "Die Prüfungen haben in diesem Gespräch nichts gefunden.",
      loading: "Das Gespräch wird geprüft …",
      failed: "Die Prüfungen ließen sich nicht lesen. Die Liste zeigt, was vorher gefunden wurde.",
      checking: "Die letzten Änderungen werden geprüft …",
      show: "Im Graph zeigen",
      error: "Fehler", warning: "Warnung", info: "Hinweis",
    },
  },
  ja: {
    graph: {
      label: "会話の分かれ方",
      shape: "表示形式", picture: "図", list: "リスト",
      count_one: "{{count}}個のパーツ", count_other: "{{count}}個のパーツ",
      empty: "まだ描くものがありません。会話にセリフができると、その流れと分かれ道がここに表示されます。",
      next: "次に続くもの", then: "次へ", after: "前",
      branch: "答えなどの通り道", leadsTo: "行き先", comesFrom: "来た元",
      jump: "ジャンプ", jumpsTo: "戻る先", jumpedFrom: "ジャンプ元",
      end: "会話の終わり",
      loose: "場所なし",
      gone: "なくなったセリフへジャンプします",
      unreached: "ここへ続く道がありません",
      astray: "入っていた場所がなくなりました",
      calls: "シーンを呼び出します",
      problems_one: "ここに問題が{{count}}件", problems_other: "ここに問題が{{count}}件",
    },
    checks: {
      title: "チェック",
      none: "この会話にはチェックで見つかった問題はありません。",
      loading: "会話をチェックしています…",
      failed: "チェック結果を読み込めませんでした。以前に見つかったものを表示しています。",
      checking: "最新の変更をチェックしています…",
      show: "グラフで表示",
      error: "エラー", warning: "警告", info: "メモ",
    },
  },
} as const;

/** The strings, with typed keys. */
export const graphMessages = defineMessages(GRAPH_CATALOGS, { namespace: "core.dialog/graph" });
