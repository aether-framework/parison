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
 * The world settings view: the calendar, what the game remembers, the map variants that follow the world, and a clock
 * to try it, each under the question it answers.
 *
 * @packageDocumentation
 */

import { stableId, useConfirm, useDescribedContributions, useDocument, useLanguage, type DocumentHandle, type KeptEntry } from "@parison/module-sdk";
import { Button, Checkbox, IconButton, KeptEntries, Select, cn } from "@parison/ui";
import { Plus, Trash2 } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import type { CalendarJson, LocalizedTextJson, VariableValueJson, VariantBindingJson, WorldSettingsJson } from "../api.ts";
import { TimeControl } from "../clock/TimeControl.tsx";
import { DraftBox, finishedClock, nameOf, valueReader, valueText } from "../condition/TermEditors.tsx";
import { localized } from "../condition/terms.ts";
import { messages } from "../messages.ts";
import { clockText, dayWindowProblem, DECLARATION_KEY, MINUTES_PER_DAY, parseClock, periodName, weekdayName } from "../model/time.ts";
import { applyPreset, readSettings, WORLD } from "../model/world.ts";
import {
  addBinding,
  addPeriod,
  addWeekday,
  changeDay,
  changeFlag,
  changePeriod,
  changeVariable,
  choosePeriodKind,
  followBinding,
  isKeyTaken,
  newKey,
  removeBinding,
  removePeriod,
  removeWeekday,
  renameBinding,
  renameWeekday,
} from "./edits.ts";

/** A calendar another module offers at `core.world/calendar-presets@1`. */
interface DescribedPreset {
  /** Its name within its module. */
  readonly name: string;
  /** Its title. */
  readonly title: LocalizedTextJson;
  /** The calendar, its clock rate included. */
  readonly calendar: CalendarJson;
  /** The variant bindings applying the preset adds where the project binds the dimension not yet. */
  readonly bindings?: readonly VariantBindingJson[];
}

/** The module's strings. */
type T = ReturnType<typeof messages.useT>;

/** Changes the settings under a label for the history. */
type Edit = (label: string, update: (settings: WorldSettingsJson) => WorldSettingsJson, coalesce?: string) => void;

/**
 * Makes an {@link Edit} of a way to change the document; content this view cannot read is never changed.
 *
 * @param change - changes the document, or what the person keeps of an entry someone else deleted
 * @returns the edit
 */
function editOf(change: KeptEntry<unknown, object>["change"]): Edit {
  return (label, update, coalesce) => {
    change(
      (current) => {
        const read = readSettings(current);
        return read === null ? current : update(read);
      },
      coalesce === undefined ? { label } : { label, coalesce },
    );
  };
}

/** What every section takes. */
interface SectionProps {
  /** The document of the settings, for the lists whose entries are kept while someone else deletes them. */
  readonly document: DocumentHandle<unknown>;
  /** The settings as stored. */
  readonly settings: WorldSettingsJson;
  /** Changes them. */
  readonly edit: Edit;
  /** Whether they can only be read. */
  readonly readOnly: boolean;
}

/** A dimension name of map variants. */
const DIMENSION = /^[A-Za-z][A-Za-z0-9_-]{0,63}$/;

/**
 * A section under its question.
 *
 * @param props - the question, an optional hint and the content
 * @returns the section
 */
function Section(props: { readonly question: string; readonly hint?: string; readonly children: ReactNode }): ReactElement {
  const heading = useId();
  return (
    <section aria-labelledby={heading} className="flex flex-col gap-3 border-t border-border pt-6">
      <h2 id={heading} className="text-heading text-foreground">
        {props.question}
      </h2>
      {props.hint === undefined ? null : <p className="max-w-prose text-ui text-text-secondary">{props.hint}</p>}
      {props.children}
    </section>
  );
}

/**
 * "Start from a known calendar?": the calendars modules offer, each replacing the day, week and year after a confirm.
 *
 * @param props - the section
 * @returns the section
 */
function Presets(props: SectionProps): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const confirm = useConfirm();
  const presets = useDescribedContributions<DescribedPreset>("core.world/calendar-presets@1");
  if (presets.status !== "ready" || presets.items.length === 0) {
    return null;
  }
  const current = JSON.stringify(props.settings.calendar);
  return (
    <Section question={t("settings.preset.question")}>
      <ul className="flex flex-wrap gap-2">
        {presets.items.map((item) => {
          const name = localized(item.data.title, language);
          const inUse = JSON.stringify(item.data.calendar) === current;
          return (
            <li key={`${item.contributor}/${item.data.name}`}>
              <Button
                type="button"
                variant={inUse ? "secondary" : "tertiary"}
                size="sm"
                aria-pressed={inUse}
                disabled={props.readOnly || inUse}
                onClick={() => {
                  void confirm({ title: t("settings.preset.confirmTitle", { name }), description: t("settings.preset.confirmBody"), confirmLabel: t("settings.preset.confirm") }).then(
                    (yes) => yes && props.edit(t("settings.preset.use"), (settings) => applyPreset(settings, item.data)),
                  );
                }}
              >
                {name}
                {inUse ? <span className="text-caption text-text-secondary">· {t("settings.preset.current")}</span> : null}
              </Button>
            </li>
          );
        })}
      </ul>
    </Section>
  );
}

/**
 * Reads the end of the day: a clock time at or before the start means the next morning.
 *
 * @param start - the day's start
 * @returns the reader
 */
function endReader(start: number): (text: string) => number | null {
  return (text) => {
    const minute = parseClock(text);
    return minute === null ? null : minute <= start ? minute + MINUTES_PER_DAY : minute;
  };
}

/**
 * "When is it day?": the day's start and end.
 *
 * @param props - the section
 * @returns the section
 */
function DayWindow(props: SectionProps): ReactElement {
  const t = messages.useT();
  const window = props.settings.calendar.day;
  const set = (change: Partial<CalendarJson["day"]>): void => props.edit(t("settings.day.question"), (settings) => changeDay(settings, change), "day");
  return (
    <Section question={t("settings.day.question")} hint={t("settings.day.hint")}>
      <div className="flex flex-wrap items-start gap-6">
        <DraftBox
          label={t("settings.day.starts")}
          value={window.start}
          format={clockText}
          parse={parseClock}
          finished={finishedClock}
          problem={(start) => (dayWindowProblem({ start, end: window.end }) === null ? null : t("settings.day.badEnd"))}
          unreadable={t("settings.day.badTime")}
          onCommit={(start) => set({ start })}
          readOnly={props.readOnly}
          inputMode="numeric"
        />
        <DraftBox
          label={t("settings.day.ends")}
          value={window.end}
          format={(end) => clockText(end % MINUTES_PER_DAY)}
          parse={endReader(window.start)}
          finished={finishedClock}
          problem={(end) => (dayWindowProblem({ start: window.start, end }) === null ? null : t("settings.day.badEnd"))}
          unreadable={t("settings.day.badTime")}
          onCommit={(end) => set({ end })}
          readOnly={props.readOnly}
          inputMode="numeric"
          after={window.end > MINUTES_PER_DAY ? <span className="text-caption text-text-secondary">{t("settings.day.nextMorning", { time: clockText(window.end) })}</span> : undefined}
        />
      </div>
    </Section>
  );
}

/**
 * Reads a name that is not blank.
 *
 * @param text - the typed text
 * @returns the name, or `null` when blank
 */
function readName(text: string): string | null {
  return text.trim() === "" ? null : text;
}

/**
 * "Which days does a week have?": the weekdays in order. A day that keeps its stock name reads in the person's
 * language; only a name the person types is stored.
 *
 * @param props - the section
 * @returns the section
 */
function Week(props: SectionProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const days = props.settings.calendar.weekdays;
  const confirm = useConfirm();
  const label = t("settings.week.question");
  const remove = (edit: Edit, key: string, name: string): void => {
    void confirm({ title: t("settings.memory.confirmRemoveTitle", { name }), description: t("settings.week.confirmRemoveBody"), confirmLabel: t("settings.memory.confirmRemove"), destructive: true }).then(
      (yes) => yes && edit(label, (settings) => removeWeekday(settings, key)),
    );
  };
  return (
    <Section question={label}>
      <KeptEntries document={props.document} path={["calendar", "weekdays"]} read={(content) => readSettings(content)?.calendar.weekdays ?? []} idKey="key" ordered className="flex flex-col gap-2" entryClassName="flex items-start gap-2">
        {(day, change, index) => (
          <>
            <DraftBox
              label={t("settings.week.name", { number: String(index + 1) })}
              value={day.name}
              format={(name) => weekdayName({ key: day.key, name }, language)}
              parse={readName}
              unreadable={t("settings.week.badName")}
              onCommit={(name) => editOf(change)(label, (settings) => renameWeekday(settings, day.key, name), `weekday-${day.key}`)}
              readOnly={props.readOnly}
              inputMode="text"
              className="w-48"
            />
            <IconButton
              label={days.length === 1 ? t("settings.week.lastDay") : t("settings.week.remove", { name: weekdayName(day, language) })}
              icon={<Trash2 />}
              disabled={props.readOnly || days.length === 1}
              onClick={() => remove(editOf(change), day.key, weekdayName(day, language))}
            />
          </>
        )}
      </KeptEntries>
      <div>
        <Button type="button" variant="tertiary" size="sm" className="gap-1.5" disabled={props.readOnly} onClick={() => {
            const key = newKey("day-");
            props.edit(label, (settings) => addWeekday(settings, key, t("settings.week.newDay")));
          }}>
          <Plus aria-hidden className="size-4" />
          {t("settings.week.add")}
        </Button>
      </div>
    </Section>
  );
}

/**
 * Reads a number of days, at least one.
 *
 * @param text - the typed text
 * @returns the days, or `null`
 */
function readDays(text: string): number | null {
  return /^\d{1,4}$/.test(text.trim()) && Number(text.trim()) >= 1 ? Number(text.trim()) : null;
}

/**
 * "Does your year have seasons or months?": none, or the seasons or months in order with their lengths.
 * A season that keeps its stock name reads in the person's language; only a name the person types is stored.
 *
 * @param props - the section
 * @returns the section
 */
function Year(props: SectionProps): ReactElement {
  const t = messages.useT();
  const confirm = useConfirm();
  const language = useLanguage();
  const calendar = props.settings.calendar;
  const periods = calendar.periods;
  const kind = periods.length === 0 ? "none" : calendar.periodKind;
  const seasons = calendar.periodKind === "SEASONS";
  const label = t("settings.year.question");
  const newPeriod = (asSeasons: boolean): CalendarJson["periods"][number] => ({
    key: newKey(asSeasons ? "season-" : "month-"),
    name: t(asSeasons ? "settings.year.newSeason" : "settings.year.newMonth"),
    days: asSeasons ? 28 : 30,
  });
  const remove = (edit: Edit, key: string, name: string): void => {
    void confirm({ title: t("settings.memory.confirmRemoveTitle", { name }), description: t("settings.year.confirmRemoveBody"), confirmLabel: t("settings.memory.confirmRemove"), destructive: true }).then(
      (yes) => yes && edit(label, (settings) => removePeriod(settings, key)),
    );
  };
  const choose = (next: string): void => {
    if (next === kind) {
      return;
    }
    if (next === "none") {
      void confirm({ title: t("settings.year.confirmNoneTitle"), description: t("settings.year.confirmNoneBody"), confirmLabel: t("settings.year.confirmNone"), destructive: true }).then(
        (yes) => yes && props.edit(label, (settings) => ({ ...settings, calendar: { ...settings.calendar, periods: [] } })),
      );
      return;
    }
    const periodKind = next === "SEASONS" ? "SEASONS" : "MONTHS";
    const first = newPeriod(periodKind === "SEASONS");
    props.edit(label, (settings) => choosePeriodKind(settings, periodKind, first));
  };
  const total = periods.reduce((sum, period) => sum + period.days, 0);
  return (
    <Section question={label} hint={kind === "none" ? t("settings.year.noneHint") : undefined}>
      <div role="radiogroup" aria-label={t("settings.year.question")} className="inline-flex w-fit rounded-lg border border-border p-0.5">
        {(["none", "SEASONS", "MONTHS"] as const).map((each) => (
          <button
            key={each}
            type="button"
            role="radio"
            aria-checked={kind === each}
            disabled={props.readOnly}
            onClick={() => choose(each)}
            className={cn(
              "rounded-md px-3 py-1 text-ui text-text-secondary outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60",
              kind === each ? "bg-accent text-accent-foreground" : "hover:bg-glass-hover hover:text-foreground",
            )}
          >
            {t(each === "none" ? "settings.year.none" : each === "SEASONS" ? "settings.year.seasons" : "settings.year.months")}
          </button>
        ))}
      </div>
      <KeptEntries document={props.document} path={["calendar", "periods"]} read={(content) => readSettings(content)?.calendar.periods ?? []} idKey="key" ordered className="flex flex-col gap-2" entryClassName="flex flex-wrap items-start gap-3">
        {(period, change) => (
          <>
            <DraftBox
              label={t("settings.year.name")}
              value={period.name}
              format={(name) => periodName({ key: period.key, name }, language)}
              parse={readName}
              unreadable={t("settings.week.badName")}
              onCommit={(name) => editOf(change)(label, (settings) => changePeriod(settings, period.key, { name }), `period-${period.key}`)}
              readOnly={props.readOnly}
              inputMode="text"
              className="w-44"
            />
            <DraftBox
              label={t("settings.year.days")}
              value={period.days}
              format={String}
              parse={readDays}
              unreadable={t("settings.year.badDays")}
              onCommit={(days) => editOf(change)(label, (settings) => changePeriod(settings, period.key, { days }), `period-days-${period.key}`)}
              readOnly={props.readOnly}
              inputMode="numeric"
              className="w-20"
            />
            <IconButton label={t("settings.year.remove", { name: periodName(period, language) })} icon={<Trash2 />} disabled={props.readOnly || periods.length === 1} onClick={() => remove(editOf(change), period.key, periodName(period, language))} />
          </>
        )}
      </KeptEntries>
      {kind === "none" ? null : (
        <>
          <p className="figures text-caption text-text-secondary">{t("settings.year.length", { count: total })}</p>
          <div>
            <Button type="button" variant="tertiary" size="sm" className="gap-1.5" disabled={props.readOnly} onClick={() => {
                const period = newPeriod(seasons);
                props.edit(label, (settings) => addPeriod(settings, period));
              }}>
              <Plus aria-hidden className="size-4" />
              {t(seasons ? "settings.year.addSeason" : "settings.year.addMonth")}
            </Button>
          </div>
        </>
      )}
    </Section>
  );
}

/**
 * Checks a name in code: its form, and that no other flag or variable has it.
 *
 * @param settings - the settings
 * @param id - the id of the flag or variable being named
 * @param t - the module's strings
 * @returns the reader and the problem check for a {@link DraftBox}
 */
function keyRules(settings: WorldSettingsJson, id: string, t: T): { readonly parse: (text: string) => string | null; readonly problem: (key: string) => string | null } {
  return {
    parse: (text) => (DECLARATION_KEY.test(text.trim()) ? text.trim() : null),
    problem: (key) => (isKeyTaken(settings, id, key) ? t("settings.memory.takenKey") : null),
  };
}

/** The start value of a new variable of each type. */
const DEFAULT_VALUES: Readonly<Record<"INTEGER" | "DECIMAL" | "TEXT", VariableValueJson>> = { INTEGER: { integer: 0 }, DECIMAL: { decimal: 0 }, TEXT: { text: "" } };

/**
 * Turns a value into one of another type, keeping what can be kept.
 *
 * @param value - the value
 * @param type - the new type
 * @returns the value of that type
 */
function convert(value: VariableValueJson, type: "INTEGER" | "DECIMAL" | "TEXT"): VariableValueJson {
  return valueReader(type)(valueText(value)) ?? DEFAULT_VALUES[type];
}

/**
 * "What does your game remember?": the flags and the variables.
 *
 * @param props - the section
 * @returns the section
 */
function Memory(props: SectionProps): ReactElement {
  const t = messages.useT();
  const confirm = useConfirm();
  const { flags, variables } = props.settings;
  const label = t("settings.memory.question");
  const remove = (edit: Edit, name: string, update: (settings: WorldSettingsJson) => WorldSettingsJson): void => {
    void confirm({ title: t("settings.memory.confirmRemoveTitle", { name }), description: t("settings.memory.confirmRemoveBody"), confirmLabel: t("settings.memory.confirmRemove"), destructive: true }).then(
      (yes) => yes && edit(label, update),
    );
  };
  return (
    <Section question={label}>
      <div className="flex flex-col gap-3">
        <h3 className="text-title text-foreground">{t("settings.memory.flags")}</h3>
        <p className="text-ui text-text-secondary">{t("settings.memory.flagsHint")}</p>
        {flags.length === 0 ? <p className="text-ui text-text-secondary">{t("settings.memory.noFlags")}</p> : null}
        <KeptEntries document={props.document} path={["flags"]} read={(content) => readSettings(content)?.flags ?? []} keepBlocked={(flag) => (isKeyTaken(props.settings, flag.id, flag.key) ? t("settings.memory.takenKey") : null)} className="flex flex-col gap-3" entryClassName="flex flex-wrap items-start gap-x-4 gap-y-2 rounded-xl border border-border p-3">
          {(flag, change) => {
            const rules = keyRules(props.settings, flag.id, t);
            const edit = editOf(change);
            const set = (next: Partial<typeof flag>, coalesce?: string): void => edit(label, (settings) => changeFlag(settings, flag.id, next), coalesce);
            return (
              <>
                <DraftBox label={t("settings.memory.description")} value={flag.description} format={(text) => text} parse={(text) => text} unreadable="" onCommit={(description) => set({ description }, `flag-description-${flag.id}`)} readOnly={props.readOnly} inputMode="text" className="w-64" />
                <DraftBox label={t("settings.memory.key")} value={flag.key} format={(key) => key} parse={rules.parse} problem={rules.problem} unreadable={t("settings.memory.badKey")} onCommit={(key) => set({ key }, `flag-key-${flag.id}`)} readOnly={props.readOnly} inputMode="text" className="w-44 font-mono" />
                <label className="flex items-center gap-2 py-1.5 text-ui text-text-secondary">
                  <Checkbox checked={flag.start} disabled={props.readOnly} onCheckedChange={(checked) => set({ start: checked === true })} />
                  {t("settings.memory.onAtStart")}
                </label>
                <IconButton className="ms-auto" label={t("settings.memory.remove", { name: nameOf(flag) })} icon={<Trash2 />} disabled={props.readOnly} onClick={() => remove(edit, nameOf(flag), (settings) => ({ ...settings, flags: settings.flags.filter((each) => each.id !== flag.id) }))} />
              </>
            );
          }}
        </KeptEntries>
        <div>
          <Button type="button" variant="tertiary" size="sm" className="gap-1.5" disabled={props.readOnly} onClick={() => {
              const flag = { id: stableId(), key: newKey("flag_"), description: "", start: false };
              props.edit(label, (settings) => ({ ...settings, flags: [...settings.flags, flag] }));
            }}>
            <Plus aria-hidden className="size-4" />
            {t("settings.memory.addFlag")}
          </Button>
        </div>
      </div>
      <div className="flex flex-col gap-3 pt-3">
        <h3 className="text-title text-foreground">{t("settings.memory.variables")}</h3>
        <p className="text-ui text-text-secondary">{t("settings.memory.variablesHint")}</p>
        {variables.length === 0 ? <p className="text-ui text-text-secondary">{t("settings.memory.noVariables")}</p> : null}
        <KeptEntries document={props.document} path={["variables"]} read={(content) => readSettings(content)?.variables ?? []} keepBlocked={(variable) => (isKeyTaken(props.settings, variable.id, variable.key) ? t("settings.memory.takenKey") : null)} className="flex flex-col gap-3" entryClassName="flex flex-wrap items-start gap-x-4 gap-y-2 rounded-xl border border-border p-3">
          {(variable, change) => {
            const rules = keyRules(props.settings, variable.id, t);
            const edit = editOf(change);
            const set = (next: Partial<typeof variable>, coalesce?: string): void => edit(label, (settings) => changeVariable(settings, variable.id, next), coalesce);
            return (
              <>
                <DraftBox label={t("settings.memory.description")} value={variable.description} format={(text) => text} parse={(text) => text} unreadable="" onCommit={(description) => set({ description }, `variable-description-${variable.id}`)} readOnly={props.readOnly} inputMode="text" className="w-64" />
                <DraftBox label={t("settings.memory.key")} value={variable.key} format={(key) => key} parse={rules.parse} problem={rules.problem} unreadable={t("settings.memory.badKey")} onCommit={(key) => set({ key }, `variable-key-${variable.id}`)} readOnly={props.readOnly} inputMode="text" className="w-44 font-mono" />
                <Select
                  aria-label={t("settings.memory.type")}
                  value={variable.type}
                  disabled={props.readOnly}
                  options={[
                    { value: "INTEGER", label: t("settings.memory.integer") },
                    { value: "DECIMAL", label: t("settings.memory.decimal") },
                    { value: "TEXT", label: t("settings.memory.text") },
                  ]}
                  onValueChange={(type) => {
                    const next = type === "INTEGER" || type === "DECIMAL" ? type : "TEXT";
                    set({ type: next, start: convert(variable.start, next) });
                  }}
                  className="w-44"
                />
                <DraftBox
                  key={variable.type}
                  label={t("settings.memory.start")}
                  value={variable.start}
                  format={valueText}
                  parse={valueReader(variable.type)}
                  unreadable={t(variable.type === "INTEGER" ? "settings.memory.badWhole" : "settings.memory.badNumber")}
                  onCommit={(start) => set({ start }, `variable-start-${variable.id}`)}
                  readOnly={props.readOnly}
                  inputMode={variable.type === "TEXT" ? "text" : variable.type === "INTEGER" ? "numeric" : "decimal"}
                  className={variable.type === "TEXT" ? "w-44" : "w-24"}
                />
                <IconButton className="ms-auto" label={t("settings.memory.remove", { name: nameOf(variable) })} icon={<Trash2 />} disabled={props.readOnly} onClick={() => remove(edit, nameOf(variable), (settings) => ({ ...settings, variables: settings.variables.filter((each) => each.id !== variable.id) }))} />
              </>
            );
          }}
        </KeptEntries>
        <div>
          <Button
            type="button"
            variant="tertiary"
            size="sm"
            className="gap-1.5"
            disabled={props.readOnly}
            onClick={() => {
              const variable = { id: stableId(), key: newKey("variable_"), type: "INTEGER" as const, description: "", start: { integer: 0 } };
              props.edit(label, (settings) => ({ ...settings, variables: [...settings.variables, variable] }));
            }}
          >
            <Plus aria-hidden className="size-4" />
            {t("settings.memory.addVariable")}
          </Button>
        </div>
      </div>
    </Section>
  );
}

/** A situation choice another module describes, for the variants that follow one. */
interface DescribedInput {
  /** Its name within its module. */
  readonly name: string;
  /** Its title. */
  readonly title: LocalizedTextJson;
}

/** What a variant's row takes. */
interface VariantRowProps extends SectionProps {
  /** The variant and what it follows. */
  readonly binding: VariantBindingJson;
  /** The choices other modules describe. */
  readonly inputs: readonly { readonly value: string; readonly label: string }[];
  /** Gives the variant another dimension. */
  readonly onRename: (next: string) => void;
}

/**
 * One map variant and what it follows. A flag or a choice is stored once it is picked: until then the row alone
 * remembers that the person wants one.
 *
 * @param props - the variant
 * @returns the row
 */
function VariantRow(props: VariantRowProps): ReactElement {
  const t = messages.useT();
  const { binding } = props;
  const [picking, setPicking] = useState<"FLAG" | "INPUT" | null>(null);
  const label = t("settings.variants.question");
  const source = picking ?? binding.source;
  const name = picking === null ? binding.name : undefined;
  const others = new Set(props.settings.bindings.filter((each) => each !== binding).map((each) => each.dimension));
  const names = source === "FLAG" ? props.settings.flags.map((flag) => ({ value: flag.id, label: nameOf(flag) })) : source === "INPUT" ? props.inputs : null;
  const follow = (follows: Omit<VariantBindingJson, "dimension">): void => props.edit(label, (settings) => followBinding(settings, binding.dimension, follows));
  const sources = [
    { value: "PERIOD", label: t("settings.variants.period") },
    { value: "WEEKDAY", label: t("settings.variants.weekday") },
    { value: "FLAG", label: t("settings.variants.flag") },
    { value: "INPUT", label: t("settings.variants.input") },
  ];
  return (
    <>
      <DraftBox
        label={t("settings.variants.dimension")}
        value={binding.dimension}
        format={(text) => text}
        parse={(text) => (DIMENSION.test(text.trim()) ? text.trim() : null)}
        problem={(dimension) => (others.has(dimension) ? t("settings.variants.takenDimension") : null)}
        unreadable={t("settings.variants.badDimension")}
        onCommit={props.onRename}
        readOnly={props.readOnly}
        inputMode="text"
        className="w-36"
      />
      <span className="inline-flex items-center gap-2">
        <span className="text-ui text-text-secondary">{t("settings.variants.follows")}</span>
        <Select
          aria-label={t("settings.variants.follows")}
          value={source}
          disabled={props.readOnly}
          options={sources}
          onValueChange={(next) => {
            if (next === "FLAG" || next === "INPUT") {
              setPicking(next === binding.source ? null : next);
              return;
            }
            setPicking(null);
            follow({ source: next === "WEEKDAY" ? "WEEKDAY" : "PERIOD" });
          }}
          className="w-56"
        />
      </span>
      {names === null ? null : (
        <span className="inline-flex flex-col gap-1">
          <Select
            aria-label={t(source === "FLAG" ? "settings.variants.whichFlag" : "settings.variants.whichInput")}
            placeholder={t(source === "FLAG" ? "settings.variants.whichFlag" : "settings.variants.whichInput")}
            value={name ?? ""}
            disabled={props.readOnly}
            options={name === undefined || names.some((each) => each.value === name) ? names : [...names, { value: name, label: t("condition.pick.missing") }]}
            onValueChange={(next) => {
              setPicking(null);
              follow({ source, name: next });
            }}
            className="w-56"
          />
          {picking === null ? null : <span className="text-caption text-text-secondary">{t(names.length === 0 ? (source === "FLAG" ? "settings.variants.noFlagYet" : "settings.variants.noInputYet") : "settings.variants.pickToStore")}</span>}
        </span>
      )}
      <IconButton
        className="ms-auto"
        label={t("settings.variants.remove", { name: binding.dimension })}
        icon={<Trash2 />}
        disabled={props.readOnly}
        onClick={() => props.edit(label, (settings) => removeBinding(settings, binding.dimension))}
      />
    </>
  );
}

/**
 * "Which map variants follow the world?": each variant dimension of the maps and what it follows.
 *
 * @param props - the section
 * @returns the section
 */
function Variants(props: SectionProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const described = useDescribedContributions<DescribedInput>("core.world/situation-inputs@1");
  const inputs = described.status === "ready" ? described.items.map((item) => ({ value: `${item.contributor}/${item.data.name}`, label: localized(item.data.title, language) })) : [];
  const bindings = props.settings.bindings;
  const label = t("settings.variants.question");
  // A row keeps its identity while its dimension is typed, and what is typed in it never moves to another variant.
  const [rows, setRows] = useState<ReadonlyMap<string, string>>(new Map());
  const rename = (edit: Edit, dimension: string, next: string): void => {
    setRows((current) => new Map(current).set(next, current.get(dimension) ?? dimension).set(dimension, stableId()));
    edit(label, (settings) => renameBinding(settings, dimension, next), `binding-${rows.get(dimension) ?? dimension}`);
  };
  return (
    <Section question={label} hint={t("settings.variants.hint")}>
      {bindings.length === 0 ? <p className="text-ui text-text-secondary">{t("settings.variants.none")}</p> : null}
      <KeptEntries
        document={props.document}
        path={["bindings"]}
        read={(content) => readSettings(content)?.bindings ?? []}
        idKey="dimension"
        rowKey={(binding) => rows.get(binding.dimension) ?? binding.dimension}
        className="flex flex-col gap-2"
        entryClassName="flex flex-wrap items-start gap-3"
      >
        {(binding, change) => <VariantRow {...props} edit={editOf(change)} binding={binding} inputs={inputs} onRename={(next) => rename(editOf(change), binding.dimension, next)} />}
      </KeptEntries>
      <div>
        <Button
          type="button"
          variant="tertiary"
          size="sm"
          className="gap-1.5"
          disabled={props.readOnly}
          onClick={() => {
            const dimension = newKey("variant-");
            props.edit(label, (settings) => addBinding(settings, dimension));
          }}
        >
          <Plus aria-hidden className="size-4" />
          {t("settings.variants.add")}
        </Button>
      </div>
    </Section>
  );
}

/**
 * The world settings of the project.
 *
 * @remarks
 * Content in a form this view cannot read is shown as unreadable and never replaced.
 *
 * @returns the view
 */
export function WorldSettingsView(): ReactElement {
  const t = messages.useT();
  const document = useDocument(WORLD);
  const settings = readSettings(document.content);
  const readOnly = !document.canEdit || settings === null;
  const edit = editOf(document.change);
  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6 px-6 py-8">
      <header className="flex flex-col gap-2">
        <h1 className="text-heading text-foreground">{t("settings.title")}</h1>
        <p className="max-w-prose text-ui text-text-secondary">{t("settings.intro")}</p>
        {settings === null ? (
          <p role="status" className="text-ui text-state-problem-text">{t("settings.unreadable")}</p>
        ) : !document.canEdit ? (
          <p role="status" className="text-ui text-text-secondary">{t("settings.readOnly")}</p>
        ) : null}
      </header>
      {settings === null ? null : (
        <>
          <Presets document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <DayWindow document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <Week document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <Year document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <Memory document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <Variants document={document} settings={settings} edit={edit} readOnly={readOnly} />
          <Section question={t("settings.tryIt.question")} hint={t("settings.tryIt.hint")}>
            <TimeControl />
          </Section>
        </>
      )}
    </div>
  );
}
