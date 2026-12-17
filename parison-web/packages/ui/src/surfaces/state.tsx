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
 * The state vocabulary: how a piece of work shows what it needs, always as an icon, a word and a color together.
 *
 * @packageDocumentation
 */

import type { ProgressState } from "@parison/module-sdk";
import { BadgeCheck, CircleCheck, CircleDashed, CircleDotDashed, Eye, History, OctagonX, PencilLine, TriangleAlert, type LucideIcon } from "lucide-react";
import type { ReactElement, ReactNode } from "react";

import { TYPE } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { usePageLanguage, useUiT, type UiKey, type UiTranslate } from "../lib/messages.ts";

/**
 * A common sub-state of a piece of work: a preset next to the five generic states of {@link ProgressState}, for
 * modules whose work moves through a drafting and checking cycle.
 *
 * @remarks
 * - `missing`: nothing exists yet.
 * - `draft`: started, not yet confirmed.
 * - `review`: confirmed, waiting for someone to check it.
 * - `outdated`: what it was made against has changed since.
 * - `problem`: something is wrong that keeps it from being finished.
 * - `done`: finished.
 * - `approved`: finished and checked by a reviewer; a kind of done with its own mark.
 *
 * Each piece of work has exactly one state, so counts by state add up to the whole. The seven names are presets, not
 * the vocabulary: every component accepts a {@link StateName}, which also admits the generic {@link ProgressState},
 * and a module that names its work differently passes its own word as `label`.
 */
export type WorkState = "missing" | "draft" | "review" | "outdated" | "problem" | "done" | "approved";

/**
 * Anything the kit can show as a state: one of the seven {@link WorkState} presets, or one of the five generic
 * {@link ProgressState} values that a module reports to the server.
 *
 * @remarks
 * `MISSING`, `PROBLEM` and `DONE` look and read exactly like `missing`, `problem` and `done`. `IN_PROGRESS` reads
 * "In progress" with its own icon, and `ATTENTION` reads "Needs attention" in the amber hue of `outdated`.
 */
export type StateName = WorkState | ProgressState;

/**
 * Every state the kit shows, once, the most urgent first: the order in which a summary names the open states, and the
 * order that decides which state marks a document.
 *
 * @remarks
 * The aliases `MISSING`, `PROBLEM` and `DONE` are not listed; {@link canonicalState} folds them into their presets.
 *
 * @example
 * ```ts
 * const worst = STATE_ORDER.find((state) => counts.has(state)); // the marker of a document
 * ```
 */
export const STATE_ORDER: readonly StateName[] = Object.freeze([
  "missing",
  "outdated",
  "ATTENTION",
  "problem",
  "draft",
  "review",
  "IN_PROGRESS",
  "done",
  "approved",
] as const);

/**
 * Folds a state to the one name the kit counts it under, so `MISSING` and `missing` are the same segment.
 *
 * @param state - any state
 * @returns `missing`, `problem` or `done` for their generic aliases, the state itself otherwise
 */
export function canonicalState(state: StateName): StateName {
  switch (state) {
    case "MISSING":
      return "missing";
    case "PROBLEM":
      return "problem";
    case "DONE":
      return "done";
    default:
      return state;
  }
}

/**
 * The seven {@link WorkState} presets, the most urgent first, as the kit has always listed them.
 *
 * @example
 * ```ts
 * const worst = WORK_STATES.find((state) => counts[state] > 0);
 * ```
 */
export const WORK_STATES: readonly WorkState[] = Object.freeze([
  "missing",
  "outdated",
  "problem",
  "draft",
  "review",
  "done",
  "approved",
] as const);

/** The hue family of each state: drafts, reviews and work in progress share the progress hue, done and approved the done hue. */
type Hue = "missing" | "progress" | "outdated" | "problem" | "done";

/** What makes up one state's look: its hue, its icon and the key of its word. */
interface StateLook {
  /** The hue family. */
  readonly hue: Hue;
  /** The icon. */
  readonly icon: LucideIcon;
  /** The kit string that names the state. */
  readonly word: UiKey;
}

/** The look of every state; the generic aliases look like their presets. */
const LOOKS: Readonly<Record<StateName, StateLook>> = {
  missing: { hue: "missing", icon: CircleDashed, word: "stateMissing" },
  draft: { hue: "progress", icon: PencilLine, word: "stateDraft" },
  review: { hue: "progress", icon: Eye, word: "stateReview" },
  outdated: { hue: "outdated", icon: History, word: "stateOutdated" },
  problem: { hue: "problem", icon: OctagonX, word: "stateProblem" },
  done: { hue: "done", icon: CircleCheck, word: "stateDone" },
  approved: { hue: "done", icon: BadgeCheck, word: "stateApproved" },
  MISSING: { hue: "missing", icon: CircleDashed, word: "stateMissing" },
  IN_PROGRESS: { hue: "progress", icon: CircleDotDashed, word: "stateInProgress" },
  ATTENTION: { hue: "outdated", icon: TriangleAlert, word: "stateAttention" },
  PROBLEM: { hue: "problem", icon: OctagonX, word: "stateProblem" },
  DONE: { hue: "done", icon: CircleCheck, word: "stateDone" },
};

/**
 * The text color of each hue: words and small icons, at least 4.5:1 on the glass. Written out in full so Tailwind
 * finds every class.
 */
const TEXT: Readonly<Record<Hue, string>> = {
  missing: "text-state-missing-text",
  progress: "text-state-progress-text",
  outdated: "text-state-outdated-text",
  problem: "text-state-problem-text",
  done: "text-state-done-text",
};

/** The mark color of each hue as a background: dots, bar segments and edges, at least 3:1 on the glass. */
const MARK: Readonly<Record<Hue, string>> = {
  missing: "bg-state-missing",
  progress: "bg-state-progress",
  outdated: "bg-state-outdated",
  problem: "bg-state-problem",
  done: "bg-state-done",
};

/**
 * The CSS variable of a state's mark color, for code that draws it itself, such as a chart.
 *
 * @example
 * ```ts
 * stateColor("draft"); // "var(--state-progress)"
 * ```
 *
 * @param state - the state
 * @returns the variable, as a CSS value that follows the theme
 */
export function stateColor(state: StateName): string {
  return `var(--state-${LOOKS[state].hue})`;
}

/**
 * Returns the classes of a state's mark color as a background, for the kit's own marks.
 *
 * @remarks
 * Internal to the kit.
 *
 * @param state - the state
 * @returns the background class
 */
export function stateMarkClass(state: StateName): string {
  return MARK[LOOKS[state].hue];
}

/**
 * Names a state in the kit's words.
 *
 * @param t - the kit's translate function
 * @param state - the state
 * @returns the word, translated
 */
export function stateWord(t: UiTranslate, state: StateName): string {
  return t(LOOKS[state].word);
}

/**
 * Returns the function that names a state in the page's language, such as "Missing", "Fehlt" or "未入力".
 *
 * @remarks
 * The words are the kit's generic ones: Missing, In progress, Needs attention, Problem and Done, and for the
 * presets Draft, Needs review, Outdated and Approved. A module that has a better word for its own work passes it to
 * the components as `label` instead.
 *
 * @example
 * ```tsx
 * const word = useStateWord();
 * return <option value="outdated">{word("outdated")}</option>;
 * ```
 *
 * @returns the function from a state to its word
 */
export function useStateWord(): (state: StateName) => string {
  const t = useUiT();
  return (state) => stateWord(t, state);
}

/**
 * The properties of {@link StateIcon}.
 */
export interface StateIconProps {
  /** The state. */
  readonly state: StateName;
  /**
   * The icon's accessible name, already translated. Without it the icon is decorative and hidden from assistive
   * technology, which suits an icon beside its word.
   *
   * @defaultValue decorative
   */
  readonly label?: string;
  /** Extra classes, for example a size; the icon is 14 px unless a size class says otherwise. */
  readonly className?: string;
}

/**
 * The icon of a state in the state's text color.
 *
 * @remarks
 * `circle-dashed` for missing, `pencil-line` for a draft, `eye` for review, `history` for outdated, `octagon-x` for a
 * problem, `circle-check` for done and `badge-check` for approved; `circle-dot-dashed` for work in progress and
 * `triangle-alert` for work that needs attention. The icon is never alone: put the state's word
 * beside it ({@link StateLabel} does both), or give it a `label` where the word is shown elsewhere.
 *
 * @example
 * ```tsx
 * <StateIcon state="outdated" label={t("outdatedSince", { date })} />
 * ```
 *
 * @param props - the state, the accessible name and extra classes
 * @returns the icon
 */
export function StateIcon({ state, label, className }: StateIconProps): ReactElement {
  const look = LOOKS[state];
  const Icon = look.icon;
  const classes = cn("size-3.5 shrink-0", TEXT[look.hue], className);
  return label === undefined ? (
    <Icon aria-hidden data-state={canonicalState(state)} className={classes} />
  ) : (
    <Icon role="img" aria-label={label} aria-hidden={false} data-state={canonicalState(state)} className={classes} />
  );
}

/**
 * The properties of {@link StateLabel}.
 */
export interface StateLabelProps {
  /** The state. */
  readonly state: StateName;
  /**
   * How many pieces of work are in the state, shown after the word in aligned figures.
   *
   * @defaultValue no count
   */
  readonly count?: number;
  /**
   * The word, already translated, when the module has a better one for its own work than the kit's.
   *
   * @defaultValue the kit's word for the state
   */
  readonly label?: ReactNode;
  /** Extra classes. */
  readonly className?: string;
}

/**
 * A state as its icon and its word, and a count if there is one: the way a state is shown in a list, a heading or a
 * legend.
 *
 * @remarks
 * Set in the caption size and the state's text color, with no fill: a chip never carries a wash, so the quietest
 * state, done, stays quiet. Counts are formatted for the page's language with aligned figures.
 *
 * @example
 * ```tsx
 * <StateLabel state="MISSING" count={12} label={t("unplaced")} />
 * ```
 *
 * @param props - the state, the count, the word and extra classes
 * @returns the label
 */
export function StateLabel({ state, count, label, className }: StateLabelProps): ReactElement {
  const t = useUiT();
  const language = usePageLanguage();
  const look = LOOKS[state];
  return (
    <span data-state={canonicalState(state)} className={cn("inline-flex min-w-0 items-center gap-1.5", TYPE.caption, TEXT[look.hue], className)}>
      <StateIcon state={state} />
      <span className="truncate">{label ?? stateWord(t, state)}</span>
      {count === undefined ? null : <span className="figures">{formatCount(count, language)}</span>}
    </span>
  );
}

/**
 * The properties of {@link StateMarker}.
 */
export interface StateMarkerProps {
  /** The state. */
  readonly state: StateName;
  /** How many pieces of work are in the state. */
  readonly count: number;
  /**
   * The word, already translated, when the module has a better one than the kit's; it is part of the accessible
   * name and the tooltip.
   *
   * @defaultValue the kit's word for the state
   */
  readonly label?: string;
  /**
   * Whether the marker brings the browser's own tooltip with its name. Turn it off inside a kit `Tooltip`, which
   * would otherwise show a second one.
   *
   * @defaultValue `true`
   */
  readonly nativeTitle?: boolean;
  /** Extra classes. */
  readonly className?: string;
}

/**
 * A compact mark of a state and its count, for places too narrow for the word, such as a row of the explorer.
 *
 * @remarks
 * The icon and the count in the state's text color; the word is the marker's accessible name ("Missing: 12") and its
 * native tooltip, so it is never carried by color alone. Use {@link StateLabel} wherever the word fits.
 *
 * @example
 * ```tsx
 * <StateMarker state="missing" count={12} />
 * ```
 *
 * @param props - the state, the count, the word and extra classes
 * @returns the marker
 */
export function StateMarker({ state, count, label, nativeTitle = true, className }: StateMarkerProps): ReactElement {
  const t = useUiT();
  const language = usePageLanguage();
  const look = LOOKS[state];
  const shown = formatCount(count, language);
  const name = t("stateCount", { state: label ?? stateWord(t, state), count: shown });
  return (
    <span
      role="img"
      aria-label={name}
      title={nativeTitle ? name : undefined}
      data-state={canonicalState(state)}
      className={cn("inline-flex shrink-0 items-center gap-1", TYPE.caption, TEXT[look.hue], className)}
    >
      <StateIcon state={state} />
      <span aria-hidden className="figures">
        {shown}
      </span>
    </span>
  );
}

/**
 * The properties of {@link StateEdge}.
 */
export interface StateEdgeProps {
  /** The state. */
  readonly state: StateName;
  /** Extra classes. */
  readonly className?: string;
}

/**
 * The 3 px edge at the start of a grid cell or a row that tells its state at a glance while scanning down a column.
 *
 * @remarks
 * Absolutely placed along the start edge of its parent, which must be positioned (`relative`) and square-cornered:
 * the edge belongs to cells and rows of a grid, never to a rounded box. It is decoration in the mark color, so the
 * cell itself still names its state, with a {@link StateIcon} or its accessible description. Done and approved draw no
 * edge, since done is the quietest state.
 *
 * @example
 * ```tsx
 * <div role="gridcell" className="relative ps-3">
 *   <StateEdge state="outdated" />
 *   {text}
 * </div>
 * ```
 *
 * @param props - the state and extra classes
 * @returns the edge, or nothing for done work
 */
export function StateEdge({ state, className }: StateEdgeProps): ReactElement | null {
  const kind = canonicalState(state);
  if (kind === "done" || kind === "approved") {
    return null;
  }
  return (
    <span
      aria-hidden
      data-state={canonicalState(state)}
      className={cn("pointer-events-none absolute inset-y-0 start-0 w-[3px] forced-color-adjust-none", stateMarkClass(state), className)}
    />
  );
}

/**
 * Formats a count for a language.
 *
 * @remarks
 * Internal to the kit.
 *
 * @param count - the count
 * @param language - the language tag, such as the page's
 * @returns the formatted count, or the plain number when the tag is not one `Intl` knows
 */
export function formatCount(count: number, language: string): string {
  try {
    return new Intl.NumberFormat(language).format(count);
  } catch {
    return String(count);
  }
}
