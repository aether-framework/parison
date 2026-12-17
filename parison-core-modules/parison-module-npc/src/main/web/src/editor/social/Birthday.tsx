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
 * The birthday of the social section. With a world calendar the season or month is chosen from it and the day is
 * bounded by it; without one both are typed, and a new birthday stays in the form until it names a season or month the
 * server takes. A stored birthday the calendar no longer fits is shown and kept, with a
 * sentence saying what no longer fits, until the person picks another.
 *
 * @packageDocumentation
 */

import type { CalendarJson } from "@parison-api/core.world";
import { useDraft, useDraftPlaces, useLeftDraft } from "@parison/module-sdk";
import { Button, Input, Label, Select } from "@parison/ui";
import { TriangleAlert } from "lucide-react";
import { useId, useState } from "react";
import type { FocusEvent, KeyboardEvent, ReactElement } from "react";

import { useFocusLater } from "../../service/focus.ts";
import { ChangedMeanwhile, CommitInput, Refusal } from "../inherit/ui/CommitInput.tsx";
import type { Typed } from "../inherit/ui/CommitInput.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";

import { usePeriodName } from "./calendar.ts";
import { birthdayPicker, firstBirthday, LAST_DAY, readDay, readPeriod } from "./model/birthday.ts";
import type { BirthdayMisfit, PeriodChoice } from "./model/birthday.ts";
import type { BirthdayJson } from "./model/social.ts";

/** The place of a begun birthday among the document's drafts. */
const BEGUN = "birthday:begun";

/** The place of what was typed into a birthday someone removed, or gave up for the archetype's, meanwhile. */
const REMOVED = "birthday:removed";

/** What the places of a stored birthday's fields start with. */
const FIELD = "birthday:field:";

/** A birthday of the person's that the document does not have: both fields as typed. */
interface Begun {
  /** The season or month as typed. */
  readonly period: string;
  /** The day as typed. */
  readonly day: string;
}

/** What a begun birthday starts with. */
const UNTOUCHED: Begun = { period: "", day: "1" };

/** What the fields of a stored birthday hold unstored; a field without it, or one that was emptied, holds nothing. */
interface Unstored {
  /** The season or month as typed. */
  readonly period?: string | null;
  /** The day as typed. */
  readonly day?: string | null;
}

/**
 * Puts together what the person had typed into a birthday that is gone.
 *
 * @param unstored - what the fields held
 * @param stored - the birthday they were typed over; a part nobody knows any more is left out
 * @returns both fields, or `null` when nothing was typed
 */
function typedInto(unstored: Unstored, stored: { readonly period?: string; readonly day?: string }): Begun | null {
  const period = unstored.period?.trim() ?? "";
  const day = unstored.day?.trim() ?? "";
  if (period === "" && day === "") return null;
  return { period: period === "" ? (stored.period ?? "") : period, day: day === "" ? (stored.day ?? "") : day };
}

/** The properties of {@link Birthday}. */
export interface BirthdayProps {
  /** The birthday in effect, own or inherited, if any. */
  readonly birthday: BirthdayJson | undefined;
  /** The world's calendar, or `null` when the project has none. */
  readonly calendar: CalendarJson | null;
  /** Whether it is only shown. */
  readonly readOnly: boolean;
  /** Whether it is the archetype's: the document has none of its own a typed text could belong to. */
  readonly inherited: boolean;
  /** How often the person took the archetype's values themselves; what they typed goes each time. */
  readonly resets: number;
  /** The class of its text, quieter while the value is inherited. */
  readonly textClass: string;
  /**
   * Stores a new birthday, or none.
   *
   * @param update - makes the next birthday from the one stored at that moment; `null` removes it, and answering the
   *   stored one changes nothing
   * @param label - the undo step's label
   * @returns `false` when it was not taken and is still the person's to store
   */
  readonly onChange: (update: (stored: BirthdayJson | undefined) => BirthdayJson | null | undefined, label: string) => boolean;
}

/**
 * Shows and edits the birthday.
 *
 * @param props - the birthday, the calendar and how to store
 * @returns the field set
 */
export function Birthday(props: BirthdayProps): ReactElement {
  const { calendar, birthday, readOnly, inherited, resets, textClass, onChange } = props;
  const t = sectionMessages.useT();
  const baseId = useId();
  const focusLater = useFocusLater();
  const nameOf = usePeriodName();
  // A birthday begun without a calendar to choose from has no season yet, so the document takes none of it.
  const left = useLeftDraft(BEGUN);
  const [started, setBegun] = useState<Begun | null>(() => (left === undefined ? null : (JSON.parse(left) as Begun)));
  // One that nothing was typed into gives way to a birthday stored meanwhile.
  const begun = started !== null && birthday !== undefined && started.period === UNTOUCHED.period && started.day === UNTOUCHED.day ? null : started;
  // The season or month the person chose here themselves, for as long as it is the stored one.
  const [chosen, setChosen] = useState<string | null>(null);
  if (chosen !== null && chosen !== birthday?.period) setChosen(null);
  const choosePeriod = (key: string): boolean => {
    const taken = onChange((stored) => stored && { ...stored, period: key }, t("social.birthday"));
    if (taken) setChosen(key);
    return taken;
  };
  // What the fields hold unstored is known here too: a birthday someone else removes, or gives up for the archetype's,
  // takes its fields away.
  const own = inherited ? undefined : birthday;
  const leftPeriod = useLeftDraft(`${FIELD}period`);
  const leftDay = useLeftDraft(`${FIELD}day`);
  const leftRemoved = useLeftDraft(REMOVED);
  const [unstored, setUnstored] = useState<Unstored>(() => (own === undefined ? {} : { period: readLeft(leftPeriod)?.text, day: readLeft(leftDay)?.text }));
  const [seen, setSeen] = useState(own);
  const [held, setRemoved] = useState<Begun | null>(() => {
    const typed = { period: readLeft(leftPeriod)?.text, day: readLeft(leftDay)?.text };
    const gone = own === undefined ? typedInto(typed, { period: readLeft(leftDay)?.within ?? readLeft(leftPeriod)?.base, day: readLeft(leftDay)?.base }) : null;
    return gone ?? (leftRemoved === undefined ? null : (JSON.parse(leftRemoved) as Begun));
  });
  if (seen?.period !== own?.period || seen?.day !== own?.day) {
    setSeen(own);
    if (seen !== undefined && own === undefined) {
      const typed = typedInto(unstored, { period: seen.period, day: String(seen.day) });
      if (typed !== null) setRemoved(typed);
      setUnstored({});
    }
  }
  const [seenResets, setSeenResets] = useState(resets);
  if (seenResets !== resets) {
    setSeenResets(resets);
    setUnstored({});
    setRemoved(null);
  }
  const hold = (field: keyof Unstored, text: string | null): void => setUnstored((now) => (now[field] === text ? now : { ...now, [field]: text }));
  // Nothing is left to ask once the same birthday applies.
  const settled = held !== null && held.period === birthday?.period && held.day === String(birthday.day);
  if (settled) setRemoved(null);
  const removed = settled ? null : held;
  useDraft(REMOVED, removed === null ? null : { flush: () => false, text: JSON.stringify(removed) });
  const picker = birthdayPicker(calendar, birthday, nameOf);
  // A lock hides the fields for a while, so their text waits; without an own birthday they do not come back.
  useDraftPlaces(FIELD, own === undefined ? [] : readOnly ? null : picker.kind === "free" ? ["period", "day"] : ["day"]);
  const period: PeriodChoice | null = picker.kind === "calendar" ? picker.period : null;
  const misfit = picker.kind === "calendar" ? picker.misfit : null;
  const periodLabel = picker.kind === "free" ? t("social.period") : picker.periodKind === "MONTHS" ? t("social.month") : t("social.season");
  const add = (): void => {
    const first = firstBirthday(calendar);
    if (first === null) setBegun(UNTOUCHED);
    else onChange((stored) => stored ?? first, t("social.setBirthday"));
  };
  const clear = (): void => {
    // The person's own step: what they typed goes with the birthday.
    if (onChange(() => null, t("social.clearBirthday"))) setUnstored({});
  };
  const periodReason = (text: string): string | null => {
    const read = readPeriod(text);
    return typeof read === "string" ? t(read === "missing" ? "social.periodMissing" : "social.periodNotKey") : null;
  };
  const dayReason = (text: string, within: PeriodChoice | null): string | null => {
    const read = readDay(text, within);
    if (read === "notDay") return t("social.dayNotDay");
    if (read === "pastEnd") return t("social.dayPastEnd", { name: within?.name ?? "", days: within?.days ?? 0 });
    return read === "tooLarge" ? t("social.dayTooLarge", { last: LAST_DAY }) : null;
  };
  const storedText = birthday === undefined ? null : t("social.birthdayOn", { period: period?.name ?? birthday.period, day: birthday.day });
  const storeBegun = (over: boolean): boolean => {
    if (begun === null) return true;
    const named = readPeriod(begun.period);
    const day = readDay(begun.day, null);
    if (readOnly || (birthday !== undefined && !over) || typeof named === "string" || typeof day !== "number") return false;
    // Only the birthday the person was shown gives way to theirs; one stored since is asked about.
    let met = false;
    const taken = onChange((stored) => {
      met = stored !== undefined && (!over || stored.period !== birthday?.period || stored.day !== birthday.day);
      return met ? stored : { period: named.key, day };
    }, t("social.setBirthday"));
    if (!taken || met) return false;
    setBegun(null);
    return true;
  };
  const storeRemoved = (own: Begun): void => {
    const read = readPeriod(own.period);
    const day = readDay(own.day, null);
    if (typeof read === "string" || typeof day !== "number") {
      // Typed without a calendar: the person goes on with it in the fields of a birthday being added.
      setBegun(own);
    } else {
      // Only what the question named gives way; a birthday stored since is asked about again.
      let met = false;
      const taken = onChange((stored) => {
        met = stored?.period !== birthday?.period || stored?.day !== birthday?.day;
        return met ? stored : { period: read.key, day };
      }, t("social.setBirthday"));
      if (!taken || met) return;
    }
    setRemoved(null);
    focusLater(`${baseId}-day`);
  };
  useDraft(BEGUN, begun === null ? null : { flush: () => storeBegun(false), text: JSON.stringify(begun) });
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className={`text-ui mb-2 font-semibold ${textClass}`}>{t("social.birthday")}</legend>
      {begun !== null ? (
        <BegunBirthday
          baseId={baseId}
          begun={begun}
          stored={storedText}
          hint={t(calendar === null ? "social.periodHint" : "social.noPeriodsHint")}
          readOnly={readOnly}
          periodReason={periodReason}
          dayReason={(text) => dayReason(text, null)}
          onType={setBegun}
          onStore={storeBegun}
          onDiscard={() => setBegun(null)}
          focusLater={focusLater}
        />
      ) : birthday === undefined ? (
        removed !== null ? null : readOnly ? (
          <p className="text-ui text-text-secondary">{t("social.noBirthday")}</p>
        ) : (
          <Button id={`${baseId}-add`} variant="secondary" size="sm" className="self-start" onClick={add}>
            {t("social.setBirthday")}
          </Button>
        )
      ) : readOnly ? (
        <p className={`text-ui ${textClass}`}>{storedText}</p>
      ) : (
        <div className="flex flex-wrap items-start gap-3">
          <div className="flex flex-col gap-1">
            <Label htmlFor={`${baseId}-period`}>{periodLabel}</Label>
            {picker.kind === "free" ? (
              <>
                <CommitInput
                  id={`${baseId}-period`}
                  value={birthday.period}
                  describedBy={`${baseId}-period-hint`}
                  check={periodReason}
                  onCommit={(text) => {
                    const read = readPeriod(text);
                    return typeof read !== "string" && choosePeriod(read.key);
                  }}
                  draftKey={`${FIELD}period`}
                  onTyping={(text) => hold("period", text)}
                />
                <span id={`${baseId}-period-hint`} className="max-w-72 text-caption text-text-secondary">
                  {t(calendar === null ? "social.periodHint" : "social.noPeriodsHint")}
                </span>
              </>
            ) : (
              <Select
                id={`${baseId}-period`}
                value={birthday.period}
                className="w-64"
                aria-describedby={misfit?.kind === "period" ? `${baseId}-misfit` : undefined}
                options={picker.periods.map((choice) => ({ value: choice.key, label: choice.inCalendar ? choice.name : t("social.periodGone", { name: choice.name }) }))}
                onValueChange={(key) => {
                  if (key !== birthday.period) choosePeriod(key);
                }}
              />
            )}
          </div>
          <div className="flex flex-col gap-1">
            <Label htmlFor={`${baseId}-day`}>{t("social.day")}</Label>
            <CommitInput
              id={`${baseId}-day`}
              value={String(birthday.day)}
              numeric
              describedBy={misfit === null ? `${baseId}-day-hint` : `${baseId}-day-hint ${baseId}-misfit`}
              within={{ key: birthday.period, chosen: chosen === birthday.period, stored: storedText ?? "" }}
              check={(text) => dayReason(text, period)}
              onCommit={(text) => {
                const day = readDay(text, period);
                return typeof day === "number" && onChange((stored) => stored && { ...stored, day }, t("social.birthday"));
              }}
              draftKey={`${FIELD}day`}
              onTyping={(text) => hold("day", text)}
            />
            <span id={`${baseId}-day-hint`} className="text-caption text-text-secondary">
              {period?.days === null || period?.days === undefined ? "" : t("social.dayHint", { days: period.days })}
            </span>
          </div>
          <Button variant="ghost" size="sm" className="mt-6" onClick={clear}>
            {t("social.clearBirthday")}
          </Button>
        </div>
      )}
      {removed === null || begun !== null ? null : (
        <RemovedBirthday
          id={`${baseId}-removed`}
          removed={removed}
          calendar={calendar}
          stored={storedText}
          reasonOf={(within) => (calendar === null || calendar.periods.length === 0 ? null : (periodReason(removed.period) ?? dayReason(removed.day, within)))}
          onStore={readOnly ? null : () => storeRemoved(removed)}
          onDiscard={() => {
            setRemoved(null);
            focusLater(readOnly ? "social-title" : birthday === undefined ? `${baseId}-add` : `${baseId}-day`);
          }}
        />
      )}
      {misfit === null || begun !== null ? null : <Misfit id={`${baseId}-misfit`} misfit={misfit} />}
    </fieldset>
  );
}

/**
 * Reads what a field left with the document.
 *
 * @param left - the waiting text, if any
 * @returns what was typed and over what
 */
function readLeft(left: string | undefined): Typed | undefined {
  return left === undefined ? undefined : (JSON.parse(left) as Typed);
}

/** The properties of {@link RemovedBirthday}. */
interface RemovedBirthdayProps {
  /** The sentence's id. */
  readonly id: string;
  /** What the person had typed. */
  readonly removed: Begun;
  /** The world's calendar, or `null` when the project has none. */
  readonly calendar: CalendarJson | null;
  /** The birthday stored since, in words, or `null` while there is none. */
  readonly stored: string | null;
  /**
   * Says why what was typed cannot be stored.
   *
   * @param within - the season or month it was typed for
   * @returns the reason, or `null`
   */
  readonly reasonOf: (within: PeriodChoice | null) => string | null;
  /** Stores what was typed, or `null` while nothing can be stored. */
  readonly onStore: (() => void) | null;
  /** Drops what was typed. */
  readonly onDiscard: () => void;
}

/**
 * Says that the birthday was removed while the person typed into it, and asks whether theirs is stored or dropped.
 *
 * @param props - what was typed, what is stored, and the two answers
 * @returns the question
 */
function RemovedBirthday({ id, removed, calendar, stored, reasonOf, onStore, onDiscard }: RemovedBirthdayProps): ReactElement {
  const t = sectionMessages.useT();
  const picker = birthdayPicker(calendar, { period: removed.period, day: 1 }, usePeriodName());
  const within = picker.kind === "calendar" ? picker.period : null;
  const period = within?.name ?? removed.period;
  const reason = reasonOf(within);
  const mine = period === "" ? removed.day : removed.day === "" ? period : t("social.birthdayOn", { period, day: removed.day });
  const what = stored === null ? t("social.birthdayRemoved") : t("social.birthdayMeanwhile", { birthday: stored });
  return (
    <ChangedMeanwhile id={id} onStore={reason === null ? onStore : null} onDiscard={onDiscard}>
      {[what, t("social.birthdayTyped", { mine }), reason].filter((each) => each !== null).join(" ")}
    </ChangedMeanwhile>
  );
}

/** The properties of {@link BegunBirthday}. */
interface BegunBirthdayProps {
  /** What the fields' ids start with, the same as a stored birthday's, so focus finds them again. */
  readonly baseId: string;
  /** Both fields as typed. */
  readonly begun: Begun;
  /** The birthday stored meanwhile, in words, or `null` while there is none. */
  readonly stored: string | null;
  /** What to write as the season or month. */
  readonly hint: string;
  /** Whether nothing can be stored now; what was typed stays. */
  readonly readOnly: boolean;
  /**
   * Says why a season or month cannot be stored.
   *
   * @param text - the typed text
   * @returns the reason, or `null`
   */
  readonly periodReason: (text: string) => string | null;
  /**
   * Says why a day cannot be stored.
   *
   * @param text - the typed text
   * @returns the reason, or `null`
   */
  readonly dayReason: (text: string) => string | null;
  /**
   * Takes what the fields hold after each keystroke.
   *
   * @param begun - both fields
   */
  readonly onType: (begun: Begun) => void;
  /**
   * Stores the birthday once both fields can be stored.
   *
   * @param over - whether the person chose it over the one stored meanwhile
   * @returns whether it was stored
   */
  readonly onStore: (over: boolean) => boolean;
  /** Puts the begun birthday away. */
  readonly onDiscard: () => void;
  /** Moves the focus to a field after the next render. */
  readonly focusLater: (elementId: string) => void;
}

/**
 * A birthday being written without a calendar: it is stored once it names a season or month and a day, on Enter, when
 * the person leaves it, or when the page goes away. Until then it waits beside the document, which never reads as
 * saved meanwhile, and it outlasts a lock, another section and a birthday stored by someone else.
 *
 * @param props - both fields, what is stored, and the steps
 * @returns the form
 */
function BegunBirthday(props: BegunBirthdayProps): ReactElement {
  const { baseId, begun, stored, readOnly, onType, onStore, onDiscard } = props;
  const t = sectionMessages.useT();
  const [asked, setAsked] = useState({ period: begun.period !== "", day: true });
  const periodReason = asked.period ? props.periodReason(begun.period) : null;
  const dayReason = asked.day ? props.dayReason(begun.day) : null;
  const onEnter = (field: "period" | "day") => (event: KeyboardEvent<HTMLInputElement>): void => {
    if (event.key !== "Enter" || event.nativeEvent.isComposing) return;
    setAsked((now) => ({ ...now, [field]: true }));
    if (onStore(false)) props.focusLater(`${baseId}-${field}`);
  };
  const onLeave = (event: FocusEvent<HTMLDivElement>): void => {
    if (!event.currentTarget.contains(event.relatedTarget)) onStore(false);
  };
  return (
    <>
      <div className="flex flex-wrap items-start gap-3" onBlur={onLeave}>
        <div className="flex flex-col gap-1">
          <Label htmlFor={`${baseId}-period`}>{t("social.period")}</Label>
          <Input
            id={`${baseId}-period`}
            className="w-48"
            value={begun.period}
            readOnly={readOnly}
            aria-invalid={periodReason !== null ? true : undefined}
            aria-describedby={periodReason === null ? `${baseId}-period-hint` : `${baseId}-period-hint ${baseId}-period-problem`}
            onChange={(event) => onType({ ...begun, period: event.target.value })}
            onBlur={() => setAsked((now) => ({ ...now, period: now.period || begun.period !== "" }))}
            onKeyDown={onEnter("period")}
          />
          <span id={`${baseId}-period-hint`} className="max-w-72 text-caption text-text-secondary">
            {props.hint}
          </span>
          {periodReason === null ? null : <Refusal id={`${baseId}-period-problem`}>{periodReason}</Refusal>}
        </div>
        <div className="flex flex-col gap-1">
          <Label htmlFor={`${baseId}-day`}>{t("social.day")}</Label>
          <Input
            id={`${baseId}-day`}
            className="w-20"
            inputMode="numeric"
            value={begun.day}
            readOnly={readOnly}
            aria-invalid={dayReason !== null ? true : undefined}
            aria-describedby={dayReason === null ? undefined : `${baseId}-day-problem`}
            onFocus={() => setAsked((now) => ({ ...now, day: false }))}
            onChange={(event) => onType({ ...begun, day: event.target.value })}
            onBlur={() => setAsked((now) => ({ ...now, day: true }))}
            onKeyDown={onEnter("day")}
          />
          {dayReason === null ? null : <Refusal id={`${baseId}-day-problem`}>{dayReason}</Refusal>}
        </div>
        {stored === null ? (
          <Button variant="ghost" size="sm" className="mt-6" onClick={onDiscard}>
            {t("social.clearBirthday")}
          </Button>
        ) : null}
      </div>
      {stored === null ? null : (
        <ChangedMeanwhile
          id={`${baseId}-meanwhile`}
          onStore={
            readOnly
              ? null
              : () => {
                  setAsked({ period: true, day: true });
                  onStore(true);
                }
          }
          onDiscard={onDiscard}
        >
          {t("social.birthdayMeanwhile", { birthday: stored })}
        </ChangedMeanwhile>
      )}
    </>
  );
}

/** The properties of {@link Misfit}. */
interface MisfitProps {
  /** The sentence's id, for the fields it describes. */
  readonly id: string;
  /** What no longer fits. */
  readonly misfit: BirthdayMisfit;
}

/**
 * Says what of a stored birthday the calendar no longer has, and that it is kept.
 *
 * @param props - the id and the misfit
 * @returns the sentence
 */
function Misfit({ id, misfit }: MisfitProps): ReactElement {
  const t = sectionMessages.useT();
  return (
    <p id={id} className="text-caption flex items-start gap-1.5 text-text-secondary">
      <TriangleAlert aria-hidden className="mt-0.5 size-3.5 shrink-0 text-warning" />
      <span>{misfit.kind === "period" ? t("social.misfitPeriod", { name: misfit.key }) : t("social.misfitDay", { day: misfit.day, name: misfit.name, days: misfit.days })}</span>
    </p>
  );
}
