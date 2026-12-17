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
 * The field form: renders a field schema with the values of one document and reports each change as a patch.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useId, useMemo, useRef, useState, type ReactElement } from "react";
import { Lock, OctagonX, TriangleAlert, X } from "lucide-react";
import {
  checkFieldForm,
  fieldEditorKey,
  fieldPathText,
  fieldTextIn,
  resolveField,
  useFieldEditors,
  type CustomFieldCheck,
  type Field,
  type FieldChange,
  type FieldPath,
  type FieldSchema,
  type FieldType,
} from "@parison/module-sdk";

import { Button } from "../button.tsx";
import { IconButton } from "../icon-button.tsx";
import { Label } from "../input.tsx";
import { cn } from "../../lib/cn.ts";
import { ConfirmDialog, type ConfirmDialogRequest } from "../../overlays/dialog.tsx";
import { elementId, FieldControl } from "./field-controls.tsx";
import {
  FormContext,
  isMisfit,
  pendingDraft,
  storedText,
  useForm,
  usesDraft,
  violationText,
  type Draft,
  type FormState,
  type MisfitDecision,
  type RowProps,
} from "./form-state.ts";
import { useFieldStrings } from "./strings.ts";

/**
 * The properties of {@link FieldForm}.
 *
 * @category Fields
 */
export interface FieldFormProps {
  /** The schema to render, as `useFieldSchema` reads it. */
  readonly schema: FieldSchema;
  /** The values stored on this document, by field id. Values of removed fields are kept and listed. */
  readonly values: Readonly<Record<string, unknown>>;
  /**
   * Receives each change as a patch at a path. Apply it with `applyFieldChange` and store the result; the form never
   * writes on its own, so a schema that changes while someone types never changes a stored value.
   *
   * @param change - the change
   */
  readonly onChange: (change: FieldChange) => void;
  /** Values this document inherits, such as an archetype's, shown grey where it stores none of its own. */
  readonly inherited?: Readonly<Record<string, unknown>>;
  /** Who the inherited values come from, by name, such as "Villager". */
  readonly inheritedFrom?: string;
  /** Whether nothing can be changed, as for a reviewer without edit rights. */
  readonly readOnly?: boolean;
  /** The checks of custom types by id, so their problems show. */
  readonly customChecks?: ReadonlyMap<string, CustomFieldCheck>;
  /** The form's accessible name, such as the document's name. */
  readonly "aria-label"?: string;
  /** Extra classes for the form's outer element. */
  readonly className?: string;
}

/** A question waiting in the confirm dialog, with what to do on yes. */
interface Pending {
  /** The question. */
  readonly request: ConfirmDialogRequest;
  /** What to do when confirmed. */
  readonly then: () => void;
}

/**
 * Returns a map without one key, or the same map when it lacks the key.
 *
 * @param map - the map
 * @param key - the key
 * @returns the map without it
 */
function without<V>(map: ReadonlyMap<string, V>, key: string): ReadonlyMap<string, V> {
  if (!map.has(key)) {
    return map;
  }
  const next = new Map(map);
  next.delete(key);
  return next;
}

/**
 * Finds the type at a path of the schema.
 *
 * @param schema - the schema
 * @param path - the path
 * @returns the type, or `undefined` when no field is there any more
 */
function typeAt(schema: FieldSchema, path: FieldPath): FieldType | undefined {
  const [first, ...rest] = path;
  const top = schema.fields.find((field) => field.id === first);
  let type = top === undefined ? undefined : resolveField(schema, top).type;
  for (const step of rest) {
    if (type === undefined) {
      return undefined;
    }
    if (typeof step === "number") {
      type = type.kind === "list" ? type.item : undefined;
    } else {
      const member = type.kind === "group" ? type.fields.find((field) => field.id === step) : undefined;
      type = member === undefined ? undefined : resolveField(schema, member).type;
    }
  }
  return type;
}

/**
 * Renders a field schema with a document's values: one labeled control per field, its problems beside it, inherited
 * values grey with their source, and a decision for every stored value that no longer fits its field.
 *
 * @remarks
 * The form is controlled and never writes on its own: it reports each change a person makes as a {@link FieldChange}
 * and the caller stores it. A value is never changed or dropped because the schema changed. A value that no longer
 * fits (a text where a number is expected, an option that was removed) is shown as it is stored with three answers:
 * keep it, replace it, or discard it after a question. Values whose field was removed are listed at the end until
 * someone discards them. A number or color that is typed but is not a value yet stays in its control with its problem
 * and is never stored half-typed.
 *
 * Custom types and files are edited by the editors modules register with `FieldEditorsProvider`; a type without an
 * editor shows its value read-only and keeps it.
 *
 * @param props - the form properties
 * @returns the form
 * @example
 * ```tsx
 * const { schema } = useFieldSchema(stored.schema);
 * <FieldForm
 *   schema={schema}
 *   values={character.values}
 *   inherited={archetype.values}
 *   inheritedFrom={archetype.name}
 *   onChange={(change) => save(applyFieldChange(character.values, change))}
 * />
 * ```
 * @category Fields
 */
export function FieldForm(props: FieldFormProps): ReactElement {
  const { schema, values, onChange, inherited, inheritedFrom, customChecks } = props;
  const { t, language } = useFieldStrings();
  const editors = useFieldEditors();
  const base = useId();
  const [drafts, setDrafts] = useState<ReadonlyMap<string, Draft>>(new Map());
  const [decisions, setDecisions] = useState<ReadonlyMap<string, MisfitDecision>>(new Map());
  const [pending, setPending] = useState<Pending | null>(null);
  const shown = useMemo(() => (inherited === undefined ? values : { ...inherited, ...values }), [inherited, values]);
  const report = useMemo(() => checkFieldForm(schema, shown, customChecks), [schema, shown, customChecks]);
  const emit = useCallback((change: FieldChange, keepDraft = false): void => {
    const key = fieldPathText(change.path);
    setDecisions((current) => without(current, key));
    if (!keepDraft) {
      setDrafts((current) => without(current, key));
    }
    onChange(change);
  }, [onChange]);
  const setDraft = useCallback((path: FieldPath, draft: Draft | undefined): void => {
    const key = fieldPathText(path);
    setDrafts((current) => (draft === undefined ? without(current, key) : new Map(current).set(key, draft)));
  }, []);
  const decide = useCallback((path: FieldPath, decision: MisfitDecision | undefined): void => {
    const key = fieldPathText(path);
    setDecisions((current) => (decision === undefined ? without(current, key) : new Map(current).set(key, decision)));
  }, []);
  const confirm = useCallback((request: ConfirmDialogRequest, then: () => void): void => setPending({ request, then }), []);
  const state: FormState = {
    schema,
    report,
    editors,
    t,
    language,
    readOnly: props.readOnly === true,
    Row: FieldRow,
    base,
    drafts,
    decisions,
    emit,
    setDraft,
    decide,
    confirm,
  };
  const unknown = report.unknown.filter((key) => Object.hasOwn(values, key));
  const orphans = [...drafts.values()].filter((draft) => typeAt(schema, draft.path) === undefined && pendingDraft(state, draft.path, valueAt(values, draft.path)) !== undefined);
  return (
    <FormContext.Provider value={state}>
      <div role="group" aria-label={props["aria-label"]} className={cn("flex flex-col gap-5", props.className)}>
        {schema.fields.map((field) => {
          const own = Object.hasOwn(values, field.id);
          const from = inherited !== undefined && Object.hasOwn(inherited, field.id) ? inheritedFrom : undefined;
          return (
            <FieldRow
              key={field.id}
              field={field}
              path={[field.id]}
              value={own ? values[field.id] : inherited?.[field.id]}
              inherited={!own && from !== undefined}
              {...(from === undefined ? {} : { source: from })}
              resettable={own && from !== undefined}
            />
          );
        })}
        {unknown.length === 0 && orphans.length === 0 ? null : (
          <UnknownValues path={[]} entries={unknown.map((key) => ({ key, value: values[key] }))} orphans={orphans} />
        )}
      </div>
      <ConfirmDialog
        request={pending?.request ?? null}
        onResolve={(confirmed) => {
          if (confirmed) {
            pending?.then();
          }
          setPending(null);
        }}
      />
    </FormContext.Provider>
  );
}

/**
 * Reads the value at a path, never throwing.
 *
 * @param values - the values
 * @param path - the path
 * @returns the value, or `undefined`
 */
function valueAt(values: unknown, path: FieldPath): unknown {
  let current = values;
  for (const step of path) {
    if (typeof current !== "object" || current === null) {
      return undefined;
    }
    current = (current as Record<string | number, unknown>)[step];
  }
  return current;
}

/**
 * One field: its label and marks, its control or the decision about a value that does not fit, its problems and any
 * text typed but not stored.
 *
 * @param props - the row properties
 * @returns the row
 */
function FieldRow(props: RowProps): ReactElement {
  const state = useForm();
  const { t } = state;
  const field = resolveField(state.schema, props.field);
  const type = field.type;
  const key = fieldPathText(props.path);
  const id = elementId(state.base, props.path);
  const label = fieldTextIn(field.label, state.language);
  const stored = props.inherited ? undefined : props.value;
  const misfit = props.value !== undefined && state.report.misfit(props.path);
  const decision = state.decisions.get(key);
  const readOnly = state.readOnly || field.readOnly;
  const messages = state.report.at(props.path).filter((violation) => !isMisfit(violation));
  const showControl = !misfit || decision === "replace";
  const registered = state.editors.has(fieldEditorKey(type));
  const draftInControl = showControl && usesDraft(type.kind) && !registered;
  const draft = draftInControl ? undefined : pendingDraft(state, props.path, stored);
  const problemsId = `${id}-problems`;
  const hintId = `${id}-hint`;
  const describedBy = [messages.length > 0 ? problemsId : undefined, props.inherited && props.source !== undefined ? hintId : undefined].filter(Boolean).join(" ") || undefined;
  const composite = !registered && (type.kind === "group" || type.kind === "flags" || type.kind === "list");
  const header = (
    <span className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
      {composite || props.item === true ? (
        <span className="text-sm font-medium text-foreground">{label}</span>
      ) : type.kind === "bool" && showControl && !registered ? null : (
        <Label htmlFor={id}>{label}</Label>
      )}
      {field.mandatory ? <span className="text-xs text-text-secondary">{t("required")}</span> : null}
      {field.readOnly ? (
        <span className="inline-flex items-center gap-1 text-xs text-state-readonly-text">
          <Lock aria-hidden className="size-3" />
          {t("readOnly")}
        </span>
      ) : null}
      {props.inherited && props.source !== undefined ? (
        <>
          <span className="text-xs text-text-secondary">{t("inheritedFrom", { name: props.source })}</span>
          <span id={hintId} className="sr-only">
            {t("inheritedHint", { name: props.source })}
          </span>
        </>
      ) : null}
      {props.resettable === true && props.source !== undefined && !readOnly ? (
        <Button type="button" variant="tertiary" size="sm" className="h-auto px-1 py-0 text-xs" onClick={() => state.emit({ path: props.path, remove: true })}>
          {t("resetToInherited", { name: props.source })}
        </Button>
      ) : null}
    </span>
  );
  const control = showControl ? (
    <FieldControl
      field={field}
      type={type}
      path={props.path}
      value={misfit ? undefined : props.value}
      inherited={misfit ? false : props.inherited}
      id={id}
      {...(describedBy === undefined ? {} : { describedBy })}
      invalid={messages.length > 0}
      readOnly={readOnly}
      {...(props.item === true ? { label } : {})}
    />
  ) : null;
  const body =
    type.kind === "group" && !registered && showControl ? (
      <GroupBody field={field} type={type} path={props.path} value={misfit ? undefined : props.value} inherited={props.inherited} />
    ) : (
      control
    );
  const rest = (
    <>
      {misfit ? <MisfitPanel field={field} path={props.path} value={props.value} own={!props.inherited} readOnly={readOnly} decision={decision} /> : null}
      {misfit && decision !== "replace" ? null : body}
      {messages.length === 0 ? null : (
        <ul id={problemsId} className="flex flex-col gap-0.5">
          {messages.map((violation) => (
            <li key={`${violation.code}-${violation.message}`} className="flex items-start gap-1.5 text-sm text-state-problem-text">
              <OctagonX aria-hidden className="mt-0.5 size-3.5 shrink-0" />
              <span>{violationText(violation, field, t)}</span>
            </li>
          ))}
        </ul>
      )}
      {draft === undefined ? null : <DraftNote draft={draft} kind={type.kind} readOnly={readOnly} />}
    </>
  );
  if (composite) {
    return (
      <fieldset className="flex min-w-0 flex-col gap-2">
        <legend className="mb-2">{header}</legend>
        {rest}
      </fieldset>
    );
  }
  if (type.kind === "bool" && showControl && !registered && props.item !== true) {
    return (
      <div className="flex flex-col gap-1.5">
        <div className="flex items-center gap-2">
          {control}
          <Label htmlFor={id}>{label}</Label>
          {header}
        </div>
        {misfit ? <MisfitPanel field={field} path={props.path} value={props.value} own={!props.inherited} readOnly={readOnly} decision={decision} /> : null}
        {messages.length === 0 ? null : (
          <ul id={problemsId} className="flex flex-col gap-0.5">
            {messages.map((violation) => (
              <li key={`${violation.code}-${violation.message}`} className="flex items-start gap-1.5 text-sm text-state-problem-text">
                <OctagonX aria-hidden className="mt-0.5 size-3.5 shrink-0" />
                <span>{violationText(violation, field, t)}</span>
              </li>
            ))}
          </ul>
        )}
        {draft === undefined ? null : <DraftNote draft={draft} kind={type.kind} readOnly={readOnly} />}
      </div>
    );
  }
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      {props.item === true ? null : header}
      {rest}
    </div>
  );
}

/**
 * The members of a group, and any stored entries of it whose member was removed.
 *
 * @param props - the group's field, type, path, value and whether it is inherited
 * @returns the members
 */
function GroupBody(props: {
  readonly field: Field;
  readonly type: FieldType;
  readonly path: FieldPath;
  readonly value: unknown;
  readonly inherited: boolean;
}): ReactElement {
  const state = useForm();
  const object = typeof props.value === "object" && props.value !== null && !Array.isArray(props.value) ? (props.value as Record<string, unknown>) : {};
  const known = new Set(props.type.fields.map((member) => member.id));
  const unknown = props.inherited ? [] : Object.keys(object).filter((key) => !known.has(key));
  return (
    <div className="flex flex-col gap-4">
      {props.type.fields.map((member) => (
        <state.Row key={member.id} field={member} path={[...props.path, member.id]} value={object[member.id]} inherited={props.inherited} />
      ))}
      {unknown.length === 0 ? null : <UnknownValues path={props.path} entries={unknown.map((key) => ({ key, value: object[key] }))} orphans={[]} />}
    </div>
  );
}

/** The properties of {@link MisfitPanel}. */
interface MisfitPanelProps {
  /** The field, its preset resolved. */
  readonly field: Field;
  /** Where the value lives. */
  readonly path: FieldPath;
  /** The value as it is stored or inherited. */
  readonly value: unknown;
  /** Whether the value is stored on this document rather than inherited. */
  readonly own: boolean;
  /** Whether nothing can be changed. */
  readonly readOnly: boolean;
  /** What the person decided so far. */
  readonly decision: MisfitDecision | undefined;
}

/**
 * A value that does not fit its field any more: shown exactly as stored, with the choice to keep it, replace it or
 * discard it. Nothing happens to the value until someone chooses.
 *
 * @param props - the panel properties
 * @returns the panel
 */
function MisfitPanel(props: MisfitPanelProps): ReactElement {
  const state = useForm();
  const { t } = state;
  const panel = useRef<HTMLDivElement>(null);
  const moved = useRef(false);
  const titleId = `${elementId(state.base, props.path)}-misfit`;
  const label = fieldTextIn(props.field.label, state.language);
  const stored = storedText(props.value, t);
  useEffect(() => {
    if (!moved.current) {
      return;
    }
    moved.current = false;
    const target =
      panel.current?.querySelector<HTMLElement>("[data-misfit-focus]")
      ?? panel.current?.parentElement?.querySelector<HTMLElement>("input:not([type=color]), textarea, button[role=combobox], button[role=checkbox]");
    target?.focus();
  }, [props.decision]);
  const choose = (decision: MisfitDecision | undefined): void => {
    moved.current = true;
    state.decide(props.path, decision);
  };
  const discard = (): void => {
    state.confirm(
      {
        title: t("discardTitle", { field: label }),
        consequence: t("discardConsequence", { value: stored }),
        confirmLabel: t("discard"),
        destructive: true,
      },
      () => state.emit({ path: props.path, remove: true }),
    );
  };
  const pick = props.field.type.kind === "choice" || props.field.type.kind === "flags" || props.field.type.kind === "bool";
  const title = (
    <span id={titleId} className="inline-flex items-center gap-1.5 font-medium text-state-problem-text">
      <TriangleAlert aria-hidden className="size-4 shrink-0" />
      {t("misfit")}
    </span>
  );
  if (props.decision === "keep") {
    return (
      <div ref={panel} className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
        {title}
        <span className="break-words text-foreground">{t("misfitStored", { value: stored })}</span>
        <span className="text-text-secondary">{t("misfitKept")}</span>
        <Button type="button" variant="tertiary" size="sm" data-misfit-focus onClick={() => choose(undefined)}>
          {t("decideAgain")}
        </Button>
      </div>
    );
  }
  if (props.decision === "replace") {
    return (
      <div ref={panel} className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
        <span className="break-words text-text-secondary">{t("misfitStored", { value: stored })}</span>
        <Button type="button" variant="tertiary" size="sm" onClick={() => choose(undefined)}>
          {t("cancel")}
        </Button>
      </div>
    );
  }
  return (
    <div ref={panel} role="group" aria-labelledby={titleId} className="flex flex-col gap-2 rounded-md bg-state-problem-wash px-3 py-2.5 text-sm">
      {title}
      <span className="break-words text-foreground">{t("misfitStored", { value: stored })}</span>
      {props.readOnly ? null : (
        <div className="flex flex-wrap gap-2">
          {props.own ? (
            <Button type="button" variant="secondary" size="sm" data-misfit-focus onClick={() => choose("keep")}>
              {t("keep")}
            </Button>
          ) : null}
          <Button type="button" variant="secondary" size="sm" onClick={() => choose("replace")}>
            {pick ? t("pickValue") : t("replace")}
          </Button>
          {props.own ? (
            <Button type="button" variant="destructive-inline" size="sm" onClick={discard}>
              {t("discard")}
            </Button>
          ) : null}
        </div>
      )}
    </div>
  );
}

/**
 * Text typed into a control that is gone or changed kind, which the form did not store: shown so it is not lost, with
 * the choice to store it as text where the field takes text, or to discard it.
 *
 * @param props - the draft, the kind of the field it now belongs to and whether nothing can be changed
 * @returns the note
 */
function DraftNote(props: { readonly draft: Draft; readonly kind: FieldType["kind"] | undefined; readonly readOnly: boolean }): ReactElement {
  const state = useForm();
  const { t } = state;
  const text = props.kind === "multiline" || (props.kind === "text" && !/[\r\n]/.test(props.draft.text));
  return (
    <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm">
      <span className="break-words text-text-secondary">{t("notStored", { text: props.draft.text })}</span>
      {props.readOnly ? null : (
        <>
          {text ? (
            <Button type="button" variant="tertiary" size="sm" onClick={() => state.emit({ path: props.draft.path, value: props.draft.text })}>
              {t("storeTyped")}
            </Button>
          ) : null}
          <IconButton size="compact" variant="ghost" label={t("discardTyped")} icon={<X aria-hidden />} onClick={() => state.setDraft(props.draft.path, undefined)} />
        </>
      )}
    </div>
  );
}

/**
 * The stored values whose field was removed, and text typed for a field that is gone: kept until someone discards them.
 *
 * @param props - the path of the object they are in, its entries without a field, and the orphaned drafts
 * @returns the list
 */
function UnknownValues(props: {
  readonly path: FieldPath;
  readonly entries: readonly { readonly key: string; readonly value: unknown }[];
  readonly orphans: readonly Draft[];
}): ReactElement {
  const state = useForm();
  const { t } = state;
  const headId = `${elementId(state.base, props.path)}-unknown`;
  return (
    <section aria-labelledby={headId} className="flex flex-col gap-2 border-t border-border pt-4">
      <p id={headId} className="flex items-center gap-1.5 text-sm font-medium text-state-outdated-text">
        <TriangleAlert aria-hidden className="size-4 shrink-0" />
        {t("unknownHeading")}
      </p>
      <p className="text-sm text-text-secondary">{t("unknownHint")}</p>
      <ul className="flex flex-col gap-1.5">
        {props.entries.map((entry) => {
          const keyId = `${headId}-${entry.key.replace(/[^A-Za-z0-9_-]/g, "-")}`;
          const stored = storedText(entry.value, t);
          return (
            <li key={entry.key} className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
              <span id={keyId} className="font-mono text-xs text-text-secondary">
                {entry.key}
              </span>
              <span className="min-w-0 break-words text-foreground">{stored}</span>
              {state.readOnly ? null : (
                <Button
                  type="button"
                  variant="destructive-inline"
                  size="sm"
                  aria-describedby={keyId}
                  onClick={() =>
                    state.confirm(
                      {
                        title: t("discardUnknownTitle", { key: entry.key }),
                        consequence: t("discardUnknownConsequence", { value: stored }),
                        confirmLabel: t("discard"),
                        destructive: true,
                      },
                      () => state.emit({ path: [...props.path, entry.key], remove: true }),
                    )
                  }
                >
                  {t("discard")}
                </Button>
              )}
            </li>
          );
        })}
        {props.orphans.map((draft) => (
          <li key={fieldPathText(draft.path)}>
            <DraftNote draft={draft} kind={undefined} readOnly={state.readOnly} />
          </li>
        ))}
      </ul>
    </section>
  );
}
