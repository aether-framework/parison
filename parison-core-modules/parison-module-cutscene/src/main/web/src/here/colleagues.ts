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
 * Where colleagues are in the same scene.
 *
 * @packageDocumentation
 */

import { useCurrentUser, usePresence } from "@parison/module-sdk";
import type { LiveJson, LivePerson, PresenceState } from "@parison/module-sdk";
import { useEffect, useMemo } from "react";

import { isObject } from "../scene/document.ts";
import { useHere } from "./here.ts";
import type { Here } from "./here.ts";

/** A colleague who has the scene open. */
export interface Colleague {
  /** Tells one open editor from another, also of the same person. */
  readonly id: string;
  /** Who it is. */
  readonly person: LivePerson;
  /** The steps they marked; at most {@link MOST_SHOWN}. */
  readonly steps: readonly string[];
}

/** The most marks told to others: what they see is a place, not a list. */
export const MOST_SHOWN = 20;

/**
 * Reads the marks another editor sent.
 *
 * @param sent - what it sent
 * @returns the ids of the steps; none for anything else
 */
export function marksOf(sent: unknown): readonly string[] {
  const steps = isObject(sent) && Array.isArray(sent.steps) ? (sent.steps as unknown[]) : [];
  return steps.filter((id): id is string => typeof id === "string").slice(0, MOST_SHOWN);
}

/**
 * Tells colleagues what the person marked, and returns where they are.
 *
 * @param here - where the person is
 * @returns the colleagues, without the person's own other tabs
 */
export function useColleagues(here: Here): readonly Colleague[] {
  const { others, publish } = usePresence<PresenceState & { readonly selection?: LiveJson }>();
  const { username } = useCurrentUser();
  const steps = useHere(here, (state) => state.steps);
  useEffect(() => {
    publish({ selection: { steps: steps.slice(-MOST_SHOWN) } });
  }, [publish, steps]);
  return useMemo(
    () => others.filter((other) => other.person.username !== username || other.person.agent !== undefined).map((other) => ({ id: other.connection, person: other.person, steps: marksOf(other.state?.selection) })),
    [others, username],
  );
}
