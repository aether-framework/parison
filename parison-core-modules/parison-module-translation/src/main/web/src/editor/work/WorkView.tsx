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
 * The Work view of a translation table: the queues of the working language on the left, one string in focus on the
 * right. It answers the translator's question first: what is left in my language, and what does this line mean?
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import {
  openDocument,
  useCurrentUser,
  useDocument,
  useEditorContext,
  usePersonActivities,
  usePresence,
  useProjectWork,
  useResumePoint,
  useViewIntent,
  useViewState,
  useWorkingLanguage,
} from "@parison/module-sdk";
import type { ChangeOutcome, LivePerson, PresenceState, ResumePoint } from "@parison/module-sdk";
import { Avatar, Button, StateIcon, StateLabel, useDocumentLabel } from "@parison/ui";

import { messages } from "../../messages.ts";
import { textOf } from "../../table.ts";
import type { TranslationEntry, TranslationTable } from "../../table.ts";
import { useLanguageAccess } from "../access/languageAccess.ts";
import { BulkBar } from "../bulk/BulkBar.tsx";
import { MODULE_ID, TABLE, displayLanguage } from "../document.ts";
import { newestFirst } from "../history/changes.ts";
import { DRAWER_PLACE, DocumentChanges, useChangesDrawer } from "../history/DocumentChanges.tsx";
import { useChangeTimes } from "../history/useChangeTimes.ts";
import { isMe, nameInSentence } from "../people/names.ts";
import { SuggestionActionsContext, useTextSuggestions } from "../suggestions/useTextSuggestions.ts";
import { Context } from "./Context.tsx";
import { Focus } from "./Focus.tsx";
import { defaultList, isSourceScope, listCounts, listEntries, listsOf, seesList } from "./queues.ts";
import type { ListId, QueueId } from "./queues.ts";
import { Queues } from "./Queues.tsx";
import { queueName } from "./words.ts";

/** Every list id, for reading a view intent or a stored choice. */
const LIST_IDS: ReadonlySet<string> = new Set<ListId>([
  "to-translate",
  "outdated",
  "needs-review",
  "problems",
  "to-write",
  "made-outdated",
  "without-note",
  "source-problems",
  "done",
  "all",
]);

/** The message key of the resume label of every list. */
const RESUME = {
  "to-translate": "work.resume.toTranslate",
  outdated: "work.resume.outdated",
  "needs-review": "work.resume.needsReview",
  problems: "work.resume.problems",
  "to-write": "work.resume.toWrite",
  "made-outdated": "work.resume.madeOutdated",
  "without-note": "work.resume.withoutNote",
  "source-problems": "work.resume.sourceProblems",
  done: "work.resume.all",
  all: "work.resume.all",
} as const satisfies Record<ListId, string>;

/**
 * The properties of {@link WorkView}.
 */
export interface WorkViewProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The language whose work is shown: a target language, or the source language. */
  readonly locale: string;
  /** Whether the person may change the table. */
  readonly canEdit: boolean;
  /** The interface language. */
  readonly uiLanguage: string;
  /** The modifier key as people read it. */
  readonly mod: string;
  /**
   * Changes the table, as one entry of the undo history.
   *
   * @param update - computes the next table
   * @param options - the label of the change, and the key that joins it to the previous one
   */
  readonly change: (update: (table: TranslationTable) => TranslationTable, options?: { readonly label?: string; readonly coalesce?: string }) => ChangeOutcome;
  /**
   * Makes a language the person's working language.
   *
   * @param locale - one of the table's locales
   */
  readonly onLanguage: (locale: string) => void;
  /**
   * Says something to screen reader users.
   *
   * @param text - what to say
   */
  readonly announce: (text: string) => void;
  /** The text field of the focus pane, so keys elsewhere can reach it. */
  readonly editorRef: RefObject<HTMLTextAreaElement | null>;
}

/** No string selected. */
const NO_SELECTION: ReadonlySet<string> = new Set();

/**
 * Reads a list id from untrusted text, such as a view intent.
 *
 * @param value - the text
 * @returns the list, or `null` if the text names none
 */
function asList(value: string | undefined): ListId | null {
  return value !== undefined && LIST_IDS.has(value) ? (value as ListId) : null;
}

/** What the work view tells the others: the string in focus, in the grid's shape, so both views show each other. */
interface WorkPresence extends PresenceState {
  /** The string in focus and the language worked in. */
  readonly cursor?: { readonly row: string; readonly column: string | null };
}

/** Nobody else on a string. */
const NOBODY: readonly LivePerson[] = Object.freeze([]);

/**
 * The Work view: queues and strings on the left, the string in focus on the right.
 *
 * @remarks
 * It opens on the first list with work in it, or on the list and string a view intent names (`{ queue, entry }`), and
 * reports where the person is as a resume point, such as "At string 37 · To translate", so the start page can offer to
 * continue there.
 *
 * A list keeps its strings while the person works through it: a string they confirm stays where it was, with its new
 * state, until they choose a list again, so the position and Previous / Next never jump. Strings that join the list
 * meanwhile are added at its end. The counts beside the lists are always the current ones.
 *
 * @param props - the table, the language and what the view may do
 * @returns the view
 */
export function WorkView(props: WorkViewProps): ReactElement {
  // The focus pane hands on a text it could not finish after it went away; it then needs the document as it is.
  const liveDocument = useDocument(TABLE);
  const documentRef = useRef(liveDocument);
  useLayoutEffect(() => {
    documentRef.current = liveDocument;
  });
  const latestDocument = useCallback(() => documentRef.current, []);
  const { table, locale, canEdit, onLanguage } = props;
  const t = messages.useT();
  const intent = useViewIntent();
  const context = useEditorContext();
  const [storedList, setStoredList] = useViewState<string | null>("workList", null);
  const [storedEntry, setStoredEntry] = useViewState<string | null>("workEntry", null);
  const [query, setQuery] = useState("");
  const [round, setRound] = useState(0);
  const [listFocus, setListFocus] = useState(0);
  const [incoming, setIncoming] = useState<{ readonly text: string; readonly serial: number } | null>(null);
  const [onlyMine, setOnlyMine] = useViewState("workOnlyMine", false);
  const [selected, setSelected] = useState<ReadonlySet<string>>(NO_SELECTION);
  // Others on the table see the string in focus here, as the grid shows its row; the list shows where the others are.
  const presence = usePresence<WorkPresence>();
  const me = useCurrentUser().username;
  const peersByEntry = useMemo(() => {
    const byEntry = new Map<string, LivePerson[]>();
    for (const peer of presence.others) {
      const row = peer.state?.cursor?.row;
      // The person's own agent is someone else on the table, shown with its badge and named with the person.
      if (row === undefined || isMe(peer.person, me)) {
        continue;
      }
      const here = byEntry.get(row) ?? [];
      const key = peer.person.participant ?? peer.person.id;
      if (!here.some((person) => (person.participant ?? person.id) === key)) {
        here.push(peer.person);
      }
      byEntry.set(row, here);
    }
    return byEntry as ReadonlyMap<string, readonly LivePerson[]>;
  }, [presence.others, me]);
  const hereSentence = (people: readonly LivePerson[]): string =>
    t("work.queues.here", { names: people.map((person) => nameInSentence(person, props.uiLanguage)).join(", "), count: people.length });
  // A rule can let the person change only some languages; the working language's suggestions wait for them alone.
  const access = useLanguageAccess(canEdit);
  const mayWrite = canEdit && access.mayChange(locale);
  const suggestions = useTextSuggestions(table, props.announce, access.mayChange, props.uiLanguage);
  const [changes, setChanges] = useChangesDrawer();
  const rootRef = useRef<HTMLDivElement>(null);
  const times = useChangeTimes(table.sourceLocale);
  const languageName = displayLanguage(locale, props.uiLanguage);
  // The person's language focus; `null` while they work in every language.
  const [languageFocus] = useWorkingLanguage();

  // Until the person picks a list, the view opens on their own activities' work first; a queue exclusive to
  // activities they did not choose is not among their lists at all.
  const person = usePersonActivities();
  const activities = person.chosen ? person.own : null;
  const lists = listsOf(table, locale, activities);
  const counts = listCounts(table, locale);
  const chosen = asList(storedList ?? undefined);
  const list: ListId = chosen !== null && lists.includes(chosen) ? chosen : defaultList(table, locale, activities);

  // The intent the view was opened with names a list and maybe a string; it is applied once per intent.
  const applied = useRef<unknown>(null);
  useEffect(() => {
    if (intent === null || applied.current === intent) {
      return;
    }
    applied.current = intent;
    // The shell opens a document on the work of one language; that language becomes the one worked in.
    const scope = intent["scope"];
    if (scope !== undefined && scope !== locale && table.locales.includes(scope)) {
      onLanguage(scope);
    }
    const wanted = asList(intent["queue"]);
    if (wanted !== null) {
      setStoredList(wanted);
    }
    const entry = intent["entry"];
    setStoredEntry(entry !== undefined && table.entries.some((each) => each.id === entry) ? entry : null);
  }, [intent, table.entries, table.locales, locale, onLanguage, setStoredList, setStoredEntry]);

  // The strings of the list as they were when it was chosen, kept while the person works through it.
  // The strings a source change made outdated come newest change first, once the change times are read.
  const sorted = list === "made-outdated";
  const ordered = (): readonly TranslationEntry[] => {
    const listed = listEntries(table, locale, list);
    return sorted ? newestFirst(listed, times.sourceAt) : listed;
  };
  const key = `${locale}\u0000${list}\u0000${round}\u0000${sorted ? times.status : ""}`;
  const [snapshot, setSnapshot] = useState<{ readonly key: string; readonly ids: readonly string[] }>(() => ({
    key,
    ids: ordered().map((entry) => entry.id),
  }));
  let ids = snapshot.ids;
  if (snapshot.key !== key) {
    ids = ordered().map((entry) => entry.id);
    setSnapshot({ key, ids });
  }
  const byId = new Map(table.entries.map((entry) => [entry.id, entry]));
  const kept = new Set(ids);
  const joined = listEntries(table, locale, list).filter((entry) => !kept.has(entry.id));
  const all: readonly TranslationEntry[] = [
    ...ids.map((id) => byId.get(id)).filter((entry): entry is TranslationEntry => entry !== undefined),
    ...joined,
  ];
  const needle = query.trim().toLocaleLowerCase(props.uiLanguage);
  const mineOnly = onlyMine ? all.filter((entry) => times.mine.has(entry.id)) : all;
  const entries =
    needle === ""
      ? mineOnly
      : mineOnly.filter((entry) =>
          [entry.key, entry.note ?? "", textOf(entry, table.sourceLocale) ?? "", textOf(entry, locale) ?? ""].some((text) =>
            text.toLocaleLowerCase(props.uiLanguage).includes(needle),
          ),
        );

  const index = Math.max(0, entries.findIndex((entry) => entry.id === storedEntry));
  const entry: TranslationEntry | undefined = entries[index];
  const entryId = entry?.id ?? null;
  const publishPresence = presence.publish;
  useEffect(() => {
    publishPresence({ cursor: entryId === null ? undefined : { row: entryId, column: locale } });
  }, [publishPresence, entryId, locale]);
  const hereNow = entryId === null ? NOBODY : (peersByEntry.get(entryId) ?? NOBODY);
  // Opened from a link or a reload, nothing has the focus: the person's first keys go into the translation field, as
  // in every translation tool, instead of into the page. A view opened from the explorer keeps the explorer's focus.
  useEffect(() => {
    const frame = requestAnimationFrame(() => {
      const active = globalThis.document.activeElement;
      if (active === null || active === globalThis.document.body) {
        props.editorRef.current?.focus();
      }
    });
    return () => cancelAnimationFrame(frame);
  }, [props.editorRef]);

  const chooseList = (next: ListId): void => {
    setStoredList(next);
    setStoredEntry(null);
    setRound((current) => current + 1);
    setSelected(NO_SELECTION);
  };
  // From the changes drawer to a string: every string is listed, so the one changed is there whatever its state.
  const goTo = useCallback(
    (id: string, target: string | null): void => {
      if (target !== null && target !== locale && table.locales.includes(target)) {
        onLanguage(target);
      }
      setStoredList("all");
      setRound((current) => current + 1);
      setQuery("");
      setOnlyMine(false);
      setStoredEntry(id);
    },
    [locale, table.locales, onLanguage, setStoredList, setOnlyMine, setStoredEntry],
  );
  const select = (id: string): void => setStoredEntry(id);
  const move = (step: -1 | 1): void => {
    const next = entries[index + step];
    if (next !== undefined) {
      setStoredEntry(next.id);
      requestAnimationFrame(() => props.editorRef.current?.focus());
    }
  };

  const open = lists.some((each) => each !== "done" && each !== "all" && (counts[each] ?? 0) > 0);
  // With nothing open and nothing chosen yet, the pane says so instead of showing the first finished string.
  const resting = !open && chosen === null && storedEntry === null;

  // A person who works in every language needs the language in the label; one who works in one knows it. The host
  // names the language in the reader's interface language, so a stored label does not stay in today's.
  const resume: ResumePoint | null =
    entry === undefined || resting
      ? null
      : {
          label:
            languageFocus === null
              ? { key: `${RESUME[list]}In`, values: { position: index + 1, language: { kind: "language", tag: locale } } }
              : { key: RESUME[list], values: { position: index + 1 } },
          intent: { queue: list, entry: entry.id, scope: locale },
        };
  useResumePoint(resume);

  let focus: ReactElement;
  if (entry === undefined || resting) {
    focus = !open && (list !== "all" || resting) ? (
      <AllDone
        table={table}
        locale={locale}
        uiLanguage={props.uiLanguage}
        documentId={context.document.id}
        activities={activities}
        onShowAll={() => chooseList("all")}
      />
    ) : (
      <div className="flex flex-col items-start gap-3 px-5 py-6">
        <p className="text-ui text-text-secondary">
          {needle !== ""
            ? t("work.queues.noMatch", { query: query.trim() })
            : onlyMine
              ? t("changes.noneMine")
              : t("work.focus.emptyList", { queue: queueName(t, list) })}
        </p>
        {needle !== "" ? (
          <Button type="button" variant="secondary" size="sm" onClick={() => setQuery("")}>
            {t("work.queues.clearSearch")}
          </Button>
        ) : onlyMine ? (
          <Button type="button" variant="secondary" size="sm" onClick={() => setOnlyMine(false)}>
            {t("changes.showEveryone")}
          </Button>
        ) : null}
      </div>
    );
  } else {
    const takeText = (text: string): void => setIncoming((current) => ({ text, serial: (current?.serial ?? 0) + 1 }));
    focus = (
      <Focus
        key={`${entry.id}\u0000${locale}`}
        table={table}
        entry={entry}
        locale={locale}
        list={list}
        position={index + 1}
        total={entries.length}
        canEdit={canEdit}
        suggestions={suggestions.byCell.get(entry.id)?.get(locale)}
        uiLanguage={props.uiLanguage}
        mod={props.mod}
        hasPrevious={index > 0}
        hasNext={index < entries.length - 1}
        onMove={move}
        change={props.change}
        latestDocument={latestDocument}
        editorRef={props.editorRef}
        onEscape={() => setListFocus((current) => current + 1)}
        announce={props.announce}
        incoming={incoming}
        context={
          <Context
            table={table}
            entry={entry}
            locale={locale}
            uiLanguage={props.uiLanguage}
            canEdit={mayWrite}
            onUseText={isSourceScope(table, locale) || !mayWrite ? undefined : takeText}
            announce={props.announce}
          />
        }
      />
    );
  }

  return (
    <div ref={rootRef} className="relative flex min-h-0 flex-1 flex-col">
    <div className="flex min-h-0 flex-1 flex-col @3xl/editor:flex-row">
      <div
        data-region="queues"
        className="flex min-h-0 shrink-0 flex-col border-b border-border @3xl/editor:w-72 @3xl/editor:border-e @3xl/editor:border-b-0"
      >
        <Queues
          peers={peersByEntry}
          table={table}
          locale={locale}
          languageName={languageName}
          lists={lists}
          counts={counts}
          list={list}
          entries={entries}
          selected={entry?.id ?? null}
          query={query}
          onList={chooseList}
          onSelect={select}
          onEnter={() => props.editorRef.current?.focus()}
          onQuery={setQuery}
          focusRequest={listFocus}
          mine={times.mine}
          onlyMine={onlyMine}
          onOnlyMine={(only) => {
            setOnlyMine(only);
            setStoredEntry(null);
          }}
          selection={selected}
          onSelectAll={mayWrite ? () => setSelected(new Set(entries.map((each) => each.id))) : undefined}
          uiLanguage={props.uiLanguage}
        />
      </div>
      <div data-region="focus" className="min-h-0 min-w-0 flex-1 overflow-y-auto">
        {hereNow.length === 0 ? null : (
          <p className="flex items-center gap-2 border-b border-border px-5 py-1.5 text-caption text-text-secondary" data-string-peers="">
            <Avatar person={hereNow[0] as LivePerson} className="size-6 border-2 border-live text-caption forced-colors:border-[CanvasText]" />
            <span>{hereSentence(hereNow)}</span>
          </p>
        )}
        <SuggestionActionsContext.Provider value={suggestions.actions}>{focus}</SuggestionActionsContext.Provider>
      </div>
      {changes === null ? null : (
        <DocumentChanges
          table={table}
          filter={changes}
          onFilter={setChanges}
          uiLanguage={props.uiLanguage}
          onGo={goTo}
          onClose={() => {
            setChanges(null);
            requestAnimationFrame(() => props.editorRef.current?.focus());
          }}
          className={DRAWER_PLACE}
        />
      )}
    </div>
      <BulkBar
        table={table}
        selected={selected}
        locale={locale}
        canEdit={mayWrite}
        languageName={(tag) => displayLanguage(tag, props.uiLanguage)}
        change={props.change}
        keyScope={rootRef}
        onClear={() => setSelected(NO_SELECTION)}
      />
    </div>
  );
}

/**
 * What the focus pane says when the working language has nothing open: done, and where the next work in the same
 * language is.
 *
 * @param props - the table, the language, the current document, the person's activities and a way to see every string
 * @returns the message
 */
function AllDone(props: {
  readonly table: TranslationTable;
  readonly locale: string;
  readonly uiLanguage: string;
  readonly documentId: string;
  readonly activities: readonly string[] | null;
  readonly onShowAll: () => void;
}): ReactElement {
  const t = messages.useT();
  const work = useProjectWork();
  // Tables of the same name in different folders are told apart by where they are, as the explorer does.
  const label = useDocumentLabel();
  const name = displayLanguage(props.locale, props.uiLanguage);
  const source = isSourceScope(props.table, props.locale);
  const queues: readonly QueueId[] = (
    source ? (["to-write", "made-outdated", "without-note", "source-problems"] as const) : (["to-translate", "outdated", "needs-review", "problems"] as const)
  ).filter((queue) => seesList(queue, props.activities));
  const next = work.documents
    .filter((document) => document.module === MODULE_ID && document.id !== props.documentId)
    .map((document) => {
      const counts = document.work.filter(
        (count) => queues.includes(count.queue as QueueId) && count.scope?.id.toLowerCase() === props.locale.toLowerCase(),
      );
      return { document, counts, total: counts.reduce((sum, count) => sum + count.count, 0) };
    })
    .filter((each) => each.total > 0)
    .sort((a, b) => b.total - a.total)
    .slice(0, 3);
  const total = props.table.entries.length;

  return (
    <div className="flex max-w-[60ch] flex-col items-start gap-4 px-5 py-8">
      <div className="flex items-start gap-3">
        <StateIcon state="done" className="mt-0.5 size-6" />
        <div className="flex flex-col gap-1">
          <h2 className="text-title text-foreground">{source ? t("work.done.sourceTitle", { language: name }) : t("work.done.title", { language: name })}</h2>
          <p className="text-ui text-text-secondary">
            {total === 0 ? t("work.done.noStrings") : t("work.done.text", { count: total })}
          </p>
        </div>
      </div>
      {next.length === 0 ? (
        total === 0 ? null : (
          <Button type="button" variant="secondary" onClick={props.onShowAll}>
            {t("work.done.showAll")}
          </Button>
        )
      ) : (
        <div className="flex w-full flex-col gap-2">
          <h3 className="text-heading text-foreground">{t("work.done.next", { language: name })}</h3>
          <ul className="flex w-full flex-col gap-1">
            {next.map((each, at) => (
              <li key={each.document.id} className="flex min-w-0 flex-wrap items-center justify-between gap-x-4 gap-y-1 py-1">
                <span className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
                  <span className="text-ui font-medium text-foreground">{label(each.document)}</span>
                  {each.counts.map((count) => (
                    <StateLabel
                      key={count.queue}
                      state={count.queue === "to-translate" || count.queue === "to-write" || count.queue === "without-note" ? "missing" : count.queue === "outdated" || count.queue === "made-outdated" ? "outdated" : count.queue === "needs-review" ? "review" : "problem"}
                      count={count.count}
                      label={queueName(t, count.queue as QueueId)}
                    />
                  ))}
                </span>
                <Button
                  type="button"
                  variant={at === 0 ? "primary" : "link"}
                  size="sm"
                  onClick={() => openDocument(each.document.id, { intent: { queue: each.counts[0]?.queue ?? queues[0] ?? "to-translate", scope: props.locale } })}
                >
                  {t("work.done.open", { document: label(each.document) })}
                </Button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
