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
 * The editing half of the appearance studio: how one look is made, its rig, body type, parts, colors and, for a
 * variant, when it applies.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, useAssetActions, useConfirm, useDraft, useLeftDraft } from "@parison/module-sdk";
import { Button, Checkbox, cn, IconButton, Input, Label, Select, StateLabel } from "@parison/ui";
import { Lock, LockOpen, Shuffle, Trash2 } from "lucide-react";
import { useId, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode } from "react";

import type { LayeredJson, PartJson, RigJson } from "../compose/compose.ts";

import { ChangedMeanwhile } from "../../editor/inherit/ui/CommitInput.tsx";
import { sectionMessages } from "../../editor/inherit/ui/messages.ts";

import type { StudioRigs } from "./data.ts";
import { studioMessages } from "./messages.ts";
import { canTryAnother, fits, fittingParts, isLocked, lookOf, memoryKey, rigIdOf } from "./model/appearance.ts";
import type { LockSubject, LookTarget, StudioAction, StudioState, VariantJson } from "./model/appearance.ts";
import { previewLook, rulesAtWork } from "./model/preview.ts";

/** The list value that stands for no part, or for the usual look's part in a variant; a list value is never empty. */
const NONE = "\u0000none";

/** The properties of {@link LookEditor}. */
export interface LookEditorProps {
  /** The appearance with the studio's session. */
  readonly state: StudioState;
  /** The look edited: `null` for the usual look, otherwise a variant's id. */
  readonly target: LookTarget;
  /** The project's rigs. */
  readonly rigs: StudioRigs;
  /** Whether nothing can be changed. */
  readonly readOnly: boolean;
  /** The character's name. */
  readonly characterName: string;
  /**
   * Applies a change.
   *
   * @param action - the change
   */
  readonly dispatch: (action: StudioAction) => unknown;
  /** Called after the person removed the variant shown. */
  readonly onRemoved: () => void;
}

/**
 * Edits one look of a character.
 *
 * @param props - the properties
 * @returns the editor
 */
export function LookEditor(props: LookEditorProps): ReactElement {
  const { state, target, rigs, readOnly, dispatch, characterName } = props;
  const t = studioMessages.useT();
  const confirm = useConfirm();
  const { pickAsset } = useAssetActions();
  const look = lookOf(state.appearance, target);
  if (look === undefined) return <></>;
  const rigId = rigIdOf(look);
  const rig = rigs.rig(rigId);
  const variant = target === null ? undefined : state.appearance.variants.find((each) => each.id === target);

  const pickSheet = async (): Promise<void> => {
    const picked = await pickAsset({ kind: "image", title: t("sheet.pickTitle", { name: characterName }) });
    if (picked !== null) dispatch("sheet" in look ? { kind: "sheet", target, sheet: picked } : { kind: "toSheet", target, sheet: picked });
  };
  const toSheet = async (): Promise<void> => {
    if (!("layered" in look)) return;
    if (Object.keys(look.layered.parts).length > 0) {
      const sure = await confirm({ title: t("kind.confirmTitle"), description: t("kind.confirmBody"), confirmLabel: t("kind.confirm") });
      if (!sure) return;
    }
    if (state.memory[memoryKey(target, "sheet", "")] !== undefined) dispatch({ kind: "toSheet", target, sheet: null });
    else await pickSheet();
  };

  return (
    <div className="flex min-w-0 flex-col gap-5">
      {variant === undefined ? null : <VariantSettings key={variant.id} variant={variant} readOnly={readOnly} dispatch={dispatch} onRemoved={props.onRemoved} />}
      <Segmented
        label={t("kind.label")}
        value={"layered" in look ? "layered" : "sheet"}
        disabled={readOnly}
        options={[
          { value: "layered", label: t("kind.layered") },
          { value: "sheet", label: t("kind.sheet") },
        ]}
        onChange={(kind) => (kind === "sheet" ? void toSheet() : dispatch({ kind: "toLayered", target }))}
      />
      <Field label={t("rig.label")}>
        {(id) => (
          <>
            <Select
              aria-label={t("rig.label")}
              value={rig === undefined ? "" : rigId}
              onValueChange={(next) => dispatch({ kind: "rig", target, rig: next })}
              options={rigs.list.map((each) => ({ value: each.id, label: each.name }))}
              disabled={readOnly}
              id={id}
            />
            {rig === undefined && !rigs.loading ? <StateLabel state="problem" label={t("rig.missing")} /> : null}
          </>
        )}
      </Field>
      {"sheet" in look ? (
        <Field label={t("sheet.label")}>
          {() => (
            <div className="flex flex-wrap items-center gap-2">
              <Button variant="secondary" size="sm" disabled={readOnly} onClick={() => void pickSheet()}>
                {t("sheet.replace")}
              </Button>
            </div>
          )}
        </Field>
      ) : rig === undefined ? null : (
        <Layered state={state} target={target} rig={rig} look={look.layered} readOnly={readOnly} dispatch={dispatch} />
      )}
    </div>
  );
}

/** The properties of {@link Layered}. */
interface LayeredProps {
  /** The appearance with the session. */
  readonly state: StudioState;
  /** The look edited. */
  readonly target: LookTarget;
  /** Its rig. */
  readonly rig: RigJson;
  /** The look of parts. */
  readonly look: LayeredJson;
  /** Whether nothing can be changed. */
  readonly readOnly: boolean;
  /**
   * Applies a change.
   *
   * @param action - the change
   */
  readonly dispatch: (action: StudioAction) => unknown;
}

/**
 * Edits a look made of parts.
 *
 * @param props - the properties
 * @returns the editor
 */
function Layered({ state, target, rig, look, readOnly, dispatch }: LayeredProps): ReactElement {
  const t = studioMessages.useT();
  const shown = previewLook(state.appearance, target);
  const effective = "layered" in shown ? shown.layered : look;
  const body = rig.bodyTypes.find((each) => each.key === effective.bodyType);
  const rules = rulesAtWork(rig, effective);
  const chosen = new Set(Object.values(effective.parts).map((choice) => choice.part.part));
  const palettes = rig.palettes.filter((palette) => rig.parts.some((part) => chosen.has(part.id) && part.palettes.includes(palette.key)));
  const list = new Intl.ListFormat(undefined, { type: "conjunction" });
  const lock = (subject: LockSubject, label: string): ReactNode => (
    <LockToggle label={label} pressed={isLocked(state, target, subject)} disabled={readOnly} onToggle={() => dispatch({ kind: "lock", target, subject })} />
  );
  const another = canTryAnother(state, target, { rig: () => rig });

  return (
    <>
      {target === null && rig.bodyTypes.length > 0 ? (
        <Field label={t("body.label")}>
          {(id) => (
            <div className="flex items-center gap-2">
              <Select
                id={id}
                aria-label={t("body.label")}
                className="min-w-0 flex-1"
                value={body === undefined ? "" : body.key}
                placeholder={t("body.choose")}
                onValueChange={(next) => dispatch({ kind: "body", target, body: next })}
                options={rig.bodyTypes.map((each) => ({ value: each.key, label: each.name }))}
                disabled={readOnly}
              />
              {lock("body", t("body.lock"))}
            </div>
          )}
        </Field>
      ) : null}
      <ul className="flex flex-col gap-3">
        {rig.slots.map((slot) => {
          const choice = Object.hasOwn(look.parts, slot.key) ? look.parts[slot.key] : undefined;
          const part = choice === undefined ? undefined : rig.parts.find((each) => each.id === choice.part.part && each.slot === slot.key);
          const offered: readonly PartJson[] = target === null ? fittingParts(rig, slot.key, look.bodyType) : rig.parts.filter((each) => each.slot === slot.key);
          const options = [
            ...(target !== null ? [{ value: NONE, label: t("slot.usual") }] : slot.required ? [] : [{ value: NONE, label: t("slot.none") }]),
            ...offered.map((each) => ({ value: each.id, label: each.name })),
            ...(part !== undefined && !offered.includes(part) ? [{ value: part.id, label: part.name }] : []),
            ...(choice !== undefined && part === undefined ? [{ value: choice.part.part, label: t("slot.unknown") }] : []),
          ];
          const fitsBody = part === undefined || fits(part, effective.bodyType);
          return (
            <li key={slot.key} className="flex flex-col gap-1">
              <SlotRow label={slot.name} hint={slot.required && target === null ? t("slot.required") : undefined}>
                {(id) => (
                  <div className="flex items-center gap-2">
                    <Select
                      id={id}
                      aria-label={slot.name}
                      className="min-w-0 flex-1"
                      value={choice?.part.part ?? NONE}
                      onValueChange={(next) => dispatch({ kind: "part", target, slot: slot.key, part: next === NONE ? null : next })}
                      options={options}
                      disabled={readOnly}
                    />
                    {lock(`slot:${slot.key}`, t("slot.lock", { slot: slot.name }))}
                  </div>
                )}
              </SlotRow>
              {!fitsBody ? <StateLabel state="problem" label={body === undefined ? t("slot.noBody") : t("slot.unfit", { body: body.name })} /> : null}
              {part !== undefined ? <Credits part={part} /> : null}
            </li>
          );
        })}
      </ul>
      {palettes.length === 0 ? null : (
        <section className="flex flex-col gap-3">
          <h3 className="text-heading text-foreground">{t("colors.title")}</h3>
          {palettes.map((palette) => (
            <div key={palette.key} className="flex items-center gap-2">
              <Segmented
                label={palette.name}
                value={(Object.hasOwn(look.recolors, palette.key) ? look.recolors[palette.key] : undefined) ?? NONE}
                disabled={readOnly}
                options={[
                  { value: NONE, label: t("colors.original"), colors: palette.source },
                  ...palette.ramps.map((ramp) => ({ value: ramp.key, label: ramp.name, colors: ramp.colors })),
                ]}
                onChange={(ramp) => dispatch({ kind: "recolor", target, palette: palette.key, ramp: ramp === NONE ? null : ramp })}
              />
              {lock(`palette:${palette.key}`, t("colors.lock", { palette: palette.name }))}
            </div>
          ))}
        </section>
      )}
      {rules.length === 0 ? null : (
        <section className="flex flex-col gap-1.5">
          <h3 className="text-heading text-foreground">{t("rules.title")}</h3>
          <ul className="text-ui flex flex-col gap-1 text-text-secondary">
            {rules.flatMap((rule) => [
              ...(rule.hides.length > 0 ? [<li key={`${rule.id}-hides`}>{t("rules.hides", { part: rule.by, slots: list.format(rule.hides) })}</li>] : []),
              ...rule.swaps.map((swap) => (
                <li key={`${rule.id}-${swap.from}`}>{t("rules.swaps", { part: rule.by, from: swap.from, to: swap.to })}</li>
              )),
            ])}
          </ul>
        </section>
      )}
      {target === null ? (
        <label className="flex items-start gap-2">
          <Checkbox checked={look.locked} disabled={readOnly} onCheckedChange={(locked) => dispatch({ kind: "keepUnderVariants", locked })} />
          <span className="flex flex-col">
            <span className="text-ui text-foreground">{t("keepUnder.label")}</span>
            <span className="text-caption text-text-secondary">{t("keepUnder.hint")}</span>
          </span>
        </label>
      ) : null}
      <div className="flex flex-wrap items-center gap-3">
        <Button
          variant="secondary"
          disabled={readOnly || !another}
          disabledReason={!another && !readOnly ? t("another.variantHint") : undefined}
          onClick={() => dispatch({ kind: "another", target })}
        >
          <Shuffle aria-hidden className="size-4" />
          {t("another.label")}
        </Button>
        <span className="text-caption text-text-secondary">{t("another.hint")}</span>
      </div>
    </>
  );
}

/** The properties of {@link Credits}. */
interface CreditsProps {
  /** The part. */
  readonly part: PartJson;
}

/**
 * Shows a part's license and credits, when it has them.
 *
 * @param props - the properties
 * @returns the line, or nothing
 */
function Credits({ part }: CreditsProps): ReactElement | null {
  const t = studioMessages.useT();
  const license = part.license ?? "";
  const credits = part.credits ?? "";
  if (license === "" && credits === "") return null;
  const text = license !== "" && credits !== "" ? t("credits.both", { license, credits }) : license !== "" ? t("credits.license", { license }) : t("credits.by", { credits });
  return <span className="text-caption text-text-secondary">{text}</span>;
}

/** The properties of {@link LockToggle}. */
interface LockToggleProps {
  /** What it keeps, as a sentence. */
  readonly label: string;
  /** Whether it keeps it. */
  readonly pressed: boolean;
  /** Whether it cannot be switched. */
  readonly disabled: boolean;
  /** Called on a press. */
  readonly onToggle: () => void;
}

/**
 * The switch that keeps one thing when trying another look.
 *
 * @param props - the properties
 * @returns the switch
 */
function LockToggle(props: LockToggleProps): ReactElement {
  return (
    <IconButton
      label={props.label}
      aria-pressed={props.pressed}
      disabled={props.disabled}
      icon={props.pressed ? <Lock /> : <LockOpen />}
      className={cn(props.pressed && "text-accent")}
      onClick={props.onToggle}
    />
  );
}

/** The properties of {@link Field}. */
interface FieldProps {
  /** The label. */
  readonly label: string;
  /**
   * Renders the control.
   *
   * @param id - the id the label points at
   * @returns the control
   */
  readonly children: (id: string) => ReactNode;
}

/**
 * A labeled field whose control gets the label's id.
 *
 * @param props - the properties
 * @returns the field
 */
function Field(props: FieldProps): ReactElement {
  const id = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id}>{props.label}</Label>
      {props.children(id)}
    </div>
  );
}

/** The properties of {@link SlotRow}. */
interface SlotRowProps extends FieldProps {
  /** A note next to the name, if any. */
  readonly hint: string | undefined;
}

/**
 * A slot's row: its name, whether it is always worn, and the control.
 *
 * @param props - the properties
 * @returns the row
 */
function SlotRow(props: SlotRowProps): ReactElement {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <span className="flex items-baseline gap-2">
        <Label htmlFor={id}>{props.label}</Label>
        {props.hint === undefined ? null : <span className="text-caption text-text-secondary">{props.hint}</span>}
      </span>
      {props.children(id)}
    </div>
  );
}

/** One choice of a {@link Segmented}. */
interface SegmentOption {
  /** The value. */
  readonly value: string;
  /** Its words. */
  readonly label: string;
  /** Color swatches shown before the words, if any. */
  readonly colors?: readonly string[];
}

/** The properties of {@link Segmented}. */
interface SegmentedProps {
  /** The group's name. */
  readonly label: string;
  /** The chosen value. */
  readonly value: string;
  /** The choices. */
  readonly options: readonly SegmentOption[];
  /** Whether nothing can be chosen. */
  readonly disabled: boolean;
  /**
   * Called with a newly chosen value.
   *
   * @param value - the value
   */
  readonly onChange: (value: string) => void;
}

/**
 * A row of exclusive choices, a radio group that arrow keys move through.
 *
 * @param props - the properties
 * @returns the group
 */
function Segmented(props: SegmentedProps): ReactElement {
  const labelId = useId();
  const buttons = useRef<(HTMLButtonElement | null)[]>([]);
  const chosen = Math.max(
    0,
    props.options.findIndex((option) => option.value === props.value),
  );
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    const step = event.key === "ArrowRight" || event.key === "ArrowDown" ? 1 : event.key === "ArrowLeft" || event.key === "ArrowUp" ? -1 : 0;
    if (step === 0 || props.disabled) return;
    event.preventDefault();
    const next = (chosen + step + props.options.length) % props.options.length;
    const option = props.options[next];
    if (option === undefined) return;
    buttons.current[next]?.focus();
    props.onChange(option.value);
  };
  return (
    <div className="flex flex-col gap-1.5">
      <span id={labelId} className="text-sm font-medium">
        {props.label}
      </span>
      <div role="radiogroup" aria-labelledby={labelId} className="inline-flex flex-wrap gap-1 rounded-lg border border-border p-1" onKeyDown={onKeyDown}>
        {props.options.map((option, index) => {
          const on = index === chosen;
          return (
            <button
              key={option.value}
              ref={(element) => {
                buttons.current[index] = element;
              }}
              type="button"
              role="radio"
              aria-checked={on}
              tabIndex={on ? 0 : -1}
              disabled={props.disabled}
              onClick={() => {
                if (!on) props.onChange(option.value);
              }}
              className={cn(
                "text-ui inline-flex min-h-8 items-center gap-1.5 rounded-md px-2.5 focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none disabled:opacity-60",
                on ? "bg-glass-hover text-foreground font-medium" : "text-text-secondary hover:bg-glass-hover",
              )}
            >
              {option.colors === undefined ? null : (
                <span aria-hidden className="flex">
                  {option.colors.map((color, at) => (
                    <span key={`${color}-${at}`} className="size-3 rounded-full border border-border" style={{ backgroundColor: color }} />
                  ))}
                </span>
              )}
              {option.label}
            </button>
          );
        })}
      </div>
    </div>
  );
}

/** The properties of {@link VariantSettings}. */
interface VariantSettingsProps {
  /** The variant. */
  readonly variant: VariantJson;
  /** Whether nothing can be changed. */
  readonly readOnly: boolean;
  /**
   * Applies a change.
   *
   * @param action - the change
   */
  readonly dispatch: (action: StudioAction) => unknown;
  /** Called after the person removed the variant. */
  readonly onRemoved: () => void;
}

/**
 * A variant's name, condition, rank and share.
 *
 * @param props - the properties
 * @returns the settings
 */
function VariantSettings({ variant, readOnly, dispatch, onRemoved }: VariantSettingsProps): ReactElement {
  const t = studioMessages.useT();
  const confirm = useConfirm();
  const remove = async (): Promise<void> => {
    const sure = await confirm({ title: t("variant.removeTitle", { name: variant.name }), description: t("variant.removeBody"), confirmLabel: t("variant.removeConfirm"), destructive: true });
    if (!sure) return;
    dispatch({ kind: "removeVariant", id: variant.id });
    onRemoved();
  };
  return (
    <section className="flex flex-col gap-4 border-b border-border pb-5">
      <TextField
        key={`${variant.id}:name`}
        draftKey={`${VARIANT_PLACE}${variant.id}:name`}
        label={t("variant.name")}
        stored={variant.name}
        readOnly={readOnly}
        error={t("variant.nameMissing")}
        parse={(text) => (text.trim() === "" ? undefined : text)}
        onCommit={(name) => dispatch({ kind: "variant", id: variant.id, name })}
      />
      <ProvidedOutlet
        slot="core.world/condition-field@1"
        props={{ value: variant.when, onChange: (when: unknown) => dispatch({ kind: "variant", id: variant.id, when: when as VariantJson["when"] }), question: t("variant.when"), readOnly, place: `${VARIANT_PLACE}${variant.id}:when` }}
      />
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField
          key={`${variant.id}:rank`}
          draftKey={`${VARIANT_PLACE}${variant.id}:rank`}
          label={t("variant.rank")}
          hint={t("variant.rankHint")}
          numeric
          stored={String(variant.precedence)}
          readOnly={readOnly}
          error={t("variant.rankHint")}
          parse={(text) => (/^-?\d+$/.test(text.trim()) && Number.isSafeInteger(Number(text)) ? text.trim() : undefined)}
          onCommit={(text) => dispatch({ kind: "variant", id: variant.id, precedence: Number(text) })}
        />
        <TextField
          key={`${variant.id}:share`}
          draftKey={`${VARIANT_PLACE}${variant.id}:share`}
          label={t("variant.share")}
          hint={t("variant.shareHint")}
          numeric
          stored={String(variant.weight)}
          readOnly={readOnly}
          error={t("variant.shareHint")}
          parse={(text) => (/^\d+$/.test(text.trim()) && Number(text) >= 1 && Number.isSafeInteger(Number(text)) ? text.trim() : undefined)}
          onCommit={(text) => dispatch({ kind: "variant", id: variant.id, weight: Number(text) })}
        />
      </div>
      {readOnly ? null : (
        <div>
          <Button variant="secondary" size="sm" onClick={() => void remove()}>
            <Trash2 aria-hidden className="size-4" />
            {t("variant.remove")}
          </Button>
        </div>
      )}
    </section>
  );
}

/** What the places of the variants' fields start with. */
export const VARIANT_PLACE = "lookVariant:";

/** The fields of a variant that keep what is typed there. */
export const VARIANT_FIELDS = ["name", "rank", "share", "when"] as const;

/** What a person typed into a {@link TextField}. */
interface TypedText {
  /** The text. */
  readonly text: string;
  /**
   * The stored text as it was when the person began to type, or when they last chose their own over it; `null` once the
   * text was stored, so that it shows only while it still reads as the stored one.
   */
  readonly base: string | null;
}

/** The properties of {@link TextField}. */
interface TextFieldProps {
  /** The field's name. */
  readonly label: string;
  /** The field's place, unique within the look: text that is not stored waits there while the field is gone. */
  readonly draftKey: string;
  /**
   * A note under it.
   *
   * @defaultValue none
   */
  readonly hint?: string;
  /**
   * Whether it takes whole numbers.
   *
   * @defaultValue false
   */
  readonly numeric?: boolean;
  /** The stored text. */
  readonly stored: string;
  /** Whether it cannot be changed. */
  readonly readOnly: boolean;
  /** What it says while the text is invalid. */
  readonly error: string;
  /**
   * Reads the text.
   *
   * @param text - the text typed
   * @returns the text to store, or `undefined` while it is invalid
   */
  readonly parse: (text: string) => string | undefined;
  /**
   * Called with a valid text that differs from the stored one.
   *
   * @param text - the text to store
   * @returns anything; `false`, at once or as a promise, when it was not stored
   */
  readonly onCommit: (text: string) => unknown;
}

/**
 * A text field that stores only what it can read: while the text is invalid the stored value stays and the field says
 * why, and the invalid text counts as unsaved, so the page never says it saved what the field still holds. Text that
 * waits while the stored one changes is stored only once the person chose it.
 *
 * @param props - the properties
 * @returns the field
 */
function TextField(props: TextFieldProps): ReactElement {
  const id = useId();
  const words = sectionMessages.useT();
  const left = useLeftDraft(props.draftKey);
  const [typed, setTyped] = useState<TypedText | null>(() => (left === undefined ? null : (JSON.parse(left) as TypedText)));
  const own = typed !== null && props.parse(typed.text) !== props.stored;
  const holding = own && typed.base !== null;
  const text = typed === null || (own && !holding) ? props.stored : typed.text;
  const invalid = props.parse(text) === undefined;
  const changed = holding && typed.base !== props.stored;
  const store = (next: string, base: string | null): boolean => {
    const value = props.parse(next);
    if (value === undefined) {
      setTyped({ text: next, base });
      return false;
    }
    const answer = props.readOnly ? false : value === props.stored || props.onCommit(value);
    // What was not stored stays the person's.
    setTyped({ text: next, base: answer === false ? base : null });
    if (answer instanceof Promise) void answer.then((taken) => (taken === false ? setTyped((now) => (now?.text === next && now.base === null ? { text: next, base } : now)) : undefined));
    return answer !== false;
  };
  useDraft(props.draftKey, holding ? { flush: () => !changed && store(typed.text, typed.base), text: JSON.stringify(typed) } : null);
  return (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={id}>{props.label}</Label>
      <Input
        id={id}
        value={text}
        readOnly={props.readOnly}
        inputMode={props.numeric === true ? "numeric" : undefined}
        aria-invalid={invalid}
        aria-describedby={`${id}-note`}
        onChange={(event) => {
          const base = holding ? typed.base : props.stored;
          if (base === props.stored) store(event.target.value, base);
          else setTyped({ text: event.target.value, base });
        }}
      />
      <span id={`${id}-note`} className={cn("text-caption", invalid ? "text-state-problem-text" : "text-text-secondary")}>
        {invalid ? props.error : (props.hint ?? "")}
      </span>
      {changed ? (
        <ChangedMeanwhile id={`${id}-changed`} onStore={props.readOnly || invalid ? null : () => void store(typed.text, props.stored)} onDiscard={() => setTyped(null)}>
          {words("inherit.changedMeanwhile", { value: props.stored })}
        </ChangedMeanwhile>
      ) : null}
    </div>
  );
}
