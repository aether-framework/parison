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
 * The editors of the world's own tests, each phrased as the question it answers, and a text box that keeps what is
 * typed until it reads as a value.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useDraft, useLanguage } from "@parison/module-sdk";
import { cn, Input, Select } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import type { SubjectJson, TermConditionJson, VariableValueJson, WorldSettingsJson } from "../api.ts";
import "../map/mapSlots.ts";
import { messages } from "../messages.ts";
import { clockText, MINUTES_PER_DAY, onGameDay, parseClock, periodName, weekdayName } from "../model/time.ts";
import { isVariableValue } from "../model/world.ts";
import type { BuiltInKind } from "./terms.ts";

/** The translate function of the module's strings. */
type T = ReturnType<typeof messages.useT>;

/** The properties of {@link DraftBox}. */
export interface DraftBoxProps<V> {
  /** The visible label. */
  readonly label: string;
  /** The stored value. */
  readonly value: V;
  /** Writes a value as text. */
  readonly format: (value: V) => string;
  /** Reads text as a value, or `null` when it is not one. */
  readonly parse: (text: string) => V | null;
  /** Tells what is wrong with a value that reads, or `null` when it may be stored. */
  readonly problem?: (value: V) => string | null;
  /** The sentence shown while the text does not read. */
  readonly unreadable: string;
  /** Stores a value. */
  readonly onCommit: (value: V) => void;
  /** Whether the box only shows. */
  readonly readOnly: boolean;
  /** Words after the box, such as "next day". */
  readonly after?: ReactNode;
  /** The box's width and font classes. */
  readonly className?: string;
  /** The input mode the on-screen keyboard offers. */
  readonly inputMode?: "numeric" | "decimal" | "text";
  /**
   * Tells whether a text is finished, so it is stored while typing; an unfinished text that reads, such as the "2" on
   * the way to "21:30", is stored only when the person leaves the box or presses Enter.
   *
   * @defaultValue every text is finished
   */
  readonly finished?: (text: string) => boolean;
}

/**
 * Tells whether a typed clock time is finished: it has its minutes, or is a bare hour of two digits.
 *
 * @param text - the typed text
 * @returns whether the text is a finished time
 */
export function finishedClock(text: string): boolean {
  return /^\s*(\d{1,2}[:.h]\d{2}|\d{3,4}|\d{2})\s*$/.test(text);
}

/**
 * A text box that stores what it reads and keeps the text the person typed: a text that is not a value yet stays in
 * the box, with a sentence that says what is wrong, until it reads or the stored value changes from elsewhere. A text
 * that differs from the stored value counts as unsaved; when the page goes away or the box goes, a finished text that
 * reads is stored, and any other stays a draft.
 *
 * @typeParam V - the value
 * @param props - the label, the value and how it reads
 * @returns the box
 */
export function DraftBox<V>(props: DraftBoxProps<V>): ReactElement {
  const id = useId();
  const [draft, setDraft] = useState<{ readonly text: string; readonly for: V }>(() => ({ text: props.format(props.value), for: props.value }));
  let text = draft.text;
  if (!Object.is(draft.for, props.value)) {
    const read = props.parse(draft.text);
    if (read === null || props.format(read) !== props.format(props.value)) {
      text = props.format(props.value);
    }
    setDraft({ text, for: props.value });
  }
  const read = props.parse(text);
  const message = read === null ? props.unreadable : (props.problem?.(read) ?? null);
  const store = (next: string): void => {
    const value = props.parse(next);
    if (value !== null && (props.problem?.(value) ?? null) === null && props.format(value) !== props.format(props.value)) {
      props.onCommit(value);
    }
  };
  // Typing that reads as another value than the stored one is the person's: never shown as saved, and stored when the page goes
  // away or the box goes, but only when it is finished and reads, since nobody pressed Enter or left the box.
  useDraft(
    `draftBox:${id}`,
    text === props.format(props.value) || (read !== null && message === null && props.format(read) === props.format(props.value))
      ? null
      : {
          flush: () => {
            const value = props.parse(text);
            if (value === null || (props.problem?.(value) ?? null) !== null || !(props.finished?.(text) ?? true)) {
              return false;
            }
            if (props.format(value) !== props.format(props.value)) {
              props.onCommit(value);
            }
            return true;
          },
        },
  );
  const change = (next: string): void => {
    setDraft({ text: next, for: props.value });
    if (props.finished?.(next) ?? true) {
      store(next);
    }
  };
  return (
    <span className="inline-flex flex-col gap-1">
      <span className="inline-flex items-center gap-2">
        <label htmlFor={id} className="text-ui text-text-secondary">
          {props.label}
        </label>
        <Input
          id={id}
          value={text}
          inputMode={props.inputMode}
          readOnly={props.readOnly}
          aria-invalid={message === null ? undefined : true}
          aria-describedby={message === null ? undefined : `${id}-problem`}
          className={cn("figures w-20", props.className)}
          onChange={(event) => change(event.target.value)}
          onBlur={() => store(text)}
          onKeyDown={(event) => {
            if (event.key === "Enter") {
              store(text);
            }
          }}
        />
        {props.after}
      </span>
      {message === null ? null : (
        <span id={`${id}-problem`} className="text-caption text-state-problem-text">
          {message}
        </span>
      )}
    </span>
  );
}

/** The properties of every editor of a built-in test. */
export interface TermEditorProps {
  /** The test. */
  readonly term: TermConditionJson;
  /** Stores the changed test. */
  readonly onChange: (term: TermConditionJson) => void;
  /** The world settings. */
  readonly settings: WorldSettingsJson;
  /** The world document's id, or `null` when there is none. */
  readonly worldId: string | null;
  /** Whether the editor only shows. */
  readonly readOnly: boolean;
  /** The subjects a place test may ask about. */
  readonly subjects: readonly ("this" | "here" | "player")[];
}

/**
 * Returns a test's parameters as an object.
 *
 * @param term - the test
 * @returns its parameters
 */
function paramsOf(term: TermConditionJson): Readonly<Record<string, unknown>> {
  return term.params ?? {};
}

/**
 * Returns the test with changed parameters.
 *
 * @param term - the test
 * @param changes - the parameters to set
 * @returns the changed test
 */
function withParams(term: TermConditionJson, changes: Readonly<Record<string, unknown>>): TermConditionJson {
  return { ...term, params: { ...paramsOf(term), ...changes } };
}

/**
 * Edits "At which times?": from and until, in the world's day.
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function TimeEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const window = props.settings.calendar.day;
  const params = paramsOf(props.term);
  const from = typeof params.from === "number" ? params.from : window.start;
  const to = typeof params.to === "number" ? params.to : window.end;
  const nextDay = (minute: number): ReactNode => (minute >= MINUTES_PER_DAY ? <span className="text-caption text-text-secondary">{t("condition.time.nextDay")}</span> : null);
  const readEnd = (text: string): number | null => {
    const clock = parseClock(text);
    if (clock === null) {
      return null;
    }
    return clock === window.end % MINUTES_PER_DAY ? window.end : onGameDay(window, clock);
  };
  const readStart = (text: string): number | null => {
    const clock = parseClock(text);
    return clock === null ? null : onGameDay(window, clock);
  };
  return (
    <span className="flex flex-wrap items-start gap-x-3 gap-y-2">
      <DraftBox
        label={t("condition.time.from")}
        value={from}
        format={clockText}
        parse={readStart}
        finished={finishedClock}
        problem={(value) => (value === to ? t("condition.time.same") : null)}
        unreadable={t("settings.day.badTime")}
        onCommit={(value) => props.onChange(withParams(props.term, { from: value, to }))}
        readOnly={props.readOnly}
        inputMode="numeric"
        after={nextDay(from)}
      />
      <DraftBox
        label={t("condition.time.to")}
        value={to}
        format={clockText}
        parse={readEnd}
        finished={finishedClock}
        problem={(value) => (value === from ? t("condition.time.same") : null)}
        unreadable={t("settings.day.badTime")}
        onCommit={(value) => props.onChange(withParams(props.term, { from, to: value }))}
        readOnly={props.readOnly}
        inputMode="numeric"
        after={nextDay(to)}
      />
    </span>
  );
}

/** The properties of {@link ChoiceChips}. */
export interface ChoiceChipsProps {
  /** The group's name for assistive technology. */
  readonly label: string;
  /** The choices, by key, with their names. */
  readonly options: readonly { readonly key: string; readonly name: string }[];
  /** The chosen keys. */
  readonly chosen: readonly string[];
  /** Stores the chosen keys. */
  readonly onChange: (chosen: readonly string[]) => void;
  /** Whether the chips only show. */
  readonly readOnly: boolean;
}

/**
 * A row of toggles, one per choice; a chosen key the world no longer has stays, marked, until it is switched off.
 *
 * @param props - the choices and the chosen keys
 * @returns the toggles
 */
export function ChoiceChips(props: ChoiceChipsProps): ReactElement {
  const t = messages.useT();
  const known = new Set(props.options.map((option) => option.key));
  const gone = props.chosen.filter((key) => !known.has(key));
  const chip = (key: string, name: ReactNode, on: boolean, missing: boolean): ReactElement => (
    <button
      key={key}
      type="button"
      aria-pressed={on}
      disabled={props.readOnly}
      onClick={() => props.onChange(on ? props.chosen.filter((each) => each !== key) : [...props.chosen, key])}
      className={cn(
        "inline-flex h-8 items-center rounded-full border px-3 text-ui transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring disabled:opacity-60",
        on ? "border-accent bg-accent/10 text-accent-text" : "border-border text-foreground hover:bg-glass-hover",
        missing && "border-dashed",
      )}
    >
      {name}
    </button>
  );
  return (
    <span className="flex flex-col gap-1">
      <span role="group" aria-label={props.label} className="flex flex-wrap gap-1.5">
        {props.options.map((option) => chip(option.key, option.name, props.chosen.includes(option.key), false))}
        {gone.map((key) => chip(key, <>{key} · {t("condition.pick.missing")}</>, true, true))}
      </span>
      {props.chosen.length === 0 ? <span className="text-caption text-text-secondary">{t("condition.pick.none")}</span> : null}
    </span>
  );
}

/**
 * Returns the strings of a parameter that holds a list of keys.
 *
 * @param value - the stored value
 * @returns the keys
 */
function keysIn(value: unknown): readonly string[] {
  return Array.isArray(value) ? value.filter((each): each is string => typeof each === "string") : [];
}

/**
 * Edits "On which days?".
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function WeekdayEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  return (
    <ChoiceChips
      label={t("condition.term.weekdayQuestion")}
      options={props.settings.calendar.weekdays.map((each) => ({ key: each.key, name: weekdayName(each, language) }))}
      chosen={keysIn(paramsOf(props.term).weekdays)}
      onChange={(weekdays) => props.onChange(withParams(props.term, { weekdays }))}
      readOnly={props.readOnly}
    />
  );
}

/**
 * Edits "In which seasons or months?".
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function PeriodEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  if (props.settings.calendar.periods.length === 0 && keysIn(paramsOf(props.term).periods).length === 0) {
    return <span className="text-ui text-text-secondary">{t("condition.pick.noPeriods")}</span>;
  }
  return (
    <ChoiceChips
      label={t("condition.term.periodQuestion")}
      options={props.settings.calendar.periods.map((each) => ({ key: each.key, name: periodName(each, language) }))}
      chosen={keysIn(paramsOf(props.term).periods)}
      onChange={(periods) => props.onChange(withParams(props.term, { periods }))}
      readOnly={props.readOnly}
    />
  );
}

/**
 * Reads a whole day number of at least 1.
 *
 * @param text - the text
 * @returns the number, or `null`
 */
function readDay(text: string): number | null {
  const trimmed = text.trim();
  if (!/^\d{1,4}$/.test(trimmed)) {
    return null;
  }
  const day = Number(trimmed);
  return day >= 1 ? day : null;
}

/**
 * Edits "On which days of it?": from day and to day of the season or month.
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function PeriodDayEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const params = paramsOf(props.term);
  const from = typeof params.from === "number" ? params.from : 1;
  const to = typeof params.to === "number" ? params.to : from;
  return (
    <span className="flex flex-wrap items-start gap-x-3 gap-y-2">
      <DraftBox
        label={t("condition.days.from")}
        value={from}
        format={String}
        parse={readDay}
        problem={(value) => (value > to ? t("condition.days.bad") : null)}
        unreadable={t("condition.days.bad")}
        onCommit={(value) => props.onChange(withParams(props.term, { from: value, to }))}
        readOnly={props.readOnly}
        inputMode="numeric"
        className="w-16"
      />
      <DraftBox
        label={t("condition.days.to")}
        value={to}
        format={String}
        parse={readDay}
        problem={(value) => (value < from ? t("condition.days.bad") : null)}
        unreadable={t("condition.days.bad")}
        onCommit={(value) => props.onChange(withParams(props.term, { from, to: value }))}
        readOnly={props.readOnly}
        inputMode="numeric"
        className="w-16"
      />
    </span>
  );
}

/**
 * Returns the id a reference parameter points at, such as the flag of `{ world, flag }`.
 *
 * @param value - the stored reference
 * @param key - the key of the id
 * @returns the id, or `""`
 */
export function refId(value: unknown, key: string): string {
  if (typeof value !== "object" || value === null) {
    return "";
  }
  const id = (value as Record<string, unknown>)[key];
  return typeof id === "string" ? id : "";
}

/**
 * Names a declaration for people: its description, else its name in code.
 *
 * @param declaration - the flag or variable
 * @returns the name
 */
export function nameOf(declaration: { readonly key: string; readonly description: string }): string {
  return declaration.description.trim() === "" ? declaration.key : declaration.description;
}

/**
 * Edits "Which flag?".
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function FlagEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const chosen = refId(paramsOf(props.term).flag, "flag");
  if (props.settings.flags.length === 0 && chosen === "") {
    return <span className="text-ui text-text-secondary">{t("condition.pick.noFlags")}</span>;
  }
  const options = props.settings.flags.map((flag) => ({ value: flag.id, label: nameOf(flag), secondary: flag.description.trim() === "" ? undefined : { text: flag.key } }));
  const known = props.settings.flags.some((flag) => flag.id === chosen);
  return (
    <Select
      aria-label={t("condition.term.flagQuestion")}
      value={chosen}
      placeholder={t("condition.pick.flag")}
      disabled={props.readOnly || props.worldId === null}
      options={known || chosen === "" ? options : [...options, { value: chosen, label: t("condition.pick.missing") }]}
      onValueChange={(flag) => props.worldId !== null && props.onChange(withParams(props.term, { flag: { world: { document: props.worldId }, flag } }))}
      className="w-64"
    />
  );
}

/** The comparisons of a variable test, as stored. */
const COMPARISONS = ["equals", "not-equals", "less", "at-most", "greater", "at-least"] as const;

/** The message keys of the comparisons. */
const COMPARISON_WORDS = {
  equals: "condition.compare.equals",
  "not-equals": "condition.compare.notEquals",
  less: "condition.compare.less",
  "at-most": "condition.compare.atMost",
  greater: "condition.compare.greater",
  "at-least": "condition.compare.atLeast",
} as const;

/**
 * Writes a variable value as text.
 *
 * @param value - the value
 * @returns the text
 */
export function valueText(value: VariableValueJson): string {
  if ("integer" in value) {
    return String(value.integer);
  }
  return "decimal" in value ? String(value.decimal) : value.text;
}

/**
 * Returns a reader of typed text as a value of a variable type.
 *
 * @param type - the variable's type
 * @returns the reader
 */
export function valueReader(type: "INTEGER" | "DECIMAL" | "TEXT"): (text: string) => VariableValueJson | null {
  switch (type) {
    case "INTEGER":
      return (text) => (/^-?\d{1,15}$/.test(text.trim()) ? { integer: Number(text.trim()) } : null);
    case "DECIMAL":
      return (text) => {
        const trimmed = text.trim().replace(",", ".");
        const number = Number(trimmed);
        return trimmed === "" || !Number.isFinite(number) ? null : { decimal: number };
      };
    case "TEXT":
      return (text) => ({ text });
  }
}

/**
 * Edits "Which variable?": the variable, how it compares and the value.
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function VariableEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const params = paramsOf(props.term);
  const chosen = refId(params.variable, "variable");
  const variable = props.settings.variables.find((each) => each.id === chosen);
  if (props.settings.variables.length === 0 && chosen === "") {
    return <span className="text-ui text-text-secondary">{t("condition.pick.noVariables")}</span>;
  }
  const comparison = typeof params.comparison === "string" ? params.comparison : "equals";
  const allowed = variable?.type === "TEXT" ? COMPARISONS.slice(0, 2) : COMPARISONS;
  const options = props.settings.variables.map((each) => ({ value: each.id, label: nameOf(each) }));
  const value = isVariableValue(params.value) ? params.value : (variable?.start ?? null);
  return (
    <span className="flex flex-wrap items-start gap-2">
      <Select
        aria-label={t("condition.term.variableQuestion")}
        value={chosen}
        placeholder={t("condition.pick.variable")}
        disabled={props.readOnly || props.worldId === null}
        options={variable !== undefined || chosen === "" ? options : [...options, { value: chosen, label: t("condition.pick.missing") }]}
        onValueChange={(id) => {
          const next = props.settings.variables.find((each) => each.id === id);
          if (next !== undefined && props.worldId !== null) {
            props.onChange(withParams(props.term, { variable: { world: { document: props.worldId }, variable: id }, comparison: next.type === "TEXT" && !["equals", "not-equals"].includes(comparison) ? "equals" : comparison, value: next.start }));
          }
        }}
        className="w-56"
      />
      <Select
        aria-label={t("condition.compare.label")}
        value={comparison}
        disabled={props.readOnly}
        options={allowed.map((each) => ({ value: each, label: t(COMPARISON_WORDS[each]) }))}
        onValueChange={(next) => props.onChange(withParams(props.term, { comparison: next }))}
        className="w-40"
      />
      {variable === undefined || value === null ? null : (
        <DraftBox
          key={variable.type}
          label={t("condition.compare.value")}
          value={value}
          format={valueText}
          parse={valueReader(variable.type)}
          unreadable={t(variable.type === "INTEGER" ? "settings.memory.badWhole" : "settings.memory.badNumber")}
          onCommit={(next) => props.onChange(withParams(props.term, { value: next }))}
          readOnly={props.readOnly}
          inputMode={variable.type === "TEXT" ? "text" : variable.type === "INTEGER" ? "numeric" : "decimal"}
          className={variable.type === "TEXT" ? "w-48" : "w-28"}
        />
      )}
    </span>
  );
}

/**
 * Edits "Who is where?": the subject and the place on a map, picked with the Map module's place field.
 *
 * @param props - the test and where to store it
 * @returns the editor
 */
function AtEditor(props: TermEditorProps): ReactElement {
  const t = messages.useT();
  const params = paramsOf(props.term);
  const location = params.location;
  const value =
    typeof location === "object" && location !== null && typeof refId((location as Record<string, unknown>).map, "document") === "string" && typeof (location as Record<string, unknown>).object === "string"
      ? (location as { readonly map: { readonly document: string }; readonly object: string })
      : null;
  return (
    <span className="flex flex-wrap items-center gap-2">
      <SubjectPicker subject={props.term.subject} subjects={props.subjects} readOnly={props.readOnly} onChange={(subject) => props.onChange({ ...props.term, subject })} />
      <span className="text-ui text-text-secondary">{t("condition.subject.isAt")}</span>
      <ProvidedOutlet
        slot="core.map/location-field@1"
        props={{
          value,
          label: t("fields.place"),
          disabled: props.readOnly,
          onChange: (next) => props.onChange(next === null ? { term: props.term.term, subject: props.term.subject } : withParams(props.term, { location: next })),
        }}
        absent={<span className="text-ui text-text-secondary">{t("fields.needsMap")}</span>}
      />
    </span>
  );
}

/** The properties of {@link SubjectPicker}. */
export interface SubjectPickerProps {
  /** The subject. */
  readonly subject: SubjectJson;
  /** The subjects the embedding editor offers. */
  readonly subjects: readonly ("this" | "here" | "player")[];
  /** Whether the picker only shows. */
  readonly readOnly: boolean;
  /** Stores the subject. */
  readonly onChange: (subject: SubjectJson) => void;
}

/**
 * Picks whom a test asks about; a named character stays as it is stored.
 *
 * @param props - the subject and the offered ones
 * @returns the picker
 */
export function SubjectPicker(props: SubjectPickerProps): ReactElement {
  const t = messages.useT();
  const value = typeof props.subject === "string" ? props.subject : "named";
  const offered: readonly string[] = props.subjects.includes(value as "this") || value === "named" ? props.subjects : [...props.subjects, value];
  const options = offered.map((subject) => ({ value: subject, label: t(`condition.subject.${subject as "this" | "here" | "player"}`) }));
  return (
    <Select
      aria-label={t("condition.subject.label")}
      value={value}
      disabled={props.readOnly}
      options={value === "named" ? [...options, { value: "named", label: t("condition.subject.named") }] : options}
      onValueChange={(next) => next !== "named" && props.onChange(next as "this" | "here" | "player")}
      className="w-44"
    />
  );
}

/** The editors of the built-in tests, by kind. */
export const TERM_EDITORS: Readonly<Record<BuiltInKind, (props: TermEditorProps) => ReactElement>> = {
  time: TimeEditor,
  weekday: WeekdayEditor,
  period: PeriodEditor,
  periodDay: PeriodDayEditor,
  flag: FlagEditor,
  variable: VariableEditor,
  at: AtEditor,
};

/**
 * Names a built-in test as the picker and its row do.
 *
 * @param kind - the kind
 * @param settings - the world settings, for seasons or months
 * @param t - the module's strings
 * @returns the name
 */
export function termTitle(kind: BuiltInKind, settings: WorldSettingsJson, t: T): string {
  const months = settings.calendar.periodKind === "MONTHS";
  switch (kind) {
    case "time":
      return t("condition.term.time");
    case "weekday":
      return t("condition.term.weekday");
    case "period":
      return t(months ? "condition.term.month" : "condition.term.season");
    case "periodDay":
      return t(months ? "condition.term.monthDay" : "condition.term.seasonDay");
    case "flag":
      return t("condition.term.flag");
    case "variable":
      return t("condition.term.variable");
    case "at":
      return t("condition.term.at");
  }
}
