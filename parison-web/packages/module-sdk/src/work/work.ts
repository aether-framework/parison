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
 * The hooks for the language a person works in and for what there is to do in a project: the working language and the
 * progress of the project's documents.
 *
 * @packageDocumentation
 */

import { useCallback, useContext, useEffect, useMemo } from "react";

import { NO_HOST_CODE } from "../contracts/context.ts";
import type {
  LanguageDifference,
  PersonActivitiesState,
  ProjectLanguages,
  ProjectLanguagesState,
  ProjectWork,
  ResumePoint,
  ShellPlace,
  ViewIntent,
  WorkingLanguage,
} from "../contracts/context.ts";
import type { DocumentSummaryView, ProgressFacetView } from "../contracts/protocol.ts";
import { activeBridge, SlotsContext, useActingModule, useBridgeValue, useHostBridge, useViewScope, ViewScopeContext } from "../host/bridge-helpers.ts";
import { usePlaceProjectId } from "../define/places.ts";

/**
 * Returns the project a work hook is for: the one named, or else the project of the module view it runs in.
 *
 * @param hook - the name of the calling hook, for the error message
 * @param projectId - the project named by the caller, or `undefined`
 * @returns the project id
 * @throws Error if no project is named and the caller is not in a module view
 */
function useProjectOf(hook: string, projectId: string | undefined): string {
  const scope = useContext(ViewScopeContext);
  const id = projectId ?? scope?.context.project.id;
  if (id === undefined) {
    throw new Error(`${hook} needs a project: call it in a module view, or pass the project's id.`);
  }
  return id;
}

/**
 * Returns the language the person is focused on within the project, and a function that changes it; the component
 * re-renders when either the choice or another tab changes it.
 *
 * @remarks
 * The language focus is the person's, once per person and project, shared by every module. The shell keeps it in the
 * person's profile on the server as its preference `language` (`SHELL_PREFERENCES.language`), with the browser as a
 * cache, so it follows the person to another device. The value is a BCP 47 tag, or `null` while the person has not
 * chosen. It is a preference, not a permission: use it to decide what to show first, and never to refuse a change.
 * Each module interprets it for its own content; a module without languages simply ignores it.
 *
 * Inside a module view the project is the view's; the shell's own screens outside a view pass the project's id.
 *
 * @example
 * ```ts
 * // In a voice-recording view: offer the takes of the focused language first.
 * const [focus] = useWorkingLanguage();
 * const takes = focus === null ? recording.takes : recording.takes.filter((take) => take.language === focus);
 *
 * // In a text view: highlight the focused language's column.
 * const highlighted = focus === null ? null : columns.find((column) => column.language === focus);
 * ```
 *
 * @param projectId - the project, needed only outside a module view
 * @returns the language focus and its setter; the setter is stable and takes a tag or `null` to forget the choice
 * @throws Error if called outside the host's provider, or outside a module view without `projectId`
 * @category Work
 */
export function useWorkingLanguage(projectId?: string): readonly [WorkingLanguage, (language: WorkingLanguage) => void] {
  const bridge = useHostBridge("useWorkingLanguage");
  const project = useProjectOf("useWorkingLanguage", projectId);
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribeWorkingLanguage(project, listener),
    [bridge, project],
  );
  const read = useCallback(() => bridge.workingLanguage(project), [bridge, project]);
  const language = useBridgeValue(subscribe, read, Object.is);
  const set = useCallback((next: WorkingLanguage) => bridge.setWorkingLanguage(project, next), [bridge, project]);
  return useMemo(() => [language, set] as const, [language, set]);
}

/**
 * What {@link useProjectWork} returns: the project's work and a way to read it again.
 *
 * @category Work
 */
export interface ProjectWorkView extends ProjectWork {
  /**
   * Asks the shell to read the project's documents again; the component re-renders when they changed.
   *
   * @remarks
   * Usually unnecessary: the shell reads them again when the window regains focus and after every save.
   */
  readonly refresh: () => void;
}

/**
 * Returns the progress of every document in the project, read only; the component re-renders when it changes.
 *
 * @remarks
 * This is what a view needs to say what is left to do beyond its own document, such as which other documents still
 * have open work. The summaries carry no content, and a document's progress is whatever its module reports; find one
 * measure with {@link facetOf}, or the one for a language with {@link languageProgress}. Until the first read finishes
 * `status` is `loading` and `documents` is empty.
 *
 * Inside a module view the project is the view's; the shell's own screens outside a view pass the project's id.
 *
 * @example
 * ```ts
 * const { status, documents } = useProjectWork();
 * const open = documents.filter((document) => document.progress.some((facet) => facet.done < facet.total));
 * ```
 *
 * @param projectId - the project, needed only outside a module view
 * @returns the work and its refresh function
 * @throws Error if called outside the host's provider, or outside a module view without `projectId`
 * @category Work
 */
export function useProjectWork(projectId?: string): ProjectWorkView {
  const bridge = useHostBridge("useProjectWork");
  const project = useProjectOf("useProjectWork", projectId);
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribeProjectWork(project, listener),
    [bridge, project],
  );
  const read = useCallback(() => bridge.projectWork(project), [bridge, project]);
  const work = useBridgeValue(subscribe, read, Object.is);
  const refresh = useCallback(() => bridge.refreshProjectWork(project), [bridge, project]);
  return useMemo(() => ({ status: work.status, documents: work.documents, refresh }), [work, refresh]);
}

/**
 * Says where a document is, for a list a view shows: its place when its name repeats among the documents the person
 * sees in the project.
 *
 * @remarks
 * Teams arrange documents of every module in folders, so two documents can share a name in different places; the
 * shell names the place wherever a repeated name is listed, and a view's list should do the same. Names are compared
 * the way the tree compares them: ignoring case, after composing. The answer is display only, like
 * `ModuleDocumentView.location`: never parse it, store it or decide anything by it. For a ready label in the
 * interface language, the kit's `useDocumentLabel` builds on this.
 *
 * @example
 * ```tsx
 * const placeOf = useDocumentPlaces();
 * const place = placeOf(document); // null, "" (the top of the project) or "Chapters › 01 Harbor"
 * return <li>{document.name}{place === null ? null : <small> {place === "" ? t("atTop") : place}</small>}</li>;
 * ```
 *
 * @param projectId - the project; by default the surrounding view's, else the place's, else the project the shell has
 *   open, where every contribution renders. Where no project is known, every name counts as unique.
 * @returns a function from a document's name and location to its place: `null` while the name is unique (or the
 *   documents are not known yet), `""` at the top of the project, else its folders joined by ` › `
 *
 * @category Work
 */
export function useDocumentPlaces(projectId?: string): (document: { readonly name: string; readonly location?: string }) => string | null {
  const bridge = useHostBridge("useDocumentPlaces");
  const scope = useContext(ViewScopeContext);
  const place = usePlaceProjectId();
  const slots = useContext(SlotsContext);
  // The project is found as `useModuleDocuments` finds it: the view's, the place's, or the one the shell has open.
  const project = projectId ?? scope?.context.project.id ?? place ?? slots?.snapshot().projectId ?? undefined;
  const subscribe = useCallback(
    (listener: () => void) => (project === undefined ? () => undefined : bridge.subscribeProjectWork(project, listener)),
    [bridge, project],
  );
  const read = useCallback(() => (project === undefined ? NO_WORK : bridge.projectWork(project)), [bridge, project]);
  const work = useBridgeValue(subscribe, read, Object.is);
  const repeated = useMemo(() => {
    const seen = new Set<string>();
    const twice = new Set<string>();
    for (const document of work.documents) {
      const key = placeNameKey(document.name);
      if (seen.has(key)) {
        twice.add(key);
      }
      seen.add(key);
    }
    return twice;
  }, [work.documents]);
  return useCallback((document) => (repeated.has(placeNameKey(document.name)) ? (document.location ?? "") : null), [repeated]);
}

/** The work outside a project: nothing known. */
const NO_WORK: ProjectWork = Object.freeze({ status: "loading", documents: Object.freeze([]) });

/**
 * Turns a name into the key names are compared by, as the tree compares them.
 *
 * @param name - the name
 * @returns the key
 */
function placeNameKey(name: string): string {
  return name.trim().normalize("NFC").toUpperCase().toLowerCase().normalize("NFC");
}

/**
 * Finds the progress a document reports for one language.
 *
 * @remarks
 * Tags are compared without regard to case. Only a facet of kind `LANGUAGE` matches, so a plain facet that happens to
 * be called `ja` does not. Use it on the summaries of {@link useProjectWork}.
 *
 * @example
 * ```ts
 * const facet = languageProgress(document, "ja");
 * const open = facet === null ? 0 : facet.total - facet.done;
 * ```
 *
 * @param document - the document's summary
 * @param language - the BCP 47 tag
 * @returns the facet, or `null` when the document reports nothing for the language
 * @category Work
 */
export function languageProgress(document: Pick<DocumentSummaryView, "progress">, language: string): ProgressFacetView | null {
  const wanted = language.toLowerCase();
  return document.progress.find((facet) => facet.kind === "LANGUAGE" && facet.id.toLowerCase() === wanted) ?? null;
}

/**
 * Finds the progress a document reports for one measure: a layer of a map, a chapter of a script, a language of a
 * text table.
 *
 * @remarks
 * Both the kind and the id must match exactly. Use it on the summaries of {@link useProjectWork}; for the facet of a
 * language, whose tags compare without regard to case, use {@link languageProgress}.
 *
 * @example
 * ```ts
 * const ground = facetOf(document, "PLAIN", "ground");
 * const open = ground === null ? 0 : ground.total - ground.done;
 * ```
 *
 * @param document - the document's summary
 * @param kind - the facet's kind, `LANGUAGE` or `PLAIN`
 * @param id - the facet's id within its kind
 * @returns the facet, or `null` when the document reports nothing for it
 * @category Work
 */
export function facetOf(document: Pick<DocumentSummaryView, "progress">, kind: ProgressFacetView["kind"], id: string): ProgressFacetView | null {
  return document.progress.find((facet) => facet.kind === kind && facet.id === id) ?? null;
}

/**
 * Returns what the shell opened the view's document for, such as one work queue; `null` when the person opened it
 * plainly.
 *
 * @remarks
 * The start page opens a document on a piece of work, for example `{ queue: "unplaced-spawns" }`, and "Continue"
 * opens it with the intent a view reported through {@link useResumePoint}. Every opening is a new object, also when
 * the document was open already, so a view reacts to it in an effect that depends on it. Keys the view does not
 * understand are ignored.
 *
 * @example
 * ```ts
 * const intent = useViewIntent();
 * useEffect(() => {
 *   if (intent?.queue === "unplaced-spawns") {
 *     focusFirst(map.unplacedSpawns);
 *   }
 * }, [intent]);
 * ```
 *
 * @returns the intent, or `null`
 * @throws Error if called outside a module view
 * @category Work
 */
export function useViewIntent(): ViewIntent | null {
  const { scope, bridge } = useViewScope("useViewIntent");
  const documentId = scope.context.document.id;
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribeViewIntent(documentId, listener),
    [bridge, documentId],
  );
  const read = useCallback(() => bridge.viewIntent(documentId), [bridge, documentId]);
  return useBridgeValue(subscribe, read, Object.is);
}

/**
 * Returns a key that is equal for equal resume points.
 *
 * @param point - the point
 * @returns the key, or `null` for no point
 */
function resumeKey(point: ResumePoint | null): string | null {
  return point === null ? null : JSON.stringify(point.label.values === undefined ? { label: { key: point.label.key }, intent: point.intent } : point);
}

/**
 * Tells the shell where the person is in this view, so the start page can offer "Continue" there.
 *
 * @remarks
 * Call it on every render with the current place; the shell reports a point only when it changed, keeps the latest
 * one per project in the person's profile and writes it at most every ten seconds. The label is a key in the module's
 * messages; the shell puts it in its own frame, such as "Harbor — Line 37 of 155 to record". The intent is what
 * {@link useViewIntent} returns when the person continues. Pass `null` when there is nothing to come back to; the
 * shell then keeps the point it had, and falls back to the most recently opened document.
 *
 * @example
 * ```ts
 * useResumePoint(line === null ? null : {
 *   label: { key: "resume.line", values: { line: line.index + 1, total: lines.length } },
 *   intent: { queue: "to-record", line: line.id },
 * });
 * ```
 *
 * @param point - where the person is, or `null`
 * @throws Error if called outside a module view
 * @category Work
 */
export function useResumePoint(point: ResumePoint | null): void {
  const { scope, bridge } = useViewScope("useResumePoint");
  const acting = useActingModule() ?? scope.moduleId;
  const key = resumeKey(point);
  const projectId = scope.context.project.id;
  const documentId = scope.context.document.id;
  useEffect(() => {
    bridge.reportResumePoint(projectId, documentId, acting, key === null ? null : (JSON.parse(key) as ResumePoint));
  }, [bridge, projectId, documentId, acting, key]);
}

/**
 * Opens a document of the current project in the shell, optionally on a piece of work.
 *
 * @remarks
 * Use it for a link from one view to another document, such as from a conversation to the cast that names its
 * speaker. The view of the opened document reads `intent` with {@link useViewIntent}.
 *
 * @example
 * ```ts
 * openDocument(cast.id, { intent: { character: line.speaker } });
 * ```
 *
 * @param documentId - the document
 * @param options - `intent`: what to open the document on
 * @throws Error if no host provider is mounted
 * @category Work
 */
export function openDocument(documentId: string, options?: { readonly intent?: ViewIntent }): void {
  const bridge = activeBridge();
  if (bridge === null) {
    throw Object.assign(new Error("openDocument needs the Parison host: call it while a module view is mounted."), { code: NO_HOST_CODE });
  }
  bridge.openDocument(documentId, options?.intent === undefined ? null : Object.freeze({ ...options.intent }));
}

/**
 * Opens a page of the shell in the current project, such as the project's Languages page.
 *
 * @remarks
 * Use it where a view would otherwise change something the shell owns. The game's languages are one list for the
 * whole project, kept on its Languages page: a view shows what a document lacks, and leads there to change it.
 *
 * @example
 * ```tsx
 * <Button variant="secondary" onClick={() => openPlace("languages")}>{t("languages.change")}</Button>
 * ```
 *
 * @param place - the page
 * @throws Error if no host provider is mounted
 * @category Work
 */
export function openPlace(place: ShellPlace): void {
  const bridge = activeBridge();
  if (bridge === null) {
    throw Object.assign(new Error("openPlace needs the Parison host: call it while a module view is mounted."), { code: NO_HOST_CODE });
  }
  bridge.openPlace(place);
}

/**
 * The activities the signed-in person chose in a project, as {@link usePersonActivities} returns them.
 *
 * @category Work
 */
export interface PersonActivitiesView {
  /** Whether the activities are known yet. */
  readonly status: PersonActivitiesState["status"];
  /**
   * Whether the person has said what they do; while `false`, every activity counts as theirs and a view opens on
   * whatever work comes first.
   */
  readonly chosen: boolean;
  /** The calling module's own activity ids the person chose, without the module's id, in the order chosen. */
  readonly own: readonly string[];
  /** Every chosen activity, as `<module id>:<activity id>`, for a module that bridges to another. */
  readonly all: readonly string[];
}

/** Nothing chosen. */
const NO_ACTIVITIES: readonly string[] = Object.freeze([]);

/**
 * Returns the activities the signed-in person chose in the project, so a view can open on their own work first.
 *
 * @remarks
 * The person chooses on "How I work here", for example "Review" for a lead translator. Lead with the work of those
 * activities, such as opening on the first queue they serve that has something in it, but never hide the rest:
 * activities are a preference, not a permission. The hook re-renders when the person changes their choice. Outside
 * a view, pass the project's id.
 *
 * @example
 * ```ts
 * const activities = usePersonActivities();
 * const mine = (queue: { readonly activities: readonly string[] }) =>
 *   !activities.chosen || queue.activities.some((id) => activities.own.includes(id));
 * ```
 *
 * @param projectId - the project; defaults to the view's project
 * @returns the person's activities
 * @throws Error if called outside the Parison host, or outside a view without a project id
 * @category Work
 */
export function usePersonActivities(projectId?: string): PersonActivitiesView {
  const bridge = useHostBridge("usePersonActivities");
  const project = useProjectOf("usePersonActivities", projectId);
  const acting = useActingModule();
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribePersonActivities(project, listener),
    [bridge, project],
  );
  const read = useCallback(() => bridge.personActivities(project), [bridge, project]);
  const state = useBridgeValue(subscribe, read, Object.is);
  return useMemo(() => {
    const all = state.activities ?? NO_ACTIVITIES;
    const prefix = acting === null ? null : `${acting}:`;
    const own = prefix === null ? NO_ACTIVITIES : all.filter((each) => each.startsWith(prefix)).map((each) => each.slice(prefix.length));
    return Object.freeze({ status: state.status, chosen: state.activities !== null, own: Object.freeze(own), all });
  }, [state, acting]);
}

/**
 * Returns the languages the project's game ships in; the component re-renders when someone changes them.
 *
 * @remarks
 * The project keeps one list with its source language. Adding a language adds it to every document whose type works
 * in languages, as the module's server side declares; a view uses the list to show what a document lacks or has
 * beyond the project, with {@link languageDifference}, instead of hiding the difference. Until the first read
 * finishes, `status` is `loading` and the list is empty.
 *
 * Inside a module view the project is the view's; the shell's own screens outside a view pass the project's id.
 *
 * @example
 * ```ts
 * const { languages } = useProjectLanguages();
 * const { missing } = languageDifference(conversation.voiced, languages);
 * ```
 *
 * @param projectId - the project, needed only outside a module view
 * @returns the languages as far as they are known
 * @throws Error if called outside the host's provider, or outside a module view without `projectId`
 * @category Work
 */
export function useProjectLanguages(projectId?: string): ProjectLanguagesState {
  const bridge = useHostBridge("useProjectLanguages");
  const project = useProjectOf("useProjectLanguages", projectId);
  const subscribe = useCallback(
    (listener: () => void) => bridge.subscribeProjectLanguages(project, listener),
    [bridge, project],
  );
  const read = useCallback(() => bridge.projectLanguages(project), [bridge, project]);
  return useBridgeValue(subscribe, read, Object.is);
}

/**
 * Tells how a document's languages differ from the project's.
 *
 * @remarks
 * Tags are compared without regard to case; each list keeps its own order and spelling, each language once.
 *
 * @example
 * ```ts
 * languageDifference(["en", "fr"], { source: "en", languages: ["en", "de"] });
 * // { missing: ["de"], extra: ["fr"] }
 * ```
 *
 * @param documentLanguages - the languages the document works in
 * @param project - the project's languages
 * @returns the project's languages the document lacks, and the document's the project does not have
 * @category Work
 */
export function languageDifference(documentLanguages: readonly string[], project: ProjectLanguages): LanguageDifference {
  const own = new Set(documentLanguages.map((tag) => tag.toLowerCase()));
  const theirs = new Set(project.languages.map((tag) => tag.toLowerCase()));
  const seen = new Set<string>();
  const missing = project.languages.filter((tag) => !own.has(tag.toLowerCase()));
  const extra = documentLanguages.filter((tag) => {
    const key = tag.toLowerCase();
    if (theirs.has(key) || seen.has(key)) {
      return false;
    }
    seen.add(key);
    return true;
  });
  return Object.freeze({ missing: Object.freeze(missing), extra: Object.freeze(extra) });
}
