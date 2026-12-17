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
 * The rules that turn what an embedder asks of a stage, its `layers` and `state`, into what the stage shows of a map.
 * They only read the map's head: a state never changes a map.
 *
 * @packageDocumentation
 */

import type { ResolvedContribution } from "@parison/module-sdk";

import type { MapSettingValue, MapViewSettingContribution } from "../../api.ts";
import { walkLayers } from "../../model/head.ts";
import type { MapHeadJson } from "../../model/head.ts";
import type { LayerSettings } from "../../model/scene.ts";
import type { VariantSelection } from "../../render/layers/tiles.ts";
import type { StageMoment, StageState } from "../../stage-api/state.ts";
import { shownLayers } from "../../view/inspector/describe.ts";

/** The layers an embedder lists: these only, or all of them. */
export type StageLayers = "all" | readonly string[];

/** A state as it was asked for, with everything in it that makes no sense left out. */
export interface AskedState {
  /** The value per variant dimension. */
  readonly variant: ReadonlyMap<string, string>;
  /** Layers shown or hidden, by id. */
  readonly show: ReadonlyMap<string, boolean>;
  /** The values of view settings, by contribution key. */
  readonly settings: ReadonlyMap<string, MapSettingValue>;
  /** The moment, or `undefined` for the project's. */
  readonly moment: StageMoment | undefined;
}

/** What a stage shows of one revision of a map. */
export interface StageLook {
  /** Which layers are shown against the map. */
  readonly settings: LayerSettings;
  /** The variant values asked for that the map has. */
  readonly chosen: VariantSelection;
  /** The value of every variant dimension, the base where none was asked for. */
  readonly selection: VariantSelection;
  /** The layers and groups that show. */
  readonly shown: ReadonlySet<string>;
  /** What was asked for and the map does not have, in words for the console. */
  readonly problems: readonly string[];
}

/** A contributed view setting as far as its value needs it. */
export type SettingContribution = Pick<ResolvedContribution<MapViewSettingContribution>, "key" | "id" | "value"> & {
  /** The contributing module. */
  readonly module: {
    /** Its id. */
    readonly id: string;
  };
};

/** The entries of a record in the form a key keeps them. */
type Entries<T> = readonly (readonly [string, T])[];

/** What a {@link stateKey} holds. */
interface Written {
  /** The variant values. */
  readonly variant: Entries<string>;
  /** The layers shown or hidden. */
  readonly show: Entries<boolean>;
  /** The values of view settings. */
  readonly settings: Entries<MapSettingValue>;
  /** The day, or `null`. */
  readonly day: number | null;
  /** The minute, or `null`. */
  readonly minute: number | null;
  /** The flags. */
  readonly flags: Entries<boolean>;
}

/**
 * Returns the entries of a record whose values are of a kind, sorted by name.
 *
 * @param record - the record as given, which may be anything
 * @param fits - tells whether a value is of the kind
 * @returns the entries
 */
function entriesOf<T>(record: unknown, fits: (value: unknown) => value is T): Entries<T> {
  if (typeof record !== "object" || record === null || Array.isArray(record)) {
    return [];
  }
  return Object.entries(record)
    .filter((entry): entry is [string, T] => fits(entry[1]))
    .sort(([a], [b]) => (a < b ? -1 : 1));
}

/**
 * Tells whether a value is a text.
 *
 * @param value - the value
 * @returns `true` when it is
 */
const isText = (value: unknown): value is string => typeof value === "string";

/**
 * Tells whether a value is `true` or `false`.
 *
 * @param value - the value
 * @returns `true` when it is
 */
const isSwitch = (value: unknown): value is boolean => typeof value === "boolean";

/**
 * Tells whether a value can be one of a view setting.
 *
 * @param value - the value
 * @returns `true` when it can
 */
const isSetting = (value: unknown): value is MapSettingValue => isText(value) || isSwitch(value);

/**
 * Returns a number, or `null` for anything else.
 *
 * @param value - the value as given
 * @returns the number
 */
const numberOf = (value: unknown): number | null => (typeof value === "number" && Number.isFinite(value) ? value : null);

/**
 * Writes a state so that two which say the same are the same text, whatever object they come in: an embedder may write
 * a new one on every render.
 *
 * @param state - the state as given
 * @returns the text
 */
export function stateKey(state: StageState | undefined): string {
  const given: Partial<StageState> = typeof state === "object" && state !== null ? state : {};
  const moment: StageMoment = typeof given.moment === "object" && given.moment !== null ? given.moment : {};
  const written: Written = {
    variant: entriesOf(given.variant, isText),
    show: entriesOf(given.show, isSwitch),
    settings: entriesOf(given.settings, isSetting),
    day: numberOf(moment.day),
    minute: numberOf(moment.minute),
    flags: entriesOf(moment.flags, isSwitch),
  };
  return JSON.stringify(written);
}

/**
 * Reads a state back from its text.
 *
 * @param key - what {@link stateKey} wrote
 * @returns the state
 */
export function askedOf(key: string): AskedState {
  const { variant, show, settings, day, minute, flags } = JSON.parse(key) as Written;
  const moment: StageMoment = Object.freeze({
    ...(day === null ? {} : { day }),
    ...(minute === null ? {} : { minute }),
    ...(flags.length === 0 ? {} : { flags: Object.freeze(Object.fromEntries(flags)) }),
  });
  return { variant: new Map(variant), show: new Map(show), settings: new Map(settings), moment: Object.keys(moment).length === 0 ? undefined : moment };
}

/**
 * Works out what a stage shows of a map: the listed layers, then those the state shows or hides, then the variant.
 *
 * @param head - the map's head
 * @param layers - the layers the embedder lists
 * @param asked - the state
 * @returns what is shown, and what the map does not have
 */
export function lookOf(head: MapHeadJson, layers: StageLayers, asked: AskedState): StageLook {
  const problems: string[] = [];
  const chosen = new Map<string, string>();
  for (const [id, value] of asked.variant) {
    const dimension = head.variants.find((each) => each.id === id);
    if (dimension === undefined) {
      problems.push(`there is no variant "${id}"`);
    } else if (!dimension.values.includes(value) && dimension.base !== value) {
      problems.push(`the variant "${id}" has no value "${value}"`);
    } else {
      chosen.set(id, value);
    }
  }
  const visible = new Map<string, boolean>();
  const known = new Set<string>();
  const listed = layers === "all" ? null : new Set(layers);
  for (const { layer } of walkLayers(head.layers)) {
    known.add(layer.id);
    if (listed !== null && layer.kind !== "group") {
      visible.set(layer.id, listed.has(layer.id));
    }
  }
  for (const [id, on] of asked.show) {
    if (known.has(id)) {
      visible.set(id, on);
    } else {
      problems.push(`there is no layer "${id}"`);
    }
  }
  const settings: LayerSettings = { visible, opacity: new Map() };
  const selection = new Map([...head.variants.map((dimension) => [dimension.id, dimension.base] as const), ...chosen]);
  return { settings, chosen, selection, shown: shownLayers(head, settings, selection), problems };
}

/**
 * Works out the values of the view settings each module contributes.
 *
 * @param contributions - the contributed settings
 * @param asked - the state
 * @returns the values by module and contribution id, and what was asked for that no module contributes or that does not
 *   fit
 */
export function settingsOf(
  contributions: readonly SettingContribution[],
  asked: AskedState,
): { readonly byModule: ReadonlyMap<string, Readonly<Record<string, MapSettingValue>>>; readonly problems: readonly string[] } {
  const byKey = new Map(contributions.map((contribution) => [contribution.key, contribution]));
  const problems: string[] = [];
  const fitting = new Map<string, MapSettingValue>();
  for (const [key, value] of asked.settings) {
    const setting = byKey.get(key)?.value;
    if (setting === undefined) {
      problems.push(`there is no view setting "${key}"`);
    } else if (setting.kind === "switch" ? isSwitch(value) : isText(value) && setting.choices.some((choice) => choice.value === value)) {
      fitting.set(key, value);
    } else {
      problems.push(`the view setting "${key}" can't be ${JSON.stringify(value)}`);
    }
  }
  const byModule = new Map<string, Record<string, MapSettingValue>>();
  for (const { key, id, module, value } of contributions) {
    const own = byModule.get(module.id) ?? {};
    own[id] = fitting.get(key) ?? value.initial;
    byModule.set(module.id, own);
  }
  byModule.forEach((own) => Object.freeze(own));
  return { byModule, problems };
}
