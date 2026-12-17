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
 * The days the moments were last changed, on the calendar of the person.
 *
 * @packageDocumentation
 */

import type { DocumentSummaryView } from "@parison/module-sdk";

import { DAYS_LIMIT } from "./requests.ts";
import type { ChangedDay } from "./requests.ts";

/** What is asked about a document. */
export type ChangedDocument = Pick<DocumentSummaryView, "id" | "module" | "type" | "version" | "updatedAt">;

/** The modules whose documents a file of the story shows something of: the story, its characters and its flags. */
const SHOWN_MODULES: readonly string[] = ["core.story", "core.npc", "core.world"];

/**
 * Says on which days the moments were last changed.
 *
 * @param documents - the documents of the project
 * @returns the day of each moment, of at most {@link DAYS_LIMIT} moments; one without a readable time is left out
 */
export function changedDays(documents: readonly ChangedDocument[]): readonly ChangedDay[] {
  const days: ChangedDay[] = [];
  for (const document of documents) {
    if (days.length === DAYS_LIMIT) break;
    if (document.module !== "core.story" || document.type !== "point") continue;
    const time = new Date(document.updatedAt);
    const year = time.getFullYear();
    if (Number.isNaN(year) || year < 1000 || year > 9999) continue;
    days.push({ id: document.id, day: `${String(year)}-${String(time.getMonth() + 1).padStart(2, "0")}-${String(time.getDate()).padStart(2, "0")}` });
  }
  return days;
}

/**
 * Sums up the state of everything a file shows something of.
 *
 * @param documents - the documents of the project
 * @returns a text that is another one after every change, and the same one for another order
 */
export function stateOf(documents: readonly ChangedDocument[]): string {
  return documents.filter((document) => SHOWN_MODULES.includes(document.module)).map((document) => `${document.id}:${String(document.version)}`).sort().join(" ");
}
