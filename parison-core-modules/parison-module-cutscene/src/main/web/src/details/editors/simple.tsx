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
 * The fields for numbers, choices and documents, in the words of a scene.
 *
 * @packageDocumentation
 */

import { useProjectWork } from "@parison/module-sdk";
import type { FieldEditorProps } from "@parison/module-sdk";
import { Combobox, IconButton, Input, Select } from "@parison/ui";
import { X } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import { Hint } from "./Hint.tsx";

/** The value of a list that stands for none. */
const NONE = "none:";

/** The options of Parison's own kinds that have words here. */
const WORDS = ["NORTH", "EAST", "SOUTH", "WEST", "around-or-appear", "stop"] as const;

/**
 * Reads a typed number with a point or a comma.
 *
 * @param text - what was typed
 * @returns the number, or `null` when it is none
 */
export function numberIn(text: string): number | null {
  const number = text.trim() === "" ? Number.NaN : Number(text.trim().replace(",", "."));
  return Number.isFinite(number) ? number : null;
}

/**
 * Edits a whole number; a length of time is typed in seconds.
 *
 * @param props - the field
 * @returns the field
 */
export function WholeField({ field, value, onChange, onClear, id, describedBy, invalid, readOnly, language }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  const [typed, setTyped] = useState<string | null>(null);
  const factor = field.unit === "ms" ? 1_000 : 1;
  const shown = (number: unknown): string => (typeof number === "number" ? String(number / factor) : "");
  const { min, max } = field as { readonly min?: number; readonly max?: number };
  const said = (number: number): string => new Intl.NumberFormat(language).format(number / factor);
  const wrong = (text: string): boolean => {
    const number = numberIn(text);
    if (text.trim() === "") return false;
    const whole = number === null ? null : number * factor;
    return whole === null || Math.abs(whole - Math.round(whole)) > 1e-6 || (min !== undefined && whole < min) || (max !== undefined && whole > max);
  };
  const bad = typed !== null && wrong(typed);
  return (
    <div className="flex flex-col gap-1">
      <span className="flex items-center gap-2">
        <Input
          id={id}
          inputMode="decimal"
          readOnly={readOnly}
          value={typed ?? shown(value)}
          placeholder={shown(field.defaultValue)}
          aria-invalid={invalid || bad || undefined}
          aria-describedby={describedBy}
          onChange={(event) => {
            const text = event.target.value;
            setTyped(text);
            if (text.trim() === "") onClear();
            else if (!wrong(text)) onChange(Math.round((numberIn(text) ?? 0) * factor));
          }}
          onBlur={() => {
            if (!bad) setTyped(null);
          }}
          className="w-28 tabular-nums"
        />
        {factor === 1 ? field.unit === undefined ? null : <span className="text-ui text-text-secondary">{field.unit}</span> : <span className="text-ui text-text-secondary">{t("form.seconds")}</span>}
      </span>
      {bad ? <Hint problem>{min !== undefined && max !== undefined ? t("form.between", { from: said(min), to: said(max) }) : t("form.noNumber")}</Hint> : null}
    </div>
  );
}

/**
 * Picks one of a few options by name.
 *
 * @param props - the field
 * @returns the field
 */
export function ChoiceField({ type, field, value, onChange, onClear, id, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  const name = (option: string): string => {
    const known = WORDS.find((each) => each === option);
    return known === undefined ? option : t(`form.option.${known}`);
  };
  const none = typeof field.defaultValue === "string" ? t("form.usually", { name: name(field.defaultValue) }) : t("form.unset");
  return (
    <Select
      id={id}
      disabled={readOnly}
      value={typeof value === "string" ? value : NONE}
      options={[{ value: NONE, label: none }, ...(type.options ?? []).map((option) => ({ value: option, label: name(option) }))]}
      onValueChange={(picked) => {
        if (picked === NONE) onClear();
        else onChange(picked);
      }}
    />
  );
}

/**
 * Picks a document of the project, such as a map.
 *
 * @param props - the field
 * @returns the field
 */
export function DocumentField({ type, value, onChange, onClear, id, describedBy, readOnly }: FieldEditorProps): ReactElement {
  const now = typeof value === "object" && value !== null ? (value as { readonly document?: unknown }).document : undefined;
  return (
    <DocumentPicker
      id={id}
      {...(describedBy === undefined ? {} : { describedBy })}
      types={type.documentTypes ?? []}
      value={typeof now === "string" ? now : null}
      readOnly={readOnly}
      onChange={(document) => (document === null ? onClear() : onChange({ document }))}
    />
  );
}

/** The properties of {@link DocumentPicker}. */
export interface DocumentPickerProps {
  /** The id of the control, for its label. */
  readonly id: string;
  /** The ids of what describes it. */
  readonly describedBy?: string;
  /** The types of document, each `<module id>:<type>`; empty for all. */
  readonly types: readonly string[];
  /** The chosen document's id. */
  readonly value: string | null;
  /** A document that is not offered, such as the scene itself. */
  readonly except?: string;
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with another document, or `null` for none. */
  readonly onChange: (document: string | null) => void;
}

/**
 * Picks a document by its name. One that is gone says so and stays; a list that could not be read is not an empty one.
 *
 * @param props - the choice
 * @returns the field
 */
export function DocumentPicker({ id, describedBy, types, value, except, readOnly, onChange }: DocumentPickerProps): ReactElement {
  const t = messages.useT();
  const work = useProjectWork();
  const known = work.status === "ready";
  const fitting = work.documents.filter((each) => each.id !== except && (types.length === 0 || types.includes(`${each.module}:${each.type}`)));
  const gone = value !== null && known && !fitting.some((each) => each.id === value);
  const options = [
    ...(value !== null && !fitting.some((each) => each.id === value) ? [{ value, label: t(known ? "form.goneDocument" : "speaker.loading"), disabled: true }] : []),
    ...fitting.map((each) => ({ value: each.id, label: each.name === "" ? t("form.unnamed") : each.name })),
  ];
  return (
    <div className="flex min-w-0 flex-col gap-1">
      <div className="flex items-center gap-1">
        <Combobox
          id={id}
          value={value}
          options={options}
          disabled={readOnly}
          placeholder={t("form.choose")}
          emptyText={t(known ? "form.noDocuments" : work.status === "error" ? "form.documentsFailed" : "speaker.loading")}
          aria-invalid={gone || undefined}
          {...(describedBy === undefined ? {} : { "aria-describedby": describedBy })}
          className="min-w-0 flex-1"
          onValueChange={(picked) => {
            if (picked !== value) onChange(picked);
          }}
        />
        {value === null || readOnly ? null : <IconButton size="compact" label={t("form.clear")} icon={<X aria-hidden />} onClick={() => onChange(null)} />}
      </div>
      {gone ? <Hint problem>{t("form.goneDocumentHint")}</Hint> : null}
      {work.status === "error" ? <Hint problem>{t("form.documentsFailed")}</Hint> : null}
    </div>
  );
}
