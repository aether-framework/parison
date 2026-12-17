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
 * A text of a character typed in place: its name or its description.
 *
 * @packageDocumentation
 */

import { Button, cn, Input, Label, StateIcon, Textarea } from "@parison/ui";
import { useEffect, useId } from "react";
import type { KeyboardEvent, ReactElement, ReactNode } from "react";

import { messages } from "../../messages.ts";
import type { StoredText } from "../../service/texts.ts";

import type { TextEdits, TextSlot } from "./model/textEdits.ts";
import { useTextField } from "./textStore.ts";

/** The properties of {@link InlineText}. */
export interface InlineTextProps {
  /** The text store. */
  readonly store: TextEdits;
  /** The id of the character or archetype. */
  readonly owner: string;
  /** The text. */
  readonly slot: TextSlot;
  /** The text as Translation holds it. */
  readonly stored: StoredText;
  /** The field's label. */
  readonly label: string;
  /** What the empty field suggests. */
  readonly placeholder: string;
  /** A line under the field, such as where an inherited text comes from. */
  readonly hint?: ReactNode;
  /** Whether the person may only read. */
  readonly readOnly?: boolean;
  /** Extra classes of the field, such as a title's size. */
  readonly className?: string;
}

/**
 * Shows a text and lets the person type it in place. Leaving the field, Enter in a name, leaving the section and the page
 * going away store it, and the document never reads as saved while it is unstored; Esc ends only this
 * edit and brings back what the field showed before. A refused text stays in the field with the reason under it.
 *
 * @param props - the properties
 * @returns the field
 */
export function InlineText({ store, owner, slot, stored, label, placeholder, hint, readOnly = false, className }: InlineTextProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const field = useTextField(store, owner, slot);
  useEffect(() => {
    if (!stored.loading) store.stored(owner, slot, stored.text);
  }, [store, owner, slot, stored.loading, stored.text]);
  useEffect(
    // Leaving the section or the character ends the edit as leaving the field does: the text is written.
    () => () => {
      if (store.field(owner, slot).editing) store.commit(owner, slot);
    },
    [store, owner, slot],
  );
  const value = field.draft ?? field.stored ?? stored.text ?? "";
  const multiline = slot === "description";
  const endEdit = (): void => {
    if (store.field(owner, slot).editing) store.commit(owner, slot);
  };
  const onKeyDown = (event: KeyboardEvent<HTMLInputElement | HTMLTextAreaElement>): void => {
    if (event.key === "Escape") {
      if (!store.field(owner, slot).editing) return;
      // Esc belongs to this edit alone: the dialog, the section and the editor around it keep theirs.
      event.preventDefault();
      event.stopPropagation();
      store.cancel(owner, slot);
      return;
    }
    if (event.key === "Enter" && !multiline && !event.nativeEvent.isComposing) {
      event.preventDefault();
      endEdit();
    }
  };
  const shared = {
    id,
    value,
    placeholder,
    readOnly,
    "aria-invalid": field.refusal !== null ? true : undefined,
    "aria-describedby": `${id}-status`,
    onFocus: () => {
      if (!readOnly) store.begin(owner, slot);
    },
    onBlur: endEdit,
    onKeyDown,
  };
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id} className="text-caption text-text-secondary">
        {label}
      </Label>
      {multiline ? (
        <Textarea {...shared} onChange={(event) => store.type(owner, slot, event.target.value)} className={cn("text-reading", className)} />
      ) : (
        <Input {...shared} onChange={(event) => store.type(owner, slot, event.target.value)} className={className} />
      )}
      <div id={`${id}-status`} aria-live="polite" className="flex flex-col gap-1">
        {field.refusal !== null ? (
          <div className="flex flex-col gap-2">
            <p className="text-ui flex items-start gap-1.5 text-foreground">
              <StateIcon state="problem" className="mt-0.5" />
              <span>
                {t("profile.refused")} <span className="text-text-secondary">{field.refusal}</span>
              </span>
            </p>
            {readOnly ? null : (
              <div className="flex flex-wrap items-center gap-1">
                <Button variant="secondary" size="sm" disabled={field.sending !== null} onClick={() => store.retry(owner, slot)}>
                  {t("profile.retry")}
                </Button>
                <Button variant="tertiary" size="sm" disabled={field.sending !== null} onClick={() => store.discard(owner, slot)}>
                  {t("profile.discard")}
                </Button>
              </div>
            )}
          </div>
        ) : field.sending !== null ? (
          <p className="text-caption text-text-secondary">{t("profile.saving")}</p>
        ) : hint === undefined ? null : (
          <p className="text-caption text-text-secondary">{hint}</p>
        )}
      </div>
    </div>
  );
}
