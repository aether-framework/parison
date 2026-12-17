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
 * The strings of the Map module's UI, in English, German and Japanese.
 *
 * @remarks
 * Placeholders are written `{{name}}`; keys ending in `_one` and `_other` are plural forms chosen by `count`. The
 * parts live in `messages/`: the map view's strings, and those of the tileset and world views. `readOnly.*` is the
 * note of the project types, which have no view of their own yet.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

import { COMMENTS } from "./messages/comments.ts";
import { DOCUMENTS } from "./messages/documents.ts";
import { EDIT } from "./messages/edit.ts";
import { INSPECTOR } from "./messages/inspector.ts";
import { MAP } from "./messages/map.ts";
import { EXTEND } from "./messages/extend.ts";
import { HELP } from "./messages/help.ts";
import { OBJECTS } from "./messages/objects.ts";
import { TILESET_EDIT } from "./messages/tilesetEdit.ts";
import { LAYERS } from "./messages/layers.ts";
import { AGENTS } from "./messages/agents.ts";

/**
 * The module's strings; `messages.useT()` in a view.
 */
export const messages = defineMessages({
  en: {
    ...MAP.en,
    ...EDIT.en,
    ...OBJECTS.en,
    ...INSPECTOR.en,
    ...DOCUMENTS.en,
    ...EXTEND.en,
    ...COMMENTS.en,
    ...TILESET_EDIT.en,
    ...LAYERS.en,
    ...AGENTS.en,
    ...HELP.en,
    readOnly: {
      title: "This document can't be shown here yet",
      body: "It is kept exactly as its file describes it. To look at it or change it for now, export the project and open the files in Tiled.",
    },
  },
  de: {
    ...MAP.de,
    ...EDIT.de,
    ...OBJECTS.de,
    ...INSPECTOR.de,
    ...DOCUMENTS.de,
    ...EXTEND.de,
    ...COMMENTS.de,
    ...TILESET_EDIT.de,
    ...LAYERS.de,
    ...AGENTS.de,
    ...HELP.de,
    readOnly: {
      title: "Dieses Dokument kann hier noch nicht angezeigt werden",
      body: "Es bleibt genau so erhalten, wie seine Datei es beschreibt. Um es vorerst anzusehen oder zu ändern, exportiere das Projekt und öffne die Dateien in Tiled.",
    },
  },
  ja: {
    ...MAP.ja,
    ...EDIT.ja,
    ...OBJECTS.ja,
    ...INSPECTOR.ja,
    ...DOCUMENTS.ja,
    ...EXTEND.ja,
    ...COMMENTS.ja,
    ...TILESET_EDIT.ja,
    ...LAYERS.ja,
    ...AGENTS.ja,
    ...HELP.ja,
    readOnly: {
      title: "このドキュメントはまだここに表示できません",
      body: "ファイルの内容どおりにそのまま保存されています。当面、表示や変更をするには、プロジェクトをエクスポートして Tiled でファイルを開いてください。",
    },
  },
});

/** The translate function of the module's strings. */
export type MapT = ReturnType<typeof messages.useT>;
