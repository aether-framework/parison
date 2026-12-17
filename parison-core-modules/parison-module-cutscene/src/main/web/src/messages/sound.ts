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
 * The strings of the sounds of a scene.
 *
 * @packageDocumentation
 */

/** The strings by language. */
export const SOUND = {
  en: { label: "Sound", preference: "Hear the sound in the preview", on: "Sound on", off: "Sound off", first: "Comes on with the first Play", now: "Heard now", missing: "Sound file missing", loading: "Loading sound", loops: "plays on", channel: "on {{channel}}" },
  de: { label: "Ton", preference: "Ton in der Vorschau hören", on: "Ton an", off: "Ton aus", first: "Geht beim ersten Abspielen an", now: "Gerade zu hören", missing: "Klangdatei fehlt", loading: "Klang lädt", loops: "läuft weiter", channel: "auf {{channel}}" },
  ja: { label: "サウンド", preference: "プレビューでサウンドを聞く", on: "サウンド オン", off: "サウンド オフ", first: "最初の再生でオンになります", now: "いま聞こえる音", missing: "音声ファイルがありません", loading: "音声を読み込み中", loops: "繰り返し", channel: "{{channel}}チャンネル" },
} as const;
