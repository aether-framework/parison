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
 * The grid of the table editor: a windowed WAI-ARIA grid with a sticky header, a selection column and a sticky source
 * column, where every cell says its state.
 *
 * @remarks
 * The grid renders; the editor decides. It draws the rows near the viewport plus the focused one, measures their
 * heights, keeps the focused cell in view and gives it the DOM focus, and reports focus, double clicks, selection and
 * keys to the editor through its callbacks. Focus is a roving tab index: the focused cell is the grid's only tab stop.
 *
 * What a cell shows answers "what needs someone here": a 3 px edge in the state's hue with the state's icon and word
 * for every open text, a wash under the missing ones so gaps read as a pattern down a column, and only a small check
 * for a finished text. The source cell carries the key as a quiet second line and the note as an icon.
 *
 * @packageDocumentation
 */

import { Ban, Check, Lock, LockKeyhole, MessageSquareText, Minus, MoreHorizontal, Plus } from "lucide-react";
import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { FocusEvent, KeyboardEvent, MouseEvent, ReactElement, ReactNode } from "react";

import { useViewState } from "@parison/module-sdk";
import type { LivePerson } from "@parison/module-sdk";
import { Avatar, Button, DropdownMenu, ProgressMini, StateEdge, StateIcon, StateLabel, StateMarker, cn } from "@parison/ui";
import type { WorkState } from "@parison/ui";

import type { GridFocus } from "../grid/navigation.ts";
import { stateCounts, textState } from "../states.ts";
import { isApproved, textOf } from "../table.ts";
import type { TranslationEntry, TranslationTable } from "../table.ts";
import { columnContribution, columnLocale, splitKey } from "./rows.ts";
import { speakerName, useOwnerWords, useSpeakers } from "./speakers.tsx";
import { InlineSuggestion } from "./suggestions/InlineSuggestion.tsx";
import { firstSuggestion } from "./suggestions/textSuggestions.ts";
import type { TextSuggestion } from "./suggestions/textSuggestions.ts";
import type { VisibleRow } from "./rows.ts";
import { languageSegments } from "./work/LanguageStrip.tsx";
import type { ListId } from "./work/queues.ts";
import { READING } from "./work/words.ts";
import { layoutRows, rowAt, scrollToRow, visibleRange } from "./windowing.ts";

/** The height of a row of two lines, until it is measured: 8 px padding twice, two lines and the 1 px rule. */
export const ROW_ESTIMATE = 53;

/** The custom property that holds the width of the source column: narrower on a phone, where the targets need room. */
const SOURCE_WIDTH = "--pm-core--translation-source";

/** The width of the selection column. */
const SELECT_WIDTH = "2.5rem";

/** Nobody else on a row. */
const NO_ONE: readonly LivePerson[] = Object.freeze([]);

/** No text of a row in conflict, shared so rows without one keep their memoized rendering. */
const NO_CONFLICTS: ReadonlyMap<string, string | null> = new Map<string, string | null>();

/** No suggestion on a row, shared so rows without one keep their memoized rendering. */
const NO_SUGGESTIONS: ReadonlyMap<string, readonly TextSuggestion[]> = new Map<string, readonly TextSuggestion[]>();

/** No language of a row held as refused, or no language read-only. */
const NO_LOCALES: ReadonlySet<string> = new Set<string>();

/** How far beyond the viewport rows are rendered, in pixels. */
const OVERSCAN = 480;

/** The viewport height assumed where the browser reports none, as in a DOM without layout. */
const FALLBACK_VIEWPORT = 640;

/** The fill of the header and the sticky columns: the editor's glass, opaque, so passing texts do not show through. */
const STICKY_FILL = "bg-glass-solid";

/** The hover tint of a sticky cell, painted over its opaque fill. */
const STICKY_HOVER = "group-hover/row:[background-image:linear-gradient(var(--glass-hover),var(--glass-hover))]";

/** The raised fill of the working language's column, so the eye finds it. */
const WORKING_FILL = "bg-glass-hover";

/**
 * The tint of a selected row, over each of its cells: half the selection tint, light enough that the state words in
 * the cells keep 4.5:1 on it by day.
 */
const SELECTED_FILL =
  "[&>*]:[background-image:linear-gradient(color-mix(in_srgb,var(--glass-selected)_50%,transparent),color-mix(in_srgb,var(--glass-selected)_50%,transparent))]";

/** The rule between cells. */
const RULE = "border-b border-border/70";

/** The look of a focused cell: an inset ring, an outline in forced colors. */
const FOCUSED =
  "outline-none focus:shadow-[inset_0_0_0_2px_var(--ring)] forced-colors:focus:outline-2 "
  + "forced-colors:focus:outline-solid forced-colors:focus:-outline-offset-2";

/** Texts longer than three lines are cut with a fade: 3 lines of the interface size. */
const CLAMP = "max-h-[3.375rem] overflow-hidden";

/** The fade of a cut text. */
const FADE = "[mask-image:linear-gradient(to_bottom,black_55%,transparent)]";

/**
 * The cell being edited, and how the edit started.
 */
export interface Editing {
  /** The row of the cell. */
  readonly rowId: string;
  /** The column of the cell. */
  readonly columnId: string;
  /** The text that replaces the cell's content when typing started the edit, `undefined` to edit the content. */
  readonly replace?: string;
}

/**
 * The texts of the grid, already translated.
 */
export interface GridLabels {
  /** The accessible name of the grid. */
  readonly grid: string;
  /** The word that marks the source column. */
  readonly source: string;
  /** The words that mark the working language's column for assistive technology. */
  readonly working: string;
  /** The name of the box that selects every shown row. */
  readonly selectAll: string;
  /** The word on a cut text that opens the whole of it. */
  readonly more: string;
  /** What a source cell without a text says. */
  readonly noSource: string;
  /** The language the labels are in, for the `lang` of the words. */
  readonly language: string;
  /**
   * Names a row's selection box.
   *
   * @param key - the string's key
   * @returns the name
   */
  readonly selectRow: (key: string) => string;
  /**
   * Describes a string's note for assistive technology.
   *
   * @param note - the note
   * @returns the sentence
   */
  readonly note: (note: string) => string;
  /**
   * Names a locale in the interface language.
   *
   * @param locale - the locale
   * @returns its name
   */
  readonly languageName: (locale: string) => string;
  /**
   * Names a locale in itself, such as "日本語".
   *
   * @param locale - the locale
   * @returns its own name
   */
  readonly nativeName: (locale: string) => string;
  /**
   * Names the state of a text in the module's words.
   *
   * @param state - the state
   * @returns the word, such as "Missing"
   */
  readonly state: (state: WorkState) => string;
  /** The word that marks a text whose change met another person's save and waits for the person's decision. */
  readonly conflict: string;
  /** Says, for the mark's tooltip, that the cell shows the person's unsaved version. */
  readonly conflictHint: string;
  /** The words under the name of a language the person may only read. */
  readonly readOnlyColumn: string;
  /** Says why those languages are read-only and what to do about it, for the header's tooltip. */
  readonly readOnlyReason: string;
  /** The word that marks a text the server refused to store, because the person may not change its language. */
  readonly refused: string;
  /**
   * Says, for that mark's tooltip, why the text was not stored and where to decide about it.
   *
   * @param locale - the text's language
   * @returns the sentence
   */
  readonly refusedHint: (locale: string) => string;
  /**
   * Names a work queue in the module's words.
   *
   * @param list - the queue
   * @returns the name, such as "To translate"
   */
  readonly queue: (list: ListId) => string;
  /**
   * Says how far a locale is, for assistive technology.
   *
   * @param done - the finished texts
   * @param total - every string
   * @returns the sentence
   */
  readonly progress: (done: number, total: number) => string;
  /**
   * Names the menu of a column.
   *
   * @param name - the name of the column
   * @returns the menu button's label
   */
  readonly columnMenu: (name: string) => string;
  /**
   * Says who else is on a row, for assistive technology and the avatar's tooltip.
   *
   * @param people - the people on the row, at least one
   * @returns the sentence
   */
  readonly here: (people: readonly LivePerson[]) => string;
}

/**
 * A column another module contributes, as the grid shows it.
 */
export interface ContributedColumnView {
  /** The contribution's key. */
  readonly key: string;
  /** The title for the header: the column's own once loaded, the contributor's name until then. */
  readonly title: string;
  /** How much room the column takes. */
  readonly width: "narrow" | "normal";
  /** What the header says when the column failed, or `null` while it works. */
  readonly failure: string | null;
  /** The label of the header's button that tries a failed column again. */
  readonly retry: string;
  /** Tries a failed column again. */
  readonly onRetry: () => void;
  /**
   * Renders the cell of a string, contained in the contributor's scope.
   *
   * @param entry - the string
   * @returns the cell's content
   */
  readonly cell: (entry: TranslationEntry) => ReactNode;
}

/**
 * The properties of {@link Grid}.
 */
export interface GridProps {
  /** The table. */
  readonly table: TranslationTable;
  /** Whether the user can only read the table. */
  readonly readOnly: boolean;
  /** The rows to show, the draft row included. */
  readonly rows: readonly VisibleRow[];
  /** The id of the draft row, or `null` when there is none. */
  readonly draftId: string | null;
  /** The visible columns, by id. */
  readonly columns: readonly string[];
  /** The language the person works in, whose column is raised. */
  readonly working: string;
  /** The columns other modules contribute, by contribution key. */
  readonly contributed: ReadonlyMap<string, ContributedColumnView>;
  /** The focus to show, resolved against the visible grid; {@link NO_FOCUS} names no cell. */
  readonly focus: GridFocus;
  /** A counter the editor raises to give the focused cell the DOM focus, after an edit or a jump. */
  readonly focusRequest: number;
  /** The cell being edited, or `null`. */
  readonly editing: Editing | null;
  /** The field that edits {@link GridProps.editing}. */
  readonly editor: ReactNode;
  /** The ids of the selected rows. */
  readonly selected: ReadonlySet<string>;
  /**
   * The other people on the table, by the id of the row their focus is on.
   *
   * @defaultValue nobody
   */
  readonly peers?: ReadonlyMap<string, readonly LivePerson[]>;
  /** The translated texts. */
  readonly labels: GridLabels;
  /**
   * The menu of a column's header, or `null` for none.
   *
   * @param columnId - the column
   * @returns the menu's entries
   */
  readonly columnMenu: (columnId: string) => ReactNode;
  /**
   * Called when a row's selection box is clicked.
   *
   * @param rowId - the row
   * @param extend - whether Shift was held, to select every row from the last one chosen
   */
  readonly onToggleRow: (rowId: string, extend: boolean) => void;
  /**
   * Called when the box in the header is clicked.
   *
   * @param select - `true` to select every shown row, `false` to clear the selection
   */
  readonly onToggleAll: (select: boolean) => void;
  /**
   * Called when a cell receives the focus.
   *
   * @param rowId - the row
   * @param columnId - the column
   */
  readonly onCellFocus: (rowId: string, columnId: string) => void;
  /**
   * Called when a cell is double-clicked.
   *
   * @param rowId - the row
   * @param columnId - the column
   */
  readonly onCellActivate: (rowId: string, columnId: string) => void;
  /**
   * Called when the "more" of a cut text is clicked, to show the whole string.
   *
   * @param rowId - the row
   */
  readonly onMore: (rowId: string) => void;
  /**
   * Called for a key pressed on a cell.
   *
   * @param event - the event
   */
  readonly onCellKey: (event: KeyboardEvent<HTMLElement>) => void;
  /**
   * Reports how many rows a page holds, for PageUp and PageDown.
   *
   * @param rows - the number of rows that fit in the viewport
   */
  readonly onPageSize: (rows: number) => void;
  /**
   * Copies the focused cell's text when nothing is selected.
   *
   * @returns the text, or `null` to let the browser copy the selection
   */
  readonly copyText: () => string | null;
  /** The menu shown on a right click on a cell, or nothing. */
  readonly contextMenu?: (children: ReactElement) => ReactElement;
  /**
   * The texts that wait for the person to decide a conflict, as the languages per string id (`*` for every language of
   * a string whose whole entry is in conflict); absent for none.
   */
  readonly conflicted?: ReadonlyMap<string, ReadonlyMap<string, string | null>>;
  /**
   * The languages per string id whose held text the server refused to store, because the person may not change the
   * language; their cells say so instead of naming someone else's change. Absent for none.
   */
  readonly refused?: ReadonlyMap<string, ReadonlySet<string>>;
  /** The languages the person may only read: their headers say so and their cells are read-only. Absent for none. */
  readonly readOnlyLocales?: ReadonlySet<string>;
  /**
   * The agents' suggestions per string id and language, shown under the text they would replace; absent for none.
   * Rendered with {@link InlineSuggestion}, which needs the table's suggestion actions in context.
   */
  readonly suggestions?: ReadonlyMap<string, ReadonlyMap<string, readonly TextSuggestion[]>>;
}

/**
 * Returns the data attribute value that names a cell.
 *
 * @param rowId - the row
 * @param columnId - the column
 * @returns the value of `data-cell`
 */
function cellName(rowId: string, columnId: string): string {
  return `${rowId} ${columnId}`;
}

/**
 * Builds the column template of the rows: the selection box, the source, the other languages and the contributed
 * columns.
 *
 * @param columns - the visible columns
 * @param sourceLocale - the table's source locale
 * @param contributed - the contributed columns
 * @returns the CSS grid template, and the least width in rem without the source column
 */
function template(
  columns: readonly string[],
  sourceLocale: string,
  contributed: ReadonlyMap<string, ContributedColumnView>,
): { readonly tracks: string; readonly minWidth: number } {
  const tracks = [SELECT_WIDTH];
  let minWidth = 2.5;
  for (const column of columns) {
    const key = columnContribution(column);
    if (key !== null) {
      const narrow = contributed.get(key)?.width === "narrow";
      tracks.push(narrow ? "minmax(7rem,0.4fr)" : "minmax(11rem,0.7fr)");
      minWidth += narrow ? 7 : 11;
    } else if (columnLocale(column) === sourceLocale) {
      tracks.push(`var(${SOURCE_WIDTH})`);
    } else {
      // Wide enough for a German word beside the cell's state word, so a narrowed grid scrolls instead of breaking words.
      tracks.push("minmax(16rem,1fr)");
      minWidth += 16;
    }
  }
  return { tracks: tracks.join(" "), minWidth };
}

/**
 * A text cut after three lines with a fade, and a "more" that opens the whole string when it is cut.
 *
 * @param props - the text, its language, the word for "more" and what it opens
 * @returns the text
 */
function Clamped(props: {
  readonly text: string;
  readonly lang: string;
  readonly more: string;
  readonly moreLang: string;
  readonly onMore: () => void;
  readonly className?: string;
}): ReactElement {
  const ref = useRef<HTMLSpanElement>(null);
  const [cut, setCut] = useState(false);
  useLayoutEffect(() => {
    const element = ref.current;
    if (element !== null) {
      setCut(element.scrollHeight > element.clientHeight + 1);
    }
  }, [props.text]);
  return (
    <span className={cn("flex min-w-0 flex-1 flex-col items-start", props.className)}>
      <span ref={ref} lang={props.lang} dir="auto" className={cn("block w-full whitespace-pre-wrap", READING, "text-ui", CLAMP, cut && FADE)}>
        {props.text}
      </span>
      {cut ? (
        <button
          type="button"
          tabIndex={-1}
          lang={props.moreLang}
          onClick={props.onMore}
          className="text-caption text-text-secondary underline underline-offset-2 hover:text-foreground"
        >
          {props.more}
        </button>
      ) : null}
    </span>
  );
}

/**
 * The properties of one row.
 */
interface RowProps {
  /** The row. */
  readonly row: VisibleRow;
  /** Its position among the visible rows, counting the header as 1. */
  readonly ariaIndex: number;
  /** Whether it is the draft row. */
  readonly draft: boolean;
  /** The table, for the states of the texts. */
  readonly table: TranslationTable;
  /** The visible columns. */
  readonly columns: readonly string[];
  /** The working language. */
  readonly working: string;
  /** The contributed columns. */
  readonly contributed: ReadonlyMap<string, ContributedColumnView>;
  /** The column template. */
  readonly tracks: string;
  /** Its top, in pixels. */
  readonly top: number;
  /** Whether the row is selected. */
  readonly selected: boolean;
  /** The other people whose focus is on the row. */
  readonly here: readonly LivePerson[];
  /**
   * The languages of the row whose texts wait for the person to decide a conflict (`*` for all of them), each with
   * the person's held text, or `null` when the conflict holds none for it.
   */
  readonly conflicted: ReadonlyMap<string, string | null>;
  /** The languages of the row whose held text the server refused to store. */
  readonly refused: ReadonlySet<string>;
  /** The languages the person may only read, the same for every row. */
  readonly readOnlyLocales: ReadonlySet<string>;
  /** The agents' suggestions for the row's texts, by language. */
  readonly suggested: ReadonlyMap<string, readonly TextSuggestion[]>;
  /** Whether any row is selected, which shows every row's box. */
  readonly selecting: boolean;
  /** The focused column if this row holds the focus, else `null`. */
  readonly focusColumn: string | null;
  /** The column that takes the tab stop if this row holds it, else `null`. */
  readonly tabColumn: string | null;
  /** The edited column if a cell of this row is edited, else `null`. */
  readonly editColumn: string | null;
  /** The field of the edited cell. */
  readonly editor: ReactNode;
  /** The translated texts. */
  readonly labels: GridLabels;
  /** Toggles the row's selection; see {@link GridProps.onToggleRow}. */
  readonly onToggle: GridProps["onToggleRow"];
  /** Shows the whole string; see {@link GridProps.onMore}. */
  readonly onMore: GridProps["onMore"];
  /** Registers the row's element for measuring, or unregisters it with `null`. */
  readonly measure: (element: HTMLElement | null) => void;
}

/**
 * Tells whether a row needs no new render.
 *
 * @param before - the previous properties
 * @param after - the next properties
 * @returns `true` if nothing the row shows changed
 */
function sameRow(before: RowProps, after: RowProps): boolean {
  return (
    before.row.entry === after.row.entry
    && before.ariaIndex === after.ariaIndex
    && before.draft === after.draft
    && before.table.sourceLocale === after.table.sourceLocale
    && before.table.review === after.table.review
    && before.columns === after.columns
    && before.working === after.working
    && before.contributed === after.contributed
    && before.tracks === after.tracks
    && before.top === after.top
    && before.selected === after.selected
    && before.here === after.here
    && before.conflicted === after.conflicted
    && before.refused === after.refused
    && before.readOnlyLocales === after.readOnlyLocales
    && before.suggested === after.suggested
    && before.selecting === after.selecting
    && before.focusColumn === after.focusColumn
    && before.tabColumn === after.tabColumn
    && before.editColumn === after.editColumn
    && (after.editColumn === null || before.editor === after.editor)
    && before.labels === after.labels
    && before.measure === after.measure
  );
}

/**
 * Counts the strings of a target language's queues from the remembered state counts, which costs nothing for a table
 * that did not change; the same figures as the Work view's lists.
 *
 * @param table - the table
 * @param locale - a target locale
 * @returns the count per queue and of the finished strings
 */
function queueCounts(table: TranslationTable, locale: string): Readonly<Partial<Record<ListId, number>>> {
  const counts = stateCounts(table, locale);
  return {
    "to-translate": counts.missing + counts.draft,
    outdated: counts.outdated,
    "needs-review": counts.review,
    problems: counts.problem,
    done: counts.done,
  };
}

/**
 * The state a text cell shows: its state, with *approved* for a finished text a reviewer approved.
 *
 * @param table - the table
 * @param entry - the string
 * @param locale - the cell's locale
 * @returns the state
 */
function cellState(table: TranslationTable, entry: TranslationEntry, locale: string): WorkState {
  const state = textState(table, entry, locale);
  const text = entry.texts[locale];
  return state === "done" && table.review === true && text !== undefined && isApproved(text) ? "approved" : state;
}

/**
 * One row of the grid; re-renders only when its string, its place, its selection or its focus changes.
 *
 * @param props - the row
 * @returns the row
 */
const Row = memo(function Row(props: RowProps): ReactElement {
  const { row, columns, focusColumn, tabColumn, editColumn, labels, table } = props;
  const entry = row.entry;
  const measure = props.measure;
  const ref = useCallback((element: HTMLDivElement | null) => measure(element), [measure]);
  const more = (): void => props.onMore(entry.id);
  return (
    <div
      ref={ref}
      role="row"
      aria-rowindex={props.ariaIndex}
      aria-selected={props.draft ? undefined : props.selected}
      data-row-id={entry.id}
      data-current={focusColumn === null ? undefined : ""}
      className={cn("group/row absolute left-0 grid w-full", props.selected && SELECTED_FILL)}
      style={{ top: props.top, gridTemplateColumns: props.tracks }}
    >
      <div
        role="gridcell"
        aria-colindex={1}
        className={cn("sticky left-0 z-10 flex items-start justify-center pt-3", RULE, STICKY_FILL, STICKY_HOVER)}
        data-peers={props.here.length === 0 ? undefined : props.here.length}
        onClick={(event) => {
          if (!props.draft) {
            props.onToggle(entry.id, event.shiftKey);
          }
        }}
      >
        {props.here.length === 0 || props.draft ? null : (
          <>
            <span className="sr-only">{labels.here(props.here)}</span>
            {props.selected || props.selecting ? null : (
              // Someone else's avatar stands where the box waits; the box takes its place on hover and focus.
              <span
                aria-hidden
                data-row-peer=""
                title={labels.here(props.here)}
                className="absolute top-2 left-1/2 -translate-x-1/2 group-hover/row:hidden group-data-current/row:hidden pointer-coarse:hidden"
              >
                <Avatar person={props.here[0] as LivePerson} className="size-6 border-2 border-live text-caption forced-colors:border-[CanvasText]" />
              </span>
            )}
          </>
        )}
        {props.draft ? (
          <Plus aria-hidden className="size-4 text-text-secondary" />
        ) : (
          <span
            role="checkbox"
            aria-checked={props.selected}
            aria-label={labels.selectRow(entry.key)}
            className={cn(
              "inline-flex size-4 cursor-default items-center justify-center rounded-[4px] border border-field-edge bg-background",
              "text-foreground forced-colors:border-[CanvasText]",
              props.selected && "border-foreground/60",
              // The boxes stay out of the way until a row is hovered, focused or selected; touch screens always show them.
              !props.selecting && "opacity-0 group-hover/row:opacity-100 group-data-current/row:opacity-100 pointer-coarse:opacity-100",
            )}
          >
            {props.selected ? <Check aria-hidden className="size-3" strokeWidth={3} /> : null}
          </span>
        )}
      </div>
      {columns.map((columnId, columnIndex) => {
        const editing = editColumn === columnId;
        const locale = columnLocale(columnId);
        const contribution = locale === null ? columnContribution(columnId) : null;
        const isSource = locale === table.sourceLocale;
        const isWorking = locale !== null && locale === props.working && !isSource;
        const common = cn(
          "relative min-w-0 px-3 py-2",
          RULE,
          FOCUSED,
          columnIndex > 0 && "border-l border-l-border/50",
          !editing && "group-hover/row:bg-glass-hover",
          editing && "z-20 bg-background p-0 shadow-[inset_0_0_0_2px_var(--ring)]",
        );
        let content: ReactNode;
        let state: WorkState | null = null;
        const suggestion = locale === null || editing || props.draft ? undefined : firstSuggestion(props.suggested.get(locale));
        const others = locale === null ? 0 : Math.max(0, (props.suggested.get(locale)?.length ?? 0) - 1);
        if (editing) {
          content = props.editor;
        } else if (contribution !== null) {
          content = props.contributed.get(contribution)?.cell(entry) ?? null;
        } else if (locale !== null && !props.draft) {
          state = cellState(table, entry, locale);
          const text = textOf(entry, locale);
          content = isSource ? (
            <SourceCell entry={entry} text={text} locale={locale} labels={labels} onMore={more} />
          ) : (
            <TargetCell
              text={text}
              locale={locale}
              state={state}
              labels={labels}
              onMore={more}
              held={props.conflicted.get(locale) ?? (props.conflicted.has("*") ? null : undefined)}
              refused={props.refused.has(locale)}
            />
          );
        } else {
          content = null;
        }
        return (
          <div
            key={columnId}
            role="gridcell"
            aria-colindex={columnIndex + 2}
            data-cell={cellName(entry.id, columnId)}
            // Live demos point at a text cell by its key and language, the only name an empty cell has.
            data-demo={locale === null ? undefined : `${entry.key}@${locale}`}
            data-working={isWorking ? "" : undefined}
            aria-readonly={locale !== null && props.readOnlyLocales.has(locale) ? true : undefined}
            tabIndex={tabColumn === columnId ? 0 : -1}
            className={cn(
              common,
              isSource && !editing && cn("sticky left-[2.5rem] z-10 border-r", STICKY_FILL, STICKY_HOVER),
              // A selected row's tint takes the place of the working column's, so state words keep their contrast.
              isWorking && !editing && !props.selected && WORKING_FILL,
              state === "missing" && !editing && "bg-state-missing-wash",
            )}
          >
            {state === null || editing ? null : <StateEdge state={state} />}
            {content}
            {suggestion === undefined ? null : <InlineSuggestion item={suggestion} inCell more={others} />}
          </div>
        );
      })}
    </div>
  );
}, sameRow);

/**
 * The source cell: the text, the note's icon, and the key with the speaker as a quiet second line.
 *
 * @param props - the string, its source text and locale, the labels and what "more" opens
 * @returns the cell's content
 */
function SourceCell(props: {
  readonly entry: TranslationEntry;
  readonly text: string | undefined;
  readonly locale: string;
  readonly labels: GridLabels;
  readonly onMore: () => void;
}): ReactElement {
  const { entry, labels } = props;
  const [start, end] = splitKey(entry.key);
  const note = entry.note;
  return (
    <div className="flex min-w-0 flex-col gap-0.5">
      <div className="flex min-w-0 items-start gap-2">
        {props.text === undefined ? (
          <span lang={labels.language} className="flex-1 text-ui text-text-secondary">
            {labels.noSource}
          </span>
        ) : (
          <Clamped text={props.text} lang={props.locale} more={labels.more} moreLang={labels.language} onMore={props.onMore} />
        )}
        {note === undefined ? null : (
          <span className="mt-0.5 shrink-0 text-text-secondary" title={note}>
            <MessageSquareText aria-hidden className="size-3.5" />
            <span className="sr-only">{labels.note(note)}</span>
          </span>
        )}
      </div>
      <p className="flex min-w-0 items-baseline font-mono text-caption text-text-secondary" title={entry.key} dir="ltr">
        <OwnerMark entry={entry} />
        <span className="min-w-0 truncate">{start}</span>
        <span className="shrink-0">{end}</span>
        <SpeakerMark entry={entry} />
      </p>
    </div>
  );
}

/**
 * The mark of a string that belongs to another module's document: a lock and the document's name, with the sentence
 * that explains it for the pointer and for assistive technology. Nothing for any other string. The name keeps its
 * width before the key does, up to most of the line, since a person finds a character's row by its name; the whole
 * name is always in the sentence.
 *
 * @param props - the string
 * @returns the mark, or `null`
 */
function OwnerMark(props: { readonly entry: TranslationEntry }): ReactElement | null {
  const words = useOwnerWords(props.entry);
  if (words === null) {
    return null;
  }
  return (
    <span className="me-1.5 inline-flex min-w-0 max-w-[60%] shrink-0 items-baseline gap-1 font-sans" title={words.sentence} dir="auto">
      <LockKeyhole aria-hidden className="size-3 shrink-0 self-center" />
      {words.name === null ? null : (
        <span aria-hidden className="min-w-0 truncate">
          {words.name}
        </span>
      )}
      <span className="sr-only">{words.sentence}</span>
      <span aria-hidden>·</span>
    </span>
  );
}

/**
 * Who says the line, by the current name of the document it names, so a rename shows at once.
 *
 * @param props - the string
 * @returns the speaker after the key, or `null` when the string names none
 */
function SpeakerMark(props: { readonly entry: TranslationEntry }): ReactElement | null {
  const name = speakerName(useSpeakers(), props.entry);
  return name === null ? null : <span className="ms-1.5 shrink-0 truncate font-sans" dir="auto">· {name}</span>;
}

/**
 * A target cell: the text and, for an open text, its state's icon and word; a finished text shows only a check.
 *
 * @param props - the text, its locale and state, the labels, what "more" opens, and whether it waits in a conflict
 * @returns the cell's content
 */
function TargetCell(props: {
  readonly text: string | undefined;
  readonly locale: string;
  readonly state: WorkState;
  readonly labels: GridLabels;
  readonly onMore: () => void;
  readonly held: string | null | undefined;
  readonly refused: boolean;
}): ReactElement {
  const { state, labels } = props;
  const word = labels.state(state);
  if (props.held !== undefined) {
    // The cell shows the person's unsaved text of a conflict, marked; opening it offers both texts. A text the server
    // refused says that it was not stored because of the person's rights, never that someone else changed it.
    const shown = props.held ?? props.text;
    return (
      <div className="flex min-h-[2.125rem] min-w-0 items-start gap-2" data-conflict="" data-refused={props.refused ? "" : undefined}>
        {shown === undefined ? <span className="min-w-0 flex-1" /> : <Clamped text={shown} lang={props.locale} more={labels.more} moreLang={labels.language} onMore={props.onMore} />}
        {props.refused ? (
          <span lang={labels.language} className="mt-0.5 inline-flex shrink-0 items-center gap-1 text-caption text-state-outdated-text" title={labels.refusedHint(props.locale)}>
            <Ban aria-hidden className="size-3.5" />
            {labels.refused}
            <span className="sr-only">: {labels.refusedHint(props.locale)}</span>
          </span>
        ) : (
          <span lang={labels.language} className="mt-0.5 shrink-0" title={labels.conflictHint}>
            <StateLabel state="outdated" label={labels.conflict} />
          </span>
        )}
      </div>
    );
  }
  if (state === "missing" || props.text === undefined) {
    return (
      <span lang={labels.language} className="flex min-h-[2.125rem] items-start gap-1.5 text-ui text-foreground" data-state="missing">
        <StateIcon state="missing" className="mt-0.5" />
        {word}
      </span>
    );
  }
  const quiet = state === "done" || state === "approved";
  return (
    <div className="flex min-h-[2.125rem] min-w-0 items-start gap-2">
      <Clamped text={props.text} lang={props.locale} more={labels.more} moreLang={labels.language} onMore={props.onMore} />
      <span lang={labels.language} className="mt-0.5 shrink-0">
        {quiet ? <StateIcon state={state} label={word} /> : <StateLabel state={state} label={word} />}
      </span>
    </div>
  );
}

/**
 * The windowed grid of a translation table.
 *
 * @param props - the table, the rows and columns, the focus, the selection, the editor and the callbacks
 * @returns the grid in its scrolling viewport
 */
export function Grid(props: GridProps): ReactElement {
  const { rows, columns, focus, editing, labels, onPageSize, table, contributed } = props;
  const viewportRef = useRef<HTMLDivElement>(null);
  const headerRef = useRef<HTMLDivElement>(null);
  const [scrollTop, setScrollTop] = useViewState("scrollTop", 0);
  const [viewport, setViewport] = useState({ height: FALLBACK_VIEWPORT, header: 56 });
  // The measured heights: the observer's own copy, and the snapshot the render reads. Rows not measured yet count
  // with the average of those that were, so the scroll range comes close to the real one early.
  const measuredHeights = useRef(new Map<string, number>());
  const [heights, setHeights] = useState<{ readonly byRow: ReadonlyMap<string, number>; readonly average: number }>(
    () => ({ byRow: new Map(), average: ROW_ESTIMATE }),
  );
  const { tracks, minWidth } = useMemo(() => template(columns, table.sourceLocale, contributed), [columns, table.sourceLocale, contributed]);

  const rowIds = useMemo(() => rows.map((row) => row.entry.id), [rows]);
  const layout = useMemo(() => layoutRows(rowIds, (id) => heights.byRow.get(id), heights.average), [rowIds, heights]);
  const rowIndex = useMemo(() => new Map(rowIds.map((id, index) => [id, index])), [rowIds]);

  // The row at the top of the viewport and how far above the viewport its top lies. When heights are measured or
  // rows come and go, the scroll position follows that row, so what is on screen does not jump.
  const anchor = useRef<{ readonly rowId: string; readonly above: number } | null>(null);
  // The layout and the rows of the last render, for the scroll handler.
  const layoutRef = useRef(layout);
  const rowIdsRef = useRef(rowIds);
  const setAnchor = useCallback((top: number) => {
    const index = rowAt(layoutRef.current, top);
    const rowId = rowIdsRef.current[index];
    anchor.current = rowId === undefined ? null : { rowId, above: top - (layoutRef.current.offsets[index] ?? 0) };
  }, []);
  useLayoutEffect(() => {
    layoutRef.current = layout;
    rowIdsRef.current = rowIds;
    const view = viewportRef.current;
    const held = anchor.current;
    const index = held === null ? undefined : rowIndex.get(held.rowId);
    if (view !== null && held !== null && index !== undefined) {
      const wanted = (layout.offsets[index] ?? 0) + held.above;
      if (Math.abs(wanted - view.scrollTop) >= 1) {
        view.scrollTop = wanted;
      }
    }
  }, [layout, rowIndex, rowIds]);

  const bodyHeight = Math.max(1, viewport.height - viewport.header);
  const range = visibleRange(layout, scrollTop, bodyHeight, OVERSCAN);
  const focusIndex = focus.rowId === null ? -1 : (rowIndex.get(focus.rowId) ?? -1);
  const editIndex = editing === null ? -1 : (rowIndex.get(editing.rowId) ?? -1);
  const rendered: number[] = [];
  for (let index = range.start; index < range.end; index++) {
    rendered.push(index);
  }
  for (const extra of [focusIndex, editIndex]) {
    if (extra >= 0 && (extra < range.start || extra >= range.end) && !rendered.includes(extra)) {
      rendered.push(extra);
    }
  }
  // The tab stop: the focused cell, or the first cell before the focus was ever placed.
  const tabRow = focus.rowId ?? rowIds[0] ?? null;
  const tabColumn = focus.columnId ?? columns[0] ?? null;

  // Measures rows as they render and as their texts change.
  const [observer, setObserver] = useState<ResizeObserver | null>(null);
  useEffect(() => {
    if (typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const created = new ResizeObserver((entries) => {
      let changed = false;
      const known = measuredHeights.current;
      for (const entry of entries) {
        const element = entry.target as HTMLElement;
        const id = element.dataset["rowId"];
        const height = entry.borderBoxSize?.[0]?.blockSize ?? element.offsetHeight;
        if (id === undefined || height <= 0) {
          continue;
        }
        const before = known.get(id);
        known.set(id, height);
        changed ||= before === undefined || Math.abs(before - height) >= 0.5;
      }
      if (changed) {
        let sum = 0;
        for (const height of known.values()) {
          sum += height;
        }
        setHeights({ byRow: new Map(known), average: sum / known.size });
      }
    });
    viewportRef.current?.querySelectorAll("[data-row-id]").forEach((row) => created.observe(row));
    setObserver(created);
    return () => created.disconnect();
  }, []);
  const measure = useCallback(
    (element: HTMLElement | null) => {
      if (element !== null) {
        observer?.observe(element);
      }
    },
    [observer],
  );

  // Follows the viewport's size, and tells the editor how many rows a page holds.
  useLayoutEffect(() => {
    const view = viewportRef.current;
    if (view === null) {
      return undefined;
    }
    const read = (): void => {
      const height = view.clientHeight > 0 ? view.clientHeight : FALLBACK_VIEWPORT;
      const header = headerRef.current?.offsetHeight || 56;
      setViewport((current) => (current.height === height && current.header === header ? current : { height, header }));
    };
    read();
    if (typeof ResizeObserver === "undefined") {
      return undefined;
    }
    const sizes = new ResizeObserver(read);
    sizes.observe(view);
    return () => sizes.disconnect();
  }, []);
  useEffect(() => {
    onPageSize(Math.max(1, Math.floor(bodyHeight / ROW_ESTIMATE) - 1));
  }, [bodyHeight, onPageSize]);

  // Restores the scroll position the view had when the document was last in front.
  useLayoutEffect(() => {
    const view = viewportRef.current;
    if (view !== null && view.scrollTop !== scrollTop) {
      view.scrollTop = scrollTop;
    }
    // Only on mount: afterwards the viewport is the source of the position.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Brings the focused cell into view and, while the grid has the focus or the editor asked, gives it the DOM focus:
  // once per move, edit or request, so that scrolling away from the focused cell with the wheel is left alone.
  const lastRequest = useRef(props.focusRequest);
  const handled = useRef("");
  const holdsFocus = useRef(false);
  useLayoutEffect(() => {
    const view = viewportRef.current;
    if (view === null || focus.rowId === null || focus.columnId === null) {
      return;
    }
    const target = `${focus.rowId} ${focus.columnId} ${props.focusRequest} ${editing === null ? "" : "editing"}`;
    if (target === handled.current) {
      return;
    }
    handled.current = target;
    const requested = lastRequest.current !== props.focusRequest;
    lastRequest.current = props.focusRequest;
    const active = view.ownerDocument.activeElement;
    // A focused cell whose row scrolled out of the window was removed, and the focus fell to the body with it.
    const dropped = active === null || active === view.ownerDocument.body;
    const inside = (active !== null && view.contains(active)) || (holdsFocus.current && dropped);
    if (!requested && !inside) {
      return;
    }
    const index = rowIndex.get(focus.rowId);
    if (index !== undefined) {
      const next = scrollToRow(layout, index, view.scrollTop, bodyHeight);
      if (next !== view.scrollTop) {
        view.scrollTop = next;
        setScrollTop(next);
      }
    }
    if (editing !== null && inside && active !== null && active.closest("[data-cell]") !== active) {
      return;
    }
    const cell = view.querySelector<HTMLElement>(`[data-cell="${CSS.escape(cellName(focus.rowId, focus.columnId))}"]`);
    if (cell !== null && editing === null) {
      if (active !== cell) {
        cell.focus({ preventScroll: true });
      }
      cell.scrollIntoView?.({ block: "nearest", inline: "nearest" });
    }
  }, [focus.rowId, focus.columnId, props.focusRequest, editing, bodyHeight, setScrollTop, rowIndex, layout]);

  const findCell = (target: EventTarget): { rowId: string; columnId: string } | null => {
    const cell = (target as HTMLElement).closest?.("[data-cell]");
    const name = cell?.getAttribute("data-cell");
    if (name === null || name === undefined) {
      return null;
    }
    const space = name.indexOf(" ");
    return { rowId: name.slice(0, space), columnId: name.slice(space + 1) };
  };
  const onFocus = (event: FocusEvent<HTMLElement>): void => {
    const cell = findCell(event.target);
    if (cell !== null && (event.target as HTMLElement).dataset["cell"] !== undefined) {
      props.onCellFocus(cell.rowId, cell.columnId);
    }
  };
  const onDoubleClick = (event: MouseEvent<HTMLElement>): void => {
    const cell = findCell(event.target);
    if (cell !== null) {
      props.onCellActivate(cell.rowId, cell.columnId);
    }
  };
  const onKeyDown = (event: KeyboardEvent<HTMLElement>): void => {
    if ((event.target as HTMLElement).dataset["cell"] !== undefined) {
      props.onCellKey(event);
    }
  };

  const draftId = props.draftId;
  const selectable = rows.filter((row) => row.entry.id !== draftId);
  const selectedShown = selectable.filter((row) => props.selected.has(row.entry.id)).length;
  const allState: boolean | "mixed" = selectedShown === 0 ? false : selectedShown === selectable.length ? true : "mixed";
  const body = (
    <div role="rowgroup" className="relative" style={{ height: layout.offsets[rowIds.length] }}>
      {rendered.map((index) => {
        const row = rows[index] as VisibleRow;
        const id = row.entry.id;
        return (
          <Row
            key={id}
            row={row}
            ariaIndex={index + 2}
            draft={id === draftId}
            table={table}
            columns={columns}
            working={props.working}
            contributed={contributed}
            tracks={tracks}
            top={layout.offsets[index] as number}
            selected={props.selected.has(id)}
            here={props.peers?.get(id) ?? NO_ONE}
            conflicted={props.conflicted?.get(id) ?? NO_CONFLICTS}
            refused={props.refused?.get(id) ?? NO_LOCALES}
            readOnlyLocales={props.readOnlyLocales ?? NO_LOCALES}
            suggested={props.suggestions?.get(id) ?? NO_SUGGESTIONS}
            selecting={props.selected.size > 0}
            focusColumn={focus.rowId === id ? focus.columnId : null}
            tabColumn={tabRow === id ? tabColumn : null}
            editColumn={editing !== null && editing.rowId === id ? editing.columnId : null}
            editor={props.editor}
            labels={labels}
            onToggle={props.onToggleRow}
            onMore={props.onMore}
            measure={measure}
          />
        );
      })}
    </div>
  );

  return (
    <div
      ref={viewportRef}
      className={cn(
        "min-h-0 flex-1 overflow-auto overscroll-contain font-sans text-ui",
        "[--pm-core--translation-source:18rem] max-sm:[--pm-core--translation-source:11rem]",
      )}
      style={{ scrollPaddingTop: viewport.header, scrollPaddingLeft: `calc(${SELECT_WIDTH} + var(${SOURCE_WIDTH}))` }}
      onFocus={() => {
        holdsFocus.current = true;
      }}
      onBlur={(event) => {
        const next = event.relatedTarget;
        if (next !== null && !event.currentTarget.contains(next as Node)) {
          holdsFocus.current = false;
        }
      }}
      onScroll={(event) => {
        setAnchor(event.currentTarget.scrollTop);
        setScrollTop(event.currentTarget.scrollTop);
      }}
      onCopy={(event) => {
        const selection = event.currentTarget.ownerDocument.getSelection();
        if (selection !== null && !selection.isCollapsed) {
          return;
        }
        const text = props.copyText();
        if (text !== null) {
          event.preventDefault();
          event.clipboardData.setData("text/plain", text);
        }
      }}
    >
      <div
        role="grid"
        aria-label={labels.grid}
        aria-rowcount={rows.length + 1}
        aria-colcount={columns.length + 1}
        aria-multiselectable
        aria-readonly={props.readOnly ? true : undefined}
        className="relative"
        style={{ minWidth: `calc(${minWidth}rem + var(${SOURCE_WIDTH}))` }}
        onFocus={onFocus}
        onDoubleClick={onDoubleClick}
        onKeyDown={onKeyDown}
      >
        <div ref={headerRef} role="rowgroup" className="sticky top-0 z-30">
          <div role="row" aria-rowindex={1} className="grid" style={{ gridTemplateColumns: tracks }}>
            <div role="columnheader" aria-colindex={1} className={cn("sticky left-0 z-10 flex items-center justify-center", RULE, STICKY_FILL)}>
              <button
                type="button"
                role="checkbox"
                aria-checked={allState}
                aria-label={labels.selectAll}
                title={labels.selectAll}
                disabled={selectable.length === 0}
                onClick={() => props.onToggleAll(allState !== true)}
                className={cn(
                  "relative inline-flex size-4 items-center justify-center rounded-[4px] border border-field-edge bg-background text-foreground",
                  "outline-none before:absolute before:-inset-1 before:content-[''] focus-visible:ring-2 focus-visible:ring-ring",
                  "forced-colors:focus-visible:outline-2 forced-colors:focus-visible:outline-solid disabled:opacity-50",
                )}
              >
                {allState === true ? <Check aria-hidden className="size-3" strokeWidth={3} /> : allState === "mixed" ? <Minus aria-hidden className="size-3" strokeWidth={3} /> : null}
              </button>
            </div>
            {columns.map((columnId, columnIndex) => (
              <HeaderCell
                key={columnId}
                columnId={columnId}
                colIndex={columnIndex + 2}
                divided={columnIndex > 0}
                table={table}
                working={props.working}
                contributed={contributed}
                labels={labels}
                columnMenu={props.columnMenu}
                readOnly={columnLocale(columnId) !== null && (props.readOnlyLocales?.has(columnLocale(columnId) as string) ?? false)}
              />
            ))}
          </div>
        </div>
        {props.contextMenu === undefined ? body : props.contextMenu(body)}
      </div>
    </div>
  );
}

/**
 * The properties of one column header.
 */
interface HeaderCellProps {
  /** The column. */
  readonly columnId: string;
  /** Its position among the columns, counting from 1. */
  readonly colIndex: number;
  /** Whether a rule separates it from the column before. */
  readonly divided: boolean;
  /** The table. */
  readonly table: TranslationTable;
  /** The working language. */
  readonly working: string;
  /** The contributed columns. */
  readonly contributed: ReadonlyMap<string, ContributedColumnView>;
  /** The translated texts. */
  readonly labels: GridLabels;
  /** The menu entries of a column; see {@link GridProps.columnMenu}. */
  readonly columnMenu: GridProps["columnMenu"];
  /** Whether the person may only read the column's language. */
  readonly readOnly: boolean;
}

/**
 * The header of one column: a language with its own name, its bar and its most urgent open count, or a contributed
 * column with its title.
 *
 * Memoized, so scrolling does not count the table again.
 *
 * @param props - the column, the table, the texts and the menu
 * @returns the column header
 */
const HeaderCell = memo(function HeaderCell(props: HeaderCellProps): ReactElement {
  const { columnId, labels, table } = props;
  const locale = columnLocale(columnId);
  const contribution = locale === null ? columnContribution(columnId) : null;
  const column = contribution === null ? undefined : props.contributed.get(contribution);
  const menu = props.columnMenu(columnId);
  const isSource = locale === table.sourceLocale;
  const isWorking = locale !== null && locale === props.working && !isSource;
  const name = locale === null ? (column?.title ?? "") : labels.languageName(locale);
  const own = locale === null ? name : labels.nativeName(locale);

  let detail: ReactNode = null;
  if (locale !== null && !isSource) {
    const counts = queueCounts(table, locale);
    const total = table.entries.length;
    const urgent = (["to-translate", "outdated", "problems", "needs-review"] as const).find((list) => (counts[list] ?? 0) > 0);
    const look = urgent === "to-translate" ? "missing" : urgent === "outdated" ? "outdated" : urgent === "problems" ? "problem" : "review";
    detail = (
      <span className="flex min-w-0 items-center gap-2">
        <ProgressMini
          segments={languageSegments(table, locale)}
          total={total}
          label={labels.progress(counts.done ?? 0, total)}
          className="w-16 shrink-0"
        />
        {urgent === undefined ? null : <StateMarker state={look} count={counts[urgent] ?? 0} label={labels.queue(urgent)} />}
      </span>
    );
  }

  return (
    <div
      role="columnheader"
      aria-colindex={props.colIndex}
      data-working={isWorking ? "" : undefined}
      className={cn(
        "flex min-h-14 min-w-0 items-center gap-1.5 px-3 py-1.5",
        RULE,
        STICKY_FILL,
        isSource && "sticky left-[2.5rem] z-10 border-r",
        isWorking && "[background-image:linear-gradient(var(--glass-hover),var(--glass-hover))]",
        props.divided && "border-l border-l-border/50",
      )}
    >
      <span className="flex min-w-0 flex-1 flex-col gap-1">
        <span className="flex min-w-0 items-baseline gap-1.5">
          <span className="truncate text-ui font-semibold text-foreground">{name}</span>
          {locale === null || own === name || isSource ? null : (
            <span lang={locale} className="min-w-0 truncate text-caption text-text-secondary">
              {own}
            </span>
          )}
          {isWorking ? <span className="sr-only">({labels.working})</span> : null}
        </span>
        {isSource ? <span className="text-caption text-text-secondary">{labels.source}</span> : null}
        {props.readOnly ? (
          <span lang={labels.language} className="flex min-w-0 items-center gap-1 text-caption text-state-readonly-text" title={labels.readOnlyReason} data-read-only="">
            <Lock aria-hidden className="size-3.5 shrink-0" />
            <span className="truncate">{labels.readOnlyColumn}</span>
            <span className="sr-only">: {labels.readOnlyReason}</span>
          </span>
        ) : null}
        {detail}
        {column?.failure === null || column === undefined ? null : (
          <span className="flex min-w-0 items-center gap-1.5 text-caption text-state-problem-text">
            <StateIcon state="problem" />
            <span className="min-w-0 truncate" title={column.failure}>
              {column.failure}
            </span>
            <Button type="button" variant="tertiary" size="sm" className="h-6 shrink-0 px-1.5" onClick={column.onRetry}>
              {column.retry}
            </Button>
          </span>
        )}
      </span>
      {menu === null ? null : (
        <DropdownMenu.Root>
          <DropdownMenu.Trigger
            aria-label={labels.columnMenu(name)}
            className={cn(
              "inline-flex size-7 shrink-0 items-center justify-center self-start rounded-[6px] text-text-secondary outline-none",
              "hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring data-[state=open]:bg-glass-selected",
              "forced-colors:focus-visible:outline-2 forced-colors:focus-visible:outline-solid",
            )}
          >
            <MoreHorizontal aria-hidden className="size-4" />
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="end" className="min-w-52">
            {menu}
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      )}
    </div>
  );
});
