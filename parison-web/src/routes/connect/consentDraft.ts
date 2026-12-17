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
 * Keeps what a person chose on the consent page for one sign-in, so the choices survive leaving the page: a
 * confirmation of who they are through an external sign-in provider, or a reload.
 *
 * @remarks
 * The choices live in the browser session, one entry per sign-in, keyed by the sign-in's `state`, so two sign-ins in
 * the same tab never mix. An entry older than an hour is stale (the sign-in it belongs to has ended long before) and
 * is dropped when any entry is read; allowing or refusing drops the entry at once. Nothing secret is kept: the agent's
 * name, how it appears, its mode and where it may work.
 *
 * @packageDocumentation
 */

import type { AgentMode, ConnectionGrant } from "@/api/agents";

/** The prefix of the session entries, followed by the sign-in's `state`. */
const PREFIX = "parison.consent.draft.";

/** How long kept choices stay usable: an hour. */
export const DRAFT_LIFETIME_MS = 60 * 60 * 1000;

/** What a person chose on the consent page. */
export interface ConsentChoices {
  /** The agent's name as typed, untrimmed. */
  readonly name: string;
  /** Whether it appears as its own participant. */
  readonly ownParticipant: boolean;
  /** How its changes land. */
  readonly mode: AgentMode;
  /** Where it may work. */
  readonly grant: ConnectionGrant;
}

/** A session entry: the choices and when they were kept. */
interface Entry {
  /** The choices. */
  readonly choices: ConsentChoices;
  /** When they were kept, in milliseconds since the epoch. */
  readonly savedAt: number;
}

/** The part of the browser's storage the drafts use; `null` where the browser offers none. */
export type DraftStorage = Pick<Storage, "getItem" | "setItem" | "removeItem" | "key" | "length"> | null;

/**
 * Returns the browser session's storage, or `null` where it is blocked.
 *
 * @returns the storage
 */
export function sessionDrafts(): DraftStorage {
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

/**
 * Tells whether a parsed entry has the shape the page wrote.
 *
 * @param value - the parsed entry
 * @returns `true` when it can be used
 */
function isEntry(value: unknown): value is Entry {
  if (typeof value !== "object" || value === null) {
    return false;
  }
  const entry = value as Partial<Entry>;
  const choices = entry.choices as Partial<ConsentChoices> | undefined;
  return typeof entry.savedAt === "number" && choices !== undefined && typeof choices.name === "string"
    && typeof choices.ownParticipant === "boolean" && typeof choices.mode === "string"
    && typeof choices.grant === "object" && choices.grant !== null && Array.isArray(choices.grant.projects);
}

/**
 * Reads the choices kept for a sign-in, and drops every stale entry on the way.
 *
 * @example
 * ```ts
 * const kept = readConsentDraft(sessionDrafts(), request.state); // null, or the choices made before a provider trip
 * ```
 *
 * @param storage - the session storage
 * @param state - the sign-in's `state`
 * @param now - the current time in milliseconds
 * @returns the choices, or `null` when none are kept, they are stale or unreadable
 */
export function readConsentDraft(storage: DraftStorage, state: string, now: number = Date.now()): ConsentChoices | null {
  if (storage === null || state === "") {
    return null;
  }
  let found: ConsentChoices | null = null;
  try {
    const keys: string[] = [];
    for (let index = 0; index < storage.length; index++) {
      const key = storage.key(index);
      if (key?.startsWith(PREFIX) === true) {
        keys.push(key);
      }
    }
    for (const key of keys) {
      let entry: unknown = null;
      try {
        entry = JSON.parse(storage.getItem(key) ?? "null") as unknown;
      } catch {
        entry = null;
      }
      if (!isEntry(entry) || now - entry.savedAt > DRAFT_LIFETIME_MS || entry.savedAt > now + DRAFT_LIFETIME_MS) {
        storage.removeItem(key);
      } else if (key === PREFIX + state) {
        found = entry.choices;
      }
    }
  } catch {
    return null;
  }
  return found;
}

/**
 * Keeps the choices for a sign-in.
 *
 * @param storage - the session storage
 * @param state - the sign-in's `state`
 * @param choices - the choices
 * @param now - the current time in milliseconds
 */
export function keepConsentDraft(storage: DraftStorage, state: string, choices: ConsentChoices, now: number = Date.now()): void {
  if (storage === null || state === "") {
    return;
  }
  try {
    storage.setItem(PREFIX + state, JSON.stringify({ choices, savedAt: now } satisfies Entry));
  } catch {
    // A full or blocked storage keeps nothing; the page still works, only a trip to a provider starts over.
  }
}

/**
 * Drops the choices kept for a sign-in, once it is answered.
 *
 * @param storage - the session storage
 * @param state - the sign-in's `state`
 */
export function forgetConsentDraft(storage: DraftStorage, state: string): void {
  try {
    storage?.removeItem(PREFIX + state);
  } catch {
    // Nothing was kept, so nothing stays behind.
  }
}
