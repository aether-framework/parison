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
 * The start page of a project: what needs the person now.
 *
 * @packageDocumentation
 */

import { historyIntent, useProjectWork, useWorkingLanguage } from "@parison/module-sdk";
import { absoluteTime, Avatar, Button, buttonVariants, ErrorMessage, languageName, Loading, ProgressMini, relativeTime, StateIcon, StateLabel, useStateWord } from "@parison/ui";
import { ChevronRight, UserPlus } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState, type ComponentProps, type ReactElement } from "react";
import type { TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { Link, useNavigate } from "react-router";

import { getMembers, getModules, getRecentDocuments, keys } from "@/api/parison";
import { hasRole, readsOnly, type ModuleInfo, type ProgressState, type Project } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { donePercent, reportsLanguages } from "@/editor/explorer/explorer";
import { useNow } from "@/editor/hooks";
import { canCreateIn, NewDocument } from "@/editor/explorer/NewDocument";
import { DocumentName, documentLabel, RepeatedNames, useRepeated, useDocumentTitles, useRepeatedNames } from "@/editor/explorer/DocumentName";
import { ModuleMark, moduleNameOf } from "@/editor/explorer/ModuleMark";
import { usePersonSetup } from "@/editor/personSetup";
import { openOn, resumeText, retryVisitChanges, useVisitChanges } from "@/editor/start/hooks";
import {
  continueTarget,
  projectStatus,
  startWork,
  teamWork,
  visitChanges,
  visitTreeChanges,
  type ContinueTarget,
  type DocumentStatus,
  type DocumentWork,
  type ModuleStatus,
  type ModuleWork,
  type TreeVisitChange,
  type VisitChange,
  type WorkDocument,
} from "@/editor/start/work";
import { requestReveal } from "@/editor/reveal";
import { getProfile } from "@/api/profile";
import { moduleLooks } from "@/lib/modules";
import { useDocumentTitle } from "@/lib/title";
import { moduleRuntime } from "@/modules/runtime/runtime";
import { profileKey } from "@/routes/project/places/HowIWork";
import { NewsLine } from "@/news/NewsLine";
import { onboardingPath } from "@/onboarding/ProjectOnboarding";

/** How many documents of a module the page lists before "Show more". */
const DOCUMENTS_SHOWN = 5;

/** How many changes the page lists before "Show more". */
const CHANGES_SHOWN = 5;

/** How long ago a visit may be for the page to name it by weekday and time, in milliseconds. */
const WEEKDAY_SPAN_MS = 6 * 24 * 60 * 60 * 1000;

/** The text color of each state, as the kit's state components color their words. */
const STATE_TEXT: Readonly<Record<ProgressState, string>> = {
  MISSING: "text-state-missing-text",
  IN_PROGRESS: "text-state-progress-text",
  ATTENTION: "text-state-outdated-text",
  PROBLEM: "text-state-problem-text",
  DONE: "text-state-done-text",
};

/**
 * Names the time of a previous visit: by weekday and time within the last six days, else by date and time.
 *
 * @remarks
 * The weekday and the time are formatted apart and joined, weekday first, because some languages put the weekday in
 * parentheses after the time when both are formatted together, which reads badly inside a sentence.
 *
 * @param iso - the instant
 * @param language - the interface language
 * @param now - the current time in milliseconds
 * @returns the text
 */
export function visitTime(iso: string, language: string, now: number): string {
  const at = new Date(iso);
  if (now - at.getTime() >= WEEKDAY_SPAN_MS) {
    return absoluteTime(iso, language);
  }
  const weekday = new Intl.DateTimeFormat(language, { weekday: "long" }).format(at);
  const time = new Intl.DateTimeFormat(language, { hour: "numeric", minute: "2-digit" }).format(at);
  return language.startsWith("ja") ? `${weekday} ${time}` : `${weekday}, ${time}`;
}

/**
 * The start page of a project with no document in front: where the person left off, their open work, and what
 * others changed since their last visit.
 *
 * @remarks
 * The page answers "what needs me now?" the same way for every module. "Continue" is the place a module's view last
 * reported, in that module's words, or else the document opened last. The work is the person's queues summed per
 * module, within their language focus, each document opening on its first queue with work. The changes are those of
 * other people since the person's previous visit. Every row is an action; the one filled button is "Continue". The
 * project's name is the page's heading and takes the focus when the last tab was closed from the keyboard.
 *
 * The page follows the person's role. A project's owner and its administrators lead the team: below their own work
 * they read the team's, every queue in every language, under "Team". A viewer reads and works on nothing: the page is
 * a status overview of how far each document is, with no open work, no "Continue" and no question about what they do.
 *
 * @param props - the project
 * @returns the page
 */
export function StartView({ project }: { project: Project }): ReactElement {
  // Re-render when a module's strings arrive, so a resume label in its words replaces the plain document name.
  const { t, i18n } = useTranslation(undefined, { bindI18nStore: "added" });
  const language = i18n.language;
  const modules = useResource(keys.modules, getModules);
  const setup = usePersonSetup(project);
  const [focus] = useWorkingLanguage(project.id);
  const work = useProjectWork(project.id);
  const profile = useResource(profileKey(project.id), () => getProfile(project.id));
  const recent = useResource(keys.recentDocuments, getRecentDocuments);
  const changes = useVisitChanges(project.id);
  const now = useNow();
  useDocumentTitle([project.name]);

  // Landing here with the focus nowhere, as after the onboarding's Start, the page's heading takes it, so a keyboard
  // or screen reader user starts at the project rather than at the top of the document.
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (document.activeElement === null || document.activeElement === document.body) {
      heading.current?.focus({ preventScroll: true });
    }
  }, []);

  // Views write the resume point while the person works; read the profile afresh each time the page appears.
  useEffect(() => {
    invalidate(profileKey(project.id));
  }, [project.id]);

  const documents = work.documents;
  const computed = useMemo(
    () => startWork(documents, modules.data, project.modules, setup, focus, language),
    [documents, modules.data, project.modules, setup, focus, language],
  );
  const target = useMemo(
    () =>
      continueTarget(
        moduleRuntime().bridge.latestResume(project.id) ?? profile.data?.resume ?? null,
        (recent.data ?? []).filter((item) => item.project.id === project.id),
        documents,
      ),
    [profile.data, recent.data, project.id, documents],
  );
  const changed = useMemo(() => visitChanges(changes.data, documents), [changes.data, documents]);
  const treeChanged = useMemo(() => visitTreeChanges(changes.data), [changes.data]);
  const viewer = readsOnly(project.role);
  const lead = hasRole(project.role, "ADMIN");
  const team = useMemo(
    () => (lead ? teamWork(documents, modules.data, project.modules, setup, language) : null),
    [lead, documents, modules.data, project.modules, setup, language],
  );
  // The team's work earns its own section only when it is more than the person's own.
  const showTeam = team !== null && team.open > 0 && (setup?.configured === true || focus !== null);
  const status = useMemo(
    () => (viewer ? projectStatus(documents, project.modules, focus, language) : []),
    [viewer, documents, project.modules, focus, language],
  );
  const repeated = useRepeatedNames(project.id);
  const languaged = focus !== null && reportsLanguages(documents as Parameters<typeof reportsLanguages>[0]);
  const focusName = focus === null ? null : languageName(focus, language);
  const workTitle = languaged && focusName !== null ? t("start.workIn", { language: focusName }) : setup?.configured === true ? t("start.work") : t("start.openWork");

  return (
    <RepeatedNames.Provider value={repeated}>
    <div className="flex flex-1 flex-col overflow-y-auto px-4 py-8 sm:px-8 sm:py-10">
      <div className="flex w-full max-w-[760px] flex-col gap-10">
        {/* What changed since the last visit sits under the project's name, in the same place for every role. */}
        <header className="flex flex-col gap-3">
          <h1 ref={heading} tabIndex={-1} className="text-title text-balance outline-none">
            {project.name}
          </h1>
          <NewsLine project={project} />
        </header>
        {viewer ? (
          <StatusOverview
            status={status}
            loading={work.status === "loading" || modules.data === undefined}
            failed={work.status === "error"}
            onRetry={work.refresh}
            modules={modules.data}
            focusName={languaged ? focusName : null}
          />
        ) : null}
        {target === null || viewer ? null : <ContinueSection target={target} modules={modules.data} now={now} />}
        {!viewer && setup?.configured === false && modules.data?.some((module) => module.id !== null && project.modules.includes(module.id) && (module.activities?.length ?? 0) > 0) === true ? (
          <ChooseWork project={project} primary={target === null} />
        ) : null}
        {setup?.configured === true || viewer ? <LeftForLater project={project} later={laterOf(profile.data?.preferences)} modules={modules.data} /> : null}
        {viewer ? null : (
        <section aria-labelledby="start-work" className="flex flex-col gap-4">
          <h2 id="start-work" className="text-heading">
            {workTitle}
          </h2>
          {work.status === "error" ? (
            <ErrorMessage error={new Error(t("start.workFailed"))} onRetry={work.refresh} />
          ) : work.status === "loading" || modules.data === undefined ? (
            <Loading />
          ) : documents.length === 0 ? (
            <EmptyProject project={project} modules={modules.data} primary={target === null && setup?.configured !== false} />
          ) : computed.open === 0 ? (
            <p className="text-ui flex items-center gap-2 text-text-secondary">
              <StateIcon state="DONE" />
              {languaged && focusName !== null ? t("start.nothingOpenIn", { language: focusName }) : t("start.nothingOpen")}
            </p>
          ) : (
            computed.mine.map((entry) => <ModuleBlock key={entry.module} work={entry} modules={modules.data} />)
          )}
          {!lead && computed.other.length > 0 && work.status === "ready" ? <OtherWork work={computed.other} modules={modules.data} /> : null}
        </section>
        )}
        {lead ? <InviteTeam project={project} /> : null}
        {showTeam && team !== null && work.status === "ready" ? <TeamWork work={team.mine} modules={modules.data} /> : null}
        {changes.failed ? (
          <section aria-labelledby="start-since" className="flex flex-col gap-3">
            <h2 id="start-since" className="text-heading">
              {t("start.since")}
            </h2>
            <ErrorMessage error={new Error(t("start.changesFailed"))} onRetry={() => retryVisitChanges(project.id)} />
          </section>
        ) : changed === null || changes.data?.since === null || changes.data === undefined ? null : (
          <SinceVisit
            projectId={project.id}
            since={changes.data.since}
            changes={changed}
            tree={treeChanged ?? []}
            documents={documents}
            modules={modules.data}
            several={project.modules.length > 1}
            now={now}
          />
        )}
      </div>
    </div>
    </RepeatedNames.Provider>
  );
}

/**
 * The question for a person who has not said what they do in the project yet: until they do, every piece of open
 * work is theirs, which is the whole project's list. Answering it on "How I work here" puts their own work first here
 * and in the explorer.
 *
 * @param props - the project, and whether the link is the page's one filled action (only without a place to continue)
 * @returns the section
 */
function ChooseWork({ project, primary }: { project: Project; primary: boolean }): ReactElement {
  const { t } = useTranslation();
  return (
    <section aria-labelledby="start-choose" className="flex flex-col gap-3">
      <h2 id="start-choose" className="text-heading">
        {t("start.chooseHeading", { project: project.name })}
      </h2>
      <p className="max-w-prose text-ui text-pretty text-text-secondary">{t("start.chooseText")}</p>
      <div>
        <Link to={`${onboardingPath(project.id)}?again`} className={buttonVariants({ variant: primary ? "primary" : "secondary" })}>
          {t("start.choose")}
        </Link>
      </div>
    </section>
  );
}

/**
 * Reads what the person left for later in the project's onboarding.
 *
 * @param preferences - the person's preferences in the project, once known
 * @returns the entries: `activities`, `language` or a module id
 */
export function laterOf(preferences: Readonly<Record<string, Readonly<Record<string, unknown>>>> | undefined): readonly string[] {
  const value = preferences?.["shell"]?.["onboardingLater"];
  return Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === "string" && entry !== "activities") : [];
}

/**
 * Asks quietly again for what the person left for later: one line and a way back into the questions.
 *
 * @param props - the project, what was left and the installed modules, for their names
 * @returns the line, or nothing when nothing waits
 */
function LeftForLater({ project, later, modules }: { project: Project; later: readonly string[]; modules: ModuleInfo[] | undefined }): ReactElement | null {
  const { t, i18n } = useTranslation();
  if (later.length === 0) {
    return null;
  }
  const names = later.map((entry) => (entry === "language" ? t("start.laterLanguage") : moduleNameOf(modules, entry, i18n.language)));
  return (
    <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ui text-text-secondary">
      <span className="min-w-0 flex-1 basis-64 text-pretty">
        {t("start.later", { items: new Intl.ListFormat(i18n.language, { type: "conjunction" }).format(names) })}
      </span>
      <Link to={`${onboardingPath(project.id)}?again`} className={buttonVariants({ variant: "tertiary", size: "sm" })}>
        {t("start.laterAnswer")}
      </Link>
    </p>
  );
}

/**
 * What a project that holds no documents offers: not a done check, since nothing is done, but the first document.
 *
 * @param props - the project, the installed modules, and whether the action is the page's one filled one
 * @returns the line and, for a person who may create documents, the action
 */
function EmptyProject({ project, modules, primary }: { project: Project; modules: ModuleInfo[] | undefined; primary: boolean }): ReactElement {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [creating, setCreating] = useState(false);
  const first = hasRole(project.role, "EDITOR") ? project.modules.find((id) => canCreateIn(project, modules, id)) : undefined;
  return (
    <div className="flex flex-col items-start gap-3">
      <p className="text-ui text-pretty text-text-secondary">{t("start.nothingYet", { project: project.name })}</p>
      {first !== undefined ? (
        <Button type="button" variant={primary ? "primary" : "secondary"} onClick={() => setCreating(true)}>
          {t("start.createFirst")}
        </Button>
      ) : hasRole(project.role, "ADMIN") ? (
        // Nothing can be created before an area is on, so whoever may turn areas on is asked what the project holds.
        <Link to={`/projects/${project.id}/modules`} className={buttonVariants({ variant: primary ? "primary" : "secondary" })}>
          {t("start.chooseAreas", { project: project.name })}
        </Link>
      ) : null}
      {creating && first !== undefined ? (
        <NewDocument
          project={project}
          modules={modules}
          documents={[]}
          initialModule={first}
          onClose={() => setCreating(false)}
          onCreated={(id) => void navigate(`/projects/${project.id}/documents/${id}`)}
          onOpen={(id) => void navigate(`/projects/${project.id}/documents/${id}`)}
        />
      ) : null}
    </div>
  );
}

/**
 * A quiet next step for whoever leads a project they are alone in: inviting the team, where each new member can be
 * given a suggestion of what they do. It goes once someone else is in the project.
 *
 * @param props - the project
 * @returns the line, or nothing once the project has other members or while that is not known
 */
function InviteTeam({ project }: { project: Project }): ReactElement | null {
  const { t } = useTranslation();
  const members = useResource(keys.members(project.id), () => getMembers(project.id));
  if (members.data === undefined || members.data.length > 1) {
    return null;
  }
  return (
    <p className="flex flex-wrap items-center gap-x-3 gap-y-1 text-ui text-text-secondary">
      <span className="min-w-0 text-pretty">{t("start.inviteText")}</span>
      <Link to={`/projects/${project.id}/members`} className={buttonVariants({ variant: "tertiary", size: "sm" })}>
        <UserPlus aria-hidden />
        {t("start.invite")}
      </Link>
    </p>
  );
}

/**
 * "Where you left off": the place to continue, with the page's one filled button.
 *
 * @param props - the target, the installed modules and the current time
 * @returns the section
 */
function ContinueSection({ target, modules, now }: { target: ContinueTarget; modules: ModuleInfo[] | undefined; now: number }): ReactElement {
  const { t, i18n } = useTranslation();
  const repeated = useRepeated();
  const titleOf = useDocumentTitles();
  const look = moduleLooks(modules, i18n.language)(target.document.module);
  const label = target.label === null ? null : resumeText(target.module, target.label, i18n.language);
  const detail =
    label ?? (target.at === null ? moduleNameOf(modules, target.document.module, i18n.language) : t("start.lastOpened", { time: relativeTime(target.at, i18n.language, now) }));
  return (
    <section aria-labelledby="start-continue" className="flex flex-col gap-3">
      <h2 id="start-continue" className="text-heading">
        {t("start.continueHeading")}
      </h2>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
        <div className="flex min-w-0 items-center gap-3">
          <ModuleMark icon={look.icon} color={look.color} />
          <div className="flex min-w-0 flex-col">
            <DocumentName document={target.document} className="text-ui font-medium" />
            <span className="text-ui truncate text-text-secondary">{detail}</span>
          </div>
        </div>
        <Button
          type="button"
          variant="primary"
          aria-label={t("start.continueIn", { document: documentLabel(target.document, repeated, titleOf, t) })}
          aria-keyshortcuts="Alt+Shift+C"
          onClick={() => openOn(target.document.id, target.intent)}
        >
          {t("start.continue")}
        </Button>
      </div>
    </section>
  );
}

/**
 * The open work of one module: its queues summed, then its documents with the most to do first.
 *
 * @param props - the module's work and the installed modules
 * @returns the block
 */
function ModuleBlock({ work, modules }: { work: ModuleWork; modules: ModuleInfo[] | undefined }): ReactElement {
  const { t, i18n } = useTranslation();
  const [all, setAll] = useState(false);
  const headingId = useId();
  const look = moduleLooks(modules, i18n.language)(work.module);
  const shown = all ? work.documents : work.documents.slice(0, DOCUMENTS_SHOWN);
  const hidden = work.documents.length - shown.length;
  const numbers = new Intl.NumberFormat(i18n.language);
  const stateWord = useStateWord();
  return (
    <div role="group" aria-labelledby={headingId} className="flex flex-col gap-3">
      <h3 id={headingId} className="text-ui flex items-center gap-2 font-medium text-text-secondary">
        <ModuleMark icon={look.icon} color={look.color} />
        {moduleNameOf(modules, work.module, i18n.language)}
      </h3>
      <ul className="flex flex-wrap items-baseline gap-x-6 gap-y-2">
        {work.totals.map((total, index) => (
          <li key={total.key} className="flex items-baseline gap-1.5">
            <StateIcon state={total.state} className="size-4 self-center" />
            <span className={`${index === 0 ? "text-count" : "text-heading"} figures ${STATE_TEXT[total.state]}`}>{numbers.format(total.count)}</span>
            <span className="text-ui text-foreground">{total.name ?? stateWord(total.state)}</span>
          </li>
        ))}
      </ul>
      <ul className="flex flex-col border-t border-border/70">
        {shown.map((entry) => (
          <DocumentRow key={entry.document.id} entry={entry} />
        ))}
      </ul>
      {hidden > 0 || all || work.done > 0 ? (
        <div className="text-ui flex flex-wrap items-center gap-x-4 gap-y-1 text-text-secondary">
          {hidden > 0 || (all && work.documents.length > DOCUMENTS_SHOWN) ? (
            <Button type="button" variant="tertiary" size="sm" className="-ml-3" aria-expanded={all} onClick={() => setAll((value) => !value)}>
              {all ? t("start.fewerDocuments") : t("start.moreDocuments", { count: hidden })}
            </Button>
          ) : null}
          {work.done > 0 ? (
            <span className="flex items-center gap-1.5">
              <StateIcon state="DONE" />
              {t("start.doneDocuments", { count: work.done })}
            </span>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

/**
 * One document with open work: its name, its progress and its counts; it opens on its first queue with work.
 *
 * @param props - the document's work
 * @returns the row
 */
function DocumentRow({ entry }: { entry: DocumentWork }): ReactElement {
  const { t } = useTranslation();
  const repeated = useRepeated();
  const titleOf = useDocumentTitles();
  const countsId = useId();
  const facet = entry.facet;
  return (
    <li className="border-b border-border/70">
      <button
        type="button"
        aria-label={t("start.openDocument", { document: documentLabel(entry.document, repeated, titleOf, t) })}
        aria-describedby={countsId}
        onClick={() => openOn(entry.document.id, entry.intent)}
        className="-mx-2 flex min-h-11 w-[calc(100%+1rem)] flex-wrap items-center gap-x-4 gap-y-1 rounded-[7px] px-2 py-1.5 text-left outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
      >
        <span className="text-ui flex min-w-0 flex-1 basis-40">
          <DocumentName document={entry.document} className="font-medium" />
        </span>
        {facet === null || facet.total === 0 ? null : (
          // The counts beside it say the same in words; the bar is for the eye only.
          <span className="hidden w-24 shrink-0 sm:block">
            <ProgressMini
              decorative
              className="w-full"
              total={facet.total}
              segments={
                facet.breakdown === undefined
                  ? [{ state: "DONE", count: facet.done }]
                  : Object.entries(facet.breakdown).map(([state, count]) => ({ state: state as ProgressState, count: count ?? 0 }))
              }
            />
          </span>
        )}
        <span id={countsId} className="flex max-w-full min-w-0 flex-wrap items-center gap-x-4 gap-y-1 sm:min-w-56">
          {entry.counts.map((line) => (
            <StateLabel key={line.queue ?? line.state} state={line.state} count={line.count} label={line.name ?? undefined} />
          ))}
        </span>
      </button>
    </li>
  );
}

/**
 * "Other work": the queues of activities the person did not choose, closed until asked for.
 *
 * @param props - the other work and the installed modules
 * @returns the disclosure
 */
function OtherWork({ work, modules }: { work: readonly ModuleWork[]; modules: ModuleInfo[] | undefined }): ReactElement {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const panel = useId();
  return (
    <div className="flex flex-col gap-4 pt-2">
      <Button type="button" variant="tertiary" size="sm" className="-ml-3 self-start" aria-expanded={open} aria-controls={panel} onClick={() => setOpen((value) => !value)}>
        <ChevronRight aria-hidden className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-90" : ""}`} />
        {t("start.otherWork")}
      </Button>
      <div id={panel} hidden={!open} className="flex flex-col gap-6">
        {open ? work.map((entry) => <ModuleBlock key={entry.module} work={entry} modules={modules} />) : null}
      </div>
    </div>
  );
}

/**
 * "Team": the open work of everybody in the project, every queue the person sees in every language, for the people
 * who lead it. It follows their own work, open, since reading it is why a lead comes to the page.
 *
 * @param props - the team's work by module and the installed modules
 * @returns the section
 */
function TeamWork({ work, modules }: { work: readonly ModuleWork[]; modules: ModuleInfo[] | undefined }): ReactElement {
  const { t } = useTranslation();
  return (
    <section aria-labelledby="start-team" className="flex flex-col gap-4">
      <div className="flex flex-col gap-1">
        <h2 id="start-team" className="text-heading">
          {t("start.team")}
        </h2>
        <p className="max-w-prose text-ui text-pretty text-text-secondary">{t("start.teamText")}</p>
      </div>
      {work.map((entry) => (
        <ModuleBlock key={entry.module} work={entry} modules={modules} />
      ))}
    </section>
  );
}

/**
 * "Where the project stands": how far each document is, by module, for a person who reads the project and works on
 * nothing. Each row opens the document to read it.
 *
 * @param props - the status by module, whether it loads or failed, a retry, the installed modules, and the language
 *   focus by name when the documents work in languages
 * @returns the section
 */
function StatusOverview({
  status,
  loading,
  failed,
  onRetry,
  modules,
  focusName,
}: {
  status: readonly ModuleStatus[];
  loading: boolean;
  failed: boolean;
  onRetry: () => void;
  modules: ModuleInfo[] | undefined;
  focusName: string | null;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const look = moduleLooks(modules, i18n.language);
  return (
    <section aria-labelledby="start-status" className="flex flex-col gap-4">
      <div className="flex flex-col gap-1">
        <h2 id="start-status" className="text-heading">
          {focusName === null ? t("start.status") : t("start.statusIn", { language: focusName })}
        </h2>
        <p className="max-w-prose text-ui text-pretty text-text-secondary">{t("start.statusText")}</p>
      </div>
      {failed ? (
        <ErrorMessage error={new Error(t("start.statusFailed"))} onRetry={onRetry} />
      ) : loading ? (
        <Loading />
      ) : status.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("start.statusNone")}</p>
      ) : (
        status.map((entry) => (
          <StatusBlock
            key={entry.module}
            status={entry}
            name={moduleNameOf(modules, entry.module, i18n.language)}
            icon={look(entry.module).icon}
            color={look(entry.module).color}
          />
        ))
      )}
    </section>
  );
}

/**
 * How far the documents of one module are: its name, how many are complete, and a row per document.
 *
 * @param props - the module's status, and its name, icon and identity color
 * @returns the block
 */
function StatusBlock({
  status,
  name,
  icon,
  color,
}: {
  status: ModuleStatus;
  name: string;
  icon: ComponentProps<typeof ModuleMark>["icon"];
  color: string;
}): ReactElement {
  const { t } = useTranslation();
  const [all, setAll] = useState(false);
  const headingId = useId();
  const shown = all ? status.documents : status.documents.slice(0, DOCUMENTS_SHOWN);
  const hidden = status.documents.length - shown.length;
  return (
    <div role="group" aria-labelledby={headingId} className="flex flex-col gap-3">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h3 id={headingId} className="text-ui flex items-center gap-2 font-medium text-text-secondary">
          <ModuleMark icon={icon} color={color} />
          {name}
        </h3>
        <p className="text-ui text-text-secondary">{t("start.complete", { count: status.complete, total: status.documents.length })}</p>
      </div>
      <ul className="flex flex-col border-t border-border/70">
        {shown.map((entry) => (
          <StatusRow key={entry.document.id} status={entry} />
        ))}
      </ul>
      {hidden > 0 || (all && status.documents.length > DOCUMENTS_SHOWN) ? (
        <Button type="button" variant="tertiary" size="sm" className="-ml-3 self-start" aria-expanded={all} onClick={() => setAll((value) => !value)}>
          {all ? t("start.fewerDocuments") : t("start.moreDocuments", { count: hidden })}
        </Button>
      ) : null}
    </div>
  );
}

/**
 * One document of the status overview: its name, its bar and how far it is in words; it opens the document to read.
 *
 * @param props - the document's status
 * @returns the row
 */
function StatusRow({ status }: { status: DocumentStatus }): ReactElement {
  const { t, i18n } = useTranslation();
  const repeated = useRepeated();
  const titleOf = useDocumentTitles();
  const progressId = useId();
  const complete = status.done >= status.total;
  // Never "100 %" for a document with something left, which rounding would otherwise say.
  const percent = donePercent(status.done, status.total, i18n.language);
  return (
    <li className="border-b border-border/70">
      <button
        type="button"
        aria-label={t("start.openDocument", { document: documentLabel(status.document, repeated, titleOf, t) })}
        aria-describedby={progressId}
        onClick={() => openOn(status.document.id, null)}
        className="-mx-2 flex min-h-11 w-[calc(100%+1rem)] flex-wrap items-center gap-x-4 gap-y-1 rounded-[7px] px-2 py-1.5 text-left outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
      >
        <span className="text-ui flex min-w-0 flex-1 basis-40">
          <DocumentName document={status.document} className="font-medium" />
        </span>
        {/* The words beside it say the same; the bar is for the eye only. */}
        <span className="w-24 shrink-0">
          <ProgressMini decorative className="w-full" total={status.total} segments={status.segments} />
        </span>
        <span id={progressId} className="text-ui flex items-center gap-1.5 sm:min-w-44">
          {complete ? (
            <>
              <StateIcon state="DONE" />
              <span className={STATE_TEXT.DONE}>{t("start.documentComplete")}</span>
            </>
          ) : (
            <span className="figures text-text-secondary">{t("start.documentDone", { percent, done: status.done, total: status.total })}</span>
          )}
        </span>
      </button>
    </li>
  );
}

/**
 * The intent that opens a document on one person's changes since the previous visit.
 *
 * @param username - the person's login name; absent for a former member, whose changes cannot be asked for by name
 * @param since - when the previous visit ended, or `null`
 * @returns the intent, or `null` when there is nothing to filter by
 */
export function sinceIntent(username: string | undefined, since: string | null): Readonly<Record<string, string>> | null {
  if (username === undefined && since === null) {
    return null;
  }
  return historyIntent({ ...(username === undefined ? {} : { by: username }), ...(since === null ? {} : { since }) });
}

/** One row of "since your last visit": changes of a document's content, or one change of the project's tree. */
type SinceRow = { readonly kind: "content"; readonly at: string; readonly content: VisitChange } | { readonly kind: "tree"; readonly at: string; readonly tree: TreeVisitChange };

/**
 * Says in words what someone changed in the project's tree, such as "Anna moved “Harbor” to Chapters › 01 Harbor".
 *
 * @remarks
 * A place the reader does not see is never named: the sentence then says only what moved.
 *
 * @param row - the change and how many documents it stands for
 * @param name - who made it
 * @param label - the document's name as the page shows it, with its place where its name repeats
 * @param t - the translation function
 * @returns the sentence
 */
export function treeChangeSentence(row: TreeVisitChange, name: string, label: string, t: TFunction): string {
  const { change, count } = row;
  const folder = change.folder?.name ?? "";
  const file = change.file?.name ?? "";
  // Where it went: unknown to the reader, the top, or a folder they see.
  const place = change.to === undefined || change.to.hidden ? null : change.to.location;
  switch (change.kind) {
    case "MOVED":
      if (count > 1) {
        return place === null
          ? t("start.tree.movedMany", { name, count })
          : place === ""
            ? t("start.tree.movedManyToTop", { name, count })
            : t("start.tree.movedManyTo", { name, count, place });
      }
      return place === null
        ? t("start.tree.moved", { name, document: label })
        : place === ""
          ? t("start.tree.movedToTop", { name, document: label })
          : t("start.tree.movedTo", { name, document: label, place });
    case "RENAMED":
      return t("start.tree.renamed", { name, before: change.previousName ?? "", document: label });
    case "DELETED":
      return t("start.tree.deleted", { name, document: label });
    case "RESTORED":
      return t("start.tree.restored", { name, document: label });
    case "FOLDER_CREATED":
      return t("start.tree.folderCreated", { name, folder });
    case "FOLDER_RENAMED":
      return t("start.tree.folderRenamed", { name, before: change.previousName ?? "", folder });
    case "FOLDER_MOVED":
      return place === null
        ? t("start.tree.folderMoved", { name, folder })
        : place === ""
          ? t("start.tree.folderMovedToTop", { name, folder })
          : t("start.tree.folderMovedTo", { name, folder, place });
    case "FOLDER_DELETED":
      return t("start.tree.folderDeleted", { name, folder });
    case "FOLDER_RESTORED":
      return t("start.tree.folderRestored", { name, folder });
    case "FILE_ADDED":
      return t("start.tree.fileAdded", { name, file });
    case "FILE_REPLACED":
      return t("start.tree.fileReplaced", { name, file });
    case "FILE_RENAMED":
      return t("start.tree.fileRenamed", { name, before: change.previousName ?? "", file });
    case "FILE_MOVED":
      return place === null
        ? t("start.tree.fileMoved", { name, file })
        : place === ""
          ? t("start.tree.fileMovedToTop", { name, file })
          : t("start.tree.fileMovedTo", { name, file, place });
    case "FILE_DELETED":
      return t("start.tree.fileDeleted", { name, file });
    case "COMMENT_ADDED":
      return t("start.tree.commentAdded", { name, document: label });
    case "COMMENT_REPLIED":
      return t("start.tree.commentReplied", { name, document: label });
    case "COMMENT_RESOLVED":
      return t("start.tree.commentResolved", { name, document: label });
    case "COMMENT_REOPENED":
      return t("start.tree.commentReopened", { name, document: label });
    default:
      return t("start.changed", { name, document: label });
  }
}

/**
 * "Since your last visit": who else changed which document, and what others changed in the project's tree, the latest
 * first. A row of content opens the document on that person's changes since the visit, for a view that can show them;
 * a row of the tree opens the document, or shows the folder in the explorer; what is gone is told, not offered.
 *
 * @remarks
 * A row carries the module's tile only when the project has several modules, where it tells the content areas apart.
 *
 * @param props - the project, when the previous visit ended, the changes of content and of the tree, the project's
 *   documents, the installed modules, whether the project has several modules, and the current time
 * @returns the section
 */
function SinceVisit({
  projectId,
  since,
  changes,
  tree,
  documents,
  modules,
  several,
  now,
}: {
  projectId: string;
  since: string | null;
  changes: readonly VisitChange[];
  tree: readonly TreeVisitChange[];
  documents: readonly WorkDocument[];
  modules: ModuleInfo[] | undefined;
  several: boolean;
  now: number;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const repeated = useRepeated();
  const titleOf = useDocumentTitles();
  const [all, setAll] = useState(false);
  const rows = useMemo<readonly SinceRow[]>(
    () =>
      [
        ...changes.map((content): SinceRow => ({ kind: "content", at: content.entry.latestAt, content })),
        ...tree.map((row): SinceRow => ({ kind: "tree", at: row.change.at, tree: row })),
      ].sort((a, b) => b.at.localeCompare(a.at)),
    [changes, tree],
  );
  const shown = all ? rows : rows.slice(0, CHANGES_SHOWN);
  const hidden = rows.length - shown.length;
  const look = moduleLooks(modules, i18n.language);
  return (
    <section aria-labelledby="start-since" className="flex flex-col gap-3">
      <h2 id="start-since" className="text-heading">
        {since === null ? null : t("start.sinceVisit", { time: visitTime(since, i18n.language, now) })}
      </h2>
      {rows.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("start.nothingChanged")}</p>
      ) : (
        <ul className="flex flex-col">
          {shown.map((row) => {
            if (row.kind === "tree") {
              return <TreeChangeRow key={row.tree.change.id} projectId={projectId} row={row.tree} documents={documents} look={look} several={several} now={now} />;
            }
            const { entry, document } = row.content;
            const name = entry.user?.displayName ?? t("start.formerMember");
            const documentLook = look(document.module);
            return (
              <li key={`${entry.documentId}:${entry.user?.username ?? ""}`}>
                <button
                  type="button"
                  onClick={() => openOn(document.id, sinceIntent(entry.user?.username, since))}
                  className="-mx-2 flex min-h-11 w-[calc(100%+1rem)] items-center gap-3 rounded-[7px] px-2 py-1.5 text-left outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {entry.user === null ? (
                    <span aria-hidden className="size-6 shrink-0 rounded-full border border-border bg-secondary" />
                  ) : (
                    <Avatar person={entry.user} className="size-6 text-caption" />
                  )}
                  <span className="text-ui min-w-0 flex-1 text-pretty">{t("start.changed", { name, document: documentLabel(document, repeated, titleOf, t) })}</span>
                  {several ? <ModuleMark icon={documentLook.icon} color={documentLook.color} className="hidden sm:inline-flex" /> : null}
                  <time dateTime={entry.latestAt} title={absoluteTime(entry.latestAt, i18n.language)} className="text-caption shrink-0 text-text-secondary">
                    {relativeTime(entry.latestAt, i18n.language, now)}
                  </time>
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {hidden > 0 || (all && rows.length > CHANGES_SHOWN) ? (
        <Button type="button" variant="tertiary" size="sm" className="-ml-3 self-start" aria-expanded={all} onClick={() => setAll((value) => !value)}>
          {all ? t("start.fewerDocuments") : t("start.moreChanges", { count: hidden })}
        </Button>
      ) : null}
    </section>
  );
}

/**
 * One change of the project's tree in "since your last visit": who, what in words, and when. A document that still
 * exists opens, a folder that still exists shows itself in the explorer; what is gone is only told.
 *
 * @param props - the project, the change, the project's documents, the modules' looks, whether the project has several
 *   modules, and the current time
 * @returns the row
 */
function TreeChangeRow({
  projectId,
  row,
  documents,
  look,
  several,
  now,
}: {
  projectId: string;
  row: TreeVisitChange;
  documents: readonly WorkDocument[];
  look: ReturnType<typeof moduleLooks>;
  several: boolean;
  now: number;
}): ReactElement {
  const { t, i18n } = useTranslation();
  const repeated = useRepeated();
  const titleOf = useDocumentTitles();
  const { change, count } = row;
  const name = change.user?.displayName ?? t("start.formerMember");
  const known = change.document === null ? undefined : documents.find((candidate) => candidate.id === change.document?.id);
  const label = known !== undefined ? documentLabel(known, repeated, titleOf, t) : (change.document?.name ?? "");
  const sentence = treeChangeSentence(row, name, label, t);
  const open =
    known !== undefined && count === 1 && change.kind !== "DELETED"
      ? () => openOn(known.id, null)
      : change.folder !== undefined && !change.folder.deleted && change.kind !== "FOLDER_DELETED"
        ? () => requestReveal(projectId, change.folder?.id ?? "")
        : count > 1 && change.to !== undefined && !change.to.hidden && change.to.folder !== null
          ? () => requestReveal(projectId, change.to?.folder ?? "")
          : null;
  const content = (
    <>
      {change.user === null ? <span aria-hidden className="size-6 shrink-0 rounded-full border border-border bg-secondary" /> : <Avatar person={change.user} className="size-6 text-caption" />}
      <span className="text-ui min-w-0 flex-1 text-pretty">{sentence}</span>
      {several && change.module !== null ? <ModuleMark icon={look(change.module).icon} color={look(change.module).color} className="hidden sm:inline-flex" /> : null}
      <time dateTime={change.at} title={absoluteTime(change.at, i18n.language)} className="text-caption shrink-0 text-text-secondary">
        {relativeTime(change.at, i18n.language, now)}
      </time>
    </>
  );
  return (
    <li>
      {open === null ? (
        <div className="-mx-2 flex min-h-11 w-[calc(100%+1rem)] items-center gap-3 px-2 py-1.5">{content}</div>
      ) : (
        <button
          type="button"
          onClick={open}
          className="-mx-2 flex min-h-11 w-[calc(100%+1rem)] items-center gap-3 rounded-[7px] px-2 py-1.5 text-left outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
        >
          {content}
        </button>
      )}
    </li>
  );
}
