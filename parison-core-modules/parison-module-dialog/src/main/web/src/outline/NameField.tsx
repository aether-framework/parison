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
 * A field for one name, which is stored when the person leaves it and never overwrites a colleague's unasked.
 *
 * @packageDocumentation
 */

import { useDraft, useLeftDraft } from "@parison/module-sdk";
import { Button, Input } from "@parison/ui";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";

/** The longest name. */
const MOST = 80;

/** What the places of typed names start with, for names that could not be stored. */
export const NAMES = "name:";

/** The properties of {@link NameField}. */
export interface NameFieldProps {
  /** What the field names, unique within the conversation; {@link KeptNames} finds a name left here by it. */
  readonly draft: string;
  /** The question above it. */
  readonly label: string;
  /** What to know about the name. */
  readonly hint?: string;
  /** The stored name; empty when there is none. */
  readonly value: string;
  /** Whether an empty field takes the stored name away; otherwise it changes nothing. */
  readonly canBeEmpty?: boolean;
  /** Whether the cursor goes into the field at once. */
  readonly autoFocus?: boolean;
  /** Stores the name and returns whether that worked; one that did not stays with the conversation. */
  readonly onStore: (name: string) => boolean;
  /** Called when the person is done with Enter or Escape. */
  readonly onDone: () => void;
}

/**
 * Draws the field.
 *
 * @param props - the name and what to do with it
 * @returns the field with its question
 */
export function NameField(props: NameFieldProps): ReactElement {
  const t = messages.useT();
  const { value, onStore, onDone, canBeEmpty = false } = props;
  const place = `${NAMES}${props.draft}`;
  const left = useLeftDraft(place);
  const [typed, setTyped] = useState<string | null>(left ?? null);
  // The stored name when typing began: when it is another one by now, a colleague named it meanwhile. Nobody knows it
  // of a name that was left here earlier, so the person is asked then as well.
  const [base, setBase] = useState<string | null>(left === undefined || value === "" ? value : null);
  const [asks, setAsks] = useState(false);
  const field = useRef<HTMLInputElement>(null);
  const hint = useId();
  const id = useId();
  const name = typed?.trim() ?? null;
  const open = name !== null && name !== value && (name !== "" || canBeEmpty);

  // Said at once, and not only with the next drawing: the field may close in the same moment.
  const done = useRef(false);
  const clear = (): void => {
    done.current = true;
    setTyped(null);
    setAsks(false);
  };
  const store = (): boolean => {
    if (name !== null && open && !onStore(name)) return false;
    clear();
    return true;
  };
  const leave = (): boolean => {
    if (!open || value === base) return store();
    setAsks(true);
    return false;
  };
  // Nothing is decided for the person: with a colleague's name in its place, the typed one stays with the conversation.
  useDraft(place, open ? { text: typed ?? "", flush: () => done.current || (value === base && store()) } : null);
  const { autoFocus = false } = props;
  useEffect(() => {
    if (autoFocus) field.current?.focus();
  }, [autoFocus]);

  return (
    <div className="flex max-w-md min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="text-ui font-medium text-foreground">
        {props.label}
      </label>
      <Input
        ref={field}
        id={id}
        value={typed ?? value}
        maxLength={MOST}
        aria-describedby={props.hint === undefined ? undefined : hint}
        onChange={(event) => {
          if (typed === null) setBase(value);
          done.current = false;
          setTyped(event.target.value);
        }}
        onBlur={() => leave()}
        onKeyDown={(event) => {
          if (event.nativeEvent.isComposing || (event.key !== "Enter" && event.key !== "Escape")) return;
          event.preventDefault();
          event.stopPropagation();
          if (event.key === "Escape") clear();
          else if (!leave()) return;
          onDone();
        }}
      />
      {props.hint === undefined ? null : (
        <p id={hint} className="text-caption text-text-secondary">
          {props.hint}
        </p>
      )}
      {asks && name !== null ? (
        <div role="alert" className="flex flex-col items-start gap-2 pt-1">
          <p className="text-ui text-foreground">{value === "" ? t("panel.theirsNone") : t("panel.theirs", { name: value })}</p>
          <div className="flex flex-wrap gap-2">
            <Button
              variant="secondary"
              onClick={() => {
                if (store()) onDone();
              }}
            >
              {t("panel.takeMine", { name })}
            </Button>
            <Button
              variant="tertiary"
              onClick={() => {
                clear();
                onDone();
              }}
            >
              {t("panel.keepTheirs")}
            </Button>
          </div>
        </div>
      ) : null}
    </div>
  );
}
