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
 * The view of a translation table: the Work view, where people translate one string after another from the queues of
 * their language, and the Grid, where they compare languages and edit many strings at once.
 *
 * @packageDocumentation
 */

import "../module.css";

import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useReducer, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode } from "react";

import {
  languageDifference,
  openPlace,
  stableId,
  useConfirm,
  useCurrentUser,
  useDocument,
  useEditorContext,
  useLanguage,
  usePersonActivities,
  usePresence,
  useProjectLanguages,
  useShortcuts,
  useToast,
  useViewState,
  useWorkingLanguage,
} from "@parison/module-sdk";
import type { JsonPath, LivePerson, PresenceState, ReadOnlyReason, ViewShortcutGroup } from "@parison/module-sdk";
import { Button, ContextMenu, DropdownMenu, Kbd, StateIcon, Tabs, cn } from "@parison/ui";
import { Languages, Lock, Plus } from "lucide-react";

import { NO_FOCUS, commandForKey, findWork, focusOn, navigate, resolveFocus } from "../grid/navigation.ts";
import type { GridFocus, GridView, NavigationCommand } from "../grid/navigation.ts";
import { messages } from "../messages.ts";
import {
  MAX_KEY_LENGTH,
  TableRuleError,
  addLocale,
  confirmText,
  insertEntry,
  isOwned,
  keyProblem,
  missingCount,
  removeEntries,
  removeLocale,
  setSourceLocale,
  setText,
  textOf,
} from "../table.ts";
import { textState } from "../states.ts";
import type { KeyProblem, TranslationEntry, TranslationTable } from "../table.ts";
import { scopeReason, useLanguageAccess } from "./access/languageAccess.ts";
import { CellEditor } from "./CellEditor.tsx";
import { cellTextConflict, conflictsOfText, holdCellText, holdRemovedChange } from "./holdText.ts";
import type { HeldText } from "./holdText.ts";
import type { CommitMove } from "./CellEditor.tsx";
import { useContributedColumns } from "./columns.tsx";
import { BulkBar } from "./bulk/BulkBar.tsx";
import { TABLE, displayLanguage } from "./document.ts";
import { EntryPanel } from "./EntryPanel.tsx";
import type { EntryPanelProps } from "./EntryPanel.tsx";
import { DRAWER_PLACE, DocumentChanges, useChangesDrawer, useChangesIntent } from "./history/DocumentChanges.tsx";
import { useChangeTimes } from "./history/useChangeTimes.ts";
import { Grid } from "./Grid.tsx";
import { isMe, nameInSentence } from "./people/names.ts";
import { useKeepOffer } from "./source/SourceChange.tsx";
import { firstSuggestion } from "./suggestions/textSuggestions.ts";
import { SuggestionActionsContext, useTextSuggestions } from "./suggestions/useTextSuggestions.ts";
import type { Editing, GridLabels } from "./Grid.tsx";
import { columnContribution, columnLocale, filterRows, restoreEntry, textColumn, visibleColumns } from "./rows.ts";
import type { VisibleRow } from "./rows.ts";
import { Toolbar } from "./Toolbar.tsx";
import { LanguageStrip } from "./work/LanguageStrip.tsx";
import { SpeakersProvider, useSpeakerDirectory } from "./speakers.tsx";
import { useStructuralQuestions } from "./structural.ts";
import { listCounts, listsOf, seesList, sourceQueuesOf } from "./work/queues.ts";
import type { ListId } from "./work/queues.ts";
import { queueName, stateLook } from "./work/words.ts";
import { WorkView } from "./work/WorkView.tsx";

/** A new string that exists only in the editor until its key is valid. */
interface Draft {
  /** The id the string will have. */
  readonly id: string;
  /** The string it will follow, or `null` to come first. */
  readonly afterId: string | null;
}

/** No rows. */
const NO_ROWS: ReadonlySet<string> = new Set();

/**
 * Where a person is in a table, as the Grid view publishes it to the others on the table.
 */
interface TablePresence extends PresenceState {
  /** The cell in focus: the string's id and the column. */
  readonly cursor?: { readonly row: string; readonly column: string | null };
}

/** Nobody else on any row. */
const NOBODY_ON_ROWS: ReadonlyMap<string, readonly LivePerson[]> = new Map();

/** How many others the status line names with their row. */
const NAMED_PEERS = 3;

/**
 * Names people as a sentence part in the interface language, such as "Ada and Ben".
 *
 * @param people - the people
 * @param language - the interface language
 * @param name - forms one name as the language addresses a person
 * @returns the names joined
 */
function namePeople(people: readonly LivePerson[], language: string, name: (person: LivePerson) => string): string {
  const names = people.map(name);
  return typeof Intl.ListFormat === "function" ? new Intl.ListFormat(language, { type: "conjunction" }).format(names) : names.join(", ");
}

/**
 * Applies an operation of the model, keeping the content when the operation's rule refuses it, as when someone else
 * removed the string a moment ago.
 *
 * @param table - the current content
 * @param operation - the operation
 * @returns the changed content, or `table` if the operation was refused
 */
function attempt(table: TranslationTable, operation: (table: TranslationTable) => TranslationTable): TranslationTable {
  try {
    return operation(table);
  } catch (error) {
    if (error instanceof TableRuleError) {
      return table;
    }
    throw error;
  }
}

/**
 * Tells whether the platform labels its shortcut modifier as the Command key (⌘) instead of Ctrl.
 *
 * @returns `true` on macOS and iOS
 */
function commandKeyPlatform(): boolean {
  return typeof navigator !== "undefined" && /Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent);
}

/**
 * The properties of {@link GridEditor}.
 */
interface GridEditorProps {
  /** The language the person works in: its column follows the source, its queues are the chips, F8 finds its work. */
  readonly locale: string;
  /** Starts a new string when the grid appears, as "Add the first string" in the Work view asks. */
  readonly startNew: boolean;
  /** Called once the new string asked for by `startNew` is started. */
  readonly onStarted: () => void;
}

/**
 * Reads the person's text from a conflict of a cell: the text itself, or the text of the language's entry.
 *
 * @param path - the conflict's place
 * @param mine - the person's value there
 * @returns the text, or `undefined` when the conflict is about something else of the cell
 */
function textOfConflict(path: JsonPath, mine: unknown): string | undefined {
  if (path.length === 5 && path[4] === "text") {
    return typeof mine === "string" ? mine : undefined;
  }
  if (path.length === 4 && typeof mine === "object" && mine !== null && typeof (mine as { text?: unknown }).text === "string") {
    return (mine as { text: string }).text;
  }
  return undefined;
}

/**
 * The Grid view of a translation table: every string as a row, the source and the working language first.
 *
 * @remarks
 * It answers "how do the languages compare, and where are the gaps?": every cell says its state with its hue, icon and
 * word, the queue chips above say what is left in the working language and show it, and the details panel holds what
 * the grid only hints at, the key, note, speaker and maximum length.
 *
 * Keyboard first: the grid follows the WAI-ARIA grid pattern. Enter or F2 edits a cell and typing replaces it (`?`
 * opens the shortcut sheet instead); F8 and Shift+F8 jump to the next and previous text that needs work in the working language; Space selects the row,
 * Shift+↑/↓ extends the selection and Ctrl/⌘+A selects every shown row; Alt+Enter opens the details; Ctrl/⌘+Enter
 * adds a string after the current one; Delete clears a text; Ctrl/⌘+F reaches the search; Ctrl/⌘+Z and Ctrl/⌘+Y undo
 * and redo. People who may only read the table move through it the same way and can copy any cell.
 *
 * The search, the chosen chip, the hidden columns, the focused cell, the open panel and the scroll position are view
 * state: they are back as they were when the document comes to the front again.
 *
 * @param props - the working language, and whether to start a new string at once
 * @returns the grid view
 */
function GridEditor(props: GridEditorProps): ReactElement {
  const { locale } = props;
  const document = useDocument(TABLE);
  // Callbacks that run later, such as a toast's "Undo", act on the content of that moment.
  const documentRef = useRef(document);
  useLayoutEffect(() => {
    documentRef.current = document;
  });
  const table = document.content;
  const canEdit = document.canEdit;
  const t = messages.useT();
  const language = useLanguage();
  const context = useEditorContext();
  const toast = useToast();
  const confirm = useConfirm();
  const contributed = useContributedColumns();
  const speakerDirectory = useSpeakerDirectory();
  const offerKeep = useKeepOffer((update, options) => documentRef.current.change(update, options));
  const questions = useStructuralQuestions();
  const project = useProjectLanguages();
  const person = usePersonActivities();
  const activities = person.chosen ? person.own : null;
  const commandKey = useMemo(() => commandKeyPlatform(), []);
  const mod = commandKey ? "⌘" : t("changes.ctrl");

  const [query, setQueryState] = useViewState("query", "");
  const [chosenList, setListState] = useViewState<ListId>("list", "all");
  const [hidden, setHidden] = useViewState<readonly string[]>("hidden", []);
  const [focus, setFocus] = useViewState<GridFocus>("focus", NO_FOCUS);
  const [panelOpen, setPanelOpen] = useViewState("panel", false);
  const [, setPanelTab] = useViewState<"details" | "history">("panelTab", "details");
  const [pinned, setPinned] = useState<ReadonlySet<string>>(NO_ROWS);
  const [selected, setSelected] = useState<ReadonlySet<string>>(NO_ROWS);
  const [onlyMine, setOnlyMineState] = useViewState("gridOnlyMine", false);
  const [changes, setChanges] = useChangesDrawer();
  const times = useChangeTimes(document.content.sourceLocale);
  const rootRef = useRef<HTMLDivElement>(null);
  const selectionAnchor = useRef<string | null>(null);
  // "Add the first string" in the Work view opens the grid on a new string, ready for its key.
  const [draft, setDraft] = useState<Draft | null>(() =>
    props.startNew ? { id: stableId(), afterId: document.content.entries.at(-1)?.id ?? null } : null,
  );
  const [editingState, setEditing] = useState<Editing | null>(() =>
    draft === null ? null : { rowId: draft.id, columnId: textColumn(document.content.sourceLocale) },
  );
  const [announcement, setAnnouncement] = useState({ text: "", serial: 0 });
  const [focusRequest, requestFocus] = useReducer((count: number) => count + 1, 0);
  const [pageSize, setPageSize] = useState(10);
  const filterId = useId();

  const languageName = useCallback((tag: string): string => displayLanguage(tag, language), [language]);
  const announce = useCallback((text: string) => setAnnouncement((current) => ({ text, serial: current.serial + 1 })), []);

  // A rule can let the person change only some languages: the others stay visible, read-only, and say why.
  const access = useLanguageAccess(canEdit);
  const mayChangeLanguage = access.mayChange;
  const localeKey = table.locales.join("\u0000");
  const readOnlyLocales = useMemo(
    (): ReadonlySet<string> => new Set(canEdit ? localeKey.split("\u0000").filter((each) => each !== "" && !mayChangeLanguage(each)) : []),
    [canEdit, localeKey, mayChangeLanguage],
  );
  const reason = access.allowed === null ? "" : scopeReason(t, access.allowed, language);
  /**
   * Tells whether the person may change a language's texts, and says why not when they may not.
   *
   * @param cellLocale - the language
   * @returns `true` when the change may go ahead
   */
  const mayWrite = (cellLocale: string): boolean => {
    if (!canEdit) {
      announce(t("status.readOnly"));
      return false;
    }
    if (!mayChangeLanguage(cellLocale)) {
      announce(t("agents.scope.cell", { language: languageName(cellLocale), reason }));
      return false;
    }
    return true;
  };
  /**
   * Tells whether the person may add or remove strings and change their keys, notes and limits, which belong to every
   * language, and says why not when they may not.
   *
   * @returns `true` when no rule about languages narrows the person
   */
  const mayChangeStrings = (): boolean => {
    if (access.allowed !== null) {
      announce(t("agents.scope.strings", { reason }));
      return false;
    }
    return true;
  };
  const suggestions = useTextSuggestions(table, announce, mayChangeLanguage, language);

  // A chip of another language, or one the table no longer offers, shows every string.
  const list: ListId = listsOf(table, locale, activities).includes(chosenList) ? chosenList : "all";
  const counts = useMemo(() => listCounts(table, locale), [table, locale]);
  const sourceColumn = textColumn(table.sourceLocale);
  const filtering = query.trim() !== "" || list !== "all" || onlyMine;
  const filtered = useMemo(() => {
    const rows = filterRows(table, query, locale, list, pinned);
    return onlyMine ? rows.filter((row) => times.mine.has(row.entry.id) || pinned.has(row.entry.id)) : rows;
  }, [table, query, locale, list, pinned, onlyMine, times.mine]);
  const rows = useMemo((): readonly VisibleRow[] => {
    if (draft === null) {
      return filtered;
    }
    const row: VisibleRow = { entry: { id: draft.id, key: "", texts: {} }, number: 0 };
    const after = draft.afterId === null ? -1 : filtered.findIndex((each) => each.entry.id === draft.afterId);
    const at = draft.afterId === null ? 0 : after < 0 ? filtered.length : after + 1;
    return [...filtered.slice(0, at), row, ...filtered.slice(at)];
  }, [filtered, draft]);
  const columnKey = visibleColumns(table, hidden, locale, contributed.keys).join("\u0000");
  const columns = useMemo(() => (columnKey === "" ? [] : columnKey.split("\u0000")), [columnKey]);
  const entries = useMemo(() => new Map(table.entries.map((entry) => [entry.id, entry])), [table.entries]);
  const rowIds = useMemo(() => rows.map((row) => row.entry.id), [rows]);
  const view = useMemo(
    (): GridView => ({
      rowIds,
      columnIds: columns,
      pageSize,
      needsWork: (rowId, columnId) => {
        const entry = entries.get(rowId);
        if (entry === undefined || columnLocale(columnId) !== locale || !table.locales.includes(locale)) {
          return false;
        }
        // An agent's suggestion waiting in the working language needs someone's decision, like a gap does.
        const suggested = firstSuggestion(suggestions.byCell.get(rowId)?.get(locale));
        if (suggested !== undefined && !suggested.outdated) {
          return true;
        }
        return locale === table.sourceLocale
          ? sourceQueuesOf(table, entry).some((queue) => seesList(queue, activities))
          : textState(table, entry, locale) !== "done";
      },
    }),
    [rowIds, columns, pageSize, entries, locale, table, activities, suggestions.byCell],
  );
  const shown = resolveFocus(focus, view);

  // Others on the table see the cell in focus; this view shows on which rows the others are.
  const presence = usePresence<TablePresence>();
  const me = useCurrentUser().username;
  const publishPresence = presence.publish;
  useEffect(() => {
    publishPresence({ cursor: shown.rowId === null ? undefined : { row: shown.rowId, column: shown.columnId } });
  }, [publishPresence, shown.rowId, shown.columnId]);
  const peersByRow = useMemo(() => {
    const byRow = new Map<string, LivePerson[]>();
    for (const peer of presence.others) {
      const row = peer.state?.cursor?.row;
      // The person's own agent is someone else on the table, shown with its badge and named with the person.
      if (row === undefined || isMe(peer.person, me)) {
        continue;
      }
      const here = byRow.get(row) ?? [];
      const key = peer.person.participant ?? peer.person.id;
      if (!here.some((person) => (person.participant ?? person.id) === key)) {
        here.push(peer.person);
      }
      byRow.set(row, here);
    }
    return byRow.size === 0 ? NOBODY_ON_ROWS : (byRow as ReadonlyMap<string, readonly LivePerson[]>);
  }, [presence.others, me]);

  const entryOf = useCallback(
    (rowId: string): TranslationEntry | undefined =>
      draft !== null && rowId === draft.id ? { id: draft.id, key: "", texts: {} } : entries.get(rowId),
    [draft, entries],
  );

  // A string or a column someone else removed takes its edit with it.
  const editing =
    editingState !== null && entryOf(editingState.rowId) !== undefined && columns.includes(editingState.columnId) ? editingState : null;
  // Strings someone else removed leave the selection.
  const selection = useMemo(() => new Set([...selected].filter((id) => entries.has(id))), [selected, entries]);

  const setQuery = (next: string): void => {
    setQueryState(next);
    setPinned(NO_ROWS);
  };
  const setList = (next: ListId): void => {
    setListState(next);
    setPinned(NO_ROWS);
  };
  const setOnlyMine = (next: boolean): void => {
    setOnlyMineState(next);
    setPinned(NO_ROWS);
  };
  const pin = (id: string): void => setPinned((current) => (current.has(id) ? current : new Set([...current, id])));

  const toggleRow = (rowId: string, extend: boolean): void => {
    if (draft !== null && rowId === draft.id) {
      return;
    }
    const anchor = selectionAnchor.current;
    setSelected((current) => {
      const next = new Set(current);
      if (extend && anchor !== null && rowIds.includes(anchor)) {
        const [from, to] = [rowIds.indexOf(anchor), rowIds.indexOf(rowId)].sort((a, b) => a - b) as [number, number];
        for (const id of rowIds.slice(from, to + 1)) {
          if (id !== draft?.id) {
            next.add(id);
          }
        }
      } else if (next.has(rowId)) {
        next.delete(rowId);
      } else {
        next.add(rowId);
      }
      return next;
    });
    selectionAnchor.current = rowId;
  };
  const selectAll = (select: boolean): void => {
    setSelected(select ? new Set(rowIds.filter((id) => id !== draft?.id)) : NO_ROWS);
  };

  const startEdit = (rowId: string | null, columnId: string | null, replace?: string): void => {
    if (rowId === null || columnId === null || columnLocale(columnId) === null) {
      return;
    }
    if (draft !== null && rowId === draft.id && columnId !== sourceColumn) {
      return;
    }
    if (!mayWrite(columnLocale(columnId) as string)) {
      return;
    }
    setFocus((current) => focusOn(view, rowId, columnId) ?? current);
    setEditing({ rowId, columnId, replace });
  };

  const startDraft = (): void => {
    const current = shown.rowId !== null && shown.rowId !== draft?.id ? shown.rowId : null;
    const afterId = current ?? filtered.at(-1)?.entry.id ?? table.entries.at(-1)?.id ?? null;
    const id = stableId();
    const column = columns.includes(sourceColumn) ? sourceColumn : null;
    if (column === null) {
      setHidden((hiddenNow) => hiddenNow.filter((each) => each !== table.sourceLocale));
    }
    setDraft({ id, afterId });
    setFocus({ rowId: id, columnId: sourceColumn, rowIndex: 0, columnIndex: 0 });
    setEditing({ rowId: id, columnId: sourceColumn });
  };
  // A new string is the source writers' change: anybody else is asked first, with what it means for the others.
  const insertDraft = (): void => {
    if (!mayWrite(table.sourceLocale) || !mayChangeStrings()) {
      return;
    }
    void questions.createString().then((go) => {
      if (go) {
        startDraft();
      } else {
        requestFocus();
      }
    });
  };

  /**
   * Tells whether a row is a string of a module document, which goes only with its document.
   *
   * @param rowId - the row's string id
   * @returns `true` if the string is owned
   */
  const isOwnedRow = (rowId: string): boolean => {
    const entry = entries.get(rowId);
    return entry !== undefined && isOwned(entry);
  };

  const removeEntry = (rowId: string): void => {
    const entry = entries.get(rowId);
    if (entry === undefined || !canEdit) {
      return;
    }
    // A string goes with every text it has, so removing it needs the right to change each of their languages.
    if (!mayChangeStrings()) {
      return;
    }
    // A string of a module document goes only with its document.
    if (isOwned(entry)) {
      toast({ kind: "error", message: t("problem.ownedRow", { value: entry.key }) });
      return;
    }
    const index = table.entries.indexOf(entry);
    document.change((current) => removeEntries(current, [rowId]), { label: t("change.remove") });
    setSelected((current) => new Set([...current].filter((id) => id !== rowId)));
    requestFocus();
    toast({
      message: t("entry.removed", { key: entry.key }),
      action: {
        label: t("entry.undo"),
        run: () => {
          let failed = false;
          documentRef.current.change(
            (current) => {
              const restored = restoreEntry(current, entry, index);
              failed = restored === null;
              return restored ?? current;
            },
            { label: t("change.restore") },
          );
          if (failed) {
            toast({ message: t("entry.restoreFailed", { key: entry.key }), kind: "error" });
          }
        },
      },
    });
  };

  const clearCell = (rowId: string, columnId: string): void => {
    const cellLocale = columnLocale(columnId);
    if (cellLocale === null || (draft !== null && rowId === draft.id)) {
      return;
    }
    if (!mayWrite(cellLocale)) {
      return;
    }
    document.change((current) => attempt(current, (each) => setText(each, rowId, cellLocale, "")), { label: t("change.clearText") });
  };

  /**
   * Keeps a text of the person's as their version of a cell, without writing it: for a text the document never had,
   * typed on top of a value another person's save has moved or removed since.
   *
   * @param seen - the string as the field last showed it
   * @param cellLocale - the language of the text
   * @param text - the text
   * @returns what became of the text
   */
  const holdText = (seen: TranslationEntry, cellLocale: string, text: string): HeldText => holdCellText(documentRef.current, seen, cellLocale, text);

  /**
   * Ends the edit of a cell whose text met another person's save, deciding nothing: the text is kept as the
   * person's version, and the focus moves on.
   *
   * @param text - the text of the field
   * @param move - where the focus goes next
   * @returns `true` when the text is kept and the edit is over
   */
  const holdEdit = (text: string, move: CommitMove): boolean => {
    const edit = editing;
    const cellLocale = edit === null ? null : columnLocale(edit.columnId);
    const entry = edit === null ? undefined : entries.get(edit.rowId);
    if (edit === null || cellLocale === null || entry === undefined || holdText(entry, cellLocale, text) === "lost") {
      return false;
    }
    setEditing(null);
    if (filtering) {
      pin(edit.rowId);
    }
    if (move !== "none") {
      setFocus((current) => {
        const next = navigate(current, view, move);
        return next === NO_FOCUS ? current : next;
      });
      requestFocus();
    }
    return true;
  };

  /**
   * Takes care of a text whose field went away without the person ending the edit: stores it when the cell is as the
   * field showed it, keeps it as the person's version otherwise, and says so when its string was removed.
   *
   * @param seen - the string as the field last showed it
   * @param cellLocale - the language of the text
   * @param shown - the stored text the field last showed beside the person's, or `null` when it held a conflict
   * @param text - the text of the field
   */
  const abandonEdit = (seen: TranslationEntry, cellLocale: string, shown: string | null, text: string): void => {
    const handle = documentRef.current;
    const now = handle.content.entries.find((entry) => entry.id === seen.id);
    const place = t("edit.text", { key: seen.key, language: languageName(cellLocale) });
    if (now !== undefined && shown !== null && (textOf(now, cellLocale) ?? "") === shown && handle.content.locales.includes(cellLocale)) {
      // Nobody changed the cell under the text: it is stored, as leaving the field would have stored it.
      const outcome = handle.change(
        (current) => {
          const written = attempt(current, (each) => setText(each, seen.id, cellLocale, text));
          return cellLocale === current.sourceLocale ? written : attempt(written, (each) => confirmText(each, seen.id, cellLocale));
        },
        { label: t("change.text") },
      );
      if (outcome === "applied" || outcome === "unchanged") {
        return;
      }
    }
    const kept = holdText(seen, cellLocale, text);
    if (kept === "keptRemoved") {
      toast({ kind: "info", message: t("edit.heldRemoved", { key: seen.key, text }) });
    } else if (kept === "lost") {
      toast({ kind: "error", message: t("edit.notKept", { text, place }) });
    }
  };

  /**
   * Changes a string's details from the panel; what was typed for a string someone else removed is kept with it, and
   * the person hears where.
   *
   * @param seen - the string as the panel showed it
   * @param text - what the person typed or chose
   * @param update - the change
   * @param options - the label of the step
   */
  const changeDetails: EntryPanelProps["change"] = (seen, text, update, options) => {
    let gone = false;
    documentRef.current.change((current) => {
      gone = !current.entries.some((entry) => entry.id === seen.id);
      return gone ? current : update(current);
    }, options);
    if (!gone) {
      return;
    }
    // A field that goes with its string saves before this view has the document without it; a moment later it has.
    queueMicrotask(() => {
      if (holdRemovedChange(documentRef.current, seen, table, update) === "keptRemoved") {
        toast({ kind: "info", message: t("edit.heldRemoved", { key: seen.key, text }) });
      } else {
        toast({ kind: "error", message: t("edit.notKept", { text, place: seen.key }) });
      }
    });
  };

  const commit = (text: string, move: CommitMove): boolean => {
    const edit = editing;
    if (edit === null) {
      setEditing(null);
      return true;
    }
    // A text the table refuses now, because another conflict locks its string or the table cannot be changed, is
    // kept as the person's version instead; where that fails too, the field stays open with it.
    const { rowId: editedRow, columnId: editedColumn } = edit;
    const editedLocale = columnLocale(editedColumn);
    const edited = entries.get(editedRow);
    if (!(draft !== null && editedRow === draft.id) && editedLocale !== null && edited !== undefined && (textOf(edited, editedLocale) ?? "") !== text) {
      const outcome = document.change(
        (current) => {
          const written = attempt(current, (each) => setText(each, editedRow, editedLocale, text));
          return editedLocale === current.sourceLocale ? written : attempt(written, (each) => confirmText(each, editedRow, editedLocale));
        },
        { label: t("change.text") },
      );
      const refused = outcome === "locked" || outcome === "readOnly";
      if (refused && holdText(edited, editedLocale, text) === "lost") {
        return false;
      }
      if (!refused && editedLocale === table.sourceLocale) {
        offerKeep(table, edited, textOf(edited, editedLocale) ?? "", text);
      }
    }
    setEditing(null);
    const { rowId, columnId } = edit;
    if (draft !== null && rowId === draft.id) {
      const afterId = draft.afterId;
      document.change(
        (current) => {
          const after = afterId !== null && current.entries.some((entry) => entry.id === afterId) ? afterId : (current.entries.at(-1)?.id ?? null);
          return attempt(current, (each) => insertEntry(each, after, text, rowId));
        },
        { label: t("change.add") },
      );
      setDraft(null);
      pin(rowId);
      setFocus({ rowId, columnId: sourceColumn, rowIndex: shown.rowIndex, columnIndex: columns.indexOf(sourceColumn) });
      if (move !== "none") {
        setEditing({ rowId, columnId: sourceColumn });
      }
      return true;
    }
    const cellLocale = columnLocale(columnId);
    const entry = entries.get(rowId);
    if (cellLocale !== null && entry !== undefined) {
      const changed = (textOf(entry, cellLocale) ?? "") !== text;
      // Enter on a draft or an outdated text confirms it as it stands, as "Confirm" in the Work view does.
      const confirming = !changed && move !== "none" && cellLocale !== table.sourceLocale;
      if (confirming) {
        document.change((current) => attempt(current, (each) => confirmText(each, rowId, cellLocale)), { label: t("change.confirm") });
      }
    }
    if (filtering) {
      pin(rowId);
    }
    if (move !== "none") {
      setFocus((current) => {
        const next = navigate(current, view, move);
        return next === NO_FOCUS ? current : next;
      });
      requestFocus();
    }
    return true;
  };

  const cancel = (byKey: boolean): void => {
    setEditing(null);
    if (draft !== null && editing !== null && editing.rowId === draft.id) {
      const back = draft.afterId;
      setDraft(null);
      if (back !== null) {
        setFocus((current) => focusOn(view, back, sourceColumn) ?? current);
      }
    }
    if (byKey) {
      requestFocus();
    }
  };

  const jump = (command: NavigationCommand): void => {
    if (command === "nextWork" || command === "previousWork") {
      const match = findWork(focus, view, command === "nextWork" ? "forward" : "backward");
      if (match === null) {
        announce(t("status.noWork", { language: languageName(locale) }));
        return;
      }
      setFocus(match.focus);
      if (match.wrapped) {
        announce(t(command === "nextWork" ? "status.wrappedForward" : "status.wrappedBackward"));
      }
      return;
    }
    setFocus((current) => {
      const next = navigate(current, view, command);
      return next === NO_FOCUS ? current : next;
    });
  };

  const togglePanel = (): void => {
    setPanelOpen(!panelOpen);
  };

  const onCellKey = (event: KeyboardEvent<HTMLElement>): void => {
    if (editing !== null) {
      return;
    }
    const modified = event.ctrlKey || event.metaKey;
    const key = event.key;
    // Alt+Shift+Y accepts and Alt+Shift+N rejects the agent's suggestion on the cell in focus.
    if (event.altKey && event.shiftKey && !modified && (event.code === "KeyY" || event.code === "KeyN")) {
      event.preventDefault();
      const cellLocale = shown.columnId === null ? null : columnLocale(shown.columnId);
      const item = shown.rowId === null || cellLocale === null ? undefined : firstSuggestion(suggestions.byCell.get(shown.rowId)?.get(cellLocale));
      if (item === undefined) {
        announce(t("agents.suggestion.none"));
      } else if (mayWrite(item.locale)) {
        if (event.code === "KeyY" && item.outdated) {
          announce(t("agents.suggestion.outdatedHint"));
        } else {
          suggestions.actions.decide(item, event.code === "KeyY" ? "accept" : "reject");
        }
      }
      return;
    }
    if (modified && !event.altKey && (key === "z" || key === "Z")) {
      event.preventDefault();
      if (event.shiftKey) {
        document.history.redo();
      } else {
        document.history.undo();
      }
      return;
    }
    if (modified && !event.altKey && (key === "y" || key === "Y")) {
      event.preventDefault();
      document.history.redo();
      return;
    }
    if (modified && !event.altKey && !event.shiftKey && (key === "a" || key === "A")) {
      event.preventDefault();
      selectAll(true);
      return;
    }
    // The same key as in the focus view opens the history of the string in focus, here in the entry panel.
    if (event.altKey && event.shiftKey && !modified && event.code === "KeyH" && shown.rowId !== null) {
      event.preventDefault();
      setPanelTab("history");
      setPanelOpen(true);
      return;
    }
    if (modified && key === "Enter") {
      event.preventDefault();
      insertDraft();
      return;
    }
    if (event.altKey && !modified && key === "Enter") {
      event.preventDefault();
      togglePanel();
      return;
    }
    if (!modified && !event.altKey && (key === "Enter" || key === "F2")) {
      event.preventDefault();
      startEdit(shown.rowId, shown.columnId);
      return;
    }
    if (!modified && !event.altKey && key === " ") {
      event.preventDefault();
      if (shown.rowId !== null) {
        toggleRow(shown.rowId, event.shiftKey);
      }
      return;
    }
    if (event.shiftKey && !modified && !event.altKey && (key === "ArrowDown" || key === "ArrowUp")) {
      event.preventDefault();
      const from = shown.rowId;
      const next = navigate(shown, view, key === "ArrowDown" ? "down" : "up");
      if (from !== null && next.rowId !== null) {
        setSelected((current) => new Set([...current, from, next.rowId as string].filter((id) => id !== draft?.id)));
        selectionAnchor.current ??= from;
        setFocus(next);
      }
      return;
    }
    if (key === "Escape" && !modified && selection.size > 0) {
      event.preventDefault();
      setSelected(NO_ROWS);
      return;
    }
    if (!modified && !event.altKey && (key === "Delete" || key === "Backspace")) {
      event.preventDefault();
      if (shown.rowId !== null && shown.columnId !== null) {
        clearCell(shown.rowId, shown.columnId);
      }
      return;
    }
    const command = commandForKey(event);
    if (command !== null) {
      event.preventDefault();
      jump(command);
      return;
    }
    if (key === "Process") {
      startEdit(shown.rowId, shown.columnId);
      return;
    }
    // `?` opens the shortcut sheet everywhere outside a text field, the grid included; Enter edits a cell to type one.
    if (key === "?" && !modified && !event.altKey) {
      return;
    }
    if (key.length === 1 && !modified && !event.altKey) {
      event.preventDefault();
      startEdit(shown.rowId, shown.columnId, key);
    }
  };

  const onViewKey = (event: KeyboardEvent<HTMLElement>): void => {
    if (event.defaultPrevented) {
      return;
    }
    const modified = event.ctrlKey || event.metaKey;
    if (modified && !event.altKey && !event.shiftKey && (event.key === "f" || event.key === "F")) {
      event.preventDefault();
      const field = globalThis.document.getElementById(filterId);
      if (field instanceof HTMLInputElement) {
        field.focus();
        field.select();
      }
      return;
    }
    if (event.key === "F8" && !modified && !event.altKey && editing === null) {
      event.preventDefault();
      jump(event.shiftKey ? "previousWork" : "nextWork");
      requestFocus();
    }
  };

  const copyText = (): string | null => {
    const entry = shown.rowId === null ? undefined : entries.get(shown.rowId);
    const cellLocale = shown.columnId === null ? null : columnLocale(shown.columnId);
    return entry === undefined || cellLocale === null ? null : (textOf(entry, cellLocale) ?? "");
  };
  const copy = (text: string | null): void => {
    if (text !== null) {
      void navigator.clipboard?.writeText(text).then(() => announce(t("status.copied")), () => undefined);
    }
  };

  const removeLanguage = async (tag: string): Promise<void> => {
    const current = documentRef.current.content;
    const count = current.entries.length - missingCount(current, tag);
    const name = languageName(tag);
    const confirmed = await confirm({
      title: t("language.removeTitle", { language: name }),
      description: t("language.removeText", { count, language: name }),
      confirmLabel: t("language.removeConfirm", { language: name }),
      cancelLabel: t("language.keep"),
      destructive: true,
    });
    if (!confirmed) {
      return;
    }
    documentRef.current.change((latest) => attempt(latest, (each) => removeLocale(each, tag)), { label: t("change.removeLanguage") });
    setHidden((hiddenNow) => hiddenNow.filter((each) => each !== tag));
  };

  const setColumn = (column: string, visible: boolean): void => {
    setHidden((current) => (visible ? current.filter((each) => each !== column) : current.includes(column) ? current : [...current, column]));
  };

  const columnMenu = (columnId: string): ReactNode => {
    const cellLocale = columnLocale(columnId);
    const hideKey = cellLocale ?? columnContribution(columnId);
    const hide = hideKey === null ? null : <DropdownMenu.Item onSelect={() => setColumn(hideKey, false)}>{t("grid.hideColumn")}</DropdownMenu.Item>;
    // The source and the languages belong to every language: only someone no rule narrows to some may change them.
    if (cellLocale === null || !canEdit || access.allowed !== null) {
      return hide;
    }
    const source = cellLocale === table.sourceLocale;
    // The column menu only lets the table follow the project's languages: it makes the project's source language the
    // table's source, and removes a language the project does not have. Anything else is the Languages page's.
    const known = project.languages.languages.length > 0;
    const projectSource = known && project.languages.source?.toLowerCase() === cellLocale.toLowerCase();
    const projectHas = known && project.languages.languages.some((each) => each.toLowerCase() === cellLocale.toLowerCase());
    const canMakeSource = !source && (!known || projectSource);
    const canRemove = !source && (!known || !projectHas);
    return (
      <>
        {!canMakeSource ? null : (
          <DropdownMenu.Item
            onSelect={() => document.change((current) => attempt(current, (each) => setSourceLocale(each, cellLocale)), { label: t("change.source") })}
          >
            {t("grid.makeSource")}
          </DropdownMenu.Item>
        )}
        {hide}
        {!canRemove ? null : (
          <>
            <DropdownMenu.Separator />
            <DropdownMenu.Item className="text-state-problem-text" onSelect={() => void removeLanguage(cellLocale)}>
              {t("grid.removeLanguage")}
            </DropdownMenu.Item>
          </>
        )}
      </>
    );
  };

  const keyMessage = (problem: KeyProblem | null): string | null => {
    switch (problem) {
      case null:
        return null;
      case "empty":
        return t("edit.keyEmpty");
      case "tooLong":
        return t("edit.keyTooLong", { max: MAX_KEY_LENGTH });
      case "invalidCharacters":
        return t("edit.keyInvalid");
      case "duplicate":
        return t("edit.keyDuplicate");
    }
  };

  // The request is taken once; the host forgets it, so the grid does not start another string later.
  const { startNew, onStarted } = props;
  useEffect(() => {
    if (startNew) {
      onStarted();
    }
  }, [startNew, onStarted]);

  let editor: ReactNode = null;
  const editedEntry = editing === null ? undefined : entryOf(editing.rowId);
  if (editing !== null && editedEntry !== undefined) {
    const { rowId, columnId, replace } = editing;
    const isDraft = draft !== null && rowId === draft.id;
    const cellLocale = columnLocale(columnId) ?? table.sourceLocale;
    // A text the person changed that met another person's save of it waits in the document; the cell's editor offers
    // the person's text again, with the other one beside it.
    const cellConflict = cellTextConflict(document.conflicts, rowId, cellLocale);
    const conflictText = cellConflict === undefined ? undefined : textOfConflict(cellConflict.path, cellConflict.mine);
    editor = isDraft ? (
      <CellEditor
        key={`${rowId} key`}
        initial={replace ?? ""}
        label={t("edit.newKey")}
        placeholder={t("edit.newKeyPlaceholder")}
        multiline={false}
        mono
        creates
        validate={(text) => {
          // A newcomer types the string's text where its key goes; the message says which is which.
          const problem = keyProblem(documentRef.current.content, text);
          return problem === "invalidCharacters" ? t("edit.newKeyInvalid") : keyMessage(problem);
        }}
        onCommit={commit}
        onCancel={cancel}
      />
    ) : (
      <CellEditor
        key={`${rowId} ${columnId}`}
        initial={replace ?? conflictText ?? textOf(editedEntry, cellLocale) ?? ""}
        current={textOf(editedEntry, cellLocale) ?? ""}
        {...(cellConflict === undefined || conflictText === undefined
          ? {}
          : { conflict: { take: () => conflictsOfText(documentRef.current.conflicts, rowId, cellLocale).forEach((each) => each.takeTheirs()) } })}
        onHold={holdEdit}
        onAbandon={(text) => abandonEdit(editedEntry, cellLocale, cellConflict === undefined ? (textOf(editedEntry, cellLocale) ?? "") : null, text)}
        label={t("edit.text", { key: editedEntry.key, language: languageName(cellLocale) })}
        lang={cellLocale}
        multiline
        maxLength={editedEntry.maxLength}
        source={
          cellLocale === table.sourceLocale
            ? undefined
            : { text: textOf(editedEntry, table.sourceLocale), locale: table.sourceLocale, name: languageName(table.sourceLocale) }
        }
        onCommit={commit}
        onCancel={cancel}
      />
    );
  }

  // The texts whose change met another person's save mark their cells until the person decides; those the server
  // refused because the person may not change their language say so.
  const [conflicted, refused] = useMemo(() => {
    const byRow = new Map<string, Map<string, string | null>>();
    const refusedByRow = new Map<string, Set<string>>();
    for (const conflict of document.conflicts) {
      const [area, row, part, locale] = conflict.path;
      if (area !== "entries" || typeof row !== "object") {
        continue;
      }
      const locales = byRow.get(String(row.id)) ?? new Map<string, string | null>();
      if (part === "texts" && typeof locale === "string") {
        // A text's other fields (its draft mark, its basis) hold no text: they never hide the held text itself.
        locales.set(locale, textOfConflict(conflict.path, conflict.mine) ?? locales.get(locale) ?? null);
        if (conflict.refused === true) {
          refusedByRow.set(String(row.id), new Set([...(refusedByRow.get(String(row.id)) ?? []), locale]));
        }
      } else {
        locales.set("*", null);
      }
      byRow.set(String(row.id), locales);
    }
    return [byRow, refusedByRow] as const;
  }, [document.conflicts]);

  const documentName = context.document.name;
  const labels = useMemo(
    (): GridLabels => ({
      grid: t("grid.label", { document: documentName }),
      source: t("grid.source"),
      working: t("grid.working"),
      selectAll: t("grid.selectAll"),
      more: t("grid.more"),
      noSource: t("grid.noSource"),
      conflict: t("grid.conflict"),
      conflictHint: t("grid.conflictHint"),
      readOnlyColumn: t("agents.scope.column"),
      readOnlyReason: reason,
      refused: t("agents.refused.mark"),
      refusedHint: (tag) => t("agents.refused.hint", { language: displayLanguage(tag, language) }),
      language,
      selectRow: (key) => t("grid.selectRow", { key }),
      note: (note) => t("grid.note", { note }),
      languageName: (tag) => displayLanguage(tag, language),
      nativeName: (tag) => displayLanguage(tag, tag),
      state: (state) => stateLook(t, state),
      queue: (each) => queueName(t, each),
      progress: (done, total) => t("grid.progress", { done, total }),
      columnMenu: (name) => t("grid.columnMenu", { language: name }),
      here: (people) => t("grid.here", { names: namePeople(people, language, (person) => t("grid.person", { name: nameInSentence(person, language) })), count: people.length }),
    }),
    [t, language, documentName, reason],
  );

  const contextMenu = (children: ReactElement): ReactElement => (
    <ContextMenu.Root>
      <ContextMenu.Trigger asChild>{children}</ContextMenu.Trigger>
      <ContextMenu.Content
        className="min-w-56"
        onCloseAutoFocus={(event) => {
          event.preventDefault();
          requestFocus();
        }}
      >
        {canEdit && access.allowed === null ? (
          <ContextMenu.Item onSelect={insertDraft}>
            {t("entry.insertBelow")}
            <Shortcut keys={`${mod}+Enter`} />
          </ContextMenu.Item>
        ) : null}
        <ContextMenu.Item
          onSelect={() => {
            setPanelTab("details");
            setPanelOpen(true);
          }}
        >
          {t("entry.details")}
          <Shortcut keys="Alt+Enter" />
        </ContextMenu.Item>
        <ContextMenu.Item
          onSelect={() => {
            setPanelTab("history");
            setPanelOpen(true);
          }}
        >
          {t("history.titleEntry")}
          <Shortcut keys={t("history.shortcut")} />
        </ContextMenu.Item>
        <ContextMenu.Item onSelect={() => copy(copyText())}>
          {t("entry.copy")}
          <Shortcut keys={`${mod}+C`} />
        </ContextMenu.Item>
        <ContextMenu.Item onSelect={() => copy(shown.rowId === null ? null : (entries.get(shown.rowId)?.key ?? null))}>
          {t("entry.copyKey")}
        </ContextMenu.Item>
        {canEdit && access.allowed === null && !(shown.rowId !== null && isOwnedRow(shown.rowId)) ? (
          <>
            <ContextMenu.Separator />
            <ContextMenu.Item className="text-state-problem-text" onSelect={() => shown.rowId !== null && removeEntry(shown.rowId)}>
              {t("entry.remove")}
            </ContextMenu.Item>
          </>
        ) : null}
      </ContextMenu.Content>
    </ContextMenu.Root>
  );

  let body: ReactNode;
  if (rows.length === 0) {
    const noEntries = table.entries.length === 0;
    const searching = query.trim() !== "";
    body = (
      <div className="flex min-h-0 flex-1 flex-col items-start gap-3 px-6 py-8">
        <p className="max-w-[60ch] text-ui text-text-secondary">
          {noEntries
            ? t("empty.noEntries")
            : searching
              ? t("empty.noMatch", { query: query.trim() })
              : t("empty.emptyList", { list: queueName(t, list), language: languageName(locale) })}
        </p>
        {noEntries ? (
          canEdit && access.allowed === null ? (
            <Button type="button" variant="secondary" size="sm" onClick={insertDraft}>
              <Plus aria-hidden />
              {t("empty.firstEntry")}
            </Button>
          ) : null
        ) : (
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={() => {
              setQuery("");
              setList("all");
              setOnlyMine(false);
            }}
          >
            {searching ? t("empty.clearSearch") : t("empty.showAll")}
          </Button>
        )}
      </div>
    );
  } else {
    body = (
      <Grid
        table={table}
        readOnly={!canEdit}
        rows={rows}
        draftId={draft?.id ?? null}
        columns={columns}
        working={locale}
        contributed={contributed.views}
        focus={shown}
        focusRequest={focusRequest}
        editing={editing}
        editor={editor}
        selected={selection}
        peers={peersByRow}
        conflicted={conflicted}
        refused={refused}
        readOnlyLocales={readOnlyLocales}
        suggestions={suggestions.byCell}
        labels={labels}
        columnMenu={columnMenu}
        onToggleRow={toggleRow}
        onToggleAll={selectAll}
        onCellFocus={(rowId, columnId) => {
          const next = focusOn(view, rowId, columnId);
          if (next !== null && (next.rowId !== shown.rowId || next.columnId !== shown.columnId)) {
            setFocus(next);
          }
        }}
        onCellActivate={(rowId, columnId) => startEdit(rowId, columnId)}
        onMore={(rowId) => {
          setFocus((current) => focusOn(view, rowId, current.columnId ?? sourceColumn) ?? current);
          setPanelOpen(true);
        }}
        onCellKey={onCellKey}
        onPageSize={setPageSize}
        copyText={copyText}
        contextMenu={contextMenu}
      />
    );
  }

  const hints: readonly (readonly [string, string])[] =
    editing !== null
      ? [["Enter", t("status.save")], [`${t("changes.shift")}+Enter`, t("status.newLine")], ["Esc", t("status.cancel")]]
      : canEdit
        ? [["Enter", t("status.edit")], ["F8", t("status.next")], [t("changes.space"), t("status.select")], ["Alt+Enter", t("status.details")], [`${mod}+Enter`, t("status.newString")]]
        : [["F8", t("status.next")], ["Alt+Enter", t("status.details")]];
  const focusedRow = shown.rowId === null ? undefined : rows.find((row) => row.entry.id === shown.rowId);
  const position =
    focusedRow !== undefined && focusedRow.number > 0
      ? t("status.row", { row: focusedRow.number, total: table.entries.length })
      : filtering
        ? t("status.shown", { shown: filtered.length, total: table.entries.length })
        : t("status.total", { count: table.entries.length });
  const panelEntry = shown.rowId === null ? null : (entryOf(shown.rowId) ?? null);
  const peerRows = [...peersByRow]
    .flatMap(([rowId, people]) => {
      const number = rows.find((row) => row.entry.id === rowId)?.number ?? 0;
      return number > 0 ? people.map((person) => ({ person, number })) : [];
    })
    .sort((left, right) => left.number - right.number || left.person.displayName.localeCompare(right.person.displayName));
  // The status line names the person's own agent too, with the person it acts for.
  const peerLine = [
    ...peerRows.slice(0, NAMED_PEERS).map(({ person, number }) => t("status.peerRow", { name: t("grid.person", { name: nameInSentence(person, language) }), row: number })),
    ...(peerRows.length > NAMED_PEERS ? [t("status.peersMore", { count: peerRows.length - NAMED_PEERS })] : []),
  ].join(t("status.separator"));

  return (
    <SpeakersProvider value={speakerDirectory.speakers}>
      <div ref={rootRef} className="flex min-h-0 flex-1 flex-col" onKeyDown={onViewKey}>
        <Toolbar
          table={table}
          canEdit={canEdit && access.allowed === null}
          working={locale}
          query={query}
          list={list}
          counts={counts}
          hidden={hidden}
          contributed={contributed.keys.map((key) => ({ key, title: contributed.views.get(key)?.title ?? key }))}
          filterId={filterId}
          panelOpen={panelOpen}
          languageName={languageName}
          onQuery={setQuery}
          onList={setList}
          mineCount={times.mine.size}
          onlyMine={onlyMine}
          onOnlyMine={setOnlyMine}
          onColumn={setColumn}
          onTogglePanel={togglePanel}
          newStringKeys={`${mod}+Enter`}
          onNewString={insertDraft}
          activities={activities}
        />
        <div className="relative flex min-h-0 flex-1">
          <div className="flex min-h-0 min-w-0 flex-1 flex-col">
            <SuggestionActionsContext.Provider value={suggestions.actions}>{body}</SuggestionActionsContext.Provider>
          </div>
          {changes !== null ? (
            <DocumentChanges
              table={table}
              filter={changes}
              onFilter={setChanges}
              uiLanguage={language}
              onGo={(rowId, target) => {
                const column = target !== null && table.locales.includes(target) ? textColumn(target) : sourceColumn;
                setQuery("");
                setList("all");
                setOnlyMine(false);
                setHidden((current) => current.filter((each) => each !== target));
                setFocus({ rowId, columnId: column, rowIndex: Math.max(0, table.entries.findIndex((entry) => entry.id === rowId)), columnIndex: 0 });
                requestFocus();
              }}
              onClose={() => {
                setChanges(null);
                requestFocus();
              }}
              className={DRAWER_PLACE}
            />
          ) : panelOpen ? (
            <EntryPanel
              table={table}
              entry={panelEntry}
              draft={draft !== null && panelEntry?.id === draft.id}
              canEdit={canEdit && access.allowed === null}
              {...(canEdit && access.allowed !== null ? { readOnlyReason: t("agents.scope.strings", { reason }) } : {})}
              uiLanguage={language}
              working={locale}
              change={changeDetails}
              isGone={(id) => !documentRef.current.content.entries.some((entry) => entry.id === id)}
              onNotKept={(seen, text) => toast({ kind: "error", message: t("edit.removedNotKept", { key: seen.key, text }) })}
              onClose={() => {
                setPanelOpen(false);
                requestFocus();
              }}
              onRemove={removeEntry}
            />
          ) : null}
        </div>
        <BulkBar
          table={table}
          selected={selection}
          locale={locale}
          canEdit={canEdit && mayChangeLanguage(locale)}
          languageName={languageName}
          change={(update, options) => documentRef.current.change(update, options)}
          keyScope={rootRef}
          onClear={() => {
            setSelected(NO_ROWS);
            requestFocus();
          }}
        />
        <div className="flex min-h-7 shrink-0 items-center gap-4 border-t border-border/70 px-3 text-caption text-text-secondary">
          <ul aria-hidden className="hidden min-w-0 items-center gap-3 overflow-hidden @3xl/editor:flex">
            {hints.map(([keys, action]) => (
              <li key={keys} className="flex shrink-0 items-center gap-1.5 whitespace-nowrap">
                <Kbd className="px-1 py-0 text-caption leading-4 text-text-secondary">{keys}</Kbd>
                {action}
              </li>
            ))}
          </ul>
          <div className="ms-auto flex min-w-0 items-center gap-3">
            <p role="status" className="truncate">
              <span key={announcement.serial}>{announcement.text}</span>
            </p>
            {peerLine === "" ? null : (
              <p data-peer-line="" className="flex min-w-0 items-center gap-1.5 truncate">
                <span aria-hidden className="size-2 shrink-0 rounded-full bg-live forced-colors:bg-[CanvasText]" />
                <span className="truncate">{peerLine}</span>
              </p>
            )}
            <p className="figures shrink-0">{position}</p>
          </div>
        </div>
        {contributed.sources}
        {speakerDirectory.sources}
      </div>
    </SpeakersProvider>
  );
}

/**
 * The shortcut of a menu entry, set at its end.
 *
 * @param props - the keys, as people press them
 * @returns the shortcut
 */
function Shortcut({ keys }: { readonly keys: string }): ReactElement {
  return <span className={cn("ms-auto ps-4 text-caption text-text-secondary")}>{keys}</span>;
}

/** The two views of a table. */
type ViewName = "work" | "grid";

/** The order in which F6 moves between the regions of the view. */
const REGIONS: readonly string[] = ["strip", "toolbar", "queues", "focus"];

/**
 * The editor of a translation table, the module's document view.
 *
 * @remarks
 * Two views of the same table, switched in the toolbar or with Ctrl/⌘+Shift+G, and remembered per document:
 *
 * - **Work** (the default): the queues of the working language and one string in focus. It answers the translator's
 *   question, "what is left in my language, and what does this line mean?", and lets them translate string after
 *   string with the keyboard only. With the source language as the working language it shows the writer's queues.
 * - **Grid**: every string as a row and every language as a column, for comparing languages and bulk work.
 *
 * The working language is the person's language focus in the project, shared with the shell: "Working in" in the
 * explorer sets the default, and inside the document the language strip above both views is the only switch; a
 * choice there changes it everywhere. Until they choose one, the first language the table translates into is shown.
 * The table's languages follow the project's Languages page: the strip and the empty view take in a language the
 * project has and the table lacks, and lead to that page for anything else. F6 and Shift+F6 move between the language
 * strip, the view switch, the queues and the string.
 *
 * @returns the editor
 */
export function TableEditor(): ReactElement {
  const document = useDocument(TABLE);
  const table = document.content;
  const canEdit = document.canEdit;
  const t = messages.useT();
  const language = useLanguage();
  const [working, setWorking] = useWorkingLanguage();
  const project = useProjectLanguages();
  const questions = useStructuralQuestions();
  const [view, setView] = useViewState<ViewName>("view", "work");
  const [startNew, setStartNew] = useState(false);
  const [region, setRegion] = useState<string | null>(null);
  // "Since your last visit" opens the table on someone's changes: the drawer shows them in either view.
  useChangesIntent();
  const [announcement, setAnnouncement] = useState({ text: "", serial: 0 });
  const editorRef = useRef<HTMLTextAreaElement>(null);
  const commandKey = useMemo(() => commandKeyPlatform(), []);
  const mod = commandKey ? "⌘" : t("changes.ctrl");

  const announce = useCallback((text: string) => setAnnouncement((current) => ({ text, serial: current.serial + 1 })), []);
  const name = (tag: string): string => displayLanguage(tag, language);
  const targets = table.locales.filter((locale) => locale !== table.sourceLocale);
  // Until the person chooses, the first language they may change is shown: a translator limited to Japanese starts
  // in Japanese, not in a language she can only read.
  const access = useLanguageAccess(canEdit);
  const locale =
    working !== null && table.locales.includes(working) ? working : (targets.find((each) => access.mayChange(each)) ?? targets[0] ?? table.sourceLocale);
  // The table follows the project's languages: it may take in one the project has, never one of its own.
  const toAdd =
    project.status === "ready" || project.languages.languages.length > 0 ? languageDifference(table.locales, project.languages).missing : [];
  const shown: ViewName = view === "grid" ? "grid" : "work";

  const change = useCallback(
    (update: (table: TranslationTable) => TranslationTable, options?: { readonly label?: string; readonly coalesce?: string }) =>
      document.change(update, options),
    [document],
  );
  const addLanguage = (tag: string): void => {
    change((current) => attempt(current, (table) => addLocale(table, tag)), { label: t("change.addLanguage") });
    announce(t("work.strip.added", { language: name(tag) }));
  };

  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    if (event.defaultPrevented) {
      return;
    }
    const modified = event.ctrlKey || event.metaKey;
    if (modified && event.shiftKey && !event.altKey && event.code === "KeyG") {
      event.preventDefault();
      setView(shown === "work" ? "grid" : "work");
      return;
    }
    if (modified && !event.shiftKey && !event.altKey && (event.key === "f" || event.key === "F") && shown === "work") {
      // Ctrl+F (Command+F) finds strings in the Work view as it does in the grid, when its search field is shown.
      const search = event.currentTarget.querySelector<HTMLInputElement>("[data-work-search]");
      if (search !== null && search.getClientRects().length > 0) {
        event.preventDefault();
        search.focus();
        search.select();
      }
      return;
    }
    if (event.key === "F6" && !modified && !event.altKey && shown === "work") {
      const root = event.currentTarget;
      const present = REGIONS.map((each) => root.querySelector<HTMLElement>(`[data-region="${each}"]`)).filter(
        (each): each is HTMLElement => each !== null,
      );
      if (present.length === 0) {
        return;
      }
      event.preventDefault();
      const active = globalThis.document.activeElement;
      const at = present.findIndex((each) => active instanceof Node && each.contains(active));
      const next = present[(at + (event.shiftKey ? -1 : 1) + present.length) % present.length];
      const target =
        next?.querySelector<HTMLElement>("textarea, [role=listbox], button[aria-pressed=true], button:not([disabled]), input, [tabindex='0']") ?? next;
      target?.focus();
    }
  };

  useShortcuts(shortcutGroups(t, shown, canEdit, mod));

  const readOnly = document.saveState.status === "readOnly" ? document.saveState.reason : null;
  const hints: readonly (readonly [string, string])[] =
    region === "focus" && canEdit
      ? [[`${mod}+Enter`, t("work.hint.confirm")], ["Alt+↓", t("work.hint.next")], ["Esc", t("work.hint.list")]]
      : region === "queues"
        ? [["↑ ↓", t("work.hint.move")], ["Enter", t("work.hint.write")], ["F6", t("work.hint.regions")]]
        : [["F6", t("work.hint.regions")], [`${mod}+${t("changes.shift")}+G`, t("work.hint.grid")]];

  let body: ReactElement;
  if (table.entries.length === 0) {
    body = (
      <Empty
        title={t("work.empty.title")}
        text={canEdit ? t("work.empty.text", { language: name(table.sourceLocale) }) : t("work.empty.readOnly")}
      >
        {canEdit && access.allowed === null ? (
          <Button
            type="button"
            onClick={() => {
              void questions.createString().then((go) => {
                if (go) {
                  setStartNew(true);
                  setView("grid");
                }
              });
            }}
          >
            <Plus aria-hidden />
            {t("work.empty.first")}
          </Button>
        ) : null}
      </Empty>
    );
  } else if (targets.length === 0 && locale === table.sourceLocale && toAdd.length === 0 && !canEdit) {
    body = <Empty title={t("work.noLanguage.title")} text={t("work.noLanguage.readOnly")} />;
  } else if (targets.length === 0 && canEdit) {
    // The game's languages are chosen on the project's Languages page; the table takes in those it lacks.
    body = (
      <Empty title={t("work.noLanguage.title")} text={toAdd.length > 0 ? t("work.noLanguage.text") : t("work.noLanguage.none")}>
        <div className="flex flex-wrap items-center gap-2">
          {toAdd.map((tag) => (
            <Button key={tag} type="button" variant="secondary" size="sm" onClick={() => addLanguage(tag)}>
              <Plus aria-hidden />
              {t("work.strip.add", { language: name(tag) })}
            </Button>
          ))}
          <Button type="button" variant={toAdd.length > 0 ? "link" : "secondary"} size="sm" onClick={() => openPlace("languages")}>
            <Languages aria-hidden />
            {t("work.noLanguage.open")}
          </Button>
        </div>
      </Empty>
    );
  } else {
    body = (
      <>
        <WorkView
          table={table}
          locale={locale}
          canEdit={canEdit}
          uiLanguage={language}
          mod={mod}
          change={change}
          onLanguage={setWorking}
          announce={announce}
          editorRef={editorRef}
        />
      </>
    );
  }

  return (
    <div
      className="@container/editor flex min-h-0 flex-1 flex-col"
      onKeyDown={onKeyDown}
      onFocus={(event) => setRegion((event.target as HTMLElement).closest("[data-region]")?.getAttribute("data-region") ?? null)}
    >
      <Tabs.Root value={shown} onValueChange={(next) => setView(next === "grid" ? "grid" : "work")} className="flex min-h-0 flex-1 flex-col">
        {/* The strip is the one switch of the working language in both views; the views' switch sits beside it. */}
        <div className="flex min-h-11 shrink-0 flex-wrap items-center gap-x-3 gap-y-0.5 border-b border-border px-3 py-0.5">
          <div data-region="strip" className="flex min-w-0 flex-1 basis-72">
            <LanguageStrip
              table={table}
              locale={locale}
              uiLanguage={language}
              canEdit={canEdit}
              missing={toAdd}
              {...(canEdit && access.allowed !== null
                ? { readOnly: { mayChange: access.mayChange, label: t("agents.scope.column"), reason: scopeReason(t, access.allowed, language) } }
                : {})}
              onChoose={setWorking}
              onAdd={addLanguage}
              className="flex-1"
            />
          </div>
          <div data-region="toolbar" className="ms-auto flex shrink-0 items-center py-1">
            <Tabs.List aria-label={t("work.toolbar.view")} className="h-8">
              <Tabs.Trigger value="work" aria-keyshortcuts="Control+Shift+G Meta+Shift+G">
                {t("work.toolbar.work")}
              </Tabs.Trigger>
              <Tabs.Trigger value="grid" aria-keyshortcuts="Control+Shift+G Meta+Shift+G">
                {t("work.toolbar.grid")}
              </Tabs.Trigger>
            </Tabs.List>
          </div>
        </div>
        {readOnly === null ? null : (
          <p role="note" className="flex shrink-0 items-start gap-2 border-b border-border bg-state-readonly-wash px-4 py-2 text-ui text-foreground">
            <Lock aria-hidden className="mt-0.5 size-4 shrink-0 text-state-readonly-text" />
            {readOnlyText(t, readOnly)}
          </p>
        )}
        <Tabs.Content value="work" tabIndex={-1} className="flex min-h-0 flex-1 flex-col focus-visible:ring-0 data-[state=inactive]:hidden">
          {body}
          <div className="flex h-7 shrink-0 items-center gap-4 border-t border-border/70 px-3 text-caption text-muted-foreground">
            <ul aria-hidden className="hidden min-w-0 items-center gap-3 overflow-hidden @md/editor:flex">
              {hints.map(([keys, action]) => (
                <li key={keys} className="flex shrink-0 items-center gap-1.5 whitespace-nowrap">
                  <Kbd className="px-1 py-0 text-caption leading-4 text-muted-foreground">{keys}</Kbd>
                  {action}
                </li>
              ))}
            </ul>
            <p role="status" className="ms-auto truncate">
              <span key={announcement.serial}>{announcement.text}</span>
            </p>
          </div>
        </Tabs.Content>
        <Tabs.Content value="grid" tabIndex={-1} className="flex min-h-0 flex-1 flex-col focus-visible:ring-0 data-[state=inactive]:hidden">
          <GridEditor locale={locale} startNew={startNew} onStarted={() => setStartNew(false)} />
        </Tabs.Content>
      </Tabs.Root>
    </div>
  );
}

/**
 * The keyboard shortcuts of the view in front, for the shell's shortcut sheet.
 *
 * @param t - the module's translate function
 * @param view - the view in front
 * @param canEdit - whether the person may change the table
 * @param mod - the modifier key as people read it
 * @returns the groups
 */
function shortcutGroups(t: ReturnType<typeof messages.useT>, view: ViewName, canEdit: boolean, mod: string): readonly ViewShortcutGroup[] {
  const shift = t("changes.shift");
  const both = { keys: `${mod}+${shift}+G`, action: t("changes.keys.switchView") };
  const history = { keys: t("history.shortcut"), action: t("changes.keys.history") };
  const groups: ViewShortcutGroup[] =
    view === "work"
      ? [
          {
            title: t("changes.keys.work"),
            shortcuts: [
              ...(canEdit ? [{ keys: `${mod}+Enter`, action: t("changes.keys.confirm") }] : []),
              { keys: "Alt+↓", action: t("changes.keys.next") },
              history,
              { keys: "Esc", action: t("changes.keys.list") },
              { keys: "F6", action: t("changes.keys.regions") },
              both,
            ],
          },
        ]
      : [
          {
            title: t("changes.keys.grid"),
            shortcuts: [
              { keys: "F8", action: t("changes.keys.nextWork") },
              { keys: "Space", action: t("changes.keys.select") },
              { keys: `${mod}+A`, action: t("changes.keys.selectAll") },
              { keys: "Alt+Enter", action: t("changes.keys.details") },
              history,
              ...(canEdit ? [{ keys: `${mod}+Enter`, action: t("changes.keys.newString") }] : []),
              ...(canEdit
                ? [
                    { keys: `Alt+${shift}+Y`, action: t("agents.suggestion.keyAccept") },
                    { keys: `Alt+${shift}+N`, action: t("agents.suggestion.keyReject") },
                  ]
                : []),
              { keys: `${mod}+F`, action: t("changes.keys.search") },
              both,
            ],
          },
        ];
  if (canEdit) {
    groups.push({
      title: t("changes.keys.selection"),
      shortcuts: [
        { keys: `Alt+${shift}+Enter`, action: t("changes.keys.bulkConfirm") },
        { keys: `Alt+${shift}+K`, action: t("changes.keys.bulkKeep") },
        { keys: `Alt+${shift}+A`, action: t("changes.keys.bulkApprove") },
        { keys: "Esc", action: t("changes.keys.clearSelection") },
      ],
    });
  }
  return groups;
}

/**
 * Says why the table cannot be changed, and what to do about it.
 *
 * @param t - the module's translate function
 * @param reason - the reason the store reports
 * @returns the sentence
 */
function readOnlyText(t: ReturnType<typeof messages.useT>, reason: ReadOnlyReason): string {
  switch (reason) {
    case "role":
      return t("work.readOnly.role");
    case "moduleUpdated":
      return t("work.readOnly.moduleUpdated");
    case "otherTab":
      return t("work.readOnly.otherTab");
    case "gone":
      return t("work.readOnly.gone");
    case "moduleUnavailable":
      return t("work.readOnly.moduleUnavailable");
  }
}

/**
 * A quiet message in place of the queues, for a table without strings or without a language to translate into.
 *
 * @param props - the title, the sentence and the actions
 * @returns the message
 */
function Empty(props: { readonly title: string; readonly text: string; readonly children?: ReactNode }): ReactElement {
  return (
    <div className="flex min-h-0 flex-1 flex-col items-start gap-3 overflow-y-auto px-6 py-8">
      <div className="flex items-start gap-3">
        <StateIcon state="missing" className="mt-1 size-5" />
        <div className="flex max-w-[60ch] flex-col gap-1">
          <h2 className="text-title text-foreground">{props.title}</h2>
          <p className="text-ui text-text-secondary">{props.text}</p>
        </div>
      </div>
      {props.children === undefined ? null : <div className="ps-8">{props.children}</div>}
    </div>
  );
}
