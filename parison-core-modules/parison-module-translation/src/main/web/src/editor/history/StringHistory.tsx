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
 * A string's history in the editor: the History button and the last change in focus mode, the drawer beside the
 * string, and the History tab of the entry panel.
 *
 * @remarks
 * Everything reads the history of the entry through the SDK, turns it into events (see `events.ts`) and shows them
 * with the kit's history list. Restoring writes the text, its basis and draft mark back as one undoable change saved
 * as a restore; the toast offers Undo, and Ctrl/⌘+Z works as for any edit.
 *
 * @packageDocumentation
 */

import { useLayoutEffect, useMemo, useRef } from "react";
import type { ReactElement, ReactNode, Ref } from "react";

import { actorName, useDocument, useDocumentHistory, useToast } from "@parison/module-sdk";
import type { DocumentHistoryView } from "@parison/module-sdk";
import { Button, HistoryDrawer, HistoryList, Select, StateLabel, TextDiff, Tooltip, relativeTime } from "@parison/ui";
import type { HistoryItem } from "@parison/ui";
import { History } from "lucide-react";

import { messages } from "../../messages.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { TABLE, displayLanguage } from "../document.ts";
import { stateLook } from "../work/words.ts";
import { countFor, entryEvents, eventsIn, restoreText } from "./events.ts";
import type { EntryEvent, HistoryScope, TextEvent } from "./events.ts";

/** How many changes the first page holds: enough for the count on the History button of almost every string. */
const PAGE_SIZE = 100;

/** The module's translate function. */
type T = ReturnType<typeof messages.useT>;

/**
 * A string's history: the SDK's read of the entry's changes and the events made of them.
 */
export interface StringHistory {
  /** The read, with its status and paging. */
  readonly view: DocumentHistoryView;
  /** The events, newest first. */
  readonly events: readonly EntryEvent[];
}

/**
 * Reads the history of one entry, all languages and details together.
 *
 * @param table - the current table
 * @param entryId - the entry
 * @param enabled - whether to read at all
 * @returns the read and its events
 */
export function useStringHistory(table: TranslationTable, entryId: string, enabled = true): StringHistory {
  const view = useDocumentHistory(["entries", { id: entryId }], { pageSize: PAGE_SIZE, enabled });
  const events = useMemo(() => entryEvents(table, entryId, view.revisions), [table, entryId, view.revisions]);
  return { view, events };
}

/**
 * Returns the restore action of an event, which writes the text back and offers Undo in a toast.
 *
 * @param entryId - the entry
 * @param uiLanguage - the interface language, for the language name and the time in the toast
 * @returns the action
 */
function useRestore(entryId: string, uiLanguage: string): (event: TextEvent) => void {
  const document = useDocument(TABLE);
  const documentRef = useRef(document);
  useLayoutEffect(() => {
    documentRef.current = document;
  }, [document]);
  const toast = useToast();
  const t = messages.useT();
  return (event) => {
    const target = event.restore;
    if (target === undefined) {
      return;
    }
    documentRef.current.change((current) => restoreText(current, entryId, event.locale, target), {
      label: t("history.change"),
      kind: "restore",
    });
    const time = new Intl.DateTimeFormat(uiLanguage, { dateStyle: "medium", timeStyle: "short" }).format(new Date(event.at));
    toast({
      message: t("history.restored", { language: displayLanguage(event.locale, uiLanguage), time }),
      kind: "success",
      action: { label: t("history.undo"), run: () => documentRef.current.history.undo() },
    });
  };
}

/**
 * Turns events into the kit's history items.
 *
 * @param t - the module's translate function
 * @param shown - the events to show, with the source changes beside one language marked
 * @param context - the table, whether the person may edit, the interface language, whether to name each event's
 *   language, and the restore action
 * @returns the items
 */
function itemsOf(
  t: T,
  shown: readonly { readonly event: EntryEvent; readonly aside: boolean }[],
  context: { readonly table: TranslationTable; readonly canEdit: boolean; readonly uiLanguage: string; readonly nameLanguage: boolean; readonly restore: (event: TextEvent) => void },
): readonly HistoryItem[] {
  const latest = new Set<string>();
  return shown.map(({ event, aside }) => {
    const person = event.user;
    if (event.kind === "detail") {
      const title = t(`history.event.${event.field}`);
      const change =
        event.field === "created" || event.field === "removed" ? undefined : (
          <TextDiff before={event.before} after={event.after} lang={event.field === "key" ? "zxx" : context.table.sourceLocale} />
        );
      return { id: event.id, at: event.at, person, title, change };
    }
    const language = displayLanguage(event.locale, context.uiLanguage);
    if (aside) {
      return {
        id: event.id,
        at: event.at,
        person,
        aside: true,
        title: t("history.event.sourceChanged"),
        change: <TextDiff before={event.before} after={event.after} lang={event.locale} />,
      };
    }
    // The newest event of a language is the text as it is now: restoring it would change nothing.
    const isLatest = !latest.has(event.locale);
    latest.add(event.locale);
    const notes: ReactNode[] = [];
    if (context.nameLanguage) {
      notes.push(language);
    }
    if (event.change === "restore") {
      notes.push(t("history.event.restored"));
    } else if (event.change === "import") {
      notes.push(t("history.event.imported"));
    }
    if (event.returned !== null) {
      notes.push(t("history.event.returned", { reason: event.returned }));
    }
    if (event.older) {
      notes.push(t("history.event.older"));
    }
    return {
      id: event.id,
      at: event.at,
      person,
      title: notes.length === 0 ? undefined : notes.join(" · "),
      state: event.state === null ? undefined : <StateLabel state={event.state} label={stateLook(t, event.state)} />,
      change: event.textChanged ? <TextDiff before={event.before} after={event.after} lang={event.locale} /> : undefined,
      onRestore: context.canEdit && !isLatest && event.restore !== undefined ? () => context.restore(event) : undefined,
    };
  });
}

/**
 * The props of {@link HistoryButton}.
 */
export interface HistoryButtonProps {
  /** The history of the string. */
  readonly history: StringHistory;
  /** The language whose changes the button counts. */
  readonly locale: string;
  /** Whether the drawer is open. */
  readonly open: boolean;
  /** Opens or closes the drawer. */
  readonly onToggle: () => void;
  /** Receives the button, which takes the focus back when the drawer closes. */
  readonly ref?: Ref<HTMLButtonElement>;
}

/**
 * The "History (n)" button of the target header, counting this language's changes.
 *
 * @param props - the history, the language and the drawer's state
 * @returns the button
 */
export function HistoryButton({ ref, ...props }: HistoryButtonProps): ReactElement {
  const t = messages.useT();
  const count = countFor(props.history.events, props.locale);
  const label =
    props.history.view.status !== "ready" || count === 0
      ? t("history.buttonEmpty")
      : props.history.view.hasMore
        ? t("history.buttonMore", { count })
        : t("history.button", { count });
  return (
    <Tooltip content={t("history.shortcut")}>
      <Button
        ref={ref}
        type="button"
        variant="tertiary"
        size="sm"
        className="h-7 px-2"
        aria-expanded={props.open}
        aria-keyshortcuts="Alt+Shift+H"
        onClick={props.onToggle}
      >
        <History aria-hidden />
        {label}
      </Button>
    </Tooltip>
  );
}

/**
 * The one-glance answer to "who changed this": the person and how long ago, for one language's text.
 *
 * @param props - the history, the language and the interface language
 * @returns the line, or `null` before the history is read or when nobody changed the text
 */
export function LastChange(props: { readonly history: StringHistory; readonly locale: string; readonly uiLanguage: string }): ReactElement | null {
  const t = messages.useT();
  const last = props.history.events.find((event) => event.kind === "text" && event.locale === props.locale);
  if (last === undefined) {
    return null;
  }
  return (
    <span className="text-caption text-text-secondary">
      {t("history.lastChange", { name: last.user === null ? t("history.formerMember") : actorName(last.user, props.uiLanguage), time: relativeTime(last.at, props.uiLanguage) })}
    </span>
  );
}

/**
 * The props of {@link TextHistoryDrawer}.
 */
export interface TextHistoryDrawerProps {
  /** The current table. */
  readonly table: TranslationTable;
  /** The string. */
  readonly entry: TranslationEntry;
  /** The language the drawer was opened for. */
  readonly locale: string;
  /** The history of the string. */
  readonly history: StringHistory;
  /** Which changes to show. */
  readonly scope: "language" | "all" | "source";
  /**
   * Changes which changes to show.
   *
   * @param scope - the new choice
   */
  readonly onScope: (scope: "language" | "all" | "source") => void;
  /** Whether the person may change the table. */
  readonly canEdit: boolean;
  /** The interface language. */
  readonly uiLanguage: string;
  /** Closes the drawer. */
  readonly onClose: () => void;
  /** Receives the heading, which takes the focus when the drawer opens. */
  readonly headingRef?: Ref<HTMLHeadingElement>;
  /** Classes that place the drawer. */
  readonly className?: string;
}

/**
 * The history drawer of one text, opened from focus mode: this language's changes with the source changes that
 * explain them, or every language, or the source.
 *
 * @param props - the string, the language, its history and the drawer's controls
 * @returns the drawer
 */
export function TextHistoryDrawer(props: TextHistoryDrawerProps): ReactElement {
  const t = messages.useT();
  const restore = useRestore(props.entry.id, props.uiLanguage);
  const { table, locale } = props;
  const isSource = locale === table.sourceLocale;
  const scope: HistoryScope = props.scope === "language" ? { kind: "language", locale } : props.scope === "source" ? { kind: "source" } : { kind: "all" };
  const shown = eventsIn(props.history.events, scope, table.sourceLocale);
  const source = props.entry.texts[table.sourceLocale]?.text ?? props.entry.key;
  const choices = isSource ? (["language", "all"] as const) : (["language", "all", "source"] as const);
  const items = itemsOf(t, shown, { table, canEdit: props.canEdit, uiLanguage: props.uiLanguage, nameLanguage: props.scope !== "language", restore });
  return (
    <HistoryDrawer
      title={t("history.title", { language: displayLanguage(locale, props.uiLanguage), text: source.length > 40 ? `${source.slice(0, 39)}…` : source })}
      headingRef={props.headingRef}
      className={props.className}
      toolbar={
        <div role="radiogroup" aria-label={t("history.filter.label")} className="flex flex-wrap gap-1">
          {choices.map((choice) => (
            <Button
              key={choice}
              type="button"
              role="radio"
              aria-checked={props.scope === choice}
              variant={props.scope === choice ? "secondary" : "tertiary"}
              size="sm"
              className="h-7 px-2.5"
              onClick={() => props.onScope(choice)}
            >
              {t(`history.filter.${choice}`)}
            </Button>
          ))}
        </div>
      }
      items={items}
      status={props.history.view.status}
      onRetry={props.history.view.retry}
      hasMore={props.history.view.hasMore}
      loadingMore={props.history.view.loadingMore}
      onLoadMore={props.history.view.loadMore}
      empty={props.scope === "language" ? t("history.emptyLanguage") : undefined}
      onClose={props.onClose}
    />
  );
}

/**
 * The History tab of the entry panel: every language of the entry and its details, with a language filter.
 *
 * @param props - the table, the entry, its history, the chosen language filter, whether the person may edit and the
 *   interface language
 * @returns the tab's content
 */
export function EntryHistory(props: {
  readonly table: TranslationTable;
  readonly entry: TranslationEntry;
  readonly history: StringHistory;
  readonly filter: string;
  readonly onFilter: (filter: string) => void;
  readonly canEdit: boolean;
  readonly uiLanguage: string;
}): ReactElement {
  const t = messages.useT();
  const { table } = props;
  const history = props.history;
  const restore = useRestore(props.entry.id, props.uiLanguage);
  const filter = props.filter === "" || (props.filter !== "all" && !table.locales.includes(props.filter)) ? "all" : props.filter;
  const scope: HistoryScope = filter === "all" ? { kind: "all" } : filter === table.sourceLocale ? { kind: "source" } : { kind: "language", locale: filter };
  const items = itemsOf(t, eventsIn(history.events, scope, table.sourceLocale), {
    table,
    canEdit: props.canEdit,
    uiLanguage: props.uiLanguage,
    nameLanguage: filter === "all",
    restore,
  });
  const options = [
    { value: "all", label: t("history.filter.everything") },
    ...table.locales.map((tag) => ({
      value: tag,
      label: tag === table.sourceLocale ? `${displayLanguage(tag, props.uiLanguage)} · ${t("history.filter.source")}` : displayLanguage(tag, props.uiLanguage),
    })),
  ];
  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="shrink-0 border-b border-border px-4 py-2">
        <Select value={filter} onValueChange={props.onFilter} options={options} aria-label={t("history.filter.label")} />
      </div>
      <HistoryList
        className="flex-1"
        items={items}
        status={history.view.status}
        onRetry={history.view.retry}
        hasMore={history.view.hasMore}
        loadingMore={history.view.loadingMore}
        onLoadMore={history.view.loadMore}
        empty={filter === "all" ? undefined : t("history.emptyLanguage")}
      />
    </div>
  );
}
