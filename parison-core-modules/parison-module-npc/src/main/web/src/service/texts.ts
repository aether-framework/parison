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
 * Reads the texts characters reference, a name or a description, from the project's translation tables.
 *
 * @packageDocumentation
 */

import { useService } from "@parison/module-sdk";
import { useEffect, useState } from "react";

import { readAgain } from "./readAgain.ts";

/** A reference to a row of a translation table, as a character stores it. */
export interface StringRefJson {
  /** The table. */
  readonly table: { readonly document: string };
  /** The row's id. */
  readonly entry: string;
}

/**
 * Reads a stored value as a text reference.
 *
 * @param value - a stored value
 * @returns the reference, or `null` when the value is none
 */
export function stringRef(value: unknown): StringRefJson | null {
  if (typeof value !== "object" || value === null) return null;
  const candidate = value as { readonly table?: unknown; readonly entry?: unknown };
  const table = candidate.table as { readonly document?: unknown } | null | undefined;
  if (typeof candidate.entry !== "string" || typeof table !== "object" || table === null || typeof table.document !== "string") return null;
  return { table: { document: table.document }, entry: candidate.entry };
}

/** A text as read from Translation. */
export interface StoredText {
  /** Whether it is being read for the first time. */
  readonly loading: boolean;
  /** The source text, or `null` when there is none or Translation is not there. */
  readonly text: string | null;
}

/** Nothing to read. */
const NONE: StoredText = Object.freeze({ loading: false, text: null });

/**
 * Reads the source text of a row and reads it again whenever Translation's strings change.
 *
 * @param ref - the row, or `null` for none
 * @returns the text
 */
export function useStoredText(ref: StringRefJson | null): StoredText {
  const strings = useService("core.translation/strings@1", "^1.0");
  const table = ref?.table.document ?? null;
  const entry = ref?.entry ?? null;
  const [state, setState] = useState<{ readonly at: string; readonly text: StoredText }>({ at: "", text: NONE });
  const at = table === null || entry === null ? "" : `${table}#${entry}`;
  useEffect(() => {
    if (strings === null || table === null || entry === null) return undefined;
    let live = true;
    const read = (): void => {
      strings.string(table, entry).then(
        (info) => {
          if (live) setState({ at, text: { loading: false, text: info?.source ?? null } });
        },
        () => {
          // Not read is not empty: keep what was shown and ask again after a pause.
          if (live) again.later();
        },
      );
    };
    const again = readAgain(read);
    read();
    const stop = strings.subscribe(read);
    return () => {
      live = false;
      again.stop();
      stop();
    };
  }, [strings, table, entry, at]);
  if (at === "" || strings === null) return NONE;
  return state.at === at ? state.text : { loading: true, text: null };
}

/**
 * Reads the source texts of many rows at once and reads them again whenever Translation's strings change.
 *
 * @param refs - the rows by a key of the caller's
 * @returns the texts by the caller's key; a key is missing while its text is read or when it has none
 */
export function useStoredTexts(refs: ReadonlyMap<string, StringRefJson>): ReadonlyMap<string, string> {
  const strings = useService("core.translation/strings@1", "^1.0");
  const [texts, setTexts] = useState<ReadonlyMap<string, string>>(() => new Map());
  const wanted = [...refs].map(([key, ref]) => `${key}=${ref.table.document}#${ref.entry}`).sort().join("|");
  useEffect(() => {
    if (strings === null) return undefined;
    let live = true;
    let round = 0;
    const read = (): void => {
      round += 1;
      const mine = round;
      Promise.all(
        [...refs].map(async ([key, ref]) => {
          const info = await strings.string(ref.table.document, ref.entry);
          return [key, info?.source ?? null] as const;
        }),
      ).then((found) => {
        if (!live || mine !== round) return;
        const next = new Map<string, string>();
        for (const [key, text] of found) if (text !== null) next.set(key, text);
        setTexts(next);
      }, () => {
        // Not read is not empty: keep the texts shown and ask again after a pause.
        if (live && mine === round) again.later();
      });
    };
    const again = readAgain(read);
    read();
    const stop = strings.subscribe(read);
    return () => {
      live = false;
      again.stop();
      stop();
    };
    // The rows are compared by what they point at, so a new map with the same rows reads nothing again.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [strings, wanted]);
  return texts;
}
