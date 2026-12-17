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
 * What the checks found in a conversation, each with the way to its part.
 *
 * @packageDocumentation
 */

import type { ListedProblem, ProblemListing, ProblemSeverity } from "@parison/module-sdk";
import { Button, cn } from "@parison/ui";
import { Info, OctagonX, TriangleAlert } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import { graphMessages } from "./messages.ts";

/** The icon and color of each severity: an error in the problem hue, a warning in the outdated hue, a note quiet. */
const LOOK: Readonly<Record<ProblemSeverity, { readonly icon: LucideIcon; readonly text: string }>> = {
  error: { icon: OctagonX, text: "text-state-problem-text" },
  warning: { icon: TriangleAlert, text: "text-state-outdated-text" },
  info: { icon: Info, text: "text-muted-foreground" },
};

/** The properties of {@link Checks}. */
export interface ChecksProps {
  /** What the checks found, as the host lists it. */
  readonly listing: ProblemListing;
  /** Finds the part a problem is about, or `undefined` when it is about none. */
  readonly partOf: (problem: ListedProblem) => string | undefined;
  /** Shows a part. */
  readonly onShow: (part: string) => void;
  /** More classes for the outer element. */
  readonly className?: string;
}

/**
 * Lists what the checks found in the conversation.
 *
 * @remarks
 * Each problem says its severity in icon, word and color, then what is wrong; one about a part offers to show it. While
 * a check has not seen the latest change, a quiet line says so. On a host without checks the panel is not there.
 *
 * @param props - the problems and how to show a part
 * @returns the panel, or `null` on a host without checks
 */
export function Checks({ listing, partOf, onShow, className }: ChecksProps): ReactElement | null {
  const t = graphMessages.useT();
  const heading = useId();
  if (listing.status === "off") return null;
  const state = listing.status === "loading" ? t("checks.loading") : listing.status === "failed" ? t("checks.failed") : listing.checking ? t("checks.checking") : null;
  return (
    <section aria-labelledby={heading} className={cn("flex min-h-0 flex-col gap-2 overflow-auto px-4 py-3", className)}>
      <h2 id={heading} className="text-ui font-semibold text-foreground">{t("checks.title")}</h2>
      <p role="status" className="text-caption text-text-secondary empty:hidden">{state}</p>
      {listing.status === "ready" && listing.problems.length === 0
        ? <p className="text-ui text-pretty text-text-secondary">{t("checks.none")}</p>
        : (
          <ul className="flex flex-col gap-1">
            {listing.problems.map((problem, index) => {
              const look = LOOK[problem.severity];
              const part = partOf(problem);
              return (
                <li key={`${problem.source}:${problem.code}:${problem.path}:${index}`} className="flex gap-2.5 py-1.5">
                  <look.icon aria-hidden className={cn("mt-0.5 size-4 shrink-0", look.text)} />
                  <div className="flex min-w-0 flex-col items-start gap-1">
                    <p className="text-ui text-pretty text-foreground">
                      <span className={cn("me-1.5 font-medium", look.text)}>{t(`checks.${problem.severity}`)}</span>
                      {problem.message}
                    </p>
                    {part === undefined ? null : <Button size="sm" variant="ghost" className="-ms-2" onClick={() => onShow(part)}>{t("checks.show")}</Button>}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
    </section>
  );
}
