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
 * The hook that reads, in one request, which strings the person changed last and when each source text changed.
 *
 * @packageDocumentation
 */

import { useMemo } from "react";

import { useCurrentUser, useLastChanges } from "@parison/module-sdk";
import type { LastChangesView } from "@parison/module-sdk";

import { myChanges, textChangedAt } from "./changes.ts";

/**
 * The change times of a table's strings, as {@link useChangeTimes} returns them.
 */
export interface ChangeTimes {
  /** Whether the times are read yet; `failed` leaves the maps empty. */
  readonly status: LastChangesView["status"];
  /** The time of the person's latest change by entry id, for the strings they changed last. */
  readonly mine: ReadonlyMap<string, string>;
  /** The time the source text last changed by entry id. */
  readonly sourceAt: ReadonlyMap<string, string>;
}

/**
 * Reads which strings the signed-in person changed last and when each source text changed, from the latest change
 * per property of every string; it reads again after every save.
 *
 * @param sourceLocale - the table's source language
 * @returns the change times
 */
export function useChangeTimes(sourceLocale: string): ChangeTimes {
  const last = useLastChanges(["entries"]);
  const user = useCurrentUser();
  return useMemo(
    () => ({ status: last.status, mine: myChanges(last.changes, user.username), sourceAt: textChangedAt(last.changes, sourceLocale) }),
    [last, user.username, sourceLocale],
  );
}
