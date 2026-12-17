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
 * The language strip of a table: how far every language is, the working language first, the one place inside the
 * document where the person switches the language they work in, and the project's languages the table still lacks.
 *
 * @packageDocumentation
 */

import { useId, type ReactElement } from "react";

import { openPlace } from "@parison/module-sdk";
import { Button, ProgressMini, StateMarker, Tooltip, cn } from "@parison/ui";
import type { ProgressSegment } from "@parison/ui";
import { Languages, Lock, PenLine, Plus } from "lucide-react";

import { messages } from "../../messages.ts";
import { stateCounts } from "../../states.ts";
import type { TranslationTable } from "../../table.ts";
import { displayLanguage } from "../document.ts";
import { listCounts } from "./queues.ts";
import { queueName } from "./words.ts";

/**
 * The properties of {@link LanguageStrip}.
 */
export interface LanguageStripProps {
  /** The table. */
  readonly table: TranslationTable;
  /** The language whose work is shown. */
  readonly locale: string;
  /** The interface language. */
  readonly uiLanguage: string;
  /** Whether the person may change the table, which lets them take in the project's languages. */
  readonly canEdit: boolean;
  /** The project's languages the table lacks, in the project's order. */
  readonly missing: readonly string[];
  /**
   * Shows another language's work; the choice becomes the person's working language.
   *
   * @param locale - one of the table's locales
   */
  readonly onChoose: (locale: string) => void;
  /**
   * Adds one of the project's languages to the table, so the table follows the project.
   *
   * @param locale - the language tag, one of `missing`
   */
  readonly onAdd: (locale: string) => void;
  /**
   * The languages the person may only read, when a rule narrows them: their chips carry a lock and say why, as the
   * grid's column headers do; absent while no rule narrows the person.
   *
   * @defaultValue none
   */
  readonly readOnly?: {
    /**
     * Tells whether the person may change a language's texts.
     *
     * @param locale - the language's tag
     * @returns `true` when the person may change it
     */
    readonly mayChange: (locale: string) => boolean;
    /** The words that mark a read-only language, such as "Read only for you". */
    readonly label: string;
    /** Why, and what to do about it, such as "You may change only Japanese in this table. To change more, ask a project owner." */
    readonly reason: string;
  };
  /**
   * Extra classes for the strip.
   *
   * @defaultValue none
   */
  readonly className?: string;
}

/**
 * Returns the segments of a language's stacked bar: the same states the queues count, so the bar and the counts
 * agree segment for segment.
 *
 * @param table - the table
 * @param locale - a target locale
 * @returns the segments
 */
export function languageSegments(table: TranslationTable, locale: string): readonly ProgressSegment[] {
  const counts = stateCounts(table, locale);
  return [
    { state: "missing", count: counts.missing },
    { state: "draft", count: counts.draft },
    { state: "outdated", count: counts.outdated },
    { state: "review", count: counts.review },
    { state: "problem", count: counts.problem },
    { state: "done", count: counts.done },
  ];
}

/**
 * The language strip: one chip per target language with its bar and its most urgent open count, the working language
 * first and raised, then the source language, then the project's languages the table lacks, then the way to the
 * project's Languages page.
 *
 * @remarks
 * Inside a document the strip is the only switch of the working language: in the Work view and in the Grid alike. A
 * chip names its language in the interface language and, where that differs, in the language itself, marked with
 * its own `lang` so a screen reader and the fonts read it right ("Japanese 日本語").
 *
 * The table's languages follow the project's: the strip can take in a language the project has and the table lacks,
 * but never adds or removes one of its own. Changing the game's languages happens on the project's Languages page,
 * which the strip's last button opens for a person who may change the table.
 *
 * A person whom a rule lets change only some languages sees a lock on every other chip, the source's included, with
 * "Read only for you" in its name and the reason as its description and tooltip, so the strip tells which languages
 * are theirs before they open one.
 *
 * @param props - the table, the shown language and what the strip may do
 * @returns the strip
 */
export function LanguageStrip(props: LanguageStripProps): ReactElement {
  const t = messages.useT();
  const { table, locale } = props;
  const name = (tag: string): string => displayLanguage(tag, props.uiLanguage);
  const targets = table.locales.filter((each) => each !== table.sourceLocale);
  const ordered = targets.includes(locale) ? [locale, ...targets.filter((each) => each !== locale)] : targets;
  const source = locale === table.sourceLocale;
  const reasonId = useId();
  const locked = (tag: string): boolean => props.readOnly !== undefined && !props.readOnly.mayChange(tag);
  const lockMark = (tag: string): ReactElement | null =>
    locked(tag) ? (
      <span className="flex items-center text-state-readonly-text" data-strip-read-only="">
        <Lock aria-hidden className="size-3.5" />
        <span className="sr-only">{`, ${props.readOnly?.label ?? ""}`}</span>
      </span>
    ) : null;
  const lockProps = (tag: string): { "aria-describedby"?: string; title?: string } =>
    locked(tag) ? { "aria-describedby": reasonId, title: props.readOnly?.reason ?? "" } : {};

  return (
    <nav
      aria-label={t("work.strip.label")}
      className={cn(
        "flex min-h-10 min-w-0 items-center gap-1.5 overflow-x-auto py-1 [mask-image:linear-gradient(to_right,black_calc(100%-2rem),transparent)] @3xl/editor:[mask-image:none]",
        props.className,
      )}
    >
      {ordered.map((each) => {
        const counts = listCounts(table, each);
        const urgent = (["to-translate", "outdated", "problems", "needs-review"] as const).find((list) => (counts[list] ?? 0) > 0);
        const current = each === locale;
        const total = table.entries.length;
        const here = name(each);
        const own = displayLanguage(each, each);
        return (
          <button
            key={each}
            type="button"
            aria-pressed={current}
            onClick={() => props.onChoose(each)}
            {...lockProps(each)}
            className={cn(
              "flex h-8 shrink-0 items-center gap-2 rounded-md border px-2.5 text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring",
              current ? "border-border bg-glass-solid font-medium text-foreground shadow-sm" : "border-transparent text-text-secondary hover:bg-glass-hover",
            )}
          >
            <span lang={props.uiLanguage}>{here}</span>
            {own === here ? null : (
              <span lang={each} className="text-caption font-normal text-text-secondary">
                {own}
              </span>
            )}
            {lockMark(each)}
            <ProgressMini segments={languageSegments(table, each)} total={total} label={here} className="w-14" />
            <span className="figures text-caption text-text-secondary">{t("work.strip.done", { done: counts.done ?? 0, total })}</span>
            {urgent === undefined || !current ? null : (
              <StateMarker
                state={urgent === "to-translate" ? "missing" : urgent === "outdated" ? "outdated" : urgent === "problems" ? "problem" : "review"}
                count={counts[urgent] ?? 0}
                label={queueName(t, urgent)}
              />
            )}
          </button>
        );
      })}
      <button
        type="button"
        aria-pressed={source}
        onClick={() => props.onChoose(table.sourceLocale)}
        {...lockProps(table.sourceLocale)}
        className={cn(
          "flex h-8 shrink-0 items-center gap-1.5 rounded-md border px-2.5 text-ui outline-none focus-visible:ring-2 focus-visible:ring-ring",
          targets.length > 0 && "ms-auto",
          source ? "border-border bg-glass-solid font-medium text-foreground shadow-sm" : "border-transparent text-text-secondary hover:bg-glass-hover",
        )}
      >
        <PenLine aria-hidden className="size-3.5" />
        {props.canEdit && !locked(table.sourceLocale)
          ? t("work.strip.source", { language: name(table.sourceLocale) })
          : t("work.strip.readSource", { language: name(table.sourceLocale) })}
        {lockMark(table.sourceLocale)}
      </button>
      {props.canEdit
        ? props.missing.map((each) => (
            <Button key={each} type="button" variant="secondary" size="sm" className="h-8 shrink-0" onClick={() => props.onAdd(each)}>
              <Plus aria-hidden />
              {t("work.strip.add", { language: name(each) })}
            </Button>
          ))
        : null}
      {props.canEdit ? (
        <Tooltip content={t("work.strip.languagesHint")} side="bottom">
          <Button type="button" variant="tertiary" size="sm" className="h-8 shrink-0 gap-1.5 px-2" onClick={() => openPlace("languages")}>
            <Languages aria-hidden className="size-4" />
            {t("work.strip.languages")}
          </Button>
        </Tooltip>
      ) : null}
      {props.readOnly === undefined ? null : (
        <span id={reasonId} hidden>
          {props.readOnly.reason}
        </span>
      )}
    </nav>
  );
}
