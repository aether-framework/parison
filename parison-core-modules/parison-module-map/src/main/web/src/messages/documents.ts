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
 * The strings of the tileset view and the world view, in English, German and Japanese.
 *
 * @packageDocumentation
 */

/** The tileset view's and the world view's strings. */
export const DOCUMENTS = {
  en: {
    tileset: {
      summary_one: "{{count}} tile of {{width}} × {{height}} pixels",
      summary_other: "{{count}} tiles of {{width}} × {{height}} pixels",
      zoomIn: "Zoom in",
      zoomOut: "Zoom out",
      zoom: "{{percent}} %",
      details: "Tile details",
      animation: "Animation",
      frames_one: "{{count}} frame, {{duration}} ms in all",
      frames_other: "{{count}} frames, {{duration}} ms in all",
      play: "Play the animation",
      pause: "Pause the animation",
      pauseShort: "Pause",
      playShort: "Play",
      frame: "Frame {{number}}: tile {{id}}, {{duration}} ms",
      image: "Image",
      imageMissing: "The image isn't in this project.",
      probability: "Chance in terrain painting",
      tileProperties: "Properties",
      tilesetProperties: "Properties of the tileset",
      className: "Class",
    },
    world: {
      summary_one: "{{count}} map",
      summary_other: "{{count}} maps",
      layout: "Maps at their places in the world",
      list: "Maps of this world",
      open: "Open {{name}}",
      missing: "{{file}} isn't in this project.",
      position: "at {{x}}, {{y}}",
      size: "{{width}} × {{height}} pixels",
      none: "This world places no maps.",
      zoomIn: "Zoom in",
      zoomOut: "Zoom out",
      fit: "Show the whole world",
    },
  },
  de: {
    tileset: {
      summary_one: "{{count}} Kachel mit {{width}} × {{height}} Pixeln",
      summary_other: "{{count}} Kacheln mit {{width}} × {{height}} Pixeln",
      zoomIn: "Vergrößern",
      zoomOut: "Verkleinern",
      zoom: "{{percent}} %",
      details: "Details der Kachel",
      animation: "Animation",
      frames_one: "{{count}} Bild, {{duration}} ms insgesamt",
      frames_other: "{{count}} Bilder, {{duration}} ms insgesamt",
      play: "Animation abspielen",
      pause: "Animation anhalten",
      pauseShort: "Anhalten",
      playShort: "Abspielen",
      frame: "Bild {{number}}: Kachel {{id}}, {{duration}} ms",
      image: "Bild",
      imageMissing: "Das Bild ist nicht in diesem Projekt.",
      probability: "Wahrscheinlichkeit beim Terrain-Malen",
      tileProperties: "Eigenschaften",
      tilesetProperties: "Eigenschaften des Tilesets",
      className: "Klasse",
    },
    world: {
      summary_one: "{{count}} Karte",
      summary_other: "{{count}} Karten",
      layout: "Karten an ihren Orten in der Welt",
      list: "Karten dieser Welt",
      open: "{{name}} öffnen",
      missing: "{{file}} ist nicht in diesem Projekt.",
      position: "bei {{x}}, {{y}}",
      size: "{{width}} × {{height}} Pixel",
      none: "Diese Welt platziert keine Karten.",
      zoomIn: "Vergrößern",
      zoomOut: "Verkleinern",
      fit: "Ganze Welt zeigen",
    },
  },
  ja: {
    tileset: {
      summary_other: "{{width}} × {{height}} ピクセルのタイル {{count}} 個",
      zoomIn: "拡大",
      zoomOut: "縮小",
      zoom: "{{percent}}%",
      details: "タイルの詳細",
      animation: "アニメーション",
      frames_other: "{{count}} フレーム、合計 {{duration}} ms",
      play: "アニメーションを再生",
      pause: "アニメーションを一時停止",
      pauseShort: "一時停止",
      playShort: "再生",
      frame: "フレーム {{number}}: タイル {{id}}、{{duration}} ms",
      image: "画像",
      imageMissing: "画像がこのプロジェクトにありません。",
      probability: "地形ペイントでの確率",
      tileProperties: "プロパティ",
      tilesetProperties: "タイルセットのプロパティ",
      className: "クラス",
    },
    world: {
      summary_other: "マップ {{count}} 個",
      layout: "ワールド内の位置に並べたマップ",
      list: "このワールドのマップ",
      open: "{{name}} を開く",
      missing: "{{file}} はこのプロジェクトにありません。",
      position: "位置 {{x}}, {{y}}",
      size: "{{width}} × {{height}} ピクセル",
      none: "このワールドにはマップが配置されていません。",
      zoomIn: "拡大",
      zoomOut: "縮小",
      fit: "ワールド全体を表示",
    },
  },
} as const;
