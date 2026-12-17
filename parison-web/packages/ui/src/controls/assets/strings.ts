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
 * The strings of the file field and the sound player, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import { usePageLanguage } from "../../lib/messages.ts";

/** The English strings; the other languages have exactly these keys. */
const EN = {
  play: "Play {{name}}",
  pause: "Pause {{name}}",
  position: "Position in {{name}}",
  positionValue: "{{at}} of {{length}}",
  loading: "Loading…",
  missing: "This file isn’t available. It was deleted, or you can’t see its folder.",
  unreadable: "Parison can’t play this file. Choose a WAV, Ogg or MP3 file.",
  notAnImage: "This file isn’t an image. Choose a PNG, JPEG, GIF or WebP file.",
  listFailed: "The file couldn’t be loaded.",
  playFailed: "The sound couldn’t be played.",
  retry: "Try again",
  none: "No file chosen",
  choose: "Choose a file for {{field}}",
  clear: "Remove the file from {{field}}",
} as const;

/** A key of the strings. */
export type AssetTextKey = keyof typeof EN;

/** The strings by interface language. */
const STRINGS: Readonly<Record<"en" | "de" | "ja", Readonly<Record<AssetTextKey, string>>>> = {
  en: EN,
  de: {
    play: "{{name}} abspielen",
    pause: "{{name}} anhalten",
    position: "Position in {{name}}",
    positionValue: "{{at}} von {{length}}",
    loading: "Wird geladen …",
    missing: "Diese Datei ist nicht verfügbar. Sie wurde gelöscht, oder du siehst ihren Ordner nicht.",
    unreadable: "Parison kann diese Datei nicht abspielen. Wähle eine WAV-, Ogg- oder MP3-Datei.",
    notAnImage: "Diese Datei ist kein Bild. Wähle eine PNG-, JPEG-, GIF- oder WebP-Datei.",
    listFailed: "Die Datei ließ sich nicht laden.",
    playFailed: "Der Sound ließ sich nicht abspielen.",
    retry: "Erneut versuchen",
    none: "Keine Datei gewählt",
    choose: "Datei für {{field}} wählen",
    clear: "Datei aus {{field}} entfernen",
  },
  ja: {
    play: "{{name}} を再生",
    pause: "{{name}} を一時停止",
    position: "{{name}} の再生位置",
    positionValue: "{{length}} 中 {{at}}",
    loading: "読み込み中…",
    missing: "このファイルは利用できません。削除されたか、フォルダーを表示する権限がありません。",
    unreadable: "このファイルは再生できません。WAV、Ogg、MP3 のファイルを選んでください。",
    notAnImage: "このファイルは画像ではありません。PNG、JPEG、GIF、WebP のファイルを選んでください。",
    listFailed: "ファイルを読み込めませんでした。",
    playFailed: "サウンドを再生できませんでした。",
    retry: "もう一度試す",
    none: "ファイルが選ばれていません",
    choose: "{{field}} のファイルを選ぶ",
    clear: "{{field}} からファイルを外す",
  },
};

/**
 * Returns the strings in the page's language, English for a language they do not have.
 *
 * @returns the translate function
 */
export function useAssetStrings(): (key: AssetTextKey, values?: Readonly<Record<string, string>>) => string {
  const language = usePageLanguage();
  return useMemo(() => {
    const base = language.split("-")[0] ?? "en";
    const catalog = base === "de" ? STRINGS.de : base === "ja" ? STRINGS.ja : STRINGS.en;
    return (key, values) => catalog[key].replace(/\{\{(\w+)\}\}/g, (placeholder: string, name: string) => values?.[name] ?? placeholder);
  }, [language]);
}
