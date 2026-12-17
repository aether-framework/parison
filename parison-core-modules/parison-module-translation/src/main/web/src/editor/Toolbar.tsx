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
 * The bar above the grid: the search, the columns, the details panel and adding strings, and below them the queue
 * chips of the working language, which say what is left and show it. The table's languages follow the project's, set
 * on its Languages page, so the bar adds none.
 *
 * @packageDocumentation
 */

import { Columns3, PanelRight, Plus, Search, UserRound, X } from "lucide-react";
import type { ReactElement } from "react";

import { Button, DropdownMenu, SideChevron, StateLabel, Tooltip, cn } from "@parison/ui";

import { messages } from "../messages.ts";
import type { TranslationTable } from "../table.ts";
import { displayLanguage } from "./document.ts";
import { orderedLocales } from "./rows.ts";
import { listLook, listsOf } from "./work/queues.ts";
import type { ListId } from "./work/queues.ts";
import { queueName } from "./work/words.ts";

/**
 * The label of a toolbar button that gives way to its icon when the toolbar is narrow; assistive technology still
 * reads it.
 */
const COMPACT_LABEL = "sr-only @min-[44rem]:not-sr-only";

/**
 * A column another module contributes, as the column menu lists it.
 */
export interface ToolbarColumn {
  /** The contribution's key, which the hidden columns name. */
  readonly key: string;
  /** The column's title. */
  readonly title: string;
}

/**
 * The properties of {@link Toolbar}.
 */
export interface ToolbarProps {
  /** The table. */
  readonly table: TranslationTable;
  /** Whether the user may change the table. */
  readonly canEdit: boolean;
  /** The working language, whose queues the chips show. */
  readonly working: string;
  /** The search text. */
  readonly query: string;
  /** The chosen list of the working language; `all` shows every string. */
  readonly list: ListId;
  /** The count of every list of the working language. */
  readonly counts: Readonly<Partial<Record<ListId, number>>>;
  /** The hidden locales and contribution keys. */
  readonly hidden: readonly string[];
  /** The columns other modules contribute. */
  readonly contributed: readonly ToolbarColumn[];
  /** The id of the search field, so Ctrl/⌘+F can reach it. */
  readonly filterId: string;
  /** Whether the details panel is open. */
  readonly panelOpen: boolean;
  /**
   * Names a locale in the interface language.
   *
   * @param locale - the locale
   * @returns its name
   */
  readonly languageName: (locale: string) => string;
  /**
   * Sets the search text.
   *
   * @param query - the text
   */
  readonly onQuery: (query: string) => void;
  /**
   * Shows one list of the working language.
   *
   * @param list - the list, `all` for every string
   */
  readonly onList: (list: ListId) => void;
  /** How many strings the person changed last; the "Only my changes" chip shows while there are any. */
  readonly mineCount: number;
  /** Whether only the person's own changes are shown. */
  readonly onlyMine: boolean;
  /**
   * Shows only the person's own changes, or every string again; it combines with the queue chips.
   *
   * @param only - whether to show only theirs
   */
  readonly onOnlyMine: (only: boolean) => void;
  /**
   * Shows or hides a column.
   *
   * @param column - a locale or a contribution key
   * @param visible - whether to show it
   */
  readonly onColumn: (column: string, visible: boolean) => void;
  /** Opens or closes the details panel. */
  readonly onTogglePanel: () => void;
  /** The keys that start a new string, as people press them, such as `Ctrl+Enter`. */
  readonly newStringKeys: string;
  /** Starts a new string after the focused row. */
  readonly onNewString: () => void;
  /**
   * The module's activities the person chose, or `null` while they have not chosen; a chip of a queue exclusive to
   * activities they did not choose is left out.
   */
  readonly activities: readonly string[] | null;
}

/**
 * The toolbar of the grid.
 *
 * @remarks
 * Writing the source, the view's one primary action is "New string". Translating into another language, adding
 * strings is not the person's job, so the button stays but is not filled and the view has no filled action. The chips are the lists the Work view counts for the working
 * language, so their counts add up the same way and the rows a chip leaves are the strings it counts; a list with
 * nothing in it is left out unless it is the chosen one.
 *
 * @param props - the table, the filter and the callbacks
 * @returns the toolbar
 */
export function Toolbar(props: ToolbarProps): ReactElement {
  const t = messages.useT();
  const { table, query, hidden, languageName, list, counts } = props;
  const locales = orderedLocales(table, props.working);
  const columnCount = locales.length + props.contributed.length;
  const shownCount = columnCount - hidden.filter((each) => locales.includes(each) || props.contributed.some((column) => column.key === each)).length;
  const lists = listsOf(table, props.working, props.activities).filter((each) => each !== "all" && ((counts[each] ?? 0) > 0 || each === list));

  return (
    <div className="@container flex shrink-0 flex-col gap-1.5 border-b border-border/70 px-3 py-2">
      <div className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1.5">
        <div role="search" className="relative flex min-w-0 flex-1 basis-44 items-center sm:max-w-96">
          <Search aria-hidden className="pointer-events-none absolute start-2.5 size-4 text-text-secondary" />
          <input
            id={props.filterId}
            type="search"
            value={query}
            onChange={(event) => props.onQuery(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Escape" && query !== "") {
                event.preventDefault();
                event.stopPropagation();
                props.onQuery("");
              }
            }}
            placeholder={t("toolbar.search")}
            aria-label={t("toolbar.search")}
            spellCheck={false}
            className={cn(
              "h-8 w-full min-w-0 rounded-md border border-field-edge bg-transparent ps-8 pe-8 text-ui outline-none",
              "placeholder:text-text-secondary hover:border-input focus-visible:border-ring focus-visible:ring-2",
              "focus-visible:ring-ring forced-colors:focus-visible:outline-2 [&::-webkit-search-cancel-button]:hidden",
            )}
          />
          {query === "" ? null : (
            <button
              type="button"
              onClick={() => {
                props.onQuery("");
                globalThis.document.getElementById(props.filterId)?.focus();
              }}
              aria-label={t("toolbar.clearSearch")}
              title={t("toolbar.clearSearch")}
              className={cn(
                "absolute end-1 inline-flex size-6 items-center justify-center rounded-[6px] text-text-secondary outline-none",
                "hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring",
              )}
            >
              <X aria-hidden className="size-3.5" />
            </button>
          )}
        </div>

        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <Button type="button" variant="tertiary" size="sm" className="h-8 gap-1.5 px-2">
              <Columns3 aria-hidden className="size-4" />
              <span className={COMPACT_LABEL}>{t("toolbar.columns")}</span>
              {shownCount === columnCount ? null : (
                <span className="figures text-caption text-text-secondary">
                  {shownCount}/{columnCount}
                </span>
              )}
              <SideChevron side="bottom" />
            </Button>
          </DropdownMenu.Trigger>
          <DropdownMenu.Content side="bottom" align="start" className="min-w-60">
            <DropdownMenu.Label>{t("toolbar.showColumns")}</DropdownMenu.Label>
            {locales.map((locale) => {
              const own = displayLanguage(locale, locale);
              const name = languageName(locale);
              return (
                <DropdownMenu.CheckboxItem
                  key={locale}
                  className="ps-7"
                  checked={!hidden.includes(locale)}
                  onCheckedChange={(checked) => props.onColumn(locale, checked)}
                  onSelect={(event) => event.preventDefault()}
                >
                  <span className="min-w-0 truncate">{name}</span>
                  {own === name ? null : (
                    <span lang={locale} className="ms-auto ps-3 text-caption text-text-secondary">
                      {own}
                    </span>
                  )}
                </DropdownMenu.CheckboxItem>
              );
            })}
            {props.contributed.length === 0 ? null : <DropdownMenu.Separator />}
            {props.contributed.map((column) => (
              <DropdownMenu.CheckboxItem
                key={column.key}
                className="ps-7"
                checked={!hidden.includes(column.key)}
                onCheckedChange={(checked) => props.onColumn(column.key, checked)}
                onSelect={(event) => event.preventDefault()}
              >
                {column.title}
              </DropdownMenu.CheckboxItem>
            ))}
          </DropdownMenu.Content>
        </DropdownMenu.Root>

        <div className="ms-auto flex items-center gap-2">
          <Tooltip content={`${t("toolbar.details")} · Alt+Enter`} side="bottom">
            <Button
              type="button"
              variant="tertiary"
              size="sm"
              aria-pressed={props.panelOpen}
              aria-keyshortcuts="Alt+Enter"
              className="h-8 gap-1.5 px-2 aria-pressed:bg-glass-selected aria-pressed:text-foreground"
              onClick={props.onTogglePanel}
            >
              <PanelRight aria-hidden className="size-4" />
              <span className={COMPACT_LABEL}>{t("toolbar.details")}</span>
            </Button>
          </Tooltip>
          {props.canEdit ? (
            <>
              <Tooltip content={`${t("toolbar.newString")} · ${props.newStringKeys}`} side="bottom">
                <Button
                  type="button"
                  variant={props.working === table.sourceLocale ? "primary" : "secondary"}
                  size="sm"
                  className="h-8 gap-1.5"
                  onClick={props.onNewString}
                >
                  <Plus aria-hidden className="size-4" />
                  {t("toolbar.newString")}
                </Button>
              </Tooltip>
            </>
          ) : null}
        </div>
      </div>

      <div role="group" aria-label={t("toolbar.show")} className="flex min-w-0 items-center gap-1.5 overflow-x-auto pb-0.5">
        <Chip pressed={list === "all"} onClick={() => props.onList("all")}>
          <span className="text-caption text-foreground">{queueName(t, "all")}</span>
          <span className="figures text-caption text-text-secondary">{counts.all ?? table.entries.length}</span>
        </Chip>
        {lists.map((each) => {
          const look = listLook(each);
          return (
            <Chip key={each} pressed={list === each} onClick={() => props.onList(each)}>
              <StateLabel state={look === "all" ? "done" : look} count={counts[each] ?? 0} label={queueName(t, each)} />
            </Chip>
          );
        })}
        {props.mineCount > 0 || props.onlyMine ? (
          <>
            <span aria-hidden className="mx-0.5 h-5 w-px shrink-0 bg-border" />
            <Chip pressed={props.onlyMine} onClick={() => props.onOnlyMine(!props.onlyMine)}>
              <UserRound aria-hidden className="size-3.5 text-text-secondary" />
              <span className="text-caption text-foreground">{t("changes.onlyMine")}</span>
              <span className="figures text-caption text-text-secondary">{props.mineCount}</span>
            </Chip>
          </>
        ) : null}
      </div>
    </div>
  );
}

/**
 * One queue chip: a toggle that shows its list, raised while chosen.
 *
 * @param props - whether it is chosen, what it does and what it says
 * @returns the chip
 */
function Chip(props: { readonly pressed: boolean; readonly onClick: () => void; readonly children: ReactElement | readonly ReactElement[] }): ReactElement {
  return (
    <button
      type="button"
      aria-pressed={props.pressed}
      onClick={props.onClick}
      className={cn(
        "flex h-8 shrink-0 items-center gap-1.5 rounded-md border px-2.5 outline-none focus-visible:ring-2 focus-visible:ring-ring",
        "forced-colors:focus-visible:outline-2 forced-colors:aria-pressed:border-[Highlight]",
        props.pressed ? "border-border bg-glass-solid font-medium shadow-sm" : "border-transparent hover:bg-glass-hover",
      )}
    >
      {props.children}
    </button>
  );
}
