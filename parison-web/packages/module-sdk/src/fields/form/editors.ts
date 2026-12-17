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
 * The registry of editors for field types: how a module supplies the control for its own custom type, or a better
 * one for files and document references.
 *
 * @packageDocumentation
 */

import { createContext, createElement, useContext, useMemo } from "react";
import type { ComponentType, ReactElement, ReactNode } from "react";

import type { Field, FieldType, FieldViolation } from "../../contracts/fields.ts";

/**
 * What a field editor receives: the field, the value at its place and how to change it.
 *
 * @category Fields
 */
export interface FieldEditorProps {
  /** The field, with its preset applied. */
  readonly field: Field;
  /** The type at this place: the field's type, or the item type inside a list. */
  readonly type: FieldType;
  /** The stored value, `undefined` when there is none. Never coerced; a value that does not fit never reaches an editor. */
  readonly value: unknown;
  /**
   * Stores a new value at this place. Call it only with a value of the type's form: the form checks it again and shows
   * what does not fit.
   *
   * @param value - the new value
   */
  readonly onChange: (value: unknown) => void;
  /** Removes the value at this place. */
  readonly onClear: () => void;
  /** The id the field's label points at; give it to the element that takes the focus. */
  readonly id: string;
  /** The ids of the hint and the problems that describe the control, for `aria-describedby`. */
  readonly describedBy?: string;
  /** Whether the value breaks a rule of the field; set `aria-invalid` from it. */
  readonly invalid: boolean;
  /** Whether the value can only be read: the field is read-only or the person may not change it. */
  readonly readOnly: boolean;
  /** The interface language, a BCP 47 tag. */
  readonly language: string;
  /** The violations of the value at this place. */
  readonly violations: readonly FieldViolation[];
}

/**
 * A component that edits the value of one field type.
 *
 * @category Fields
 */
export type FieldEditor = ComponentType<FieldEditorProps>;

/**
 * Editors by the key of the type they edit; see {@link fieldEditorKey}.
 *
 * @category Fields
 */
export type FieldEditors = ReadonlyMap<string, FieldEditor>;

/**
 * Returns the key under which an editor for a type is registered: the custom type id for a custom type, such as
 * `core.world/condition`, otherwise the kind, such as `reference`.
 *
 * @param type - the type
 * @returns the key
 * @category Fields
 */
export function fieldEditorKey(type: FieldType): string {
  return type.kind === "custom" ? (type.custom ?? "custom") : type.kind;
}

/** The editors registered above a place in the tree. */
const FieldEditorsContext = createContext<FieldEditors>(new Map());

/**
 * The properties of {@link FieldEditorsProvider}.
 *
 * @category Fields
 */
export interface FieldEditorsProviderProps {
  /** The editors by key: a custom type id, or a kind whose built-in control they replace (`file`, `reference`, …). */
  readonly editors: Readonly<Record<string, FieldEditor>>;
  /** The part of the view whose forms use them. */
  readonly children?: ReactNode;
}

/**
 * Registers editors for the field forms inside it, on top of those registered further out.
 *
 * @remarks
 * A custom type without an editor shows its value as it is, with a note that this field cannot be edited here; the
 * value is kept. To use another module's editor, register one that embeds that module's provided component.
 *
 * @example
 * ```tsx
 * <FieldEditorsProvider editors={{ "core.world/condition": ConditionField }}>
 *   <FieldForm schema={schema} values={values} onChange={store} />
 * </FieldEditorsProvider>
 * ```
 *
 * @param props - the editors and the children
 * @returns the provider
 * @category Fields
 */
export function FieldEditorsProvider({ editors, children }: FieldEditorsProviderProps): ReactElement {
  const outer = useContext(FieldEditorsContext);
  const merged = useMemo(() => new Map([...outer, ...Object.entries(editors)]), [outer, editors]);
  return createElement(FieldEditorsContext.Provider, { value: merged }, children);
}

/**
 * Returns the editors registered around the calling component.
 *
 * @returns the editors by key
 * @category Fields
 */
export function useFieldEditors(): FieldEditors {
  return useContext(FieldEditorsContext);
}
