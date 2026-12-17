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
 * The strings of the Cutscenes module's UI in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

import { ADD } from "./messages/add.ts";
import { CAST } from "./messages/cast.ts";
import { MAP } from "./messages/map.ts";
import { MOMENT } from "./messages/moment.ts";
import { TRIGGER } from "./messages/trigger.ts";
import { BAD_ID } from "./messages/ids.ts";
import { DETAILS } from "./messages/details.ts";
import { EDIT } from "./messages/edit.ts";
import { EXAMPLE } from "./messages/example.ts";
import { EXPORT } from "./messages/export.ts";
import { FORM } from "./messages/form.ts";
import { FRAME } from "./messages/frame.ts";
import { KEYS } from "./messages/keys.ts";
import { LIST } from "./messages/list.ts";
import { PLACE } from "./messages/place.ts";
import { PROBLEMS } from "./messages/problems.ts";
import { SETTINGS } from "./messages/settings.ts";
import { SOUND } from "./messages/sound.ts";
import { CLOCK } from "./messages/clock.ts";
import { STAGE } from "./messages/stage.ts";
import { START } from "./messages/start.ts";
import { TEXTS } from "./messages/texts.ts";
import { TIME } from "./messages/time.ts";
import { TIMING } from "./messages/timing.ts";

/** The module's strings by language, as written. */
export const CATALOGS = {
  en: {
    module: { title: "Cutscenes", description: "The scenes of a game: who walks where, who says what, and what changes" },
    scene: {
      intro: "What happens, from top to bottom. You can read the scene here but not change it.",
      steps: "The steps of {{name}}",
      empty: "Nothing happens yet",
      emptyHint: "This scene has no steps. Once it has some, they stand here in the order they happen.",
      loose: "Without a place",
      looseHint: "These steps belong to an answer or a step that no longer exists, so the scene never gets to them. They are kept.",
    },
    step: { somebody: "Somebody", unknown: "A step of a module that is turned off or missing. It stays as it is.", loading: "Loading…" },
    way: { answer: "Answer {{number}}", then: "If it holds", else: "Otherwise", inside: "In the memory", other: "Another way on", empty: "Nothing more happens here." },
    speaker: {
      player: "The player",
      narrator: "The narrator",
      loading: "Loading…",
      missing: "A character that is gone or hidden from you",
      unreadable: "A character that cannot be read",
      failed: "A character that could not be loaded",
      absent: "A character; the Characters module is turned off",
      unnamed: "A character without a name",
      unknown: "Somebody this version does not know",
      stranger: "Somebody who is not in the cast",
    },
    edit: EDIT.en,
    frame: FRAME.en,
    example: EXAMPLE.en,
    keys: KEYS.en,
    list: LIST.en,
    details: DETAILS.en,
    form: FORM.en,
    problems: PROBLEMS.en,
    add: ADD.en,
    cast: CAST.en,
    map: MAP.en,
    moment: MOMENT.en,
    trigger: TRIGGER.en,
    timing: TIMING.en,
    start: START.en,
    time: TIME.en,
    stage: STAGE.en,
    sound: SOUND.en,
    clock: CLOCK.en,
    settings: SETTINGS.en,
    export: EXPORT.en,
    texts: TEXTS.en,
    badId: BAD_ID.en,
    place: PLACE.en,
  },
  de: {
    module: { title: "Zwischensequenzen", description: "Die Szenen eines Spiels: wer wohin geht, wer was sagt und was sich ändert" },
    scene: {
      intro: "Was geschieht, von oben nach unten. Du kannst die Szene hier lesen, aber nicht ändern.",
      steps: "Die Schritte von {{name}}",
      empty: "Noch geschieht nichts",
      emptyHint: "Diese Szene hat keine Schritte. Sobald es welche gibt, stehen sie hier in der Reihenfolge, in der sie geschehen.",
      loose: "Ohne Platz",
      looseHint: "Diese Schritte gehören zu einer Antwort oder einem Schritt, den es nicht mehr gibt. Die Szene erreicht sie nie. Sie bleiben erhalten.",
    },
    step: { somebody: "Jemand", unknown: "Ein Schritt eines Moduls, das ausgeschaltet ist oder fehlt. Er bleibt, wie er ist.", loading: "Lädt…" },
    way: { answer: "Antwort {{number}}", then: "Wenn es zutrifft", else: "Sonst", inside: "In der Erinnerung", other: "Ein anderer Weg", empty: "Hier geschieht nichts weiter." },
    speaker: {
      player: "Der Spieler",
      narrator: "Der Erzähler",
      loading: "Lädt…",
      missing: "Eine Figur, die es nicht mehr gibt oder die du nicht sehen darfst",
      unreadable: "Eine Figur, die sich nicht lesen lässt",
      failed: "Eine Figur, die nicht geladen werden konnte",
      absent: "Eine Figur; das Modul Figuren ist ausgeschaltet",
      unnamed: "Eine Figur ohne Namen",
      unknown: "Jemand, den diese Version nicht kennt",
      stranger: "Jemand, der nicht in der Besetzung ist",
    },
    edit: EDIT.de,
    frame: FRAME.de,
    example: EXAMPLE.de,
    keys: KEYS.de,
    list: LIST.de,
    details: DETAILS.de,
    form: FORM.de,
    problems: PROBLEMS.de,
    add: ADD.de,
    cast: CAST.de,
    map: MAP.de,
    moment: MOMENT.de,
    trigger: TRIGGER.de,
    timing: TIMING.de,
    start: START.de,
    time: TIME.de,
    stage: STAGE.de,
    sound: SOUND.de,
    clock: CLOCK.de,
    settings: SETTINGS.de,
    export: EXPORT.de,
    texts: TEXTS.de,
    badId: BAD_ID.de,
    place: PLACE.de,
  },
  ja: {
    module: { title: "カットシーン", description: "ゲームのシーン：誰がどこへ歩き、何を話し、何が変わるか" },
    scene: {
      intro: "上から順に起こることです。ここではシーンを読めますが、変更はできません。",
      steps: "{{name}}のステップ",
      empty: "まだ何も起こりません",
      emptyHint: "このシーンにはステップがありません。追加されると、起こる順にここに並びます。",
      loose: "行き場のないステップ",
      looseHint: "なくなった選択肢やステップに属しているため、シーンがここに来ることはありません。内容は保持されます。",
    },
    step: { somebody: "誰か", unknown: "オフになっているか存在しないモジュールのステップです。そのまま保持されます。", loading: "読み込み中…" },
    way: { answer: "選択肢{{number}}", then: "条件を満たす場合", else: "それ以外の場合", inside: "回想の中", other: "別の流れ", empty: "ここでは何も起こりません。" },
    speaker: {
      player: "プレイヤー",
      narrator: "ナレーター",
      loading: "読み込み中…",
      missing: "存在しないか、表示できないキャラクター",
      unreadable: "読み取れないキャラクター",
      failed: "読み込めなかったキャラクター",
      absent: "キャラクター（キャラクターモジュールはオフです）",
      unnamed: "名前のないキャラクター",
      unknown: "このバージョンでは不明な人物",
      stranger: "配役にいない人物",
    },
    edit: EDIT.ja,
    frame: FRAME.ja,
    example: EXAMPLE.ja,
    keys: KEYS.ja,
    list: LIST.ja,
    details: DETAILS.ja,
    form: FORM.ja,
    problems: PROBLEMS.ja,
    add: ADD.ja,
    cast: CAST.ja,
    map: MAP.ja,
    moment: MOMENT.ja,
    trigger: TRIGGER.ja,
    timing: TIMING.ja,
    start: START.ja,
    time: TIME.ja,
    stage: STAGE.ja,
    sound: SOUND.ja,
    clock: CLOCK.ja,
    settings: SETTINGS.ja,
    export: EXPORT.ja,
    texts: TEXTS.ja,
    badId: BAD_ID.ja,
    place: PLACE.ja,
  },
} as const;

/** The module's strings, for `messages.useT()`. */
export const messages = defineMessages(CATALOGS);
