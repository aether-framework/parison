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
 * The history of a thing, as people read it: who changed it, when, from what to what, and a way back.
 *
 * @remarks
 * Three pieces, generic over what changed:
 *
 * - {@link TextDiff} shows how one text became another, by word or, for Japanese, Chinese and Korean, by grapheme.
 * - {@link HistoryList} shows a list of changes newest first, grouped by day, each with the person, the time, an
 *   optional state and whatever the caller renders as the change, with "Restore this" where the caller allows it.
 *   ↑ and ↓ move between changes, Enter on a change moves to its Restore.
 * - {@link HistoryDrawer} puts the list into the 360 px drawer docked beside the work, with a heading, a place for
 *   a filter and a close button; Escape closes it.
 * - {@link HistoryAgentFilter} narrows the list to one agent's changes, for skimming what an agent did.
 *
 * A module turns its content history (`useDocumentHistory` of `@parison/module-sdk`) into {@link HistoryItem}s: it
 * decides which changes belong together, how to name them and what restoring means.
 *
 * @packageDocumentation
 */

import { useId, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode, Ref } from "react";
import { History as HistoryIcon, RotateCcw, X } from "lucide-react";
import { actorName, useHistoryRetention, type AgentReference } from "@parison/module-sdk";

import { Avatar } from "../controls/avatar.tsx";
import type { AvatarPerson } from "../controls/avatar.tsx";
import { Button } from "../controls/button.tsx";
import { Select } from "../controls/select.tsx";
import { cn } from "../lib/cn.ts";
import { relativeTime } from "../lib/format.ts";
import { IconButton } from "../controls/icon-button.tsx";
import { usePageLanguage } from "../lib/messages.ts";
import { diffText, isDenseDiff } from "../lib/text-diff.ts";

/** The history's own strings, by interface language. */
const STRINGS = {
  en: {
    close: "Close the history",
    today: "Today",
    yesterday: "Yesterday",
    restore: "Restore this",
    formerMember: "A former member",
    loading: "Loading the history…",
    failed: "The history could not be loaded.",
    retry: "Try again",
    older: "Show older changes",
    loadingOlder: "Loading older changes…",
    empty: "No changes yet.",
    retention: "Changes are kept for {{days}} days, at most the latest {{max}} of each value.",
    retentionDay: "Changes are kept for 1 day, at most the latest {{max}} of each value.",
    retentionHours: "Changes are kept for less than a day, at most the latest {{max}} of each value.",
    nothing: "empty",
    removed: "removed",
    added: "added",
    showFull: "Show full texts",
    hideFull: "Hide full texts",
    before: "Before",
    after: "After",
    tooLarge: "Too long to keep ({{size}} KB)",
    agentFilter: "Changes by",
    agentEveryone: "Everyone’s changes",
  },
  de: {
    close: "Verlauf schließen",
    today: "Heute",
    yesterday: "Gestern",
    restore: "Diese Fassung wiederherstellen",
    formerMember: "Ein ehemaliges Mitglied",
    loading: "Verlauf wird geladen …",
    failed: "Der Verlauf konnte nicht geladen werden.",
    retry: "Erneut versuchen",
    older: "Ältere Änderungen zeigen",
    loadingOlder: "Ältere Änderungen werden geladen …",
    empty: "Noch keine Änderungen.",
    retention: "Änderungen bleiben {{days}} Tage erhalten, von jedem Wert höchstens die letzten {{max}}.",
    retentionDay: "Änderungen bleiben 1 Tag erhalten, von jedem Wert höchstens die letzten {{max}}.",
    retentionHours: "Änderungen bleiben weniger als einen Tag erhalten, von jedem Wert höchstens die letzten {{max}}.",
    nothing: "leer",
    removed: "entfernt",
    added: "hinzugefügt",
    showFull: "Ganze Texte zeigen",
    hideFull: "Ganze Texte ausblenden",
    before: "Vorher",
    after: "Nachher",
    tooLarge: "Zu lang zum Aufbewahren ({{size}} KB)",
    agentFilter: "Änderungen von",
    agentEveryone: "Änderungen aller",
  },
  ja: {
    close: "履歴を閉じる",
    today: "今日",
    yesterday: "昨日",
    restore: "この版に戻す",
    formerMember: "以前のメンバー",
    loading: "履歴を読み込み中…",
    failed: "履歴を読み込めませんでした。",
    retry: "再試行",
    older: "以前の変更を表示",
    loadingOlder: "以前の変更を読み込み中…",
    empty: "まだ変更はありません。",
    retention: "変更は {{days}} 日間保存されます（各値につき最新 {{max}} 件まで）。",
    retentionDay: "変更は 1 日間保存されます（各値につき最新 {{max}} 件まで）。",
    retentionHours: "変更は 1 日未満だけ保存されます（各値につき最新 {{max}} 件まで）。",
    nothing: "空",
    removed: "削除",
    added: "追加",
    showFull: "全文を表示",
    hideFull: "全文を隠す",
    before: "変更前",
    after: "変更後",
    tooLarge: "長すぎるため保存されていません（{{size}} KB）",
    agentFilter: "変更者",
    agentEveryone: "すべての変更",
  },
} as const;

/** A key of the history's strings. */
type HistoryKey = keyof (typeof STRINGS)["en"];

/**
 * Returns the history's strings in the page's language, English for a language it does not have.
 *
 * @returns the translate function and the language
 */
function useHistoryStrings(): { readonly t: (key: HistoryKey, values?: Readonly<Record<string, string | number>>) => string; readonly language: string } {
  const language = usePageLanguage();
  return useMemo(() => {
    const base = language.split("-")[0] ?? "en";
    const catalog: Readonly<Record<HistoryKey, string>> = base === "de" ? STRINGS.de : base === "ja" ? STRINGS.ja : STRINGS.en;
    return {
      language,
      t: (key, values) => catalog[key].replace(/\{\{(\w+)\}\}/g, (placeholder: string, name: string) => String(values?.[name] ?? placeholder)),
    };
  }, [language]);
}

// ---------------------------------------------------------------------------------------------------------------
// TextDiff

/**
 * The props of {@link TextDiff}.
 */
export interface TextDiffProps {
  /** The earlier text; `null` when there was none. */
  readonly before: string | null;
  /** The later text; `null` when it was removed. */
  readonly after: string | null;
  /** The texts' language, as a BCP 47 tag: decides between words and graphemes, and sets `lang`. */
  readonly lang: string;
  /**
   * Shows a change that is mostly rewritten as the two whole texts at once instead of offering the button.
   *
   * @defaultValue false
   */
  readonly full?: boolean;
  /** Classes for the outer element. */
  readonly className?: string;
}

/**
 * Shows how one text became another: removed parts struck through in the problem color, added parts underlined in
 * the done color, the rest as it was.
 *
 * @remarks
 * A text that did not exist before, or no longer exists, shows the word "empty" on that side. When most of the text
 * changed in many places, a "Show full texts" button sets the old and the new text one above the other, which reads
 * better than a patchwork. Screen readers hear "removed" and "added" before each changed part.
 *
 * @example
 * ```tsx
 * <TextDiff before="火を灯せ！" after="灯火を上げろ！" lang="ja" />
 * ```
 *
 * @param props - the texts and their language
 * @returns the difference
 */
export function TextDiff(props: TextDiffProps): ReactElement {
  const { t } = useHistoryStrings();
  const [showFull, setShowFull] = useState(props.full ?? false);
  const parts = useMemo(() => diffText(props.before ?? "", props.after ?? "", props.lang), [props.before, props.after, props.lang]);
  const dense = isDenseDiff(parts);
  const empty = <span className="text-text-secondary italic">({t("nothing")})</span>;

  if (props.before === null || props.after === null || props.before === "" || props.after === "") {
    return (
      <p lang={props.lang} dir="auto" className={cn("min-w-0 whitespace-pre-wrap text-ui text-foreground [overflow-wrap:anywhere]", props.className)}>
        {props.before === null || props.before === "" ? empty : <del className="text-state-problem-text decoration-1">{props.before}</del>}
        <span aria-hidden className="px-1.5 text-text-secondary">→</span>
        {props.after === null || props.after === "" ? empty : <ins className="text-state-done-text underline decoration-1 underline-offset-[3px]">{props.after}</ins>}
      </p>
    );
  }

  return (
    <div className={cn("flex min-w-0 flex-col gap-1", props.className)}>
      {showFull ? (
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-1 text-ui">
          <dt className="text-text-secondary">{t("before")}</dt>
          <dd lang={props.lang} dir="auto" className="min-w-0 whitespace-pre-wrap text-foreground [overflow-wrap:anywhere]">
            {props.before}
          </dd>
          <dt className="text-text-secondary">{t("after")}</dt>
          <dd lang={props.lang} dir="auto" className="min-w-0 whitespace-pre-wrap text-foreground [overflow-wrap:anywhere]">
            {props.after}
          </dd>
        </dl>
      ) : (
        <p lang={props.lang} dir="auto" className="min-w-0 whitespace-pre-wrap text-ui text-foreground [overflow-wrap:anywhere]">
          {parts.map((part, index) =>
            part.kind === "same" ? (
              <span key={index}>{part.text}</span>
            ) : part.kind === "removed" ? (
              <del key={index} className={cn("text-state-problem-text decoration-1", parts[index + 1]?.kind === "added" && "me-1")}>
                <span className="sr-only">{t("removed")}: </span>
                {part.text}
              </del>
            ) : (
              <ins key={index} className="text-state-done-text underline decoration-1 underline-offset-[3px]">
                <span className="sr-only">{t("added")}: </span>
                {part.text}
              </ins>
            ),
          )}
        </p>
      )}
      {dense && props.full !== true ? (
        <div>
          <Button type="button" variant="link" size="sm" className="h-6 px-0" aria-expanded={showFull} onClick={() => setShowFull((current) => !current)}>
            {showFull ? t("hideFull") : t("showFull")}
          </Button>
        </div>
      ) : null}
    </div>
  );
}

/**
 * Says that a value was too long for the history to keep.
 *
 * @param props - the value's length in UTF-8 bytes
 * @returns the line
 */
export function TooLargeValue(props: { readonly length: number }): ReactElement {
  const { t } = useHistoryStrings();
  return <span className="text-text-secondary italic">{t("tooLarge", { size: Math.max(1, Math.round(props.length / 1024)) })}</span>;
}

// ---------------------------------------------------------------------------------------------------------------
// HistoryList

/**
 * One change as the list shows it.
 */
export interface HistoryItem {
  /** A key unique in the list. */
  readonly id: string;
  /** When the change happened, as an ISO 8601 instant. */
  readonly at: string;
  /** Who made it; `null` for an account that no longer exists, shown as a former member. */
  readonly person: AvatarPerson | null;
  /**
   * Shows the change as a quiet line between the others, without avatar or Restore: for changes that explain the
   * others, such as a source text that changed and made translations outdated.
   *
   * @defaultValue false
   */
  readonly aside?: boolean;
  /** What happened, in words, when the change itself does not say it, such as "Restored an earlier version". */
  readonly title?: ReactNode;
  /** The state the change left the thing in, as a state word with its icon; shown at the row's end. */
  readonly state?: ReactNode;
  /** What changed, such as a {@link TextDiff}; a change of state only leaves it out. */
  readonly change?: ReactNode;
  /** Writes this change's result back; leave it out where it cannot be restored or the person may not edit. */
  readonly onRestore?: () => void;
}

/**
 * The props of {@link HistoryList}.
 */
export interface HistoryListProps {
  /** The changes, newest first. */
  readonly items: readonly HistoryItem[];
  /** Whether the changes are there: `loading` and `failed` show a line instead of the list. */
  readonly status: "loading" | "ready" | "failed" | "off";
  /** Reads the history again after a failure. */
  readonly onRetry?: () => void;
  /** Whether older changes may follow. */
  readonly hasMore?: boolean;
  /** Whether older changes are on their way. */
  readonly loadingMore?: boolean;
  /** Reads older changes. */
  readonly onLoadMore?: () => void;
  /**
   * What to say when there are no changes.
   *
   * @defaultValue "No changes yet."
   */
  readonly empty?: ReactNode;
  /**
   * The line at the end that says how long changes are kept; `null` leaves it out.
   *
   * @defaultValue the server's own bounds, from `useHistoryRetention`, such as "Changes are kept for 365 days, at
   *   most the latest 200 of each value."; no line while they are not known
   */
  readonly retention?: ReactNode | null;
  /** The id of the element that names the list. */
  readonly labelledBy?: string;
  /** Classes for the outer element, which scrolls. */
  readonly className?: string;
}

/**
 * Returns the day key of an instant in local time.
 *
 * @param iso - the instant
 * @returns `YYYY-MM-DD` in local time
 */
function dayOf(iso: string): string {
  const date = new Date(iso);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

/**
 * Names a day for its group heading.
 *
 * @param iso - an instant of the day
 * @param language - the interface language
 * @param words - the words for today and yesterday
 * @returns "Today", "Yesterday" or the date
 */
function dayName(iso: string, language: string, words: { readonly today: string; readonly yesterday: string }): string {
  const day = dayOf(iso);
  const now = new Date();
  if (day === dayOf(now.toISOString())) {
    return words.today;
  }
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (day === dayOf(yesterday.toISOString())) {
    return words.yesterday;
  }
  const date = new Date(iso);
  return new Intl.DateTimeFormat(language, {
    weekday: "long",
    day: "numeric",
    month: "long",
    ...(date.getFullYear() === now.getFullYear() ? {} : { year: "numeric" }),
  }).format(date);
}

/**
 * Shows changes newest first, grouped by day, each with the person, the time, the resulting state and what changed.
 *
 * @remarks
 * The day headings stay at the top while their changes scroll. The time is absolute; the relative time is its
 * tooltip. "Restore this" is an icon button beside the state that shows on hover and keyboard focus of its change, and
 * always on touch screens. ↑ and ↓ move between changes, Home and End to the first and last, and Enter on a change moves to its
 * Restore.
 *
 * @example
 * ```tsx
 * <HistoryList
 *   status={history.status}
 *   items={history.revisions.map((revision) => ({
 *     id: revision.id,
 *     at: revision.at,
 *     person: revision.user,
 *     change: <TextDiff before={String(revision.before.value)} after={String(revision.after.value)} lang="de" />,
 *   }))}
 * />
 * ```
 *
 * @param props - the changes and their state
 * @returns the list
 */
export function HistoryList(props: HistoryListProps): ReactElement {
  const { t, language } = useHistoryStrings();
  const retention = useHistoryRetention();
  const retentionLine =
    props.retention !== undefined
      ? props.retention
      : retention === null
        ? null
        : t(retention.days === 0 ? "retentionHours" : retention.days === 1 ? "retentionDay" : "retention", {
            days: retention.days,
            max: retention.maxPerPath,
          });
  const listRef = useRef<HTMLOListElement>(null);
  const [active, setActive] = useState(0);

  if (props.status === "loading" || props.status === "off") {
    return (
      <div className={cn("px-4 py-4", props.className)}>
        <p role="status" className="text-ui text-text-secondary">
          {t("loading")}
        </p>
      </div>
    );
  }
  if (props.status === "failed") {
    return (
      <div className={cn("flex flex-col items-start gap-2 px-4 py-4", props.className)}>
        <p role="alert" className="text-ui text-state-problem-text">
          {t("failed")}
        </p>
        {props.onRetry === undefined ? null : (
          <Button type="button" variant="secondary" size="sm" onClick={props.onRetry}>
            {t("retry")}
          </Button>
        )}
      </div>
    );
  }

  const groups: { readonly day: string; readonly name: string; readonly items: HistoryItem[] }[] = [];
  for (const item of props.items) {
    const day = dayOf(item.at);
    const last = groups.at(-1);
    if (last !== undefined && last.day === day) {
      last.items.push(item);
    } else {
      groups.push({ day, name: dayName(item.at, language, { today: t("today"), yesterday: t("yesterday") }), items: [item] });
    }
  }
  const time = new Intl.DateTimeFormat(language, { timeStyle: "short" });
  const current = Math.min(active, Math.max(0, props.items.length - 1));

  const rows = (): HTMLElement[] => Array.from(listRef.current?.querySelectorAll<HTMLElement>("[data-history-row]") ?? []);
  const onKeyDown = (event: KeyboardEvent<HTMLElement>): void => {
    const all = rows();
    const index = all.findIndex((row) => row === event.target);
    if (index < 0) {
      return;
    }
    let next: number;
    if (event.key === "ArrowDown") {
      next = Math.min(all.length - 1, index + 1);
    } else if (event.key === "ArrowUp") {
      next = Math.max(0, index - 1);
    } else if (event.key === "Home") {
      next = 0;
    } else if (event.key === "End") {
      next = all.length - 1;
    } else if (event.key === "Enter") {
      const restore = all[index]?.querySelector<HTMLElement>("[data-history-restore]");
      if (restore !== null && restore !== undefined) {
        event.preventDefault();
        restore.focus();
      }
      return;
    } else {
      return;
    }
    event.preventDefault();
    setActive(next);
    all[next]?.focus();
  };

  let position = 0;
  return (
    <div className={cn("min-h-0 overflow-y-auto overscroll-contain", props.className)}>
      {props.items.length === 0 ? (
        <p className="px-4 py-4 text-ui text-text-secondary">{props.empty ?? t("empty")}</p>
      ) : (
        <ol ref={listRef} aria-labelledby={props.labelledBy} onKeyDown={onKeyDown} className="flex flex-col pb-2">
          {groups.map((group) => (
            <li key={group.day} className="flex flex-col">
              <h3 className="sticky top-0 z-10 bg-glass-solid px-4 pt-3 pb-1.5 text-caption font-medium text-text-secondary">{group.name}</h3>
              <ol className="flex flex-col">
                {group.items.map((item) => {
                  const index = position++;
                  const at = new Date(item.at);
                  // An agent is named with its person, "Aiko (via Claude)", never as the person alone.
                  const who = item.person === null ? t("formerMember") : actorName(item.person, language);
                  const stamp = (
                    <time dateTime={item.at} title={relativeTime(item.at, language)} className="tabular-nums">
                      {time.format(at)}
                    </time>
                  );
                  if (item.aside === true) {
                    return (
                      <li
                        key={item.id}
                        data-history-row=""
                        tabIndex={index === current ? 0 : -1}
                        onFocus={() => setActive(index)}
                        className="mx-2 my-1 flex min-w-0 flex-col gap-1 rounded-lg border border-dashed border-border px-2 py-1.5 text-caption text-text-secondary outline-none focus-visible:ring-2 focus-visible:ring-ring"
                      >
                        <p className="flex min-w-0 flex-wrap items-baseline gap-x-1.5">
                          <span className="font-medium text-foreground">{who}</span>
                          {item.title === undefined ? null : <span>{item.title}</span>}
                          <span aria-hidden>·</span>
                          {stamp}
                        </p>
                        {item.change === undefined ? null : <div className="min-w-0">{item.change}</div>}
                      </li>
                    );
                  }
                  return (
                    <li
                      key={item.id}
                      data-history-row=""
                      tabIndex={index === current ? 0 : -1}
                      onFocus={() => setActive(index)}
                      className="group/revision flex min-w-0 gap-2.5 rounded-lg px-4 py-2.5 outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset"
                    >
                      {item.person === null ? (
                        <span aria-hidden className="inline-flex size-7 shrink-0 items-center justify-center rounded-full border border-dashed border-border text-text-secondary">
                          <HistoryIcon className="size-3.5" />
                        </span>
                      ) : (
                        <Avatar person={item.person} className="size-7" />
                      )}
                      <div className="flex min-w-0 flex-1 flex-col gap-1">
                        <div className="flex min-w-0 flex-wrap items-baseline justify-between gap-x-3 gap-y-0.5">
                          <p className="min-w-0 text-ui">
                            <span className="font-medium text-foreground">{who}</span>
                            <span aria-hidden className="px-1 text-text-secondary">·</span>
                            <span className="text-text-secondary">{stamp}</span>
                          </p>
                          <div className="flex shrink-0 items-center gap-1.5">
                            {item.onRestore === undefined ? null : (
                              <IconButton
                                label={t("restore")}
                                tooltip
                                icon={<RotateCcw />}
                                data-history-restore=""
                                onClick={item.onRestore}
                                className="opacity-0 transition-opacity group-hover/revision:opacity-100 group-focus-within/revision:opacity-100 focus-visible:opacity-100 pointer-coarse:opacity-100 motion-reduce:transition-none"
                              />
                            )}
                            {item.state === undefined ? null : <div className="text-caption">{item.state}</div>}
                          </div>
                        </div>
                        {item.title === undefined ? null : <p className="text-caption text-text-secondary">{item.title}</p>}
                        {item.change === undefined ? null : <div className="min-w-0">{item.change}</div>}
                      </div>
                    </li>
                  );
                })}
              </ol>
            </li>
          ))}
        </ol>
      )}
      {props.hasMore === true && props.onLoadMore !== undefined ? (
        <div className="px-4 pb-2">
          <Button type="button" variant="secondary" size="sm" disabled={props.loadingMore === true} onClick={props.onLoadMore}>
            {props.loadingMore === true ? t("loadingOlder") : t("older")}
          </Button>
        </div>
      ) : null}
      {retentionLine === null || props.hasMore === true ? null : (
        <p className="px-4 pt-1 pb-4 text-caption text-text-secondary">{retentionLine}</p>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------------------------------------------
// HistoryAgentFilter

/** The value of the filter's "everyone" choice; connection ids are UUIDs and never take it. */
const EVERYONE = "*";

/**
 * The props of {@link HistoryAgentFilter}.
 */
export interface HistoryAgentFilterProps {
  /** The agents to offer, such as `historyAgents` of `@parison/module-sdk` gathered over every page read. */
  readonly agents: readonly AgentReference[];
  /** The connection id of the agent shown, or `null` for everyone's changes. */
  readonly value: string | null;
  /** Called with the connection id chosen, or `null` for everyone's changes; pass it as `useDocumentHistory`'s `agent`. */
  readonly onChange: (connectionId: string | null) => void;
  /** Extra classes for the row. */
  readonly className?: string;
}

/**
 * Narrows a history to the changes of one agent, so a person can skim what an agent did: "Changes by: Aiko (via
 * Claude)".
 *
 * @remarks
 * A labelled picker for the drawer's toolbar: "Everyone's changes" first, then each agent named with its person. It
 * shows nothing while there is no agent to offer and no agent is chosen, so a history without agents stays as it was.
 * The chosen agent stays offered even when it is missing from `agents`, so the choice can always be undone.
 *
 * @example
 * ```tsx
 * const [agent, setAgent] = useState<string | null>(null);
 * const history = useDocumentHistory(path, agent === null ? {} : { agent });
 * const [seen, setSeen] = useState<readonly AgentReference[]>([]);
 * // ...gather historyAgents(history.revisions) into `seen` as pages arrive
 * <HistoryDrawer toolbar={<HistoryAgentFilter agents={seen} value={agent} onChange={setAgent} />} ... />
 * ```
 *
 * @param props - the agents, the choice and its callback
 * @returns the filter, or `null` without agents
 */
export function HistoryAgentFilter(props: HistoryAgentFilterProps): ReactElement | null {
  const { t, language } = useHistoryStrings();
  const id = useId();
  if (props.agents.length === 0 && props.value === null) {
    return null;
  }
  const chosen = props.agents.some((agent) => agent.connectionId === props.value) || props.value === null;
  const options = [
    { value: EVERYONE, label: t("agentEveryone") },
    ...props.agents.map((agent) => ({ value: agent.connectionId, label: actorName({ displayName: agent.personName, agent }, language) })),
    ...(chosen || props.value === null ? [] : [{ value: props.value, label: props.value }]),
  ];
  return (
    <div className={cn("flex min-w-0 items-center gap-2", props.className)}>
      <label htmlFor={id} className="shrink-0 text-caption text-text-secondary">
        {t("agentFilter")}
      </label>
      <Select
        id={id}
        value={props.value ?? EVERYONE}
        onValueChange={(value) => props.onChange(value === EVERYONE ? null : value)}
        options={options}
        className="min-w-0 flex-1"
      />
    </div>
  );
}

// ---------------------------------------------------------------------------------------------------------------
// HistoryDrawer

/**
 * The props of {@link HistoryDrawer}.
 */
export interface HistoryDrawerProps extends Omit<HistoryListProps, "labelledBy" | "className"> {
  /** The heading, such as "History — Japanese · Fire!". */
  readonly title: ReactNode;
  /** A control above the list, such as a filter. */
  readonly toolbar?: ReactNode;
  /** Closes the drawer; called by the close button and by Escape. Move the focus back to the opener in it. */
  readonly onClose: () => void;
  /** Receives the heading, which takes the focus when the drawer opens if the caller moves it there. */
  readonly headingRef?: Ref<HTMLHeadingElement>;
  /** Classes for the drawer, which the caller places: docked beside the work, or over it on narrow screens. */
  readonly className?: string;
}

/**
 * The drawer of a thing's history: something to read while working, docked beside the work in prism glass, that
 * stays open while the person moves on and follows what they select.
 *
 * @remarks
 * The caller places it (360 px wide beside the work, or over it when there is no room) and keeps it open across
 * selections; Escape and the close button call `onClose`, which should return the focus to the button that opened it.
 *
 * @example
 * ```tsx
 * {open ? (
 *   <HistoryDrawer title={t("history.title", { name })} items={items} status={history.status} onClose={close} />
 * ) : null}
 * ```
 *
 * @param props - the heading, the toolbar, the list and the close action
 * @returns the drawer
 */
export function HistoryDrawer(props: HistoryDrawerProps): ReactElement {
  const { t } = useHistoryStrings();
  const headingId = useId();
  const { title, toolbar, onClose, headingRef, className, ...list } = props;
  return (
    <aside
      aria-labelledby={headingId}
      onKeyDown={(event) => {
        if (event.key === "Escape" && !event.defaultPrevented) {
          event.preventDefault();
          event.stopPropagation();
          onClose();
        }
      }}
      className={cn("flex min-h-0 flex-col border-s border-border bg-glass-solid", className)}
    >
      <header className="flex shrink-0 items-center gap-2 border-b border-border px-4 py-2">
        <h2 id={headingId} ref={headingRef} tabIndex={-1} className="min-w-0 flex-1 truncate text-heading text-foreground outline-none">
          {title}
        </h2>
        <IconButton label={t("close")} icon={<X />} onClick={onClose} />
      </header>
      {toolbar === undefined ? null : <div className="shrink-0 border-b border-border px-4 py-2">{toolbar}</div>}
      <HistoryList {...list} labelledBy={headingId} className="flex-1" />
    </aside>
  );
}
