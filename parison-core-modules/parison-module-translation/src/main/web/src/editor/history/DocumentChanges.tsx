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
 * The changes drawer: what one person, or everyone, changed in the whole table since a time, opened from the start
 * page's "Since your last visit", with a way from each change to its string.
 *
 * @packageDocumentation
 */

import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import { historyAgents, historyIntentOf, useDocumentHistory, useViewIntent, useViewState } from "@parison/module-sdk";
import type { AgentReference, HistoryIntent } from "@parison/module-sdk";
import { Button, HistoryAgentFilter, HistoryDrawer, TextDiff, cn } from "@parison/ui";
import type { HistoryItem } from "@parison/ui";

import { messages } from "../../messages.ts";
import { textOf } from "../../table.ts";
import type { TranslationTable } from "../../table.ts";
import { displayLanguage } from "../document.ts";
import { revisionsByEntry } from "./changes.ts";
import { entryEvents } from "./events.ts";

/** How many changes one page holds. */
const PAGE_SIZE = 200;

/** The view state key of the open changes drawer and its filter. */
const STATE_KEY = "changes";

/**
 * The classes of the choice between one person's changes and everyone's: the chosen one sits on the selection glass
 * in full ink, and keeps a visible edge in forced colors.
 */
const PRESSABLE =
  "border border-transparent aria-pressed:bg-glass-selected aria-pressed:font-medium aria-pressed:text-foreground "
  + "forced-colors:aria-pressed:border-[Highlight]";

/** The module's translate function. */
type T = ReturnType<typeof messages.useT>;

/**
 * Returns the filter of the open changes drawer, and the function that opens or closes it; shared by the Work view
 * and the grid of one document.
 *
 * @returns the filter, `null` while the drawer is closed, and its setter
 */
export function useChangesDrawer(): readonly [HistoryIntent | null, (filter: HistoryIntent | null) => void] {
  const [filter, setFilter] = useViewState<HistoryIntent | null>(STATE_KEY, null);
  return [filter, setFilter] as const;
}

/**
 * Opens the changes drawer when the view is opened for someone's changes since a time, once per intent.
 */
export function useChangesIntent(): void {
  const intent = useViewIntent();
  const [, setFilter] = useChangesDrawer();
  const applied = useRef<unknown>(null);
  useEffect(() => {
    if (intent === null || applied.current === intent) {
      return;
    }
    applied.current = intent;
    const asked = historyIntentOf(intent);
    if (asked !== null) {
      setFilter(asked);
    }
  }, [intent, setFilter]);
}

/**
 * Names a time for the drawer's heading: weekday and time within the last six days, else the date and time.
 *
 * @param iso - the instant
 * @param language - the interface language
 * @returns the words
 */
function sinceWords(iso: string, language: string): string {
  const at = new Date(iso);
  const recent = Date.now() - at.getTime() < 6 * 24 * 60 * 60 * 1000;
  return new Intl.DateTimeFormat(language, recent ? { weekday: "long", hour: "numeric", minute: "2-digit" } : { dateStyle: "medium", timeStyle: "short" }).format(at);
}

/**
 * Writes the heading of the drawer: whose changes; the time stands under it, so the heading fits the drawer.
 *
 * @param t - the module's translate function
 * @param filter - the person and the time
 * @param name - the person's display name, once a change named it
 * @returns the heading
 */
function titleOf(t: T, filter: HistoryIntent, name: string | null): string {
  const who = name ?? filter.by ?? null;
  return who === null ? t("changes.drawer.title") : t("changes.drawer.titleBy", { name: who });
}

/**
 * The properties of {@link DocumentChanges}.
 */
export interface DocumentChangesProps {
  /** The current table. */
  readonly table: TranslationTable;
  /** Whose changes since when. */
  readonly filter: HistoryIntent;
  /**
   * Shows the changes of another filter: the same time span, for everyone or again for the person the drawer was
   * opened on.
   *
   * @param filter - the new filter
   */
  readonly onFilter: (filter: HistoryIntent) => void;
  /** The interface language. */
  readonly uiLanguage: string;
  /**
   * Goes to a string, in the language of the change.
   *
   * @param entryId - the string
   * @param locale - the language of the changed text, or `null` for a change of the string's details
   */
  readonly onGo: (entryId: string, locale: string | null) => void;
  /** Closes the drawer. */
  readonly onClose: () => void;
  /** Classes that place the drawer. */
  readonly className?: string;
}

/**
 * The changes drawer: every change of the filter's person since its time, across the table, newest first, each with
 * a way to its string.
 *
 * @remarks
 * It answers "what did Aiko change since I was last here?". A text change shows the text before and after in its
 * language; a change of a string's key, note, speaker or maximum length says so. The string's source text leads each
 * change, as the button that goes to the string. Restoring stays in the history of the string itself. Opened on one
 * person, it can switch to everyone's changes in the same time span and back, since what Aiko changed often makes
 * sense only beside what others changed meanwhile.
 *
 * Once an agent's change is among them, a picker narrows the list to one agent's changes ("what did Claude change for
 * Aiko?"); it keeps offering every agent seen so far, so a narrowed list never hides the way back or to another agent.
 *
 * @param props - the table, the filter and what the drawer may do
 * @returns the drawer
 */
export function DocumentChanges(props: DocumentChangesProps): ReactElement {
  const t = messages.useT();
  const { table, filter, uiLanguage, onGo } = props;
  const [agent, setAgent] = useState<string | null>(null);
  const history = useDocumentHistory(["entries"], { pageSize: PAGE_SIZE, ...filter, ...(agent === null ? {} : { agent }) });
  // Every agent seen on any page read stays a choice: a list narrowed to one agent shows only that one.
  const agentsHere = useMemo(() => historyAgents(history.revisions), [history.revisions]);
  const [agents, setAgents] = useState<readonly AgentReference[]>([]);
  useEffect(() => {
    setAgents((seen) => {
      const added = agentsHere.filter((each) => !seen.some((known) => known.connectionId === each.connectionId));
      return added.length === 0 ? seen : [...seen, ...added];
    });
  }, [agentsHere]);
  const headingRef = useRef<HTMLHeadingElement>(null);
  useLayoutEffect(() => {
    headingRef.current?.focus();
  }, []);

  const items = useMemo((): readonly HistoryItem[] => {
    const all: HistoryItem[] = [];
    for (const [entryId, revisions] of revisionsByEntry(history.revisions)) {
      const entry = table.entries.find((each) => each.id === entryId);
      const text = entry === undefined ? null : (textOf(entry, table.sourceLocale) ?? entry.key);
      for (const event of entryEvents(table, entryId, revisions)) {
        const notes: ReactNode[] = [];
        let change: ReactNode;
        let locale: string | null = null;
        if (event.kind === "text") {
          locale = event.locale;
          notes.push(displayLanguage(event.locale, uiLanguage));
          change = event.textChanged ? <TextDiff before={event.before} after={event.after} lang={event.locale} /> : undefined;
        } else {
          notes.push(t(`history.event.${event.field}`));
          change =
            event.field === "created" || event.field === "removed" ? undefined : (
              <TextDiff before={event.before} after={event.after} lang={event.field === "key" ? "zxx" : table.sourceLocale} />
            );
        }
        const target = locale;
        all.push({
          id: event.id,
          at: event.at,
          person: event.user,
          title: (
            <span className="flex min-w-0 flex-wrap items-baseline gap-x-1.5">
              {text === null ? (
                <span>{t("changes.drawer.removed")}</span>
              ) : (
                <Button
                  type="button"
                  variant="link"
                  size="sm"
                  className="h-auto min-w-0 p-0 text-caption"
                  aria-label={t("changes.drawer.go", { text: text.length > 60 ? `${text.slice(0, 59)}…` : text })}
                  onClick={() => onGo(entryId, target)}
                >
                  <span lang={table.sourceLocale} className="truncate">
                    {text.length > 60 ? `${text.slice(0, 59)}…` : text}
                  </span>
                </Button>
              )}
              <span aria-hidden>·</span>
              <span>{notes}</span>
            </span>
          ),
          change,
        });
      }
    }
    return all.sort((left, right) => (left.at === right.at ? 0 : left.at < right.at ? 1 : -1));
  }, [history.revisions, table, uiLanguage, t, onGo]);

  // The person the drawer was opened on stays a choice after switching to everyone, with the name a change gave.
  const [person, setPerson] = useState<{ readonly by: string; readonly name: string | null } | null>(
    filter.by === undefined ? null : { by: filter.by, name: null },
  );
  const found = history.revisions.find((revision) => revision.user !== null && revision.user.username === (filter.by ?? person?.by))?.user?.displayName ?? null;
  useEffect(() => {
    if (filter.by !== undefined && filter.by !== person?.by) {
      setPerson({ by: filter.by, name: null });
    } else if (person !== null && person.name === null && found !== null) {
      setPerson({ by: person.by, name: found });
    }
  }, [filter.by, person, found]);
  const name = filter.by === undefined ? null : (person?.by === filter.by ? person.name : null) ?? found;
  const span: HistoryIntent = filter.since === undefined ? {} : { since: filter.since };
  const since = filter.since === undefined ? null : (
    <p className="text-ui text-text-secondary">{t("changes.drawer.since", { time: sinceWords(filter.since, uiLanguage) })}</p>
  );
  const whose =
    person === null ? null : (
      <div role="group" aria-label={t("changes.drawer.whose")} className="flex flex-wrap gap-1">
        <Button type="button" variant="tertiary" size="sm" className={PRESSABLE} aria-pressed={filter.by === person.by} onClick={() => props.onFilter({ ...span, by: person.by })}>
          {person.name ?? person.by}
        </Button>
        <Button type="button" variant="tertiary" size="sm" className={PRESSABLE} aria-pressed={filter.by === undefined} onClick={() => props.onFilter(span)}>
          {t("changes.drawer.everyone")}
        </Button>
      </div>
    );
  const byAgent = agents.length === 0 && agent === null ? null : <HistoryAgentFilter agents={agents} value={agent} onChange={setAgent} />;
  return (
    <HistoryDrawer
      title={titleOf(t, filter, name)}
      toolbar={
        since === null && whose === null && byAgent === null ? undefined : (
          <div className="flex flex-col gap-2">
            {since}
            {whose}
            {byAgent}
          </div>
        )
      }
      headingRef={headingRef}
      className={cn(props.className)}
      items={items}
      status={history.status}
      onRetry={history.retry}
      hasMore={history.hasMore}
      loadingMore={history.loadingMore}
      onLoadMore={history.loadMore}
      empty={t("changes.drawer.empty")}
      onClose={props.onClose}
    />
  );
}

/** The classes that dock the drawer beside the work, or lay it over the work where there is no room. */
export const DRAWER_PLACE = cn(
  "w-full shrink-0 @min-[48rem]/editor:w-[22.5rem]",
  "@max-[48rem]/editor:absolute @max-[48rem]/editor:inset-0 @max-[48rem]/editor:z-40",
);
