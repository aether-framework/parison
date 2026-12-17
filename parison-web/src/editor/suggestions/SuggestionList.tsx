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
 * The list in which suggestions are read and decided: by agent, by run, and change by change, each said in plain
 * words with its value before and after. The project's inbox and a document's header show the same list.
 *
 * @packageDocumentation
 */

import { actorName, type AgentReference, type Suggestion, type SuggestionAcceptance } from "@parison/module-sdk";
import { absoluteTime, Avatar, Button, cn, relativeTime, TextDiff, useDescribeError } from "@parison/ui";
import {
  CircleAlert,
  Eraser,
  FilePlus2,
  History,
  LoaderCircle,
  Minus,
  Move,
  Paintbrush,
  Pencil,
  Plus,
  TextCursorInput,
  Trash2,
  X,
  Check,
  type LucideIcon,
} from "lucide-react";
import { useEffect, useId, useRef, useState, type ReactElement } from "react";
import { useTranslation } from "react-i18next";
import { Link } from "react-router";

import { sinceReference, useNow } from "@/editor/hooks";
import { LiveText } from "@/modules/bridge/parts";
import { moduleRuntime } from "@/modules/runtime/runtime";

import { describeChange, reasonOf, type ChangeAction, type ChangeShown, type DescribeContext } from "./describe";
import type { InboxAgent, InboxItem, InboxRun } from "./group";
import type { RunAcceptance } from "./inbox";

/** The icon of each kind of change; neutral ink, since the kind is not a state. */
const ACTION_ICON: Readonly<Record<ChangeAction, LucideIcon>> = {
  add: Plus,
  change: Pencil,
  remove: Minus,
  create: FilePlus2,
  delete: Trash2,
  rename: TextCursorInput,
  move: Move,
  paint: Paintbrush,
  erase: Eraser,
};

/** How decisions reach the server; the inbox's for the project, the document's suggestions for its header. */
export interface SuggestionDecisions {
  /**
   * Accepts one suggestion.
   *
   * @param suggestion - the suggestion
   * @returns what became of it
   */
  accept(suggestion: Suggestion): Promise<SuggestionAcceptance>;
  /**
   * Rejects one suggestion.
   *
   * @param id - the suggestion
   */
  reject(id: string): Promise<void>;
  /**
   * Accepts every open suggestion of a run.
   *
   * @param run - the run as shown
   * @returns the counts
   */
  acceptRun(run: InboxRun): Promise<RunAcceptance>;
  /**
   * Rejects every suggestion of a run.
   *
   * @param run - the run as shown
   * @returns how many were rejected
   */
  rejectRun(run: InboxRun): Promise<number>;
}

/** The props of {@link SuggestionList}. */
export interface SuggestionListProps {
  /** The project. */
  readonly projectId: string;
  /** The suggestions by agent and run. */
  readonly agents: readonly InboxAgent[];
  /** What naming a change needs. */
  readonly words: DescribeContext;
  /** How decisions are made. */
  readonly decisions: SuggestionDecisions;
  /** Whether the person may decide; without, the list is for reading. */
  readonly mayDecide: boolean;
  /**
   * Shows the list inside a document's header: the document is not named on each change, and headings are smaller.
   *
   * @defaultValue false
   */
  readonly compact?: boolean;
  /** The level of the agents' headings: 2 in a page, 3 in a popover with its own title. */
  readonly level?: 2 | 3;
}

/**
 * Names an agent with the person it acts for, as everywhere in Parison: "Lektor-Bot (for Jonas)", "Aiko (via Claude)".
 *
 * @param agent - the agent
 * @param language - the interface language
 * @returns the name
 */
export function agentName(agent: AgentReference, language: string): string {
  return actorName({ displayName: agent.personName, agent: { name: agent.name, ownParticipant: agent.ownParticipant } }, language);
}

/** The longest suggested value a change's name carries. */
const LABEL_VALUE = 40;

/**
 * Names a change for its buttons and the messages about it: its sentence and, where there is one, the suggested
 * value, so two changes of places that read alike still sound different.
 *
 * @param words - the change in words
 * @returns the name
 */
export function changeLabel(words: ReturnType<typeof describeChange>): string {
  const shown = words.shown;
  let after: string | null = null;
  if (shown?.kind === "text") {
    after = shown.after === null ? null : `“${shown.after.length > LABEL_VALUE ? `${shown.after.slice(0, LABEL_VALUE)}…` : shown.after}”`;
  } else if (shown?.kind === "values" && shown.rows.length === 1) {
    after = shown.rows[0]?.after ?? null;
  }
  return after === null ? words.sentence : `${words.sentence} → ${after}`;
}

/**
 * Every suggestion of a project or a document, by agent and by run, each change said in plain words and decided on
 * its own or with the rest of its run.
 *
 * @remarks
 * Each agent leads with its name and the person it acts for, the same avatar as everywhere, and how many of its
 * changes wait. Each run, one step of the agent's work, says when it was, how many changes it holds, where, and the
 * agent's reason when all its changes give the same one; "Accept all" applies the open ones each on its own and
 * says how many went through and how many had gone out of date; "Reject all" asks first, since rejected suggestions
 * cannot be brought back. A change says what it does ("Change menu.start · Deutsch", "Paint 312 tiles on Decoration"),
 * where, and the value now and suggested; texts are shown as a difference.
 *
 * A stale change, whose base changed after the agent read it, never offers Accept: it says so with the outdated mark
 * and word and can only be cleared. Decisions run one per change at a time; the change shows that it is busy, and
 * the result is said in a toast and to screen readers. When a decided change leaves the list, the focus goes to the
 * next change rather than to the page.
 *
 * @param props - the project, the suggestions, the names, how to decide and whether the person may
 * @returns the list
 */
export function SuggestionList({ projectId, agents, words, decisions, mayDecide, compact = false, level = 2 }: SuggestionListProps): ReactElement {
  const { t, i18n } = useTranslation();
  const failure = useDescribeError();
  const [busy, setBusy] = useState<ReadonlySet<string>>(new Set());
  const [notes, setNotes] = useState<ReadonlyMap<string, string>>(new Map());
  const [said, setSaid] = useState<string | null>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const lastFocused = useRef<number | null>(null);
  const keys = agents.flatMap((agent) => agent.runs.flatMap((run) => run.items.map((item) => item.key))).join("\u0000");

  // A decided change leaves the list: the focus goes to the change now at its place instead of falling to the page.
  useEffect(() => {
    const root = listRef.current;
    const wanted = lastFocused.current;
    if (root === null || wanted === null) {
      return;
    }
    const active = document.activeElement;
    if (active !== null && active !== document.body && root.contains(active)) {
      return;
    }
    if (active !== null && active !== document.body) {
      lastFocused.current = null;
      return;
    }
    const items = [...root.querySelectorAll<HTMLElement>("[data-suggestion-item]")];
    const target = items[Math.min(wanted, items.length - 1)];
    const button = target?.querySelector<HTMLButtonElement>("button:not([aria-disabled='true'])");
    if (button !== undefined && button !== null) {
      button.focus();
    } else {
      root.closest<HTMLElement>("[data-suggestion-root]")?.querySelector<HTMLElement>("h1[tabindex='-1'], h2[tabindex='-1']")?.focus();
    }
    lastFocused.current = null;
  }, [keys]);

  /**
   * Remembers where the focus was, so it can go to the next change once the decided one left.
   *
   * @param key - the change decided
   */
  const remember = (key: string): void => {
    const root = listRef.current;
    if (root === null) {
      return;
    }
    const items = [...root.querySelectorAll<HTMLElement>("[data-suggestion-item]")];
    const index = items.findIndex((element) => element.dataset["suggestionItem"] === key);
    lastFocused.current = index < 0 ? null : index;
  };
  const toast = (message: string, kind: "info" | "error" = "info"): void => {
    setSaid((previous) => (previous === message ? `${message}\u00a0` : message));
    moduleRuntime().bridge.toast({ message, kind });
  };
  /**
   * Runs a decision, keeping the change busy meanwhile.
   *
   * @param key - the change or run
   * @param action - the decision
   */
  const run = async (key: string, action: () => Promise<void>): Promise<void> => {
    if (busy.has(key)) {
      return;
    }
    setBusy((current) => new Set([...current, key]));
    setNotes((current) => {
      const next = new Map(current);
      next.delete(key);
      return next;
    });
    try {
      await action();
    } catch (error) {
      const reason = failure(error);
      setNotes((current) => new Map(current).set(key, t("suggestions.outcome.failed", { reason })));
      toast(t("suggestions.outcome.failed", { reason }), "error");
    } finally {
      setBusy((current) => {
        const next = new Set(current);
        next.delete(key);
        return next;
      });
    }
  };
  const acceptItem = (item: InboxItem, change: string): void => {
    remember(item.key);
    void run(item.key, async () => {
      const open = item.suggestions.filter((suggestion) => suggestion.status === "OPEN");
      const results: SuggestionAcceptance[] = [];
      // Painted areas are several chunks: each is accepted on its own, exactly or not at all.
      for (const suggestion of open) {
        results.push(await decisions.accept(suggestion));
      }
      const refused = results.find((result) => result.status === "refused");
      if (refused?.status === "refused") {
        setNotes((current) => new Map(current).set(item.key, t("suggestions.outcome.refused", { reason: refused.reason })));
        toast(t("suggestions.outcome.refused", { reason: refused.reason }), "error");
      } else if (results.some((result) => result.status === "stale")) {
        toast(t("suggestions.outcome.stale"), "error");
      } else {
        toast(t("suggestions.outcome.accepted", { change }));
      }
    });
  };
  const rejectItem = (item: InboxItem, change: string): void => {
    remember(item.key);
    void run(item.key, async () => {
      for (const suggestion of item.suggestions) {
        await decisions.reject(suggestion.id);
      }
      toast(t("suggestions.outcome.rejected", { change }));
    });
  };
  const acceptRun = (agentRun: InboxRun): void => {
    const first = agentRun.items[0];
    if (first !== undefined) {
      remember(first.key);
    }
    void run(`run\u0000${agentRun.callId}`, async () => {
      const outcome = await decisions.acceptRun(agentRun);
      const parts = [t("suggestions.outcome.runAccepted", { count: outcome.accepted })];
      if (outcome.stale > 0) {
        parts.push(t("suggestions.outcome.runStale", { count: outcome.stale }));
      }
      if (outcome.refused > 0) {
        parts.push(t("suggestions.outcome.runRefused", { count: outcome.refused, reason: outcome.reason ?? "" }));
      }
      toast(parts.join(" "), outcome.refused > 0 || outcome.stale > 0 ? "error" : "info");
    });
  };
  const rejectRun = (agent: AgentReference, agentRun: InboxRun): void => {
    const count = agentRun.open + agentRun.stale;
    void (async () => {
      const confirmed = await moduleRuntime().bridge.confirm({
        title: t("suggestions.run.rejectTitle", { count, agent: agentName(agent, i18n.language) }),
        description: t("suggestions.run.rejectText"),
        confirmLabel: t("suggestions.run.rejectConfirm", { count }),
        destructive: true,
      });
      if (!confirmed) {
        return;
      }
      const first = agentRun.items[0];
      if (first !== undefined) {
        remember(first.key);
      }
      await run(`run\u0000${agentRun.callId}`, async () => {
        const rejected = await decisions.rejectRun(agentRun);
        toast(t("suggestions.outcome.runRejected", { count: rejected }));
      });
    })();
  };

  const Heading = level === 2 ? "h2" : "h3";
  const RunHeading = level === 2 ? "h3" : "h4";
  return (
    <div ref={listRef} className={cn("flex flex-col", compact ? "gap-5" : "gap-10")}>
      <LiveText text={said} />
      {agents.map((agent) => (
        <AgentGroup key={agent.agent.connectionId} agent={agent} heading={Heading} compact={compact}>
          {agent.runs.map((agentRun) => {
            const runKey = `run\u0000${agentRun.callId}`;
            return (
              <RunBlock
                key={agentRun.callId}
                run={agentRun}
                words={words}
                heading={RunHeading}
                compact={compact}
                busy={busy.has(runKey)}
                note={notes.get(runKey) ?? null}
                mayDecide={mayDecide}
                onAccept={() => acceptRun(agentRun)}
                onReject={() => rejectRun(agent.agent, agentRun)}
              >
                {agentRun.items.map((item) => {
                  const change = describeChange(item, words);
                  return (
                    <ChangeRow
                      key={item.key}
                      projectId={projectId}
                      item={item}
                      words={change}
                      documentName={compact || item.documentId === null ? null : words.documentName(item.documentId)}
                      runReason={agentRun.reason}
                      busy={busy.has(item.key) || busy.has(runKey)}
                      note={notes.get(item.key) ?? null}
                      mayDecide={mayDecide}
                      onAccept={() => acceptItem(item, changeLabel(change))}
                      onReject={() => rejectItem(item, changeLabel(change))}
                    />
                  );
                })}
              </RunBlock>
            );
          })}
        </AgentGroup>
      ))}
    </div>
  );
}

/**
 * One agent's part of the list: its avatar, its name with the person it acts for, and how many of its changes wait.
 *
 * @param props - the agent's suggestions, the heading element, whether compact, and its runs
 * @returns the section
 */
function AgentGroup({ agent, heading: Heading, compact, children }: { agent: InboxAgent; heading: "h2" | "h3"; compact: boolean; children: ReactElement[] }): ReactElement {
  const { t, i18n } = useTranslation();
  const id = useId();
  const person = { displayName: agent.agent.personName, username: agent.agent.personName, agent: { name: agent.agent.name, ownParticipant: agent.agent.ownParticipant } };
  return (
    <section aria-labelledby={id} className={cn("flex flex-col", compact ? "gap-3" : "gap-5")}>
      <div className="flex items-center gap-2.5">
        <Avatar person={person} className={compact ? "size-6 text-caption" : "size-8 text-caption"} />
        <div className="flex min-w-0 flex-col">
          <Heading id={id} className={cn("truncate", compact ? "text-ui font-semibold" : "text-heading")}>
            {agentName(agent.agent, i18n.language)}
          </Heading>
          <p className="flex flex-wrap items-center gap-x-3 text-caption text-muted-foreground">
            {agent.open > 0 ? <span>{t("suggestions.agent.waiting", { count: agent.open })}</span> : null}
            {agent.stale > 0 ? (
              <span className="inline-flex items-center gap-1 text-state-outdated-text">
                <History aria-hidden className="size-3" />
                {t("suggestions.agent.stale", { count: agent.stale })}
              </span>
            ) : null}
          </p>
        </div>
      </div>
      {children}
    </section>
  );
}

/**
 * One run of an agent: when, how many changes and where, the agent's reason, the actions on the whole run, and its
 * changes.
 *
 * @param props - the run, the names, the heading element, the state of its decision and its changes
 * @returns the block
 */
function RunBlock({
  run,
  words,
  heading: Heading,
  compact,
  busy,
  note,
  mayDecide,
  onAccept,
  onReject,
  children,
}: {
  run: InboxRun;
  words: DescribeContext;
  heading: "h3" | "h4";
  compact: boolean;
  busy: boolean;
  note: string | null;
  mayDecide: boolean;
  onAccept: () => void;
  onReject: () => void;
  children: ReactElement[];
}): ReactElement {
  const { t, i18n } = useTranslation();
  const now = useNow();
  const id = useId();
  const when = relativeTime(run.created, i18n.language, sinceReference(now, run.created));
  const names = run.documentIds.map((documentId) => words.documentName(documentId)).filter((name): name is string => name !== null);
  const shown = names.slice(0, 2).join(", ");
  const where = names.length === 0 ? null : names.length > 2 ? t("suggestions.run.more", { documents: shown, count: names.length - 2 }) : shown;
  const total = run.open + run.stale;
  return (
    <section aria-labelledby={id} className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <div className="flex min-w-0 flex-1 basis-56 flex-col">
          <Heading id={id} className="text-ui font-medium text-pretty">
            <time dateTime={run.created} title={absoluteTime(run.created, i18n.language)}>
              {t("suggestions.run.label", { when })}
            </time>
          </Heading>
          <p className="text-caption text-pretty text-text-secondary">
            {t("suggestions.run.changes", { count: total })}
            {compact || where === null ? null : <> · {t("suggestions.run.in", { documents: where })}</>}
          </p>
          {run.reason === null ? null : <p className="mt-1 text-ui text-pretty text-text-secondary">{t("suggestions.run.why", { reason: run.reason })}</p>}
        </div>
        {mayDecide && total > 1 ? (
          <div className="flex shrink-0 items-center gap-1">
            {run.open > 0 ? (
              <Button variant="secondary" size="sm" aria-disabled={busy || undefined} onClick={busy ? undefined : onAccept}>
                {busy ? <LoaderCircle aria-hidden className="animate-spin motion-reduce:animate-none" /> : <Check aria-hidden />}
                {t("suggestions.run.acceptAll", { count: run.open })}
              </Button>
            ) : null}
            <Button variant="tertiary" size="sm" aria-disabled={busy || undefined} onClick={busy ? undefined : onReject}>
              {t("suggestions.run.rejectAll", { count: total })}
            </Button>
          </div>
        ) : null}
      </div>
      {note === null ? null : <Note text={note} />}
      <ul className="flex flex-col divide-y divide-border/70 border-y border-border/70">{children}</ul>
    </section>
  );
}

/**
 * A line that says what went wrong, in the problem hue with its mark.
 *
 * @param props - the sentence
 * @returns the line
 */
function Note({ text }: { text: string }): ReactElement {
  return (
    <p className="flex items-start gap-1.5 text-caption text-pretty text-state-problem-text">
      <CircleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0" />
      {text}
    </p>
  );
}

/**
 * One change: what it does in a sentence, where, the value now and suggested, why, and its two choices.
 *
 * @param props - the project, the change, its words, the document's name, its state and what its choices do
 * @returns the row
 */
function ChangeRow({
  projectId,
  item,
  words,
  documentName,
  runReason,
  busy,
  note,
  mayDecide,
  onAccept,
  onReject,
}: {
  projectId: string;
  item: InboxItem;
  words: ReturnType<typeof describeChange>;
  documentName: string | null;
  runReason: string | null;
  busy: boolean;
  note: string | null;
  mayDecide: boolean;
  onAccept: () => void;
  onReject: () => void;
}): ReactElement {
  const { t } = useTranslation();
  const stale = item.status === "STALE";
  const label = changeLabel(words);
  const Icon = stale ? History : ACTION_ICON[words.action];
  const first = item.suggestions[0];
  // The run says the reason once when all its changes give the same one.
  const reason = first === undefined || runReason !== null ? null : reasonOf(first);
  return (
    <li data-suggestion-item={item.key} data-status={item.status} className="flex flex-wrap items-start gap-x-3 gap-y-2 py-3">
      <Icon aria-hidden className={cn("mt-0.5 size-4 shrink-0", stale ? "text-state-outdated-text" : "text-text-secondary")} />
      <div className="flex min-w-0 flex-1 basis-60 flex-col gap-1.5">
        <p className={cn("text-ui font-medium text-pretty", stale && "text-text-secondary")}>{words.sentence}</p>
        {documentName === null && words.place === null ? null : (
          <p className="flex flex-wrap items-center gap-x-1.5 text-caption text-muted-foreground">
            {documentName === null || item.documentId === null ? null : (
              <Link
                to={`/projects/${projectId}/documents/${item.documentId}`}
                className="rounded-[4px] text-accent-text underline-offset-4 outline-none hover:underline focus-visible:ring-2 focus-visible:ring-ring"
              >
                {documentName}
              </Link>
            )}
            {documentName !== null && words.place !== null ? <span aria-hidden>·</span> : null}
            {words.place === null ? null : <span>{words.place}</span>}
          </p>
        )}
        {words.shown === null ? null : <Shown shown={words.shown} />}
        {reason === null ? null : <p className="text-caption text-pretty text-text-secondary">{t("suggestions.run.why", { reason })}</p>}
        {stale ? (
          <p className="flex items-start gap-1.5 text-caption text-pretty text-state-outdated-text">
            <History aria-hidden className="mt-0.5 size-3.5 shrink-0" />
            {t("suggestions.item.stale")}
          </p>
        ) : null}
        {note === null ? null : <Note text={note} />}
      </div>
      {mayDecide ? (
        <div className="flex shrink-0 items-center gap-1">
          {busy ? <LoaderCircle aria-hidden className="size-4 animate-spin text-muted-foreground motion-reduce:animate-none" /> : null}
          {stale ? (
            <Button
              variant="tertiary"
              size="sm"
              aria-label={t("suggestions.item.clearNamed", { change: label })}
              aria-disabled={busy || undefined}
              onClick={busy ? undefined : onReject}
            >
              {t("suggestions.item.clear")}
            </Button>
          ) : (
            <>
              <Button
                variant="secondary"
                size="sm"
                aria-label={t("suggestions.item.acceptNamed", { change: label })}
                aria-disabled={busy || undefined}
                onClick={busy ? undefined : onAccept}
              >
                <Check aria-hidden />
                {t("suggestions.item.accept")}
              </Button>
              <Button
                variant="tertiary"
                size="sm"
                aria-label={t("suggestions.item.rejectNamed", { change: label })}
                aria-disabled={busy || undefined}
                onClick={busy ? undefined : onReject}
              >
                <X aria-hidden />
                {t("suggestions.item.reject")}
              </Button>
            </>
          )}
        </div>
      ) : null}
    </li>
  );
}

/** Japanese and Chinese script, which a difference compares by character instead of by word. */
const CJK = /[\u3040-\u30ff\u3400-\u9fff\uf900-\ufaff]/u;

/**
 * Guesses the language a difference compares in, since a suggestion does not say the language of its text: by
 * character for Japanese or Chinese script, by word for anything else, whatever the interface language.
 *
 * @param before - the text now
 * @param after - the text suggested
 * @param language - the interface language
 * @returns the tag for the difference
 */
export function textLanguage(before: string | null, after: string | null, language: string): string {
  if (CJK.test(before ?? "") || CJK.test(after ?? "")) {
    return "ja";
  }
  return language.startsWith("ja") ? "en" : language;
}

/**
 * The value now and as suggested: a difference for texts, otherwise a small table with a row per field.
 *
 * @param props - what to show
 * @returns the comparison
 */
function Shown({ shown }: { shown: ChangeShown }): ReactElement {
  const { t, i18n } = useTranslation();
  if (shown.kind === "effect") {
    return <p className="rounded-[8px] bg-glass-hover px-2.5 py-1.5 text-ui text-foreground first-letter:uppercase">{shown.text}</p>;
  }
  if (shown.kind === "text") {
    return (
      <div className="rounded-[8px] bg-glass-hover px-2.5 py-1.5 text-ui">
        <TextDiff before={shown.before} after={shown.after} lang={textLanguage(shown.before, shown.after, i18n.language)} />
      </div>
    );
  }
  const labelled = shown.rows.some((row) => row.label !== null);
  return (
    <table className="w-full table-fixed rounded-[8px] bg-glass-hover text-start text-caption">
      <thead>
        <tr className="text-muted-foreground">
          {labelled ? <td className="w-[28%] px-2.5 pt-1.5" /> : null}
          <th scope="col" className="px-2.5 pt-1.5 text-start font-medium">{t("suggestions.item.before")}</th>
          <th scope="col" className="px-2.5 pt-1.5 text-start font-medium">{t("suggestions.item.after")}</th>
        </tr>
      </thead>
      <tbody>
        {shown.rows.map((row, index) => (
          <tr key={index}>
            {labelled ? (
              <th scope="row" className="truncate px-2.5 pb-1.5 text-start font-mono font-normal text-muted-foreground">
                {row.label ?? ""}
              </th>
            ) : null}
            <td className="truncate px-2.5 pb-1.5 text-text-secondary" title={row.before}>{row.before}</td>
            <td className="truncate px-2.5 pb-1.5" title={row.after}>{row.after}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
