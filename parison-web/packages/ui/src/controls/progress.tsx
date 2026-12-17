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
 * Progress by state: one stacked bar that shows how much of a piece of work is in each state.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { cn } from "../lib/cn.ts";
import { usePageLanguage, useUiT, type UiTranslate } from "../lib/messages.ts";
import { canonicalState, formatCount, StateLabel, stateMarkClass, STATE_ORDER, stateWord, type StateName } from "../surfaces/state.tsx";

/**
 * One segment of a {@link ProgressStack}: how many pieces of work are in a state.
 */
export interface ProgressSegment {
  /** The state. */
  readonly state: StateName;
  /** How many pieces of work are in it; zero and negative counts are left out. */
  readonly count: number;
}

/**
 * The properties of {@link ProgressStack}.
 */
export interface ProgressStackProps {
  /** The counts by state, in any order; a state listed twice counts twice, and `MISSING` and `missing` are one state. */
  readonly segments: readonly ProgressSegment[];
  /**
   * The whole the segments are part of. When it is larger than their sum, the rest of the bar stays empty.
   *
   * @defaultValue the sum of the segments
   */
  readonly total?: number;
  /**
   * What the bar is about, already translated, such as a language or a document; it leads the bar's accessible name.
   *
   * @defaultValue nothing, the name is the summary alone
   */
  readonly label?: string;
  /**
   * Shows the states below the bar as their icons, words and counts, the most urgent first.
   *
   * @defaultValue false
   */
  readonly legend?: boolean;
  /**
   * Whether the bar is for the eye only, because words next to it already say the same: it is then hidden from
   * assistive technology and has no tooltip, so it can sit inside a button or link without a second name.
   *
   * @defaultValue false
   */
  readonly decorative?: boolean;
  /** Extra classes for the outer element, for example a width. */
  readonly className?: string;
}

/**
 * The order of the segments along the bar: finished work from the start, then work under way, then what needs
 * attention, and what is still missing at the end. The same everywhere, so bars side by side compare.
 */
const BAR_ORDER: readonly StateName[] = ["approved", "done", "review", "IN_PROGRESS", "draft", "ATTENTION", "outdated", "problem", "missing"];

/**
 * The kit's class that hatches drafts, so that they differ from reviews by more than a hue: stripes of the progress
 * mark over a lighter mix of it, defined in the kit's component stylesheet.
 */
const HATCHED = "state-hatched";

/** How tall each kind of bar is: 8 px, or 4 px for the small one. */
const HEIGHT = { stack: "h-2", mini: "h-1" } as const;

/**
 * Adds up the segments by state.
 *
 * @param segments - the segments
 * @returns the positive count of each state that has one
 */
function countsOf(segments: readonly ProgressSegment[]): Map<StateName, number> {
  const counts = new Map<StateName, number>();
  for (const segment of segments) {
    if (Number.isFinite(segment.count) && segment.count > 0) {
      const state = canonicalState(segment.state);
      counts.set(state, (counts.get(state) ?? 0) + segment.count);
    }
  }
  return counts;
}

/**
 * Says in words what a bar shows: the whole, then each state with its count, the most urgent first.
 *
 * @param t - the kit's translate function
 * @param language - the page's language
 * @param counts - the counts by state
 * @param total - the whole
 * @returns the summary
 */
function summarize(t: UiTranslate, language: string, counts: Map<StateName, number>, total: number): string {
  if (total <= 0) {
    return t("progressEmpty");
  }
  const parts = STATE_ORDER.filter((state) => counts.has(state)).map((state) =>
    t("stateCount", { state: stateWord(t, state), count: formatCount(counts.get(state) ?? 0, language) }),
  );
  let list: string;
  try {
    list = new Intl.ListFormat(language, { type: "conjunction" }).format(parts);
  } catch {
    list = parts.join(", ");
  }
  return t("progressSummary", { total: formatCount(total, language), parts: list });
}

/**
 * The bar itself, in either height.
 *
 * @param props - the bar's properties and its height
 * @returns the bar, with its legend when asked for
 */
function Bar({ segments, total, label, legend = false, decorative = false, className, height }: ProgressStackProps & { readonly height: keyof typeof HEIGHT }): ReactElement {
  const t = useUiT();
  const language = usePageLanguage();
  const counts = countsOf(segments);
  const sum = [...counts.values()].reduce((all, count) => all + count, 0);
  const whole = Math.max(sum, total !== undefined && Number.isFinite(total) ? total : 0);
  const summary = summarize(t, language, counts, whole);
  const rest = whole - sum;
  return (
    <div className={cn("flex min-w-0 flex-col gap-1.5", className)} aria-hidden={decorative ? true : undefined}>
      <div
        role={decorative ? undefined : "img"}
        aria-label={decorative ? undefined : label === undefined ? summary : `${label}: ${summary}`}
        title={decorative ? undefined : summary}
        className={cn("flex w-full gap-0.5 overflow-hidden rounded-full forced-color-adjust-none", HEIGHT[height])}
      >
        {BAR_ORDER.filter((state) => counts.has(state)).map((state) => (
          <span
            key={state}
            data-state={state}
            className={cn(
              "min-w-[3px] transition-[flex-grow] duration-300 motion-reduce:transition-none",
              stateMarkClass(state),
              (state === "draft" || state === "IN_PROGRESS") && HATCHED,
            )}
            style={{ flex: `${counts.get(state) ?? 0} 1 0` }}
          />
        ))}
        {rest > 0 || whole === 0 ? (
          <span data-state="rest" className="bg-border forced-colors:bg-[GrayText]" style={{ flex: `${whole === 0 ? 1 : rest} 1 0` }} />
        ) : null}
      </div>
      {legend && counts.size > 0 ? (
        <ul aria-hidden className="flex flex-wrap gap-x-3 gap-y-1">
          {STATE_ORDER.filter((state) => counts.has(state)).map((state) => (
            <li key={state} className="min-w-0">
              <StateLabel state={state} count={counts.get(state) ?? 0} />
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}

/**
 * One stacked bar that shows how much of a piece of work is in each state: the honest summary of a language, a
 * document or a project.
 *
 * @remarks
 * The segments always run in the same order, finished work from the start (approved, done), then work under way
 * (review, in progress, draft), then what needs attention (needs attention, outdated, problem) and what is missing at
 * the end, so bars side by side
 * compare at a glance. Drafts are hatched, so they differ from reviews by more than a hue. Every segment that has a
 * count stays at least 3 px wide. The bar is one image for assistive technology, named by `label` and a summary in
 * words ("Ground: 212 in all: Missing: 12, In progress: 3, and Done: 197"), which is also its tooltip; with `legend`, the
 * states are written out below it with their icons, words and counts.
 *
 * Show one bar per part of the work, such as a language, a layer or a chapter, rather than an average: an average hides
 * the part that blocks a release.
 *
 * @example
 * ```tsx
 * <ProgressStack
 *   label={layer.name}
 *   segments={[{ state: "DONE", count: 197 }, { state: "IN_PROGRESS", count: 3 }, { state: "MISSING", count: 12 }]}
 *   legend
 * />
 * ```
 *
 * @param props - the counts by state, the whole, the name and whether to show the legend
 * @returns the bar
 */
export function ProgressStack(props: ProgressStackProps): ReactElement {
  return <Bar {...props} height="stack" />;
}

/**
 * The properties of {@link ProgressMini}: those of {@link ProgressStack} without the legend.
 */
export type ProgressMiniProps = Omit<ProgressStackProps, "legend">;

/**
 * A small stacked bar, 4 px high, for tight places such as a tooltip, a tab or a row of a list.
 *
 * @remarks
 * The same bar as {@link ProgressStack}, in the same order, with the same hatching and the same accessible summary,
 * but never with a legend. Give it a width with `className`.
 *
 * @example
 * ```tsx
 * <ProgressMini className="w-24" label={document.name} segments={breakdown} />
 * ```
 *
 * @param props - the counts by state, the whole and the name
 * @returns the bar
 */
export function ProgressMini(props: ProgressMiniProps): ReactElement {
  return <Bar {...props} legend={false} height="mini" />;
}
