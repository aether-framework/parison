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
 * The problems the server lists for a project and its documents, as the person sees them, and the hook views read
 * them with.
 *
 * @packageDocumentation
 */

import { useCallback, useSyncExternalStore } from "react";

import type { ProblemSeverity } from "../contracts/problems.ts";
import { useScopeProject } from "../contributions/extensions.ts";
import { useHostBridge } from "../host/bridge-helpers.ts";

/**
 * A fix a check offers next to a listed problem.
 *
 * @category Problems
 */
export interface ListedProblemFix {
  /** What the fix does, written for people. */
  readonly title: string;
  /** The id of the action that applies it, `<module>.<name>`. */
  readonly action: string;
  /** The action's input, as JSON; `null` when the server could not write it. */
  readonly input: unknown;
}

/**
 * One problem the server lists: something wrong in a document, found by the core or by a module's check.
 *
 * @remarks
 * A problem only ever lies in a document the person may read. A reference to a document the person may not see reads
 * exactly like a reference to one that does not exist: the message never names it.
 *
 * @category Problems
 */
export interface ListedProblem {
  /** `core` for problems the core finds, such as broken references; otherwise the check that found it. */
  readonly source: string;
  /** What kind of problem it is; stable for its source, such as `missing-target`. */
  readonly code: string;
  /** How grave it is. */
  readonly severity: ProblemSeverity;
  /** What is wrong, written for people: in the language the person chose when the check translated it. */
  readonly message: string;
  /** The document the problem lies in. */
  readonly documentId: string;
  /** That document's name. */
  readonly documentName: string;
  /** The part of the document it lies in, or `null` for content outside parts. */
  readonly part: string | null;
  /** Where in the document or part, such as `/lines/2`; `/` for the document as a whole. */
  readonly path: string;
  /** The fixes on offer; empty for none. */
  readonly fixes: readonly ListedProblemFix[];
  /** The version of the document the check looked at. */
  readonly documentVersion: number;
  /** When its check ran, as an ISO 8601 instant; `null` for problems computed as they are asked for. */
  readonly computedAt: string | null;
}

/**
 * What is known of the problems of a project or of one document.
 *
 * @remarks
 * `loading` until the first answer, `ready` with the server's list, `failed` when it could not be read (the last
 * list read stays), `off` on a host that lists no problems. `checking` says a check has not yet seen the latest
 * stored state: the list may still change, and the host reads it again by itself until it settles.
 *
 * @category Problems
 */
export interface ProblemListing {
  /** Whether the list is known. */
  readonly status: "loading" | "ready" | "failed" | "off";
  /** The problems, ordered by document name, then by source and the order their check reported them. */
  readonly problems: readonly ListedProblem[];
  /** Whether a check has not yet seen the latest stored state, so the list may change shortly. */
  readonly checking: boolean;
}

/**
 * The host's side of the problem lists: what {@link useProblems} reads.
 *
 * @remarks
 * A list is read when its first subscriber comes and again whenever a document of the project is stored, while the
 * list is followed. Each answer replaces the list whole: a problem the server no longer lists, as one of a document
 * the person lost access to, is gone at once.
 *
 * @category Problems
 */
export interface HostProblems {
  /**
   * Returns what is known of a list; the same object until it changes.
   *
   * @param projectId - the project
   * @param documentId - one document, or `null` for the whole project
   * @returns the listing
   */
  state(projectId: string, documentId: string | null): ProblemListing;
  /**
   * Follows a list, reading it if nothing is known yet.
   *
   * @param projectId - the project
   * @param documentId - one document, or `null` for the whole project
   * @param listener - called whenever the listing changes
   * @returns a function that stops following
   */
  subscribe(projectId: string, documentId: string | null, listener: () => void): () => void;
  /**
   * Reads a list again, and the project's list with it.
   *
   * @param projectId - the project
   * @param documentId - one document, or `null` for the whole project
   */
  refresh(projectId: string, documentId: string | null): void;
}

/** What a host without problem lists answers. */
const OFF: ProblemListing = Object.freeze({ status: "off", problems: Object.freeze([]) as readonly ListedProblem[], checking: false });

/**
 * Follows the problems of one document, or of the whole project, as the person sees them.
 *
 * @remarks
 * The list follows the server: after the document is stored, the checks run and the list changes without the view
 * asking. A view marks the places of its document's problems by their `path`; the shell shows the same problems in
 * the document's header and in the project's view of what needs attention, so a view never has to list them itself.
 *
 * @example
 * ```tsx
 * function Line({ documentId, index }: { documentId: string; index: number }) {
 *   const { problems } = useProblems(documentId);
 *   const here = problems.filter((problem) => problem.path.startsWith(`/lines/${index}`));
 *   return here.length === 0 ? null : <span role="img" aria-label={here[0].message}>!</span>;
 * }
 * ```
 *
 * @param documentId - the document, or `null` for every document of the project
 * @returns what is known; status `off` on a host that lists no problems
 * @throws Error if called outside the host's provider, or outside a view, place or project
 * @category Problems
 */
export function useProblems(documentId: string | null): ProblemListing {
  const bridge = useHostBridge("useProblems");
  const projectId = useScopeProject("useProblems");
  const host = typeof bridge.problems === "function" ? bridge.problems() : null;
  const subscribe = useCallback(
    (listener: () => void) => (host === null ? () => undefined : host.subscribe(projectId, documentId, listener)),
    [host, projectId, documentId],
  );
  const read = useCallback(() => (host === null ? OFF : host.state(projectId, documentId)), [host, projectId, documentId]);
  return useSyncExternalStore(subscribe, read, read);
}
