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
 * The extension API of the World module in the browser, published as the types-only package `@parison-api/core.world`:
 * the stored shapes of the world settings and of conditions, the shared clock of a project, and the components other
 * modules embed: the condition field, the time control and the editors of the world's field types.
 *
 * @remarks
 * A reference holds the world settings document and the stable id of the flag or variable, never its key, so a
 * renamed flag keeps every reference to it.
 *
 * ```ts
 * import type { FlagRef } from "@parison-api/core.world";
 *
 * const metMayor: FlagRef = { world: { document: worldId }, flag: flagId };
 * ```
 *
 * A module whose field schema holds a condition registers the world's field so its forms edit it:
 *
 * ```tsx
 * const ConditionField = (props: FieldEditorProps) => (
 *   <ProvidedOutlet slot="core.world/condition-field@1" props={props} absent={<p>{t("needsWorld")}</p>} />
 * );
 * <FieldEditorsProvider editors={{ "core.world/condition": ConditionField }}>…</FieldEditorsProvider>
 * ```
 *
 * @packageDocumentation
 */

import type { ProvidedComponent } from "@parison/module-sdk";

/** A reference to a document, as every module stores it. */
export interface DocumentRefJson {
  /** The document's id. */
  readonly document: string;
}

/** A reference to a flag of the game: the world settings document and the flag's stable id. */
export interface FlagRef {
  /** The world settings document that declares the flag. */
  readonly world: DocumentRefJson;
  /** The flag's stable id. */
  readonly flag: string;
}

/** A reference to a variable of the game: the world settings document and the variable's stable id. */
export interface VariableRef {
  /** The world settings document that declares the variable. */
  readonly world: DocumentRefJson;
  /** The variable's stable id. */
  readonly variable: string;
}

/** The id of a kind of test a condition makes, `<module id>/<name>`, such as `core.world/season`. */
export type ConditionTermId = `${string}/${string}`;

/** A text in the module's own language with its translations by language tag, as the server describes it. */
export interface LocalizedTextJson {
  /** The text in the module's own language. */
  readonly text: string;
  /** The translations by BCP 47 tag. */
  readonly translations: Readonly<Record<string, string>>;
}

// ----- settings -----

/** The game day: the clock minute it starts at (0 to 1439) and the minute it ends at, up to a day later (29:00 is 1740). */
export interface DayWindowJson {
  /** The clock minute the day starts at. */
  readonly start: number;
  /** The minute the day ends at, after `start` and at most 1440 minutes after it. */
  readonly end: number;
}

/** A day of the game's week. */
export interface WeekdayJson {
  /** The key conditions store: lower-case letters, digits and hyphens. */
  readonly key: string;
  /** The day's name. */
  readonly name: string;
}

/** A season or month of the game's year. */
export interface PeriodJson {
  /** The key conditions store. */
  readonly key: string;
  /** Its name. */
  readonly name: string;
  /** How many days it lasts, at least one. */
  readonly days: number;
}

/** Whether the parts of the year are seasons or months. */
export type PeriodKindJson = "SEASONS" | "MONTHS";

/** The game's calendar. */
export interface CalendarJson {
  /** When a game day begins and ends. */
  readonly day: DayWindowJson;
  /** The days of the week in order, at least one. */
  readonly weekdays: readonly WeekdayJson[];
  /** Whether the periods are seasons or months. */
  readonly periodKind: PeriodKindJson;
  /** The periods of the year in order; empty for a game without seasons or months. */
  readonly periods: readonly PeriodJson[];
  /**
   * How many real seconds one game minute lasts in the game, above 0 and at most 60; absent for the default of 0.7.
   * A simulation of the world, such as a character's walk, takes as long as it does in the game.
   */
  readonly secondsPerMinute?: number;
}

/** The type of a variable. */
export type VariableTypeJson = "INTEGER" | "DECIMAL" | "TEXT";

/** The value of a variable: a whole number, a decimal or a text. */
export type VariableValueJson = { readonly integer: number } | { readonly decimal: number } | { readonly text: string };

/** A flag the game remembers: on or off. */
export interface FlagDeclarationJson {
  /** The stable id references hold. */
  readonly id: string;
  /** The key the game's code reads: a lower-case letter, then letters, digits and underscores. */
  readonly key: string;
  /** What the flag means, for the people who use it. */
  readonly description: string;
  /** Whether the flag is on when a game starts. */
  readonly start: boolean;
}

/** A variable the game remembers. */
export interface VariableDeclarationJson {
  /** The stable id references hold. */
  readonly id: string;
  /** The key the game's code reads. */
  readonly key: string;
  /** The variable's type. */
  readonly type: VariableTypeJson;
  /** What the variable means. */
  readonly description: string;
  /** Its value when a game starts, of its type. */
  readonly start: VariableValueJson;
}

/** Where a map variant dimension takes its value from. */
export type VariantSourceJson = "PERIOD" | "WEEKDAY" | "INPUT" | "FLAG";

/** A map variant dimension that follows the world, such as the season variant following the calendar. */
export interface VariantBindingJson {
  /** The map's variant dimension, such as `season`. */
  readonly dimension: string;
  /** What it follows. */
  readonly source: VariantSourceJson;
  /** The situation input's id for `INPUT`, the flag's id for `FLAG`; absent otherwise. */
  readonly name?: string;
}

/** The content of the project's world settings document. */
export interface WorldSettingsJson {
  /** The calendar. */
  readonly calendar: CalendarJson;
  /** The flags. */
  readonly flags: readonly FlagDeclarationJson[];
  /** The variables. */
  readonly variables: readonly VariableDeclarationJson[];
  /** The map variant dimensions that follow the world. */
  readonly bindings: readonly VariantBindingJson[];
}

// ----- conditions -----

/** Whom a term asks about: the character the condition belongs to, the place, the player or a named character. */
export type SubjectJson = "this" | "here" | "player" | { readonly character: DocumentRefJson };

/** A test of one thing, such as "after 18:00"; its parameters are those of its term. */
export interface TermConditionJson {
  /** The term's id. */
  readonly term: ConditionTermId;
  /** Whom it asks about. */
  readonly subject: SubjectJson;
  /** The term's parameters; left out when there are none. */
  readonly params?: Readonly<Record<string, unknown>>;
}

/**
 * A condition as other modules store it: all of some conditions, any of them, the opposite of one, or a term.
 *
 * @remarks
 * Conditions nest at most 32 deep in storage. A term that cannot be decided, such as one whose module is not
 * installed, comes out unknown with its reason; it never fails the whole condition silently.
 */
export type ConditionJson =
  | { readonly all: readonly ConditionJson[] }
  | { readonly any: readonly ConditionJson[] }
  | { readonly not: ConditionJson }
  | TermConditionJson;

/** The outcome of a condition: true, false, or unknown when it cannot be decided. */
export type TruthJson = "TRUE" | "FALSE" | "UNKNOWN";

/** Why a condition came out as it did, in the shape of the condition. */
export interface ExplanationJson {
  /** The outcome of this part. */
  readonly truth: TruthJson;
  /** Why, in the person's words. */
  readonly reason: LocalizedTextJson;
  /** The term's id for a term; absent for all, any and not. */
  readonly term?: string;
  /** The explanations of the combined conditions, in their order. */
  readonly parts: readonly ExplanationJson[];
}

// ----- the clock -----

/**
 * A moment of the game: the game day, counted from the first, and the minute since midnight of that day's date, from
 * 0 to 2879, so a day running from 05:00 to 29:00 keeps its night hours on the same day.
 */
export interface GameTimeJson {
  /** The game day, counted from 0. */
  readonly day: number;
  /** The minute since the day's midnight, 0 to 2879. */
  readonly minute: number;
}

/** What the shared clock of a project shows: a moment and what is assumed about the game at it. */
export interface WorldMoment {
  /** The moment. */
  readonly time: GameTimeJson;
  /** Whether the clock runs. */
  readonly playing: boolean;
  /** How many game minutes pass in a second while it runs. */
  readonly speed: number;
  /** Flags set differently from their start, by flag id. */
  readonly flags: Readonly<Record<string, boolean>>;
  /** Variables set differently from their start, by variable id. */
  readonly variables: Readonly<Record<string, VariableValueJson>>;
  /** Chosen values of situation inputs such as the weather, by input id `<module>/<name>`. */
  readonly inputs: Readonly<Record<string, string>>;
}

/**
 * The shared clock of a project (`core.world/clock@1`): one simulated moment every view of the project follows, so
 * the map, the characters' schedules and the time control all show the same hour.
 *
 * @remarks
 * The clock lives in the browser for as long as the project is open and is nobody's data; nothing is saved. Read it in
 * effects and listen with {@link WorldClock.subscribe}.
 *
 * @example
 * ```ts
 * const clock = useService("core.world/clock@1");
 * useEffect(() => clock?.subscribe(() => setMoment(clock.moment())), [clock]);
 * ```
 */
export interface WorldClock {
  /**
   * Returns the moment now; the same object until it changes.
   *
   * @returns the moment
   */
  readonly moment: () => WorldMoment;
  /**
   * Listens for every change of the moment.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
  /**
   * Goes to a moment; a moment before the first morning (day 0 at the start of the day) goes to the first morning.
   *
   * @param time - the moment; a minute outside 0 to 2879 or a fractional value is ignored
   */
  readonly setTime: (time: GameTimeJson) => void;
  /**
   * Moves the clock forward, or backward for a negative count, carrying into the next or previous day, and never before
   * the first morning.
   *
   * @param minutes - the game minutes, a whole number
   */
  readonly advance: (minutes: number) => void;
  /**
   * Starts or stops the clock.
   *
   * @param playing - whether it runs
   */
  readonly setPlaying: (playing: boolean) => void;
  /**
   * Sets how fast the clock runs.
   *
   * @param speed - game minutes per second, from 1 to 1440
   */
  readonly setSpeed: (speed: number) => void;
  /**
   * Assumes a flag's value, or its start value again for `null`.
   *
   * @param id - the flag's id
   * @param value - on or off, or `null`
   */
  readonly setFlag: (id: string, value: boolean | null) => void;
  /**
   * Assumes a variable's value, or its start value again for `null`.
   *
   * @param id - the variable's id
   * @param value - the value, or `null`
   */
  readonly setVariable: (id: string, value: VariableValueJson | null) => void;
  /**
   * Chooses a situation input's value, or its initial choice again for `null`.
   *
   * @param id - the input's id, `<module>/<name>`
   * @param value - the choice, or `null`
   */
  readonly setInput: (id: string, value: string | null) => void;
}

/**
 * The calendar of a project's world (`core.world/calendar@1`): its weekdays, its seasons or months with their days, and
 * its day window, for editors that ask for a day of the year.
 *
 * @remarks
 * The calendar follows the world document: read it in effects and listen with {@link WorldCalendar.subscribe}.
 *
 * @example
 * ```ts
 * const calendar = useService("core.world/calendar@1");
 * const periods = useSyncExternalStore(
 *   (listener) => calendar?.subscribe(listener) ?? (() => undefined),
 *   () => calendar?.calendar()?.periods ?? [],
 * );
 * ```
 */
export interface WorldCalendar {
  /**
   * Returns the world's calendar; the same object until it changes.
   *
   * @returns the calendar, or `null` until the world is read or when the project has no world document
   */
  readonly calendar: () => CalendarJson | null;
  /**
   * Listens for every change of the calendar.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
  /**
   * Returns how a season or month reads in a language: a season that keeps the stock name of its key reads in that
   * language, every other one keeps the name the project gave it. Show this instead of `period.name`, and store the
   * key.
   *
   * @param period - the season or month
   * @param language - the language tag, such as `useLanguage()` answers
   * @returns the name to show
   * @defaultValue absent before version 1.1 of the service: show `period.name`
   */
  readonly periodName?: (period: Pick<PeriodJson, "key" | "name">, language: string) => string;
}

/** A flag of the project's world. */
export interface WorldFlag {
  /** What a document stores to name the flag. */
  readonly ref: FlagRef;
  /** The key the game's code reads. */
  readonly key: string;
  /** What the flag means, for the people who use it. */
  readonly description: string;
  /** Whether the flag is on when a game starts. */
  readonly start: boolean;
}

/**
 * The flags of a project's world (`core.world/flags@1`), for a module whose documents name flags and that shows or
 * checks those names. To let a person choose a flag, embed `core.world/field-editor@1` instead.
 *
 * @remarks
 * The flags follow the world document: read them in effects and listen with {@link WorldFlags.subscribe}. A stored
 * {@link FlagRef} that is not among them names a flag that was removed or that the person may not see.
 *
 * @example
 * ```ts
 * const world = useService("core.world/flags@1");
 * const flags = useSyncExternalStore(world?.subscribe ?? (() => () => undefined), () => world?.flags() ?? null);
 * const key = flags?.find((flag) => flag.ref.flag === stored.flag && flag.ref.world.document === stored.world.document)?.key;
 * ```
 */
export interface WorldFlags {
  /**
   * Returns the flags in the order of the world; the same object until one changes.
   *
   * @returns the flags, none for a project without a world, or `null` until the world is read
   */
  readonly flags: () => readonly WorldFlag[] | null;
  /**
   * Listens for every change of the flags.
   *
   * @param listener - called after a change
   * @returns stops listening
   */
  readonly subscribe: (listener: () => void) => () => void;
}

// ----- provided components -----

/** The properties of the time control (`core.world/time-control@1`), which plays the project's shared clock. */
export interface TimeControlProps {
  /**
   * A single line for a toolbar or a status bar instead of the full control.
   *
   * @defaultValue false
   */
  readonly compact?: boolean;
}

/**
 * The properties of the condition field (`core.world/condition-field@1`). They are the field editor properties of
 * `@parison/module-sdk`, so a field editor passes its own properties straight through.
 *
 * @remarks
 * When someone else deletes a test while the person types in it, the field keeps it with the text and asks whether to
 * keep it. The embedder does nothing for this but hand over the value of its document and store what `onChange` gives
 * it. Give each condition a field of its own, with a React `key` where the same place shows one after another, or the
 * field takes the second condition for a change of the first. A test directly in the condition also waits across pages once {@link ConditionFieldProps.place} is given; one in
 * nested alternatives waits while the field is on the page.
 */
export interface ConditionFieldProps {
  /** The stored condition, `undefined` for none, which means "always". */
  readonly value: unknown;
  /**
   * Hears every change the person makes; the value is always a {@link ConditionJson}.
   *
   * @param value - the new condition
   */
  readonly onChange: (value: unknown) => void;
  /** Removes the condition, so it holds always; without it the field offers no "remove all". */
  readonly onClear?: () => void;
  /**
   * The question the condition answers, as the field's heading, such as "When does this plan set apply?".
   *
   * @defaultValue "When does this hold?", in the person's language
   */
  readonly question?: string;
  /** The id the field's label points at. */
  readonly id?: string;
  /** The ids that describe the field, for `aria-describedby`. */
  readonly describedBy?: string;
  /** Whether the value breaks a rule of the field. */
  readonly invalid?: boolean;
  /** Whether the condition can only be read. */
  readonly readOnly?: boolean;
  /**
   * Whom the condition's terms may ask about, in the order offered; the first is the default.
   *
   * @defaultValue `["here", "player"]`
   */
  readonly subjects?: readonly ("this" | "here" | "player")[];
  /**
   * The place under which a test that waits for the person's answer stays with the document while the field is not on
   * the page, as a key of `useDraft` of `@parison/module-sdk`; unique within the document, such as
   * `"plan:" + plan.id`. Read once, when the field mounts.
   *
   * @defaultValue absent: such a test waits only while the field is on the page
   */
  readonly place?: string;
}

/** Whether a change puts a value in place of the one before it, or adds to it. */
export type ChangeJson = "set" | "add";

/** Switches a flag on or off. */
export interface FlagEffectJson {
  /** The kind. */
  readonly set: "flag";
  /** The flag. */
  readonly flag: FlagRef;
  /** Whether it is on afterwards. */
  readonly value: boolean;
}

/** Gives a variable a value, or adds to the one it has. */
export interface VariableEffectJson {
  /** The kind. */
  readonly set: "variable";
  /** The variable. */
  readonly variable: VariableRef;
  /** How the value is meant. */
  readonly change: ChangeJson;
  /** The value, or how much is added. */
  readonly value: VariableValueJson;
}

/** Chooses a situation input, such as the weather. */
export interface InputEffectJson {
  /** The kind. */
  readonly set: "input";
  /** The input, `<module>/<name>`. */
  readonly input: string;
  /** The choice. */
  readonly value: string;
}

/** Moves the time within the same game day. */
export interface TimeEffectJson {
  /** The kind. */
  readonly set: "time";
  /** Minutes after midnight, 0 to 2879: from 1440 on it is the night after the day. */
  readonly minute: number;
}

/** What a module knows about the game, such as how many carrots the player carries. */
export interface FactKeyJson {
  /** What the fact tells, `<module id>:<name>`. */
  readonly kind: string;
  /** What it is about, in the module's own words. */
  readonly subject: string;
  /** Whether it counts something, so it is a whole number and never below zero. */
  readonly count?: boolean;
}

/** Changes a fact of a module. */
export interface FactEffectJson {
  /** The kind. */
  readonly set: "fact";
  /** The fact. */
  readonly fact: FactKeyJson;
  /** How the value is meant. */
  readonly change: ChangeJson;
  /** The value, or how much is added. */
  readonly value: VariableValueJson;
}

/** A change of a kind this version does not know; whoever stores it keeps it as it is. */
export interface OtherEffectJson {
  /** The kind. */
  readonly set: string;
}

/** One change of the game: what a scene, a conversation or an item does to it, as documents store it. */
export type EffectJson = FlagEffectJson | VariableEffectJson | InputEffectJson | TimeEffectJson | FactEffectJson | OtherEffectJson;

/**
 * The properties of the field that edits what changes (`core.world/effect-field@1`).
 *
 * @example
 * ```tsx
 * <ProvidedOutlet
 *   slot="core.world/effect-field@1"
 *   props={{ value: step.effects, onChange: (effects) => edit({ ...step, effects }) }}
 * />
 * ```
 */
export interface EffectFieldProps {
  /** The stored list of {@link EffectJson}, in the order the changes happen; `undefined` for none. */
  readonly value: unknown;
  /**
   * Hears every change the person makes. Entries the field does not know are in the list as they were stored.
   *
   * @param value - the new list
   */
  readonly onChange: (value: readonly EffectJson[]) => void;
  /**
   * The question the list answers, as the field's heading, such as "What changes when Mira has said this?".
   *
   * @defaultValue "What changes in the game?", in the person's language
   */
  readonly question?: string;
  /** The id the field's label points at. */
  readonly id?: string;
  /** The ids that describe the field, for `aria-describedby`. */
  readonly describedBy?: string;
  /** Whether the list can only be read. */
  readonly readOnly?: boolean;
}

/** The custom field types of the World module, whose editors `core.world/field-editor@1` provides. */
export type WorldFieldTypeId =
  | "core.world/condition"
  | "core.world/weekdays"
  | "core.world/periods"
  | "core.world/flag"
  | "core.world/variable"
  | "core.world/variable-value"
  | "core.world/location";

/**
 * The properties of the editor of the world's field types (`core.world/field-editor@1`): the field editor properties
 * of `@parison/module-sdk`, of which the editor reads these.
 */
export interface WorldFieldEditorProps extends ConditionFieldProps {
  /** The type at this place; its `custom` id picks the editor. */
  readonly type: { readonly kind: string; readonly custom?: string };
}

declare module "@parison/module-sdk" {
  interface SlotTypes {
    /** The field that edits a condition. */
    "core.world/condition-field@1": ProvidedComponent<ConditionFieldProps>;
    /** The field that edits what changes in the game. */
    "core.world/effect-field@1": ProvidedComponent<EffectFieldProps>;
    /** The control that plays the project's shared clock. */
    "core.world/time-control@1": ProvidedComponent<TimeControlProps>;
    /** The editors of the world's field types. */
    "core.world/field-editor@1": ProvidedComponent<WorldFieldEditorProps>;
  }

  interface ServiceTypes {
    /** The project's shared clock, version 1.0. */
    "core.world/clock@1": WorldClock;
    /** The calendar of the project's world, version 1.0. */
    "core.world/calendar@1": WorldCalendar;
    /** The flags of the project's world, version 1.0. */
    "core.world/flags@1": WorldFlags;
  }
}
