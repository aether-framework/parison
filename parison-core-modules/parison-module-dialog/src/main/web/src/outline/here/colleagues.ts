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
 * Where colleagues are in the same conversation.
 *
 * @packageDocumentation
 */

import { useCurrentUser, usePresence } from "@parison/module-sdk";
import type { LiveJson, LivePerson, PresenceState } from "@parison/module-sdk";
import { useEffect, useMemo } from "react";

import { isObject } from "../../script/document.ts";
import { useHere } from "./here.ts";
import type { Here } from "./here.ts";

/** A colleague who has the conversation open. */
export interface Colleague {
  /** Tells one open editor from another, also of the same person. */
  readonly id: string;
  /** Who it is. */
  readonly person: LivePerson;
  /** The key of the row they are on, or `null`. */
  readonly at: string | null;
}

/**
 * Tells colleagues where the person is, and returns where they are.
 *
 * @param here - where the person is
 * @returns the colleagues, without the person's own other tabs
 */
export function useColleagues(here: Here): readonly Colleague[] {
  const { others, publish } = usePresence<PresenceState & { readonly selection?: LiveJson }>();
  const { username } = useCurrentUser();
  const at = useHere(here, (state) => state.at);
  useEffect(() => {
    publish({ selection: { row: at } });
  }, [publish, at]);
  return useMemo(
    () =>
      others
        .filter((other) => other.person.username !== username || other.person.agent !== undefined)
        .map((other) => {
          const sent = other.state?.selection;
          return { id: other.connection, person: other.person, at: isObject(sent) && typeof sent.row === "string" ? sent.row : null };
        }),
    [others, username],
  );
}
