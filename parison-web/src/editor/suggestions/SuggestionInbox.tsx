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
 * The project's place for suggestions: everything agents want to change in it, waiting for someone's decision.
 *
 * @packageDocumentation
 */

import { Button, Loading, useDescribeError } from "@parison/ui";
import { History, Inbox, RotateCw } from "lucide-react";
import { useMemo, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useSearchParams } from "react-router";

import { hasRole } from "@/api/types";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { Empty, PlacePage, ReadOnlyNote, useProject } from "@/routes/project/places/parts";

import { groupInbox } from "./group";
import { SuggestionList, type SuggestionDecisions } from "./SuggestionList";
import { useDescribeContext, useSuggestionInbox } from "./useInbox";

/**
 * The project's suggestions: what each agent wants to change, run by run, and the person's decision on each.
 *
 * @remarks
 * The page answers "what do the agents want to change, and should I let them?". It leads with the agents and their
 * latest runs; every change says in plain words what it does and shows the value now and suggested. Accepting applies
 * a change exactly as suggested or not at all; a change that went out of date meanwhile is marked and can only be
 * cleared, and "Clear out-of-date" in the header clears all of them at once. People who may only read see the same
 * list without its choices.
 *
 * The list follows the server live: a suggestion an agent makes, or someone else decides, appears or leaves without a
 * reload. With `?document=<id>` it shows one document's suggestions, as the header of a document whose editor shows
 * them itself links here.
 *
 * @returns the page
 */
export function SuggestionInboxScreen(): ReactElement {
  const { t } = useTranslation();
  const project = useProject();
  const [search] = useSearchParams();
  const documentId = search.get("document");
  const { inbox, state } = useSuggestionInbox(project.id);
  const words = useDescribeContext(project.id);
  const describeError = useDescribeError();
  const [clearing, setClearing] = useState(false);
  const agents = useMemo(() => groupInbox(state.suggestions, documentId), [state.suggestions, documentId]);
  const stale = agents.reduce((sum, agent) => sum + agent.stale, 0);
  const mayDecide = hasRole(project.role, "EDITOR");
  const decisions = useMemo(
    (): SuggestionDecisions => ({
      accept: (suggestion) => inbox.accept(project.id, suggestion),
      reject: (id) => inbox.reject(project.id, id),
      acceptRun: (run) => inbox.acceptRun(project.id, run.callId),
      rejectRun: (run) => inbox.rejectRun(project.id, run.callId),
    }),
    [inbox, project.id],
  );
  const clear = (): void => {
    if (clearing) {
      return;
    }
    setClearing(true);
    inbox.clearStale(project.id).then(
      (count) => moduleRuntime().bridge.toast({ kind: "info", message: t("suggestions.cleared", { count }) }),
      (error: unknown) => moduleRuntime().bridge.toast({ kind: "error", message: t("suggestions.outcome.failed", { reason: describeError(error) }) }),
    ).finally(() => setClearing(false));
  };
  const documentName = documentId === null ? null : (words.documentName(documentId) ?? t("suggestions.change.aDocument"));

  return (
    <div data-suggestion-root="" className="contents">
      <PlacePage
        icon={Inbox}
        title={t("suggestions.title")}
        purpose={t("suggestions.purpose", { project: project.name })}
        action={
          mayDecide && stale > 0 ? (
            <Button variant="secondary" size="sm" title={t("suggestions.clearStaleHint")} aria-disabled={clearing || undefined} onClick={clear}>
              <History aria-hidden className="text-state-outdated-text" />
              {t("suggestions.clearStale", { count: stale })}
            </Button>
          ) : undefined
        }
      >
        {documentName === null ? null : (
          <p className="flex flex-wrap items-center gap-x-3 text-ui text-text-secondary">
            {t("suggestions.forDocument", { document: documentName })}
            <Link
              to={`/projects/${project.id}/suggestions`}
              className="rounded-[4px] text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
            >
              {t("suggestions.showAll")}
            </Link>
          </p>
        )}
        {mayDecide || agents.length === 0 ? null : <ReadOnlyNote>{t("suggestions.readOnly")}</ReadOnlyNote>}
        {state.status === "failed" ? (
          <div className="flex flex-wrap items-center gap-3">
            <p className="text-ui text-pretty text-state-problem-text">{t("suggestions.failed")}</p>
            <Button variant="tertiary" size="sm" onClick={() => inbox.refreshAll()}>
              <RotateCw aria-hidden />
              {t("suggestions.retry")}
            </Button>
          </div>
        ) : null}
        {state.status === "loading" ? <Loading /> : null}
        {state.status !== "loading" && agents.length === 0 ? (
          <Empty title={documentId === null ? t("suggestions.empty") : t("suggestions.emptyDocument")} hint={t("suggestions.emptyHint")} />
        ) : null}
        {agents.length === 0 ? null : (
          <SuggestionList projectId={project.id} agents={agents} words={words} decisions={decisions} mayDecide={mayDecide} />
        )}
      </PlacePage>
    </div>
  );
}
