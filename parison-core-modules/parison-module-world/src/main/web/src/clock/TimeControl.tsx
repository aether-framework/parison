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
 * The time control (`core.world/time-control@1`): plays, stops and sets the project's shared game clock, and the
 * assumptions about flags, variables and situation choices every view of the project then sees.
 *
 * @packageDocumentation
 */

import { useDescribedContributions, useLanguage } from "@parison/module-sdk";
import { Button, IconButton, Input, Popover, Select } from "@parison/ui";
import { ChevronLeft, ChevronRight, Clock, Pause, Play, RotateCcw } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import type { LocalizedTextJson, TimeControlProps, WorldClock, WorldMoment, WorldSettingsJson } from "../api.ts";
import { valueReader } from "../condition/TermEditors.tsx";
import { localized } from "../condition/terms.ts";
import { messages } from "../messages.ts";
import { clockText, dateOf, firstDayOf, periodName, weekdayName } from "../model/time.ts";
import { useClock, useWorld } from "../world.ts";

/** A choice of the situation another module describes, such as the weather. */
interface DescribedInput {
  /** Its name within its module. */
  readonly name: string;
  /** Its title. */
  readonly title: LocalizedTextJson;
  /** Its values, each with its title. */
  readonly choices: Readonly<Record<string, LocalizedTextJson>>;
  /** The value at the start of a game. */
  readonly initial: string;
}

/** The speeds offered, in game minutes per real second, with the message keys of their words. */
const SPEEDS = [
  { speed: 1, word: "clock.speed1" },
  { speed: 15, word: "clock.speed15" },
  { speed: 60, word: "clock.speed60" },
  { speed: 360, word: "clock.speed360" },
] as const;

/**
 * Writes the date of the moment: weekday, and season or month with its day.
 *
 * @param settings - the world settings
 * @param day - the game day
 * @param t - the module's strings
 * @param language - the person's language, which stock weekday and season names read in
 * @returns the date
 */
export function dateText(settings: WorldSettingsJson, day: number, t: ReturnType<typeof messages.useT>, language: string): string {
  const calendar = settings.calendar;
  const date = dateOf(calendar, day);
  const shownWeekday = calendar.weekdays[date.weekday];
  const weekday = shownWeekday === undefined ? "" : weekdayName(shownWeekday, language);
  const shownPeriod = date.period === null ? undefined : calendar.periods[date.period];
  const period = shownPeriod === undefined ? null : periodName(shownPeriod, language);
  if (period === null) {
    return t("clock.dateNoPeriod", { weekday, day: String(day + 1) });
  }
  return date.year > 1
    ? t("clock.dateWithYear", { weekday, period, dayOfPeriod: String(date.dayOfPeriod), year: String(date.year) })
    : t("clock.dateWithPeriod", { weekday, period, dayOfPeriod: String(date.dayOfPeriod) });
}

/**
 * The assumptions: flags, variables and situation choices as they are at this moment.
 *
 * @param props - the clock, its moment and the world
 * @returns the assumptions
 */
function Assumptions(props: { readonly clock: WorldClock; readonly moment: WorldMoment; readonly settings: WorldSettingsJson }): ReactElement | null {
  const t = messages.useT();
  const language = useLanguage();
  const described = useDescribedContributions<DescribedInput>("core.world/situation-inputs@1");
  const inputs = described.status === "ready" ? described.items : [];
  const { flags, variables } = props.settings;
  if (inputs.length === 0 && flags.length === 0 && variables.length === 0) {
    return null;
  }
  return (
    <div className="flex flex-col gap-2">
      <h4 className="text-ui font-semibold text-foreground">{t("clock.assume")}</h4>
      <p className="text-caption text-text-secondary">{t("clock.assumeHint")}</p>
      <dl className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-2">
        {inputs.map((input) => {
          const id = `${input.contributor}/${input.data.name}`;
          const title = localized(input.data.title, language);
          return (
            <div key={id} className="contents">
              <dt className="truncate text-ui text-foreground">{title}</dt>
              <dd>
                <Select
                  aria-label={title}
                  value={props.moment.inputs[id] ?? input.data.initial}
                  options={Object.entries(input.data.choices).map(([value, text]) => ({ value, label: localized(text, language) }))}
                  onValueChange={(value) => props.clock.setInput(id, value === input.data.initial ? null : value)}
                  className="w-40"
                />
              </dd>
            </div>
          );
        })}
        {flags.map((flag) => {
          const title = flag.description.trim() === "" ? flag.key : flag.description;
          const assumed = props.moment.flags[flag.id];
          return (
            <div key={flag.id} className="contents">
              <dt className="truncate text-ui text-foreground">{title}</dt>
              <dd>
                <Select
                  aria-label={title}
                  value={assumed === undefined ? "start" : assumed ? "on" : "off"}
                  options={[
                    { value: "start", label: `${t("clock.start")} (${t(flag.start ? "clock.on" : "clock.off")})` },
                    { value: "on", label: t("clock.on") },
                    { value: "off", label: t("clock.off") },
                  ]}
                  onValueChange={(value) => props.clock.setFlag(flag.id, value === "start" ? null : value === "on")}
                  className="w-40"
                />
              </dd>
            </div>
          );
        })}
        {variables.map((variable) => (
          <VariableAssumption key={variable.id} clock={props.clock} moment={props.moment} variable={variable} />
        ))}
      </dl>
    </div>
  );
}

/**
 * One variable's assumed value: empty for its start value; text that does not read yet stays in the box.
 *
 * @param props - the clock, its moment and the variable
 * @returns the row
 */
function VariableAssumption(props: { readonly clock: WorldClock; readonly moment: WorldMoment; readonly variable: WorldSettingsJson["variables"][number] }): ReactElement {
  const t = messages.useT();
  const id = useId();
  const assumed = props.moment.variables[props.variable.id];
  const shown = (value: typeof assumed): string => (value === undefined ? "" : "integer" in value ? String(value.integer) : "decimal" in value ? String(value.decimal) : value.text);
  const read = valueReader(props.variable.type);
  const [draft, setDraft] = useState(() => ({ text: shown(assumed), for: assumed }));
  let text = draft.text;
  if (!Object.is(draft.for, assumed)) {
    const typed = text === "" ? undefined : (read(text) ?? null);
    if (JSON.stringify(typed) !== JSON.stringify(assumed)) {
      text = shown(assumed);
    }
    setDraft({ text, for: assumed });
  }
  const setText = (next: string): void => setDraft({ text: next, for: assumed });
  const start = shown(props.variable.start);
  const bad = text !== "" && read(text) === null;
  const title = props.variable.description.trim() === "" ? props.variable.key : props.variable.description;
  return (
    <div className="contents">
      <dt className="truncate text-ui text-foreground">
        <label htmlFor={id}>{title}</label>
      </dt>
      <dd className="flex flex-col gap-1">
        <Input
          id={id}
          value={text}
          placeholder={`${t("clock.start")}: ${start}`}
          aria-invalid={bad ? true : undefined}
          className="figures w-40"
          onChange={(event) => {
            const next = event.target.value;
            setText(next);
            if (next === "") {
              props.clock.setVariable(props.variable.id, null);
            } else {
              const value = read(next);
              if (value !== null) {
                props.clock.setVariable(props.variable.id, value);
              }
            }
          }}
        />
        {bad ? <span className="text-caption text-state-problem-text">{t(props.variable.type === "INTEGER" ? "settings.memory.badWhole" : "settings.memory.badNumber")}</span> : null}
      </dd>
    </div>
  );
}

/**
 * The full control: the date with day steps, the time with its slider, play and speed, a jump to a season or month,
 * and the assumptions.
 *
 * @param props - the clock, its moment and the world
 * @returns the control
 */
function FullControl(props: { readonly clock: WorldClock; readonly moment: WorldMoment; readonly settings: WorldSettingsJson }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const slider = useId();
  const { clock, moment, settings } = props;
  const window = settings.calendar.day;
  const date = dateOf(settings.calendar, moment.time.day);
  const periods = settings.calendar.periods;
  const speed = SPEEDS.find((each) => each.speed === moment.speed)?.speed ?? moment.speed;
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center gap-3">
        <span className="flex items-center gap-0.5">
          <IconButton label={t("clock.previousDay")} icon={<ChevronLeft />} disabled={moment.time.day === 0} onClick={() => clock.setTime({ day: moment.time.day - 1, minute: moment.time.minute })} />
          <IconButton label={t("clock.nextDay")} icon={<ChevronRight />} onClick={() => clock.setTime({ day: moment.time.day + 1, minute: moment.time.minute })} />
        </span>
        <span className="flex flex-col">
          <output aria-live="off" className="figures text-title text-foreground">
            {clockText(moment.time.minute)}
          </output>
          <span className="text-ui text-text-secondary">{dateText(settings, moment.time.day, t, language)}</span>
        </span>
        <span className="ms-auto flex items-center gap-2">
          <Button type="button" variant="secondary" size="sm" className="gap-1.5" onClick={() => clock.setPlaying(!moment.playing)}>
            {moment.playing ? <Pause aria-hidden className="size-4" /> : <Play aria-hidden className="size-4" />}
            {t(moment.playing ? "clock.pause" : "clock.play")}
          </Button>
          <Select
            aria-label={t("clock.speed")}
            value={String(speed)}
            options={SPEEDS.map((each) => ({ value: String(each.speed), label: t(each.word) }))}
            onValueChange={(value) => clock.setSpeed(Number(value))}
            className="w-52"
          />
        </span>
      </div>
      <div className="flex flex-col gap-1">
        <label htmlFor={slider} className="text-caption text-text-secondary">
          {t("clock.time")}
        </label>
        <input
          id={slider}
          type="range"
          min={window.start}
          max={window.end - 1}
          step={1}
          value={moment.time.minute}
          aria-valuetext={clockText(moment.time.minute)}
          onChange={(event) => clock.setTime({ day: moment.time.day, minute: Number(event.target.value) })}
          className="w-full accent-accent"
        />
        <span className="figures flex justify-between text-caption text-text-secondary" aria-hidden>
          <span>{clockText(window.start)}</span>
          <span>{clockText(window.end)}</span>
        </span>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        {periods.length === 0 ? null : (
          <Select
            aria-label={t("clock.jumpTo")}
            value={date.period === null ? "" : String(date.period)}
            options={periods.map((period, index) => ({ value: String(index), label: `${periodName(period, language)} 1` }))}
            onValueChange={(value) => clock.setTime({ day: firstDayOf(settings.calendar, Number(value), date.year), minute: moment.time.minute })}
            className="w-44"
          />
        )}
        <Button
          type="button"
          variant="tertiary"
          size="sm"
          className="gap-1.5"
          onClick={() => {
            clock.setPlaying(false);
            clock.setTime({ day: 0, minute: window.start });
            for (const id of Object.keys(moment.flags)) clock.setFlag(id, null);
            for (const id of Object.keys(moment.variables)) clock.setVariable(id, null);
            for (const id of Object.keys(moment.inputs)) clock.setInput(id, null);
          }}
        >
          <RotateCcw aria-hidden className="size-4" />
          {t("clock.reset")}
        </Button>
      </div>
      <Assumptions clock={clock} moment={moment} settings={settings} />
    </div>
  );
}

/**
 * Plays and sets the project's shared game clock; compact, it is one line whose button opens the full control.
 *
 * @param props - whether to show the compact form
 * @returns the control
 */
export function TimeControl(props: TimeControlProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { clock, moment } = useClock();
  const world = useWorld();
  if (clock === null || moment === null) {
    return <p className="text-ui text-text-secondary">{t("clock.needsWorld")}</p>;
  }
  if (props.compact !== true) {
    return (
      <section aria-label={t("clock.label")} className="flex flex-col gap-3">
        <FullControl clock={clock} moment={moment} settings={world.settings} />
      </section>
    );
  }
  return (
    <span role="group" aria-label={t("clock.label")} className="inline-flex items-center gap-1.5">
      <IconButton label={t(moment.playing ? "clock.pause" : "clock.play")} icon={moment.playing ? <Pause /> : <Play />} onClick={() => clock.setPlaying(!moment.playing)} />
      <Popover.Root>
        <Popover.Trigger asChild>
          <Button type="button" variant="tertiary" size="sm" className="h-7 gap-1.5 px-2" aria-label={`${t("clock.open")}: ${clockText(moment.time.minute)}, ${dateText(world.settings, moment.time.day, t, language)}`}>
            <Clock aria-hidden className="size-3.5" />
            <span className="figures text-ui text-foreground">{clockText(moment.time.minute)}</span>
            <span className="hidden text-caption text-text-secondary sm:inline">{dateText(world.settings, moment.time.day, t, language)}</span>
          </Button>
        </Popover.Trigger>
        <Popover.Content side="top" align="end" className="w-[min(32rem,calc(100vw-2rem))] p-4">
          <FullControl clock={clock} moment={moment} settings={world.settings} />
        </Popover.Content>
      </Popover.Root>
    </span>
  );
}
