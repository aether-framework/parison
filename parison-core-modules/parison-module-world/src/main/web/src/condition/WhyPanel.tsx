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
 * "Would it hold right now?": the condition evaluated by the server at the shared clock's moment, with the reason of
 * every part in the person's language.
 *
 * @packageDocumentation
 */

import { actionRef, useAction, useLanguage } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { CircleCheck, CircleHelp, CircleSlash, LoaderCircle } from "lucide-react";
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { ConditionJson, ExplanationJson, GameTimeJson, TruthJson, VariableValueJson, WorldMoment, WorldSettingsJson } from "../api.ts";
import { messages } from "../messages.ts";
import { partsOf, rootGroup } from "../model/condition.ts";
import { clockText, dateOf, periodName, weekdayName } from "../model/time.ts";
import { localized } from "./terms.ts";

/** What the evaluate action takes. */
export interface EvaluateInput {
  /** The condition. */
  readonly condition: ConditionJson;
  /** The moment, or none to leave time tests unknown. */
  readonly time?: GameTimeJson;
  /** The flags, by id. */
  readonly flags: Readonly<Record<string, boolean>>;
  /** The variables, by id. */
  readonly variables: Readonly<Record<string, VariableValueJson>>;
  /** The situation inputs, by name. */
  readonly inputs: Readonly<Record<string, string>>;
}

/** What the evaluate action answers. */
export interface EvaluateOutput {
  /** The explanation of the answer. */
  readonly explanation: ExplanationJson;
}

/** The server's evaluate action. */
export const EVALUATE = actionRef<EvaluateInput, EvaluateOutput>("core.world.evaluate", 1);

/** The least time between two evaluations while the moment keeps changing, in milliseconds. */
const EVALUATE_EVERY = 600;

/**
 * Builds what the evaluate action takes: the moment's assumptions over the world's start values.
 *
 * @param condition - the condition
 * @param settings - the world settings
 * @param moment - the shared moment, or `null`
 * @returns the input
 */
export function evaluateInput(condition: ConditionJson, settings: WorldSettingsJson, moment: WorldMoment | null): EvaluateInput {
  const flags = Object.fromEntries(settings.flags.map((flag) => [flag.id, flag.start]));
  const variables = Object.fromEntries(settings.variables.map((variable) => [variable.id, variable.start]));
  return {
    condition,
    ...(moment === null ? {} : { time: moment.time }),
    flags: { ...flags, ...(moment?.flags ?? {}) },
    variables: { ...variables, ...(moment?.variables ?? {}) },
    inputs: moment?.inputs ?? {},
  };
}

/** The look of each answer: icon, color and the message key of its word. */
const LOOKS = {
  TRUE: { icon: CircleCheck, color: "text-accent-text", word: "condition.why.TRUE" },
  FALSE: { icon: CircleSlash, color: "text-foreground", word: "condition.why.FALSE" },
  UNKNOWN: { icon: CircleHelp, color: "text-state-outdated-text", word: "condition.why.UNKNOWN" },
} as const;

/**
 * Shows an answer as its icon, its word and its color.
 *
 * @param props - the answer
 * @returns the answer
 */
function Truth(props: { readonly truth: TruthJson; readonly strong?: boolean }): ReactElement {
  const t = messages.useT();
  const look = LOOKS[props.truth] ?? LOOKS.UNKNOWN;
  const Icon = look.icon;
  return (
    <span className={cn("inline-flex shrink-0 items-center gap-1.5", look.color, props.strong === true ? "text-ui font-semibold" : "text-ui font-medium")}>
      <Icon aria-hidden className="size-4" />
      {t(look.word)}
    </span>
  );
}

/**
 * Shows the reasons of an explanation's parts, nested as the condition is.
 *
 * @param props - the parts
 * @returns the list
 */
function Reasons(props: { readonly parts: readonly ExplanationJson[] }): ReactElement | null {
  const language = useLanguage();
  if (props.parts.length === 0) {
    return null;
  }
  return (
    <ul className="flex flex-col gap-1.5 ps-6">
      {props.parts.map((part, index) => (
        <li key={index} className="flex flex-col gap-1.5">
          <span className="flex flex-wrap items-baseline gap-x-2">
            <Truth truth={part.truth} />
            <span className="text-ui text-text-secondary">{localized(part.reason, language)}</span>
          </span>
          <Reasons parts={part.parts ?? []} />
        </li>
      ))}
    </ul>
  );
}

/** The properties of {@link WhyPanel}. */
export interface WhyPanelProps {
  /** The stored condition, or `undefined` when it cannot be read. */
  readonly condition: ConditionJson | undefined;
  /** The world settings. */
  readonly settings: WorldSettingsJson;
  /** The shared moment, or `null` without the clock. */
  readonly moment: WorldMoment | null;
}

/**
 * Asks the server whether the condition would hold at the shared moment and shows why.
 *
 * @remarks
 * The question is asked again when the condition or the moment changes, at most every 600 ms while the clock plays.
 * An answer that arrives after a newer question was asked is dropped.
 *
 * @param props - the condition, the world and the moment
 * @returns the panel
 */
export function WhyPanel(props: WhyPanelProps): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const heading = useId();
  const evaluate = useAction(EVALUATE);
  const run = useRef(evaluate.run);
  useLayoutEffect(() => {
    run.current = evaluate.run;
  });
  const [answer, setAnswer] = useState<{ readonly explanation: ExplanationJson | null; readonly error: string | null; readonly asked: string }>({ explanation: null, error: null, asked: "" });
  const input = useMemo(() => (props.condition === undefined ? null : evaluateInput(props.condition, props.settings, props.moment)), [props.condition, props.settings, props.moment]);
  const asked = input === null ? "" : JSON.stringify(input);
  const last = useRef(0);
  const sequence = useRef(0);
  useEffect(() => {
    if (input === null || partsOf(rootGroup(input.condition)).length === 0) {
      return undefined;
    }
    const wait = Math.max(0, last.current + EVALUATE_EVERY - Date.now());
    const timer = setTimeout(() => {
      last.current = Date.now();
      const mine = ++sequence.current;
      run
        .current(input)
        .then((output) => mine === sequence.current && setAnswer({ explanation: output.explanation, error: null, asked }))
        .catch((error: unknown) => mine === sequence.current && setAnswer({ explanation: null, error: error instanceof Error ? error.message : String(error), asked }));
    }, wait);
    return () => clearTimeout(timer);
  }, [input, asked]);
  if (props.condition === undefined) {
    return null;
  }
  const empty = partsOf(rootGroup(props.condition)).length === 0;
  const calendar = props.settings.calendar;
  const date = props.moment === null ? null : dateOf(calendar, props.moment.time.day);
  const shownWeekday = date === null ? undefined : calendar.weekdays[date.weekday];
  const weekday = shownWeekday === undefined ? "" : weekdayName(shownWeekday, language);
  const shownPeriod = date === null || date.period === null ? undefined : calendar.periods[date.period];
  const period = shownPeriod === undefined ? null : periodName(shownPeriod, language);
  const dateText = date === null ? "" : period === null ? t("clock.dateNoPeriod", { weekday, day: String(date.day + 1) }) : t("clock.dateWithPeriod", { weekday, period, dayOfPeriod: String(date.dayOfPeriod) });
  const explanation = answer.explanation;
  return (
    <section aria-labelledby={heading} className="flex flex-col gap-2 rounded-xl border border-border p-4">
      <h3 id={heading} className="text-ui font-semibold text-foreground">
        {t("condition.why.question")}
      </h3>
      {props.moment === null ? null : <p className="figures text-caption text-text-secondary">{t("condition.why.at", { time: clockText(props.moment.time.minute), date: dateText })}</p>}
      {empty ? (
        <p className="flex items-baseline gap-2">
          <Truth truth="TRUE" strong />
          <span className="text-ui text-text-secondary">{t("condition.why.empty")}</span>
        </p>
      ) : answer.error !== null ? (
        <p className="text-ui text-state-problem-text">{t("condition.why.failed", { message: answer.error })}</p>
      ) : explanation === null ? (
        <p className="inline-flex items-center gap-1.5 text-ui text-text-secondary">
          <LoaderCircle aria-hidden className="size-4 animate-spin motion-reduce:animate-none" />
          {t("condition.why.checking")}
        </p>
      ) : (
        <div aria-live="polite" className={cn("flex flex-col gap-1.5", answer.asked !== asked && "opacity-70")}>
          <p className="flex flex-wrap items-baseline gap-x-2">
            <Truth truth={explanation.truth} strong />
            <span className="text-ui text-text-secondary">{localized(explanation.reason, language)}</span>
          </p>
          <Reasons parts={explanation.parts ?? []} />
        </div>
      )}
    </section>
  );
}
