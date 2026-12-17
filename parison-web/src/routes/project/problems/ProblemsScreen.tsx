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
 * The project's place for what needs attention: every problem the checks found in its documents.
 *
 * @packageDocumentation
 */

import { Button, Loading } from "@parison/ui";
import { CircleAlert, RotateCw } from "lucide-react";
import type { ReactElement } from "react";
import { useTranslation } from "react-i18next";

import { ProjectProblemGroups } from "@/editor/problems/ProblemList";
import { useProblemList } from "@/editor/problems/useProblems";
import { LiveText } from "@/modules/bridge/parts";
import { problemLists } from "@/modules/runtime/runtime";
import { Empty, PlacePage, useProject } from "@/routes/project/places/parts";

/**
 * What needs attention in the project: the problems of its documents, one section per document, each leading to it.
 *
 * @remarks
 * The page answers "what is wrong in our content, and where?". Each problem says its severity in an icon, a word and
 * a color, what is wrong in the words of the check that found it, and where in the document when the document's type
 * can say so. The list follows the server: after a document is stored, the checks run and the page changes without a
 * reload; while they run it says so. When the list cannot be read, the last one stays with a note and a way to read
 * it again.
 *
 * @returns the page
 */
export function ProblemsScreen(): ReactElement {
  const { t } = useTranslation();
  const project = useProject();
  const listing = useProblemList(project.id, null);
  return (
    <PlacePage icon={CircleAlert} title={t("attention.title")} purpose={t("attention.purpose", { project: project.name })}>
      <p className="text-caption text-muted-foreground empty:hidden" aria-hidden>
        {listing.checking ? t("attention.checking") : null}
      </p>
      <LiveText text={listing.checking ? t("attention.checking") : null} />
      {listing.status === "failed" ? (
        <div className="flex flex-wrap items-center gap-3">
          <p className="text-ui text-pretty text-state-problem-text">{t("attention.failed")}</p>
          <Button variant="tertiary" size="sm" onClick={() => problemLists().refresh(project.id, null)}>
            <RotateCw aria-hidden />
            {t("attention.retry")}
          </Button>
        </div>
      ) : null}
      {listing.status === "loading" ? <Loading /> : null}
      {listing.status !== "loading" && listing.problems.length === 0 ? <Empty title={t("attention.empty")} hint={t("attention.emptyHint")} /> : null}
      {listing.problems.length === 0 ? null : <ProjectProblemGroups projectId={project.id} problems={listing.problems} />}
    </PlacePage>
  );
}
