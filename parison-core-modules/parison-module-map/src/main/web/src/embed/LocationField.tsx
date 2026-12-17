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
 * The field that picks a location (`core.map/location-field@1`), for other modules' forms and for location properties
 * in the map's own inspector.
 *
 * @remarks
 * Closed, the field names the place on a line of its own, its class and map below, with "Show on map", "Change" and
 * a way to clear it as icon buttons beside the value, and how many documents use the place. "Change" opens a dialog:
 * a search list beside a stage of the map. The list leads with the places a person picks - the other maps that are
 * the inside of a building here, then buildings, doors and rooms, by class or, without a class, by what their names
 * tell - and keeps machinery such as zones, collisions and lights behind a switch; it is walked with the arrow keys
 * and chosen with Enter. The stage shows the listed places, near ones as one counted mark, and a click on a building
 * chooses it. When the dialog closes, the focus goes back to the field's button. The value is a {@link LocationRef};
 * the field reads names from the map's object buckets and never opens the map for editing. A home inside a building
 * is a place on the building's inside map, reached through the list's interiors.
 *
 * @packageDocumentation
 */

import { openDocument, useLanguage, useProjectWork, useReferenceUses } from "@parison/module-sdk";
import { Button, Dialog, IconButton, Input, Select } from "@parison/ui";
import { ArrowLeft, ChevronRight, Eye, MapPin, MapPinned, Pencil, Search, Square, SquareCheck, X } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import type { KeyboardEvent as ReactKeyboardEvent, ReactElement } from "react";

import type { LocationFieldProps, LocationRef, MapPainter, MapStageCamera, StagePick, WorldRect } from "../api.ts";
import { MODULE_ID } from "../documents.ts";
import { messages } from "../messages.ts";
import { classIconOf } from "../view/inspector/classIcons.ts";
import { classLabelOf, useObjectKinds } from "../view/inspector/kinds.ts";
import { iconPaths, MapIcon } from "../view/layers/mapIcons.ts";
import { MapStageEmbed } from "./MapStageEmbed.tsx";
import { familyOfWords, nameWords, wordsLike } from "./placeRank.ts";
import type { PlaceFamily } from "./placeRank.ts";
import { useMapPlaces } from "./places.ts";
import type { MapPlace } from "./places.ts";

/** The reference kind locations are indexed under. */
const LOCATION_KIND = "core.map/location";

/**
 * Tells whether a value is a location reference.
 *
 * @param value - the value
 * @returns whether it has a map document id and an object id
 */
function isLocation(value: LocationRef | null | undefined): value is LocationRef {
  return typeof value === "object" && value !== null && typeof value.map?.document === "string" && value.map.document !== "" && typeof value.object === "string" && value.object !== "";
}

/**
 * The field that picks a location.
 *
 * @param props - the value, its change, the label, the accepted kinds and maps, the maps near the field's subject,
 *   whether it can be changed, and for the map's own inspector whether its label is shown by the row around it (`bare`)
 *   and the map the dialog opens on after the near ones while nothing is chosen (`startMap`), the map being edited
 * @returns the field
 */
export function LocationField(props: LocationFieldProps & { readonly bare?: boolean; readonly startMap?: string }): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const kinds = useObjectKinds();
  const labelId = useId();
  const value = isLocation(props.value) ? props.value : null;
  const [open, setOpen] = useState(false);
  const places = useMapPlaces(value?.map.document ?? null, kinds, undefined);
  const place = value === null ? undefined : places.places.find((candidate) => candidate.id === value.object);
  const work = useProjectWork();
  const mapName = value === null ? "" : (work.documents.find((summary) => summary.id === value.map.document)?.name ?? (places.status === "ready" ? places.name : ""));
  const uses = useReferenceUses(LOCATION_KIND, value === null ? "" : `${value.map.document}#${value.object}`);
  const usedBy = uses.status === "ready" ? uses.documents.length : 0;
  const disabled = props.disabled === true;

  const action = useRef<HTMLButtonElement | null>(null);
  // The dialog leaves the page when it closes, so the focus is put back on the field's button here, once the button
  // for the new value is there: "Change" replaces "Choose a place" after the first choice.
  const wasOpen = useRef(false);
  // A first choice may arrive after the dialog closed, as from a store that saves first: "Change" then replaces the
  // focused "Choose a place", and the focus, left on nothing, moves to it. Only a choice waits so: after a cancel, a
  // value set elsewhere later takes no focus.
  const refocus = useRef(false);
  // Whether the dialog closed with a first choice, the field being empty when it was made.
  const chose = useRef(false);
  // Clear takes its own button away with the value: the focus moves to "Choose a place" once it is there.
  const cleared = useRef(false);
  useEffect(() => {
    if (open) {
      wasOpen.current = true;
      return undefined;
    }
    if (!wasOpen.current) {
      return undefined;
    }
    wasOpen.current = false;
    refocus.current = chose.current;
    chose.current = false;
    action.current?.focus();
    const timer = setTimeout(() => action.current?.focus(), 0);
    return () => clearTimeout(timer);
  }, [open]);
  const empty = value === null;
  useEffect(() => {
    if (cleared.current && empty) {
      cleared.current = false;
      action.current?.focus();
      return;
    }
    if (!refocus.current) {
      return;
    }
    const active = document.activeElement;
    if (active === null || active === document.body || active === action.current) {
      action.current?.focus();
    }
    if (!empty) {
      refocus.current = false;
    }
  }, [empty]);
  const placeName = place === undefined ? "" : place.name === "" ? t("extend.location.unnamed") : place.name;
  const className = place?.object.type ?? "";
  const classWord = className === "" ? null : classLabelOf(kinds, className, language);
  const icon = classIconOf(kinds, className) ?? "map-pin";

  let words: ReactElement;
  if (value === null) {
    words = <span className="min-w-0 truncate text-text-secondary">{t("extend.location.none")}</span>;
  } else if (places.status === "loading") {
    words = <span className="min-w-0 truncate text-text-secondary">{t("extend.stage.loading")}</span>;
  } else if (place === undefined) {
    words = (
      <span className="flex min-w-0 items-center gap-1.5">
        <MapPin aria-hidden className="size-4 shrink-0 text-text-secondary" />
        {places.others.has(value.object) ? <span className="min-w-0 text-foreground">{t("extend.location.noPlace")}</span> : <span className="min-w-0 truncate text-foreground">{t("extend.location.gone")}</span>}
      </span>
    );
  } else {
    const caption = [classWord, mapName === "" ? null : mapName].filter((part) => part !== null).join(" · ");
    // The place on a line of its own, its class and map below: the name is what the person needs and never gives way.
    words = (
      <span className="flex min-w-0 flex-col" title={mapName === "" ? placeName : t("extend.location.place", { place: placeName, map: mapName })}>
        <span className="flex min-w-0 items-center gap-1.5">
          <MapIcon name={icon} className="size-4 shrink-0 text-text-secondary" />
          <span className="min-w-0 truncate text-foreground">{placeName}</span>
        </span>
        {caption === "" ? null : <span className="min-w-0 truncate ps-[1.375rem] text-caption text-text-secondary">{caption}</span>}
      </span>
    );
  }

  return (
    <div role="group" aria-labelledby={labelId} className="flex min-w-0 flex-1 flex-col gap-1" data-location-field="">
      <span id={labelId} className={props.bare === true ? "sr-only" : "text-ui text-text-secondary"}>
        {props.label}
      </span>
      <div className="flex min-w-0 items-start gap-1">
        <div className="flex min-h-9 min-w-0 flex-1 items-center rounded-[8px] border border-border bg-background px-2 py-1 text-ui">{words}</div>
        {value === null ? (
          <Button ref={action} type="button" variant="tertiary" size="sm" className="h-9 shrink-0 px-2" disabled={disabled} onClick={() => setOpen(true)}>
            {t("extend.location.choose")}
          </Button>
        ) : (
          <span className="flex shrink-0 items-center gap-0.5 pt-1">
            {place === undefined ? null : (
              <IconButton
                label={t("extend.location.show")}
                icon={<MapPinned />}
                tooltip
                className="size-7"
                onClick={() => openDocument(place.map, { intent: { object: place.id, layer: place.layer, x: String(place.object.x), y: String(place.object.y) } })}
              />
            )}
            <IconButton ref={action} label={t("extend.location.change")} icon={<Pencil />} tooltip className="size-7" disabled={disabled} onClick={() => setOpen(true)} />
            {disabled ? null : <IconButton label={t("extend.location.clearLabel", { label: props.label })} icon={<X />} tooltip className="size-7" onClick={() => {
              cleared.current = true;
              props.onChange(null);
            }} />}
          </span>
        )}
      </div>
      {usedBy > 0 ? <span className="text-caption text-text-secondary">{t("extend.location.usedIn", { count: usedBy })}</span> : null}
      {open ? (
        <LocationDialog
          label={props.label}
          value={value}
          {...(props.accepts === undefined ? {} : { accepts: props.accepts })}
          {...(props.maps === undefined ? {} : { maps: props.maps })}
          {...(props.nearMaps === undefined ? {} : { nearMaps: props.nearMaps })}
          {...(props.startMap === undefined ? {} : { startMap: props.startMap })}
          returnFocus={() => action.current}
          onClose={() => setOpen(false)}
          onChoose={(next) => {
            // Only a first choice replaces the button; a later one keeps "Change", which the close focuses.
            chose.current = value === null;
            setOpen(false);
            props.onChange(next);
          }}
        />
      ) : null}
    </div>
  );
}

/** The most options the list puts in the page at once; a search narrows the rest. */
const LIST_CAP = 300;
/** The side of a cluster's cell on the stage, in screen pixels: places closer than this are drawn as one mark. */
const CLUSTER_CELL = 40;
/** The stage's height in CSS pixels. */
const STAGE_HEIGHT = 360;
/** The prefix of an interior map's key in the list; no object id starts with a NUL. */
const INTERIOR = "\u0000map:";
/** The icon of each family of places without a class. */
const FAMILY_ICONS: Readonly<Record<PlaceFamily, string>> = { building: "house", door: "door-open", room: "house", outdoor: "flag" };

/** The browser storage key of the map a place was last picked on. */
const LAST_PICKED_KEY = "parison.map.lastPickedMap";

/**
 * Reads the map a place was last picked on, in any field of this browser.
 *
 * @returns the map's document id, or `null` when none is known or the storage cannot be read
 */
function lastPickedMap(): string | null {
  try {
    return globalThis.localStorage?.getItem(LAST_PICKED_KEY) ?? null;
  } catch {
    return null;
  }
}

/**
 * Remembers the map a place was just picked on, so the next field with nothing nearer opens there: the cast's fifth
 * home starts on the same village as the fourth.
 *
 * @param map - the map's document id
 */
function rememberPickedMap(map: string): void {
  try {
    globalThis.localStorage?.setItem(LAST_PICKED_KEY, map);
  } catch {
    // A browser that keeps nothing opens the next field on the first map; nothing else depends on it.
  }
}

/**
 * Chooses the map the place picker opens on: the first candidate the project has, else its first map.
 *
 * @remarks
 * The field passes its candidates most relevant first: the map of its value, the maps near its subject (a character's
 * home, the stop before), the map being edited, and the map a place was last picked on. Map ids are unique across
 * projects, so a candidate from another project is simply not found.
 *
 * @example
 * ```ts
 * openingMap([undefined, "home-map", null], [{ id: "berg" }, { id: "home-map" }]); // "home-map"
 * openingMap([], [{ id: "berg" }]);                                                // "berg"
 * ```
 *
 * @param candidates - the candidates, most relevant first; `null` and `undefined` are skipped
 * @param maps - the maps the field may show, in the order the picker lists them
 * @returns the map's id, or `null` when there is no map
 */
export function openingMap(candidates: readonly (string | null | undefined)[], maps: readonly { readonly id: string }[]): string | null {
  for (const candidate of candidates) {
    if (candidate !== null && candidate !== undefined && maps.some((map) => map.id === candidate)) {
      return candidate;
    }
  }
  return maps[0]?.id ?? null;
}

/** A group of the list: a class, a family of places without a class, or the places without a class. */
interface PlaceGroup {
  /** The key: `c:` and the class, `f:` and the family, or empty for the places without a class. */
  readonly key: string;
  /** The name people read. */
  readonly label: string;
  /** The icon's name. */
  readonly icon: string;
  /** Its order: places first, then other classes, then machinery, the places without a class last. */
  readonly tier: number;
  /** Its places, by name. */
  readonly places: readonly MapPlace[];
}

/** Another map of the project that is the inside of a building: a step into its places. */
interface InteriorMap {
  /** The map document's id. */
  readonly id: string;
  /** The map's name. */
  readonly name: string;
  /** The name of the place on the shown map it is the inside of, or `null` when only its name says it is inside. */
  readonly of: string | null;
}

/**
 * Returns the group a place is listed in.
 *
 * @param place - the place
 * @returns the group's key and order
 */
function groupOf(place: MapPlace): { readonly key: string; readonly tier: number } {
  const className = place.object.type ?? "";
  if (className !== "") {
    return { key: `c:${className}`, tier: place.rank === "place" ? 1 : place.rank === "other" ? 2 : 3 };
  }
  return place.family === null ? { key: "", tier: 4 } : { key: `f:${place.family}`, tier: 1 };
}

/**
 * The dialog that finds a place: a map, a search list of its places with buildings and doors first, and a stage that
 * shows them.
 *
 * @remarks
 * The list leads with the other maps that are the inside of a building on this one, then the places, grouped by class
 * or, without a class, by what their names tell (buildings, doors, rooms, places outdoors). Classes that name neither
 * follow, the objects without a class are folded, and machinery - zones, collisions, lights, decoration - waits behind
 * a switch, also offered when a search finds only such objects. The list puts at most a few hundred rows in the page;
 * a search narrows the rest. The stage leaves machinery layers out, draws the listed places, near ones as one counted
 * mark that zooms in on a click, and marks the place under the pointer and the chosen one.
 *
 * @param props - the field's label, value, accepted kinds and maps, the maps to open on while nothing is chosen, where
 *   the focus goes when the dialog closes, and what closing and choosing do
 * @returns the dialog
 */
function LocationDialog(props: {
  readonly label: string;
  readonly returnFocus: () => HTMLElement | null;
  readonly value: LocationRef | null;
  readonly accepts?: readonly string[];
  readonly maps?: readonly string[];
  readonly nearMaps?: readonly string[];
  readonly startMap?: string;
  readonly onClose: () => void;
  readonly onChoose: (value: LocationRef) => void;
}): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const kinds = useObjectKinds();
  const work = useProjectWork();
  const listId = useId();
  const mapFieldId = useId();
  const searchId = useId();
  const allMaps = useMemo(
    () =>
      work.documents
        .filter((summary) => summary.module === MODULE_ID && summary.type === "map" && (props.maps === undefined || props.maps.includes(summary.id)))
        .map((summary) => ({ id: summary.id, name: summary.name, location: summary.location ?? "" }))
        .sort((a, b) => a.name.localeCompare(b.name, language, { numeric: true })),
    [work.documents, props.maps, language],
  );
  // The map the person switched to; until then the dialog shows the most relevant map the project has. The last pick
  // is read once, when the dialog opens.
  const [mapId, setMapId] = useState<string | null>(null);
  const [lastPicked] = useState(lastPickedMap);
  const valueMap = props.value?.map.document;
  const nearMaps = props.nearMaps;
  const startMap = props.startMap;
  const opening = useMemo(() => openingMap([valueMap, ...(nearMaps ?? []), startMap, lastPicked], allMaps), [valueMap, nearMaps, startMap, lastPicked, allMaps]);
  const shownMap = mapId !== null && allMaps.some((map) => map.id === mapId) ? mapId : opening;
  const [cameFrom, setCameFrom] = useState<{ readonly id: string; readonly name: string } | null>(null);
  const places = useMapPlaces(shownMap, kinds, props.accepts);
  const [query, setQuery] = useState("");
  const [technical, setTechnical] = useState(false);
  const [unfolded, setUnfolded] = useState(false);
  const current = props.value?.object ?? null;
  const [active, setActive] = useState<string | null>(current);
  const [hovered, setHovered] = useState<string | null>(null);
  const wanted = query.trim().toLowerCase();
  const searching = wanted !== "";

  // The words a search also finds a place by: its class and its family as people read them.
  const familyLabels = useMemo(
    (): Readonly<Record<PlaceFamily, string>> => ({
      building: t("extend.location.family.building"),
      door: t("extend.location.family.door"),
      room: t("extend.location.family.room"),
      outdoor: t("extend.location.family.outdoor"),
    }),
    [t],
  );
  const classLabels = useMemo(() => {
    const labels = new Map<string, string>();
    for (const place of places.places) {
      const className = place.object.type ?? "";
      if (className !== "" && !labels.has(className)) {
        labels.set(className, classLabelOf(kinds, className, language));
      }
    }
    return labels;
  }, [places.places, kinds, language]);
  const matching = useMemo(() => {
    if (!searching) {
      return places.places;
    }
    const families = new Map(Object.entries(familyLabels).map(([family, label]) => [family, label.toLowerCase()]));
    const classes = new Map([...classLabels].map(([className, label]) => [className, label.toLowerCase()]));
    // A word for a place finds the places named so in the other languages too, word by word: "Tür" finds a door, not
    // a store.
    const alike = new Set(wordsLike(wanted));
    return places.places.filter(
      (place) =>
        place.words.includes(wanted) ||
        (alike.size > 0 && place.words.split(/[^\p{L}]+/u).some((word) => alike.has(word))) ||
        (place.family !== null && (families.get(place.family) ?? "").includes(wanted)) ||
        (classes.get(place.object.type ?? "") ?? "").includes(wanted),
    );
  }, [places.places, searching, wanted, familyLabels, classLabels]);
  const machineryCount = useMemo(() => places.places.reduce((count, place) => count + (place.rank === "machinery" ? 1 : 0), 0), [places.places]);
  // Machinery stays out until asked for; the place the field holds is always there.
  const visible = useMemo(() => (technical ? matching : matching.filter((place) => place.rank !== "machinery" || place.id === current)), [matching, technical, current]);
  const hiddenMatches = searching && !technical ? matching.length - visible.length : 0;
  const visibleIds = useMemo(() => new Set(visible.map((place) => place.id)), [visible]);

  // The other maps that are the inside of a building here: by the building's name, or by a name that says so.
  const interiors = useMemo((): readonly InteriorMap[] => {
    if (places.status !== "ready") {
      return [];
    }
    const named = new Map<string, string>();
    for (const place of places.places) {
      if (place.rank === "place" && place.name !== "") {
        named.set(place.name.toLowerCase(), place.name);
      }
    }
    return allMaps
      .filter((map) => map.id !== shownMap)
      .flatMap((map): InteriorMap[] => {
        const of = named.get(map.name.trim().toLowerCase()) ?? null;
        const family = familyOfWords(nameWords(map.name));
        return of !== null || family === "building" || family === "room" ? [{ id: map.id, name: map.name, of }] : [];
      });
  }, [places.status, places.places, allMaps, shownMap]);
  const insideOf = useMemo(() => new Map(interiors.flatMap((interior) => (interior.of === null ? [] : [[interior.of.toLowerCase(), interior.name] as const]))), [interiors]);
  const shownInteriors = searching ? interiors.filter((interior) => interior.name.toLowerCase().includes(wanted)) : interiors;
  const mapNames = useMemo(() => new Map(allMaps.map((map) => [map.id, map.name])), [allMaps]);

  const groups = useMemo((): readonly PlaceGroup[] => {
    const byKey = new Map<string, { tier: number; places: MapPlace[] }>();
    for (const place of visible) {
      const { key, tier } = groupOf(place);
      const group = byKey.get(key);
      if (group === undefined) {
        byKey.set(key, { tier, places: [place] });
      } else {
        group.places.push(place);
      }
    }
    return [...byKey.entries()]
      .map(([key, group]): PlaceGroup => {
        const className = key.startsWith("c:") ? key.slice(2) : "";
        const family = key.startsWith("f:") ? (key.slice(2) as PlaceFamily) : null;
        return {
          key,
          tier: group.tier,
          places: group.places,
          label: key === "" ? t("objects.noClass") : family !== null ? familyLabels[family] : (classLabels.get(className) ?? className),
          icon: family !== null ? FAMILY_ICONS[family] : (classIconOf(kinds, className) ?? "map-pin"),
        };
      })
      .sort((a, b) => a.tier - b.tier || a.label.localeCompare(b.label, language));
  }, [visible, t, familyLabels, classLabels, kinds, language]);
  // The places without a class stay folded until the person opens them or searches; the group holding the current or
  // the active place is open too, so the place the field holds is always in the list.
  const openGroup = useCallback(
    (group: PlaceGroup): boolean => group.key !== "" || searching || unfolded || (groups.length === 1 && shownInteriors.length === 0) || group.places.some((place) => place.id === current || place.id === active),
    [searching, unfolded, groups.length, shownInteriors.length, current, active],
  );
  const folded = groups.find((group) => !openGroup(group)) ?? null;
  // The stage shows what the list holds, folded groups left out, however many rows the list puts in the page.
  const listedPlaces = useMemo(() => groups.flatMap((group) => (openGroup(group) ? group.places : [])), [groups, openGroup]);
  // At most LIST_CAP rows go in the page, the active place always among them.
  const rows = useMemo(() => {
    let budget = LIST_CAP;
    let total = 0;
    let shown = 0;
    const out: { readonly group: PlaceGroup; readonly places: readonly MapPlace[] }[] = [];
    for (const group of groups) {
      if (!openGroup(group)) {
        continue;
      }
      total += group.places.length;
      const taken = group.places.slice(0, Math.max(0, budget));
      budget -= taken.length;
      const held = taken.some((place) => place.id === active) ? undefined : group.places.find((place) => place.id === active);
      const listedHere = held === undefined ? taken : [...taken, held];
      shown += listedHere.length;
      if (listedHere.length > 0) {
        out.push({ group, places: listedHere });
      }
    }
    return { groups: out, total, shown };
  }, [groups, openGroup, active]);
  const keys = useMemo(() => [...shownInteriors.map((interior) => INTERIOR + interior.id), ...rows.groups.flatMap((row) => row.places.map((place) => place.id))], [shownInteriors, rows]);
  // What a row says beside the name: the inside of a building, where a passage leads, or, for a name several places
  // share, the layer. Places this leaves alike, as two sheds on one layer, also say their cell.
  const captions = useMemo((): ReadonlyMap<string, string> => {
    const names = new Map<string, number>();
    for (const place of visible) {
      names.set(place.name, (names.get(place.name) ?? 0) + 1);
    }
    const first = new Map<string, string>();
    const alike = new Map<string, number>();
    for (const place of visible) {
      const inside = insideOf.get(place.name.toLowerCase());
      const leads = place.leadsTo === null ? undefined : mapNames.get(place.leadsTo);
      const caption = inside !== undefined ? t("extend.location.inside", { map: inside }) : leads !== undefined ? t("extend.location.leadsTo", { map: leads }) : (names.get(place.name) ?? 0) > 1 ? place.layerName : "";
      const row = `${place.name}\u0000${caption}`;
      first.set(place.id, caption);
      alike.set(row, (alike.get(row) ?? 0) + 1);
    }
    return new Map(
      visible.map((place) => {
        const caption = first.get(place.id) ?? "";
        if ((alike.get(`${place.name}\u0000${caption}`) ?? 0) < 2) {
          return [place.id, caption];
        }
        const cell = t("extend.location.cell", { x: place.cell.x, y: place.cell.y });
        return [place.id, caption === "" ? cell : `${cell} · ${caption}`];
      }),
    );
  }, [visible, insideOf, mapNames, t]);
  const placeById = useMemo(() => new Map(places.places.map((place) => [place.id, place])), [places.places]);
  const activePlace = active !== null && visibleIds.has(active) ? (placeById.get(active) ?? null) : null;
  const activeInterior = active !== null && active.startsWith(INTERIOR) ? (shownInteriors.find((interior) => INTERIOR + interior.id === active) ?? null) : null;
  const optionId = (key: string): string => (key.startsWith(INTERIOR) ? `${listId}-map-${key.slice(INTERIOR.length)}` : `${listId}-${key}`);

  const listRef = useRef<HTMLUListElement | null>(null);
  // The current place comes into view when the dialog opens, which is once the places are read, and as the arrows move.
  useEffect(() => {
    if (active === null || places.status !== "ready") {
      return;
    }
    const option = listRef.current?.querySelector(`[data-place="${CSS.escape(active)}"]`);
    if (option instanceof HTMLElement && typeof option.scrollIntoView === "function") {
      option.scrollIntoView({ block: "nearest" });
    }
  }, [active, places.status]);

  // The camera: on the held place where the dialog opens, else the whole map; on a place the list or the keys make
  // active; on a crowd of places the person clicks. It is otherwise where the person moves it.
  const [camera, setCamera] = useState<MapStageCamera | undefined>(undefined);
  const scale = useRef(1);
  const aimed = useRef<string | null>(null);
  useEffect(() => {
    if (places.status !== "ready" || shownMap === null || aimed.current === shownMap) {
      return;
    }
    aimed.current = shownMap;
    const target = current === null ? undefined : placeById.get(current);
    setCamera(target === undefined ? { fit: "map" } : { center: target.at, zoom: 1 });
  }, [places.status, shownMap, current, placeById]);
  const focus = (key: string | null): void => {
    setActive(key);
    const place = key === null ? undefined : placeById.get(key);
    if (place !== undefined) {
      setCamera({ center: place.at, zoom: Math.max(1, scale.current) });
    }
  };

  const choose = (place: MapPlace | null): void => {
    if (place !== null) {
      rememberPickedMap(place.map);
      props.onChoose(Object.freeze({ map: Object.freeze({ document: place.map }), object: place.id }));
    }
  };
  const goTo = (map: string, back: { readonly id: string; readonly name: string } | null): void => {
    setCameFrom(back);
    setMapId(map);
    setQuery("");
    setUnfolded(false);
    setHovered(null);
    setActive(props.value?.map.document === map ? current : null);
  };
  const enter = (interior: InteriorMap): void => {
    goTo(interior.id, shownMap === null ? null : { id: shownMap, name: places.name !== "" ? places.name : (mapNames.get(shownMap) ?? "") });
  };
  const onKeyDown = (event: ReactKeyboardEvent<HTMLInputElement>): void => {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      if (keys.length === 0) {
        return;
      }
      const index = active === null ? -1 : keys.indexOf(active);
      // Past the last place, the arrow opens the places without a class.
      if (event.key === "ArrowDown" && index === keys.length - 1 && folded !== null) {
        setUnfolded(true);
      }
      const next = event.key === "ArrowDown" ? (index < 0 ? 0 : Math.min(keys.length - 1, index + 1)) : index <= 0 ? 0 : index - 1;
      focus(keys[next] ?? null);
    } else if (event.key === "Home" || event.key === "End") {
      event.preventDefault();
      focus((event.key === "Home" ? keys[0] : keys[keys.length - 1]) ?? null);
    } else if (event.key === "Enter") {
      event.preventDefault();
      if (activeInterior !== null) {
        enter(activeInterior);
        return;
      }
      const only = keys.length === 1 && keys[0] !== undefined ? (placeById.get(keys[0]) ?? null) : null;
      choose(activePlace ?? only);
    }
  };

  // The stage draws the listed places, near ones as one counted mark, the hovered and the active one on top. A new
  // function for new places or a new mark makes the stage draw again, from the first frame on.
  const drawn = useRef<readonly MapPlace[]>(listedPlaces);
  useEffect(() => {
    drawn.current = listedPlaces;
  }, [listedPlaces]);
  const drawLive = useCallback(
    (painter: MapPainter, view: WorldRect) => {
      scale.current = STAGE_HEIGHT / Math.max(1, view.height);
      const cell = CLUSTER_CELL / scale.current;
      const margin = cell;
      const cells = new Map<string, { x: number; y: number; members: MapPlace[] }>();
      let marked: MapPlace[] = [];
      for (const place of listedPlaces) {
        if (place.id === active || place.id === hovered) {
          marked = [...marked, place];
          continue;
        }
        const { x, y } = place.at;
        if (x < view.x - margin || y < view.y - margin || x > view.x + view.width + margin || y > view.y + view.height + margin) {
          continue;
        }
        const key = `${Math.floor(x / cell)}:${Math.floor(y / cell)}`;
        const bucket = cells.get(key);
        if (bucket === undefined) {
          cells.set(key, { x, y, members: [place] });
        } else {
          bucket.x += x;
          bucket.y += y;
          bucket.members.push(place);
        }
      }
      for (const bucket of cells.values()) {
        const count = bucket.members.length;
        const first = bucket.members[0];
        if (count === 1 && first !== undefined) {
          painter.icon({ paths: iconPaths(classIconOf(kinds, first.object.type) ?? (first.family === null ? "map-pin" : FAMILY_ICONS[first.family])) }, first.at, { size: 16, color: "ink", description: first.name === "" ? t("extend.location.unnamed") : first.name });
        } else {
          const at = { x: bucket.x / count, y: bucket.y / count };
          painter.circle(at, 11 / scale.current, { fill: "paper", stroke: "ink", opacity: 0.9, description: t("extend.location.cluster", { count }) });
          painter.label(String(count), at, { priority: 1, minZoom: 0 });
        }
      }
      for (const place of marked) {
        const name = place.name === "" ? t("extend.location.unnamed") : place.name;
        painter.icon({ paths: iconPaths(classIconOf(kinds, place.object.type) ?? (place.family === null ? "map-pin" : FAMILY_ICONS[place.family])) }, place.at, { size: 22, color: "accent", description: name });
        painter.label(name, place.at, { priority: place.id === active ? 3 : 2, color: "accent", minZoom: 0 });
      }
    },
    [t, kinds, listedPlaces, active, hovered],
  );
  // A click on a listed object makes it active; a click on a counted mark zooms in on it, or, close enough already,
  // makes the nearest place active.
  const onPick = useCallback((pick: StagePick) => {
    const candidates = drawn.current;
    const direct = pick.object === null ? undefined : candidates.find((place) => place.id === pick.object?.ref.id);
    if (direct !== undefined) {
      setActive(direct.id);
      return;
    }
    const reach = (CLUSTER_CELL * 0.75) / scale.current;
    const near = candidates.filter((place) => Math.hypot(place.at.x - pick.at.x, place.at.y - pick.at.y) <= reach);
    if (near.length === 0) {
      return;
    }
    if (near.length === 1 || scale.current >= 4) {
      let best = near[0];
      for (const place of near) {
        if (best === undefined || Math.hypot(place.at.x - pick.at.x, place.at.y - pick.at.y) < Math.hypot(best.at.x - pick.at.x, best.at.y - pick.at.y)) {
          best = place;
        }
      }
      if (best !== undefined) {
        setActive(best.id);
      }
      return;
    }
    const center = { x: near.reduce((sum, place) => sum + place.at.x, 0) / near.length, y: near.reduce((sum, place) => sum + place.at.y, 0) / near.length };
    setCamera({ center, zoom: Math.min(4, scale.current * 2.5) });
  }, []);
  const numbers = useMemo(() => new Intl.NumberFormat(language), [language]);

  return (
    <Dialog
      open
      onOpenChange={(next) => {
        if (!next) {
          props.onClose();
        }
      }}
      onEscapeKeyDown={(event) => {
        // Escape first takes back a typed search, as in every search field; a second Escape closes the dialog.
        if (query !== "") {
          event.preventDefault();
          setQuery("");
          document.getElementById(searchId)?.focus();
        }
      }}
      title={props.label}
      description={t("extend.location.dialogText")}
      size="lg"
      className="w-[60rem]"
      initialFocus={() => document.getElementById(searchId)}
      returnFocus={props.returnFocus}
      footer={
        <>
          <Button type="button" variant="tertiary" onClick={props.onClose}>
            {t("extend.location.cancel")}
          </Button>
          {activeInterior === null ? (
            <Button type="button" disabled={activePlace === null} onClick={() => choose(activePlace)}>
              {t("extend.location.choose")}
            </Button>
          ) : (
            <Button type="button" onClick={() => enter(activeInterior)}>
              {t("extend.location.enter")}
            </Button>
          )}
        </>
      }
    >
      {allMaps.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("extend.location.noMaps")}</p>
      ) : (
        <div className="grid min-h-0 gap-4 md:grid-cols-[minmax(0,20rem)_minmax(0,1fr)]">
          <div className="flex min-w-0 flex-col gap-2">
            {allMaps.length > 1 ? (
              <div className="flex flex-col gap-1">
                <label htmlFor={mapFieldId} className="text-caption text-text-secondary">
                  {t("extend.location.map")}
                </label>
                <Select
                  id={mapFieldId}
                  value={shownMap ?? ""}
                  onValueChange={(next) => goTo(next, null)}
                  options={allMaps.map((map) => ({ value: map.id, label: map.location === "" ? map.name : t("extend.location.mapIn", { map: map.name, folder: map.location }) }))}
                />
              </div>
            ) : null}
            {cameFrom === null ? null : (
              <button
                type="button"
                onClick={() => goTo(cameFrom.id, null)}
                className="flex min-w-0 items-center gap-1.5 self-start rounded-[7px] px-2 py-1 text-start text-caption font-medium text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
              >
                <ArrowLeft aria-hidden className="size-3.5 shrink-0" />
                <span className="min-w-0 truncate">{t("extend.location.back", { map: cameFrom.name })}</span>
              </button>
            )}
            <div className="relative">
              <Search aria-hidden className="pointer-events-none absolute start-2.5 top-1/2 size-4 -translate-y-1/2 text-text-secondary" />
              <Input
                id={searchId}
                role="combobox"
                aria-expanded="true"
                aria-controls={listId}
                aria-autocomplete="list"
                aria-activedescendant={active !== null && keys.includes(active) ? optionId(active) : undefined}
                aria-label={t("extend.location.search")}
                placeholder={t("extend.location.searchPlaceholder")}
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                onKeyDown={onKeyDown}
                className="ps-8"
              />
            </div>
            <ul
              ref={listRef}
              id={listId}
              role="listbox"
              aria-label={t("extend.location.search")}
              onMouseLeave={() => setHovered(null)}
              className="flex max-h-80 min-h-24 flex-col overflow-y-auto rounded-[8px] border border-border p-1"
            >
              {places.status === "loading" ? (
                <li role="presentation" className="px-2 py-1 text-ui text-text-secondary">
                  {t("extend.stage.loading")}
                </li>
              ) : keys.length === 0 ? (
                <li role="presentation" className="px-2 py-1 text-ui text-text-secondary">
                  {searching ? t("extend.location.noMatches", { query: query.trim() }) : t("extend.location.noneOfKind")}
                </li>
              ) : (
                <>
                  {shownInteriors.length === 0 ? null : (
                    <li role="group" aria-label={t("extend.location.interiors")} className="flex min-w-0 flex-col">
                      <span aria-hidden className="flex min-w-0 items-center gap-1.5 px-2 pb-0.5 pt-1.5 text-caption font-medium text-text-secondary">
                        <MapIcon name="door-open" className="size-3.5 shrink-0" />
                        <span className="min-w-0 flex-1 truncate">{t("extend.location.interiors")}</span>
                        <span className="figures shrink-0">{shownInteriors.length}</span>
                      </span>
                      <ul role="presentation" className="flex min-w-0 flex-col">
                        {shownInteriors.map((interior) => {
                          const key = INTERIOR + interior.id;
                          const caption = interior.of === null ? t("extend.location.interior") : t("extend.location.interiorOf", { place: interior.of });
                          return (
                            <li
                              key={key}
                              id={optionId(key)}
                              role="option"
                              aria-selected={key === active}
                              aria-label={`${interior.name}, ${caption}`}
                              data-place={key}
                              onMouseDown={(event) => event.preventDefault()}
                              onClick={() => setActive(key)}
                              onDoubleClick={() => enter(interior)}
                              className="flex min-w-0 cursor-pointer items-center gap-2 rounded-[7px] px-2 py-1 aria-selected:bg-glass-selected hover:bg-glass-hover"
                            >
                              <MapIcon name="house" className="size-4 shrink-0 text-text-secondary" />
                              <span className="flex min-w-0 flex-1 flex-col">
                                <span className="min-w-0 truncate text-ui text-foreground">{interior.name}</span>
                                <span className="min-w-0 truncate text-caption text-text-secondary">{caption}</span>
                              </span>
                              <ChevronRight aria-hidden className="size-4 shrink-0 text-text-secondary" />
                            </li>
                          );
                        })}
                      </ul>
                    </li>
                  )}
                  {rows.groups.map(({ group, places: members }) => (
                    <li key={group.key === "" ? "\u0000" : group.key} role="group" aria-label={group.label} className="flex min-w-0 flex-col">
                      <span aria-hidden className="flex min-w-0 items-center gap-1.5 px-2 pb-0.5 pt-1.5 text-caption font-medium text-text-secondary">
                        <MapIcon name={group.icon} className="size-3.5 shrink-0" />
                        <span className="min-w-0 flex-1 truncate">{group.label}</span>
                        <span className="figures shrink-0">{numbers.format(group.places.length)}</span>
                      </span>
                      <ul role="presentation" className="flex min-w-0 flex-col">
                        {members.map((place) => {
                          const name = place.name === "" ? t("extend.location.unnamed") : place.name;
                          const caption = captions.get(place.id) ?? "";
                          return (
                            <li
                              key={place.id}
                              id={optionId(place.id)}
                              role="option"
                              aria-selected={place.id === active}
                              aria-label={name}
                              aria-description={caption === "" ? undefined : caption}
                              data-place={place.id}
                              onMouseDown={(event) => event.preventDefault()}
                              onMouseEnter={() => setHovered(place.id)}
                              onClick={() => focus(place.id)}
                              onDoubleClick={() => choose(place)}
                              className="flex min-w-0 cursor-pointer items-center gap-2 rounded-[7px] px-2 py-1 aria-selected:bg-glass-selected hover:bg-glass-hover"
                            >
                              <MapIcon name={group.icon} className="size-4 shrink-0 text-text-secondary" />
                              <span className="min-w-0 flex-1 truncate text-ui text-foreground">{name}</span>
                              {caption === "" ? null : <span className="max-w-[45%] shrink-0 truncate text-caption text-text-secondary">{caption}</span>}
                            </li>
                          );
                        })}
                      </ul>
                    </li>
                  ))}
                </>
              )}
            </ul>
            {rows.shown < rows.total ? (
              <p className="text-caption text-text-secondary">{t("extend.location.capped", { shown: numbers.format(rows.shown), total: numbers.format(rows.total) })}</p>
            ) : null}
            {/* The folded places without a class, the machinery and the hidden matches of a search open from buttons
                beside the list, since a list box holds only options and groups; the arrow past the last place opens
                the folded ones too. */}
            {places.status === "loading" ? null : (
              <div className="flex min-w-0 flex-col items-start gap-0.5">
                {hiddenMatches > 0 ? (
                  <button
                    type="button"
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => setTechnical(true)}
                    className="flex min-w-0 items-center gap-1.5 rounded-[7px] px-2 py-1 text-start text-caption font-medium text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <Eye aria-hidden className="size-3.5 shrink-0" />
                    <span className="min-w-0">{t("extend.location.showHidden", { count: hiddenMatches })}</span>
                  </button>
                ) : null}
                {folded === null ? null : (
                  <button
                    type="button"
                    aria-expanded="false"
                    aria-controls={listId}
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => setUnfolded(true)}
                    className="flex min-w-0 items-center gap-1.5 rounded-[7px] px-2 py-1 text-start text-caption font-medium text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring"
                  >
                    <ChevronRight aria-hidden className="size-3.5 shrink-0" />
                    <span className="min-w-0 truncate">{folded.label}</span>
                    <span className="figures shrink-0">{numbers.format(folded.places.length)}</span>
                  </button>
                )}
                {machineryCount === 0 ? null : (
                  <button
                    type="button"
                    aria-pressed={technical}
                    title={t("extend.location.technicalHint")}
                    onMouseDown={(event) => event.preventDefault()}
                    onClick={() => setTechnical((was) => !was)}
                    className="flex min-w-0 items-center gap-1.5 rounded-[7px] px-2 py-1 text-start text-caption font-medium text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-pressed:text-foreground"
                  >
                    {technical ? <SquareCheck aria-hidden className="size-3.5 shrink-0" /> : <Square aria-hidden className="size-3.5 shrink-0" />}
                    <span className="min-w-0">{t("extend.location.technical", { number: numbers.format(machineryCount) })}</span>
                  </button>
                )}
              </div>
            )}
            {places.truncated ? <p className="text-caption text-text-secondary">{t("extend.location.truncated")}</p> : null}
          </div>
          {shownMap === null ? null : (
            <MapStageEmbed
              key={shownMap}
              map={shownMap}
              label={t("extend.location.stage", { label: props.label })}
              interactive="pick"
              height={STAGE_HEIGHT}
              layers={places.status === "ready" && places.stageLayers.length > 0 ? places.stageLayers : "all"}
              drawLive={drawLive}
              onPick={onPick}
              {...(camera === undefined ? {} : { camera })}
            />
          )}
        </div>
      )}
    </Dialog>
  );
}


/**
 * Reads a location written as Tiled text, `<map id>#<object id>`.
 *
 * @param text - the text
 * @returns the location, or `null` for an empty or malformed text
 */
export function locationOfText(text: string): LocationRef | null {
  const hash = text.indexOf("#");
  if (hash <= 0 || hash === text.length - 1 || text.indexOf("#", hash + 1) >= 0) {
    return null;
  }
  return { map: { document: text.slice(0, hash) }, object: text.slice(hash + 1) };
}

/**
 * Writes a location as Tiled text.
 *
 * @param location - the location
 * @returns `<map id>#<object id>`
 */
export function textOfLocation(location: LocationRef): string {
  return `${location.map.document}#${location.object}`;
}
