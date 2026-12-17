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
 * The field other modules embed to edit what changes in the game (`core.world/effect-field@1`): flags, variables, the
 * choices of the situation and the time, one row each. A change it does not know stays visible and stays stored.
 *
 * @packageDocumentation
 */

import { useConfirm, useDescribedContributions, useLanguage } from "@parison/module-sdk";
import { Button, DropdownMenu, IconButton, Select } from "@parison/ui";
import { Plus, Trash2 } from "lucide-react";
import { useLayoutEffect, useRef, useState } from "react";
import type { ReactElement, ReactNode } from "react";

import type {
  EffectFieldProps,
  EffectJson,
  FactEffectJson,
  FlagEffectJson,
  InputEffectJson,
  LocalizedTextJson,
  TimeEffectJson,
  VariableEffectJson,
} from "../api.ts";
import { DraftBox, finishedClock, nameOf, valueReader, valueText } from "../condition/TermEditors.tsx";
import { localized } from "../condition/terms.ts";
import { messages } from "../messages.ts";
import { createEffectKeys, newEffect, readEffect, typeOf, type EffectReading } from "../model/effects.ts";
import { clockText, MINUTES_PER_DAY, onGameDay, parseClock } from "../model/time.ts";
import { useWorld, type WorldView } from "../world.ts";

/** A choice of the situation a module describes at `core.world/situation-inputs@1`. */
interface DescribedInput {
  /** Its name within its module. */
  readonly name: string;
  /** Its title. */
  readonly title: LocalizedTextJson;
  /** Its values, each with its title. */
  readonly choices: Readonly<Record<string, LocalizedTextJson>>;
  /** The value at the start of a game. */
  readonly initial: string;
}

/** A described choice with its full id. */
interface SituationInput extends DescribedInput {
  /** The id changes store, `<module>/<name>`. */
  readonly id: string;
}

/** What the editor of one change gets. */
interface RowProps<E> {
  /** The change. */
  readonly effect: E;
  /** Stores the edited change. */
  readonly onChange: (effect: E) => void;
  /** The project's world. */
  readonly world: WorldView;
  /** Whether the row only shows. */
  readonly readOnly: boolean;
}

/**
 * Edits which flag is on or off afterwards.
 *
 * @param props - the change and where to store it
 * @returns the editor
 */
function FlagRow(props: RowProps<FlagEffectJson>): ReactElement {
  const t = messages.useT();
  const { effect, world } = props;
  const options = world.settings.flags.map((flag) => ({ value: flag.id, label: nameOf(flag) }));
  const known = options.some((option) => option.value === effect.flag.flag);
  return (
    <>
      <Select
        aria-label={t("condition.term.flagQuestion")}
        value={effect.flag.flag}
        disabled={props.readOnly || world.documentId === null}
        options={known ? options : [...options, { value: effect.flag.flag, label: t("condition.pick.missing") }]}
        onValueChange={(flag) =>
          world.documentId !== null && flag !== effect.flag.flag && props.onChange({ ...effect, flag: { world: { document: world.documentId }, flag } })
        }
        className="w-64"
      />
      <Select
        aria-label={t("effect.state")}
        value={effect.value ? "on" : "off"}
        disabled={props.readOnly}
        options={[
          { value: "on", label: t("effect.on") },
          { value: "off", label: t("effect.off") },
        ]}
        onValueChange={(next) => props.onChange({ ...effect, value: next === "on" })}
        className="w-36"
      />
    </>
  );
}

/**
 * Edits which variable becomes what, or by how much it changes.
 *
 * @param props - the change and where to store it
 * @returns the editor
 */
function VariableRow(props: RowProps<VariableEffectJson>): ReactElement {
  const t = messages.useT();
  const { effect, world } = props;
  const chosen = effect.variable.variable;
  const variable = world.settings.variables.find((each) => each.id === chosen);
  const type = variable?.type ?? typeOf(effect.value);
  const options = world.settings.variables.map((each) => ({ value: each.id, label: nameOf(each) }));
  const adds = type !== "TEXT" || effect.change === "add";
  return (
    <>
      <Select
        aria-label={t("condition.term.variableQuestion")}
        value={chosen}
        disabled={props.readOnly || world.documentId === null}
        options={variable !== undefined ? options : [...options, { value: chosen, label: t("condition.pick.missing") }]}
        onValueChange={(id) => {
          const next = world.settings.variables.find((each) => each.id === id);
          if (next !== undefined && id !== chosen && world.documentId !== null) {
            const fits = next.type === typeOf(effect.value);
            props.onChange({
              ...effect,
              variable: { world: { document: world.documentId }, variable: id },
              change: fits ? effect.change : "set",
              value: fits ? effect.value : next.start,
            });
          }
        }}
        className="w-44"
      />
      <Select
        aria-label={t("effect.how")}
        value={effect.change}
        disabled={props.readOnly}
        options={[{ value: "set", label: t("effect.set") }, ...(adds ? [{ value: "add", label: t("effect.addTo") }] : [])]}
        onValueChange={(next) => props.onChange({ ...effect, change: next === "add" ? "add" : "set" })}
        className="w-36"
      />
      <DraftBox
        key={`${chosen}-${type}`}
        label={t("effect.amount")}
        value={effect.value}
        format={valueText}
        parse={valueReader(type)}
        unreadable={t(type === "INTEGER" ? "settings.memory.badWhole" : "settings.memory.badNumber")}
        onCommit={(value) => props.onChange({ ...effect, value })}
        readOnly={props.readOnly}
        inputMode={type === "DECIMAL" ? "decimal" : "text"}
        className={type === "TEXT" ? "w-48" : "w-24"}
      />
    </>
  );
}

/**
 * Edits what time it is afterwards.
 *
 * @param props - the change and where to store it
 * @returns the editor
 */
function TimeRow(props: RowProps<TimeEffectJson>): ReactElement {
  const t = messages.useT();
  const window = props.world.settings.calendar.day;
  return (
    <DraftBox
      label={t("effect.minute")}
      value={props.effect.minute}
      format={clockText}
      parse={(text) => {
        const clock = parseClock(text);
        return clock === null ? null : onGameDay(window, clock);
      }}
      finished={finishedClock}
      unreadable={t("settings.day.badTime")}
      onCommit={(minute) => props.onChange({ ...props.effect, minute })}
      readOnly={props.readOnly}
      inputMode="numeric"
      after={props.effect.minute >= MINUTES_PER_DAY ? <span className="text-caption text-text-secondary">{t("condition.time.nextDay")}</span> : null}
    />
  );
}

/**
 * Edits a choice of the situation, such as the weather.
 *
 * @param props - the change, where to store it and the choice's description
 * @returns the editor
 */
function InputRow(props: RowProps<InputEffectJson> & { readonly input: SituationInput }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { effect, input } = props;
  const options = Object.entries(input.choices).map(([value, title]) => ({ value, label: localized(title, language) }));
  const offered = Object.hasOwn(input.choices, effect.value);
  return (
    <Select
      aria-label={t("effect.input")}
      value={effect.value}
      disabled={props.readOnly}
      options={offered ? options : [...options, { value: effect.value, label: t("effect.goneChoice", { choice: effect.value }) }]}
      onValueChange={(value) => props.onChange({ ...effect, value })}
      className="w-48"
    />
  );
}

/**
 * Says that a change is kept, with what is known about it.
 *
 * @param props - the sentence and what the entry holds
 * @returns the words
 */
function Kept(props: { readonly children: ReactNode; readonly holds?: string }): ReactElement {
  return (
    <p className="min-w-0 text-ui text-text-secondary">
      {props.holds === undefined ? null : <span className="mr-2 break-words text-foreground">{props.holds}</span>}
      {props.children}
    </p>
  );
}

/**
 * Writes what a fact's change does in short, such as "carrot +2".
 *
 * @param effect - the change
 * @returns the words
 */
function factText(effect: FactEffectJson): string {
  const value = valueText(effect.value);
  return `${effect.fact.subject} ${effect.change === "set" ? "=" : value.startsWith("-") ? "" : "+"}${effect.change === "set" ? " " : ""}${value}`;
}

/** The properties of {@link EffectRow}. */
interface EffectRowProps {
  /** What the stored entry is. */
  readonly reading: EffectReading;
  /** Stores the edited change. */
  readonly onChange: (effect: EffectJson) => void;
  /** Takes the change away. */
  readonly onRemove: () => void;
  /** The project's world. */
  readonly world: WorldView;
  /** The choices of the situation modules describe. */
  readonly inputs: readonly SituationInput[];
  /** Whether the row only shows. */
  readonly readOnly: boolean;
}

/**
 * Shows one change: what it is, its values, and a way to take it away.
 *
 * @param props - the change and where to store it
 * @returns the row
 */
function EffectRow(props: EffectRowProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { reading, world, readOnly, onChange } = props;
  const shared = { world, readOnly, onChange };
  let title: string;
  let body: ReactElement;
  switch (reading.kind) {
    case "flag":
      title = t("effect.flag");
      body = <FlagRow {...shared} effect={reading.effect} />;
      break;
    case "variable":
      title = t("effect.variable");
      body = <VariableRow {...shared} effect={reading.effect} />;
      break;
    case "time":
      title = t("effect.time");
      body = <TimeRow {...shared} effect={reading.effect} />;
      break;
    case "input": {
      const input = props.inputs.find((each) => each.id === reading.effect.input);
      title = input === undefined ? reading.effect.input : localized(input.title, language);
      body = input === undefined ? <Kept holds={reading.effect.value}>{t("effect.keptInput")}</Kept> : <InputRow {...shared} effect={reading.effect} input={input} />;
      break;
    }
    case "fact":
      title = t("effect.fact");
      body = <Kept holds={factText(reading.effect)}>{t("effect.factHint")}</Kept>;
      break;
    case "other":
      title = t("effect.unknown");
      body = <Kept holds={reading.effect.set}>{t("effect.kept")}</Kept>;
      break;
    case "broken":
      title = t("effect.unknown");
      body = <Kept>{t("effect.broken")}</Kept>;
      break;
  }
  return (
    <li className="flex items-start gap-2 py-3 first:pt-0 last:pb-0">
      <div className="flex min-w-0 flex-1 flex-wrap items-start gap-x-3 gap-y-2">
        <span className="flex min-h-9 w-28 items-center break-words text-ui font-medium text-foreground">{title}</span>
        <div className="flex min-h-9 min-w-0 flex-1 basis-64 flex-wrap items-center gap-2">{body}</div>
      </div>
      {readOnly ? null : (
        <span className="flex min-h-9 items-center">
          <IconButton label={t("effect.remove")} icon={<Trash2 />} onClick={props.onRemove} />
        </span>
      )}
    </li>
  );
}

/**
 * Edits what changes in the game.
 *
 * @remarks
 * The entries stay in the order they are stored, and a new one goes to the end. An entry of another module, of a kind
 * this version does not know, or with values that do not fit stays in the list exactly as it was stored, until the
 * person removes it. What is typed into a row stays there while other rows come and go.
 *
 * @param props - the list and where to store it
 * @returns the field
 */
export function EffectField(props: EffectFieldProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const confirm = useConfirm();
  const world = useWorld();
  const described = useDescribedContributions<DescribedInput>("core.world/situation-inputs@1");
  const [keys] = useState(createEffectKeys);
  const addButton = useRef<HTMLButtonElement>(null);
  const readOnly = props.readOnly === true;
  const readable = props.value === undefined || props.value === null || Array.isArray(props.value);
  const entries: readonly unknown[] = Array.isArray(props.value) ? props.value : [];
  const latest = useRef(entries);
  useLayoutEffect(() => {
    latest.current = entries;
  });
  const store = (next: readonly unknown[]): void => {
    latest.current = next;
    props.onChange(next as readonly EffectJson[]);
  };
  // A row is found by its key, not its place: a box that goes with its row may still store what was typed, and that must never
  // land in the row that moved up.
  const replace = (key: string, effect: EffectJson): void => {
    const index = keys.of(latest.current).indexOf(key);
    if (index >= 0 && !readOnly) {
      keys.keep(key, effect);
      store(latest.current.map((entry, at) => (at === index ? effect : entry)));
    }
  };
  const remove = (key: string): void => {
    const index = keys.of(latest.current).indexOf(key);
    if (index >= 0) {
      store(latest.current.filter((_, at) => at !== index));
      addButton.current?.focus();
    }
  };
  const inputs: readonly SituationInput[] =
    described.status === "ready" ? described.items.map((item) => ({ ...item.data, id: `${item.contributor}/${item.data.name}` })) : [];
  const offer = (kind: "flag" | "variable" | "time", empty?: string): ReactElement => {
    const effect = newEffect(kind, world.settings, world.documentId);
    return (
      <DropdownMenu.Item disabled={effect === null} onSelect={() => effect !== null && store([...latest.current, effect])}>
        <span className="flex flex-col">
          {t(`effect.${kind}`)}
          {effect === null ? <span className="text-caption text-text-secondary">{empty}</span> : null}
        </span>
      </DropdownMenu.Item>
    );
  };
  const rowKeys = keys.of(entries);
  return (
    <fieldset id={props.id} aria-describedby={props.describedBy} className="flex min-w-0 flex-col gap-3">
      <legend className="mb-2 text-heading text-foreground">{props.question ?? t("effect.question")}</legend>
      {!readable ? (
        <div className="flex flex-col items-start gap-2">
          <p className="text-ui text-text-secondary">{t("effect.unreadable")}</p>
          {readOnly ? null : (
            <Button
              type="button"
              variant="destructive-inline"
              size="sm"
              onClick={() =>
                void confirm({ title: t("effect.startOverTitle"), description: t("effect.startOverBody"), confirmLabel: t("effect.startOver"), destructive: true }).then(
                  (yes) => yes && store([]),
                )
              }
            >
              {t("effect.startOver")}
            </Button>
          )}
        </div>
      ) : (
        <>
          {entries.length === 0 ? (
            <p className="text-ui text-text-secondary">
              <span className="font-medium text-foreground">{t("effect.none")}</span>
              {readOnly ? null : <> · {t("effect.noneHint")}</>}
            </p>
          ) : (
            <ol className="flex flex-col divide-y divide-border">
              {entries.map((entry, index) => {
                const key = rowKeys[index] as string;
                return (
                  <EffectRow
                    key={key}
                    reading={readEffect(entry)}
                    world={world}
                    inputs={inputs}
                    readOnly={readOnly}
                    onChange={(effect) => replace(key, effect)}
                    onRemove={() => remove(key)}
                  />
                );
              })}
            </ol>
          )}
          {readOnly ? (
            <p className="text-caption text-text-secondary">{t("effect.readOnly")}</p>
          ) : (
            <DropdownMenu.Root>
              <DropdownMenu.Trigger asChild>
                <Button ref={addButton} type="button" variant="secondary" size="sm" className="gap-1.5 self-start">
                  <Plus aria-hidden className="size-4" />
                  {t("effect.add")}
                </Button>
              </DropdownMenu.Trigger>
              <DropdownMenu.Content side="bottom" align="start" className="min-w-56">
                {offer("flag", t("condition.pick.noFlags"))}
                {offer("variable", t("condition.pick.noVariables"))}
                {offer("time")}
                {inputs.length === 0 ? null : <DropdownMenu.Separator />}
                {inputs.map((input) => (
                  <DropdownMenu.Item key={input.id} onSelect={() => store([...latest.current, { set: "input", input: input.id, value: input.initial }])}>
                    {localized(input.title, language)}
                  </DropdownMenu.Item>
                ))}
              </DropdownMenu.Content>
            </DropdownMenu.Root>
          )}
        </>
      )}
    </fieldset>
  );
}
