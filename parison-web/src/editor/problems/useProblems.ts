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
 * The hooks the shell's views of problems read: a list, and the problems counted per document.
 *
 * @packageDocumentation
 */

import type { ListedProblem, ProblemListing, ProblemSeverity } from "@parison/module-sdk";
import { useCallback, useMemo, useSyncExternalStore } from "react";

import { problemLists } from "@/modules/runtime/runtime";

/** How many problems of each severity. */
export interface SeverityCounts {
  /** The errors. */
  readonly error: number;
  /** The warnings. */
  readonly warning: number;
  /** The notes. */
  readonly info: number;
}

/** No problems. */
export const NO_PROBLEMS: SeverityCounts = Object.freeze({ error: 0, warning: 0, info: 0 });

/**
 * Follows the problems of one document, or of the whole project, while the component is mounted.
 *
 * @param projectId - the project
 * @param documentId - the document, or `null` for every document of the project
 * @returns what is known
 */
export function useProblemList(projectId: string, documentId: string | null): ProblemListing {
  const lists = problemLists();
  const subscribe = useCallback((listener: () => void) => lists.subscribe(projectId, documentId, listener), [lists, projectId, documentId]);
  const read = useCallback(() => lists.state(projectId, documentId), [lists, projectId, documentId]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Counts problems by severity.
 *
 * @param problems - the problems
 * @returns the counts
 */
export function countProblems(problems: readonly ListedProblem[]): SeverityCounts {
  const counts: Record<ProblemSeverity, number> = { error: 0, warning: 0, info: 0 };
  for (const problem of problems) {
    counts[problem.severity] += 1;
  }
  return counts;
}

/**
 * Returns the gravest severity that occurs.
 *
 * @param counts - the counts
 * @returns the severity, or `null` without problems
 */
export function worstSeverity(counts: SeverityCounts): ProblemSeverity | null {
  return counts.error > 0 ? "error" : counts.warning > 0 ? "warning" : counts.info > 0 ? "info" : null;
}

/**
 * Groups problems by document, keeping the server's order of documents and of problems within each.
 *
 * @param problems - the problems
 * @returns one group per document
 */
export function groupByDocument(problems: readonly ListedProblem[]): readonly { readonly documentId: string; readonly documentName: string; readonly problems: readonly ListedProblem[] }[] {
  const groups = new Map<string, { documentId: string; documentName: string; problems: ListedProblem[] }>();
  for (const problem of problems) {
    let group = groups.get(problem.documentId);
    if (group === undefined) {
      group = { documentId: problem.documentId, documentName: problem.documentName, problems: [] };
      groups.set(problem.documentId, group);
    }
    group.problems.push(problem);
  }
  return [...groups.values()];
}

/**
 * Follows the project's problems and counts them per document, for the marks beside the documents.
 *
 * @param projectId - the project
 * @returns the counts per document id, and the project's counts
 */
export function useProblemCounts(projectId: string): { readonly byDocument: ReadonlyMap<string, SeverityCounts>; readonly total: SeverityCounts } {
  const listing = useProblemList(projectId, null);
  return useMemo(() => {
    const byDocument = new Map<string, SeverityCounts>();
    for (const group of groupByDocument(listing.problems)) {
      byDocument.set(group.documentId, countProblems(group.problems));
    }
    return { byDocument, total: countProblems(listing.problems) };
  }, [listing.problems]);
}
