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
 * Server → Modules: what the server runs, what its last restart changed, and what an update asks of its
 * administrators.
 *
 * @packageDocumentation
 */

import { absoluteTime, Button, buttonVariants, ErrorMessage, Loading } from "@parison/ui";
import { toastStore } from "@parison/ui/shell";
import { ArrowDown, ArrowUp, CircleMinus, CirclePlus, Database, History, OctagonX, Puzzle } from "lucide-react";
import { useEffect, useMemo, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { getModules, keys } from "@/api/parison";
import { getServerModules, markActionDone } from "@/api/releases";
import type { ServerModuleAction, ServerModuleChange, ServerModuleDataNote, ServerModules, ServerModuleState } from "@/api/types";
import { invalidate, useResource } from "@/data/resource";
import { changelogPath, sentenceGap, shownText } from "@/news/news";
import { DocumentationLinks, FoldSummary, KindLabel, ownerLooks, type OwnerLook } from "@/news/parts";
import { PlacePage, PlainList, Section } from "@/routes/project/places/parts";

/** The cache key of the administrators' view of the modules. */
export const SERVER_MODULES_KEY = "/api/v1/server/modules";

/** The icon of each change of a restart. */
const CHANGE_ICONS = { INSTALLED: CirclePlus, UPDATED: ArrowUp, DOWNGRADED: ArrowDown, REMOVED: CircleMinus } as const;

/**
 * The Server → Modules page at `/server/modules`, for administrators.
 *
 * @remarks
 * It answers "what did the update do, and what does it ask of me?" in that order: the changes that need an
 * administrator to act, open until one marks them done; what the last restart installed, updated, downgraded or
 * removed; the documents that are converted to a newer data version when opened; every security change of the
 * installed releases, even those that need nothing; and every module with its version, since when the server runs it,
 * and its failures, warnings and untranslated release texts.
 *
 * @returns the page
 */
export function ServerModulesScreen(): ReactElement {
  const { t, i18n } = useTranslation();
  const view = useResource(SERVER_MODULES_KEY, getServerModules);
  const modules = useResource(keys.modules, getModules);
  const looks = useMemo(() => ownerLooks(modules.data, i18n.language), [modules.data, i18n.language]);
  return (
    <PlacePage icon={Puzzle} title={t("serverModules.title")} purpose={t("serverModules.purpose")}>
      {view.status === "error" && view.data === undefined ? (
        <ErrorMessage error={view.error} onRetry={() => invalidate(SERVER_MODULES_KEY)} />
      ) : view.data === undefined ? (
        <Loading />
      ) : (
        <ModulesView view={view.data} looks={looks} />
      )}
    </PlacePage>
  );
}

/**
 * The sections of the page, once the view is read.
 *
 * @param props - the view and how owners look
 * @returns the sections
 */
function ModulesView({ view, looks }: { readonly view: ServerModules; readonly looks: ReturnType<typeof ownerLooks> }): ReactElement {
  const { t, i18n } = useTranslation();
  const open = view.actions.filter((action) => action.done === null);
  const done = view.actions.filter((action) => action.done !== null);
  // A step marked done leaves the list with its button; the focus goes on to the next open step, else to the fold
  // that now holds it, so a keyboard user is never dropped at the start of the page.
  const actions = useRef<HTMLDivElement>(null);
  const refocus = useRef(false);
  useEffect(() => {
    if (refocus.current) {
      refocus.current = false;
      actions.current?.querySelector<HTMLElement>("[data-mark-done], summary")?.focus();
    }
  }, [view]);
  const onDone = (): void => {
    refocus.current = true;
  };
  return (
    <>
      {view.actions.length === 0 ? null : (
        <Section title={t("serverModules.actions")} count={open.length === 0 ? undefined : open.length} hint={open.length === 0 ? t("serverModules.actionsNone") : t("serverModules.actionsHint")}>
          <div ref={actions} className="flex flex-col gap-3">
          {open.length === 0 ? null : (
            <ul className="flex flex-col gap-2">
              {open.map((action) => <ActionRow key={`${action.owner}/${action.version}/${action.entry.id}`} action={action} look={looks(action.owner, action.ownerName)} onDone={onDone} />)}
            </ul>
          )}
          {done.length === 0 ? null : (
            <details className="group/fold">
              <FoldSummary>{t("serverModules.doneEarlier", { count: done.length })}</FoldSummary>
              <ul className="mt-3 flex flex-col gap-2">
                {done.map((action) => <ActionRow key={`${action.owner}/${action.version}/${action.entry.id}`} action={action} look={looks(action.owner, action.ownerName)} onDone={onDone} />)}
              </ul>
            </details>
          )}
          </div>
        </Section>
      )}
      <Section
        title={t("serverModules.restart")}
        hint={view.startedAt === null ? undefined : t("serverModules.restartAt", { time: absoluteTime(view.startedAt, i18n.language) })}
      >
        {view.changes.length === 0 ? (
          <p className="text-ui text-text-secondary">{t("serverModules.noChanges")}</p>
        ) : (
          <PlainList>
            {view.changes.map((change) => <ChangeRow key={change.owner} change={change} look={looks(change.owner, change.name)} />)}
          </PlainList>
        )}
      </Section>
      {view.dataNotes.length === 0 ? null : (
        <Section title={t("serverModules.data")} hint={t("serverModules.dataHint")}>
          <PlainList>
            {view.dataNotes.map((note) => <DataRow key={`${note.owner}/${note.documentType}`} note={note} look={looks(note.owner, note.ownerName)} />)}
          </PlainList>
        </Section>
      )}
      {view.security.length === 0 ? null : (
        <Section title={t("serverModules.security")} hint={t("serverModules.securityHint")}>
          <ul className="flex flex-col gap-2">
            {view.security.map((item) => {
              const look = looks(item.owner, item.ownerName);
              const text = shownText(item.entry.text, i18n.language);
              return (
                <li key={`${item.owner}/${item.version}/${item.entry.id}`} className="flex flex-col gap-1 rounded-[10px] border border-border/70 bg-foreground/[0.03] px-3 py-2.5">
                  <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
                    <KindLabel kind="SECURITY" />
                    <OwnerVersion look={look} version={item.version} />
                  </span>
                  <span lang={text.lang} className="max-w-prose text-ui text-pretty">{text.text}</span>
                  {item.entry.documentation.length === 0 ? null : (
                    <span className="-ms-3 flex flex-wrap gap-1">
                      <DocumentationLinks links={item.entry.documentation} about={text.text} />
                    </span>
                  )}
                </li>
              );
            })}
          </ul>
        </Section>
      )}
      <Section title={t("serverModules.installed")} count={view.owners.length}>
        <PlainList>
          {view.owners.map((owner) => <OwnerRow key={owner.owner} owner={owner} look={looks(owner.owner, owner.name)} />)}
        </PlainList>
      </Section>
    </>
  );
}

/**
 * Names languages by their tags in the reader's language, as a list: "Japanese and German".
 *
 * @param tags - the language tags
 * @param language - the interface language
 * @returns the names
 */
function languageList(tags: readonly string[], language: string): string {
  let names: Intl.DisplayNames | null = null;
  try {
    names = new Intl.DisplayNames([language], { type: "language" });
  } catch {
    // An engine without language names shows the tags.
  }
  const shown = tags.map((tag) => {
    try {
      return names?.of(tag) ?? tag;
    } catch {
      return tag;
    }
  });
  return new Intl.ListFormat(language, { type: "conjunction" }).format(shown);
}

/**
 * An owner's mark, name and a version, as a line inside a row.
 *
 * @param props - the owner's look and the version
 * @returns the line
 */
function OwnerVersion({ look, version }: { readonly look: OwnerLook; readonly version: string }): ReactElement {
  return (
    <span className="inline-flex min-w-0 items-center gap-2 text-caption font-medium text-text-secondary">
      {look.mark}
      <span lang={look.lang} className="truncate">{look.name}</span>
      <span className="figures text-muted-foreground">{version}</span>
    </span>
  );
}

/**
 * A change that needs an administrator: what to do, its documentation, and "Mark done" while it is open, or who
 * marked it done, then quiet, since nobody has to act on it any more.
 *
 * @param props - the change, its owner's look, and what to do once it was marked done
 * @returns the row
 */
function ActionRow({ action, look, onDone }: { readonly action: ServerModuleAction; readonly look: OwnerLook; readonly onDone: () => void }): ReactElement {
  const { t, i18n } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const text = shownText(action.entry.text, i18n.language);
  const title = action.entry.title === undefined ? null : shownText(action.entry.title, i18n.language);
  const markDone = (): void => {
    setBusy(true);
    setFailure(null);
    markActionDone(action.owner, action.version, action.entry.id).then(
      () => {
        toastStore.show({ kind: "success", message: t("serverModules.markedDone") });
        onDone();
        invalidate(SERVER_MODULES_KEY);
      },
      (error: unknown) => setFailure(error),
    ).finally(() => setBusy(false));
  };
  return (
    <li className={action.done === null ? "flex flex-col gap-2 rounded-[10px] border border-state-outdated/45 bg-state-outdated-wash px-3 py-2.5" : "flex flex-col gap-2 rounded-[10px] border border-border/70 px-3 py-2.5"}>
      <div className="flex flex-wrap items-start gap-x-4 gap-y-2">
        <div className="flex min-w-0 flex-1 basis-72 flex-col gap-1">
          <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <KindLabel kind="ACTION_NEEDED" quiet={action.done !== null} />
            <OwnerVersion look={look} version={action.version} />
          </span>
          {title === null ? null : <span lang={title.lang} className="text-ui font-medium">{title.text}</span>}
          <span lang={text.lang} className="max-w-prose text-ui text-pretty">{text.text}</span>
          {action.done === null ? null : (
            <span className="text-caption text-muted-foreground">
              {action.done.by === null
                ? t("serverModules.doneAt", { time: absoluteTime(action.done.at, i18n.language) })
                : t("serverModules.doneBy", { name: action.done.by.displayName, time: absoluteTime(action.done.at, i18n.language) })}
            </span>
          )}
        </div>
      </div>
      {action.entry.documentation.length === 0 && action.done !== null ? null : (
        // The person reads first, then marks done: the documentation comes before the button.
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1.5">
          {action.entry.documentation.length === 0 ? null : (
            <span className="-ms-3 flex flex-wrap gap-1">
              <DocumentationLinks links={action.entry.documentation} about={(title ?? text).text} />
            </span>
          )}
          {action.done === null ? (
            <Button type="button" variant="secondary" size="sm" className="ms-auto" onClick={markDone} disabled={busy} aria-busy={busy ? true : undefined} data-mark-done>
              {t("serverModules.markDone")}
            </Button>
          ) : null}
        </div>
      )}
      {failure === null ? null : <ErrorMessage error={failure} />}
    </li>
  );
}

/**
 * One change of the last restart, as a sentence.
 *
 * @param props - the change and its owner's look
 * @returns the row
 */
function ChangeRow({ change, look }: { readonly change: ServerModuleChange; readonly look: OwnerLook }): ReactElement {
  const { t, i18n } = useTranslation();
  const Icon = CHANGE_ICONS[change.kind];
  return (
    <li className="flex items-center gap-3 py-2.5 text-ui">
      <Icon aria-hidden className="size-4 shrink-0 text-text-secondary" />
      {look.mark}
      <span className="min-w-0 flex-1 text-pretty">
        <span lang={look.lang} className="font-medium">{look.name}</span>
        {sentenceGap(i18n.language)}
        <span className="text-text-secondary">
          {t(`serverModules.change.${change.kind}`, { from: change.from ?? "", to: change.to ?? "" })}
        </span>
      </span>
      {change.kind === "REMOVED" ? null : (
        <Link
          to={changelogPath(undefined, change.owner)}
          aria-label={t("serverModules.changelogOf", { owner: look.name })}
          className={buttonVariants({ variant: "tertiary", size: "sm" })}
        >
          {t("serverModules.changelog")}
        </Link>
      )}
    </li>
  );
}

/**
 * A document type whose documents are converted when opened.
 *
 * @param props - the note and its owner's look
 * @returns the row
 */
function DataRow({ note, look }: { readonly note: ServerModuleDataNote; readonly look: OwnerLook }): ReactElement {
  const { t, i18n } = useTranslation();
  const type = note.documentTypeName === null ? note.documentType : shownText(note.documentTypeName, i18n.language).text;
  return (
    <li className="flex items-start gap-3 py-2.5 text-ui">
      <Database aria-hidden className="mt-0.5 size-4 shrink-0 text-text-secondary" />
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="font-medium">
          {type} <span lang={look.lang} className="font-normal text-text-secondary">· {look.name}</span>
        </span>
        <span className="max-w-prose text-pretty text-text-secondary">
          {t("serverModules.dataNote", { count: note.documentsToUpgrade, version: note.dataVersion, owner: look.name })}
        </span>
      </span>
    </li>
  );
}

/**
 * An installed, failed or removed owner: its version and since when, and what went wrong.
 *
 * @param props - the owner and its look
 * @returns the row
 */
function OwnerRow({ owner, look }: { readonly owner: ServerModuleState; readonly look: OwnerLook }): ReactElement {
  const { t, i18n } = useTranslation();
  return (
    <li className="flex flex-col gap-1.5 py-2.5 text-ui">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        {look.mark}
        <span lang={look.lang} className="font-medium">{look.name}</span>
        {owner.version === null ? null : <span className="figures text-caption text-muted-foreground">{owner.version}</span>}
        {owner.state === "FAILED" ? (
          <span className="inline-flex items-center gap-1.5 text-caption font-medium text-state-problem-text">
            <OctagonX aria-hidden className="size-3.5" />
            {t("serverModules.failed")}
          </span>
        ) : owner.state === "REMOVED" ? (
          <span className="text-caption font-medium text-muted-foreground">{t("serverModules.removed")}</span>
        ) : null}
        <span className="flex-1" />
        {owner.state === "ACTIVE" ? (
          <Link
            to={changelogPath(undefined, owner.owner)}
            aria-label={t("serverModules.changelogOf", { owner: look.name })}
            className={buttonVariants({ variant: "tertiary", size: "sm" })}
          >
            {t("serverModules.changelog")}
          </Link>
        ) : null}
      </div>
      <p className="text-caption text-muted-foreground">
        {owner.since === null ? null : t("serverModules.since", { time: absoluteTime(owner.since, i18n.language) })}
        {owner.previous === null ? null : <>{sentenceGap(i18n.language)}{t("serverModules.previous", { version: owner.previous })}</>}
      </p>
      {owner.problems.length === 0 ? null : (
        <ul className="flex flex-col gap-0.5">
          {owner.problems.map((problem) => (
            <li key={problem} lang="en" className="max-w-prose text-caption text-pretty text-state-problem-text">{problem}</li>
          ))}
        </ul>
      )}
      {owner.warnings.length === 0 ? null : (
        <ul aria-label={t("serverModules.warnings")} className="flex flex-col gap-0.5">
          {owner.warnings.map((warning) => (
            <li key={warning} className="flex max-w-prose items-start gap-1.5 text-caption text-pretty text-state-outdated-text">
              <History aria-hidden className="mt-0.5 size-3.5 shrink-0" />
              <span lang="en">{warning}</span>
            </li>
          ))}
        </ul>
      )}
      {owner.untranslated.length === 0 ? null : (
        <details className="group/fold">
          <FoldSummary small>{t("serverModules.untranslated", { count: owner.untranslated.length })}</FoldSummary>
          <ul className="mt-2 flex flex-col gap-1.5">
            {owner.untranslated.map((missing, index) => {
              const shown = shownText(missing.text, i18n.language);
              return (
                <li key={`${index}:${missing.text.text}`} className="max-w-prose text-caption text-pretty text-muted-foreground">
                  <span lang={shown.lang} className="text-text-secondary">{t("serverModules.quoted", { text: shown.text })}</span>
                  {sentenceGap(i18n.language)}
                  {t("serverModules.lacks", { languages: languageList(missing.languages, i18n.language) })}
                </li>
              );
            })}
          </ul>
        </details>
      )}
    </li>
  );
}
