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
 * The state of a settings form that follows the stored values and keeps what is typed: over a newer load, a reload
 * and an expired session, until it is saved or given up.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef, useState } from "react";

import { forgetText, keepText, keptText } from "@/session/keptText";

/** What a field of such a form holds. */
export type FieldValue = string | boolean | readonly string[];

/** A settings form. */
export interface KeptForm<T> {
  /** The values to show: what is typed, else what is stored. */
  readonly values: T;
  /** Whether anything typed differs from what is stored. */
  readonly dirty: boolean;
  /** The typed fields whose stored value changed since they were first typed, with what is stored now. */
  readonly moved: Partial<T>;
  /**
   * Changes fields.
   *
   * @param change - the fields with what they hold now
   */
  readonly set: (change: Partial<T>) => void;
  /**
   * Gives up what was typed where it still is what was sent; what was typed since stays. Call it once the stored
   * values hold what was sent.
   *
   * @param sent - the values that were saved
   */
  readonly settle: (sent: T) => void;
  /** Gives up everything typed and what is kept of it. */
  readonly discard: () => void;
}

/**
 * Tells whether a field holds the same.
 *
 * @param one - a value
 * @param other - another
 * @returns `true` when it does; white space around a text does not count
 */
function same(one: FieldValue | undefined, other: FieldValue | undefined): boolean {
  return typeof one === "string" && typeof other === "string" ? one.trim() === other.trim() : JSON.stringify(one) === JSON.stringify(other);
}

/**
 * Reads what was kept of a form, leaving out what does not fit its fields.
 *
 * @param name - the form's name
 * @param stored - the stored values
 * @returns the typed fields
 */
function readKept<T extends Record<keyof T, FieldValue>>(name: string, stored: T): Partial<T> {
  try {
    const kept = JSON.parse(keptText(name) ?? "{}") as Record<string, unknown> | null;
    return Object.fromEntries((Object.keys(stored) as (keyof T & string)[]).flatMap((field) => {
      const value = kept?.[field];
      const fits = Array.isArray(stored[field])
        ? Array.isArray(value) && value.every((one) => typeof one === "string")
        : value !== undefined && typeof value === typeof stored[field];
      return fits ? [[field, value]] : [];
    })) as Partial<T>;
  } catch {
    return {};
  }
}

/** The key, kept with the typed fields, under which the values the typing started from are kept. */
const BASES = "~bases";

/**
 * Reads the values the kept typing started from.
 *
 * @param name - the form's name
 * @param typed - the typed fields
 * @param stored - the stored values
 * @returns for each typed field what was stored when it was first typed; what is stored now where that was not kept
 */
function readBases<T extends Record<keyof T, FieldValue>>(name: string, typed: Partial<T>, stored: T): Partial<T> {
  let kept: Record<string, unknown> = {};
  try {
    const bases = (JSON.parse(keptText(name) ?? "{}") as Record<string, unknown> | null)?.[BASES];
    kept = typeof bases === "object" && bases !== null ? (bases as Record<string, unknown>) : {};
  } catch {
    kept = {};
  }
  return Object.fromEntries(Object.keys(typed).map((field) => {
    const base = kept[field];
    const fits = Array.isArray(stored[field as keyof T]) ? Array.isArray(base) && base.every((one) => typeof one === "string") : base !== undefined && typeof base === typeof stored[field as keyof T];
    return [field, fits ? base : stored[field as keyof T]];
  })) as Partial<T>;
}

/**
 * Keeps the state of a settings form.
 *
 * @remarks
 * A field nobody touched follows the stored value, so a newer load never shows as the person's own change and is
 * never sent back. The fields must stay the same from render to render.
 *
 * @example
 * ```tsx
 * const form = useKeptForm("legal-settings", { contact: settings.securityContact ?? "", tokens: settings.gateTokens });
 * useUnsaved(t("title"), form.dirty, form.discard);
 * return <Input value={form.values.contact} onChange={(event) => form.set({ contact: event.target.value })} />;
 * ```
 *
 * @param name - the name what is typed is kept under
 * @param stored - the stored values, by field
 * @returns the form
 */
export function useKeptForm<T extends Record<keyof T, FieldValue>>(name: string, stored: T): KeptForm<T> {
  const [typed, setTyped] = useState<Partial<T>>(() => readKept(name, stored));
  const latest = useRef(typed);
  // What was stored when a field was first typed: a later difference is someone else's change.
  const [shownBases, setShownBases] = useState<Partial<T>>(() => readBases(name, typed, stored));
  const bases = useRef(shownBases);
  const here = useRef(true);
  useEffect(() => {
    here.current = true;
    return () => {
      here.current = false;
    };
  }, []);
  const apply = useCallback((next: Partial<T>) => {
    // A form that is gone must not write over what its successor keeps.
    if (!here.current) {
      return;
    }
    latest.current = next;
    bases.current = Object.fromEntries(Object.entries(bases.current).filter(([field]) => field in next)) as Partial<T>;
    setShownBases(bases.current);
    setTyped(next);
    if (Object.keys(next).length === 0) {
      forgetText(name);
    } else {
      keepText(name, JSON.stringify({ ...next, [BASES]: bases.current }));
    }
  }, [name]);
  const set = (change: Partial<T>): void => {
    // A field put back to the stored value follows it again.
    const next = Object.entries({ ...latest.current, ...change }).filter(([field, value]) => JSON.stringify(value) !== JSON.stringify(stored[field as keyof T]));
    for (const [field] of next) {
      bases.current[field as keyof T] ??= stored[field as keyof T];
    }
    apply(Object.fromEntries(next) as Partial<T>);
    setShownBases({ ...bases.current });
  };
  const settle = useCallback((sent: T) => {
    const left = Object.entries(latest.current).filter(([field, value]) => !same(value as FieldValue, sent[field as keyof T]));
    apply(Object.fromEntries(left) as Partial<T>);
  }, [apply]);
  const discard = useCallback(() => apply({}), [apply]);
  const dirty = (Object.keys(typed) as (keyof T)[]).some((field) => !same(typed[field], stored[field]));
  const moved = Object.fromEntries((Object.keys(typed) as (keyof T)[]).filter((field) => field in shownBases && !same(shownBases[field], stored[field]) && !same(typed[field], stored[field])).map((field) => [field, stored[field]])) as Partial<T>;
  return { values: { ...stored, ...typed }, dirty, moved, set, settle, discard };
}
