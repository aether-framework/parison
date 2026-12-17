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
 * The names of the places of a story, in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

/** The strings by language, as written. */
export const HOME_CATALOGS = {
  en: { home: { label: "Parts of the story", idea: "The idea", shape: "Shape", cast: "Characters", moments: "What happens", graph: "Graph", threads: "Threads", status: "Status", example: "Example", export: "Export" } },
  de: { home: { label: "Teile der Geschichte", idea: "Die Idee", shape: "Form", cast: "Figuren", moments: "Was passiert", graph: "Graph", threads: "Stränge", status: "Stand", example: "Beispiel", export: "Export" } },
  ja: { home: { label: "ストーリーの各部分", idea: "アイデア", shape: "形", cast: "登場人物", moments: "起こること", graph: "グラフ", threads: "筋", status: "進み具合", example: "見本", export: "書き出し" } },
} as const;

/** Translates them. */
export const homeMessages = defineMessages(HOME_CATALOGS, { namespace: "core.story/home" });
