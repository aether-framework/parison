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
 * The schema editor: the fields a team adds to a kind of document, their order, their settings and the presets new
 * fields start from.
 *
 * @packageDocumentation
 */

import { useEffect, useId, useRef, useState, type ReactElement, type ReactNode } from "react";
import { ArrowDown, ArrowUp, CircleDot, Pencil, Plus, Trash2 } from "lucide-react";
import {
  addField,
  addFieldFromPreset,
  changeFieldKind,
  fieldIdFor,
  fieldSchemaProblem,
  fieldTextIn,
  fieldTypeOf,
  moveField,
  newField,
  parseFieldNumber,
  removeField,
  removePreset,
  replaceField,
  resolveField,
  savePreset,
  type Field,
  type FieldKind,
  type FieldSchema,
} from "@parison/module-sdk";

import { Button } from "../button.tsx";
import { Checkbox } from "../checkbox.tsx";
import { IconButton } from "../icon-button.tsx";
import { Input, Label, Textarea } from "../input.tsx";
import { Select } from "../select.tsx";
import { cn } from "../../lib/cn.ts";
import { ConfirmDialog, type ConfirmDialogRequest } from "../../overlays/dialog.tsx";
import { useFieldStrings, type FieldKey, type FieldTranslate } from "./strings.ts";

/**
 * The properties of {@link FieldSchemaEditor}.
 *
 * @category Fields
 */
export interface FieldSchemaEditorProps {
  /** The schema to edit. */
  readonly schema: FieldSchema;
  /**
   * Receives the changed schema. Only schemas that can be stored arrive: a field that cannot be stored yet, such as a
   * choice without options, is held in the editor with its problem until it can.
   *
   * @param schema - the changed schema
   */
  readonly onChange: (schema: FieldSchema) => void;
  /** Whether the schema is only shown. */
  readonly readOnly?: boolean;
  /** Extra classes for the editor's outer element. */
  readonly className?: string;
  /**
   * What the person is still working on, kept by the caller so that it outlives the editor: fields that cannot be
   * stored yet, the field whose settings are open, and a new field being set up.
   *
   * @remarks
   * Give it together with {@link FieldSchemaEditorProps.onDraftsChange} wherever the editor can be unmounted while a
   * person works, such as in a tab: keep the drafts in view state (`useViewState("fieldDrafts", NO_FIELD_DRAFTS)`) and
   * nothing typed is lost when the tab or the document changes. Without it the editor keeps its drafts itself, for as
   * long as it is mounted. `undefined` together with `onDraftsChange` reads as no drafts.
   */
  readonly drafts?: FieldSchemaDrafts;
  /**
   * Receives the drafts after every change to them; makes the drafts the caller's to keep.
   *
   * @param drafts - the drafts
   */
  readonly onDraftsChange?: (drafts: FieldSchemaDrafts) => void;
}

/**
 * A new field being set up in the editor, as the person typed it so far.
 *
 * @category Fields
 */
export interface FieldAddDraft {
  /** The name typed. */
  readonly name: string;
  /** The kind picked. */
  readonly kind: FieldKind;
  /** The preset it starts from, or the empty string for none. */
  readonly start: string;
  /** The options typed, one per line, for a choice. */
  readonly options: string;
}

/**
 * What a person is still working on in a {@link FieldSchemaEditor}, so that a caller can keep it while the editor is
 * unmounted.
 *
 * @category Fields
 */
export interface FieldSchemaDrafts {
  /** Fields as the person edited them that cannot be stored yet, by field id; each is shown with its problem. */
  readonly held: Readonly<Record<string, Field>>;
  /** The field whose settings are open, or `null`. */
  readonly open: string | null;
  /** The new field being set up, or `null` when none is. */
  readonly adding: FieldAddDraft | null;
}

/**
 * No drafts: nothing held, nothing open, no new field.
 *
 * @category Fields
 */
export const NO_FIELD_DRAFTS: FieldSchemaDrafts = Object.freeze({ held: Object.freeze({}), open: null, adding: null });

/** A new field before anything is typed. */
const NEW_FIELD: FieldAddDraft = Object.freeze({ name: "", kind: "text", start: "", options: "" });

/** The kinds a person picks for a field, in the order offered. */
const KINDS: readonly FieldKind[] = ["text", "multiline", "int", "float", "bool", "color", "choice", "flags", "list", "file", "reference"];

/** The kinds offered for the items of a list. */
const ITEM_KINDS: readonly FieldKind[] = ["text", "multiline", "int", "float", "bool", "color", "choice", "file", "reference"];

/** The string naming each kind. */
const KIND_NAMES: Readonly<Record<FieldKind, FieldKey>> = {
  text: "kindText",
  multiline: "kindMultiline",
  int: "kindInt",
  float: "kindFloat",
  bool: "kindBool",
  color: "kindColor",
  choice: "kindChoice",
  flags: "kindFlags",
  list: "kindList",
  group: "kindGroup",
  file: "kindFile",
  reference: "kindReference",
  custom: "kindCustom",
};

/**
 * Returns a copy of a field with an optional attribute set, or removed when the value is `undefined`.
 *
 * @param field - the field
 * @param key - the attribute
 * @param value - its value
 * @returns the field
 */
function withAttribute<K extends "unit" | "placeholder" | "min" | "max" | "pattern" | "maxLength">(field: Field, key: K, value: Field[K] | undefined): Field {
  const copy: Field = { ...field };
  Reflect.deleteProperty(copy, key);
  return value === undefined ? copy : { ...copy, [key]: value };
}

/**
 * Drops a field's preset, keeping what the preset gave it as its own settings.
 *
 * @param field - the field, its preset resolved
 * @returns the field without a preset
 */
function detach(field: Field): Field {
  const own: Field = { ...field };
  Reflect.deleteProperty(own, "preset");
  return own;
}

/**
 * Writes a value as JSON with sorted keys, so two fields compare by content.
 *
 * @param value - the value
 * @returns the text
 */
function canonical(value: unknown): string {
  return JSON.stringify(value, (_key, inner: unknown) =>
    typeof inner === "object" && inner !== null && !Array.isArray(inner)
      ? Object.fromEntries(Object.entries(inner as Record<string, unknown>).sort(([left], [right]) => left.localeCompare(right)))
      : inner,
  );
}

/**
 * Finds what keeps a field from being stored, in words a person can act on.
 *
 * @param schema - the schema the field is in
 * @param field - the field
 * @param t - the strings
 * @returns the problem, or `undefined` when the field can be stored
 */
function fieldProblem(schema: FieldSchema, field: Field, t: FieldTranslate): string | undefined {
  const type = field.type;
  const choices = type.kind === "choice" || type.kind === "flags" ? type : type.kind === "list" && (type.item?.kind === "choice" || type.item?.kind === "flags") ? type.item : undefined;
  if (field.label.text.trim() === "") {
    return t("problemLabel");
  }
  if (choices !== undefined && choices.options.length === 0) {
    return t("problemOptions");
  }
  if (field.min !== undefined && field.max !== undefined && field.min > field.max) {
    return t("problemBounds");
  }
  if (field.pattern !== undefined) {
    try {
      new RegExp(field.pattern, "u");
    } catch {
      return t("problemPattern");
    }
  }
  const problem = schema.fields.some((other) => other.id === field.id) ? fieldSchemaProblem(replaceField(schema, field.id, field)) : fieldSchemaProblem(addField(schema, field));
  return problem === undefined ? undefined : t("problemOther", { message: problem });
}


/**
 * Edits a field schema: adds fields, orders them, edits each field's settings, and keeps presets that new fields start
 * from.
 *
 * @remarks
 * Every schema the editor emits can be stored and read back. A field a person is still setting up, such as a choice
 * that has no options yet, stays in the editor with its problem and the mark "Not saved yet" until it can be stored;
 * closing its settings does not lose it, and with {@link FieldSchemaEditorProps.drafts} kept by the caller neither does
 * unmounting the editor. The same holds for a new field being set up. Changing a field's kind keeps all its settings, and stored values that do not
 * fit the new kind are kept by every document and shown there for someone to decide. Removing a field asks first and
 * never touches stored values. A field started from a preset follows the preset until a change departs from it; then
 * it keeps the preset's settings as its own.
 *
 * @param props - the editor properties
 * @returns the editor
 * @example
 * ```tsx
 * const { schema } = useFieldSchema(settings.fields);
 * <FieldSchemaEditor schema={schema} onChange={(next) => saveSettings({ fields: writeFieldSchema(next) })} />
 * ```
 * @category Fields
 */
export function FieldSchemaEditor(props: FieldSchemaEditorProps): ReactElement {
  const { schema, onChange } = props;
  const { t, language } = useFieldStrings();
  const readOnly = props.readOnly === true;
  const [ownDrafts, setOwnDrafts] = useState<FieldSchemaDrafts>(NO_FIELD_DRAFTS);
  const kept = props.onDraftsChange !== undefined;
  const drafts = kept ? (props.drafts ?? NO_FIELD_DRAFTS) : ownDrafts;
  const setDrafts = (next: FieldSchemaDrafts): void => {
    if (props.onDraftsChange !== undefined) {
      props.onDraftsChange(next);
    } else {
      setOwnDrafts(next);
    }
  };
  const open = drafts.open;
  const adding = drafts.adding !== null;
  const setOpen = (id: string | null): void => setDrafts({ ...drafts, open: id });
  const [pending, setPending] = useState<{ readonly request: ConfirmDialogRequest; readonly then: () => void } | null>(null);
  const [announcement, setAnnouncement] = useState("");
  const headingId = useId();
  const presetsId = useId();
  const presets = Object.entries(schema.presets);
  const label = (field: Field): string => fieldTextIn(field.label, language) || field.id;
  const hold = (id: string, field: Field | undefined): void => {
    if (field === undefined && !(id in drafts.held)) {
      return;
    }
    const others = Object.entries(drafts.held).filter(([key]) => key !== id);
    const held: Record<string, Field> = Object.fromEntries(field === undefined ? others : [...others, [id, field]]);
    setDrafts({ ...drafts, held });
  };
  const commit = (field: Field): void => {
    if (fieldProblem(schema, field, t) !== undefined) {
      hold(field.id, field);
      return;
    }
    hold(field.id, undefined);
    onChange(replaceField(schema, field.id, field));
  };
  const move = (field: Field, to: number): void => {
    const next = moveField(schema, field.id, to);
    onChange(next);
    const position = next.fields.findIndex((other) => other.id === field.id) + 1;
    setAnnouncement(t("moved", { field: label(field), position, count: next.fields.length }));
  };
  return (
    <div className={cn("flex flex-col gap-6", props.className)}>
      <section aria-labelledby={headingId} className="flex flex-col gap-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 id={headingId} className="text-base font-semibold text-foreground">
            {t("schemaHeading")}
          </h3>
          {readOnly || adding ? null : (
            <Button type="button" variant="secondary" size="sm" onClick={() => setDrafts({ ...drafts, adding: NEW_FIELD })}>
              <Plus aria-hidden />
              {t("addField")}
            </Button>
          )}
        </div>
        {adding ? (
          <AddField
            schema={schema}
            draft={drafts.adding ?? NEW_FIELD}
            onDraft={(draft) => setDrafts({ ...drafts, adding: draft })}
            onCancel={() => setDrafts({ ...drafts, adding: null })}
            onAdd={(next, id) => {
              onChange(next);
              setDrafts({ ...drafts, adding: null, open: id });
            }}
          />
        ) : null}
        {schema.fields.length === 0 && !adding ? <p className="text-sm text-text-secondary">{t("schemaEmpty")}</p> : null}
        <ol className="flex flex-col">
          {schema.fields.map((stored, index) => {
            const heldField = Object.hasOwn(drafts.held, stored.id) ? drafts.held[stored.id] : undefined;
            const held = heldField === undefined ? undefined : { field: heldField, problem: fieldProblem(schema, heldField, t) };
            const field = held?.field ?? stored;
            const resolved = resolveField(schema, field);
            const name = label(field);
            const presetName = field.preset === undefined ? undefined : schema.presets[field.preset];
            return (
              <li key={stored.id} className="flex flex-col border-b border-border py-2 last:border-b-0">
                <div className="flex items-center gap-2">
                  <div className="flex min-w-0 flex-1 flex-col">
                    <span className="truncate text-sm font-medium text-foreground">{name}</span>
                    <span className="flex flex-wrap items-center gap-x-2 text-xs text-text-secondary">
                      <span>{t(KIND_NAMES[resolved.type.kind])}</span>
                      {presetName === undefined ? null : <span>{`${t("preset")}: ${label(presetName)}`}</span>}
                      {resolved.mandatory ? <span>{t("required")}</span> : null}
                      {resolved.includedInExport ? null : <span>{t("notExported")}</span>}
                      {held === undefined ? null : (
                        <span className="inline-flex items-center gap-1 text-state-unsaved-text">
                          <CircleDot aria-hidden className="size-3" />
                          {held.problem === undefined || drafts.open === stored.id ? t("notSaved") : `${t("notSaved")}: ${held.problem}`}
                        </span>
                      )}
                    </span>
                  </div>
                  {readOnly ? null : (
                    <div className="flex shrink-0 items-center">
                      <IconButton size="compact" variant="ghost" label={t("moveUp", { field: name })} icon={<ArrowUp aria-hidden />} disabled={index === 0} onClick={() => move(stored, index - 1)} />
                      <IconButton
                        size="compact"
                        variant="ghost"
                        label={t("moveDown", { field: name })}
                        icon={<ArrowDown aria-hidden />}
                        disabled={index === schema.fields.length - 1}
                        onClick={() => move(stored, index + 1)}
                      />
                      <IconButton
                        size="compact"
                        variant="ghost"
                        label={t("edit", { field: name })}
                        aria-expanded={open === stored.id}
                        icon={<Pencil aria-hidden />}
                        onClick={() => setOpen(open === stored.id ? null : stored.id)}
                      />
                      <IconButton
                        size="compact"
                        variant="ghost"
                        label={t("remove", { field: name })}
                        icon={<Trash2 aria-hidden />}
                        onClick={() =>
                          setPending({
                            request: { title: t("removeTitle", { field: name }), consequence: t("removeConsequence"), confirmLabel: t("removeConfirm"), destructive: true },
                            then: () => {
                              hold(stored.id, undefined);
                              onChange(removeField(schema, stored.id));
                            },
                          })
                        }
                      />
                    </div>
                  )}
                </div>
                {open === stored.id && !readOnly ? (
                  <FieldSettings
                    schema={schema}
                    field={field}
                    problem={held?.problem}
                    onCommit={commit}
                    onSavePreset={(name) => {
                      const id = fieldIdFor(name, Object.keys(schema.presets));
                      const preset = { ...detach(resolveField(schema, field)), id, label: { text: name, translations: {} } };
                      const withPreset = savePreset(schema, preset);
                      onChange(replaceField(withPreset, field.id, { ...detach(field), type: preset.type, preset: id }));
                    }}
                    onClose={() => setOpen(null)}
                  />
                ) : null}
              </li>
            );
          })}
        </ol>
      </section>
      <section aria-labelledby={presetsId} className="flex flex-col gap-2">
        <h3 id={presetsId} className="text-sm font-semibold text-foreground">
          {t("presetsHeading")}
        </h3>
        {presets.length === 0 ? <p className="text-sm text-text-secondary">{t("presetsEmpty")}</p> : null}
        <ul className="flex flex-col">
          {presets.map(([id, preset]) => {
            const name = label(preset);
            return (
              <li key={id} className="flex items-center gap-2 py-1.5 text-sm">
                <span className="min-w-0 flex-1 truncate text-foreground">{name}</span>
                <span className="text-xs text-text-secondary">{t(KIND_NAMES[preset.type.kind])}</span>
                {readOnly ? null : (
                  <IconButton
                    size="compact"
                    variant="ghost"
                    label={t("removePreset", { name })}
                    icon={<Trash2 aria-hidden />}
                    onClick={() =>
                      setPending({
                        request: { title: t("removePresetTitle", { name }), consequence: t("removePresetConsequence"), confirmLabel: t("removePreset", { name }), destructive: true },
                        then: () => onChange(removePreset(schema, id)),
                      })
                    }
                  />
                )}
              </li>
            );
          })}
        </ul>
      </section>
      <p role="status" className="sr-only">
        {announcement}
      </p>
      <ConfirmDialog
        request={pending?.request ?? null}
        onResolve={(confirmed) => {
          if (confirmed) {
            pending?.then();
          }
          setPending(null);
        }}
      />
    </div>
  );
}

/**
 * Splits the text of an options box into options: one per line, trimmed, blank lines and repeats left out.
 *
 * @param text - the text
 * @returns the options
 */
function optionsOf(text: string): string[] {
  return [...new Set(text.split(/\r?\n/).map((line) => line.trim()).filter((line) => line !== ""))];
}

/**
 * The form that adds a field: its name, and either its kind or the preset it starts from.
 *
 * @param props - the schema, the new field as typed so far and where each keystroke goes, what to do with the new
 *   schema and the id of the new field, and how to cancel
 * @returns the form
 */
function AddField(props: {
  readonly schema: FieldSchema;
  readonly draft: FieldAddDraft;
  readonly onDraft: (draft: FieldAddDraft) => void;
  readonly onAdd: (schema: FieldSchema, id: string) => void;
  readonly onCancel: () => void;
}): ReactElement {
  const { t, language } = useFieldStrings();
  const { name, kind, start, options } = props.draft;
  const setName = (value: string): void => props.onDraft({ ...props.draft, name: value });
  const setKind = (value: FieldKind): void => props.onDraft({ ...props.draft, kind: value });
  const setStart = (value: string): void => props.onDraft({ ...props.draft, start: value });
  const setOptions = (value: string): void => props.onDraft({ ...props.draft, options: value });
  const [problem, setProblem] = useState<string | undefined>(undefined);
  const nameRef = useRef<HTMLInputElement>(null);
  const base = useId();
  useEffect(() => nameRef.current?.focus(), []);
  const presets = Object.entries(props.schema.presets);
  const needsOptions = start === "" && (kind === "choice" || kind === "flags");
  const add = (): void => {
    if (name.trim() === "") {
      setProblem(t("problemLabel"));
      nameRef.current?.focus();
      return;
    }
    if (start !== "") {
      const next = addFieldFromPreset(props.schema, start, name.trim());
      const added = next.fields.at(-1);
      props.onAdd(next, added?.id ?? "");
      return;
    }
    const id = fieldIdFor(name, props.schema.fields.map((field) => field.id));
    const field = newField(id, name.trim(), kind);
    const withOptions = needsOptions ? { ...field, type: { ...field.type, options: optionsOf(options) } } : field;
    const found = fieldProblem(props.schema, withOptions, t);
    if (found !== undefined) {
      setProblem(found);
      return;
    }
    props.onAdd(addField(props.schema, withOptions), id);
  };
  return (
    <div className="flex flex-col gap-3 rounded-lg bg-muted/50 p-4">
      <div className="grid gap-3 sm:grid-cols-2">
        <Setting id={`${base}-name`} label={t("newFieldLabel")}>
          <Input
            ref={nameRef}
            id={`${base}-name`}
            value={name}
            aria-invalid={problem !== undefined || undefined}
            aria-describedby={problem === undefined ? undefined : `${base}-problem`}
            onChange={(event) => {
              setName(event.target.value);
              setProblem(undefined);
            }}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                event.preventDefault();
                add();
              }
            }}
          />
        </Setting>
        {presets.length === 0 ? null : (
          <Setting id={`${base}-start`} label={t("startFrom")}>
            <Select
              id={`${base}-start`}
              value={start === "" ? "-" : start}
              onValueChange={(value) => setStart(value === "-" ? "" : value)}
              options={[{ value: "-", label: t("startEmpty") }, ...presets.map(([id, preset]) => ({ value: id, label: fieldTextIn(preset.label, language) || id }))]}
            />
          </Setting>
        )}
        {start === "" ? (
          <Setting id={`${base}-kind`} label={t("newFieldKind")}>
            <Select id={`${base}-kind`} value={kind} onValueChange={(value) => setKind(value as FieldKind)} options={KINDS.map((value) => ({ value, label: t(KIND_NAMES[value]) }))} />
          </Setting>
        ) : null}
        {needsOptions ? (
          <Setting id={`${base}-options`} label={t("options")} hint={t("optionsHint")}>
            <Textarea id={`${base}-options`} rows={3} value={options} onChange={(event) => setOptions(event.target.value)} aria-describedby={`${base}-options-hint`} />
          </Setting>
        ) : null}
      </div>
      {problem === undefined ? null : (
        <p id={`${base}-problem`} className="text-sm text-state-problem-text">
          {problem}
        </p>
      )}
      <div className="flex gap-2">
        <Button type="button" variant="primary" size="sm" onClick={add}>
          {t("create")}
        </Button>
        <Button type="button" variant="tertiary" size="sm" onClick={props.onCancel}>
          {t("cancel")}
        </Button>
      </div>
    </div>
  );
}

/**
 * A labeled setting with an optional hint under it.
 *
 * @param props - the control's id, the label, the hint and the control
 * @returns the setting
 */
function Setting(props: { readonly id: string; readonly label: string; readonly hint?: string; readonly children: ReactNode }): ReactElement {
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <Label htmlFor={props.id}>{props.label}</Label>
      {props.children}
      {props.hint === undefined ? null : (
        <p id={`${props.id}-hint`} className="text-xs text-text-secondary">
          {props.hint}
        </p>
      )}
    </div>
  );
}

/**
 * A yes-or-no setting with its hint.
 *
 * @param props - the id, label, hint, state and handler
 * @returns the setting
 */
function Toggle(props: { readonly id: string; readonly label: string; readonly hint: string; readonly checked: boolean; readonly onChange: (checked: boolean) => void }): ReactElement {
  return (
    <div className="flex items-start gap-2">
      <Checkbox id={props.id} aria-label={props.label} aria-describedby={`${props.id}-hint`} checked={props.checked} onCheckedChange={props.onChange} />
      <div className="flex flex-col">
        <Label htmlFor={props.id}>{props.label}</Label>
        <p id={`${props.id}-hint`} className="text-xs text-text-secondary">
          {props.hint}
        </p>
      </div>
    </div>
  );
}

/**
 * A number setting typed as text: blank removes it, text that is no number stays with its problem.
 *
 * @param props - the id, label, value and handler
 * @returns the setting
 */
function NumberSetting(props: { readonly id: string; readonly label: string; readonly whole: boolean; readonly value: number | undefined; readonly onChange: (value: number | undefined) => void }): ReactElement {
  const { t } = useFieldStrings();
  const [text, setText] = useState(props.value === undefined ? "" : String(props.value));
  const parsed = parseFieldNumber(props.whole ? "int" : "float", text);
  const problem = parsed?.problem === undefined ? undefined : t(props.whole ? "draftWhole" : "draftNumber");
  return (
    <Setting id={props.id} label={props.label}>
      <Input
        id={props.id}
        inputMode={props.whole ? "numeric" : "decimal"}
        className="tabular-nums"
        value={text}
        aria-invalid={problem !== undefined || undefined}
        aria-describedby={problem === undefined ? undefined : `${props.id}-problem`}
        onChange={(event) => {
          const next = event.target.value;
          setText(next);
          const value = parseFieldNumber(props.whole ? "int" : "float", next);
          if (value === undefined) {
            props.onChange(undefined);
          } else if (value.problem === undefined) {
            props.onChange(value.value);
          }
        }}
      />
      {problem === undefined ? null : (
        <p id={`${props.id}-problem`} className="text-xs text-state-problem-text">
          {problem}
        </p>
      )}
    </Setting>
  );
}

/** The properties of {@link FieldSettings}. */
interface FieldSettingsProps {
  /** The schema. */
  readonly schema: FieldSchema;
  /** The field as stored or held. */
  readonly field: Field;
  /** Why the held field cannot be stored, if it cannot. */
  readonly problem: string | undefined;
  /**
   * Stores the edited field, or holds it with its problem.
   *
   * @param field - the field
   */
  readonly onCommit: (field: Field) => void;
  /**
   * Saves the field as a preset under a name and links it to the preset.
   *
   * @param name - the preset's name
   */
  readonly onSavePreset: (name: string) => void;
  /** Closes the settings. */
  readonly onClose: () => void;
}

/**
 * The settings of one field.
 *
 * @param props - the settings properties
 * @returns the settings
 */
function FieldSettings(props: FieldSettingsProps): ReactElement {
  const { t, language } = useFieldStrings();
  const base = useId();
  const { schema, field } = props;
  const resolved = resolveField(schema, field);
  const type = resolved.type;
  const kind = type.kind;
  const choices = kind === "choice" || kind === "flags" ? type : kind === "list" && (type.item?.kind === "choice" || type.item?.kind === "flags") ? type.item : undefined;
  const [options, setOptions] = useState((choices?.options ?? []).join("\n"));
  const [kindChanged, setKindChanged] = useState(false);
  const [presetName, setPresetName] = useState<string | undefined>(undefined);
  const nameRef = useRef<HTMLInputElement>(null);
  useEffect(() => nameRef.current?.focus(), []);
  const update = (edit: (field: Field) => Field): void => {
    const wanted = edit(resolved);
    if (field.preset === undefined) {
      props.onCommit(edit(field));
      return;
    }
    const own = edit(field);
    const follows = canonical(wanted.type) === canonical(resolved.type) && canonical(detach(resolveField(schema, own))) === canonical(detach(wanted));
    props.onCommit(follows ? own : detach(wanted));
  };
  const setOptionsText = (text: string): void => {
    setOptions(text);
    const list = optionsOf(text);
    update((current) =>
      current.type.kind === "list" && current.type.item !== undefined
        ? { ...current, type: { ...current.type, item: { ...current.type.item, options: list } } }
        : { ...current, type: { ...current.type, options: list } },
    );
  };
  const presets = Object.entries(schema.presets).filter(([, preset]) => preset.type.kind === kind);
  const kinds = kind === "group" || kind === "custom" ? [...KINDS, kind] : KINDS;
  const id = (name: string): string => `${base}-${name}`;
  return (
    <div className="mt-2 flex flex-col gap-4 rounded-lg bg-muted/50 p-4">
      <div className="grid gap-3 sm:grid-cols-2">
        <Setting id={id("name")} label={t("fieldName")}>
          <Input
            ref={nameRef}
            id={id("name")}
            value={field.label.text}
            onChange={(event) => update((current) => ({ ...current, label: { ...current.label, text: event.target.value } }))}
          />
        </Setting>
        <Setting id={id("kind")} label={t("kind")} {...(kindChanged ? { hint: t("kindChanged") } : {})}>
          <Select
            id={id("kind")}
            value={kind}
            {...(kindChanged ? { "aria-describedby": `${id("kind")}-hint` } : {})}
            onValueChange={(value) => {
              setKindChanged(true);
              update((current) => changeFieldKind(current, value as FieldKind));
            }}
            options={kinds.map((value) => ({ value, label: t(KIND_NAMES[value]) }))}
          />
        </Setting>
        {kind === "list" ? (
          <Setting id={id("item")} label={t("itemKind")}>
            <Select
              id={id("item")}
              value={type.item?.kind ?? "text"}
              onValueChange={(value) => update((current) => ({ ...current, type: { ...current.type, item: fieldTypeOf(value as FieldKind) } }))}
              options={ITEM_KINDS.map((value) => ({ value, label: t(KIND_NAMES[value]) }))}
            />
          </Setting>
        ) : null}
        {choices === undefined ? null : (
          <Setting id={id("options")} label={t("options")} hint={t("optionsHint")}>
            <Textarea id={id("options")} rows={4} value={options} aria-describedby={`${id("options")}-hint`} onChange={(event) => setOptionsText(event.target.value)} />
          </Setting>
        )}
        {kind === "text" || kind === "multiline" ? (
          <>
            <Setting id={id("placeholder")} label={t("placeholder")} hint={t("placeholderHint")}>
              <Input
                id={id("placeholder")}
                aria-describedby={`${id("placeholder")}-hint`}
                value={resolved.placeholder?.text ?? ""}
                onChange={(event) =>
                  update((current) => withAttribute(current, "placeholder", event.target.value === "" ? undefined : { text: event.target.value, translations: current.placeholder?.translations ?? {} }))
                }
              />
            </Setting>
            <NumberSetting id={id("length")} label={t("maxLength")} whole value={resolved.maxLength} onChange={(value) => update((current) => withAttribute(current, "maxLength", value))} />
            <Setting id={id("pattern")} label={t("pattern")} hint={t("patternHint")}>
              <Input
                id={id("pattern")}
                className="font-mono"
                spellCheck={false}
                aria-describedby={`${id("pattern")}-hint`}
                value={resolved.pattern ?? ""}
                onChange={(event) => update((current) => withAttribute(current, "pattern", event.target.value === "" ? undefined : event.target.value))}
              />
            </Setting>
          </>
        ) : null}
        {kind === "int" || kind === "float" ? (
          <Setting id={id("unit")} label={t("unit")}>
            <Input id={id("unit")} value={resolved.unit ?? ""} onChange={(event) => update((current) => withAttribute(current, "unit", event.target.value === "" ? undefined : event.target.value))} />
          </Setting>
        ) : null}
        {kind === "int" || kind === "float" || kind === "list" || kind === "flags" ? (
          <>
            <NumberSetting id={id("min")} label={t("min")} whole={kind !== "float"} value={resolved.min} onChange={(value) => update((current) => withAttribute(current, "min", value))} />
            <NumberSetting id={id("max")} label={t("max")} whole={kind !== "float"} value={resolved.max} onChange={(value) => update((current) => withAttribute(current, "max", value))} />
          </>
        ) : null}
        {presets.length === 0 && field.preset === undefined ? null : (
          <Setting id={id("preset")} label={t("preset")}>
            <Select
              id={id("preset")}
              value={field.preset ?? "-"}
              onValueChange={(value) => {
                const preset = schema.presets[value];
                props.onCommit(preset === undefined ? detach(resolved) : { ...detach(field), type: preset.type, preset: value });
              }}
              options={[{ value: "-", label: t("presetNone") }, ...presets.map(([presetId, preset]) => ({ value: presetId, label: fieldTextIn(preset.label, language) || presetId }))]}
            />
          </Setting>
        )}
      </div>
      <div className="flex flex-col gap-3">
        <Toggle id={id("mandatory")} label={t("mandatory")} hint={t("mandatoryHint")} checked={resolved.mandatory} onChange={(checked) => update((current) => ({ ...current, mandatory: checked }))} />
        <Toggle id={id("readonly")} label={t("readOnlyField")} hint={t("readOnlyHint")} checked={resolved.readOnly} onChange={(checked) => update((current) => ({ ...current, readOnly: checked }))} />
        <Toggle
          id={id("export")}
          label={t("includedInExport")}
          hint={t("includedInExportHint")}
          checked={resolved.includedInExport}
          onChange={(checked) => update((current) => ({ ...current, includedInExport: checked }))}
        />
      </div>
      {props.problem === undefined ? null : (
        <p className="flex items-center gap-1.5 text-sm text-state-problem-text">
          <CircleDot aria-hidden className="size-3.5 shrink-0" />
          {`${t("notSaved")}: ${props.problem}`}
        </p>
      )}
      {presetName === undefined ? null : (
        <div className="flex flex-wrap items-end gap-2">
          <Setting id={id("preset-name")} label={t("presetName")}>
            <Input id={id("preset-name")} value={presetName} onChange={(event) => setPresetName(event.target.value)} />
          </Setting>
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={() => {
              if (presetName.trim() !== "") {
                props.onSavePreset(presetName.trim());
                setPresetName(undefined);
              }
            }}
          >
            {t("save")}
          </Button>
          <Button type="button" variant="tertiary" size="sm" onClick={() => setPresetName(undefined)}>
            {t("cancel")}
          </Button>
        </div>
      )}
      <div className="flex flex-wrap gap-2">
        <Button type="button" variant="secondary" size="sm" onClick={props.onClose}>
          {t("done")}
        </Button>
        {presetName === undefined && props.problem === undefined ? (
          <Button type="button" variant="tertiary" size="sm" onClick={() => setPresetName(fieldTextIn(field.label, language))}>
            {t("saveAsPreset")}
          </Button>
        ) : null}
      </div>
    </div>
  );
}
