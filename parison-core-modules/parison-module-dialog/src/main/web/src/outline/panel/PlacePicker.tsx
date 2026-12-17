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
 * Finds one place of a conversation by typing a part of its name.
 *
 * @packageDocumentation
 */

import { Combobox } from "@parison/ui";
import { useId, useMemo, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";

/** One thing to choose. */
export interface Choice<T> {
  /** What choosing it gives. */
  readonly value: T;
  /** Its name. */
  readonly label: string;
  /** What else tells it apart. */
  readonly description?: string;
}

/** The most choices that are listed at once; typing finds the others. */
export const MOST_LISTED = 100;

/**
 * Finds the choices to list.
 *
 * @typeParam T - what is chosen
 * @param choices - all of them
 * @param typed - what the person typed
 * @returns those with every typed word in their name or description, at most {@link MOST_LISTED}, each with its place
 */
export function found<T>(choices: readonly Choice<T>[], typed: string): readonly { readonly at: number; readonly choice: Choice<T> }[] {
  const words = typed.toLocaleLowerCase().split(/\s+/u).filter((word) => word !== "");
  const list: { readonly at: number; readonly choice: Choice<T> }[] = [];
  for (const [at, choice] of choices.entries()) {
    if (list.length === MOST_LISTED) break;
    const text = `${choice.label} ${choice.description ?? ""}`.toLocaleLowerCase();
    if (words.every((word) => text.includes(word))) list.push({ at, choice });
  }
  return list;
}

/** The properties of {@link Picker}. */
interface PickerProps<T> {
  /** The question. */
  readonly label: string;
  /** Everything that can be chosen. */
  readonly choices: readonly Choice<T>[];
  /** What is chosen now, by its place among the choices; absent for nothing. */
  readonly chosen?: number;
  /** Called with what the person chose. */
  readonly onPick: (value: T) => void;
}

/**
 * Draws the field with the list of choices.
 *
 * @param props - the question and the choices
 * @returns the field
 */
export function Picker<T>({ label, choices, chosen, onPick }: PickerProps<T>): ReactElement {
  const t = messages.useT();
  const id = useId();
  const more = useId();
  const [typed, setTyped] = useState("");
  const options = useMemo(() => {
    const list = found(choices, typed);
    const now = chosen === undefined || list.some((each) => each.at === chosen) ? undefined : choices[chosen];
    const all = now === undefined || chosen === undefined ? list : [{ at: chosen, choice: now }, ...list];
    return all.map(({ at, choice }) => ({ value: String(at), label: choice.label, ...(choice.description === undefined ? {} : { description: choice.description }) }));
  }, [choices, typed, chosen]);
  return (
    <div className="flex max-w-md min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="text-ui font-medium text-foreground">
        {label}
      </label>
      <Combobox
        id={id}
        value={chosen === undefined ? null : String(chosen)}
        options={options}
        filter={() => true}
        onQueryChange={setTyped}
        placeholder={t("panel.find")}
        emptyText={t("panel.noMatch")}
        {...(choices.length > MOST_LISTED ? { "aria-describedby": more } : {})}
        onValueChange={(value) => {
          const choice = choices[Number(value)];
          if (choice !== undefined) onPick(choice.value);
        }}
      />
      {choices.length > MOST_LISTED ? (
        <p id={more} className="text-caption text-text-secondary">
          {t("panel.more")}
        </p>
      ) : null}
    </div>
  );
}
