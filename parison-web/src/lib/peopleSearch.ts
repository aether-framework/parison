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
 * Searching people to add as they are typed, for the members of a project and of an organization.
 *
 * @packageDocumentation
 */

import { useEffect, useRef, useState } from "react";

import { ApiError } from "@/api/client";
import type { PersonToAdd } from "@/api/types";

/** The fewest characters the search for people takes. */
export const SEARCH_FROM = 2;

/** How long typing rests before the search asks the server, in milliseconds. */
const SEARCH_PAUSE = 200;

/** A login name as the server accepts it; one typed in full can be added even when the search does not find it. */
export const LOGIN_NAME = /^[a-z0-9][a-z0-9._-]{2,31}$/;

/** The answer of the search for one query. */
interface SearchAnswer {
  /** The scope the answer is for. */
  readonly scope: string;
  /** The query the answer is for, trimmed. */
  readonly query: string;
  /** The people found. */
  readonly people: readonly PersonToAdd[];
  /** Why the search failed, or `null`. */
  readonly failed: "busy" | "error" | null;
}

/**
 * What the search knows about the text typed so far.
 */
export interface PeopleSearch {
  /** The text typed. */
  readonly typed: string;
  /** Called when the typed text changes. */
  readonly onQueryChange: (text: string) => void;
  /** The people found for the typed text, or `null` while its answer is still out or too little is typed. */
  readonly found: readonly PersonToAdd[] | null;
  /** Why the search failed: too many searches (`busy`) or anything else (`error`); `null` when it did not. */
  readonly failed: SearchAnswer["failed"];
}

/**
 * Searches people as they are typed: from {@link SEARCH_FROM} characters on, after a short pause, the latest query
 * winning.
 *
 * @param scope - what the search is for, such as the project's id; a new scope starts over
 * @param find - asks the server for the people matching a query
 * @param enabled - whether the person may add anyone; otherwise nothing is asked
 * @returns the text typed, what to call when it changes, the people found and why the search failed
 */
export function usePeopleSearch(
  scope: string,
  find: (query: string, signal: AbortSignal) => Promise<readonly PersonToAdd[]>,
  enabled: boolean,
): PeopleSearch {
  const [typed, setTyped] = useState("");
  const [answer, setAnswer] = useState<SearchAnswer | null>(null);
  // The function may be a new closure on every render; the scope says when it really asks something else.
  const finder = useRef(find);
  useEffect(() => {
    finder.current = find;
  });
  const query = typed.trim();
  useEffect(() => {
    if (!enabled || [...query].length < SEARCH_FROM) {
      return undefined;
    }
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      finder.current(query, controller.signal).then(
        (people) => setAnswer({ scope, query, people, failed: null }),
        (error: unknown) => {
          if (!controller.signal.aborted) {
            setAnswer({ scope, query, people: [], failed: error instanceof ApiError && error.status === 429 ? "busy" : "error" });
          }
        },
      );
    }, SEARCH_PAUSE);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [scope, query, enabled]);
  const current = answer !== null && answer.scope === scope && answer.query === query ? answer : null;
  return { typed, onQueryChange: setTyped, found: current?.people ?? null, failed: current?.failed ?? null };
}
