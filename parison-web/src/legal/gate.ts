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
 * The agreement step: when the server refuses a call because the signed-in person has documents to agree to, the app
 * asks for that agreement before anything else goes on.
 *
 * @remarks
 * The step is driven by what the server says, never by a guess: a refused call only makes the store ask which
 * documents are pending, and the step shows only when that list is not empty. Changes the refused calls carried are
 * kept by their stores and go out again once the person agreed, because every resource is reloaded then.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";

import { ApiError, setLegalAgreementHandler } from "@/api/client";
import { acceptAgreements, getPendingAgreements, type PendingAgreement } from "@/api/legal";
import { invalidate, whenResourcesClear } from "@/data/resource";
import i18n from "@/i18n/i18n";
import { continueWhenLetThrough } from "@/modules/runtime/runtime";
import { LEGAL_STALE_TYPE } from "@parison/module-sdk/host";

/** Where the agreement step stands. */
export type LegalGateState =
  | {
      /** Nothing to agree to, as far as the app knows. */
      status: "idle";
    }
  | {
      /** A call was refused; the app asks which documents are pending. */
      status: "checking";
    }
  | {
      /** The person is asked to agree. */
      status: "asking";
      /** The documents to agree to, with the texts shown. */
      pending: readonly PendingAgreement[];
      /** Whether a text changed while the person read it, so the new one is shown with a note. */
      changed: boolean;
      /** The slugs of the documents whose text is new since the person last saw them; empty unless `changed`. */
      renewed: readonly string[];
      /** Whether the agreement is on its way. */
      sending: boolean;
      /** Why the last attempt failed, if it did for another reason than a changed text. */
      error: unknown;
    }
  | {
      /** The pending documents could not be loaded. */
      status: "failed";
      /** Why. */
      error: unknown;
      /** Whether they are being loaded again; the step stays meanwhile, so the app beneath is never bare. */
      retrying: boolean;
    };

/**
 * The shortest time between two continuations after the server named nothing to agree to. A server that goes on
 * refusing while it names nothing would otherwise be asked for everything again without a pause.
 */
export const CONTINUE_PAUSE_MS = 10_000;

/** The step at rest. */
const IDLE: LegalGateState = { status: "idle" };

let state: LegalGateState = IDLE;
// How often the server let the person through again, for what loads itself outside the resource cache.
let passes = 0;
const listeners = new Set<() => void>();
// Counts every change of course, so an answer that arrives after a reset or a newer request is dropped.
let generation = 0;
// When the app last went on because nothing was pending, and the timer of the next time when that was too recent.
let continuedAt = Number.NEGATIVE_INFINITY;
let continueTimer: ReturnType<typeof setTimeout> | null = null;

/**
 * Gives up the next time the app would go on by itself. Every step that waits for the person does so: what the timer
 * was started for is settled then, and only the person's answer may close the step.
 */
function stayHere(): void {
  if (continueTimer !== null) clearTimeout(continueTimer);
  continueTimer = null;
}

/**
 * Sets the state and tells the listeners.
 *
 * @param next - the new state
 */
function set(next: LegalGateState): void {
  state = next;
  for (const listener of listeners) listener();
}

/**
 * Goes on once nothing is left to agree to: the step comes to rest, every resource the refused calls wanted is loaded
 * again, and open documents save what they kept back, without the window having to regain focus.
 */
function letThrough(): void {
  stayHere();
  passes++;
  set(IDLE);
  invalidate("");
  continueWhenLetThrough();
}

/**
 * Goes on after a call was refused although nothing is pending, because the person agreed in another tab or the
 * document was switched off meanwhile: at once, or after a pause when it happened just before.
 */
function nothingPending(): void {
  set(IDLE);
  if (continueTimer !== null) return;
  const now = Date.now();
  const wait = Math.max(0, Math.min(CONTINUE_PAUSE_MS, continuedAt + CONTINUE_PAUSE_MS - now));
  continuedAt = now + wait;
  if (wait === 0) {
    letThrough();
    return;
  }
  continueTimer = setTimeout(letThrough, wait);
}

/**
 * Loads the pending documents and asks for them, or goes on when there are none.
 *
 * @param changed - whether the person is shown the step again because a text changed
 * @param seen - the documents the person was shown before, to tell which texts are new
 * @returns once loaded
 */
async function load(changed: boolean, seen: readonly PendingAgreement[] = []): Promise<void> {
  const mine = ++generation;
  try {
    const pending = await getPendingAgreements(i18n.language);
    if (mine !== generation) return;
    const renewed = changed
      ? pending.filter((one) => !seen.some((old) => old.slug === one.slug && old.label === one.label && old.sha256 === one.sha256)).map((one) => one.slug)
      : [];
    if (pending.length === 0) {
      nothingPending();
      return;
    }
    stayHere();
    set({ status: "asking", pending, changed, renewed, sending: false, error: undefined });
  } catch (error) {
    if (mine !== generation) return;
    stayHere();
    set({ status: "failed", error, retrying: false });
  }
}

/**
 * Takes the signal of a refused call: asks which documents are pending, unless the step already does or shows.
 */
export function legalAgreementRequired(): void {
  if (state.status !== "idle") return;
  set({ status: "checking" });
  void load(false);
}

/**
 * Loads the pending documents again after a failure.
 */
export function retryLegalGate(): void {
  if (state.status === "failed") {
    if (state.retrying) return;
    set({ ...state, retrying: true });
  } else {
    set({ status: "checking" });
  }
  void load(false);
}

/**
 * Agrees to the documents shown, with the hashes of the texts shown. A text that changed in the meantime refuses the
 * whole agreement; the new texts are then shown with a note and nothing counts as agreed.
 *
 * @returns once answered
 */
export async function acceptShown(): Promise<void> {
  if (state.status !== "asking" || state.sending) return;
  const shown = state;
  const mine = ++generation;
  set({ ...shown, sending: true, error: undefined });
  try {
    await acceptAgreements(shown.pending.map(({ slug, label, sha256 }) => ({ slug, label, sha256 })));
    if (mine !== generation) return;
    letThrough();
  } catch (error) {
    if (mine !== generation) return;
    if (error instanceof ApiError && error.status === 409 && error.type === LEGAL_STALE_TYPE) {
      await load(true, shown.pending);
      return;
    }
    set({ ...shown, sending: false, error });
  }
}

/**
 * Brings the step to rest, as after signing out.
 */
export function resetLegalGate(): void {
  generation++;
  stayHere();
  continuedAt = Number.NEGATIVE_INFINITY;
  set(IDLE);
}

/**
 * Subscribes to the step.
 *
 * @param listener - called on every change
 * @returns the unsubscribe function
 */
function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/**
 * Reads the step's state.
 *
 * @returns the state
 */
export function legalGateState(): LegalGateState {
  return state;
}

/**
 * Counts how often the server let the person through again after refusing a call for a missing agreement. A component
 * that loads something outside the resource cache loads it again when the number changes.
 *
 * @returns the number since the page opened
 */
export function useLetThroughCount(): number {
  return useSyncExternalStore(subscribe, letThroughCount, letThroughCount);
}

/**
 * Reads how often the server let the person through again.
 *
 * @returns the number since the page opened
 */
function letThroughCount(): number {
  return passes;
}

/**
 * Follows the step's state.
 *
 * @returns the state
 */
export function useLegalGate(): LegalGateState {
  return useSyncExternalStore(subscribe, legalGateState, legalGateState);
}

setLegalAgreementHandler(legalAgreementRequired);
// The step belongs to the person who was refused: when the cache of the person empties, on a 401, a sign-out or
// another person signing in, the step rests, and the next refusal asks again for the next person.
whenResourcesClear(resetLegalGate);
