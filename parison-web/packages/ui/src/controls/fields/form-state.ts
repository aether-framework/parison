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
 * Shared pieces of the field form: its state, the text of a stored value and the problems of a field.
 *
 * @packageDocumentation
 */

import { createContext, useContext, type ComponentType } from "react";
import {
  fieldPathText,
  parseFieldNumber,
  type Field,
  type FieldChange,
  type FieldEditors,
  type FieldFormReport,
  type FieldPath,
  type FieldSchema,
  type FieldType,
  type FieldViolation,
} from "@parison/module-sdk";

import type { ConfirmDialogRequest } from "../../overlays/dialog.tsx";
import type { FieldTranslate } from "./strings.ts";

/** A color the way a color field stores it. */
export const COLOR_TEXT = /^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/;

/**
 * Text a person typed into a number or color control that the form keeps apart from the stored values: while it is
 * not a value of the field, and while a number is still being written ("1.").
 */
export interface Draft {
  /** Where it was typed. */
  readonly path: FieldPath;
  /** What was typed. */
  readonly text: string;
  /** The stored value when it was typed; a different value means someone else changed it and the draft is stale. */
  readonly value: unknown;
}

/** What a person decided about a value that does not fit its field. */
export type MisfitDecision = "keep" | "replace";

/** The properties of a row of the form: one field with its label, control, problems and decisions. */
export interface RowProps {
  /** The field as the schema has it; the row resolves its preset. */
  readonly field: Field;
  /** Where its value lives. */
  readonly path: FieldPath;
  /** The value shown: the stored one, or the inherited one when nothing is stored. */
  readonly value: unknown;
  /** Whether the value shown is inherited rather than stored here. */
  readonly inherited: boolean;
  /** The source of an inherited value, such as an archetype's name. */
  readonly source?: string;
  /** Whether the row is a list item, labeled by its position rather than a visible label. */
  readonly item?: boolean;
  /** Whether the row offers to go back to the inherited value: it stores its own value and one is inherited. */
  readonly resettable?: boolean;
}

/** The state every part of one field form reads. */
export interface FormState {
  /** The schema. */
  readonly schema: FieldSchema;
  /** The problems of the values. */
  readonly report: FieldFormReport;
  /** The editors of registered types. */
  readonly editors: FieldEditors;
  /** The strings. */
  readonly t: FieldTranslate;
  /** The page's language. */
  readonly language: string;
  /** Whether nothing may be changed. */
  readonly readOnly: boolean;
  /** The row component, which list items and groups render their members with. */
  readonly Row: ComponentType<RowProps>;
  /** The prefix of every element id. */
  readonly base: string;
  /** The drafts by path text. */
  readonly drafts: ReadonlyMap<string, Draft>;
  /** The decisions about misfits by path text. */
  readonly decisions: ReadonlyMap<string, MisfitDecision>;
  /**
   * Sends a change; it ends the decision about the path and, unless kept, its draft.
   *
   * @param change - the change
   * @param keepDraft - whether the draft at the path stays
   */
  readonly emit: (change: FieldChange, keepDraft?: boolean) => void;
  /**
   * Sets or ends the draft at a path.
   *
   * @param path - the path
   * @param draft - the draft, or `undefined` to end it
   */
  readonly setDraft: (path: FieldPath, draft: Draft | undefined) => void;
  /**
   * Sets or ends the decision about a misfit.
   *
   * @param path - the path
   * @param decision - the decision, or `undefined` to ask again
   */
  readonly decide: (path: FieldPath, decision: MisfitDecision | undefined) => void;
  /**
   * Asks before something stored is removed.
   *
   * @param request - the question
   * @param then - what to do when confirmed
   */
  readonly confirm: (request: ConfirmDialogRequest, then: () => void) => void;
}

/** The form's state, for its parts. */
export const FormContext = createContext<FormState | null>(null);

/**
 * Returns the state of the enclosing field form.
 *
 * @returns the state
 * @throws Error outside a field form
 */
export function useForm(): FormState {
  const state = useContext(FormContext);
  if (state === null) {
    throw new Error("A field control was rendered outside a FieldForm.");
  }
  return state;
}

/**
 * Writes a stored value for people: text in quotes, numbers as they are, anything else as compact JSON.
 *
 * @param value - the value
 * @param t - the strings
 * @returns the text
 */
export function storedText(value: unknown, t: FieldTranslate): string {
  if (value === undefined || value === null) {
    return t("noValue");
  }
  if (typeof value === "string") {
    return `“${value}”`;
  }
  if (typeof value === "number") {
    return String(value);
  }
  if (typeof value === "boolean") {
    return value ? t("yes") : t("no");
  }
  let text: string;
  try {
    text = JSON.stringify(value) ?? String(value);
  } catch {
    text = String(value);
  }
  return text.length > 160 ? `${text.slice(0, 159)}…` : text;
}

/** The violation codes a misfit panel shows instead of a message. */
const MISFIT_CODES: ReadonlySet<string> = new Set(["type", "option", "one-line", "repeated"]);

/**
 * Whether a violation is shown as a misfit rather than as a message.
 *
 * @param violation - the violation
 * @returns whether it is a misfit
 */
export function isMisfit(violation: FieldViolation): boolean {
  return MISFIT_CODES.has(violation.code);
}

/**
 * Says a violation in the page's language, with the field's own bounds.
 *
 * @param violation - the violation
 * @param field - the field it belongs to
 * @param t - the strings
 * @returns the sentence
 */
export function violationText(violation: FieldViolation, field: Field, t: FieldTranslate): string {
  const counted = field.type.kind === "list" || field.type.kind === "flags";
  switch (violation.code) {
    case "required":
      return t("violationRequired");
    case "min":
      return field.min === undefined ? t("violationOther", { message: violation.message }) : t(counted ? "violationMinItems" : "violationMin", { min: field.min });
    case "max":
      return field.max === undefined ? t("violationOther", { message: violation.message }) : t(counted ? "violationMaxItems" : "violationMax", { max: field.max });
    case "max-items":
      return t("violationMaxItems", { max: field.maxLength ?? "" });
    case "max-length":
      return t("violationMaxLength", { max: field.maxLength ?? "" });
    case "pattern":
      return t("violationPattern");
    case "empty-item":
      return t("violationEmptyItem");
    case "unknown-field":
      return t("violationUnknown");
    case "custom-failed":
      return t("violationCustomFailed");
    default:
      return t("violationOther", { message: violation.message });
  }
}

/**
 * Whether a kind is edited through a draft: a number or a color, whose typed text is not always a value.
 *
 * @param kind - the kind
 * @returns whether it uses a draft
 */
export function usesDraft(kind: FieldType["kind"]): boolean {
  return kind === "int" || kind === "float" || kind === "color";
}

/**
 * Whether typed text is a value of a draft kind.
 *
 * @param kind - the kind
 * @param text - the typed text
 * @returns the value, or `undefined` when the text is blank or no value
 */
export function draftValue(kind: FieldType["kind"], text: string): { readonly value: unknown } | undefined {
  if (kind === "int" || kind === "float") {
    const parsed = parseFieldNumber(kind, text);
    return parsed?.problem === undefined && parsed !== undefined ? { value: parsed.value } : undefined;
  }
  if (kind === "color") {
    return COLOR_TEXT.test(text) ? { value: text } : undefined;
  }
  return undefined;
}

/**
 * Returns the draft at a path that is still current: one typed while the stored value was what it is now.
 *
 * @param state - the form state
 * @param path - the path
 * @param value - the stored value now
 * @returns the draft, or `undefined`
 */
export function currentDraft(state: FormState, path: FieldPath, value: unknown): Draft | undefined {
  const draft = state.drafts.get(fieldPathText(path));
  return draft !== undefined && Object.is(draft.value, value) ? draft : undefined;
}

/**
 * Returns the draft at a path that holds typed text the stored value does not: what a person typed and the form has
 * not stored, which must stay in sight.
 *
 * @param state - the form state
 * @param path - the path
 * @param stored - the value stored at the path, `undefined` when there is none
 * @returns the draft, or `undefined`
 */
export function pendingDraft(state: FormState, path: FieldPath, stored: unknown): Draft | undefined {
  const draft = currentDraft(state, path, stored);
  if (draft === undefined || draft.text.trim() === "") {
    return undefined;
  }
  const number = parseFieldNumber("float", draft.text);
  const meant = number?.problem === undefined && number !== undefined ? number.value : draft.text;
  return Object.is(meant, stored) ? undefined : draft;
}
