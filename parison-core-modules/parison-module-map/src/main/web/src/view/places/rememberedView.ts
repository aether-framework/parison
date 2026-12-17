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
 * The view a person keeps of one map: which layers they show and hide, how opaque, the chosen variants, whether
 * comment pins and agents' suggestions show, and a layer shown alone. It is kept as the person's preference of the map document, so a reload
 * and another device open the map as they left it.
 *
 * @packageDocumentation
 */

import { useCallback, useEffect, useRef } from "react";

import type { LayerJson, MapHeadJson } from "../../model/head.ts";
import { walkLayers } from "../../model/head.ts";
import type { LayerSettings } from "../../model/scene.ts";
import type { RememberedSolo, RememberedView } from "../../preferences.ts";

/** A layer shown alone, as the layers panel keeps it: the layer and the settings from before. */
export interface SoloState {
  /** The layer shown alone. */
  readonly layer: string;
  /** The settings from before. */
  readonly before: LayerSettings;
}

/** The view of a map nobody changed. */
export const UNTOUCHED_VIEW: RememberedView = Object.freeze({
  visible: {},
  opacity: {},
  variants: {},
  comments: true,
  suggestions: true,
  solo: null,
  markers: null,
});

/**
 * Returns the view to remember from the view's state now.
 *
 * @param head - the map's head
 * @param settings - the layer settings
 * @param variants - the chosen variants; a dimension's base value is left out, as it is what shows anyway
 * @param comments - whether comment pins show
 * @param solo - the layer shown alone, or `null`
 * @param markers - the layers "Hide markers" hid, or `null` while it hides none
 * @param suggestions - whether agents' suggestions show
 * @returns the view
 */
export function rememberedOf(
  head: MapHeadJson,
  settings: LayerSettings,
  variants: Readonly<Record<string, string>>,
  comments: boolean,
  solo: SoloState | null,
  markers: readonly string[] | null,
  suggestions: boolean,
): RememberedView {
  return {
    visible: Object.fromEntries(settings.visible),
    opacity: Object.fromEntries(settings.opacity),
    variants: Object.fromEntries(Object.entries(variants).filter(([id, value]) => head.variants.find((dimension) => dimension.id === id)?.base !== value)),
    comments,
    suggestions,
    solo: solo === null ? null : { layer: solo.layer, visible: Object.fromEntries(solo.before.visible), opacity: Object.fromEntries(solo.before.opacity) },
    markers: markers === null ? null : [...markers],
  };
}

/**
 * Returns layer settings with only the layers the map still has, and only where they differ from the map.
 *
 * @param layers - the map's layers by id
 * @param visible - the visibility by id
 * @param opacity - the opacity by id
 * @returns the settings
 */
function settingsOf(layers: ReadonlyMap<string, LayerJson>, visible: Readonly<Record<string, boolean>>, opacity: Readonly<Record<string, number>>): LayerSettings {
  const shown = new Map<string, boolean>();
  for (const [id, value] of Object.entries(visible)) {
    const layer = layers.get(id);
    if (layer !== undefined && layer.visible !== value) {
      shown.set(id, value);
    }
  }
  const dimmed = new Map<string, number>();
  for (const [id, value] of Object.entries(opacity)) {
    const layer = layers.get(id);
    if (layer !== undefined && Math.abs(layer.opacity - value) >= 0.005) {
      dimmed.set(id, value);
    }
  }
  return { visible: shown, opacity: dimmed };
}

/**
 * Lays a remembered view onto the map as it is now: a layer or a variant value the map no longer has is left out, and
 * a layer the view does not name, such as one someone added since, keeps the map's own setting.
 *
 * @param head - the map's head
 * @param view - the remembered view
 * @returns the layer settings, the chosen variants, the layer shown alone and the layers "Hide markers" hid
 */
export function applyRemembered(
  head: MapHeadJson,
  view: RememberedView,
): {
  readonly settings: LayerSettings;
  readonly variants: Readonly<Record<string, string>>;
  readonly solo: SoloState | null;
  readonly markers: readonly string[] | null;
} {
  const layers = new Map<string, LayerJson>(walkLayers(head.layers).map((entry) => [entry.layer.id, entry.layer]));
  const variants: Record<string, string> = {};
  for (const [id, value] of Object.entries(view.variants)) {
    if (head.variants.some((dimension) => dimension.id === id && dimension.values.includes(value))) {
      variants[id] = value;
    }
  }
  const solo: RememberedSolo | null = view.solo !== null && layers.has(view.solo.layer) ? view.solo : null;
  return {
    settings: settingsOf(layers, view.visible, view.opacity),
    variants,
    solo: solo === null ? null : { layer: solo.layer, before: settingsOf(layers, solo.visible, solo.opacity) },
    markers: view.markers === null ? null : view.markers.filter((id) => layers.has(id)),
  };
}

/**
 * Returns the kept view with one change of the person's laid on it: only what changed between two states of the view
 * is written, so what another tab or device kept since stays.
 *
 * @param kept - the kept view, as the map has it now
 * @param before - the view's state before the change
 * @param after - the view's state after it
 * @returns the view to keep
 */
export function withChange(kept: RememberedView, before: RememberedView, after: RememberedView): RememberedView {
  const merged = <T>(base: Readonly<Record<string, T>>, from: Readonly<Record<string, T>>, to: Readonly<Record<string, T>>): Record<string, T> => {
    const out = new Map(Object.entries(base));
    for (const key of new Set([...Object.keys(from), ...Object.keys(to)])) {
      if (from[key] === to[key]) {
        continue;
      }
      const value = to[key];
      if (value === undefined) {
        out.delete(key);
      } else {
        out.set(key, value);
      }
    }
    return Object.fromEntries(out);
  };
  return {
    visible: merged(kept.visible, before.visible, after.visible),
    opacity: merged(kept.opacity, before.opacity, after.opacity),
    variants: merged(kept.variants, before.variants, after.variants),
    comments: before.comments === after.comments ? kept.comments : after.comments,
    suggestions: before.suggestions === after.suggestions ? kept.suggestions : after.suggestions,
    solo: JSON.stringify(before.solo) === JSON.stringify(after.solo) ? kept.solo : after.solo,
    markers: JSON.stringify(before.markers) === JSON.stringify(after.markers) ? kept.markers : after.markers,
  };
}

/**
 * Keeps the view's state and the remembered view in step.
 *
 * @remarks
 * - The remembered view arrives at once from the browser's cache, or a moment later from the server, and changes when
 *   another tab or device keeps another one, or when the server refuses a change. The view follows it: the shell lays
 *   the changes this page has not written yet on top of it, so following it never undoes one of the person's.
 * - What this hook or {@link RememberedViewControl.lay} lays on is not a change of the person's; every other change of
 *   the view's state is, and only what it changed is kept, on top of the kept view, so changes made elsewhere since
 *   stay.
 * - While `holding` (a comment shows the map as it was), the kept view is not laid on, so it does not take the
 *   comment's view away.
 *
 * @param options - the kept view and its setter, the view's state now, how a view is laid on the map, and whether
 *   to hold off laying on
 * @returns how to lay on a view that is not the person's own
 */
export function useRememberedView(options: {
  readonly stored: RememberedView | null;
  readonly store: (view: RememberedView) => void;
  readonly current: RememberedView;
  readonly resolve: (view: RememberedView) => RememberedView;
  readonly set: (view: RememberedView) => void;
  readonly holding: boolean;
}): RememberedViewControl {
  const { stored, store, current, resolve, set, holding } = options;
  const text = JSON.stringify(current);
  const previous = useRef<string>(text);
  const expected = useRef<string | null>(null);

  const lay = useCallback(
    (view: RememberedView) => {
      const next = resolve(view);
      const nextText = JSON.stringify(next);
      if (nextText === previous.current) {
        return;
      }
      expected.current = nextText;
      set(next);
    },
    [resolve, set],
  );

  // Declared first, so a commit that brings a kept view does not count the state from before it as a change.
  useEffect(() => {
    if (text === previous.current) {
      return;
    }
    const before = JSON.parse(previous.current) as RememberedView;
    previous.current = text;
    const ours = expected.current === text;
    expected.current = null;
    if (ours) {
      return;
    }
    const kept = stored === null ? UNTOUCHED_VIEW : resolve(stored);
    const next = withChange(kept, before, JSON.parse(text) as RememberedView);
    if (stored === null || JSON.stringify(next) !== JSON.stringify(stored)) {
      store(next);
    }
    // Only a change of the view's state is a change; the kept view arriving is not one.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [text]);

  useEffect(() => {
    if (holding || stored === null) {
      return;
    }
    lay(stored);
  }, [stored, holding, lay]);

  return { lay };
}

/** What {@link useRememberedView} offers the view. */
export interface RememberedViewControl {
  /**
   * Lays a view on the map that is not a change of the person's, such as a comment's view or the person's own view
   * coming back; it is not kept.
   *
   * @param view - the view
   */
  readonly lay: (view: RememberedView) => void;
}
