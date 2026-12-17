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
 * What an embedded stage shows of the map.
 *
 * @packageDocumentation
 */

import type { MapSettingValue } from "../service/mapsTypes.ts";

/**
 * A moment in the game as overlays on an embedded stage see it.
 *
 * @remarks
 * What is left out is the project's: a moment with only a `minute` is that minute of the project's current day.
 */
export interface StageMoment {
  /** The game day, counted from 0. */
  readonly day?: number;
  /** The minute since the day's midnight; past 1439 it is the night that belongs to the day before. */
  readonly minute?: number;
  /** Whether flags are set, by id; only those that differ from the project's. */
  readonly flags?: Readonly<Record<string, boolean>>;
}

/**
 * How an embedded stage shows the map, for this stage only: nothing is stored, and nobody else sees it.
 *
 * @remarks
 * What the map does not have, such as a variant value or a layer that was deleted since, is left out with one warning
 * in the console, and the rest is shown. Write a new object whenever you like: two states that say the same are the same.
 *
 * Three things decide whether a layer shows, in this order: `layers`, then `show`, then the variant it is bound to. So
 * `show` reveals a layer the map hides, but never one that belongs to another variant; and a layer in a hidden group
 * stays hidden until its group is shown too.
 *
 * @example
 * ```ts
 * const winterNight: StageState = {
 *   variant: { season: "winter" },
 *   show: { [lanterns.id]: true },
 *   moment: { minute: 22 * 60 },
 * };
 * ```
 */
export interface StageState {
  /** The variant value to show per dimension, such as `{ season: "winter" }`; every other dimension shows its base. */
  readonly variant?: Readonly<Record<string, string>>;
  /** Layers and groups shown or hidden against the map, by stable id. */
  readonly show?: Readonly<Record<string, boolean>>;
  /**
   * Values of the view settings modules contribute (`core.map/view-settings@1`), by `<module id>:<contribution id>`.
   * Overlays read them from `MapInfo.settings`; a setting left out has its initial value.
   */
  readonly settings?: Readonly<Record<string, MapSettingValue>>;
  /**
   * The moment overlays show instead of the project's clock, in `MapInfo.moment`.
   *
   * @remarks
   * It changes only overlays that read it; the map itself has no time. Turn the season of a scene into a `variant`
   * and its lights into `show`.
   */
  readonly moment?: StageMoment;
}

/** The properties of an embedded stage that say what of the map it shows. */
export interface MapStageStateProps {
  /**
   * The layers to show, by stable id.
   *
   * @defaultValue `"all"`: those the map shows
   */
  readonly layers?: "all" | readonly string[];
  /**
   * Contributed overlays to show, by `<module id>:<contribution id>`.
   *
   * @defaultValue none
   */
  readonly overlays?: readonly string[];
  /**
   * The variant, layers, settings and moment this stage shows, against the map's own.
   *
   * @defaultValue the map as it is, with the base of every variant
   */
  readonly state?: StageState;
  /**
   * Called once the stage shows what was asked for: everything in view is read and drawn. Lift a black screen here.
   *
   * @remarks
   * It is called for the first picture, and again after each other `state` or `layers`; only for the newest, so a state
   * replaced before it was drawn is never announced. Moving the map or saving it calls nothing.
   *
   * What the map does not have, or what is there but can't be read, is not waited for, as nothing more comes of it. A read
   * that fails is: the stage tries again and says so. Nothing is drawn while the stage is scrolled out of view or its map is
   * missing, so give a black screen its own longest time as well, such as two seconds.
   *
   * Contributed overlays are waited for until they handed over data once, not for what they still load after that.
   */
  readonly onShown?: () => void;
}
