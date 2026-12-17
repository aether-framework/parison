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
 * The problems of a document in its header: how many, and the list of them.
 *
 * @packageDocumentation
 */

import { cn, Popover } from "@parison/ui";
import { useEffect, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { problemLists } from "@/modules/runtime/runtime";

import { DocumentProblemRows, SEVERITY_LOOK, summarizeCounts } from "./ProblemList";
import { countProblems, useProblemList, worstSeverity } from "./useProblems";

/**
 * What needs attention in a document, in its header: the count reads like a state, the gravest severity's icon, a
 * word and its color, and opens the list of the problems with where each lies.
 *
 * @remarks
 * The list follows the document: whenever its version moves, by a save here or someone else's, the checks run on the
 * server and the list is read again until they settled. Nothing shows while nothing needs attention.
 *
 * @param props - the project, the document and the document's version as the editor knows it
 * @returns the count and its list, or nothing
 */
export function DocumentProblems({ projectId, documentId, version }: { readonly projectId: string; readonly documentId: string; readonly version: number }): ReactElement | null {
  const { t } = useTranslation();
  const listing = useProblemList(projectId, documentId);
  const [open, setOpen] = useState(false);
  const seen = useRef<{ readonly documentId: string; readonly version: number } | null>(null);
  useEffect(() => {
    const last = seen.current;
    seen.current = { documentId, version };
    // A version that moved past the one seen first means a store: someone else's save is told by nothing else here.
    if (last !== null && last.documentId === documentId && version > last.version) {
      problemLists().stored(projectId, documentId);
    }
  }, [projectId, documentId, version]);
  const counts = countProblems(listing.problems);
  const worst = worstSeverity(counts);
  if (worst === null) {
    return null;
  }
  const look = SEVERITY_LOOK[worst];
  const Icon = look.icon;
  const label = t("attention.count", { count: listing.problems.length });
  return (
    <Popover.Root open={open} onOpenChange={setOpen}>
      <Popover.Trigger
        title={summarizeCounts(t, counts)}
        className={cn(
          "inline-flex h-7 shrink-0 items-center gap-1.5 rounded-[7px] px-1.5 text-caption font-medium outline-none hover:bg-glass-hover",
          "focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-hover",
          look.text,
        )}
      >
        <Icon aria-hidden className="size-3.5 shrink-0" />
        <span>{label}</span>
      </Popover.Trigger>
      <Popover.Content align="end" className="w-[28rem] max-w-[calc(100vw-2rem)]" aria-label={t("attention.header.title")}>
        <div className="flex flex-col gap-3">
          <div className="flex flex-col gap-1">
            <h2 className="text-ui font-semibold text-balance">{t("attention.header.title")}</h2>
            <p className="text-caption text-pretty text-muted-foreground">{listing.checking ? t("attention.checking") : t("attention.header.text")}</p>
          </div>
          <div className="max-h-[min(24rem,60vh)] overflow-auto pe-1">
            <DocumentProblemRows problems={listing.problems} />
          </div>
          <div className="border-t border-border/70 pt-2">
            <Link
              to={`/projects/${projectId}/problems`}
              onClick={() => setOpen(false)}
              className="rounded-[4px] text-caption text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
            >
              {t("attention.header.showAll")}
            </Link>
          </div>
        </div>
      </Popover.Content>
    </Popover.Root>
  );
}
