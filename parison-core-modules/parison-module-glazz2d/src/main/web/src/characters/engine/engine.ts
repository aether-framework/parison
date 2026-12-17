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
 * The engine values Glazz2D keeps on a character, as the browser reads and changes them: how fast the character walks
 * and runs, the box around its feet that collides with the world, and where its emote bubble sits.
 *
 * @remarks
 * The values mirror the server's aspect `core.glazz2d:engine`: the same fields, units, bounds and engine defaults, so
 * what the section accepts is exactly what the export writes. Text a person types is read or refused with a reason,
 * never clamped into range. A change touches only its own field and keeps every other key of the stored data, also
 * keys a later version adds; data that is not an object is never replaced.
 *
 * @packageDocumentation
 */

/** The payload type of the aspect on a character. */
export const ENGINE_PAYLOAD = "core.glazz2d:engine";

/** The data version of the aspect this code reads and writes. */
export const ENGINE_VERSION = 1;

/** A field of the aspect, by the key it is stored under. */
export type EngineField = "walk_speed" | "run_speed" | "foot_width" | "foot_height" | "emote_x" | "emote_y";

/** What a field accepts and what the engine uses without it. */
export interface FieldRule {
  /** The key the value is stored under. */
  readonly field: EngineField;
  /** Whether the value may have a fraction (`decimal`) or is a whole number of pixels (`whole`). */
  readonly kind: "decimal" | "whole";
  /** The smallest value accepted. */
  readonly min: number;
  /** The largest value accepted. */
  readonly max: number;
  /** The unit, shown beside the value. */
  readonly unit: "px/s" | "px";
  /** The engine's value when the character sets none, or `null` for the engine's own place (the emote). */
  readonly engine: number | null;
}

/** The highest speed the aspect accepts, in pixels per second. */
export const MAX_SPEED = 960;

/** The largest foot box side and emote offset the aspect accepts, in pixels. */
export const MAX_OFFSET = 256;

/** The fields in the order the section shows them. */
export const FIELDS: readonly FieldRule[] = [
  { field: "walk_speed", kind: "decimal", min: 1, max: MAX_SPEED, unit: "px/s", engine: 60 },
  { field: "run_speed", kind: "decimal", min: 1, max: MAX_SPEED, unit: "px/s", engine: 120 },
  { field: "foot_width", kind: "whole", min: 1, max: MAX_OFFSET, unit: "px", engine: 10 },
  { field: "foot_height", kind: "whole", min: 1, max: MAX_OFFSET, unit: "px", engine: 4 },
  { field: "emote_x", kind: "whole", min: -MAX_OFFSET, max: MAX_OFFSET, unit: "px", engine: null },
  { field: "emote_y", kind: "whole", min: -MAX_OFFSET, max: MAX_OFFSET, unit: "px", engine: null },
];

/**
 * Returns the rule of a field.
 *
 * @param field - the field
 * @returns its rule
 */
export function ruleOf(field: EngineField): FieldRule {
  return FIELDS.find((rule) => rule.field === field) as FieldRule;
}

/**
 * What a field holds: an own value the engine uses, nothing (the engine's value applies), or a stored value the
 * engine does not use because it is no number of the right kind or out of range.
 */
export type FieldState =
  | { readonly kind: "own"; readonly value: number }
  | { readonly kind: "engine"; readonly value: number | null }
  | { readonly kind: "unfit"; readonly raw: unknown; readonly value: number | null };

/** The aspect's data as the section shows it. */
export interface EngineView {
  /** Whether the data can be shown and changed; `false` for data that is not an object. */
  readonly readable: boolean;
  /** What each field holds. */
  readonly fields: Readonly<Record<EngineField, FieldState>>;
}

/**
 * Tells whether a value is a plain object.
 *
 * @param value - the value
 * @returns whether it is a plain object
 */
function isRecord(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Tells whether a stored value is one the engine uses for a field.
 *
 * @param rule - the field's rule
 * @param value - the stored value
 * @returns whether it fits
 */
function fits(rule: FieldRule, value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value) && (rule.kind === "decimal" || Number.isInteger(value)) && value >= rule.min && value <= rule.max;
}

/**
 * Reads the aspect's data.
 *
 * @param data - the stored data; `null` or `undefined` reads as no own values
 * @returns what each field holds
 *
 * @example
 * ```ts
 * readEngine({ walk_speed: 75 }).fields.walk_speed; // { kind: "own", value: 75 }
 * readEngine({ walk_speed: 75 }).fields.run_speed;  // { kind: "engine", value: 120 }
 * ```
 */
export function readEngine(data: unknown): EngineView {
  const readable = data === null || data === undefined || isRecord(data);
  const record = isRecord(data) ? data : {};
  const fields = Object.fromEntries(
    FIELDS.map((rule): [EngineField, FieldState] => {
      if (!Object.hasOwn(record, rule.field)) {
        return [rule.field, { kind: "engine", value: rule.engine }];
      }
      const value = record[rule.field];
      return [rule.field, fits(rule, value) ? { kind: "own", value } : { kind: "unfit", raw: value, value: rule.engine }];
    }),
  ) as Record<EngineField, FieldState>;
  return { readable, fields };
}

/** The values the engine uses for a character, as the export writes them. */
export interface EngineValues {
  /** The walk speed, in pixels per second. */
  readonly walkSpeed: number;
  /** The run speed, in pixels per second. */
  readonly runSpeed: number;
  /** The foot box's width, in pixels. */
  readonly footWidth: number;
  /** The foot box's height, in pixels. */
  readonly footHeight: number;
  /** The emote bubble's offset to the right of the foot point, or `null` for the engine's place above the head. */
  readonly emoteX: number | null;
  /** The emote bubble's offset below the foot point, or `null` for the engine's place above the head. */
  readonly emoteY: number | null;
}

/**
 * Returns the values the engine uses: the own ones that fit, the engine's for the rest.
 *
 * @param data - the stored data, or anything else for the engine's values
 * @returns the values
 */
export function engineValues(data: unknown): EngineValues {
  const fields = readEngine(isRecord(data) ? data : null).fields;
  const value = (field: EngineField): number | null => fields[field].value;
  return {
    walkSpeed: value("walk_speed") ?? 60,
    runSpeed: value("run_speed") ?? 120,
    footWidth: value("foot_width") ?? 10,
    footHeight: value("foot_height") ?? 4,
    emoteX: value("emote_x"),
    emoteY: value("emote_y"),
  };
}

/** Why typed text was not taken. */
export type Refusal = "empty" | "notNumber" | "notWhole" | "range";

/** The typed text, read as a value or refused with the reason. */
export type Parsed = { readonly ok: true; readonly value: number } | { readonly ok: false; readonly reason: Refusal; readonly text: string };

/** A plain decimal number: digits with at most one decimal point, an optional sign. */
const NUMBER = /^[+-]?(?:\d+(?:\.\d*)?|\.\d+)$/;

/**
 * Reads text a person typed into a field. A comma counts as the decimal sign; grouping signs, exponents and other
 * spellings are refused rather than guessed.
 *
 * @param rule - the field's rule
 * @param text - the typed text
 * @returns the value, or why it is refused; a value outside the field's range is refused, never clamped
 *
 * @example
 * ```ts
 * parseField(ruleOf("walk_speed"), "72,5"); // { ok: true, value: 72.5 }
 * parseField(ruleOf("walk_speed"), "1200"); // { ok: false, reason: "range", text: "1200" }
 * ```
 */
export function parseField(rule: FieldRule, text: string): Parsed {
  const trimmed = text.trim();
  if (trimmed === "") {
    return { ok: false, reason: "empty", text };
  }
  const plain = trimmed.includes(",") && !trimmed.includes(".") ? trimmed.replace(",", ".") : trimmed;
  if (!NUMBER.test(plain)) {
    return { ok: false, reason: "notNumber", text };
  }
  const value = Number(plain) + 0;
  if (rule.kind === "whole" && !Number.isInteger(value)) {
    return { ok: false, reason: "notWhole", text };
  }
  if (value < rule.min || value > rule.max) {
    return { ok: false, reason: "range", text };
  }
  return { ok: true, value };
}

/**
 * Writes a number for a field, in the person's language and without grouping, so it reads back as the same value.
 *
 * @param value - the number
 * @param language - the language, as a BCP 47 tag
 * @returns the text, such as `72,5` in German
 */
export function formatNumber(value: number, language: string): string {
  try {
    return new Intl.NumberFormat(language, { useGrouping: false, maximumFractionDigits: 3 }).format(value);
  } catch {
    return String(value);
  }
}

/**
 * Sets one field, keeping every other key of the data.
 *
 * @param current - the stored data; `null` or `undefined` starts an empty object
 * @param field - the field
 * @param value - its new value, already checked
 * @returns the new data; `current` itself when it is something other than an object, which is never replaced
 */
export function withField(current: unknown, field: EngineField, value: number): unknown {
  if (current === null || current === undefined) {
    return { [field]: value };
  }
  return isRecord(current) ? { ...current, [field]: value } : current;
}

/**
 * Removes one field, so the engine's value applies again; every other key stays.
 *
 * @param current - the stored data
 * @param field - the field
 * @returns the new data; `current` itself when it holds no such field or is not an object
 */
export function withoutField(current: unknown, field: EngineField): unknown {
  if (!isRecord(current) || !Object.hasOwn(current, field)) {
    return current;
  }
  return Object.fromEntries(Object.entries(current).filter(([key]) => key !== field));
}
