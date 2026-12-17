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
 * The document in front of the editor: its header, the notices of its store, and its content.
 *
 * @packageDocumentation
 */

import { absoluteTime, Loading, PaneError, relativeTime } from "@parison/ui";
import { PackageX } from "lucide-react";
import { useEffect, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link, useParams } from "react-router";

import { ApiError } from "@/api/client";
import { getDocument, getDocuments, getModules, keys } from "@/api/parison";
import { hasRole } from "@/api/types";
import { PaneNotFound } from "@/components/PaneNotFound";
import { invalidate, useResource } from "@/data/resource";
import { useEditorProject, useForgetTab } from "@/editor/Editor";
import { sinceReference, useNow } from "@/editor/hooks";
import { ModuleMark, moduleNameOf } from "@/editor/explorer/ModuleMark";
import { typeTitle } from "@/editor/explorer/NewDocument";
import { DocumentPresence } from "@/editor/presence";
import { DocumentProblems } from "@/editor/problems/DocumentProblems";
import { moduleLooks } from "@/lib/modules";
import { useDocumentTitle } from "@/lib/title";
import { DocumentNotices, DocumentSuggestions, SaveIndicator } from "@/modules/view/DocumentStatus";
import { useOpenStore, useStoreSnapshot } from "@/modules/bridge/host";
import { ModuleDocumentView } from "@/modules/view/ModuleDocumentView";
import { useModuleSource } from "@/modules/bridge/notices";
import { PaneState } from "@/modules/bridge/parts";
import { documentTitle } from "@/lib/moduleNames";
import { useUser } from "@/session/session";

/** The id of the document's name in its header, which also names its content. */
const TITLE_ID = "document-title";

/** The problem types with which the server says a document's module cannot serve it. */
const UNAVAILABLE_TYPES: readonly string[] = [
  "urn:parison:problem:module-missing",
  "urn:parison:problem:migration-failed",
  "urn:parison:problem:data-version",
];

/**
 * The document in front: its header, the notices of its store, and its content.
 *
 * @remarks
 * The content is the module's own editor, loaded from the module and mounted in its error boundary, with the store
 * seeded from this screen's read of the document; a module without an editor shows the document's data. The header
 * says in which content area the document is, who changed it last, the suggestions agents left on it, and where
 * saving stands, with the document's
 * actions; its name is already on the tab and in the path bar, so the header names it only for assistive technology. How far the document is belongs to the module's view and to the explorer's marker, so the header
 * does not repeat it. Below it, notices ask for the user where the store needs them: another tab edits the document,
 * someone deleted it, or a backup of unsaved changes was found.
 *
 * The screen fills the editor's pane and never scrolls as a whole, as in any editor: the header stays where it is,
 * notices that do not fit scroll in their own strip, and the content gets the rest of the pane. A module's editor
 * fills that box and scrolls its own panels; content taller than the box, such as a long form, scrolls inside the
 * box, below the header, so nothing becomes unreachable.
 *
 * When the document's data is shown read only in place of an editor, the save state and the document's actions are
 * hidden: nothing there can be edited or saved. That is also how a document is shown while the project has turned its
 * module off: it can be read, says why it cannot be changed, and offers the way to the project's modules to those who
 * may turn the module on again.
 *
 * A document whose module is not installed or failed says so, names the module, and shows administrators the
 * server's explanation with a way to the project's modules. A document that does not exist, or no longer does, says
 * so and leads back to the project; its tab closes, and the project's lists are read again so they drop it too.
 *
 * @returns the screen
 */
export function DocumentScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const project = useEditorProject();
  const forgetTab = useForgetTab();
  const user = useUser();
  const { documentId = "" } = useParams();
  const document = useResource(keys.document(project.id, documentId), () => getDocument(project.id, documentId));
  const listed = useResource(keys.documents(project.id), () => getDocuments(project.id)).data?.find((candidate) => candidate.id === documentId);
  const modules = useResource(keys.modules, getModules);
  const look = moduleLooks(modules.data, i18n.language);
  const now = useNow();
  const [dataView, setDataView] = useState(false);
  const [ownSuggestions, setOwnSuggestions] = useState(false);
  const store = useOpenStore(documentId);
  const snapshot = useStoreSnapshot(store);
  const moduleId = document.data?.summary.module ?? listed?.module ?? "";
  const { source } = useModuleSource(moduleId);
  const missing = document.data === undefined && document.error instanceof ApiError && document.error.status === 404;
  const named = snapshot?.summary ?? document.data?.summary ?? listed;
  useDocumentTitle([named === undefined ? undefined : documentTitle(named, modules.data, i18n.language), project.name]);

  useEffect(() => {
    if (missing) {
      forgetTab(documentId);
      invalidate(keys.documents(project.id));
      invalidate(keys.recentDocuments);
    }
    // Only when the answer for this document turns out to be "not there".
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [missing, documentId]);

  if (document.status === "loading" && snapshot === null) {
    return <Loading pane />;
  }
  if (document.data === undefined && snapshot === null) {
    const error = document.error;
    if (error instanceof ApiError && error.status === 409 && error.type !== null && UNAVAILABLE_TYPES.includes(error.type)) {
      const name = moduleNameOf(modules.data, moduleId, i18n.language);
      const migration = error.type.endsWith(":migration-failed");
      return (
        <PaneState
          icon={PackageX}
          title={migration ? t("moduleView.migrationFailed") : t("moduleView.unavailable")}
          actions={user.administrator ? <ModulesLink projectId={project.id} /> : undefined}
          detail={user.administrator && error.detail !== null ? { label: t("moduleView.adminDetail"), text: error.detail } : null}
        >
          <p>{migration ? t("moduleView.migrationFailedText", { name }) : t("moduleView.unavailableText", { name })}</p>
          {user.administrator ? null : <p>{t("moduleView.askAdmin")}</p>}
        </PaneState>
      );
    }
    return missing ? (
      <PaneNotFound message={t("editor.documentNotFound")} to={`/projects/${project.id}`} linkLabel={t("editor.toProject")} />
    ) : (
      <PaneError error={error} onRetry={() => invalidate(keys.document(project.id, documentId))} />
    );
  }
  // The store's summary is the newest: it follows saves and others' changes; the shell's read seeds it.
  const summary = snapshot?.summary ?? document.data?.summary;
  // A store that holds a head alone is seeded as one again, so its next seed never looks like a whole document.
  const seed = document.data ?? (snapshot === null
    ? undefined
    : { summary: snapshot.summary, content: snapshot.handle.content, ...(store?.headOnly === true ? { parts: "head" as const } : {}) });
  if (summary === undefined || seed === undefined) {
    return <Loading pane />;
  }
  const documentLook = look(summary.module, summary.type);
  const area = moduleNameOf(modules.data, summary.module, i18n.language);
  // A module with several kinds of document says which kind this one is, such as a tileset beside the maps; a kind
  // that is called like the module adds nothing, so the story is not "Story · Story".
  const types = modules.data?.find((module) => module.id === summary.module)?.documents ?? [];
  const ownKind = types.length > 1 ? typeTitle(types.find((type) => type.name === summary.type), i18n.language) : null;
  const kind = ownKind === area ? null : ownKind;
  const turnedOff = project.modules.includes(summary.module) ? undefined : t("moduleView.offText", { name: area });
  const since = sinceReference(now, summary.updatedAt);
  const changed = summary.updatedBy === null
    ? t("editor.changed", { time: relativeTime(summary.updatedAt, i18n.language, since) })
    : t("editor.changedBy", { time: relativeTime(summary.updatedAt, i18n.language, since), name: summary.updatedBy.displayName });

  return (
    <div className="flex min-h-0 flex-1 flex-col overflow-clip">
      <header className="flex shrink-0 flex-wrap items-center gap-x-6 gap-y-1 border-b border-border/70 px-4 py-1.5">
        <div className="flex min-w-0 flex-1 basis-40 items-center gap-2.5">
          <ModuleMark icon={documentLook.icon} color={documentLook.color} />
          <div className="flex min-w-0 flex-col">
            {/* The tab and the path bar already show the name; the heading still names the view for assistive tech. */}
            <h1 id={TITLE_ID} className="sr-only">
              {documentTitle(summary, modules.data, i18n.language)}
            </h1>
            <p className="flex min-w-0 items-center gap-1.5 text-ui text-text-secondary">
              <span className="shrink-0">{area}</span>
              {kind === null ? null : (
                <>
                  <span aria-hidden>·</span>
                  <span className="shrink-0">{kind}</span>
                </>
              )}
              <span aria-hidden>·</span>
              <time dateTime={summary.updatedAt} title={`${changed}\n${absoluteTime(summary.updatedAt, i18n.language)}`} className="truncate">
                {changed}
              </time>
            </p>
          </div>
        </div>
        <DocumentPresence projectId={project.id} documentId={summary.id} />
        <DocumentProblems projectId={project.id} documentId={summary.id} version={summary.version} />
        <DocumentSuggestions projectId={project.id} documentId={summary.id} own={ownSuggestions && !dataView} mayDecide={hasRole(project.role, "EDITOR")} />
        {store === null || snapshot === null || dataView ? null : <SaveIndicator store={store} snapshot={snapshot} />}
      </header>
      {store === null || snapshot === null ? null : (
        <div className="max-h-[40%] shrink-0 overflow-y-auto empty:hidden">
          <DocumentNotices store={store} snapshot={snapshot} />
        </div>
      )}
      <div data-document-content="" className="relative flex min-h-0 flex-1 flex-col overflow-auto">
        {source === undefined ? (
          <Loading pane />
        ) : (
          <ModuleDocumentView
            key={summary.id}
            project={project}
            seed={seed}
            source={source}
            moduleName={area}
            labeledBy={TITLE_ID}
            onDataView={setDataView}
            onOwnSuggestions={setOwnSuggestions}
            {...(turnedOff === undefined ? {} : { turnedOff })}
            {...(turnedOff === undefined || !hasRole(project.role, "ADMIN") ? {} : { offAction: <ModulesLink projectId={project.id} /> })}
          />
        )}
      </div>
    </div>
  );
}

/**
 * The link to the project's modules, for a document whose module is unavailable or turned off.
 *
 * @param props - the project's id
 * @returns the link
 */
function ModulesLink({ projectId }: { projectId: string }): ReactElement {
  const { t } = useTranslation();
  return (
    <Link
      to={`/projects/${projectId}/modules`}
      className="inline-flex h-7 items-center rounded-[7px] px-2.5 text-ui font-medium text-accent-text outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
    >
      {t("moduleView.toModules")}
    </Link>
  );
}
