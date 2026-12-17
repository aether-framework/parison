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
 * The Glazz2D section of the character editor: how fast a character walks and runs, the box around its feet and
 * where its emote bubble sits.
 *
 * @packageDocumentation
 */

import { useConfirm, useDraft, useLanguage, useLeftDraft, useProblems } from "@parison/module-sdk";
import { Button, Input, Label } from "@parison/ui";
import { Cog, PenLine, RotateCcw, TriangleAlert } from "lucide-react";
import { useId, useLayoutEffect, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { messages } from "../../messages.ts";
import "../../module.css";
import { FitNotes } from "../../translation/FitNotes.tsx";
import { fitProblemsFor } from "../../translation/boxFit.ts";
import type { AspectSectionProps } from "../npcSlots.ts";
import { ENGINE_PAYLOAD, ENGINE_VERSION, FIELDS, formatNumber, parseField, readEngine, withField, withoutField } from "./engine.ts";
import type { EngineField, FieldRule, FieldState } from "./engine.ts";

/** The groups of the section and the fields in each. */
const GROUPS = [
  { id: "movement", fields: ["walk_speed", "run_speed"] },
  { id: "feet", fields: ["foot_width", "foot_height"] },
  { id: "emote", fields: ["emote_x", "emote_y"] },
] as const satisfies readonly { readonly id: string; readonly fields: readonly EngineField[] }[];

/** The texts the dialog box check looks at on a character. */
const CHECKED_TEXTS = ["name", "description"] as const;

/** Why a field shows a sentence under it instead of its state. */
type FieldNote =
  | { readonly kind: "refused"; readonly reason: "empty" | "notNumber" | "notWhole" | "range"; readonly text: string }
  | { readonly kind: "failed"; readonly text: string }
  | { readonly kind: "resetFailed" };

/** What a person typed into a field. */
interface Typed {
  /** The text. */
  readonly text: string;
  /** The stored value as it was when the person began to type, or when they last chose their own over it. */
  readonly base: string;
}

/** What a person typed, by field. */
type Drafts = Partial<Record<EngineField, Typed>>;

/** The place where typed text waits while the section is gone; the editor lets it go when the person gives it up. */
const PLACE = `aspect:${ENGINE_PAYLOAD}`;

/**
 * Names a field's stored value so that two of them can be told apart, whatever language numbers are written in.
 *
 * @param state - the field's state
 * @returns the value as text, empty while the engine's value applies
 */
function storedText(state: FieldState): string {
  return state.kind === "own" ? String(state.value) : state.kind === "unfit" ? rawText(state.raw) : "";
}

/**
 * Says why texts that waited for the section are still not stored.
 *
 * @param drafts - the texts
 * @returns the sentence of every text that is no fitting number
 */
function refusedNotes(drafts: Drafts): Partial<Record<EngineField, FieldNote>> {
  const notes: Partial<Record<EngineField, FieldNote>> = {};
  for (const rule of FIELDS) {
    const text = drafts[rule.field]?.text;
    const parsed = text === undefined ? undefined : parseField(rule, text);
    if (text !== undefined && parsed !== undefined && !parsed.ok) {
      notes[rule.field] = { kind: "refused", reason: parsed.reason, text };
    }
  }
  return notes;
}

/**
 * Returns a copy of a record by field with one entry set, or removed for `null`.
 *
 * @param record - the record
 * @param field - the field
 * @param value - the new entry, or `null` to remove it
 * @returns the copy
 */
function replaced<T>(record: Partial<Record<EngineField, T>>, field: EngineField, value: T | null): Partial<Record<EngineField, T>> {
  const rest = Object.fromEntries(Object.entries(record).filter(([key]) => key !== field)) as Partial<Record<EngineField, T>>;
  return value === null ? rest : { ...rest, [field]: value };
}

/**
 * Writes a stored value the engine does not use as text.
 *
 * @param raw - the stored value
 * @returns the text
 */
function rawText(raw: unknown): string {
  return typeof raw === "string" ? raw : (JSON.stringify(raw) ?? String(raw));
}

/**
 * Shows and edits a character's Glazz2D values. An inherited aspect, a person without the right to edit, data of a
 * newer version and data that is no object are shown and never written. Typed text is stored when the field is left
 * or Enter is pressed, refused with a sentence when it is no fitting number, and never clamped; going back to the
 * engine's value removes the own value only after a confirmation.
 *
 * @param props - the section's properties from the Characters module
 * @returns the section
 */
export function EngineSection(props: AspectSectionProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const confirm = useConfirm();
  const { character, aspect, inherited } = props;
  const listing = useProblems(character.id);
  const left = useLeftDraft(PLACE);
  const [drafts, setDrafts] = useState<Drafts>(() => (left === undefined ? {} : (JSON.parse(left) as Drafts)));
  const [notes, setNotes] = useState<Partial<Record<EngineField, FieldNote>>>(() => refusedNotes(drafts));
  // Whether the section is going away, so that no answer of a change reaches its fields any more.
  const leaving = useRef(false);
  // What is left to store of the drafts once the section went.
  const remaining = useRef<Drafts | null>(null);
  useLayoutEffect(() => {
    leaving.current = false;
    remaining.current = null;
    return () => {
      leaving.current = true;
    };
  }, []);
  // The changes on their way, by field; each answers whether its text was taken.
  const pending = useRef(new Map<EngineField, Promise<boolean>>());
  const base = useId();

  const fieldName = (field: EngineField): string => t(`engine.field.${field}`);
  const shown = (state: FieldState): string => (state.kind === "own" ? formatNumber(state.value, language) : "");
  const setNote = (field: EngineField, note: FieldNote | null): void => setNotes((current) => replaced(current, field, note));
  const setDraft = (field: EngineField, typed: Typed | null): void => setDrafts((current) => replaced(current, field, typed));
  const isChanged = (typed: Typed, state: FieldState): boolean => typed.base !== storedText(state) && typed.text !== shown(state);

  const commit = async (rule: FieldRule, state: FieldState, typed: Typed | undefined = drafts[rule.field]): Promise<boolean> => {
    const field = rule.field;
    const underway = pending.current.get(field);
    if (underway !== undefined) {
      return underway;
    }
    // A value that changed while this one was typed is written over only once the person chose theirs.
    if (typed === undefined || isChanged(typed, state)) {
      return typed === undefined;
    }
    const text = typed.text;
    if (text === shown(state)) {
      setDraft(field, null);
      setNote(field, null);
      return true;
    }
    const parsed = parseField(rule, text);
    if (!parsed.ok) {
      if (parsed.reason === "empty" && state.kind === "engine") {
        setDraft(field, null);
        setNote(field, null);
        return true;
      }
      setNote(field, { kind: "refused", reason: parsed.reason, text });
      return false;
    }
    if (state.kind === "own" && state.value === parsed.value) {
      // The same number written another way, such as 70.0 for 70: the document has it already.
      setDraft(field, null);
      setNote(field, null);
      return true;
    }
    const change = props.changeData(
      (current) => withField(current, field, parsed.value),
      t("engine.undo.set", { field: fieldName(field), name: character.name }),
    );
    pending.current.set(field, change);
    try {
      const stored = await change;
      if (stored) {
        setDraft(field, null);
        setNote(field, null);
      } else {
        setNote(field, { kind: "failed", text });
      }
      return stored;
    } finally {
      pending.current.delete(field);
    }
  };

  // Typing not stored yet is the person's: never shown as saved, and stored as leaving its field would when the page
  // goes away, before a save and when the section goes. The change is stored at once when it needs no question; the
  // draft counts as unsaved until the field has taken the outcome, and a text that is no value stays in its field.
  useDraft(
    PLACE,
    Object.keys(drafts).length === 0
      ? null
      : {
          flush: () => {
            const engine = readEngine(aspect.data);
            if (aspect.version > ENGINE_VERSION || !engine.readable || !props.canEdit || inherited !== null) {
              return false;
            }
            let kept: Drafts = {};
            let underway: Drafts = {};
            const sent: Promise<void>[] = [];
            for (const rule of FIELDS) {
              const typed = drafts[rule.field];
              if (typed === undefined) {
                continue;
              }
              const state = engine.fields[rule.field];
              const settled = typed.text === shown(state);
              const fits = parseField(rule, typed.text).ok;
              const taken = commit(rule, state);
              if (isChanged(typed, state) || !(fits || settled)) {
                kept = replaced(kept, rule.field, typed);
              } else if (!settled) {
                // What is on its way stays the person's until the document has it.
                underway = replaced(underway, rule.field, typed);
                sent.push(
                  taken.then((stored) => {
                    if (stored && remaining.current !== null) {
                      remaining.current = replaced(remaining.current, rule.field, null);
                    }
                  }),
                );
              }
            }
            if (!leaving.current) {
              return false;
            }
            remaining.current = { ...kept, ...underway };
            if (sent.length === 0) {
              return Object.keys(kept).length === 0;
            }
            return Promise.all(sent).then(() => Object.keys(remaining.current ?? {}).length === 0);
          },
          get text() {
            return JSON.stringify(remaining.current ?? drafts);
          },
        },
  );

  const fit = listing.status === "ready" ? CHECKED_TEXTS.flatMap((text) => fitProblemsFor(listing.problems, text, language)) : [];
  const fitBlock =
    fit.length > 0 ? (
      <section className="flex flex-col gap-1.5" aria-labelledby={`${base}-fit`}>
        <h4 id={`${base}-fit`} className="text-ui font-medium text-foreground">
          {t("engine.fit.title")}
        </h4>
        <FitNotes problems={fit} nameText checking={listing.checking} />
      </section>
    ) : null;

  const question = <p className="text-ui text-text-secondary text-pretty">{t("engine.question", { name: character.name })}</p>;
  if (aspect.version > ENGINE_VERSION) {
    return (
      <div className="flex flex-col gap-3">
        {question}
        <p className="text-caption text-text-secondary">{t("engine.newer", { version: aspect.version })}</p>
        {fitBlock}
      </div>
    );
  }
  const view = readEngine(aspect.data);
  if (!view.readable) {
    return (
      <div className="flex flex-col gap-3">
        {question}
        <p className="text-caption text-text-secondary">{t("engine.unreadable")}</p>
        {fitBlock}
      </div>
    );
  }
  const editable = props.canEdit && inherited === null;
  const owner = inherited === null ? character.name : inherited.from;

  const reset = async (rule: FieldRule, state: FieldState): Promise<void> => {
    const field = rule.field;
    const value = state.kind === "own" ? `${formatNumber(state.value, language)} ${rule.unit}` : `“${rawText(state.kind === "unfit" ? state.raw : "")}”`;
    const engine = rule.engine === null ? null : `${formatNumber(rule.engine, language)} ${rule.unit}`;
    const names = { field: fieldName(field), name: character.name, value, engine: engine ?? "" };
    const agreed = await confirm({
      title: t("engine.confirm.title", names),
      description: t(engine === null ? "engine.confirm.bodyEmote" : "engine.confirm.body", names),
      consequence: t("engine.confirm.consequence"),
      confirmLabel: t("engine.confirm.action"),
      destructive: true,
    });
    if (!agreed) {
      return;
    }
    const stored = await props.changeData((current) => withoutField(current, field), t("engine.undo.reset", names));
    if (stored) {
      setDraft(field, null);
      setNote(field, null);
    } else {
      setNote(field, { kind: "resetFailed" });
    }
  };

  const stateLine = (rule: FieldRule, state: FieldState): ReactElement => {
    const unit = rule.unit;
    const engineText =
      rule.engine === null ? t("engine.engineEmote") : t("engine.engine", { value: formatNumber(rule.engine, language), unit });
    if (state.kind === "own") {
      return (
        <span className="flex items-start gap-1.5 text-caption text-foreground">
          <PenLine aria-hidden className="mt-px size-3.5 shrink-0" />
          {t("engine.own", { name: owner })}
        </span>
      );
    }
    if (state.kind === "engine") {
      return (
        <span className="flex items-start gap-1.5 text-caption text-text-secondary">
          <Cog aria-hidden className="mt-px size-3.5 shrink-0" />
          {engineText}
        </span>
      );
    }
    const raw = rawText(state.raw);
    const limits = { raw, min: formatNumber(rule.min, language), max: formatNumber(rule.max, language) };
    return (
      <span className="flex items-start gap-1.5 text-caption text-foreground">
        <TriangleAlert aria-hidden className="mt-px size-3.5 shrink-0 text-warning" />
        <span className="text-pretty break-words">
          {rule.engine === null
            ? t("engine.unfitEmote", limits)
            : t("engine.unfit", { ...limits, value: formatNumber(rule.engine, language), unit })}
          {editable ? `${language === "ja" ? "" : " "}${t("engine.unfitHint", limits)}` : null}
        </span>
      </span>
    );
  };

  const noteText = (rule: FieldRule, note: FieldNote): string => {
    if (note.kind === "failed") {
      return t("engine.refused.failed", { name: character.name, text: note.text });
    }
    if (note.kind === "resetFailed") {
      return t("engine.refused.resetFailed", { name: character.name });
    }
    return t(`engine.refused.${note.reason}`, {
      field: fieldName(rule.field),
      text: note.text,
      min: formatNumber(rule.min, language),
      max: formatNumber(rule.max, language),
      unit: rule.unit,
    });
  };

  const unitMark = (rule: FieldRule): ReactElement => (
    <abbr title={t(`engine.unitLong.${rule.unit}`)} className="text-text-secondary no-underline">
      {rule.unit}
    </abbr>
  );

  /**
   * Says what is stored now, and asks whether the person's own typing is stored over it or dropped.
   *
   * @param rule - the field
   * @param state - its state now
   * @param draft - what the person typed
   * @returns the question; without the answer to store while the field may not be edited
   */
  const changedQuestion = (rule: FieldRule, state: FieldState, draft: Typed): ReactElement => {
    const field = rule.field;
    return (
      <div className="flex flex-col gap-1">
        <p role="alert" className="flex items-start gap-1.5 text-caption text-foreground">
          <TriangleAlert aria-hidden className="mt-px size-3.5 shrink-0 text-destructive" />
          <span className="text-pretty break-words">
            {storedText(state) === "" ? t("engine.changed.reset", { text: draft.text }) : t("engine.changed.other", { text: draft.text, value: state.kind === "own" ? shown(state) : storedText(state) })}
          </span>
        </p>
        <div className="flex flex-wrap gap-1">
          {editable ? (
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                // The person saw the value that is stored now and chose their own over it.
                const own: Typed = { text: draft.text, base: storedText(state) };
                setDraft(field, own);
                void commit(rule, state, own);
              }}
            >
              {t("engine.changed.store")}
            </Button>
          ) : null}
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={() => {
              setDraft(field, null);
              setNote(field, null);
            }}
          >
            {t("engine.changed.discard")}
          </Button>
        </div>
      </div>
    );
  };

  const fieldView = (rule: FieldRule): ReactElement => {
    const field = rule.field;
    const state = view.fields[field];
    const id = `${base}-${field}`;
    if (!editable) {
      const value = state.kind === "own" ? state.value : rule.engine;
      const waiting = inherited === null ? undefined : drafts[field];
      return (
        <div key={field} className="flex min-w-0 flex-col gap-1">
          <dt className="text-ui text-text-secondary">{fieldName(field)}</dt>
          <dd className="flex flex-col gap-1">
            {value === null ? null : (
              <span className="text-ui text-foreground tabular-nums">
                {formatNumber(value, language)} {unitMark(rule)}
              </span>
            )}
            {stateLine(rule, state)}
            {waiting === undefined ? null : changedQuestion(rule, state, waiting)}
          </dd>
        </div>
      );
    }
    const draft = drafts[field];
    const changed = draft !== undefined && isChanged(draft, state);
    const note = changed ? undefined : notes[field];
    const onKeyDown = (event: KeyboardEvent<HTMLInputElement>): void => {
      if (event.key === "Enter") {
        event.preventDefault();
        void commit(rule, state);
      } else if (event.key === "Escape" && (draft !== undefined || note !== undefined)) {
        event.preventDefault();
        event.stopPropagation();
        setDraft(field, null);
        setNote(field, null);
      }
    };
    return (
      <div key={field} className="flex min-w-0 flex-col gap-1">
        <Label htmlFor={id} className="text-ui text-foreground">
          {fieldName(field)} <span className="text-text-secondary">({unitMark(rule)})</span>
        </Label>
        <Input
          id={id}
          inputMode={rule.kind === "decimal" ? "decimal" : "numeric"}
          autoComplete="off"
          spellCheck={false}
          className="w-32 tabular-nums"
          value={draft?.text ?? shown(state)}
          placeholder={rule.engine === null ? undefined : formatNumber(rule.engine, language)}
          aria-invalid={note !== undefined && note.kind === "refused" ? true : undefined}
          aria-describedby={`${id}-state`}
          onChange={(event) => {
            setDraft(field, { text: event.target.value, base: draft?.base ?? storedText(state) });
            if (note !== undefined) {
              setNote(field, null);
            }
          }}
          onBlur={() => void commit(rule, state)}
          onKeyDown={onKeyDown}
        />
        <div id={`${id}-state`} className="flex flex-col gap-1">
          {note === undefined ? null : (
            <p role="alert" className="flex items-start gap-1.5 text-caption text-foreground">
              <TriangleAlert aria-hidden className="mt-px size-3.5 shrink-0 text-destructive" />
              <span className="text-pretty break-words">{noteText(rule, note)}</span>
            </p>
          )}
          {changed ? changedQuestion(rule, state, draft) : null}
          {stateLine(rule, state)}
        </div>
        {state.kind === "engine" ? null : (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="-ml-2 self-start"
            aria-label={t("engine.useEngineFor", { field: fieldName(field) })}
            onClick={() => void reset(rule, state)}
          >
            <RotateCcw aria-hidden />
            {t("engine.useEngine")}
          </Button>
        )}
      </div>
    );
  };

  return (
    <div className="flex flex-col gap-4">
      {question}
      {GROUPS.map((group) => {
        const rules = group.fields.map((field) => FIELDS.find((rule) => rule.field === field) as FieldRule);
        const hint = <p className="text-caption text-text-secondary text-pretty">{t(`engine.groupHint.${group.id}`, { name: character.name })}</p>;
        return editable ? (
          <fieldset key={group.id} className="flex min-w-0 flex-col gap-2">
            <legend className="text-ui font-medium text-foreground">{t(`engine.group.${group.id}`)}</legend>
            {hint}
            <div className="grid grid-cols-[repeat(auto-fit,minmax(11rem,1fr))] gap-x-4 gap-y-3">{rules.map(fieldView)}</div>
          </fieldset>
        ) : (
          <section key={group.id} className="flex min-w-0 flex-col gap-2" aria-labelledby={`${base}-${group.id}`}>
            <h4 id={`${base}-${group.id}`} className="text-ui font-medium text-foreground">
              {t(`engine.group.${group.id}`)}
            </h4>
            {hint}
            <dl className="grid grid-cols-[repeat(auto-fit,minmax(11rem,1fr))] gap-x-4 gap-y-3">{rules.map(fieldView)}</dl>
          </section>
        );
      })}
      {fitBlock}
    </div>
  );
}
