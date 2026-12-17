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
 * The words of the characters on the map: the overlay, the tools, the inspector section and the status bar.
 *
 * @remarks
 * `MAP_TITLES` holds the names the map shows in its menus and rail; they live in the module's own catalog, because
 * the map translates a contribution's title there.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The names of the contributions per language, kept in the module's catalog under `map`. */
export const MAP_TITLES = {
  en: {
    overlay: "Characters",
    place: "Place a character",
    stops: "Move schedule stops",
    inspector: "Characters here",
    status: "Characters on the map",
  },
  de: {
    overlay: "Figuren",
    place: "Figur platzieren",
    stops: "Halte verschieben",
    inspector: "Figuren hier",
    status: "Figuren auf der Karte",
  },
  ja: {
    overlay: "キャラクター",
    place: "キャラクターを配置",
    stops: "立ち寄り先を移動",
    inspector: "ここのキャラクター",
    status: "マップ上のキャラクター",
  },
} as const;

/** The words of the map's character tools, overlay and inspector per language. */
export const MAP_CATALOGS = {
  en: {
    place: {
      hover: "Click to place a character here",
      placed: "Placed. Choose who stands here in the inspector.",
      added: "Placed and added to the selection.",
      preview: "A new character here",
    },
    stops: {
      idle: "Drag a character's stop to another place",
      none: "No stops to show. Switch on the Characters overlay, or set a day on which someone comes to this map.",
      grab: "{{name}} stops here. Drag to move the stop.",
      dragging: "Moving {{name}}'s stop. Release on a place; Esc puts it back.",
      elsewhere: "This stop comes from {{owner}}. Change it there.",
      unknown: "This stop is not in a schedule this map knows.",
      moved: "{{name}}'s stop moved. It is saved with {{name}}.",
      same: "The stop is already here.",
      failed: "The stop could not move: {{reason}}",
      dropped: "{{name}}'s stop could not move: {{reason}}",
      refused: "{{name}}'s moved stop could not be stored. Open {{name}} to see why.",
      refusedWhy: "{{name}}'s moved stop could not be stored. Open {{name}} to try again. {{reason}}",
      spot: "Stop of {{name}}",
      ghost: "{{name}}'s stop, being moved",
      readOnly: "you may only read this character",
      gone: "the character no longer exists, or you may no longer open it",
      changed: "the stop was changed meanwhile, so it stays where it was",
      waiting: "A moved stop is not stored yet. It is kept, and stored as soon as its character can be changed.",
      unkept: "Your browser could not keep a moved stop that is not stored yet. Leave this page open until it is stored.",
      label: "Moved a stop of {{name}} on the map",
    },
    overlay: {
      walking: "On the way",
      staying: "Here",
      doing: "{{activity}}",
      stop: "Stop of {{name}}",
      miss: {
        noLook: "{{name}} has no look yet, so a dot stands in",
        noRig: "The rig of {{name}}'s look is gone, so a dot stands in",
        noPictures: "{{name}}'s look has no pictures yet, so a dot stands in",
        noMotion: "The rig of {{name}}'s look has no animation yet, so a dot stands in",
        loading: "{{name}}'s look is still loading",
        failed: "A picture of {{name}}'s look could not be read, so a dot stands in",
        noCanvas: "This browser cannot draw {{name}}'s look, so a dot stands in",
      },
    },
    who: {
      title: "Who stands here?",
      kind: "Stands here",
      character: "A character",
      archetype: "An instance of an archetype",
      choose: "Choose…",
      nobody: "Nobody yet: choose who stands here.",
      characters: "Characters",
      archetypes: "Archetypes",
    },
    visits: {
      title: "Who comes here, and when?",
      day: "On day {{day}} of the game clock",
      none: "Nobody comes here on this day.",
      checking: "Working out the day…",
      failed: "The day could not be worked out. Try again in a moment.",
      span: "{{from}} to {{until}}",
      allDay: "All day from {{from}}",
      doing: "{{name}}, {{activity}}",
      show: "Show on the map",
    },
    status: {
      count: "Characters: {{count}}",
    },
  },
  de: {
    place: {
      hover: "Klicke, um hier eine Figur zu platzieren",
      placed: "Platziert. Wähle im Inspektor, wer hier steht.",
      added: "Platziert und zur Auswahl hinzugefügt.",
      preview: "Eine neue Figur hier",
    },
    stops: {
      idle: "Ziehe einen Halt einer Figur an einen anderen Ort",
      none: "Keine Halte zu sehen. Schalte die Ebene „Figuren“ ein oder stelle einen Tag ein, an dem jemand auf diese Karte kommt.",
      grab: "{{name}} hält hier. Ziehe, um den Halt zu verschieben.",
      dragging: "Du verschiebst den Halt von {{name}}. Lass ihn an einem Ort los; Esc legt ihn zurück.",
      elsewhere: "Dieser Halt kommt von {{owner}}. Ändere ihn dort.",
      unknown: "Dieser Halt steht in keinem Tagesablauf, den diese Karte kennt.",
      moved: "Der Halt von {{name}} ist verschoben. Er wird bei {{name}} gespeichert.",
      same: "Der Halt ist schon hier.",
      failed: "Der Halt konnte nicht verschoben werden: {{reason}}",
      dropped: "Der Halt von {{name}} konnte nicht verschoben werden: {{reason}}",
      refused: "Der verschobene Halt von {{name}} ließ sich nicht speichern. Öffne {{name}}, um zu sehen, warum.",
      refusedWhy: "Der verschobene Halt von {{name}} ließ sich nicht speichern. Öffne {{name}}, um es noch einmal zu versuchen. {{reason}}",
      spot: "Halt von {{name}}",
      ghost: "Halt von {{name}}, wird verschoben",
      readOnly: "Du darfst diese Figur nur lesen",
      gone: "Die Figur gibt es nicht mehr, oder du darfst sie nicht mehr öffnen",
      changed: "Der Halt wurde inzwischen geändert und bleibt, wo er war",
      waiting: "Ein verschobener Halt ist noch nicht gespeichert. Er bleibt erhalten und wird gespeichert, sobald sich seine Figur ändern lässt.",
      unkept: "Dein Browser konnte einen verschobenen Halt nicht aufheben, der noch nicht gespeichert ist. Lass diese Seite offen, bis er gespeichert ist.",
      label: "Halt von {{name}} auf der Karte verschoben",
    },
    overlay: {
      walking: "Unterwegs",
      staying: "Hier",
      doing: "{{activity}}",
      stop: "Halt von {{name}}",
      miss: {
        noLook: "{{name}} hat noch keinen Look, darum steht hier ein Punkt",
        noRig: "Das Rig zum Look von {{name}} fehlt, darum steht hier ein Punkt",
        noPictures: "Der Look von {{name}} hat noch keine Bilder, darum steht hier ein Punkt",
        noMotion: "Das Rig zum Look von {{name}} hat noch keine Animation, darum steht hier ein Punkt",
        loading: "Der Look von {{name}} lädt noch",
        failed: "Ein Bild zum Look von {{name}} ließ sich nicht lesen, darum steht hier ein Punkt",
        noCanvas: "Dieser Browser kann den Look von {{name}} nicht zeichnen, darum steht hier ein Punkt",
      },
    },
    who: {
      title: "Wer steht hier?",
      kind: "Hier steht",
      character: "Eine Figur",
      archetype: "Eine Instanz eines Archetyps",
      choose: "Wähle …",
      nobody: "Noch niemand: Wähle, wer hier steht.",
      characters: "Figuren",
      archetypes: "Archetypen",
    },
    visits: {
      title: "Wer kommt wann hierher?",
      day: "An Tag {{day}} der Spieluhr",
      none: "An diesem Tag kommt niemand hierher.",
      checking: "Der Tag wird berechnet …",
      failed: "Der Tag konnte nicht berechnet werden. Versuch es gleich noch einmal.",
      span: "{{from}} bis {{until}}",
      allDay: "Den ganzen Tag ab {{from}}",
      doing: "{{name}}, {{activity}}",
      show: "Auf der Karte zeigen",
    },
    status: {
      count: "Figuren: {{count}}",
    },
  },
  ja: {
    place: {
      hover: "クリックしてここにキャラクターを配置",
      placed: "配置しました。インスペクターで、ここに立つキャラクターを選んでください。",
      added: "配置して選択に追加しました。",
      preview: "ここに新しいキャラクター",
    },
    stops: {
      idle: "キャラクターの立ち寄り先を別の場所へドラッグ",
      none: "表示する立ち寄り先がありません。「キャラクター」オーバーレイをオンにするか、誰かがこのマップに来る日を設定してください。",
      grab: "{{name}}がここに立ち寄ります。ドラッグで移動できます。",
      dragging: "{{name}}の立ち寄り先を移動中。場所の上で離してください。Escで元に戻ります。",
      elsewhere: "この立ち寄り先は{{owner}}から来ています。そちらで変更してください。",
      unknown: "この立ち寄り先は、このマップが知っているスケジュールにありません。",
      moved: "{{name}}の立ち寄り先を移動しました。{{name}}に保存されます。",
      same: "立ち寄り先はすでにここです。",
      failed: "立ち寄り先を移動できませんでした：{{reason}}",
      dropped: "{{name}}の立ち寄り先を移動できませんでした：{{reason}}",
      refused: "{{name}}の立ち寄り先の移動を保存できませんでした。{{name}}を開いて理由を確認してください。",
      refusedWhy: "{{name}}の立ち寄り先の移動を保存できませんでした。{{name}}を開いてもう一度お試しください。{{reason}}",
      spot: "{{name}}の立ち寄り地点",
      ghost: "移動中の{{name}}の立ち寄り先",
      readOnly: "このキャラクターは閲覧のみ可能です",
      gone: "キャラクターがもう存在しないか、開く権限がなくなりました",
      changed: "立ち寄り先がその間に変更されたため、元の場所のままです",
      waiting: "移動した立ち寄り先はまだ保存されていません。変更は保持され、キャラクターを変更できるようになりしだい保存されます。",
      unkept: "まだ保存されていない立ち寄り先の移動を、ブラウザーに残せませんでした。保存されるまで、このページを開いたままにしてください。",
      label: "マップ上で{{name}}の立ち寄り先を移動",
    },
    overlay: {
      walking: "移動中",
      staying: "滞在中",
      doing: "{{activity}}",
      stop: "{{name}}の立ち寄り先",
      miss: {
        noLook: "{{name}}にはまだ見た目がないため、点で表示しています",
        noRig: "{{name}}の見た目のリグが見つからないため、点で表示しています",
        noPictures: "{{name}}の見た目にはまだ画像がないため、点で表示しています",
        noMotion: "{{name}}の見た目のリグにはまだアニメーションがないため、点で表示しています",
        loading: "{{name}}の見た目を読み込み中です",
        failed: "{{name}}の見た目の画像を読み込めなかったため、点で表示しています",
        noCanvas: "このブラウザーでは{{name}}の見た目を描けないため、点で表示しています",
      },
    },
    who: {
      title: "ここに立つのは誰？",
      kind: "ここに立つ",
      character: "キャラクター",
      archetype: "アーキタイプのインスタンス",
      choose: "選択…",
      nobody: "まだ誰もいません。ここに立つキャラクターを選んでください。",
      characters: "キャラクター",
      archetypes: "アーキタイプ",
    },
    visits: {
      title: "誰がいつここに来る？",
      day: "ゲーム時計の{{day}}日目",
      none: "この日は誰もここに来ません。",
      checking: "一日を計算中…",
      failed: "一日を計算できませんでした。少ししてからもう一度お試しください。",
      span: "{{from}}～{{until}}",
      allDay: "{{from}}から一日中",
      doing: "{{name}}、{{activity}}",
      show: "マップで表示",
    },
    status: {
      count: "キャラクター：{{count}}",
    },
  },
} as const;

/** The words of the characters on the map. */
export const mapMessages = defineMessages(MAP_CATALOGS, { namespace: "core.npc/map" });
