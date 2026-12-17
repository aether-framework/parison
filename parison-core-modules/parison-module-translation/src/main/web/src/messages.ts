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
 * The strings of the Translation module's UI, in English, German and Japanese.
 *
 * @remarks
 * Placeholders are written `{{name}}`; keys ending in `_one` and `_other` are plural forms chosen by `count`.
 * `problem.*` describes a broken rule of a table, `place.*` names a place in a table for the notices about other
 * people's changes, `change.*` labels the undo history, `work.*` holds the Work view's strings, and `grid.*`,
 * `toolbar.*`, `edit.*`, `entry.*`, `panel.*`, `status.*`, `empty.*` and `language.*` hold the Grid view's, `bulk.*`
 * the bulk bar's, `field.*` the field a line is typed in inside
 * another module, `source.*` the developer's view of a changed source, and `changes.*` the person's own changes, the
 * changes since a visit and the shortcut sheet. The parts
 * live in `messages/`, one file per area, and are composed here.
 *
 * @packageDocumentation
 */

import { defineMessages } from "@parison/module-sdk";

import { AGENTS } from "./messages/agents.ts";
import { BULK } from "./messages/bulk.ts";
import { CHANGES } from "./messages/changes.ts";
import { COMMON } from "./messages/common.ts";
import { FIELD } from "./messages/field.ts";
import { GRID } from "./messages/grid.ts";
import { HISTORY } from "./messages/history.ts";
import { OWNED } from "./messages/owned.ts";
import { SOURCE } from "./messages/source.ts";
import { STRUCTURAL } from "./messages/structural.ts";
import { WORK } from "./messages/work.ts";

/**
 * The module's strings; `messages.useT()` in a view, `messages.translate(key, values, language)` outside React.
 */
export const messages = defineMessages({
  en: { ...COMMON.en, ...GRID.en, work: WORK.en, bulk: BULK.en, source: SOURCE.en, history: HISTORY.en, changes: CHANGES.en, structural: STRUCTURAL.en, agents: AGENTS.en, owned: OWNED.en, field: FIELD.en },
  de: { ...COMMON.de, ...GRID.de, work: WORK.de, bulk: BULK.de, source: SOURCE.de, history: HISTORY.de, changes: CHANGES.de, structural: STRUCTURAL.de, agents: AGENTS.de, owned: OWNED.de, field: FIELD.de },
  ja: { ...COMMON.ja, ...GRID.ja, work: WORK.ja, bulk: BULK.ja, source: SOURCE.ja, history: HISTORY.ja, changes: CHANGES.ja, structural: STRUCTURAL.ja, agents: AGENTS.ja, owned: OWNED.ja, field: FIELD.ja },
});
