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
 * The controls of the field form, one per kind of field.
 *
 * @packageDocumentation
 */

import { createElement, useId, type ChangeEvent, type ReactElement } from "react";
import { ArrowDown, ArrowUp, Lock, Plus, Trash2, X } from "lucide-react";
import { fieldEditorKey, fieldPathText, fieldTextIn, parseFieldNumber, useAssetsAvailable, useDraft, type AssetRef, type Field, type FieldPath, type FieldType } from "@parison/module-sdk";

import { AssetField } from "../assets/asset-field.tsx";
import { Button } from "../button.tsx";
import { Checkbox } from "../checkbox.tsx";
import { IconButton } from "../icon-button.tsx";
import { Input, Textarea } from "../input.tsx";
import { Select } from "../select.tsx";
import { cn } from "../../lib/cn.ts";
import { COLOR_TEXT, currentDraft, draftValue, storedText, useForm } from "./form-state.ts";

/** What every control receives. */
export interface ControlProps {
  /** The field, its preset resolved. */
  readonly field: Field;
  /** Its type. */
  readonly type: FieldType;
  /** Where its value lives. */
  readonly path: FieldPath;
  /** The value shown: the stored one, or the inherited one when nothing is stored. */
  readonly value: unknown;
  /** Whether the value shown is inherited rather than stored here. */
  readonly inherited: boolean;
  /** The id of the control, which its label points at. */
  readonly id: string;
  /** The ids of the texts describing the control. */
  readonly describedBy?: string;
  /** Whether the value has a problem. */
  readonly invalid: boolean;
  /** Whether the value cannot be changed here. */
  readonly readOnly: boolean;
  /** The accessible name when no visible label points at the control, as for a list item. */
  readonly label?: string;
}

/** The look of a value that is inherited rather than stored. */
const INHERITED = "text-muted-foreground";

/**
 * The control for a field: a registered editor when a module has one for its type, otherwise the control of its kind.
 *
 * @param props - the control properties
 * @returns the control
 */
export function FieldControl(props: ControlProps): ReactElement {
  const state = useForm();
  const editor = state.editors.get(fieldEditorKey(props.type));
  if (editor !== undefined) {
    // A registered editor is a component the module author defined once; it is looked up, not created here.
    return createElement(editor, {
      field: props.field,
      type: props.type,
      value: props.value,
      onChange: (value: unknown) => state.emit({ path: props.path, value }),
      onClear: () => state.emit({ path: props.path, remove: true }),
      id: props.id,
      ...(props.describedBy === undefined ? {} : { describedBy: props.describedBy }),
      invalid: props.invalid,
      readOnly: props.readOnly,
      language: state.language,
      violations: state.report.at(props.path),
    });
  }
  switch (props.type.kind) {
    case "text":
    case "multiline":
      return <TextControl {...props} />;
    case "int":
    case "float":
    case "color":
      return <DraftControl {...props} />;
    case "bool":
      return <BoolControl {...props} />;
    case "choice":
      return <ChoiceControl {...props} />;
    case "flags":
      return <FlagsControl {...props} />;
    case "list":
      return <ListControl {...props} />;
    case "file":
      return <FileControl {...props} />;
    default:
      return <KeptValue {...props} />;
  }
}

/**
 * The native properties every input-like control shares.
 *
 * @param props - the control properties
 * @returns the properties
 */
function common(props: ControlProps): Record<string, unknown> {
  return {
    id: props.id,
    "aria-describedby": props.describedBy,
    "aria-invalid": props.invalid || undefined,
    "aria-required": props.field.mandatory || undefined,
    "aria-label": props.label,
    readOnly: props.readOnly,
  };
}

/**
 * A one-line or multi-line text. The text is stored exactly as typed, spaces included, and never cut to the field's
 * length: a too long text is shown with its problem.
 *
 * @param props - the control properties
 * @returns the control
 */
function TextControl(props: ControlProps): ReactElement {
  const state = useForm();
  const value = typeof props.value === "string" ? props.value : "";
  const placeholder = props.field.placeholder === undefined ? undefined : fieldTextIn(props.field.placeholder, state.language);
  const change = (event: ChangeEvent<HTMLInputElement | HTMLTextAreaElement>): void => {
    state.emit({ path: props.path, value: event.target.value });
  };
  const className = cn(props.inherited && INHERITED);
  return props.type.kind === "multiline" ? (
    <Textarea {...common(props)} className={className} rows={3} value={value} placeholder={placeholder} onChange={change} />
  ) : (
    <Input {...common(props)} className={className} value={value} placeholder={placeholder} onChange={change} />
  );
}

/**
 * A file of the project, chosen with the shell's picker; a sound is heard in place. Where there is no project to choose
 * from, the value is shown and kept.
 *
 * @param props - the control properties
 * @returns the control
 */
function FileControl(props: ControlProps): ReactElement {
  const state = useForm();
  if (!useAssetsAvailable()) {
    return <KeptValue {...props} />;
  }
  const value = typeof props.value === "object" && props.value !== null && "asset" in props.value ? (props.value as AssetRef) : null;
  return (
    <AssetField
      value={value}
      onChange={(next) => state.emit(next === null ? { path: props.path, remove: true } : { path: props.path, value: next })}
      label={props.label ?? fieldTextIn(props.field.label, state.language)}
      id={props.id}
      describedBy={props.describedBy}
      invalid={props.invalid}
      readOnly={props.readOnly}
    />
  );
}

/**
 * The text a draft control shows for a stored value.
 *
 * @param value - the stored value
 * @returns the text
 */
function textOf(value: unknown): string {
  return typeof value === "number" ? String(value) : typeof value === "string" ? value : "";
}

/**
 * A number or a color typed as text. Only a real value of the kind is stored; text that is not one stays in the control
 * as a draft with its problem, and blank text removes the value. Inside a document view, such a draft counts as unsaved
 * while it is shown, so the page never says it saved what the control still holds.
 *
 * @param props - the control properties
 * @returns the control
 */
function DraftControl(props: ControlProps): ReactElement {
  const state = useForm();
  const kind = props.type.kind;
  const stored = props.inherited ? undefined : props.value;
  const draft = currentDraft(state, props.path, stored);
  const text = draft?.text ?? textOf(props.value);
  const parsed = kind === "color" ? undefined : parseFieldNumber(kind === "int" ? "int" : "float", text);
  const problem =
    draft === undefined || draft.text.trim() === ""
      ? undefined
      : kind === "color"
        ? COLOR_TEXT.test(draft.text)
          ? undefined
          : state.t("draftColor")
        : parsed?.problem === "whole"
          ? state.t("draftWhole")
          : parsed?.problem === "number"
            ? state.t("draftNumber")
            : parsed?.problem === "range"
              ? state.t("draftRange")
              : undefined;
  const unstored = draft !== undefined && problem === undefined && draft.text.trim() !== "" && !Object.is(draftValue(kind, draft.text)?.value, stored);
  const problemId = `${props.id}-draft`;
  const describedBy = [props.describedBy, problem !== undefined || unstored ? problemId : undefined].filter(Boolean).join(" ") || undefined;
  // Text that is no value, or a value the form did not store, is never stored by itself: it stays, counted as unsaved.
  const draftId = useId();
  useDraft(`fieldDraft:${draftId}`, problem !== undefined || unstored ? { flush: () => false } : null);
  const type = (value: string): void => {
    if (value.trim() === "") {
      state.setDraft(props.path, undefined);
      if (stored !== undefined) {
        state.emit({ path: props.path, remove: true });
      }
      return;
    }
    const next = draftValue(kind, value);
    if (next === undefined) {
      state.setDraft(props.path, { path: props.path, text: value, value: stored });
      return;
    }
    state.setDraft(props.path, { path: props.path, text: value, value: next.value });
    state.emit({ path: props.path, value: next.value }, true);
  };
  const commit = (): void => {
    if (draft === undefined) {
      return;
    }
    const next = draftValue(kind, draft.text);
    if (next !== undefined) {
      if (!Object.is(next.value, stored)) {
        state.emit({ path: props.path, value: next.value });
      } else {
        state.setDraft(props.path, undefined);
      }
    }
  };
  const swatch = kind === "color" && typeof props.value === "string" && COLOR_TEXT.test(props.value) ? props.value : undefined;
  return (
    <div className="flex flex-col gap-1">
      <div className="flex items-center gap-2">
        {kind === "color" ? (
          <input
            type="color"
            aria-label={state.t("pickColor", { field: props.label ?? fieldTextIn(props.field.label, state.language) })}
            className="size-9 shrink-0 cursor-pointer rounded-md border border-field-edge bg-background p-1 disabled:cursor-not-allowed"
            value={(swatch ?? "#000000").slice(0, 7).toLowerCase()}
            disabled={props.readOnly}
            onChange={(event) => {
              const alpha = swatch !== undefined && swatch.length === 9 ? swatch.slice(7) : "";
              state.emit({ path: props.path, value: `${event.target.value}${alpha}` });
            }}
          />
        ) : null}
        <Input
          {...common(props)}
          aria-describedby={describedBy}
          aria-invalid={props.invalid || problem !== undefined || undefined}
          className={cn(props.inherited && draft === undefined && INHERITED, kind !== "color" && "tabular-nums")}
          inputMode={kind === "int" ? "numeric" : kind === "float" ? "decimal" : undefined}
          spellCheck={false}
          autoComplete="off"
          value={text}
          onChange={(event) => type(event.target.value)}
          onBlur={commit}
        />
        {props.field.unit === undefined ? null : <span className="shrink-0 text-sm text-muted-foreground">{props.field.unit}</span>}
      </div>
      {problem !== undefined ? (
        <p id={problemId} className="flex flex-wrap gap-x-2 text-sm">
          <span className="text-state-problem-text">{problem}</span>
          {stored === undefined ? null : <span className="text-text-secondary">{state.t("stillStored", { value: storedText(stored, state.t) })}</span>}
        </p>
      ) : unstored ? (
        <p id={problemId} className="flex flex-wrap gap-x-2 text-sm text-text-secondary">
          <span>{state.t("notStored", { text: draft.text })}</span>
          {stored === undefined ? null : <span>{state.t("stillStored", { value: storedText(stored, state.t) })}</span>}
        </p>
      ) : null}
    </div>
  );
}

/**
 * Yes or no.
 *
 * @param props - the control properties
 * @returns the control
 */
function BoolControl(props: ControlProps): ReactElement {
  const state = useForm();
  return (
    <Checkbox
      id={props.id}
      aria-label={props.label ?? fieldTextIn(props.field.label, state.language)}
      {...(props.describedBy === undefined ? {} : { "aria-describedby": props.describedBy })}
      aria-invalid={props.invalid}
      checked={props.value === true}
      disabled={props.readOnly}
      onCheckedChange={(checked) => state.emit({ path: props.path, value: checked })}
    />
  );
}

/**
 * One of the field's options, with a way back to no value.
 *
 * @param props - the control properties
 * @returns the control
 */
function ChoiceControl(props: ControlProps): ReactElement {
  const state = useForm();
  const value = typeof props.value === "string" && props.type.options.includes(props.value) ? props.value : "";
  const name = props.label ?? fieldTextIn(props.field.label, state.language);
  return (
    <div className="flex items-center gap-1">
      <Select
        id={props.id}
        className={cn("min-w-0 flex-1", props.inherited && INHERITED)}
        value={value}
        placeholder={state.t("choose")}
        options={props.type.options.map((option) => ({ value: option, label: option }))}
        onValueChange={(option) => state.emit({ path: props.path, value: option })}
        disabled={props.readOnly}
        required={props.field.mandatory}
        {...(props.label === undefined ? {} : { "aria-label": props.label })}
        {...(props.describedBy === undefined ? {} : { "aria-describedby": props.describedBy })}
        {...(props.invalid ? { "aria-invalid": true } : {})}
      />
      {value !== "" && !props.inherited && !props.readOnly ? (
        <IconButton size="compact" variant="ghost" label={state.t("clear", { field: name })} icon={<X aria-hidden />} onClick={() => state.emit({ path: props.path, remove: true })} />
      ) : null}
    </div>
  );
}

/**
 * Several of the field's options as checkboxes. Entries that are no options any more stay in the stored list, are
 * named under the boxes and are removed one by one, never by ticking a box.
 *
 * @param props - the control properties
 * @returns the control
 */
function FlagsControl(props: ControlProps): ReactElement {
  const state = useForm();
  const list: readonly unknown[] = Array.isArray(props.value) ? props.value : [];
  const odd = new Set(state.report.misfitItems(props.path));
  const ticked = new Set(list.filter((flag, index) => !odd.has(index) && typeof flag === "string"));
  const toggle = (option: string, on: boolean): void => {
    const next = on ? [...list, option] : list.filter((flag, index) => odd.has(index) || flag !== option);
    state.emit({ path: props.path, value: next });
  };
  const kept = [...odd].map((index) => ({ index, value: list[index] }));
  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap gap-x-4 gap-y-2" id={props.id}>
        {props.type.options.map((option) => (
          <label key={option} className="flex items-center gap-2 text-sm">
            <Checkbox
              aria-label={option}
              checked={ticked.has(option)}
              disabled={props.readOnly}
              {...(props.describedBy === undefined ? {} : { "aria-describedby": props.describedBy })}
              onCheckedChange={(on) => toggle(option, on)}
            />
            <span aria-hidden className={cn(props.inherited && INHERITED)}>
              {option}
            </span>
          </label>
        ))}
      </div>
      {kept.length === 0 ? null : (
        <div className="flex flex-wrap items-center gap-2 text-sm text-state-problem-text">
          <span>{state.t("keptFlags", { values: kept.map((entry) => storedText(entry.value, state.t)).join(", ") })}</span>
          {props.readOnly || props.inherited
            ? null
            : kept.map((entry) => (
                <IconButton
                  key={entry.index}
                  size="compact"
                  variant="ghost"
                  label={state.t("removeKept", { value: storedText(entry.value, state.t) })}
                  icon={<X aria-hidden />}
                  onClick={() =>
                    state.confirm(
                      {
                        title: state.t("discardItemTitle", { field: fieldTextIn(props.field.label, state.language) }),
                        consequence: state.t("discardItemConsequence", { value: storedText(entry.value, state.t) }),
                        confirmLabel: state.t("discard"),
                        destructive: true,
                      },
                      () => state.emit({ path: [...props.path, entry.index], remove: true }),
                    )
                  }
                />
              ))}
        </div>
      )}
    </div>
  );
}

/**
 * The value a new list item starts with.
 *
 * @param type - the item's type
 * @returns the value
 */
function emptyItem(type: FieldType): unknown {
  switch (type.kind) {
    case "text":
    case "multiline":
      return "";
    case "bool":
      return false;
    case "group":
      return {};
    case "flags":
    case "list":
      return [];
    default:
      return null;
  }
}

/**
 * A list: its items in order, each with buttons to move and remove it, and a button to add one.
 *
 * @param props - the control properties
 * @returns the control
 */
function ListControl(props: ControlProps): ReactElement {
  const state = useForm();
  const list: readonly unknown[] = Array.isArray(props.value) ? props.value : [];
  const item = props.type.item;
  const editable = !props.readOnly && !props.inherited;
  const move = (from: number, to: number): void => {
    const next = [...list];
    const [moved] = next.splice(from, 1);
    next.splice(to, 0, moved);
    state.emit({ path: props.path, value: next });
  };
  return (
    <div className="flex flex-col gap-2" id={props.id}>
      {list.length === 0 ? <p className="text-sm text-muted-foreground">{state.t("emptyList")}</p> : null}
      {item === undefined ? null : (
        <ol className="flex flex-col gap-2">
          {list.map((entry, index) => (
            <ListItem
              // Items have no identity of their own; the position is what a person sees and changes.
              key={index}
              field={props.field}
              item={item}
              path={[...props.path, index]}
              value={entry}
              index={index}
              count={list.length}
              inherited={props.inherited}
              readOnly={props.readOnly}
              onMove={move}
            />
          ))}
        </ol>
      )}
      {editable && item !== undefined ? (
        <div>
          <Button
            type="button"
            variant="tertiary"
            size="sm"
            onClick={() => state.emit({ path: props.path, value: [...list, emptyItem(item)] })}
          >
            <Plus aria-hidden />
            {state.t("addItem")}
          </Button>
        </div>
      ) : null}
    </div>
  );
}

/** The properties of {@link ListItem}. */
interface ListItemProps {
  /** The list's field. */
  readonly field: Field;
  /** The type of each item. */
  readonly item: FieldType;
  /** The item's path. */
  readonly path: FieldPath;
  /** The item's value. */
  readonly value: unknown;
  /** Its position. */
  readonly index: number;
  /** How many items the list has. */
  readonly count: number;
  /** Whether the list is inherited. */
  readonly inherited: boolean;
  /** Whether the list cannot be changed. */
  readonly readOnly: boolean;
  /**
   * Moves an item.
   *
   * @param from - its position
   * @param to - its new position
   */
  readonly onMove: (from: number, to: number) => void;
}

/**
 * One item of a list.
 *
 * @param props - the item properties
 * @returns the item
 */
function ListItem(props: ListItemProps): ReactElement {
  const state = useForm();
  const number = props.index + 1;
  const editable = !props.readOnly && !props.inherited;
  const itemField: Field = {
    id: String(props.index),
    label: { text: state.t("itemLabel", { number }), translations: {} },
    type: props.item,
    mandatory: false,
    readOnly: props.field.readOnly,
    includedInExport: props.field.includedInExport,
  };
  return (
    <li className="flex items-start gap-1">
      <div className="min-w-0 flex-1">
        <state.Row field={itemField} path={props.path} value={props.value} inherited={props.inherited} item />
      </div>
      {editable ? (
        <div className="flex shrink-0 items-center">
          <IconButton size="compact" variant="ghost" label={state.t("moveItemUp", { number })} icon={<ArrowUp aria-hidden />} disabled={props.index === 0} onClick={() => props.onMove(props.index, props.index - 1)} />
          <IconButton
            size="compact"
            variant="ghost"
            label={state.t("moveItemDown", { number })}
            icon={<ArrowDown aria-hidden />}
            disabled={props.index === props.count - 1}
            onClick={() => props.onMove(props.index, props.index + 1)}
          />
          <IconButton size="compact" variant="ghost" label={state.t("removeItem", { number })} icon={<Trash2 aria-hidden />} onClick={() => state.emit({ path: props.path, remove: true })} />
        </div>
      ) : null}
    </li>
  );
}

/**
 * A value this form cannot edit, such as a file without an editor: shown and kept as it is.
 *
 * @param props - the control properties
 * @returns the value
 */
function KeptValue(props: ControlProps): ReactElement {
  const state = useForm();
  return (
    <div id={props.id} className="flex flex-col gap-1 text-sm" aria-describedby={props.describedBy}>
      <span className={cn("break-words", props.value === undefined ? "text-muted-foreground" : "text-foreground")}>{storedText(props.value, state.t)}</span>
      <span className="flex items-center gap-1.5 text-text-secondary">
        <Lock aria-hidden className="size-3.5 shrink-0" />
        {state.t("noEditor")}
      </span>
    </div>
  );
}

/**
 * The text of a path for element ids: letters, digits and dashes only.
 *
 * @param base - the form's prefix
 * @param path - the path
 * @returns the id
 */
export function elementId(base: string, path: FieldPath): string {
  return `${base}-${fieldPathText(path).replace(/[^A-Za-z0-9_-]/g, "-")}`;
}
