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
 * The component `core.npc/character-field@1`: the form field with which other modules pick a character.
 *
 * @packageDocumentation
 */

import { Button, Combobox, IconButton } from "@parison/ui";
import type { ComboboxOption } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useMemo, useRef } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import { useRoster } from "../translation/roster.ts";

import { CharacterFigure } from "./CharacterFigure.tsx";
import type { CharacterFieldProps } from "./types.ts";
import { useCharacter, useCharacters } from "./useCharacters.ts";

/**
 * The field that picks a character by the name players read, with its role where that tells two apart.
 *
 * @remarks
 * A chosen character that is gone, damaged or out of reach stays chosen until the person picks another one or clears
 * the field, and a line under the field says which of these it is.
 *
 * @param props - the choice, its change and the label
 * @returns the field
 */
export function CharacterField({ value, onChange, label, disabled = false }: CharacterFieldProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const row = useRef<HTMLDivElement | null>(null);
  const { list, byId } = useRoster();
  const all = useCharacters((characters) => characters.list());
  const chosen = useCharacter(value);
  // With nothing chosen, only a project out of reach is worth a word; with a choice, what became of it.
  const state = value === null ? (all.state === "failed" ? all : null) : chosen;
  const trouble = state === null || state.state === "ready" || state.state === "loading" ? null : state;
  const listed = value === null || byId.has(value);
  const options = useMemo<readonly ComboboxOption[]>(() => {
    const known = list.map((each) => ({ value: each.id, label: each.name || t("cast.unnamed"), ...(each.role === null ? {} : { description: each.role }) }));
    // The field would show a machine's id for a choice that is not listed.
    return listed || value === null ? known : [{ value, label: t(chosen.state === "loading" ? "figure.loading" : "field.unknown"), disabled: true }, ...known];
  }, [list, listed, value, chosen.state, t]);

  return (
    <div className="flex min-w-0 flex-1 flex-col gap-1">
      <label htmlFor={id} className="text-ui text-text-secondary">
        {label}
      </label>
      <div ref={row} className="flex min-w-0 items-center gap-1">
        {value === null ? null : <CharacterFigure character={value} size={36} />}
        <Combobox
          id={id}
          className="min-w-0 flex-1"
          value={value}
          options={options}
          placeholder={t("field.placeholder")}
          {...(all.state === "ready" && all.value.length === 0 ? { emptyText: t("cast.none") } : {})}
          disabled={disabled}
          aria-invalid={trouble !== null && value !== null}
          {...(trouble === null ? {} : { "aria-describedby": `${id}-trouble` })}
          onValueChange={onChange}
        />
        {value === null || disabled ? null : (
          <IconButton
            label={t("field.clear", { label })}
            icon={<X />}
            tooltip
            onClick={() => {
              // The button leaves with the choice, so the focus goes to the field first.
              row.current?.querySelector("input")?.focus();
              onChange(null);
            }}
          />
        )}
      </div>
      {trouble === null ? null : (
        <div className="flex flex-wrap items-center gap-2">
          <p id={`${id}-trouble`} className="text-caption text-text-secondary">
            {t(value === null ? "field.failed" : `figure.${trouble.state}`)}
          </p>
          {trouble.state === "failed" ? (
            <Button variant="tertiary" size="sm" onClick={trouble.retry}>
              {t("profile.retry")}
            </Button>
          ) : null}
        </div>
      )}
    </div>
  );
}
