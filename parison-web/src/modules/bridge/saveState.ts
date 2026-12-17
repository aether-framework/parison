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
 * How the document header shows where saving stands, and how a document's tab marks it.
 *
 * @packageDocumentation
 */

import type { SaveState } from "@parison/module-sdk";

/**
 * The look of a save state, each with one meaning:
 *
 * - `calm`: all is on the server; the normal state, and the quietest.
 * - `busy`: a save is under way; nothing to do.
 * - `unsaved`: changes wait for the next save, in the progress hue.
 * - `offline`: the browser has no connection; changes are kept in this browser, in the attention hue.
 * - `attention`: the person has to look or decide, in the attention hue.
 * - `problem`: the changes did not reach the server, or the document cannot be served, in the problem hue.
 * - `muted`: the document cannot be changed here, and that asks nothing of anyone.
 */
export type SaveTone = "calm" | "busy" | "unsaved" | "offline" | "attention" | "problem" | "muted";

/**
 * How the header shows one save state.
 */
export interface SaveDisplay {
  /** The key of the short label under `save.`. */
  readonly label: string;
  /** The key of the longer explanation under `save.`, or `null` when the state brings its own message. */
  readonly hint: string | null;
  /** The server's or the store's own message, shown as the explanation when there is one. */
  readonly message: string | null;
  /** The look. */
  readonly tone: SaveTone;
  /** Whether the header offers a reload, because only a reload lets the user keep editing. */
  readonly reload: boolean;
  /** Whether the header offers to save again now, because the last save failed. */
  readonly retry: boolean;
}

/**
 * What the shell knows about the browser besides the store's state.
 */
export interface SaveContext {
  /** Whether the browser reports that it has no network connection. */
  readonly offline: boolean;
}

/** The context while the browser is online. */
const ONLINE: SaveContext = { offline: false };

/**
 * Builds a display.
 *
 * @param label - the label key
 * @param hint - the explanation key, or `null`
 * @param tone - the look
 * @param extra - the message, the reload and the retry, where they differ from none
 * @returns the display
 */
function display(
  label: string,
  hint: string | null,
  tone: SaveTone,
  extra: { message?: string | null; reload?: boolean; retry?: boolean } = {},
): SaveDisplay {
  return { label, hint, message: extra.message ?? null, tone, reload: extra.reload ?? false, retry: extra.retry ?? false };
}

/**
 * Maps a save state to what the header shows.
 *
 * @remarks
 * A failed save is a problem, never a quiet gray: it says "Not saved" in the problem hue, explains why with the
 * store's message, and offers to save again at once, also while the store retries by itself. While the browser is
 * offline, every state that could still change the document reads "Offline", since that is what keeps the changes
 * from the server; read-only states and a pending review keep their own word, because going online does not change
 * them.
 *
 * A status or read-only reason this shell does not know, from a newer SDK, is shown as the contract asks: an unknown
 * status like `saving`, an unknown reason like `moduleUnavailable`.
 *
 * @example
 * ```ts
 * saveDisplay({ status: "failed", message: "Server down", retryable: true });
 * // { label: "failed", hint: null, message: "Server down", tone: "problem", reload: false, retry: true }
 * saveDisplay({ status: "pending" }, { offline: true });
 * // { label: "offline", hint: "offlineHint", message: null, tone: "offline", reload: false, retry: false }
 * ```
 *
 * @param state - the store's save state
 * @param context - what the shell knows about the browser; online when absent
 * @returns the display
 */
export function saveDisplay(state: SaveState, context: SaveContext = ONLINE): SaveDisplay {
  const editable = state.status !== "readOnly" && state.status !== "review" && state.status !== "signedOut";
  if (context.offline && editable) {
    return display("offline", "offlineHint", "offline");
  }
  switch (state.status) {
    case "saved":
      return display("saved", "savedHint", "calm");
    case "pending":
      return display("pending", "pendingHint", "unsaved");
    case "review":
      return display("review", "reviewHint", "attention");
    case "failed":
      return display("failed", state.retryable ? "failedRetryingHint" : "failedHint", "problem", { message: state.message, retry: true });
    case "signedOut":
      return display("signedOut", "signedOutHint", "attention");
    case "readOnly":
      switch (state.reason) {
        case "role":
          return display("readOnly", "roleHint", "muted");
        case "moduleUpdated":
          return display("moduleUpdated", "moduleUpdatedHint", "attention", { reload: true });
        case "gone":
          return display("gone", "goneHint", "attention");
        case "otherTab":
          return display("otherTab", "otherTabHint", "muted");
        default:
          return display("moduleUnavailable", "moduleUnavailableHint", "problem", { message: state.message });
      }
    default:
      return display("saving", "savingHint", "busy");
  }
}

/**
 * The mark a document's tab carries.
 *
 * - `problem`: the last save failed; a red dot.
 * - `unsaved`: changes wait for a save; the unsaved dot.
 * - `null`: nothing to mark.
 */
export type TabMark = "problem" | "unsaved" | null;

/**
 * Tells which mark a document's tab carries, so the tab and the header never disagree about a failed save.
 *
 * @example
 * ```ts
 * tabMark({ status: "failed", message: "Server down", retryable: true }, true); // "problem"
 * tabMark({ status: "pending" }, true); // "unsaved"
 * ```
 *
 * @param state - the store's save state
 * @param dirty - whether the store holds changes the server does not have
 * @returns the mark
 */
export function tabMark(state: SaveState, dirty: boolean): TabMark {
  if (state.status === "failed") {
    return "problem";
  }
  return dirty ? "unsaved" : null;
}
