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
 * The fields of a memory about the map and the people in it: its look, what they wear and where they stand.
 *
 * @packageDocumentation
 */

import type { FieldEditorProps } from "@parison/module-sdk";
import { Button, Combobox, IconButton, Input, Label, Select } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { without } from "../../edit/without.ts";
import { messages } from "../../messages.ts";
import type { CastMemberJson } from "../../scene/document.ts";
import { isObject } from "../../scene/document.ts";
import { characterOf } from "../../start/cast.ts";
import { documentOf, mapAt } from "../../start/useMaps.ts";
import { useCharacter } from "../../start/useWho.ts";
import { useFormScene } from "./form.ts";
import { Hint } from "./Hint.tsx";
import { SpotEditor } from "./SpotEditor.tsx";

/** The value of a list that leaves the look as it is. */
const AS_BEFORE = "same:";

/** The change of one entry of a field whose entries stand by a key. */
type SetEntry = (key: string, value: unknown) => void;

/**
 * Returns the entries of a field and how one of them is changed.
 *
 * @param props - the field
 * @returns the entries, and the change, which takes the field away with its last entry
 */
function entriesOf({ value, onChange, onClear }: Pick<FieldEditorProps, "value" | "onChange" | "onClear">): readonly [Readonly<Record<string, unknown>>, SetEntry] {
  const entries = isObject(value) ? value : {};
  return [
    entries,
    (key, next) => {
      const rest = without(entries, key);
      if (next !== undefined) onChange({ ...entries, [key]: next });
      else if (Object.keys(rest).length === 0) onClear();
      else onChange(rest);
    },
  ];
}

/**
 * Edits which look of the map a memory shows: a name such as `season` and a value such as `winter`.
 *
 * @param props - the field
 * @returns the field
 */
export function VariantField(props: FieldEditorProps): ReactElement {
  const { id, readOnly } = props;
  const t = messages.useT();
  const base = useId();
  const [entries, set] = entriesOf(props);
  const [name, setName] = useState("");
  const [look, setLook] = useState("");
  const ready = name.trim() !== "" && look.trim() !== "";
  return (
    <div className="flex flex-col gap-2">
      {Object.entries(entries).map(([key, value]) => (
        <div key={key} className="flex items-center gap-1">
          <span className="text-ui min-w-0 flex-1 truncate text-foreground" title={`${key}: ${String(value)}`}>
            {key}: {String(value)}
          </span>
          {readOnly ? null : <IconButton size="compact" label={t("form.variant.remove", { name: key })} icon={<X aria-hidden />} onClick={() => set(key, undefined)} />}
        </div>
      ))}
      {readOnly ? null : (
        <div className="flex flex-wrap items-end gap-2">
          <div className="flex min-w-24 flex-1 flex-col gap-1">
            <Label htmlFor={id}>{t("form.variant.name")}</Label>
            <Input id={id} value={name} placeholder="season" onChange={(event) => setName(event.target.value)} />
          </div>
          <div className="flex min-w-24 flex-1 flex-col gap-1">
            <Label htmlFor={`${base}-look`}>{t("form.variant.value")}</Label>
            <Input id={`${base}-look`} value={look} placeholder="winter" onChange={(event) => setLook(event.target.value)} />
          </div>
          <Button
            type="button"
            variant="secondary"
            disabled={!ready}
            onClick={() => {
              set(name.trim(), look.trim());
              setName("");
              setLook("");
              document.getElementById(id)?.focus();
            }}
          >
            {t("form.variant.add")}
          </Button>
        </div>
      )}
      <Hint>{t("form.variant.hint")}</Hint>
    </div>
  );
}

/**
 * Edits what everybody wears inside a memory.
 *
 * @param props - the field
 * @returns the field
 */
export function LooksField(props: FieldEditorProps): ReactElement {
  const { readOnly } = props;
  const t = messages.useT();
  const { scene, nameOf } = useFormScene();
  const [entries, set] = entriesOf(props);
  const there = scene.cast.filter((member) => isObject(member) && (characterOf(member) !== null || entries[member.id] !== undefined));
  const gone = Object.keys(entries).filter((id) => !scene.cast.some((member) => isObject(member) && member.id === id));
  return (
    <div className="flex flex-col gap-2">
      {there.length === 0 && gone.length === 0 ? <Hint>{t("form.looksNeedCharacter")}</Hint> : null}
      {there.map((member) => (
        <LookOf key={member.id} member={member} name={nameOf(member.id).text} look={entries[member.id]} readOnly={readOnly} onChange={(look) => set(member.id, look)} />
      ))}
      <Gone ids={gone} readOnly={readOnly} onRemove={(id) => set(id, undefined)} />
    </div>
  );
}

/** The properties of {@link LookOf}. */
export interface LookOfProps {
  /** Somebody in the cast. */
  readonly member: CastMemberJson;
  /** Their look, or `undefined` for the one from before. */
  readonly look: unknown;
  /** Their name. */
  readonly name: string;
  /** The label; the name by default. */
  readonly label?: string;
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with another look, or `undefined` for the one from before. */
  readonly onChange: (look: string | undefined) => void;
}

/**
 * Picks what somebody wears, out of the looks of their character.
 *
 * @param props - who
 * @returns the field
 */
export function LookOf({ member, look, name, label, readOnly, onChange }: LookOfProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const found = useCharacter(characterOf(member));
  const looks = found?.state === "ready" ? found.value.outfits : [];
  const now = typeof look === "string" ? look : AS_BEFORE;
  const known = now === AS_BEFORE || looks.some((each) => each.id === now);
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id}>{label ?? name}</Label>
      <Select
        id={id}
        disabled={readOnly}
        value={now}
        options={[{ value: AS_BEFORE, label: t("form.usualLook") }, ...(known ? [] : [{ value: now, label: t(found?.state === "loading" ? "speaker.loading" : "form.otherLook") }]), ...looks.map((each) => ({ value: each.id, label: each.name }))]}
        onValueChange={(picked) => onChange(picked === AS_BEFORE ? undefined : picked)}
      />
      {!known && found?.state === "ready" ? <Hint problem>{t("form.otherLookHint", { name })}</Hint> : null}
      {found?.state === "ready" && looks.length === 0 ? <Hint>{t("form.noLooks", { name })}</Hint> : null}
      {found?.state === "failed" ? <Hint problem>{t("form.charactersFailed")}</Hint> : null}
    </div>
  );
}

/**
 * Edits where people stand when a memory begins; everybody else stands where they stood.
 *
 * @param props - the field
 * @returns the field
 */
export function PlacesField(props: FieldEditorProps): ReactElement {
  const { id, value, readOnly } = props;
  const t = messages.useT();
  const { scene, step, nameOf } = useFormScene();
  const [entries, set] = entriesOf(props);
  const [asked, setAsked] = useState<readonly string[]>([]);
  const cast = scene.cast.filter((member) => isObject(member) && typeof member.id === "string");
  const shown = cast.filter((member) => entries[member.id] !== undefined || asked.includes(member.id));
  const gone = Object.keys(entries).filter((each) => !cast.some((member) => member.id === each));
  const inside = isObject(step.step?.data) ? documentOf(step.step.data.map) : null;
  const rest = cast.filter((member) => !shown.includes(member));
  return (
    <div className="flex flex-col gap-3" data-places={isObject(value) ? Object.keys(value).length : 0}>
      {shown.map((member) => (
        <div key={member.id} className="flex flex-col gap-1">
          <Label htmlFor={`${id}-${member.id}`}>{nameOf(member.id).text}</Label>
          <SpotEditor
            id={`${id}-${member.id}`}
            label={nameOf(member.id).text}
            value={entries[member.id]}
            map={inside ?? mapAt(scene, step.id)}
            scene={scene}
            nameOf={nameOf}
            except={member.id}
            readOnly={readOnly}
            onChange={(spot) => set(member.id, spot)}
            onClear={() => {
              setAsked(asked.filter((each) => each !== member.id));
              if (entries[member.id] !== undefined) set(member.id, undefined);
            }}
          />
        </div>
      ))}
      <Gone ids={gone} readOnly={readOnly} onRemove={(each) => set(each, undefined)} />
      {readOnly || rest.length === 0 ? null : (
        <Combobox
          id={id}
          value={null}
          aria-label={t("form.placeSomebody")}
          placeholder={t("form.placeSomebody")}
          options={rest.map((member) => ({ value: member.id, label: nameOf(member.id).text }))}
          onValueChange={(picked) => setAsked([...asked, picked])}
        />
      )}
      {cast.length === 0 ? <Hint>{t("form.placesNeedCast")}</Hint> : null}
    </div>
  );
}

/** The properties of {@link Gone}. */
interface GoneProps {
  /** The ids of people who left the cast. */
  readonly ids: readonly string[];
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Takes the entry of one of them away. */
  readonly onRemove: (id: string) => void;
}

/**
 * Lists what is still set for people who left the cast.
 *
 * @param props - the ids
 * @returns a line for each
 */
function Gone({ ids, readOnly, onRemove }: GoneProps): ReactElement {
  const t = messages.useT();
  return (
    <>
      {ids.map((id) => (
        <div key={id} className="flex items-center gap-1">
          <span className="min-w-0 flex-1">
            <Hint problem>{t("form.notInCast")}</Hint>
          </span>
          {readOnly ? null : <IconButton size="compact" label={t("form.clear")} icon={<X aria-hidden />} onClick={() => onRemove(id)} />}
        </div>
      ))}
    </>
  );
}
