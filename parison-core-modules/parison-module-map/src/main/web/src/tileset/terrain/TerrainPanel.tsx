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
 * The terrain sets of a tileset (Tiled's wang sets): the sets with their kind and terrains, the terrain a click in the
 * sheet marks with, the marks of the chosen tile place by place, and the patterns view that shows which combinations
 * no tile carries yet.
 *
 * @remarks
 * Marking happens in the sheet beside the panel: a click or a drag over a tile's corners or edges marks them with the
 * chosen terrain, "Clear" takes marks away, and Enter marks the whole tile under the keyboard cursor. The marks of the
 * chosen tile are also choices here, one per place, so everything can be done without a pointer.
 *
 * Sets and terrains have no id in Tiled's file. The panel follows the chosen set and each terrain by a key of what
 * makes it recognizable, so a name being typed stays with its set or terrain when another person reorders or removes
 * the ones around it, and every change is made to the set and terrain as they are stored at that moment. A change
 * whose set or terrain is gone does nothing and says so.
 *
 * @packageDocumentation
 */

import { IconButton, Select } from "@parison/ui";
import { Plus, Trash2 } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import type { MapT } from "../../messages.ts";
import { CommitField, Row } from "../../view/inspector/PropertyForm.tsx";
import type { CommitOutcome } from "../../view/inspector/PropertyForm.tsx";
import { useFollowedRows } from "../../view/inspector/rows.ts";
import {
  addWangColor,
  addWangSet,
  patternsOf,
  placesOf,
  removeWangColor,
  removeWangSet,
  setWangId,
  setWangSetType,
  updateWangColor,
  updateWangSet,
  WANG_PLACES,
  WANG_SET_TYPES,
  wangIdOf,
  wangSetsOf,
} from "../edits.ts";
import type { Raw, WangSetType } from "../edits.ts";
import { useFocusAfterRender } from "../focus.ts";
import { findTerrainSet } from "../followSet.ts";
import type { FollowedSet } from "../followSet.ts";
import { drawMarks, findTerrain, placesInReadingOrder, terrainColor, terrainKeyOf } from "./terrain.ts";
import type { TerrainKey } from "./terrain.ts";
import type { ChangeOptions, ChangeTileset } from "../tile/TileEditor.tsx";

/**
 * Counts the tiles of a set that carry a terrain.
 *
 * @param content - the stored tileset
 * @param set - the index of the set
 * @param color - the terrain, from 1
 * @returns the number of tiles
 */
function countMarked(content: unknown, set: number, color: number): number {
  const tiles = (wangSetsOf(content)[set]?.tiles ?? []) as readonly Raw[];
  return tiles.filter((tile) => typeof tile.wangId === "string" && tile.wangId.split(",").map(Number).includes(color)).length;
}

/**
 * Colors new terrains get in turn: blue and orange first, a pair that stays apart for the common kinds of color
 * blindness, then others distinct on most tile art. Red and green are left out of the first pair.
 */
const NEW_COLORS = ["#1f6fe5", "#f28c1b", "#9b4dd6", "#2bb3a3", "#e04f7a", "#c9b200", "#6b4a2f", "#7f8c99"];

/** Where a place's number is written inside a pattern, as fractions of the tile. */
const PLACE_CENTERS: Readonly<Record<WangSetType, Readonly<Record<number, readonly [number, number]>>>> = {
  corner: { 7: [0.25, 0.25], 1: [0.75, 0.25], 3: [0.75, 0.75], 5: [0.25, 0.75] },
  edge: { 0: [0.5, 0.2], 2: [0.8, 0.5], 4: [0.5, 0.8], 6: [0.2, 0.5] },
  mixed: { 7: [1 / 6, 1 / 6], 0: [0.5, 1 / 6], 1: [5 / 6, 1 / 6], 6: [1 / 6, 0.5], 2: [5 / 6, 0.5], 5: [1 / 6, 5 / 6], 4: [0.5, 5 / 6], 3: [5 / 6, 5 / 6] },
};

/** A terrain set as the panel reads it. */
export interface TerrainSetView {
  /** The set's index. */
  readonly index: number;
  /** Its name. */
  readonly name: string;
  /** Its kind. */
  readonly type: WangSetType;
  /** Its terrains' names, from terrain 1. */
  readonly names: readonly string[];
  /** Its terrains' colors, from terrain 1. */
  readonly colors: readonly string[];
}

/**
 * Reads a terrain set of a stored tileset.
 *
 * @param content - the stored tileset
 * @param index - the set's index
 * @returns the set, or `null` when there is none at the index
 */
export function terrainSetOf(content: unknown, index: number): TerrainSetView | null {
  const set = wangSetsOf(content)[index];
  if (set === undefined) {
    return null;
  }
  const colors = (Array.isArray(set.colors) ? set.colors : []) as Raw[];
  return {
    index,
    name: typeof set.name === "string" ? set.name : "",
    type: (WANG_SET_TYPES as readonly unknown[]).includes(set.type) ? (set.type as WangSetType) : "mixed",
    names: colors.map((color) => (typeof color.name === "string" ? color.name : "")),
    colors: colors.map((color) => terrainColor(color.color)),
  };
}

/**
 * Puts a tile's marks in words, place by place.
 *
 * @param t - the strings
 * @param set - the set
 * @param ids - the eight terrains
 * @returns the words, such as "Top left Dirt, Top right Sand"
 */
export function marksInWords(t: MapT, set: TerrainSetView, ids: readonly number[]): string {
  return placesInReadingOrder(set.type)
    .filter((place) => (ids[place] ?? 0) > 0)
    .map((place) => `${t(`tilesetEdit.terrain.places.${WANG_PLACES[place] ?? "top"}`)} ${set.names[(ids[place] ?? 1) - 1] ?? ""}`)
    .join(", ");
}

/** The properties of {@link TerrainPanel}. */
export interface TerrainPanelProps {
  /** The stored tileset. */
  readonly content: unknown;
  /** Whether the person may change it. */
  readonly canEdit: boolean;
  /** The chosen set, followed through other people's changes of the sets. */
  readonly set: FollowedSet;
  /**
   * Chooses a set.
   *
   * @param index - the set's index
   */
  readonly onSet: (index: number) => void;
  /** The terrain clicks mark with, 0 to clear. */
  readonly color: number;
  /**
   * Chooses the terrain clicks mark with.
   *
   * @param color - the terrain, 0 to clear
   * @param name - the terrain's name when the panel knows it before the content shows it, as for a terrain just added
   */
  readonly onColor: (color: number, added?: { readonly name: string; readonly color: string }) => void;
  /** The chosen tile, or `null`. */
  readonly tile: number | null;
  /**
   * Stores a change as one labeled step.
   *
   * @param update - computes the next content
   * @param label - the step's words
   */
  readonly change: ChangeTileset;
}

/**
 * Draws one missing combination as a small tile of its marks.
 *
 * @param props - the set and the combination
 * @returns the picture
 */
function Pattern(props: { readonly set: TerrainSetView; readonly ids: readonly number[]; readonly label: string }): ReactElement {
  const ref = useRef<HTMLCanvasElement | null>(null);
  const { set, ids } = props;
  useEffect(() => {
    const canvas = ref.current;
    const context = canvas?.getContext("2d") ?? null;
    if (canvas === null || context === null) {
      return;
    }
    canvas.width = 28;
    canvas.height = 28;
    context.clearRect(0, 0, 28, 28);
    drawMarks(context, { x: 0, y: 0, width: 28, height: 28 }, set.type, ids, set.colors, 1);
    // The terrain's number in each place, so a pattern reads without telling colors apart.
    context.font = "600 9px sans-serif";
    context.textAlign = "center";
    context.textBaseline = "middle";
    for (const place of placesOf(set.type)) {
      const terrain = ids[place] ?? 0;
      if (terrain > 0) {
        const [cx, cy] = PLACE_CENTERS[set.type][place] ?? [0.5, 0.5];
        context.lineWidth = 2.5;
        context.strokeStyle = "#ffffff";
        context.strokeText(String(terrain), cx * 28, cy * 28);
        context.fillStyle = "#101418";
        context.fillText(String(terrain), cx * 28, cy * 28);
      }
    }
  }, [set, ids]);
  return <canvas ref={ref} role="img" tabIndex={0} aria-label={props.label} title={props.label} className="size-7 rounded-[4px] border border-border bg-muted outline-none focus-visible:ring-2 focus-visible:ring-ring" />;
}

/**
 * Edits the terrain sets of a tileset.
 *
 * @param props - the tileset, the chosen set, terrain and tile, and how to store a change
 * @returns the panel
 */
export function TerrainPanel(props: TerrainPanelProps): ReactElement {
  const t = messages.useT();
  const { content, canEdit, onSet, color, onColor, tile, change } = props;
  const sets = wangSetsOf(content);
  const index = Math.min(props.set.index, sets.length - 1);
  const setKey = props.set.key;
  const set = index < 0 ? null : terrainSetOf(content, index);
  const setId = useId();
  const focusAfter = useFocusAfterRender();
  const kindId = useId();
  const nameId = useId();
  // Says that a button or a choice did nothing because its set or terrain was removed meanwhile.
  const [said, setSaid] = useState<string | null>(null);
  // A row follows its terrain by the terrain's key, so what is typed in it stays with that terrain.
  const looks = { names: set?.names ?? [], colors: set?.colors ?? [] };
  const rows = useFollowedRows<TerrainKey | null>(
    String(props.set.token),
    JSON.stringify(looks),
    looks.names.length,
    (at) => terrainKeyOf(looks, at + 1),
    (key) => {
      const found = key === null ? null : findTerrain(looks, key);
      return found === null ? null : found - 1;
    },
  );

  // A change of the chosen set, made to the set as it is stored at that moment, wherever it is by then; `null` from
  // the update means what the change is about is gone.
  const inSet = (update: (current: Raw, at: number) => Raw | null, label: string, options?: ChangeOptions): CommitOutcome => {
    let gone = false;
    const outcome = change(
      (current) => {
        const at = setKey === null ? null : findTerrainSet(current, setKey);
        const next = at === null ? null : update(current, at);
        if (next === null) {
          gone = true;
          return current;
        }
        return next;
      },
      label,
      options,
    );
    return gone ? "gone" : outcome;
  };
  // A change of one terrain of the chosen set, found by its key in the set as it is stored at that moment.
  const inTerrain = (key: TerrainKey | null, update: (current: Raw, at: number, number: number) => Raw, label: string, options?: ChangeOptions): CommitOutcome =>
    inSet(
      (current, at) => {
        const now = terrainSetOf(current, at);
        const number = now === null || key === null ? null : findTerrain(now, key);
        return number === null ? null : update(current, at, number);
      },
      label,
      options,
    );
  const say = (outcome: CommitOutcome): CommitOutcome => {
    setSaid(outcome === "gone" ? t("tilesetEdit.notice.gone") : null);
    return outcome;
  };

  const addSet = (): void => {
    const name = t("tilesetEdit.terrain.newSet", { number: sets.length + 1 });
    change((current) => addWangSet(current, name, "corner"), t("tilesetEdit.done.setAdded", { name }));
    onSet(sets.length);
    onColor(1);
  };
  const addTerrain = (): void => {
    if (set === null) {
      return;
    }
    // The first free number, so a new terrain never looks like one the set still has.
    let free = set.names.length + 1;
    for (let candidate = 1; candidate <= set.names.length + 1; candidate++) {
      if (!set.names.includes(t("tilesetEdit.terrain.newTerrain", { number: candidate }))) {
        free = candidate;
        break;
      }
    }
    const name = t("tilesetEdit.terrain.newTerrain", { number: free });
    const hex = NEW_COLORS[set.names.length % NEW_COLORS.length] ?? "#808080";
    if (say(inSet((current, at) => addWangColor(current, at, name, hex), t("tilesetEdit.done.terrainAdded", { name }))) !== "applied") {
      return;
    }
    onColor(set.names.length + 1, { name, color: hex });
    // The new terrain's name is where the person goes next, as Tiled lets the name of a new terrain be typed at once.
    focusAfter(`${setId}-name-${String(set.names.length + 1)}`);
  };

  const patterns = set === null ? null : patternsOf(content, set.index, 64);
  const ids = set === null || tile === null ? null : wangIdOf(content, set.index, tile);

  return (
    <div className="flex flex-col gap-4">
      <section className="flex flex-col gap-2" aria-labelledby={`${setId}-heading`}>
        <h2 id={`${setId}-heading`} className="text-ui font-medium text-foreground">
          {t("tilesetEdit.terrain.heading")}
        </h2>
        {said === null ? null : (
          <p role="status" className="text-caption text-foreground">
            {said}
          </p>
        )}
        {sets.length === 0 ? (
          <>
            <p className="text-caption text-text-secondary">{t("tilesetEdit.terrain.intro")}</p>
            <p className="text-caption text-text-secondary">{t("tilesetEdit.terrain.none")}</p>
          </>
        ) : (
          <Row label={t("tilesetEdit.terrain.set")} htmlFor={setId}>
            <Select
              id={setId}
              value={String(index)}
              options={sets.map((entry, at) => ({ value: String(at), label: typeof entry.name === "string" && entry.name !== "" ? entry.name : t("tilesetEdit.terrain.newSet", { number: at + 1 }) }))}
              onValueChange={(next) => onSet(Number(next))}
              className="h-7 min-w-0 flex-1"
            />
          </Row>
        )}
        {canEdit ? (
          <button
            type="button"
            id={`${setId}-add-set`}
            onClick={addSet}
            className="inline-flex h-7 items-center gap-1.5 self-start rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
          >
            <Plus aria-hidden />
            {t("tilesetEdit.terrain.add")}
          </button>
        ) : null}
      </section>

      {set === null ? null : (
        <>
          {canEdit ? (
            // The fields belong to the followed set: another set gets fields of its own, never this one's typed text.
            <section key={props.set.token} className="flex flex-col gap-1.5">
              <Row
                label={t("tilesetEdit.terrain.name")}
                htmlFor={nameId}
                actions={<IconButton label={t("tilesetEdit.terrain.remove", { name: set.name })} icon={<Trash2 />} tooltip className="size-7 shrink-0" onClick={() => {
                  focusAfter(`${setId}-add-set`);
                  if (say(inSet((current, at) => removeWangSet(current, at), t("tilesetEdit.done.setRemoved", { name: set.name }), { removal: true })) === "applied") {
                    onSet(Math.max(0, set.index - 1));
                  }
                }} />}
              >
                <CommitField id={nameId} value={set.name} place={["wangSets", set.index, "name"]} onCommit={(text, decided) => inSet((current, at) => updateWangSet(current, at, { name: text }), t("tilesetEdit.done.setRenamed", { name: text }), { decided })} />
              </Row>
              <Row label={t("tilesetEdit.terrain.kind")} htmlFor={kindId}>
                <Select
                  id={kindId}
                  value={set.type}
                  options={WANG_SET_TYPES.map((type) => ({ value: type, label: t(`tilesetEdit.terrain.kinds.${type}`) }))}
                  onValueChange={(next) => void say(inSet((current, at) => setWangSetType(current, at, next as WangSetType), t("tilesetEdit.done.setType", { name: set.name })))}
                  className="h-7 min-w-0 flex-1"
                />
              </Row>
            </section>
          ) : null}

          <fieldset className="flex flex-col gap-1">
            <legend className="mb-1 text-caption font-medium text-text-secondary">{canEdit ? t("tilesetEdit.terrain.markWith") : t("tilesetEdit.terrain.terrains")}</legend>
            {canEdit ? (
              <label className="flex h-7 items-center gap-2 text-ui text-foreground">
                <input type="radio" name={`${setId}-color`} checked={color === 0} onChange={() => onColor(0)} className="accent-[var(--primary)]" />
                {t("tilesetEdit.terrain.clear")}
              </label>
            ) : null}
            {set.names.map((name, at) => {
              const number = at + 1;
              const swatch = set.colors[at] ?? "#808080";
              const row = rows[at];
              const terrain = row?.key ?? null;
              return (
                <div key={row?.token ?? `at-${String(number)}`} className="flex items-center gap-2">
                  {canEdit ? <input type="radio" name={`${setId}-color`} aria-label={name} checked={color === number} onChange={() => onColor(number)} className="accent-[var(--primary)]" /> : null}
                  {canEdit ? (
                    <input
                      type="color"
                      aria-label={t("tilesetEdit.terrain.terrainColor", { name })}
                      value={swatch}
                      // Dragging in the color chooser is one step of the undo, not one per color it passes.
                      onChange={(event) => {
                        const picked = event.target.value;
                        say(inTerrain(terrain, (current, setAt, now) => updateWangColor(current, setAt, now, { color: picked }), t("tilesetEdit.done.terrainChanged", { name }), { coalesce: `terrain-color:${String(props.set.token)}:${row?.token ?? ""}` }));
                      }}
                      className="size-7 shrink-0 cursor-pointer rounded-[6px] border border-border bg-transparent p-0.5"
                    />
                  ) : (
                    <span aria-hidden className="size-4 shrink-0 rounded-[4px] border border-border" style={{ background: swatch }} />
                  )}
                  {canEdit ? (
                    <span className="min-w-0 flex-1">
                      <CommitField
                        id={`${setId}-name-${String(number)}`}
                        label={t("tilesetEdit.terrain.terrainName", { number })}
                        value={name}
                        place={["wangSets", set.index, "colors", number - 1, "name"]}
                        onCommit={(text, decided) => inTerrain(terrain, (current, setAt, now) => updateWangColor(current, setAt, now, { name: text }), t("tilesetEdit.done.terrainChanged", { name: text }), { decided })}
                      />
                    </span>
                  ) : (
                    <span className="min-w-0 flex-1 truncate text-ui text-foreground">{name}</span>
                  )}
                  {canEdit ? (
                    <IconButton
                      label={t("tilesetEdit.terrain.removeTerrain", { name })}
                      icon={<Trash2 />}
                      tooltip
                      className="size-7 shrink-0"
                      onClick={() => {
                        const marked = countMarked(content, set.index, number);
                        focusAfter(`${setId}-add-terrain`);
                        say(inTerrain(terrain, (current, setAt, now) => removeWangColor(current, setAt, now), marked === 0 ? t("tilesetEdit.done.terrainRemoved", { name }) : t("tilesetEdit.done.terrainRemovedMarked", { name, count: marked }), { removal: true }));
                        // The view follows the chosen terrain by its name, so it stays chosen under its new number.
                      }}
                    />
                  ) : null}
                </div>
              );
            })}
            {set.names.length === 0 ? <p className="text-caption text-text-secondary">{t("tilesetEdit.terrain.noTerrains")}</p> : null}
            {canEdit ? (
              <button
                type="button"
                id={`${setId}-add-terrain`}
                onClick={addTerrain}
                className="inline-flex h-7 items-center gap-1.5 self-start rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
              >
                <Plus aria-hidden />
                {t("tilesetEdit.terrain.addTerrain")}
              </button>
            ) : null}
          </fieldset>
          {canEdit && set.names.length > 0 ? <p className="text-caption text-text-secondary">{t(`tilesetEdit.terrain.hint.${set.type}`)}</p> : null}

          {tile === null || ids === null || set.names.length === 0 ? null : (
            <fieldset className="flex flex-col gap-1">
              <legend className="mb-1 text-caption font-medium text-text-secondary">{t("tilesetEdit.terrain.marksOf", { id: tile })}</legend>
              {canEdit ? (
                <div className="grid grid-cols-2 gap-x-2 gap-y-1">
                  {placesInReadingOrder(set.type).map((place) => {
                    const placeName = t(`tilesetEdit.terrain.places.${WANG_PLACES[place] ?? "top"}`);
                    return (
                      <label key={place} className="flex min-w-0 flex-col gap-0.5 text-caption text-text-secondary">
                        {placeName}
                        <Select
                          aria-label={`${t("tilesetEdit.terrain.marksOf", { id: tile })}: ${placeName}`}
                          value={String(ids[place] ?? 0)}
                          options={[{ value: "0", label: t("tilesetEdit.terrain.noPlace") }, ...set.names.map((name, at) => ({ value: String(at + 1), label: name }))]}
                          onValueChange={(next) => {
                            // Only this place is written, over the tile's marks as they are stored now, with the
                            // chosen terrain under the number it has by then.
                            const chosen = next === "0" ? null : terrainKeyOf(set, Number(next));
                            say(
                              inSet((current, setAt) => {
                                const now = terrainSetOf(current, setAt);
                                const terrainNow = next === "0" ? 0 : now === null || chosen === null ? null : findTerrain(now, chosen);
                                return terrainNow === null ? null : setWangId(current, setAt, tile, wangIdOf(current, setAt, tile).map((id, at) => (at === place ? terrainNow : id)));
                              }, t("tilesetEdit.done.marked", { count: 1 })),
                            );
                          }}
                          className="h-7"
                        />
                      </label>
                    );
                  })}
                </div>
              ) : (
                <p className="text-ui text-foreground">{marksInWords(t, set, ids) || t("tilesetEdit.terrain.noMarks", { id: tile, name: set.name })}</p>
              )}
            </fieldset>
          )}

          {patterns === null ? null : (
            <section className="flex flex-col gap-1.5" aria-labelledby={`${setId}-patterns`}>
              <h3 id={`${setId}-patterns`} className="text-caption font-medium text-text-secondary">
                {t("tilesetEdit.terrain.patterns.heading")}
              </h3>
              <p className="text-ui text-foreground">
                {patterns.covered === patterns.total ? t("tilesetEdit.terrain.patterns.complete") : t("tilesetEdit.terrain.patterns.covered", { covered: patterns.covered, total: patterns.total })}
              </p>
              {patterns.missing.length === 0 ? null : (
                <>
                  <p className="text-caption text-text-secondary">{t("tilesetEdit.terrain.patterns.missing")}</p>
                  <ul className="flex flex-wrap gap-1">
                    {patterns.missing.map((missing) => {
                      const words = marksInWords(t, set, missing);
                      return (
                        <li key={missing.join(",")}>
                          <Pattern set={set} ids={missing} label={t("tilesetEdit.terrain.patterns.pattern", { marks: words })} />
                        </li>
                      );
                    })}
                  </ul>
                  {patterns.more ? (
                    <p className="text-caption text-text-secondary">{t("tilesetEdit.terrain.patterns.more", { count: patterns.total - patterns.covered - patterns.missing.length })}</p>
                  ) : null}
                </>
              )}
            </section>
          )}
        </>
      )}
    </div>
  );
}
