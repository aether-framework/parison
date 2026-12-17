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
 * When a step starts, how long it takes, whether what follows waits for it, and whether it happens at all.
 *
 * @packageDocumentation
 */

import { Button, Checkbox, Combobox, Input, Label, Select } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { startOf, Starts } from "../edit/start.ts";
import type { StepStart } from "../edit/start.ts";
import { stepsIn } from "../edit/place.ts";
import { changeProperty, changeStart } from "../edit/steps.ts";
import type { DetailsPlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { Hint } from "./editors/Hint.tsx";
import { numberIn } from "./editors/simple.tsx";
import { ConditionEditor } from "./editors/world.tsx";
import { changeWhen } from "./kindData.ts";

/** The longest time in seconds. */
const MOST_SECONDS = 600;

/** The kinds of length that leave nothing to set: the step takes no time, or a field of its own says how long. */
const FIXED = ["instant", "field"];

/**
 * Edits the time of a step.
 *
 * @param props - the step
 * @returns the fields
 */
export function StepTiming({ scene, step, kinds, canEdit, edit, say }: Pick<DetailsPlaceProps, "scene" | "step" | "kinds" | "canEdit" | "edit" | "say">): ReactElement {
  const t = messages.useT();
  const base = useId();
  const [asks, setAsks] = useState(false);
  const start = startOf(step);
  const starts = new Starts(scene.steps);
  const beside = stepsIn(scene.steps, step.in);
  const above = beside.slice(0, Math.max(0, beside.findIndex((each) => each.id === step.id)));
  const anchor = start?.with ?? start?.after ?? null;
  const how = start === null ? "turn" : start.with === undefined ? "after" : "with";
  const gone = anchor !== null && !starts.holds(step, anchor);
  const put = (next: StepStart | null): void => void edit(changeStart(step.id, next));
  const kind = typeof step.step?.$payload === "string" ? kinds.get(step.step.$payload) : undefined;
  const takes = kind !== undefined && !FIXED.includes(kind.length.kind);
  const { length } = step as { readonly length?: unknown };
  const usual = kind?.length.millis;
  const when = (step as { readonly when?: unknown }).when;
  return (
    <div className="flex flex-col gap-4">
      {above.length === 0 && start === null ? null : (
        <div className="flex flex-col gap-2">
          <div className="flex flex-col gap-1">
            <Label htmlFor={`${base}-start`}>{t("timing.starts")}</Label>
            <Select
              id={`${base}-start`}
              disabled={!canEdit}
              value={how}
              options={[
                { value: "turn", label: t("timing.turn") },
                { value: "with", label: t("timing.with") },
                { value: "after", label: t("timing.after") },
              ]}
              onValueChange={(picked) => {
                if (picked === how) return;
                if (picked === "turn") return put(null);
                const on = gone || anchor === null ? (above.at(-1)?.id ?? "") : anchor;
                put({ [picked]: on, ...(start?.delay === undefined ? {} : { delay: start.delay }) });
              }}
            />
          </div>
          {start === null ? null : (
            <>
              <Combobox
                aria-label={t(how === "with" ? "timing.withWhich" : "timing.afterWhich")}
                value={anchor}
                disabled={!canEdit}
                aria-invalid={gone || undefined}
                options={[...(gone ? [{ value: anchor ?? "", label: t("timing.goneStep"), disabled: true }] : []), ...above.map((each) => ({ value: each.id, label: `${String(beside.indexOf(each) + 1)}. ${say(each)}` }))]}
                onValueChange={(picked) => {
                  if (picked !== anchor) put({ [how]: picked, ...(start.delay === undefined ? {} : { delay: start.delay }) });
                }}
              />
              {gone ? <Hint problem>{t("timing.goneStepHint")}</Hint> : null}
              <SecondsField
                label={t("timing.later")}
                millis={start.delay ?? 0}
                canEdit={canEdit}
                onChange={(delay) => put({ [how]: anchor ?? "", ...(delay === undefined || delay === 0 ? {} : { delay }) })}
              />
            </>
          )}
        </div>
      )}
      {takes ? (
        <SecondsField
          label={t(kind.length.kind === "until-player" ? "timing.goesOn" : "timing.lasts")}
          millis={typeof length === "number" ? length : undefined}
          canEdit={canEdit}
          placeholder={usual === undefined ? t("timing.asLong") : String(usual / 1_000)}
          onChange={(next) => void edit(changeProperty(step.id, "length", next))}
        />
      ) : null}
      <div className="flex items-start gap-2">
        <Checkbox id={`${base}-holds`} checked={step.holds !== false} disabled={!canEdit} onCheckedChange={(on) => void edit(changeProperty(step.id, "holds", on === true ? undefined : false))} />
        <Label htmlFor={`${base}-holds`}>{t("timing.holds")}</Label>
      </div>
      {when !== undefined || asks ? (
        <ConditionEditor value={when} question={t("timing.onlyIf")} readOnly={!canEdit} onChange={(next) => void edit(changeWhen(step.id, next))} onClear={() => void edit(changeWhen(step.id, undefined))} />
      ) : canEdit ? (
        <Button type="button" variant="tertiary" size="sm" className="-ms-3 self-start" onClick={() => setAsks(true)}>
          {t("timing.askOnlyIf")}
        </Button>
      ) : null}
    </div>
  );
}

/** The properties of {@link SecondsField}. */
export interface SecondsFieldProps {
  /** The label. */
  readonly label: string;
  /** How long now, in milliseconds; `undefined` while nobody set it. */
  readonly millis: number | undefined;
  /** What it is while nobody set it. */
  readonly placeholder?: string;
  /** Whether it can be changed. */
  readonly canEdit: boolean;
  /** Called with a length in milliseconds, or `undefined` when the field was emptied. */
  readonly onChange: (millis: number | undefined) => void;
}

/**
 * A length of time, typed in seconds with a point or a comma.
 *
 * @param props - the length
 * @returns the field
 */
function SecondsField({ label, millis, placeholder, canEdit, onChange }: SecondsFieldProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const [typed, setTyped] = useState<string | null>(null);
  const wrong = (text: string): boolean => {
    const seconds = numberIn(text);
    return text.trim() !== "" && (seconds === null || seconds < 0 || seconds > MOST_SECONDS);
  };
  const bad = typed !== null && wrong(typed);
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        inputMode="decimal"
        readOnly={!canEdit}
        value={typed ?? (millis === undefined ? "" : String(millis / 1_000))}
        placeholder={placeholder}
        aria-invalid={bad || undefined}
        onChange={(event) => {
          const text = event.target.value;
          setTyped(text);
          if (!wrong(text)) onChange(text.trim() === "" ? undefined : Math.round((numberIn(text) ?? 0) * 1_000));
        }}
        onBlur={() => {
          if (!bad) setTyped(null);
        }}
        className="w-40 tabular-nums"
      />
      {bad ? <Hint problem>{t("form.between", { from: "0", to: String(MOST_SECONDS) })}</Hint> : null}
    </div>
  );
}
