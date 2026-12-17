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
 * The field for a spot: a named place, a cell, a position, or next to somebody. Every way works by keyboard.
 *
 * @packageDocumentation
 */

import { fieldTextIn, ProvidedOutlet } from "@parison/module-sdk";
import type { FieldEditorProps } from "@parison/module-sdk";
import { Combobox, IconButton, Input, Label, Select } from "@parison/ui";
import type { LocationRef } from "@parison-api/core.map";
import { X } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { without } from "../../edit/without.ts";
import { messages } from "../../messages.ts";
import type { SceneContent } from "../../scene/document.ts";
import { isObject } from "../../scene/document.ts";
import type { SpeakerName } from "../../scene/useSpeakers.ts";
import { documentOf, mapAt, useMaps } from "../../start/useMaps.ts";
import { useFormScene } from "./form.ts";
import { Hint } from "./Hint.tsx";
import { numberIn } from "./simple.tsx";

/** The ways to name a spot. */
const WAYS = ["place", "near", "cell", "free"] as const;

/** A way to name a spot. */
export type SpotWay = (typeof WAYS)[number];

/** The sides somebody can be approached from, as the server stores them. */
const SIDES = { any: undefined, left: [-1, 0], right: [1, 0], above: [0, -1], below: [0, 1] } as const;

/** The value of the level figures usually stand on. */
const USUAL = "usual:";

/** The properties of {@link SpotEditor}. */
export interface SpotEditorProps {
  /** The id of the control the label points at. */
  readonly id: string;
  /** What the spot is for, for the fields of other modules that stand in it. */
  readonly label: string;
  /** The stored spot. */
  readonly value: unknown;
  /** The map the spot is on, or `null` while none is chosen. */
  readonly map: string | null;
  /** The scene, for who stands around. */
  readonly scene: SceneContent;
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Somebody who is not offered to stand next to: the one the spot is for. */
  readonly except?: string;
  /** The ways offered. */
  readonly ways?: readonly SpotWay[];
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with a finished spot, never with a half one. */
  readonly onChange: (spot: Readonly<Record<string, unknown>>) => void;
  /** Called when the spot is taken away. */
  readonly onClear: () => void;
}

/** What is chosen or typed and is no spot yet. */
interface Half {
  /** The way. */
  readonly at: SpotWay;
  /** The typed column or position across. */
  readonly x?: string;
  /** The typed row or position down. */
  readonly y?: string;
}

/**
 * Picks a spot. What is only half chosen stays here and is not stored, and the field says so.
 *
 * @param props - the spot
 * @returns the field
 */
export function SpotEditor(props: SpotEditorProps): ReactElement {
  const { id, label, value, map, scene, nameOf, except, ways = WAYS, readOnly, onChange, onClear } = props;
  const t = messages.useT();
  const field = useId();
  const [half, setHalf] = useState<Half | null>(null);
  const now = isObject(value) ? value : {};
  const stored = WAYS.find((way) => way === now.at);
  const strange = value !== undefined && value !== null && stored === undefined;
  const at: SpotWay = half?.at ?? stored ?? ways[0] ?? "place";
  const same = stored === at;
  const points = at === "cell" || at === "free";
  const x = half?.x ?? (same && points ? String(now.x) : "");
  const y = half?.y ?? (same && points ? String(now.y) : "");
  const on = (same && points ? documentOf(now.map) : null) ?? map;
  const fits = (text: string): boolean => {
    const number = numberIn(text);
    return number !== null && (at === "free" || Number.isInteger(number));
  };
  const put = (spot: Readonly<Record<string, unknown>>): void => onChange({ ...(same ? now : {}), at, ...spot });
  const type = (next: { readonly x?: string; readonly y?: string }): void => {
    const [across, down] = [next.x ?? x, next.y ?? y];
    setHalf({ at, x: across, y: down });
    if (on !== null && fits(across) && fits(down)) put({ map: { document: on }, x: numberIn(across), y: numberIn(down) });
  };
  const others = scene.cast.filter((member) => isObject(member) && typeof member.id === "string" && member.id !== except);
  const near = same && typeof now.who === "string" ? now.who : null;
  const side = Object.entries(SIDES).find(([, direction]) => JSON.stringify(direction) === JSON.stringify(now.direction))?.[0] ?? "own";
  const unfinished = half !== null && (points ? !(on !== null && fits(x) && fits(y)) : !same);
  return (
    <div className="flex min-w-0 flex-col gap-2">
      <div className="flex items-center gap-1">
        <Select
          id={id}
          aria-label={t("form.spot.way", { field: label })}
          disabled={readOnly}
          value={at}
          options={ways.map((way) => ({ value: way, label: t(`form.spot.${way}`) }))}
          onValueChange={(picked) => setHalf(picked === stored ? null : { at: picked as SpotWay })}
        />
        {value === undefined || readOnly ? null : (
          <IconButton
            size="compact"
            label={t("form.spot.clear")}
            icon={<X aria-hidden />}
            onClick={() => {
              setHalf(null);
              onClear();
            }}
          />
        )}
      </div>
      {strange ? <Hint>{t("form.spot.strange")}</Hint> : null}
      {at === "place" ? (
        <ProvidedOutlet
          slot="core.map/location-field@1"
          props={{
            value: same ? ((now.location ?? null) as LocationRef | null) : null,
            label,
            disabled: readOnly,
            ...(map === null ? {} : { nearMaps: [map] }),
            onChange: (location) => {
              setHalf(null);
              if (location === null) onClear();
              else put({ location });
            },
          }}
          absent={<Hint problem>{t("form.mapsAbsent")}</Hint>}
          loading={<Hint>{t("speaker.loading")}</Hint>}
          fallback={<Hint problem>{t("form.mapsFailed")}</Hint>}
        />
      ) : null}
      {points ? (
        <div className="flex flex-wrap items-end gap-3">
          {(["x", "y"] as const).map((axis) => (
            <div key={axis} className="flex flex-col gap-1">
              <Label htmlFor={`${field}-${axis}`}>{t(`form.spot.${at}_${axis}`)}</Label>
              <Input
                id={`${field}-${axis}`}
                type="number"
                step={1}
                readOnly={readOnly}
                value={axis === "x" ? x : y}
                aria-describedby={unfinished ? `${field}-half` : undefined}
                onChange={(event) => type({ [axis]: event.target.value })}
                onBlur={() => {
                  if (!unfinished) setHalf(null);
                }}
                className="w-24 tabular-nums"
              />
            </div>
          ))}
        </div>
      ) : null}
      {points && same ? <Level map={on} layer={now.layer} readOnly={readOnly} onChange={(layer) => onChange(withLayer(now, layer))} /> : null}
      {at === "near" ? (
        <div className="flex flex-col gap-2">
          <Combobox
            value={near}
            aria-label={t("form.spot.nearWho")}
            options={[...(near === null || others.some((each) => each.id === near) ? [] : [{ value: near, label: nameOf(near).text, disabled: true }]), ...others.map((each) => ({ value: each.id, label: nameOf(each.id).text }))]}
            placeholder={t("form.who")}
            emptyText={t("form.spot.nobodyElse")}
            disabled={readOnly}
            onValueChange={(who) => {
              setHalf(null);
              put({ who });
            }}
          />
          {near === null ? null : (
            <Select
              aria-label={t("form.spot.side")}
              disabled={readOnly}
              value={side}
              options={[...(side === "own" ? [{ value: "own", label: t("form.spot.ownSide") }] : []), ...(Object.keys(SIDES) as (keyof typeof SIDES)[]).map((each) => ({ value: each, label: t(`form.spot.${each}`) }))]}
              onValueChange={(picked) => {
                if (picked === "own") return;
                const rest = without(now, "direction");
                const direction = SIDES[picked as keyof typeof SIDES];
                onChange(direction === undefined ? rest : { ...rest, direction });
              }}
            />
          )}
        </div>
      ) : null}
      {points && on === null ? <Hint problem>{t("form.spot.noMap")}</Hint> : null}
      {unfinished ? (
        <p id={`${field}-half`} className="text-caption text-text-secondary">
          {t(stored === undefined ? "form.spot.half" : "form.spot.halfKeeps")}
        </p>
      ) : null}
    </div>
  );
}

/**
 * Returns a spot on another level.
 *
 * @param spot - the spot
 * @param layer - the layer's id, or `null` for the usual one
 * @returns the spot
 */
function withLayer(spot: Readonly<Record<string, unknown>>, layer: string | null): Readonly<Record<string, unknown>> {
  const rest = without(spot, "layer");
  return layer === null ? rest : { ...rest, layer };
}

/** The properties of {@link Level}. */
interface LevelProps {
  /** The map document's id. */
  readonly map: string | null;
  /** The stored layer. */
  readonly layer: unknown;
  /** Whether it can only be read. */
  readonly readOnly: boolean;
  /** Called with another layer, or `null` for the usual one. */
  readonly onChange: (layer: string | null) => void;
}

/**
 * Asks on which level of a map with several a spot is.
 *
 * @param props - the level
 * @returns the question, or nothing for a map with one level
 */
function Level({ map, layer, readOnly, onChange }: LevelProps): ReactElement | null {
  const t = messages.useT();
  const maps = useMaps();
  const levels = (maps.state === "ready" ? maps.value.find((each) => each.id === map)?.layers : undefined)?.filter((each) => each.kind === "objects" || each.kind === "tiles") ?? [];
  const now = typeof layer === "string" ? layer : null;
  if (levels.length < 2 && now === null) return null;
  return (
    <Select
      aria-label={t("form.spot.level")}
      disabled={readOnly}
      value={now ?? USUAL}
      options={[
        { value: USUAL, label: t("form.spot.usualLevel") },
        ...(now === null || levels.some((each) => each.id === now) ? [] : [{ value: now, label: t(maps.state === "ready" ? "form.spot.goneLevel" : "speaker.loading") }]),
        ...levels.map((each) => ({ value: each.id, label: each.name })),
      ]}
      onValueChange={(picked) => onChange(picked === USUAL ? null : picked)}
    />
  );
}

/**
 * Edits the spot of a step.
 *
 * @param props - the field
 * @returns the field
 */
export function SpotField({ field, value, onChange, onClear, id, readOnly, language }: FieldEditorProps): ReactElement {
  const { scene, step, nameOf } = useFormScene();
  const data = isObject(step.step?.data) ? step.step.data : {};
  const who = typeof data.who === "string" ? data.who : undefined;
  return (
    <SpotEditor
      id={id}
      label={fieldTextIn(field.label, language)}
      value={value}
      map={mapAt(scene, step.id)}
      scene={scene}
      nameOf={nameOf}
      {...(who === undefined ? {} : { except: who })}
      readOnly={readOnly}
      onChange={onChange}
      onClear={onClear}
    />
  );
}
