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
 * The overlays other modules contribute (`core.map/overlays@1`): switched on and off per person, their data gathered in
 * the contributor's scope, drawn through the stage's painter, and switched off with a note when they fail.
 *
 * @remarks
 * Each overlay that is on loads its code once, then renders a hidden component in the contributor's scope that runs
 * its `useData` hook and hands the data over. The overlay joins the stage under `ext:<key>` and draws the data the
 * hook returned last; new data redraws the image tiles its `changed` names. A throw anywhere, in the load, the hook,
 * a draw call or `changed`, switches the overlay off for the session and is reported against its module.
 *
 * @packageDocumentation
 */

import { ContributionOutlet, useContributionT, usePreference, useReportContributionFailure, useSlot } from "@parison/module-sdk";
import type { ResolvedContribution } from "@parison/module-sdk";
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { ComponentType, ReactElement } from "react";

import type { MapInfo, MapOverlayContribution, MapOverlayGroup, MapOverlayImplementation, WorldPoint } from "../api.ts";
import { preferences } from "../preferences.ts";
import type { MapStage } from "../view/canvas/stage.ts";
import { Failed, loadOnce } from "./loaded.tsx";

/** A contributed overlay as the overlay menu lists it. */
export interface ContributedOverlay {
  /** The contribution's key, `<module>:<id>`. */
  readonly key: string;
  /** The contributing module's id. */
  readonly moduleId: string;
  /** The contributing module's name. */
  readonly module: string;
  /** The overlay's name, translated. */
  readonly title: string;
  /** Where it is listed. */
  readonly group: MapOverlayGroup;
  /** Whether it is on. */
  readonly on: boolean;
  /** Whether it failed and was switched off for the session. */
  readonly failed: boolean;
}

/** The contributed overlays of a view. */
export interface ContributedOverlays {
  /** The overlays, in the slot's order. */
  readonly list: readonly ContributedOverlay[];
  /**
   * Switches an overlay on or off for the person.
   *
   * @param key - the overlay
   * @param on - whether it is on
   */
  readonly setOn: (key: string, on: boolean) => void;
  /**
   * Returns the words of what the overlays show at a point, the topmost overlay first.
   *
   * @param world - the point in world pixels
   * @returns the words
   */
  readonly wordsAt: (world: WorldPoint) => readonly string[];
  /**
   * Tells whether every overlay that is on has handed over data, so that a frame drawn now shows it; another function
   * whenever another overlay is on.
   *
   * @returns `false` while the code or the first data of one is on its way
   */
  readonly reported: () => boolean;
  /** The hidden components that gather the overlays' data; render them once inside the view. */
  readonly sources: ReactElement;
}

/** What {@link useContributedOverlays} needs. */
export interface OverlayHostOptions {
  /** The stage the overlays draw on. */
  readonly stage: MapStage;
  /**
   * Returns the map as a module sees it.
   *
   * @param moduleId - the contributing module
   * @returns the map
   */
  readonly infoOf: (moduleId: string) => MapInfo;
  /** The overlay keys to show, all of them on, instead of the person's switches; for embedded stages. */
  readonly only?: readonly string[];
  /**
   * Says that an overlay failed and was switched off.
   *
   * @param title - the overlay's name
   */
  readonly onFailed?: (title: string) => void;
}

/** What one overlay that is on keeps between renders. */
interface Runtime {
  /** The overlay's code. */
  readonly implementation: MapOverlayImplementation<unknown>;
  /** The data drawn now; `undefined` before the first report. */
  data: unknown;
  /** Whether data has been reported. */
  reported: boolean;
  /** Removes the overlay from the stage, once it is on it. */
  remove: (() => void) | null;
  /** Tells the stage which image tiles to draw again. */
  invalidate: ((tiles: readonly { readonly chunkX: number; readonly chunkY: number }[] | "all") => void) | null;
}

/** What a data source receives. */
interface SourceProps {
  /** The map. */
  readonly map: MapInfo;
  /**
   * Takes the data.
   *
   * @param data - what `useData` returned
   */
  readonly report: (data: unknown) => void;
}

/** The data source components, by implementation, so the same hooks run on every render. */
const sources = new WeakMap<object, () => Promise<ComponentType<SourceProps>>>();

/**
 * Returns the loader of the hidden component that runs an overlay's `useData`.
 *
 * @param implementation - the overlay's code
 * @returns the loader, the same function for the same code
 */
function sourceLoader(implementation: MapOverlayImplementation<unknown>): () => Promise<ComponentType<SourceProps>> {
  let known = sources.get(implementation);
  if (known === undefined) {
    const Source = ({ map, report }: SourceProps): null => {
      const data = implementation.useData(map);
      useLayoutEffect(() => report(data), [report, data]);
      return null;
    };
    const loader = (): Promise<ComponentType<SourceProps>> => Promise.resolve(Source);
    sources.set(implementation, loader);
    known = loader;
  }
  return known;
}

/** No overlay keys. */
const NONE: readonly string[] = Object.freeze([]);

/**
 * Hosts the contributed overlays of a stage.
 *
 * @param options - the stage, the map as modules see it, and which overlays to show
 * @returns the overlays, their switches, their words and their data sources
 */
export function useContributedOverlays(options: OverlayHostOptions): ContributedOverlays {
  const { stage, infoOf, only, onFailed } = options;
  const contributorT = useContributionT();
  const reportFailure = useReportContributionFailure();
  const contributions = useSlot("core.map/overlays@1");
  const [switches, setSwitches] = usePreference(preferences.overlays);
  const [implementations, setImplementations] = useState<ReadonlyMap<string, MapOverlayImplementation<unknown>>>(new Map());
  const [failed, setFailed] = useState<ReadonlySet<string>>(new Set());
  const runtimes = useRef(new Map<string, Runtime>());
  const onlyKey = (only ?? NONE).join("\u0000");

  const isOn = useCallback(
    (contribution: ResolvedContribution<MapOverlayContribution>): boolean => {
      if (only !== undefined) {
        return onlyKey.split("\u0000").includes(contribution.key);
      }
      return switches[contribution.key] ?? contribution.value.initiallyOn === true;
    },
    // The joined keys stand for `only`, which may be a new array on every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [onlyKey, switches],
  );

  // The latest of what failure handling needs, so the stage's callbacks stay the same functions.
  const latest = useRef({ contributions, contributorT, reportFailure, onFailed });
  useEffect(() => {
    latest.current = { contributions, contributorT, reportFailure, onFailed };
  });

  const fail = useCallback((key: string, error: unknown, report: boolean) => {
    const now = latest.current;
    const contribution = now.contributions.find((each) => each.key === key);
    const runtime = runtimes.current.get(key);
    runtime?.remove?.();
    runtimes.current.delete(key);
    setFailed((current) => (current.has(key) ? current : new Set([...current, key])));
    if (contribution !== undefined) {
      if (report) {
        now.reportFailure(contribution, error);
      }
      now.onFailed?.(now.contributorT(contribution, contribution.value.title));
    }
  }, []);

  const active = useMemo(() => contributions.filter((contribution) => isOn(contribution) && !failed.has(contribution.key)), [contributions, isOn, failed]);
  const activeKeys = active.map((contribution) => contribution.key).join("\u0000");

  // Loads the code of the overlays that are on.
  useEffect(() => {
    let live = true;
    for (const contribution of active) {
      if (implementations.has(contribution.key)) {
        continue;
      }
      loadOnce(contribution.value, contribution.value.load).then(
        (implementation) => {
          if (!live) {
            return;
          }
          if (typeof implementation !== "object" || implementation === null || typeof implementation.useData !== "function") {
            fail(contribution.key, new Error(`The overlay ${contribution.key} loaded no implementation with useData`), true);
            return;
          }
          setImplementations((current) => new Map(current).set(contribution.key, implementation));
        },
        (error: unknown) => {
          if (live) {
            fail(contribution.key, error, true);
          }
        },
      );
    }
    return () => {
      live = false;
    };
    // The keys name the overlays that are on; `active` is a new array whenever the slot or the switches change.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activeKeys, implementations, fail]);

  // Overlays switched off leave the stage.
  useEffect(() => {
    const wanted = new Set(activeKeys === "" ? [] : activeKeys.split("\u0000"));
    for (const [key, runtime] of runtimes.current) {
      if (!wanted.has(key)) {
        runtime.remove?.();
        runtimes.current.delete(key);
      }
    }
  }, [activeKeys]);
  useEffect(() => {
    const all = runtimes.current;
    return () => {
      for (const runtime of all.values()) {
        runtime.remove?.();
      }
      all.clear();
    };
  }, [stage]);

  // One reporter per overlay, the same function while it stays, so its source does not report again on every render.
  const reporters = useMemo(() => {
    const made = new Map<string, (data: unknown) => void>();
    for (const key of activeKeys === "" ? [] : activeKeys.split("\u0000")) {
      made.set(key, (data: unknown) => {
        const implementation = implementations.get(key);
        if (implementation === undefined) {
          return;
        }
        let runtime = runtimes.current.get(key);
        if (runtime === undefined || runtime.implementation !== implementation) {
          runtime?.remove?.();
          runtime = { implementation, data, reported: true, remove: null, invalidate: null };
          runtimes.current.set(key, runtime);
          const own = runtime;
          own.remove = stage.setOverlay({
            id: `ext:${key}`,
            ...(implementation.drawChunk === undefined ? {} : { drawChunk: (painter, chunk) => implementation.drawChunk?.(painter, chunk, own.data) }),
            ...(implementation.drawLive === undefined ? {} : { drawLive: (painter, view, time) => implementation.drawLive?.(painter, view, own.data, time) }),
            subscribe: (changed) => {
              own.invalidate = changed;
              return () => {
                own.invalidate = null;
              };
            },
            onError: (error) => fail(key, error, true),
          });
          return;
        }
        if (Object.is(runtime.data, data)) {
          return;
        }
        const before = runtime.data;
        runtime.data = data;
        let tiles: readonly { readonly chunkX: number; readonly chunkY: number }[] | "all";
        try {
          tiles = implementation.changed?.(before, data) ?? "all";
        } catch (error) {
          fail(key, error, true);
          return;
        }
        runtime.invalidate?.(tiles === "all" ? "all" : tiles.map((tile) => ({ chunkX: tile.chunkX, chunkY: tile.chunkY })));
      });
    }
    return made;
  }, [activeKeys, implementations, stage, fail]);

  const sourceElements = (
    <div hidden>
      {active.map((contribution) => {
        const implementation = implementations.get(contribution.key);
        const report = reporters.get(contribution.key);
        if (implementation === undefined || report === undefined) {
          return null;
        }
        return (
          <ContributionOutlet
            key={contribution.key}
            contribution={contribution}
            load={sourceLoader(implementation)}
            props={{ map: infoOf(contribution.module.id), report }}
            fallback={<Failed onFail={() => fail(contribution.key, null, false)} />}
          />
        );
      })}
    </div>
  );

  const list = useMemo<ContributedOverlay[]>(
    () =>
      contributions.map((contribution) => ({
        key: contribution.key,
        moduleId: contribution.module.id,
        module: contribution.module.displayName,
        title: contributorT(contribution, contribution.value.title),
        group: contribution.value.group ?? "gameplay",
        on: isOn(contribution) && !failed.has(contribution.key),
        failed: failed.has(contribution.key),
      })),
    [contributions, contributorT, isOn, failed],
  );

  const setOn = useCallback(
    (key: string, on: boolean) => {
      setSwitches({ ...switches, [key]: on });
    },
    [switches, setSwitches],
  );

  const wordsAt = useCallback(
    (world: WorldPoint): readonly string[] => {
      const words: string[] = [];
      let drawn: ReturnType<MapStage["overlayWordsAt"]> | null = null;
      for (const [key, runtime] of [...runtimes.current].reverse()) {
        if (!runtime.reported) {
          continue;
        }
        const hit = runtime.implementation.hit;
        if (hit === undefined) {
          drawn ??= stage.overlayWordsAt(world);
          words.push(...drawn.filter((entry) => entry.overlayId === `ext:${key}`).map((entry) => entry.description));
          continue;
        }
        try {
          const item = hit.call(runtime.implementation, world, runtime.data);
          if (item !== null && item !== undefined && typeof item.label === "string" && item.label.trim() !== "") {
            words.push(item.description === undefined || item.description.trim() === "" ? item.label : `${item.label}: ${item.description}`);
          }
        } catch (error) {
          // Words are asked for while rendering; the switch-off waits until the render is done.
          queueMicrotask(() => fail(key, error, true));
        }
      }
      return [...new Set(words)];
    },
    [stage, fail],
  );

  const reported = useCallback(() => activeKeys === "" || activeKeys.split("\u0000").every((key) => runtimes.current.get(key)?.reported === true), [activeKeys]);

  return { list, setOn, wordsAt, reported, sources: sourceElements };
}
