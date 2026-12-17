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
 * The stops of one plan: each with its time, place and activity, the other time worked out from the day's walk, and
 * a form for a new stop that Escape drops without touching the stored ones.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useDraft, useKeptItems, useLeftDraft } from "@parison/module-sdk";
import { Button, Checkbox, IconButton, Input, KeptEntryItem, Label, Select, cn } from "@parison/ui";
import type { SelectOption } from "@parison/ui";
import type { KeptItem } from "@parison/module-sdk";
import { ArrowDown, ArrowUp, CircleAlert, Footprints, Plus, Trash2 } from "lucide-react";
import { useEffect, useId, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import type { ActivityRef } from "../api.ts";
import { ChangedMeanwhile } from "../editor/inherit/ui/CommitInput.tsx";
import { sectionMessages } from "../editor/inherit/ui/messages.ts";
import { useFocusLater } from "../service/focus.ts";

import { SCHEDULE_PLACE, useSchedule } from "./context.ts";
import type { ScheduleContext } from "./context.ts";
import { KEPT_PLACE } from "./KeptPart.tsx";
import { scheduleMessages } from "./messages.ts";
import { minuteOf, otherTime, outOfOrder } from "./model/schedule.ts";
import type { LocationJson, PlanJson, StopJson, StopTimeJson } from "./model/schedule.ts";
import { MINUTES_PER_DAY, clockText, nextDay, parseClock } from "./model/time.ts";
import type { MissReasonJson } from "./model/wire.ts";

/** The activity choice that names no activity. */
const NO_ACTIVITY = "-";

/** The activity choice of an activity the cast no longer has. */
const GONE_ACTIVITY = "?";

/** The kind of a stop's time. */
type TimeKind = "leaveAt" | "arriveBy";

/** A stop being made: what the person has filled in so far. */
interface StopDraft {
  /** Whether the time is when the character leaves or when it must have arrived. */
  readonly kind: TimeKind;
  /** The clock time as typed. */
  readonly clock: string;
  /** Whether the time is after midnight, on the next day. */
  readonly nextDay: boolean;
  /** The place, or `null` while none is chosen. */
  readonly at: LocationJson | null;
  /** The activity's id, or `null` for none. */
  readonly activity: string | null;
}

/** A clock time the person typed into a stored stop. */
interface TypedClock {
  /** The text. */
  readonly text: string;
  /** The stored time as it was when the person began to type, or when they last chose their own over it. */
  readonly base: string;
}

/** An empty draft. */
const EMPTY_DRAFT: StopDraft = { kind: "arriveBy", clock: "", nextDay: false, at: null, activity: null };

/**
 * Builds a stored time from its kind and minute.
 *
 * @param kind - the kind
 * @param minute - the minute since the day's start
 * @returns the time
 */
function timeOf(kind: TimeKind, minute: number): StopTimeJson {
  return kind === "leaveAt" ? { leaveAt: minute } : { arriveBy: minute };
}

/**
 * Builds a stored activity reference.
 *
 * @param context - the editor's state
 * @param activity - the activity's id, or `null`
 * @returns the reference, or `undefined` for none or while there is no cast
 */
function activityRef(context: ScheduleContext, activity: string | null): ActivityRef | undefined {
  const cast = context.activities.cast;
  return activity === null || cast === null ? undefined : { cast: { document: cast }, activity };
}

/**
 * Replaces a stop's activity, leaving the key out for none.
 *
 * @param stop - the stop
 * @param activity - the new activity, or `undefined`
 * @returns the changed stop
 */
function withActivity(stop: StopJson, activity: ActivityRef | undefined): StopJson {
  const rest = Object.fromEntries(Object.entries(stop).filter(([key]) => key !== "activity")) as unknown as StopJson;
  return activity === undefined ? rest : { ...rest, activity };
}

/**
 * Reads the words of a miss.
 *
 * @param t - the editor's strings
 * @param reason - the reason
 * @returns the words
 */
function missWords(t: ReturnType<typeof scheduleMessages.useT>, reason: MissReasonJson): string {
  switch (reason) {
    case "PLACE_MISSING":
      return t("stop.miss.PLACE_MISSING");
    case "NOT_A_PLACE":
      return t("stop.miss.NOT_A_PLACE");
    case "UNREACHABLE":
      return t("stop.miss.UNREACHABLE");
    case "TOO_FAR":
      return t("stop.miss.TOO_FAR");
    case "NO_HOME":
      return t("stop.miss.NO_HOME");
  }
}

/**
 * Lists the activity choices.
 *
 * @param context - the editor's state
 * @param t - the editor's strings
 * @param current - the chosen activity's id, or `null`
 * @returns the choices, with one for an activity the cast no longer has when it is chosen
 */
function activityOptions(context: ScheduleContext, t: ReturnType<typeof scheduleMessages.useT>, current: string | null): SelectOption[] {
  const options: SelectOption[] = [{ value: NO_ACTIVITY, label: t("stop.activityNone") }];
  for (const activity of context.activities.list) {
    options.push({ value: activity.id, label: activity.name });
  }
  if (current !== null && !context.activities.list.some((activity) => activity.id === current)) {
    options.push({ value: GONE_ACTIVITY, label: t("stop.activityGone"), disabled: true });
  }
  return options;
}

/**
 * The value of the activity choice for a chosen activity.
 *
 * @param context - the editor's state
 * @param current - the chosen activity's id, or `null`
 * @returns the choice's value
 */
function activityValue(context: ScheduleContext, current: string | null): string {
  if (current === null) return NO_ACTIVITY;
  return context.activities.list.some((activity) => activity.id === current) ? current : GONE_ACTIVITY;
}

/** The properties of {@link TimeFields}. */
interface TimeFieldsProps {
  /** The id of the clock field, so that focus can be sent to it; a generated one when absent. */
  readonly clockId?: string;
  /** The kind of the time. */
  readonly kind: TimeKind;
  /** The clock time as shown. */
  readonly clock: string;
  /** Whether the time is on the next day. */
  readonly nextDay: boolean;
  /** Changes the kind. */
  readonly onKind: (kind: TimeKind) => void;
  /** Changes the clock text. */
  readonly onClock: (clock: string) => void;
  /** Stores the clock text, for a stored stop when the person leaves the field. */
  readonly onClockDone?: () => void;
  /** Changes whether the time is on the next day. */
  readonly onNextDay: (next: boolean) => void;
  /** Whether the clock text reads as no time. */
  readonly wrong: boolean;
  /**
   * Whether the clock text was left unfinished, such as "1" when the page went away: it reads as a time, yet nobody
   * said it is done, so it is kept unstored. Absent, `false`.
   */
  readonly unfinished?: boolean;
  /** Whether the fields are only shown. */
  readonly readOnly: boolean;
  /** Whether the fields carry visible labels. */
  readonly labelled: boolean;
}

/**
 * The time of a stop: leaves at or arrives by, the clock time, and whether it is after midnight.
 *
 * @param props - the fields' properties
 * @returns the fields
 */
function TimeFields(props: TimeFieldsProps): ReactElement {
  const t = scheduleMessages.useT();
  const id = useId();
  const clockId = props.clockId ?? `${id}-clock`;
  const kinds: SelectOption[] = [
    { value: "arriveBy", label: t("stop.arriveBy") },
    { value: "leaveAt", label: t("stop.leaveAt") },
  ];
  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-end gap-2">
        <div className="flex flex-col gap-1.5">
          {props.labelled && <Label htmlFor={`${id}-kind`}>{t("stop.timeKind")}</Label>}
          <Select
            id={`${id}-kind`}
            aria-label={t("stop.timeKind")}
            value={props.kind}
            options={kinds}
            disabled={props.readOnly}
            onValueChange={(kind) => props.onKind(kind as TimeKind)}
            className="w-36"
          />
        </div>
        <div className="flex flex-col gap-1.5">
          {props.labelled && <Label htmlFor={clockId}>{t("stop.clock")}</Label>}
          <Input
            id={clockId}
            aria-label={t("stop.clock")}
            aria-invalid={props.wrong || props.unfinished === true}
            aria-describedby={props.wrong || props.unfinished === true ? `${id}-wrong` : undefined}
            inputMode="numeric"
            placeholder="07:30"
            className="w-20 tabular-nums"
            value={props.clock}
            readOnly={props.readOnly}
            onChange={(event) => props.onClock(event.target.value)}
            onBlur={props.onClockDone}
            onKeyDown={(event) => {
              if (event.key === "Enter" && props.onClockDone !== undefined) {
                event.preventDefault();
                props.onClockDone();
              }
            }}
          />
        </div>
      </div>
      <div className="flex items-center gap-2">
        <Checkbox id={`${id}-next`} checked={props.nextDay} disabled={props.readOnly} onCheckedChange={props.onNextDay} />
        <Label htmlFor={`${id}-next`} className="text-caption text-text-secondary">
          {t("stop.nextDayLabel")}
        </Label>
      </div>
      {props.wrong && (
        <p id={`${id}-wrong`} className="text-caption text-state-problem-text">
          {t("stop.timeWrong")}
        </p>
      )}
      {!props.wrong && props.unfinished === true && (
        <p id={`${id}-wrong`} className="text-caption text-state-problem-text">
          {t("stop.timeUnfinished")}
        </p>
      )}
    </div>
  );
}

/**
 * The maps a stop's place picker opens near, most relevant first: the map of the stop above, where the character comes
 * from, then the map of the character's home.
 *
 * @param before - the stops above, nearest last
 * @param homeMap - the map of the character's main home, or `null`
 * @returns the maps, at most two
 */
export function nearMaps(before: readonly StopJson[], homeMap: string | null): string[] {
  const previous = before.at(-1)?.at.map.document;
  return [previous, homeMap].filter((map): map is string => typeof map === "string" && map !== "");
}

/** The properties of {@link StopRow}. */
interface StopRowProps {
  /** The id of the stop's clock field, where focus goes when the stop was just added. */
  readonly clockId: string;
  /** The plan's id. */
  readonly plan: string;
  /** The stop, kept with a question when someone else deleted it while the person typed in it. */
  readonly row: KeptItem<StopJson>;
  /** Why a deleted stop cannot come back, or `null`. */
  readonly keepBlocked: string | null;
  /** Gives the keyboard a place once the person left the stop deleted. */
  readonly onGone: () => void;
  /** Whether the stop is first. */
  readonly first: boolean;
  /** Whether the stop is last. */
  readonly last: boolean;
  /** Whether the stop's time is earlier than the stop above. */
  readonly early: boolean;
  /** The stops above this one, nearest last. */
  readonly before: readonly StopJson[];
}

/**
 * One stored stop; every change is stored at once except the clock time, which is stored when it reads as a time.
 *
 * @param props - the row's properties
 * @returns the row
 */
function StopRow(props: StopRowProps): ReactElement {
  const { plan, row, first, last, early } = props;
  const stop = row.entry;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const minute = minuteOf(stop.time);
  const kind: TimeKind = "leaveAt" in stop.time ? "leaveAt" : "arriveBy";
  const stored = clockText(minute);
  const draftKey = `${SCHEDULE_PLACE}stop:${plan}:${stop.id}:time`;
  const left = useLeftDraft(draftKey);
  const words = sectionMessages.useT();
  const [typed, setTyped] = useState<TypedClock | null>(() => (left === undefined ? null : (JSON.parse(left) as TypedClock)));
  const [unfinished, setUnfinished] = useState(left !== undefined);
  const clock = typed?.text ?? stored;
  const changed = typed !== null && typed.text !== stored && typed.base !== stored;
  const parsed = parseClock(clock);
  const change = (next: StopJson): unknown => (row.change === null ? context.dispatch({ kind: "changeStop", plan, stop: next }) : row.change(next));
  const drop = (): void => {
    setTyped(null);
    setUnfinished(false);
  };
  const storeClock = (text: string): boolean => {
    // A half-typed time is no time: it stays in the field with its error, and stays counted as unsaved.
    const time = parseClock(text);
    if (time === null) return false;
    const next = time + (nextDay(minute) ? MINUTES_PER_DAY : 0);
    const answer = next === minute ? true : change({ ...stop, time: timeOf(kind, next) });
    if (answer === false) return false;
    // "7:5" that reads as the stored time is the stored time: the field shows it as stored, so no draft is left.
    drop();
    if (answer instanceof Promise) void answer.then((taken) => (taken === false ? setTyped((now) => now ?? { text, base: stored }) : undefined));
    return true;
  };
  // A time typed over one that changed meanwhile waits for the person's word.
  const commitClock = (): boolean => typed === null || (!changed && storeClock(typed.text));
  // Typing the time is the person's until it is stored: never shown as saved, stored when the page goes away.
  // Leaving the field or Enter is the person's word that the time is done, so "7" stores 07:00 then. The page going
  // away, a save or switching away is not: only a time written out in full is stored, and "1" of a half-typed "16:00"
  // stays in the field, unstored and marked, until the person finishes it.
  useDraft(
    draftKey,
    clock === stored
      ? null
      : {
          flush: () => {
            if (!/^\d{1,2}:?\d{2}$/.test(clock.trim())) {
              setUnfinished(true);
              return false;
            }
            return commitClock();
          },
          text: JSON.stringify(typed),
        },
  );
  const other = otherTime(stop, context.today?.spans ?? []);
  const miss = context.today?.misses.find((each) => each.stop === stop.id);
  const current = stop.activity?.activity ?? null;

  return (
    <KeptEntryItem
      row={row}
      canEdit={!context.readOnly}
      keepBlocked={props.keepBlocked}
      onGone={props.onGone}
      className="border-t border-border py-3 first:border-t-0"
      fieldsClassName="grid items-start gap-3 sm:grid-cols-[minmax(0,15rem)_minmax(0,1fr)_auto]"
    >
      <TimeFields
        clockId={props.clockId}
        kind={kind}
        clock={clock}
        nextDay={nextDay(minute)}
        wrong={parsed === null}
        unfinished={unfinished && clock !== stored}
        readOnly={context.readOnly}
        labelled={false}
        onKind={(next) => change({ ...stop, time: timeOf(next, minute) })}
        onClock={(text) => setTyped({ text, base: typed?.base ?? stored })}
        onClockDone={commitClock}
        onNextDay={(next) => change({ ...stop, time: timeOf(kind, (minute % MINUTES_PER_DAY) + (next ? MINUTES_PER_DAY : 0)) })}
      />
      <div className="flex min-w-0 flex-col gap-2">
        <ProvidedOutlet
          slot="core.map/location-field@1"
          props={{
            nearMaps: nearMaps(props.before, context.homeMap),
            value: stop.at,
            onChange: (at) => {
              if (at !== null) change({ ...stop, at });
            },
            label: t("stop.place"),
            disabled: context.readOnly,
          }}
          absent={<p className="text-caption text-text-secondary">{t("stop.needsMaps")}</p>}
        />
        {context.activities.cast !== null && (
          <Select
            aria-label={t("stop.activity")}
            value={activityValue(context, current)}
            options={activityOptions(context, t, current)}
            disabled={context.readOnly}
            onValueChange={(value) => change(withActivity(stop, activityRef(context, value === NO_ACTIVITY ? null : value)))}
          />
        )}
      </div>
      {!context.readOnly && row.change === null && (
        <div className="flex gap-1">
          <IconButton size="compact" variant="tertiary" label={t("stop.up", { time: stored })} icon={<ArrowUp />} disabled={first} onClick={() => context.dispatch({ kind: "moveStop", plan, stop: stop.id, by: -1 })} />
          <IconButton size="compact" variant="tertiary" label={t("stop.down", { time: stored })} icon={<ArrowDown />} disabled={last} onClick={() => context.dispatch({ kind: "moveStop", plan, stop: stop.id, by: 1 })} />
          <IconButton size="compact" variant="tertiary" label={t("stop.remove", { time: stored })} icon={<Trash2 />} onClick={() => context.dispatch({ kind: "removeStop", plan, stop: stop.id })} />
        </div>
      )}
      {changed && (
        <div className="sm:col-span-3">
          <ChangedMeanwhile
            id={`${props.clockId}-changed`}
            onStore={
              context.readOnly
                ? null
                : () => {
                    // The person saw the time that is stored now and chose their own over it.
                    setTyped({ text: typed.text, base: stored });
                    storeClock(typed.text);
                  }
            }
            onDiscard={drop}
          >
            {words("inherit.changedMeanwhile", { value: stored })}
          </ChangedMeanwhile>
        </div>
      )}
      {(other !== null || early || miss !== undefined) && (
        <div className="flex flex-col gap-1 sm:col-span-3">
          {other !== null && (
            <p className="flex items-center gap-1.5 text-caption text-text-secondary">
              <Footprints aria-hidden className="size-3.5" />
              <span className="text-foreground tabular-nums">
                {other.kind === "leave" ? t("stop.leaves", { time: clockText(other.minute) }) : t("stop.arrives", { time: clockText(other.minute) })}
              </span>
              <span>· {t("stop.computed")}</span>
            </p>
          )}
          {other !== null && other.late > 0 && <Problem text={t("stop.late", { count: other.late })} />}
          {miss !== undefined && <Problem text={missWords(t, miss.reason)} />}
          {early && <Problem text={t("stop.outOfOrder")} />}
        </div>
      )}
    </KeptEntryItem>
  );
}

/**
 * A short problem note: icon, words and the problem color.
 *
 * @param props - the note's words
 * @returns the note
 */
function Problem(props: { readonly text: string }): ReactElement {
  const { text } = props;
  return (
    <p className="flex items-center gap-1.5 text-caption text-state-problem-text">
      <CircleAlert aria-hidden className="size-3.5" />
      {text}
    </p>
  );
}

/** The properties of {@link StopDraftForm}. */
interface StopDraftFormProps {
  /** The draft. */
  readonly draft: StopDraft;
  /** Whether the person just opened the form, so that it takes the focus. */
  readonly takeFocus: boolean;
  /** Changes the draft. */
  readonly onDraft: (draft: StopDraft) => void;
  /** Adds the stop. */
  readonly onAdd: (stop: Omit<StopJson, "id">) => void;
  /** Drops the draft. */
  readonly onCancel: () => void;
  /** Why the stop cannot be added to the plan now, or `null`. */
  readonly blocked: string | null;
  /** The plan's stops, the draft goes after the last. */
  readonly before: readonly StopJson[];
}

/**
 * The form for a new stop; nothing is stored until the person adds it, and Escape or Cancel drops it.
 *
 * @param props - the form's properties
 * @returns the form
 */
function StopDraftForm(props: StopDraftFormProps): ReactElement {
  const { draft, takeFocus, onDraft, onAdd, onCancel } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const titleId = useId();
  // The form replaces the button that opened it; focus follows into its first field rather than falling to the page.
  useEffect(() => {
    if (takeFocus) document.getElementById(`${titleId}-clock`)?.focus();
  }, [titleId, takeFocus]);
  const parsed = parseClock(draft.clock);
  const reason = props.blocked !== null ? props.blocked : draft.at === null ? t("stop.placeMissing") : parsed === null ? t("stop.timeMissing") : undefined;

  const add = (): void => {
    if (props.blocked !== null || draft.at === null || parsed === null) return;
    const activity = activityRef(context, draft.activity);
    const time = timeOf(draft.kind, parsed + (draft.nextDay ? MINUTES_PER_DAY : 0));
    onAdd(activity === undefined ? { at: draft.at, time } : { at: draft.at, time, activity });
  };
  const onKeyDown = (event: KeyboardEvent<HTMLFormElement>): void => {
    if (event.key !== "Escape" || event.defaultPrevented) return;
    if (!(event.target instanceof Node) || !event.currentTarget.contains(event.target)) return;
    event.preventDefault();
    onCancel();
  };

  return (
    <form
      aria-labelledby={titleId}
      className="flex flex-col gap-3 rounded-lg border border-border p-4"
      onKeyDown={onKeyDown}
      onSubmit={(event) => {
        event.preventDefault();
        add();
      }}
    >
      <h5 id={titleId} className="text-ui font-medium text-foreground">
        {t("stop.newTitle")}
      </h5>
      <TimeFields
        clockId={`${titleId}-clock`}
        kind={draft.kind}
        clock={draft.clock}
        nextDay={draft.nextDay}
        wrong={draft.clock.trim() !== "" && parsed === null}
        readOnly={false}
        labelled
        onKind={(kind) => onDraft({ ...draft, kind })}
        onClock={(clock) => onDraft({ ...draft, clock })}
        onNextDay={(next) => onDraft({ ...draft, nextDay: next })}
      />
      <div className="flex flex-col gap-1.5">
        <ProvidedOutlet
          slot="core.map/location-field@1"
          props={{ value: draft.at, onChange: (at) => onDraft({ ...draft, at }), label: t("stop.place"), nearMaps: nearMaps(props.before, context.homeMap) }}
          absent={<p className="text-caption text-text-secondary">{t("stop.needsMaps")}</p>}
        />
      </div>
      {context.activities.cast !== null && (
        <div className="flex flex-col gap-1.5">
          <Label>{t("stop.activity")}</Label>
          <Select
            aria-label={t("stop.activity")}
            value={activityValue(context, draft.activity)}
            options={activityOptions(context, t, draft.activity)}
            onValueChange={(value) => onDraft({ ...draft, activity: value === NO_ACTIVITY ? null : value })}
          />
        </div>
      )}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" variant="primary" disabled={reason !== undefined} disabledReason={reason}>
          {t("stop.create")}
        </Button>
        <Button type="button" variant="secondary" onClick={onCancel}>
          {t("stop.cancel")}
        </Button>
      </div>
    </form>
  );
}

/** The properties of {@link StopList}. */
export interface StopListProps {
  /** The plan whose stops are listed. */
  readonly plan: PlanJson;
  /** The stops, in their stored order. */
  readonly stops: readonly StopJson[];
  /** Makes a new stable id. */
  readonly newId: () => string;
}

/**
 * The stops of a plan in their stored order, never sorted; a stop earlier than the one above is marked instead.
 *
 * @param props - the list's properties
 * @returns the list
 */
export function StopList(props: StopListProps): ReactElement {
  const { plan, stops, newId } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const draftKey = `${SCHEDULE_PLACE}plan:${plan.id}:newStop`;
  const left = useLeftDraft(draftKey);
  const [draft, setDraft] = useState<StopDraft | null>(() => (left === undefined ? null : (JSON.parse(left) as StopDraft)));
  // A new stop the person started filling in is not in the plan until Add: until then the page never reads as saved,
  // and a reload asks first. It is not added on its own, since it may lack what a stop needs.
  useDraft(draftKey, draft === null || draft === EMPTY_DRAFT ? null : { flush: () => false, text: JSON.stringify(draft) });
  const rows = useKeptItems(stops, {
    place: `${KEPT_PLACE}stops:${plan.id}`,
    restore: (stop, at) => context.dispatch({ kind: "restoreStop", plan: plan.id, stop, at }),
  });
  const shown = rows.map((row) => row.entry);
  const early = new Set(outOfOrder(shown));
  // Someone else let the plan follow another one: it takes no stops, and what is typed here stays.
  const reusing = "reuse" in plan.body;
  const blocked = reusing ? t("stop.planReuses") : null;
  const listId = useId();
  const focusLater = useFocusLater();

  return (
    <div className="flex flex-col gap-2">
      {rows.length === 0 ? (
        !reusing && <p className="text-caption text-text-secondary">{t("plan.noStops", { name: context.name })}</p>
      ) : (
        <ol aria-label={t("stop.list", { plan: plan.name })} className={cn("flex flex-col")}>
          {rows.map((row, index) => (
            <StopRow
              key={row.key}
              clockId={`${listId}-${row.key}-clock`}
              plan={plan.id}
              row={row}
              keepBlocked={blocked}
              onGone={() => focusLater(`${listId}-add`)}
              first={row.key === stops[0]?.id}
              last={row.key === stops.at(-1)?.id}
              early={early.has(row.key)}
              before={shown.slice(0, index)}
            />
          ))}
        </ol>
      )}
      {!context.readOnly &&
        (draft === null ? reusing ? null : (
          <Button id={`${listId}-add`} variant="tertiary" size="sm" className="self-start" onClick={() => setDraft(EMPTY_DRAFT)}>
            <Plus aria-hidden className="size-4" />
            {t("stop.add")}
          </Button>
        ) : (
          <StopDraftForm
            before={stops}
            blocked={blocked}
            draft={draft}
            takeFocus={left === undefined}
            onDraft={setDraft}
            onCancel={() => {
              focusLater(`${listId}-add`);
              setDraft(null);
            }}
            onAdd={(stop) => {
              const id = newId();
              const answer = context.dispatch({ kind: "addStop", plan: plan.id, stop: { id, ...stop } });
              if (answer === false) return;
              focusLater(`${listId}-${id}-clock`);
              setDraft(null);
              if (answer instanceof Promise) void answer.then((added) => (added === false ? setDraft((now) => now ?? draft) : undefined));
            }}
          />
        ))}
    </div>
  );
}
