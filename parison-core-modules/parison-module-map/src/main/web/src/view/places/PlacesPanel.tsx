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
 * The places panel: the named objects of the map as a list beside it, the map's twin in the page's structure for
 * people who cannot see or point at the canvas, and the way a writer finds a place.
 *
 * @remarks
 * Without a query it lists the named objects of visible layers that are in view, by layer, the layers with the
 * fewest named objects first, since those are usually the landmarks. A query searches the whole map on the server,
 * every object of every object layer, whatever is loaded here. Each entry leads with the name people read (a display
 * name, or the name made readable) and keeps the name as written beside it. Choosing one moves the map to it, close
 * enough to see it, rings it for a moment and selects it; the list and the focus stay where they were, so the next
 * candidate is one key away.
 *
 * @packageDocumentation
 */

import { useLanguage, useObjectSearch, useTheme } from "@parison/module-sdk";
import { Input } from "@parison/ui";
import { Search } from "lucide-react";
import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import type { WorldRect } from "../../render/geometry.ts";
import type { LayerJson } from "../../model/head.ts";
import { walkLayers } from "../../model/head.ts";
import type { MapObjectInfo } from "../../model/objects.ts";
import { displayNameOf } from "../../model/objects.ts";
import { messages } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { ObjectSelection } from "../../edit/objects/selection.ts";
import { isObjectTool } from "../../edit/objects/session.ts";
import { useEditingState } from "../../edit/useEditing.ts";
import { layerName } from "../inspector/describe.ts";
import { classIconOf } from "../inspector/classIcons.ts";
import { classLabelOf } from "../inspector/kinds.ts";
import { MapIcon } from "../layers/mapIcons.ts";
import { checkPlace, mergePlaces } from "./places.ts";
import type { LoadedPlaces, Place } from "./places.ts";
import { MAX_BUCKET_SIDE, objectArea, placementsOf } from "../canvas/regions.ts";

/**
 * The widest view, in object units, whose objects are surely all loaded: a layer loads at most
 * {@link MAX_BUCKET_SIDE} buckets of 512 units per side around the view's middle, one of them beyond each edge.
 */
const SURE_SIDE = (MAX_BUCKET_SIDE - 2) * 512;

/** How long a chosen place is checked against the view before the check gives up, in milliseconds. */
const CHECK_FOR = 10_000;

/** The most objects listed per class. */
const LIST_LIMIT = 200;

/** An object of the list with the layer it lies on. */
interface Entry {
  /** The layer. */
  readonly layer: LayerJson;
  /** The object. */
  readonly object: MapObjectInfo;
}

/** A group of the list: a class and its objects, from every layer. */
interface Group {
  /** The class as objects carry it; empty for objects without one. */
  readonly className: string;
  /** Its named objects, sorted by the name people read. */
  readonly named: readonly Entry[];
  /** How many unnamed shapes it has in view. */
  readonly unnamed: number;
}

/**
 * The places panel.
 *
 * @returns the panel
 */
export function PlacesPanel(): ReactElement {
  const t = messages.useT();
  const theme = useTheme();
  const { head, stage, geometry, content, shown, selection, select, kinds, setActiveLayer } = useMapView();
  const editing = useEditingState();
  const language = useLanguage();
  const [query, setQuery] = useState("");
  const [spoken, setSpoken] = useState("");
  const [area, setArea] = useState<WorldRect | null>(() => {
    const rect = stage.visibleRect();
    return rect === null ? null : objectArea(geometry, rect);
  });
  const version = useSyncExternalStore(content.subscribe, content.version, content.version);
  const objectLayers = useMemo(() => walkLayers(head.layers).map((entry) => entry.layer).filter((layer) => layer.kind === "objects"), [head.layers]);
  // Every object layer is searched, however many the map has; the hidden ones are left out here.
  const search = useObjectSearch({ part: "objects", query, limit: 100 });
  const placements = useMemo(() => placementsOf(head), [head]);
  // Found places the person chose and the view showed gone, by layer and id.
  const [gone, setGone] = useState<ReadonlySet<string>>(() => new Set());
  // A found place the view has not loaded, checked once the view has moved to it.
  const [pending, setPending] = useState<Place | null>(null);

  // What the view has: the loaded objects, and where every object is surely loaded, which is only while nothing loads,
  // for a view small enough, and for layers the view does not shift.
  const loadedView = useCallback((): LoadedPlaces => {
    const rect = content.isLoading() ? null : stage.visibleRect();
    const area = rect === null ? null : objectArea(geometry, rect);
    const sure = area !== null && area.width <= SURE_SIDE && area.height <= SURE_SIDE ? area : null;
    return {
      shown,
      objects: (layer) => content.objects(layer),
      loaded: (layer) => {
        const placement = placements.get(layer);
        const plain = placement !== undefined && placement.offsetX === 0 && placement.offsetY === 0 && placement.parallaxX === 1 && placement.parallaxY === 1;
        return plain ? sure : null;
      },
    };
  }, [content, stage, geometry, shown, placements]);

  // The list follows the view once the camera rests.
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | null = null;
    const stop = stage.subscribeCamera(() => {
      if (timer !== null) {
        clearTimeout(timer);
      }
      timer = setTimeout(() => {
        const rect = stage.visibleRect();
        setArea(rect === null ? null : objectArea(geometry, rect));
      }, 250);
    });
    return () => {
      stop();
      if (timer !== null) {
        clearTimeout(timer);
      }
    };
  }, [stage, geometry]);

  const searching = query.trim() !== "";
  const groups = useMemo((): Group[] => {
    void version;
    const byLayer = new Map(objectLayers.map((layer) => [layer.id, layer]));
    const named = new Map<string, Entry[]>();
    const unnamed = new Map<string, number>();
    if (searching) {
      // The server's answer, as the view knows each place now: moved, renamed, deleted or newly named.
      for (const place of mergePlaces(search.results, query, loadedView())) {
        const layer = byLayer.get(place.layer);
        if (layer === undefined || gone.has(`${place.layer}/${place.object.id}`)) {
          continue;
        }
        const key = place.object.type ?? "";
        named.set(key, [...(named.get(key) ?? []), { layer, object: place.object }]);
      }
    } else {
      for (const layer of objectLayers) {
        if (!shown.has(layer.id)) {
          continue;
        }
        for (const object of content.objects(layer.id).values()) {
          if (area !== null && !inside(object, area)) {
            continue;
          }
          const key = object.type ?? "";
          if (displayNameOf(object) === null) {
            unnamed.set(key, (unnamed.get(key) ?? 0) + 1);
          } else {
            named.set(key, [...(named.get(key) ?? []), { layer, object }]);
          }
        }
      }
    }
    return [...new Set([...named.keys(), ...unnamed.keys()])]
      .map((className) => ({ className, named: sortByName(named.get(className) ?? []), unnamed: unnamed.get(className) ?? 0 }))
      .sort(
        (a, b) =>
          // Classes with places to show first, objects without a class last, the rest by the name people read.
          (a.named.length === 0 ? 1 : 0) - (b.named.length === 0 ? 1 : 0) ||
          (a.className === "" ? 1 : 0) - (b.className === "" ? 1 : 0) ||
          classLabelOf(kinds, a.className, language).localeCompare(classLabelOf(kinds, b.className, language)),
      );
  }, [objectLayers, shown, content, area, version, searching, search.results, query, loadedView, gone, kinds, language]);

  const choose = useCallback(
    (layerId: string, object: MapObjectInfo): void => {
      const middle = stage.cellAt({ x: stage.viewSize.width / 2, y: stage.viewSize.height / 2 });
      // For those who edit, the place is selected for editing too, on its layer, so Delete and the bar act on it; the
      // view's selection comes last and from the list, so the panel stays where it is.
      if (editing.enabled) {
        setActiveLayer(layerId);
        if (!isObjectTool(editing.tool)) {
          editing.setTool("objects");
        }
        editing.objects.select(ObjectSelection.of([{ layerId, id: object.id }]), true);
      }
      select({ kind: "object", layerId, id: object.id, cell: middle, source: "list" });
    },
    [stage, select, editing, setActiveLayer],
  );

  // A chosen place the view had not loaded is checked once the view has it: chosen when it is there, said to be gone
  // when the view has loaded everything there and it is missing.
  useEffect(() => {
    if (pending === null) {
      return undefined;
    }
    const check = (): void => {
      const outcome = checkPlace(pending, loadedView(), content.isLoading());
      if (outcome === "unsure") {
        return;
      }
      setPending(null);
      const live = content.objects(pending.layer).get(pending.object.id);
      if (outcome === "here" && live !== undefined) {
        choose(pending.layer, live);
        return;
      }
      setGone((current) => new Set(current).add(`${pending.layer}/${pending.object.id}`));
      setSpoken(t("objects.gone", { name: displayNameOf(pending.object) ?? pending.object.id }));
    };
    const timer = setInterval(check, 250);
    const giveUp = setTimeout(() => setPending(null), CHECK_FOR);
    return () => {
      clearInterval(timer);
      clearTimeout(giveUp);
    };
  }, [pending, loadedView, content, choose, t]);

  const go = (layerId: string, object: MapObjectInfo): void => {
    stage.showObject(object, theme.reducedMotion);
    setSpoken(t("objects.shown", { name: displayNameOf(object) ?? object.id }));
    if (content.objects(layerId).get(object.id) === object) {
      setPending(null);
      choose(layerId, object);
    } else {
      setPending({ layer: layerId, object });
    }
  };

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="border-b border-border/70 px-3 py-2">
        <div role="search" className="relative">
          <Search aria-hidden className="pointer-events-none absolute start-2.5 top-1/2 size-4 -translate-y-1/2 text-text-secondary" />
          <Input value={query} onChange={(event) => setQuery(event.target.value)} placeholder={t("objects.search")} aria-label={t("objects.search")} className="h-8 ps-8" />
        </div>
      </div>
      <div className="relative min-h-0 flex-1 overflow-y-auto px-1 py-2">
        <h2 className="px-2 pb-1 text-caption text-text-secondary">{searching ? t("objects.matches") : t("objects.inView")}</h2>
        {searching && search.status === "loading" && search.results.length === 0 ? (
          <p className="px-2 py-1 text-ui text-text-secondary">{t("objects.searching")}</p>
        ) : searching && search.status === "failed" ? (
          <p className="px-2 py-1 text-ui text-text-secondary">{t("objects.searchFailed")}</p>
        ) : groups.length === 0 ? (
          <p className="px-2 py-1 text-ui text-text-secondary">{searching ? t("objects.noMatch", { query: query.trim() }) : t("objects.none")}</p>
        ) : (
          groups.map(({ className, named, unnamed }) => {
            const label = className === "" ? t("objects.noClass") : classLabelOf(kinds, className, language);
            const icon = classIconOf(kinds, className);
            const layersOfGroup = new Set(named.map((entry) => entry.layer.id));
            return (
            <section key={className === "" ? "\u0000" : className} aria-label={label} className="pb-2">
              <h3 className="flex items-center justify-between gap-2 px-2 py-1 text-caption font-medium text-foreground">
                <span className="flex min-w-0 items-center gap-1.5">
                  {icon === null ? null : <MapIcon name={icon} className="size-3.5 shrink-0 text-text-secondary" />}
                  <span className="min-w-0 truncate">{label}</span>
                </span>
                <span className="figures shrink-0 text-text-secondary">{named.length}</span>
              </h3>
              <ul>
                {named.slice(0, LIST_LIMIT).map(({ layer, object }) => {
                  const current = selection?.kind === "object" && selection.layerId === layer.id && selection.id === object.id;
                  // A search also finds unnamed shapes by their class; they read by their kind of shape.
                  const readable = displayNameOf(object) ?? t("inspector.unnamedObject", { shape: t(`inspector.shapes.${object.gid !== 0 ? "tile" : object.shape}`) });
                  return (
                    <li key={`${layer.id}/${object.id}`}>
                      <button
                        type="button"
                        aria-current={current ? "true" : undefined}
                        onClick={() => go(layer.id, object)}
                        className="flex w-full min-w-0 flex-col items-start rounded-[7px] px-2 py-1 text-start outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring aria-[current=true]:bg-glass-selected"
                      >
                        <span className="flex w-full min-w-0 items-baseline gap-2">
                          <span className="min-w-0 truncate text-ui text-foreground">{readable}</span>
                          {/* The layer is named only where the class's places lie on several layers. */}
                          {layersOfGroup.size > 1 ? <span className="ms-auto shrink-0 text-caption text-text-secondary">{layerName(t, layer)}</span> : null}
                        </span>
                        {object.name !== undefined && object.name !== readable ? (
                          <span className="figures max-w-full truncate text-caption text-text-secondary">{object.name}</span>
                        ) : null}
                      </button>
                    </li>
                  );
                })}
              </ul>
              {named.length > LIST_LIMIT ? <p className="px-2 text-caption text-text-secondary">{t("objects.more", { count: named.length - LIST_LIMIT })}</p> : null}
              {unnamed > 0 ? <p className="px-2 text-caption text-text-secondary">{t("objects.unnamed", { count: unnamed })}</p> : null}
            </section>
            );
          })
        )}
        {searching && search.truncated ? <p className="px-2 pt-1 text-caption text-text-secondary">{t("objects.truncated")}</p> : null}
        {searching && search.skipped > 0 ? <p className="px-2 pt-1 text-caption text-text-secondary">{t("objects.skipped", { count: search.skipped })}</p> : null}
        <p className="px-2 pt-1 text-caption text-text-secondary">{t("objects.hiddenLayer")}</p>
      </div>
      <div aria-live="polite" className="sr-only">
        {spoken}
      </div>
    </div>
  );
}

/**
 * Sorts entries by the name people read.
 *
 * @param objects - the entries
 * @returns them sorted
 */
function sortByName(objects: readonly Entry[]): Entry[] {
  return [...objects].sort((a, b) => (displayNameOf(a.object) ?? "").localeCompare(displayNameOf(b.object) ?? ""));
}

/**
 * Tells whether an object's anchor lies in an area of object units.
 *
 * @param object - the object
 * @param area - the area
 * @returns `true` when it does
 */
function inside(object: MapObjectInfo, area: WorldRect): boolean {
  return object.x >= area.x && object.y >= area.y && object.x <= area.x + area.width && object.y <= area.y + area.height;
}
