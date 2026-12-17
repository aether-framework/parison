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
 * The part of a view intent that asks a view to show a document's history filtered to a person and a time.
 *
 * @remarks
 * The shell opens a document this way from its start page, for "Since your last visit: Aiko changed Dialogue", so the
 * view can show what Aiko changed since then. The keys are the shell's, like `queue` and `scope`; a view without a
 * document-wide history ignores them, and the document simply opens.
 *
 * @packageDocumentation
 */

import type { ViewIntent } from "../contracts/context.ts";

/**
 * The intent key of the person whose changes to show: their login name.
 *
 * @category History
 */
export const HISTORY_BY_KEY = "historyBy";

/**
 * The intent key of the instant after which to show changes, in ISO 8601.
 *
 * @category History
 */
export const HISTORY_SINCE_KEY = "historySince";

/**
 * Which changes an intent asks a view to show.
 *
 * @category History
 */
export interface HistoryIntent {
  /** Only the changes by the person with this login name; absent for everyone's. */
  readonly by?: string;
  /** Only the changes strictly after this ISO 8601 instant; absent for no lower bound. */
  readonly since?: string;
}

/**
 * Reads the history a view intent asks for.
 *
 * @remarks
 * Pass the result's fields to `useDocumentHistory([], { by, since })` to read exactly those changes. A `since` that is
 * no valid instant, and an empty `by`, are left out, so a hand-made intent cannot break the read.
 *
 * @example
 * ```ts
 * const asked = historyIntentOf(useViewIntent());
 * // { by: "aiko", since: "2026-11-26T18:00:00.000Z" }, or null when the view was opened for something else
 * ```
 *
 * @param intent - the view's intent, or `null`
 * @returns the person and time to filter by, or `null` if the intent asks for no history
 * @category History
 */
export function historyIntentOf(intent: ViewIntent | null): HistoryIntent | null {
  if (intent === null) {
    return null;
  }
  const by = intent[HISTORY_BY_KEY];
  const since = intent[HISTORY_SINCE_KEY];
  const validSince = since !== undefined && !Number.isNaN(Date.parse(since)) ? since : undefined;
  const validBy = by !== undefined && by.length > 0 ? by : undefined;
  if (validBy === undefined && validSince === undefined) {
    return null;
  }
  return Object.freeze({ ...(validBy === undefined ? {} : { by: validBy }), ...(validSince === undefined ? {} : { since: validSince }) });
}

/**
 * Writes the intent that asks a view to show a person's changes since a time, to pass to `openDocument`.
 *
 * @example
 * ```ts
 * openDocument(documentId, { intent: historyIntent({ by: "aiko", since: visitEnd }) });
 * ```
 *
 * @param history - the person and the time; either may be absent
 * @returns the intent
 * @category History
 */
export function historyIntent(history: HistoryIntent): ViewIntent {
  return Object.freeze({
    ...(history.by === undefined ? {} : { [HISTORY_BY_KEY]: history.by }),
    ...(history.since === undefined ? {} : { [HISTORY_SINCE_KEY]: history.since }),
  });
}
