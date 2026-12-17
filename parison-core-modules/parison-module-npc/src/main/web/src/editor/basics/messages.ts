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
 * The words of a character's basics: its role, the archetype it is built on and where it lives.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The basics' words in every language. */
export const BASICS_CATALOGS = {
  en: {
    basics: {
      title: "Who {{name}} is",
      role: "Role",
      noRole: "No role",
      noRoles: "The cast has no roles yet. Add them under Characters, in the Roles and activities tab.",
      builtOn: "Built on",
      builtOnNone: "No archetype",
      builtOnHint: "What {{name}} leaves open comes from the archetype.",
      home: "Lives at",
      homeHint: "{{name}} starts the day here and goes back when nothing else is planned.",
      homeOthers_one: "One more home applies only under a condition; it stays as it is.",
      homeOthers_other: "{{count}} more homes apply only under a condition; they stay as they are.",
      homeAbsent: "Homes are places on maps. Turn on the Maps module to choose one.",
      homeClear: "Clear the home",
      describeRole: "the role",
      describeHome: "the home",
      describeValue: "a value it has now",
    },
    guide: {
      question: "Where does {{name}} live?",
      body: "Pick a place on a map. Until then {{name}} has nowhere to start the day.",
    },
    undo: {
      role: "Change the role",
      archetype: "Build on another archetype",
      home: "Change the home",
    },
  },
  de: {
    basics: {
      title: "Wer {{name}} ist",
      role: "Rolle",
      noRole: "Keine Rolle",
      noRoles: "Die Besetzung hat noch keine Rollen. Leg sie unter Figuren im Reiter Rollen und Tätigkeiten an.",
      builtOn: "Baut auf",
      builtOnNone: "Kein Archetyp",
      builtOnHint: "Was {{name}} offen lässt, kommt vom Archetyp.",
      home: "Wohnt in",
      homeHint: "{{name}} beginnt hier den Tag und kehrt zurück, wenn nichts anderes geplant ist.",
      homeOthers_one: "Ein weiteres Zuhause gilt nur unter einer Bedingung; es bleibt, wie es ist.",
      homeOthers_other: "{{count}} weitere Zuhause gelten nur unter einer Bedingung; sie bleiben, wie sie sind.",
      homeAbsent: "Ein Zuhause ist ein Ort auf einer Karte. Schalte das Modul Karten ein, um einen zu wählen.",
      homeClear: "Zuhause entfernen",
      describeRole: "die Rolle",
      describeHome: "das Zuhause",
      describeValue: "ein Wert, den sie jetzt hat",
    },
    guide: {
      question: "Wo wohnt {{name}}?",
      body: "Wähl einen Ort auf einer Karte. Bis dahin hat {{name}} keinen Ort, an dem der Tag beginnt.",
    },
    undo: {
      role: "Rolle ändern",
      archetype: "Auf anderen Archetyp aufbauen",
      home: "Zuhause ändern",
    },
  },
  ja: {
    basics: {
      title: "{{name}}について",
      role: "役割",
      noRole: "役割なし",
      noRoles: "キャストにはまだ役割がありません。キャラクターの「役割と活動」タブで追加してください。",
      builtOn: "元にするアーキタイプ",
      builtOnNone: "アーキタイプなし",
      builtOnHint: "{{name}}で未設定の項目はアーキタイプから引き継がれます。",
      home: "住まい",
      homeHint: "{{name}}はここで一日を始め、ほかに予定がないときはここに戻ります。",
      homeOthers_other: "条件付きの住まいがほかに{{count}}件あります。それらはそのまま残ります。",
      homeAbsent: "住まいはマップ上の場所です。選ぶにはマップモジュールを有効にしてください。",
      homeClear: "住まいを外す",
      describeRole: "役割",
      describeHome: "住まい",
      describeValue: "現在の値",
    },
    guide: {
      question: "{{name}}はどこに住んでいますか？",
      body: "マップ上の場所を選んでください。それまで{{name}}には一日を始める場所がありません。",
    },
    undo: {
      role: "役割を変更",
      archetype: "別のアーキタイプを元にする",
      home: "住まいを変更",
    },
  },
} as const;

/** The basics' words, for `useT`. */
export const basicsMessages = defineMessages(BASICS_CATALOGS, { namespace: "core.npc/basics" });
