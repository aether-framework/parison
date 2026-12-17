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
 * The queue pane of the Work view: what is left in the working language, by queue with counts, and the strings of the
 * chosen queue.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { Avatar, Button, StateIcon, cn, relativeTime } from "@parison/ui";
import type { LivePerson } from "@parison/module-sdk";
import type { StateName } from "@parison/ui";
import { Check, ChevronDown, List, ListChecks, Search, UserRound } from "lucide-react";

import { messages } from "../../messages.ts";
import { textState } from "../../states.ts";
import { isApproved, textOf } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { nameInSentence } from "../people/names.ts";
import { listLook } from "./queues.ts";
import type { ListId } from "./queues.ts";
import { queueName, stateLook } from "./words.ts";

/**
 * The properties of {@link Queues}.
 */
export interface QueuesProps {
  /** The others on each string, by entry id; the list shows them on its rows. */
  readonly peers: ReadonlyMap<string, readonly LivePerson[]>;
  /** The table. */
  readonly table: TranslationTable;
  /** The language whose work is shown. */
  readonly locale: string;
  /** The name of that language in the interface language. */
  readonly languageName: string;
  /** The lists to offer, in order. */
  readonly lists: readonly ListId[];
  /** The number of strings in each list. */
  readonly counts: Readonly<Partial<Record<ListId, number>>>;
  /** The chosen list. */
  readonly list: ListId;
  /** The strings of the chosen list, in order, as far as the search lets them through. */
  readonly entries: readonly TranslationEntry[];
  /** The id of the string in focus, or `null`. */
  readonly selected: string | null;
  /** What the search field holds. */
  readonly query: string;
  /**
   * Chooses a list.
   *
   * @param list - the list
   */
  readonly onList: (list: ListId) => void;
  /**
   * Puts a string in focus.
   *
   * @param id - the entry id
   */
  readonly onSelect: (id: string) => void;
  /** Called when Enter on a string asks for the text field. */
  readonly onEnter: () => void;
  /**
   * Changes the search.
   *
   * @param query - the new search
   */
  readonly onQuery: (query: string) => void;
  /** A request counter: each increase moves the keyboard focus to the list of strings. */
  readonly focusRequest: number;
  /** The time of the person's own latest change by entry id, for the strings they changed last. */
  readonly mine: ReadonlyMap<string, string>;
  /** Whether only the person's own changes are listed. */
  readonly onlyMine: boolean;
  /**
   * Lists only the person's own changes, or every string again.
   *
   * @param only - whether to list only theirs
   */
  readonly onOnlyMine: (only: boolean) => void;
  /** The ids of the selected strings. */
  readonly selection: ReadonlySet<string>;
  /** Selects every string listed, for the bulk actions; absent when the person may not change the table. */
  readonly onSelectAll?: () => void;
  /** The interface language, for the times. */
  readonly uiLanguage: string;
}

/**
 * The look of a list's icon.
 *
 * @param list - the list
 * @returns the kit state, or `null` for *All strings*, which has none
 */
function iconOf(list: ListId): StateName | null {
  const look = listLook(list);
  return look === "all" ? null : look;
}

/**
 * The queue pane: the lists with their counts, then the strings of the chosen one.
 *
 * @remarks
 * The lists are one group of buttons: Tab reaches the chosen list and the lists with strings in them, and the arrow
 * keys move between all of them, empty ones included. The strings are a listbox: the arrow keys move the focus pane
 * along, Enter puts the caret into the text field. A string shows its source text first, the text a translator
 * recognizes, with the speaker and the key beneath.
 *
 * @param props - the lists, the strings and what the pane may do
 * @returns the pane
 */
export function Queues(props: QueuesProps): ReactElement {
  const t = messages.useT();
  const { table, locale, list, entries, selected } = props;
  const listId = useId();
  const searchId = useId();
  const listRef = useRef<HTMLUListElement>(null);
  const groupRef = useRef<HTMLDivElement>(null);
  // On narrow widths the strings fold away under the queues; the person opens them when they look for one.
  const [unfolded, setUnfolded] = useState(false);
  const folded = unfolded ? "block" : "hidden";
  const firstDraft = list === "to-translate" ? entries.findIndex((entry) => textState(table, entry, locale) === "draft") : -1;
  const afterDrafts = firstDraft < 0 ? -1 : entries.findIndex((entry, index) => index > firstDraft && textState(table, entry, locale) !== "draft");

  useEffect(() => {
    if (props.focusRequest > 0) {
      listRef.current?.focus();
    }
  }, [props.focusRequest]);

  // The selected string stays in view while the arrow keys move it.
  useEffect(() => {
    if (selected === null) {
      return;
    }
    const option = listRef.current?.querySelector<HTMLElement>(`[data-entry="${CSS.escape(selected)}"]`);
    option?.scrollIntoView?.({ block: "nearest" });
  }, [selected]);

  const onGroupKey = (event: KeyboardEvent<HTMLDivElement>): void => {
    if (event.key !== "ArrowDown" && event.key !== "ArrowUp") {
      return;
    }
    const buttons = [...(groupRef.current?.querySelectorAll<HTMLButtonElement>("button[data-list]") ?? [])];
    const at = buttons.findIndex((button) => button === document.activeElement);
    const next = buttons[at + (event.key === "ArrowDown" ? 1 : -1)];
    if (next !== undefined) {
      event.preventDefault();
      next.focus();
    }
  };

  const onListKey = (event: KeyboardEvent<HTMLUListElement>): void => {
    const at = entries.findIndex((entry) => entry.id === selected);
    let next: TranslationEntry | undefined;
    if (event.key === "ArrowDown") {
      next = entries[Math.min(entries.length - 1, at + 1)];
    } else if (event.key === "ArrowUp") {
      next = entries[Math.max(0, at - 1)];
    } else if (event.key === "Home") {
      next = entries[0];
    } else if (event.key === "End") {
      next = entries.at(-1);
    } else if (event.key === "Enter") {
      event.preventDefault();
      props.onEnter();
      return;
    } else {
      return;
    }
    event.preventDefault();
    if (next !== undefined) {
      props.onSelect(next.id);
    }
  };

  return (
    <div className="flex min-h-0 min-w-0 flex-col">
      <div
        ref={groupRef}
        role="group"
        aria-label={t("work.queues.label", { language: props.languageName })}
        onKeyDown={onGroupKey}
        className="flex flex-row gap-1 overflow-x-auto px-2 py-2 [mask-image:linear-gradient(to_right,black_calc(100%-2rem),transparent)] @3xl/editor:[mask-image:none] @3xl/editor:flex-col @3xl/editor:gap-px @3xl/editor:overflow-visible @3xl/editor:pb-1"
      >
        {props.lists.map((each) => {
          const count = props.counts[each] ?? 0;
          const icon = iconOf(each);
          const chosen = each === list;
          return (
            <button
              key={each}
              type="button"
              data-list={each}
              aria-pressed={chosen}
              tabIndex={chosen || (count > 0 && each !== "all" && each !== "done") ? 0 : -1}
              onClick={() => props.onList(each)}
              className={cn(
                "flex h-8 shrink-0 items-center gap-2 rounded-md px-2 text-start text-ui outline-none @3xl/editor:min-w-0 @3xl/editor:shrink",
                "hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring",
                each === "all" && "@3xl/editor:mt-1 @3xl/editor:border-t @3xl/editor:border-border @3xl/editor:pt-px",
                chosen ? "bg-glass-selected font-medium text-foreground" : "text-text-secondary",
              )}
            >
              {icon === null ? <List aria-hidden className="size-3.5 shrink-0 text-muted-foreground" /> : <StateIcon state={icon} />}
              <span className="whitespace-nowrap @3xl/editor:min-w-0 @3xl/editor:flex-1 @3xl/editor:truncate">{queueName(t, each)}</span>
              <span
                className={cn(
                  "figures text-caption",
                  count === 0 || icon === null || icon === "done" ? "text-muted-foreground" : textClass(icon),
                )}
              >
                {count}
              </span>
            </button>
          );
        })}
      </div>

      <button
        type="button"
        aria-expanded={unfolded}
        aria-controls={listId}
        onClick={() => setUnfolded((current) => !current)}
        className="mx-2 mb-2 flex h-8 items-center gap-1.5 rounded-md px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring @3xl/editor:hidden"
      >
        <ChevronDown aria-hidden className={cn("size-3.5 transition-transform motion-reduce:transition-none", unfolded && "rotate-180")} />
        {t("work.queues.toggle", { count: entries.length })}
      </button>
      <div className={cn("relative mx-2 mt-1 mb-1.5 @3xl/editor:block", folded)}>
        <label htmlFor={searchId} className="sr-only">
          {t("work.queues.search")}
        </label>
        <Search aria-hidden className="pointer-events-none absolute start-2.5 top-1/2 size-3.5 -translate-y-1/2 text-muted-foreground" />
        <input
          id={searchId}
          type="search"
          data-work-search=""
          value={props.query}
          placeholder={t("work.queues.search")}
          onChange={(event) => props.onQuery(event.target.value)}
          className="h-8 w-full rounded-md border border-field-edge bg-glass-solid ps-8 pe-2 text-ui text-foreground placeholder:text-muted-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
        />
      </div>

      {props.mine.size > 0 || props.onlyMine || (props.onSelectAll !== undefined && entries.length > 1) ? (
        <div className={cn("mx-2 mb-1.5 flex flex-wrap items-center gap-1 @3xl/editor:flex", folded)}>
          {props.mine.size > 0 || props.onlyMine ? (
            <Button
              type="button"
              variant={props.onlyMine ? "secondary" : "tertiary"}
              size="sm"
              aria-pressed={props.onlyMine}
              className="h-7 px-2"
              onClick={() => props.onOnlyMine(!props.onlyMine)}
            >
              <UserRound aria-hidden />
              {t("changes.onlyMine")}
            </Button>
          ) : null}
          {props.onSelectAll !== undefined && entries.length > 1 ? (
            <Button
              type="button"
              variant="tertiary"
              size="sm"
              className="ms-auto h-7 px-2"
              aria-label={t("changes.selectAllLabel", { n: entries.length, queue: queueName(t, list) })}
              onClick={props.onSelectAll}
            >
              <ListChecks aria-hidden />
              {t("changes.selectAll", { n: entries.length })}
            </Button>
          ) : null}
        </div>
      ) : null}

      {entries.length === 0 ? (
        <p className={cn("px-4 py-3 text-ui text-muted-foreground @3xl/editor:block", folded)}>
          {props.onlyMine && props.query.trim() === ""
            ? t("changes.noneMine")
            : props.query.trim() === ""
              ? t("work.queues.empty")
              : t("work.queues.noMatch", { query: props.query.trim() })}
        </p>
      ) : (
        <ul
          ref={listRef}
          id={listId}
          role="listbox"
          tabIndex={0}
          aria-label={t("work.queues.strings", { queue: queueName(t, list), language: props.languageName })}
          aria-activedescendant={selected === null ? undefined : `${listId}-${selected}`}
          onKeyDown={onListKey}
          className={cn("max-h-72 min-h-0 flex-1 overflow-y-auto px-2 pb-2 outline-none @3xl/editor:block @3xl/editor:max-h-none", folded, "group/list focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring")}
        >
          {entries.map((entry, index) => {
            const state = textState(table, entry, locale);
            const text = entry.texts[locale];
            const look = state === "done" && text !== undefined && isApproved(text) ? "approved" : state;
            const heading =
              index === firstDraft ? t("work.queues.started") : index === afterDrafts ? t("work.queues.notStarted") : null;
            const changedAt = props.mine.get(entry.id);
            const picked = props.selection.has(entry.id);
            const here = props.peers.get(entry.id) ?? [];
            return (
              <li key={entry.id} role="presentation">
                {heading === null ? null : (
                  <p aria-hidden className="px-2 pt-2 pb-1 text-caption text-muted-foreground">
                    {heading}
                  </p>
                )}
                <div
                  id={`${listId}-${entry.id}`}
                  role="option"
                  aria-selected={entry.id === selected}
                  data-entry={entry.id}
                  onClick={() => props.onSelect(entry.id)}
                  className={cn(
                    "grid min-h-11 cursor-default gap-x-2 rounded-md px-2 py-1.5",
                    picked ? "grid-cols-[1rem_minmax(0,1fr)_1rem]" : "grid-cols-[1rem_minmax(0,1fr)]",
                    // While the list has the keyboard, the option it points at carries a ring of its own, not only a tint.
                    entry.id === selected
                      ? "bg-glass-selected group-focus-visible/list:ring-2 group-focus-visible/list:ring-inset group-focus-visible/list:ring-ring"
                      : "hover:bg-glass-hover",
                  )}
                >
                  <StateIcon state={look} label={stateLook(t, look)} className="mt-0.5" />
                  <span className="min-w-0">
                    <span lang={table.sourceLocale} dir="auto" className="block truncate text-ui font-medium text-foreground">
                      {textOf(entry, table.sourceLocale) ?? t("work.queues.noSource")}
                    </span>
                    <span className="flex min-w-0 items-center gap-1 text-caption text-muted-foreground">
                      {entry.speaker === undefined ? null : <span className="shrink-0">{entry.speaker} ·</span>}
                      <span className="min-w-0 truncate font-mono">{entry.key}</span>
                    </span>
                    {changedAt === undefined ? null : (
                      <span className="block truncate text-caption text-text-secondary">
                        {t("changes.byYou", { time: relativeTime(changedAt, props.uiLanguage) })}
                      </span>
                    )}
                  </span>
                  {picked ? <Check role="img" aria-label={t("changes.selected")} className="mt-0.5 size-3.5 text-primary" /> : null}
                  {here.length === 0 ? null : (
                    <span className="col-span-full flex items-center gap-1.5 ps-6 text-caption text-text-secondary" data-entry-peers="">
                      <Avatar person={here[0] as LivePerson} className="size-5 border-2 border-live text-[0.75rem] forced-colors:border-[CanvasText]" />
                      <span className="truncate">{t("work.queues.here", { names: here.map((person) => nameInSentence(person, props.uiLanguage)).join(", "), count: here.length })}</span>
                    </span>
                  )}

                </div>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

/**
 * The text color of a state, for a count beside its icon.
 *
 * @param state - the state
 * @returns the class
 */
function textClass(state: StateName): string {
  switch (state) {
    case "missing":
      return "text-state-missing-text";
    case "outdated":
      return "text-state-outdated-text";
    case "problem":
      return "text-state-problem-text";
    default:
      return "text-state-progress-text";
  }
}
