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
 * The pieces every view of problems is made of: the severity's mark and word, the list of a document's problems, the
 * project's list grouped by document, and the mark beside a document in the explorer.
 *
 * @packageDocumentation
 */

import { parseHistoryPath, type ListedProblem, type ProblemSeverity } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { Info, OctagonX, TriangleAlert, type LucideIcon } from "lucide-react";
import { useId, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { useNamesById } from "@/editor/explorer/DocumentName";
import { findDocument } from "@/modules/runtime/runtime";

import { countProblems, groupByDocument, worstSeverity, type SeverityCounts } from "./useProblems";

/** The icon and colors of each severity: an error in the problem hue, a warning in the outdated hue, a note quiet. */
export const SEVERITY_LOOK: Readonly<Record<ProblemSeverity, { readonly icon: LucideIcon; readonly text: string }>> = {
  error: { icon: OctagonX, text: "text-state-problem-text" },
  warning: { icon: TriangleAlert, text: "text-state-outdated-text" },
  info: { icon: Info, text: "text-muted-foreground" },
};

/**
 * Says in words how many problems of each severity there are, gravest first, such as "1 error, 2 warnings".
 *
 * @param t - the translation function
 * @param counts - the counts
 * @returns the summary
 */
export function summarizeCounts(t: (key: string, values: Record<string, unknown>) => string, counts: SeverityCounts): string {
  const parts: string[] = [];
  if (counts.error > 0) {
    parts.push(t("attention.errors", { count: counts.error }));
  }
  if (counts.warning > 0) {
    parts.push(t("attention.warnings", { count: counts.warning }));
  }
  if (counts.info > 0) {
    parts.push(t("attention.notes", { count: counts.info }));
  }
  return parts.join(", ");
}

/**
 * Names where in its document a problem lies, in the document type's own words, when the document is open in this
 * tab and its type names places.
 *
 * @param problem - the problem
 * @returns the place's name, or `null` when it cannot be named for people
 */
function placeOf(problem: ListedProblem): string | null {
  if (problem.path === "/" || problem.path === "") {
    return null;
  }
  try {
    return findDocument(problem.documentId)?.describePlace?.(parseHistoryPath(problem.path)) ?? null;
  } catch {
    return null;
  }
}

/**
 * One problem: its severity as icon, word and color, what is wrong, and where in the document, when that can be said.
 *
 * @param props - the problem
 * @returns the row
 */
function ProblemRow({ problem }: { readonly problem: ListedProblem }): ReactElement {
  const { t } = useTranslation();
  const look = SEVERITY_LOOK[problem.severity];
  const Icon = look.icon;
  const place = placeOf(problem);
  return (
    <li className="flex gap-2.5 py-1.5">
      <Icon aria-hidden className={cn("mt-0.5 size-4 shrink-0", look.text)} />
      <div className="flex min-w-0 flex-col gap-0.5">
        <p className="text-ui text-pretty text-foreground">
          <span className={cn("me-1.5 font-medium", look.text)}>{t(`attention.severity.${problem.severity}`)}</span>
          {problem.message}
        </p>
        {place === null ? null : <p className="truncate text-caption text-muted-foreground">{t("attention.at", { place })}</p>}
      </div>
    </li>
  );
}

/**
 * The problems of one document, in the server's order.
 *
 * @param props - the problems
 * @returns the list
 */
export function DocumentProblemRows({ problems }: { readonly problems: readonly ListedProblem[] }): ReactElement {
  return (
    <ul className="flex flex-col">
      {problems.map((problem, index) => (
        <ProblemRow key={`${problem.source}:${problem.code}:${problem.path}:${String(index)}`} problem={problem} />
      ))}
    </ul>
  );
}

/**
 * The project's problems, one section per document: the document's name, leading to it, with how many problems it
 * has, then its problems.
 *
 * @param props - the project and its problems
 * @returns the sections
 */
export function ProjectProblemGroups({ projectId, problems }: { readonly projectId: string; readonly problems: readonly ListedProblem[] }): ReactElement {
  const groups = groupByDocument(problems);
  const nameOf = useNamesById(projectId);
  return (
    <div className="flex flex-col gap-5">
      {groups.map((group) => (
        <ProblemGroup key={group.documentId} projectId={projectId} documentId={group.documentId} documentName={nameOf(group.documentId, group.documentName)} problems={group.problems} />
      ))}
    </div>
  );
}

/**
 * One document's section of the project's problems.
 *
 * @param props - the project, the document and its problems
 * @returns the section
 */
function ProblemGroup({
  projectId,
  documentId,
  documentName,
  problems,
}: {
  readonly projectId: string;
  readonly documentId: string;
  readonly documentName: string;
  readonly problems: readonly ListedProblem[];
}): ReactElement {
  const { t } = useTranslation();
  const headingId = useId();
  const counts = countProblems(problems);
  return (
    <section aria-labelledby={headingId} className="flex flex-col gap-1">
      <h2 id={headingId} className="flex flex-wrap items-baseline gap-x-3 gap-y-0.5">
        <Link
          to={`/projects/${projectId}/documents/${encodeURIComponent(documentId)}`}
          title={t("attention.open", { document: documentName })}
          className="rounded-[4px] text-ui font-semibold text-foreground underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
        >
          {documentName}
        </Link>
        <span className="text-caption text-muted-foreground">{summarizeCounts(t, counts)}</span>
      </h2>
      <DocumentProblemRows problems={problems} />
    </section>
  );
}

/**
 * The mark beside a document in the explorer while something in it needs attention: the gravest severity's icon in
 * its color, named in full for assistive technology and on hover. Notes alone stay unmarked; they ask nothing urgent.
 *
 * @param props - the document's counts
 * @returns the mark, or nothing
 */
export function ProblemMark({ counts }: { readonly counts: SeverityCounts | undefined }): ReactElement | null {
  const { t } = useTranslation();
  if (counts === undefined) {
    return null;
  }
  const worst = worstSeverity({ ...counts, info: 0 });
  if (worst === null) {
    return null;
  }
  const look = SEVERITY_LOOK[worst];
  const Icon = look.icon;
  const label = t("attention.mark", { summary: summarizeCounts(t, counts) });
  return (
    <span role="img" aria-label={label} title={label} className="inline-flex size-4 shrink-0 items-center justify-center">
      <Icon aria-hidden className={cn("size-3.5", look.text)} />
    </span>
  );
}
