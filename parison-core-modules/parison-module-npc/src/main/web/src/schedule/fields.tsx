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
 * The small fields the schedule editor repeats: a name that is stored when the person is done typing, and an
 * "add" button that opens into a name field.
 *
 * @packageDocumentation
 */

import { useDraft, useLeftDraft } from "@parison/module-sdk";
import { Button, Input, Label } from "@parison/ui";
import { Plus } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { CommitInput } from "../editor/inherit/ui/CommitInput.tsx";

import { scheduleMessages } from "./messages.ts";

/** The properties of {@link NameField}. */
export interface NameFieldProps {
  /** The field's accessible name. */
  readonly label: string;
  /** The stored name. */
  readonly value: string;
  /** The field's place, unique within the schedule: a name that could not be stored waits there. */
  readonly draftKey: string;
  /**
   * Stores a changed, non-blank name.
   *
   * @param name - the trimmed name
   * @returns anything; `false`, at once or as a promise, when it was not taken
   */
  readonly onCommit: (name: string) => unknown;
  /** Whether the name is only shown. */
  readonly readOnly: boolean;
  /** Extra classes for the input. */
  readonly className?: string;
}

/**
 * A name stored when the person leaves the field or presses Enter; Escape puts the stored name back, and a blank name
 * is never stored.
 *
 * @param props - the field's properties
 * @returns the field
 */
export function NameField(props: NameFieldProps): ReactElement {
  const { label, value, onCommit, readOnly, className, draftKey } = props;
  return (
    <CommitInput
      label={label}
      value={value}
      readOnly={readOnly}
      className={className}
      draftKey={draftKey}
      onCommit={(text) => {
        const name = text.trim();
        return name === "" || name === value || onCommit(name);
      }}
    />
  );
}

/** The properties of {@link AddByName}. */
export interface AddByNameProps {
  /** The button's words, which open the field. */
  readonly open: string;
  /** The name field's label, shown beside it. */
  readonly label: string;
  /** The adding button's words. */
  readonly create: string;
  /** The control's place, unique within the schedule: a name not added yet waits there while the control is gone. */
  readonly draftKey: string;
  /**
   * Adds the thing under a name.
   *
   * @param name - the trimmed, non-blank name
   * @returns anything; `false`, at once or as a promise, when it was not added
   */
  readonly onAdd: (name: string) => unknown;
}

/**
 * A quiet "add" button that opens into a name field; Enter or the adding button adds, Escape or Cancel closes
 * without adding.
 *
 * @param props - the control's properties
 * @returns the control
 */
export function AddByName(props: AddByNameProps): ReactElement {
  const { open, label, create, draftKey, onAdd } = props;
  const t = scheduleMessages.useT();
  const left = useLeftDraft(draftKey);
  const [name, setName] = useState<string | null>(left ?? null);
  const draftId = useId();
  // A name typed for something not added yet is not in the document: the page never reads as saved over it.
  useDraft(draftKey, name === null || name.trim() === "" ? null : { flush: () => false, text: name });

  if (name === null) {
    return (
      <Button variant="tertiary" size="sm" className="self-start" onClick={() => setName("")}>
        <Plus aria-hidden className="size-4" />
        {open}
      </Button>
    );
  }
  const blank = name.trim() === "";
  const add = (): void => {
    if (blank) return;
    const answer = onAdd(name.trim());
    if (answer === false) return;
    setName(null);
    if (answer instanceof Promise) void answer.then((added) => (added === false ? setName((now) => now ?? name) : undefined));
  };
  return (
    <form
      className="flex flex-wrap items-center gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        add();
      }}
      onKeyDown={(event) => {
        if (event.key !== "Escape") return;
        event.preventDefault();
        event.stopPropagation();
        setName(null);
      }}
    >
      <Label htmlFor={`${draftId}-name`}>{label}</Label>
      <Input id={`${draftId}-name`} value={name} autoFocus={left === undefined} className="w-60" onChange={(event) => setName(event.target.value)} />
      <Button type="submit" variant="secondary" size="sm" disabled={blank}>
        {create}
      </Button>
      <Button type="button" variant="tertiary" size="sm" onClick={() => setName(null)}>
        {t("stop.cancel")}
      </Button>
    </form>
  );
}
