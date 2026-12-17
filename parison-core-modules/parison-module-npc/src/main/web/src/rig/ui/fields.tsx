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
 * The fields of the rig editor: a number and a name that are kept while typed and stored on Enter or when the field
 * is left, Escape giving back the stored value, and stored too when the page goes away or the field unmounts; and the
 * notes that show a problem next to its field.
 *
 * @packageDocumentation
 */

import { useDraft, useLeftDraft } from "@parison/module-sdk";
import { Button, cn, Input, Label, StateIcon } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import type { RigJson } from "../../appearance/compose/compose.ts";
import { ChangedMeanwhile, CommitInput } from "../../editor/inherit/ui/CommitInput.tsx";
import { sectionMessages } from "../../editor/inherit/ui/messages.ts";
import { wholeNumber } from "../model/rig.ts";
import type { RigChange } from "../useRigChange.ts";
import type { RigProblem } from "../model/problems.ts";
import { rigMessages } from "../messages.ts";

/** A problem as the editor shows it: in words, with how bad it is. */
export interface ShownProblem {
  /** `problem` blocks what the rig is for; `notice` is worth a look. */
  readonly severity: "problem" | "notice";
  /** The words. */
  readonly text: string;
}

/**
 * Puts a problem of the rig into words.
 *
 * @param problem - the problem
 * @param t - translates
 * @returns the problem as shown
 */
export function shown(problem: RigProblem, t: ReturnType<typeof rigMessages.useT>): ShownProblem {
  return { severity: problem.severity, text: t(`problem.${problem.code}`, problem.params) };
}

/** The properties of {@link ProblemNotes}. */
export interface ProblemNotesProps {
  /** The id, for the field the notes describe. */
  readonly id?: string;
  /** The problems. */
  readonly problems: readonly ShownProblem[];
}

/**
 * Shows the problems of a field or an element, each with its state's icon and color.
 *
 * @param props - the properties
 * @returns the notes, or nothing when there is no problem
 */
export function ProblemNotes({ id, problems }: ProblemNotesProps): ReactElement | null {
  if (problems.length === 0) return null;
  return (
    <ul id={id} className="flex flex-col gap-1">
      {problems.map((each, index) => (
        <li key={index} className="text-ui flex items-start gap-1.5 text-foreground">
          <StateIcon state={each.severity === "problem" ? "problem" : "outdated"} className="mt-0.5 shrink-0" />
          <span>{each.text}</span>
        </li>
      ))}
    </ul>
  );
}

/** The properties of {@link NumberField}. */
export interface NumberFieldProps {
  /** The label. */
  readonly label: string;
  /** The stored value. */
  readonly value: number;
  /** The smallest allowed. */
  readonly min: number;
  /** The largest allowed. */
  readonly max: number;
  /** What to say when a typed value is not allowed. */
  readonly invalid: string;
  /**
   * The place the field edits, unique within the rig, such as `animation:<key>:frames`: typing that is no number
   * yet stays with the rig under it when the field unmounts, and comes back when the field does.
   */
  readonly draftKey: string;
  /**
   * Stores a value.
   *
   * @param value - the whole number typed, within the range
   * @param unattended - `true` when the person did not ask for it just now (the page goes away, a save, the field
   *   unmounts): the value is then stored at once without asking anything, and a change that would need a question is
   *   not made; see {@link numberCommit}
   * @returns `false` when it cannot be stored, so the field keeps the text; with `unattended`, anything but `true`
   *   keeps it
   */
  readonly onCommit: (value: number, unattended: boolean) => boolean | Promise<boolean>;
  /** A hint under the field. */
  readonly hint?: ReactNode;
  /** The problems of the field. */
  readonly problems?: readonly ShownProblem[];
  /** Whether the field only shows the value. */
  readonly readOnly?: boolean;
  /** Classes for the field's box. */
  readonly className?: string;
}

/** What a person typed into a {@link NumberField}. */
interface TypedNumber {
  /** The text. */
  readonly text: string;
  /** The stored value as it was when the person began to type, or when they last chose their own over it. */
  readonly base: number;
}

/**
 * A whole number field.
 *
 * @param props - the properties
 * @returns the field
 */
export function NumberField(props: NumberFieldProps): ReactElement {
  const t = sectionMessages.useT();
  const id = useId();
  const left = useLeftDraft(props.draftKey);
  const [draft, setDraft] = useState<TypedNumber | null>(() => (left === undefined ? null : (JSON.parse(left) as TypedNumber)));
  const holding = draft !== null && draft.text.trim() !== String(props.value);
  const changed = holding && draft.base !== props.value;
  const [refused, setRefused] = useState(holding && wholeNumber(draft.text, props.min, props.max) === undefined);
  const problems: ShownProblem[] = [...(refused && !changed ? [{ severity: "problem" as const, text: props.invalid }] : []), ...(props.problems ?? [])];
  const drop = (): void => {
    setDraft(null);
    setRefused(false);
  };
  const store = async (text: string): Promise<void> => {
    if (props.readOnly === true) return;
    const value = wholeNumber(text, props.min, props.max);
    if (value === undefined || !(await props.onCommit(value, false))) {
      setRefused(true);
      return;
    }
    drop();
  };
  const commit = async (): Promise<void> => {
    if (!holding) drop();
    else if (!changed) await store(draft.text);
  };
  // A number being typed is the person's until it is stored: never shown as saved, stored when the page goes away or
  // the field unmounts. Text that is no allowed number, a value that would take work away and so needs the person's
  // word, and one typed over a value that changed meanwhile stay in the field, unstored and counted as unsaved.
  const flush = (): boolean => {
    if (!holding) return true;
    if (changed || props.readOnly === true) return false;
    const value = wholeNumber(draft.text, props.min, props.max);
    if (value === undefined) {
      setRefused(true);
      return false;
    }
    if (props.onCommit(value, true) !== true) return false;
    drop();
    return true;
  };
  useDraft(props.draftKey, holding ? { flush, text: JSON.stringify(draft) } : null);
  const described = [props.hint === undefined ? null : `${id}-hint`, problems.length > 0 ? `${id}-problems` : null, changed ? `${id}-changed` : null].filter((each) => each !== null).join(" ");
  return (
    <div className={cn("flex flex-col gap-1.5", props.className)}>
      <Label htmlFor={id}>{props.label}</Label>
      <Input
        id={id}
        value={draft?.text ?? String(props.value)}
        inputMode="numeric"
        readOnly={props.readOnly}
        aria-invalid={problems.some((each) => each.severity === "problem") ? true : undefined}
        aria-describedby={described === "" ? undefined : described}
        className="figures w-28"
        onChange={(event) => setDraft({ text: event.target.value, base: draft?.base ?? props.value })}
        onBlur={() => void commit()}
        onKeyDown={(event) => {
          if (event.key === "Enter") void commit();
          if (event.key === "Escape" && draft !== null) {
            event.stopPropagation();
            drop();
          }
        }}
      />
      {props.hint === undefined ? null : (
        <p id={`${id}-hint`} className="text-caption text-text-secondary">
          {props.hint}
        </p>
      )}
      <div aria-live="polite">
        <ProblemNotes id={`${id}-problems`} problems={problems} />
      </div>
      {changed ? (
        <ChangedMeanwhile
          id={`${id}-changed`}
          onStore={
            props.readOnly === true
              ? null
              : () => {
                  // The person saw the value that is stored now and chose their own over it.
                  setDraft({ text: draft.text, base: props.value });
                  void store(draft.text);
                }
          }
          onDiscard={drop}
        >
          {t("inherit.changedMeanwhile", { value: String(props.value) })}
        </ChangedMeanwhile>
      ) : null}
    </div>
  );
}

/**
 * Makes the `onCommit` of a {@link NameField} that stores through the rig's guarded change. A name takes nothing away,
 * so nothing is asked.
 *
 * @param change - the rig's change
 * @param label - the label of the undo step
 * @param edit - puts the name into the rig
 * @returns the field's `onCommit`
 */
export function nameCommit(change: RigChange, label: string, edit: (rig: RigJson, name: string) => RigJson): NameFieldProps["onCommit"] {
  return (name) => change.now((rig) => edit(rig, name), { label });
}

/**
 * Makes the `onCommit` of a {@link NumberField} that stores through the rig's guarded change: asked by the person, a
 * change that would take work away asks first; unattended, it is made at once only when it takes nothing away.
 *
 * @param change - the rig's change
 * @param label - the label of the undo step
 * @param edit - puts the value into the rig
 * @returns the field's `onCommit`
 */
export function numberCommit(change: RigChange, label: string, edit: (rig: RigJson, value: number) => RigJson): NumberFieldProps["onCommit"] {
  return (value, unattended) => (unattended ? change.now((rig) => edit(rig, value), { label }) : change((rig) => edit(rig, value), { label }));
}

/** The properties of {@link NameField}. */
export interface NameFieldProps {
  /** The label, for assistive technology; the field shows no label of its own. */
  readonly label: string;
  /** The stored name. */
  readonly value: string;
  /**
   * The place the field edits, unique within the rig, such as `part:<id>:name`: a name that could not be stored stays
   * with the rig under it when the field unmounts, and comes back when the field does.
   */
  readonly draftKey: string;
  /**
   * Stores a name.
   *
   * @param value - the trimmed name, never empty
   * @returns `false` when it was not taken, so the field keeps the text
   */
  readonly onCommit: (value: string) => boolean;
  /** Whether the field only shows the name. */
  readonly readOnly?: boolean;
  /** The ids of what describes the field. */
  readonly describedBy?: string;
  /** Classes for the input. */
  readonly className?: string;
}

/**
 * A name field without a visible label, for a row whose name is its heading. An emptied name gives back the stored one.
 *
 * @param props - the properties
 * @returns the field
 */
export function NameField(props: NameFieldProps): ReactElement {
  return (
    <CommitInput
      value={props.value}
      label={props.label}
      describedBy={props.describedBy}
      readOnly={props.readOnly}
      className={cn("w-full min-w-0 font-medium", props.className)}
      draftKey={props.draftKey}
      onCommit={(text) => {
        const name = text.trim();
        return name === "" || name === props.value || props.onCommit(name);
      }}
    />
  );
}

/** The properties of {@link AddRow}. */
export interface AddRowProps {
  /** The row's place, unique within the rig: a name not added yet waits there while the row is gone. */
  readonly draftKey: string;
  /** The label of the name field. */
  readonly label: string;
  /** The label of the button. */
  readonly action: string;
  /**
   * Adds an element.
   *
   * @param name - the trimmed name, never empty
   * @returns whether it was added, so the field empties
   */
  readonly onAdd: (name: string) => boolean | Promise<boolean>;
  /** Why nothing can be added yet; the row is shown disabled with it. */
  readonly blocked?: string;
}

/**
 * A name field with a button that adds an element by that name.
 *
 * @param props - the properties
 * @returns the row
 */
export function AddRow(props: AddRowProps): ReactElement {
  const id = useId();
  const left = useLeftDraft(props.draftKey);
  const [name, setName] = useState(left ?? "");
  // A name typed for something not added yet is not in the rig: the page never reads as saved over it, and nothing is
  // added that the person did not add.
  useDraft(props.draftKey, name.trim() === "" ? null : { flush: () => false, text: name });
  const add = async (): Promise<void> => {
    const trimmed = name.trim();
    if (trimmed === "" || props.blocked !== undefined) return;
    if (await props.onAdd(trimmed)) setName("");
  };
  return (
    <form
      className="flex flex-col gap-1.5"
      onSubmit={(event) => {
        event.preventDefault();
        void add();
      }}
    >
      <Label htmlFor={id}>{props.label}</Label>
      <div className="flex flex-wrap items-center gap-2">
        <Input id={id} value={name} disabled={props.blocked !== undefined} aria-describedby={props.blocked === undefined ? undefined : `${id}-blocked`} className="w-56" onChange={(event) => setName(event.target.value)} />
        <Button type="submit" variant="secondary" disabled={props.blocked !== undefined || name.trim() === ""}>
          {props.action}
        </Button>
      </div>
      {props.blocked === undefined ? null : (
        <p id={`${id}-blocked`} className="text-caption text-text-secondary">
          {props.blocked}
        </p>
      )}
    </form>
  );
}

/** The properties of {@link KeyNote}. */
export interface KeyNoteProps {
  /** The id of the note. */
  readonly id?: string;
  /** The key. */
  readonly value: string;
}

/**
 * Shows the key the game uses for an element, quietly and in mono, since a renamed element keeps it.
 *
 * @param props - the properties
 * @returns the note
 */
export function KeyNote({ id, value }: KeyNoteProps): ReactElement {
  const t = rigMessages.useT();
  return (
    <span id={id} className="text-caption text-text-secondary">
      {t("key")} <span className="font-mono">{value}</span>
    </span>
  );
}
