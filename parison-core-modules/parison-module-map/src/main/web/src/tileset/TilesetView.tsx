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
 * The tileset view (`core.map:tileset`): the tiles as a palette beside the chosen tile, and the tileset's terrain
 * sets. People who may edit change everything there; viewers see it read only.
 *
 * @remarks
 * Two things to work on share the sheet. **Tiles**: the chosen tile's class, probability, properties, the data other
 * modules keep on it, its animation and its collision shapes, and the tileset's own class and properties. **Terrains**:
 * the terrain sets, marked by clicking or dragging over the corners and edges of tiles in the sheet, with the patterns
 * that still have no tile. Every change is one labeled step of the person's undo; the tileset is saved after a short
 * pause and reaches everyone who has it open right after.
 *
 * An animation plays in the preview unless the person asked for reduced motion; then it starts paused on its first
 * frame, and the play control starts it. The control is always there.
 *
 * @packageDocumentation
 */

import { conflictsAt, useDocument, useEditorContext, useViewIntent, useViewState } from "@parison/module-sdk";
import type { ChangeOutcome } from "@parison/module-sdk";
import { IconButton, cn } from "@parison/ui";
import { Minus, Plus, Redo2, Undo2 } from "lucide-react";
import { useCallback, useEffect, useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import { TILESET } from "../documents.ts";
import { readTileset } from "../model/head.ts";
import type { FileRef, TilesetJson } from "../model/head.ts";
import { imageFilesOfTileset } from "../model/scene.ts";
import { messages } from "../messages.ts";
import { stepZoom, zoomPercent } from "../view/canvas/camera.ts";
import { useImages } from "../view/images.ts";
import { isTextField, useEditorKeys } from "../view/keyRouting.ts";
import { maxPaletteZoom, paletteLayout, TilePalette } from "../view/tiles/TilePalette.tsx";
import type { PaletteCell } from "../view/tiles/TilePalette.tsx";
import { usePaletteRoom } from "../view/tiles/paletteRoom.ts";
import { paletteZoom } from "../view/tiles/TilesetPanel.tsx";
import { animationOf, setAnimation, setWangId, storedTile, wangIdOf } from "./edits.ts";
import type { Raw } from "./edits.ts";
import { useTileSchemas } from "./schemas.ts";
import { terrainSetOf, TerrainPanel } from "./terrain/TerrainPanel.tsx";
import { drawMarks, findTerrain, newTerrainKey, placeAt, terrainColor, terrainKeyOf, wholeTile } from "./terrain/terrain.ts";
import type { TerrainKey } from "./terrain/terrain.ts";
import { FieldConflicts } from "../view/inspector/fieldConflicts.ts";
import { findTerrainSet, useFollowedSet } from "./followSet.ts";
import { KeptDraftList, KeptDrafts } from "../view/inspector/keptDrafts.tsx";
import { ConflictNotices } from "./ConflictNotices.tsx";
import { SheetSetup } from "./SheetSetup.tsx";
import { collisionStyle, paintCollision } from "./tile/collisionColor.ts";
import type { CollisionStyle } from "./tile/collisionColor.ts";
import { useCollisionColor } from "./tile/CollisionColorPicker.tsx";
import { TileEditor, TilesetPropertiesEditor } from "./tile/TileEditor.tsx";
import type { ChangeOptions } from "./tile/TileEditor.tsx";
import "../module.css";

/**
 * The marks of a drag: per tile, the places it changed and the terrain it set them to, by key rather than number, so
 * terrains another person adds or removes during the drag do not change what it marks; 0 clears a place.
 */
type Stroke = ReadonlyMap<number, ReadonlyMap<number, TerrainKey | 0>>;

/** No marks of a drag. */
const NO_STROKE: Stroke = new Map();

/** No tiles chosen. */
const NO_TILES: readonly number[] = Object.freeze([]);

/** What the view works on. */
type Mode = "tiles" | "terrains";

/** A sentence the view says in its bar, with an Undo beside it when it says something was taken away. */
interface Notice {
  /** The words. */
  readonly text: string;
  /** Whether the person is offered to undo it. */
  readonly undo: boolean;
}

/**
 * Applies a drag's marks over a tile's stored marks.
 *
 * @param stored - the eight terrains as stored
 * @param marks - the places the drag changed
 * @returns the eight terrains as the drag leaves them
 */
function withMarks(stored: readonly number[], marks: ReadonlyMap<number, number> | undefined): number[] {
  return stored.map((id, place) => marks?.get(place) ?? id);
}

/**
 * Puts a drag's marks of one tile in the numbers of a set as it is now, leaving out marks whose terrain is gone.
 *
 * @param set - the set's terrain names and colors now
 * @param marks - the drag's marks of the tile
 * @returns the places and their terrain numbers, and how many marks were left out
 */
function marksNow(set: { readonly names: readonly string[]; readonly colors: readonly string[] }, marks: ReadonlyMap<number, TerrainKey | 0> | undefined): { readonly marks: Map<number, number>; readonly gone: number } {
  const now = new Map<number, number>();
  let gone = 0;
  for (const [place, key] of marks ?? []) {
    const number = key === 0 ? 0 : findTerrain(set, key);
    if (number === null) {
      gone += 1;
    } else {
      now.set(place, number);
    }
  }
  return { marks: now, gone };
}

/**
 * Returns the tiles of the block between two tiles: the rectangle of a sheet, or the run of a collection in the order
 * the palette shows it.
 *
 * @param tileset - the tileset
 * @param from - one corner
 * @param to - the other corner
 * @returns the tiles, in id order
 */
export function blockOf(tileset: TilesetJson, from: number, to: number): number[] {
  if (tileset.columns > 0) {
    const [c0, r0, c1, r1] = [from % tileset.columns, Math.floor(from / tileset.columns), to % tileset.columns, Math.floor(to / tileset.columns)];
    const ids: number[] = [];
    for (let row = Math.min(r0, r1); row <= Math.max(r0, r1); row++) {
      for (let column = Math.min(c0, c1); column <= Math.max(c0, c1); column++) {
        const id = row * tileset.columns + column;
        if (id < tileset.tileCount) {
          ids.push(id);
        }
      }
    }
    return ids;
  }
  const order = paletteLayout(tileset, Number.MAX_SAFE_INTEGER).cells.map((cell) => cell.id);
  const a = order.indexOf(from);
  const b = order.indexOf(to);
  return a < 0 || b < 0 ? [to] : order.slice(Math.min(a, b), Math.max(a, b) + 1).sort((x, y) => x - y);
}

/**
 * The tileset view.
 *
 * @returns the view
 */
export function TilesetView(): ReactElement {
  const t = messages.useT();
  const document = useDocument(TILESET);
  const { document: summary } = useEditorContext();
  const intent = useViewIntent();
  // While a conflict waits, the editor shows the person's own version, so their work stays in sight; the notice in the
  // panel and the mark on the sheet say that it is not saved.
  const content = document.held;
  const canEdit = document.canEdit;
  const tileset = useMemo(() => readTileset(content), [content]);
  const files = useMemo(() => imageFilesOfTileset(tileset), [tileset]);
  const images = useImages(files);
  const schemas = useTileSchemas();
  // A map's tileset dock opens the editor on the tile it points at.
  const intentTile = intent?.tile === undefined ? null : Number(intent.tile);
  const [chosen, setChosen] = useViewState<number | null>("tile", Number.isInteger(intentTile) ? intentTile : null);
  const [selection, setSelection] = useViewState<readonly number[]>("tiles", NO_TILES);
  const [hover, setHover] = useState<number | null>(null);
  const [zoom, setZoom] = useViewState<number | null>("zoom", null);
  const [mode, setMode] = useViewState<Mode>("mode", "tiles");
  const [setIndex, setSetIndex] = useViewState<number>("terrainSet", 0);
  // A tile asked for again, from the map's dock on an editor already open, is chosen as well.
  const appliedIntent = useRef<object | null>(null);
  useEffect(() => {
    if (intent === null || appliedIntent.current === intent || !Number.isInteger(intentTile)) {
      return;
    }
    const apply = (tile: number): void => {
      appliedIntent.current = intent;
      setMode("tiles");
      setChosen(tile);
      setSelection([tile]);
    };
    apply(intentTile as number);
  }, [intent, intentTile, setChosen, setSelection, setMode]);
  // The terrain marked with: 0 for Clear, else its key, so a terrain another person removed, moved or renamed is
  // followed or noticed. The first terrain is chosen until the person chooses; a drag pins it by its key.
  const [colorChoice, setColorChoice] = useState<{ readonly number: number; readonly key: TerrainKey | null }>({ number: 1, key: null });
  const [picking, setPicking] = useState(false);
  const [notice, setNotice] = useState<Notice | null>(null);
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const keysId = useId();
  const modeId = useId();
  const history = document.history;

  const change = useCallback(
    (update: (current: Raw) => Raw, label: string, options: ChangeOptions = {}): ChangeOutcome => {
      const outcome = document.change((current) => update(current as Raw), { label, ...(options.coalesce === undefined ? {} : { coalesce: options.coalesce }), ...(options.decided === true ? { decided: true } : {}) });
      // What was taken away is said where the person looks, with the way back beside it; a change that did nothing
      // took nothing away.
      const removal = typeof options.removal === "function" ? options.removal() : options.removal === true;
      setNotice(removal && outcome === "applied" ? { text: label, undo: true } : null);
      return outcome;
    },
    [document],
  );
  const undo = useCallback((): void => {
    const label = history.undoLabel ?? null;
    if (history.canUndo) {
      history.undo();
      setNotice({ text: label === null ? t("tilesetEdit.notice.undone") : t("tilesetEdit.notice.undoneLabel", { label }), undo: false });
    }
  }, [history, t]);
  const redo = useCallback((): void => {
    const label = history.redoLabel ?? null;
    if (history.canRedo) {
      history.redo();
      setNotice({ text: label === null ? t("tilesetEdit.notice.redone") : t("tilesetEdit.notice.redoneLabel", { label }), undo: false });
    }
  }, [history, t]);

  // A removal undone another way (the shell's Ctrl+Z from a field or button, the history) no longer offers its undo,
  // and says it was undone, so the button never takes back a different step.
  const shownNotice = notice === null
    ? null
    : notice.undo && history.undoLabel !== notice.text && history.redoLabel === notice.text
      ? t("tilesetEdit.notice.undoneLabel", { label: notice.text })
      : notice.text;

  // Undo and redo reach the editor also when the focus fell to the page, where the shell's own keys do not listen.
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent): void => {
      const target = event.target;
      if (target !== globalThis.document.body && target !== globalThis.document.documentElement) {
        return;
      }
      const key = event.key.toLowerCase();
      if (!(event.ctrlKey || event.metaKey) || event.altKey || (key !== "z" && key !== "y")) {
        return;
      }
      event.preventDefault();
      if (key === "y" || event.shiftKey) {
        redo();
      } else {
        undo();
      }
    };
    globalThis.addEventListener("keydown", onKeyDown);
    return () => globalThis.removeEventListener("keydown", onKeyDown);
  }, [undo, redo]);

  const width = usePaletteRoom(scrollRef, 32, 640);
  const shownZoom = Math.min(zoom ?? paletteZoom(tileset, width), maxPaletteZoom(tileset, width, window.devicePixelRatio || 1));

  // Ctrl and the wheel zoom the tiles, as the wheel zooms the map; the wheel alone scrolls them.
  useEffect(() => {
    const box = scrollRef.current;
    if (box === null) {
      return undefined;
    }
    const onWheel = (event: WheelEvent): void => {
      if (!event.ctrlKey) {
        return;
      }
      event.preventDefault();
      setZoom((current) => stepZoom(current ?? shownZoom, event.deltaY < 0 ? 1 : -1));
    };
    box.addEventListener("wheel", onWheel, { passive: false });
    return () => box.removeEventListener("wheel", onWheel);
  }, [shownZoom, setZoom]);
  const image = useCallback((ref: FileRef | null): CanvasImageSource | null => (ref === null ? null : images(ref)), [images]);

  // The tiles the inspector edits: the selection, or the tile under the cursor.
  const tiles = useMemo(() => (selection.length > 0 ? selection : chosen === null ? NO_TILES : [chosen]), [selection, chosen]);

  // Terrains: the set shown in the sheet, and the marks of a drag kept apart until it ends, so a drag is one step.
  const terrains = mode === "terrains";
  // The chosen set is followed through other people's reorders and removals, so the sheet, the panel and what is
  // typed in the panel's fields stay on the same set.
  const followedSet = useFollowedSet(content, setIndex, setSetIndex);
  const set = terrains && followedSet.index >= 0 ? terrainSetOf(content, followedSet.index) : null;
  const setKey = followedSet.key;
  // The chosen terrain as it stands now: still the one of that name, wherever removals moved it, or none when it is
  // gone, so the next mark never paints with a terrain the person did not choose.
  const color = ((): number | null => {
    if (set === null || colorChoice.number === 0) {
      return 0;
    }
    if (colorChoice.key === null) {
      return colorChoice.number <= set.names.length ? colorChoice.number : null;
    }
    return findTerrain(set, colorChoice.key);
  })();
  const setColor = (number: number, added?: { readonly name: string; readonly color: string }): void =>
    setColorChoice({ number, key: number === 0 ? null : added === undefined ? (set === null ? null : terrainKeyOf(set, number)) : (set === null ? null : newTerrainKey(set, added.name, terrainColor(added.color))) });
  // The key a new mark gets: the chosen terrain as it is now.
  const chosenKey = set === null || color === null || color === 0 ? null : terrainKeyOf(set, color);
  const [stroke, setStroke] = useState<Stroke>(NO_STROKE);
  const [pickCursor, setPickCursor] = useState<number | null>(null);
  const addingFrames = picking && chosen !== null && !terrains;
  const pickedFrames = useMemo(() => (addingFrames ? (tileset.tiles.get(chosen)?.animation ?? []) : []), [addingFrames, tileset, chosen]);

  const [collisionColor] = useCollisionColor();
  const decorate = useMemo(() => {
    if (set !== null) {
      return (context: CanvasRenderingContext2D, cell: PaletteCell, scale: number): void => {
        drawMarks(context, cell, set.type, withMarks(wangIdOf(content, set.index, cell.id), marksNow(set, stroke.get(cell.id)).marks), set.colors, 1.5 / scale);
      };
    }
    if (terrains) {
      return undefined;
    }
    const chosenSet = new Set(tiles.length > 1 ? tiles : []);
    const frameNumbers = new Map<number, number[]>();
    pickedFrames.forEach((frame, index) => frameNumbers.set(frame.tileId, [...(frameNumbers.get(frame.tileId) ?? []), index + 1]));
    const waiting = new Set(document.conflicts.flatMap((conflict) => (conflict.path[0] === "tiles" && typeof conflict.path[1] === "object" ? [Number(conflict.path[1].id)] : [])));
    return (context: CanvasRenderingContext2D, cell: PaletteCell, scale: number): void => {
      decorateTile(context, cell, scale, {
        tileset,
        stored: storedTile(content, cell.id),
        collision: collisionStyle(collisionColor),
        selected: chosenSet.has(cell.id),
        conflict: waiting.has(cell.id),
        frames: frameNumbers.get(cell.id) ?? null,
        picked: addingFrames && cell.id === pickCursor,
      });
    };
  }, [set, content, stroke, terrains, tiles, pickedFrames, tileset, addingFrames, pickCursor, document.conflicts, collisionColor]);

  // A terrain that is gone (another person removed it) marks nothing until the person chooses again.
  const markable = canEdit && set !== null && set.names.length > 0 && color !== null;
  // A drag withdrawn with Escape marks nothing more until the button is let go.
  const [withdrawn, setWithdrawn] = useState(false);
  const commitStroke = (marks: Stroke): void => {
    if (set === null || marks.size === 0) {
      return;
    }
    // Only the places the drag touched are written, over the tiles as they are now: what another person marked on
    // the same tiles meanwhile stays. Each mark is put in the terrain numbers of the set as it is now, so terrains
    // added or removed before it do not change it; a mark whose terrain is gone is left out, and the person is told.
    let gone = 0;
    for (const places of marks.values()) {
      gone += marksNow(set, places).gone;
    }
    let setGone = false;
    change((current) => {
      // The set as it is stored now, wherever another person's reorder moved it.
      const index = setKey === null ? null : findTerrainSet(current, setKey);
      const now = index === null ? null : terrainSetOf(current, index);
      if (index === null || now === null) {
        setGone = true;
        return current;
      }
      let next: Raw = current;
      for (const [tile, places] of marks) {
        next = setWangId(next, index, tile, withMarks(wangIdOf(next, index, tile), marksNow(now, places).marks));
      }
      return next;
    }, t("tilesetEdit.done.marked", { count: marks.size }));
    if (setGone) {
      setNotice({ text: t("tilesetEdit.notice.gone"), undo: false });
    } else if (gone > 0) {
      setNotice({ text: t("tilesetEdit.notice.marksGone", { count: gone }), undo: false });
    }
  };
  const onMark = (id: number, x: number, y: number, phase: "press" | "move" | "release", alt: boolean): void => {
    if (phase === "release") {
      // A release always ends the drag, whatever happened to the set or the terrain meanwhile.
      const marks = stroke;
      setStroke(NO_STROKE);
      if (withdrawn) {
        setWithdrawn(false);
        return;
      }
      if (!markable) {
        if (marks.size > 0) {
          setNotice({ text: t("tilesetEdit.notice.terrainGone"), undo: false });
        }
        return;
      }
      commitStroke(withPlace(marks, id, x, y, alt));
      return;
    }
    if (!markable) {
      return;
    }
    if (phase === "press") {
      setWithdrawn(false);
      setNotice(null);
      if (colorChoice.number !== 0 && colorChoice.key === null && chosenKey !== null) {
        // The first terrain, chosen by default, is pinned by its key once it marks, so it is followed like a click.
        setColorChoice({ number: chosenKey.number, key: chosenKey });
      }
      setStroke(withPlace(NO_STROKE, id, x, y, alt));
      return;
    }
    if (!withdrawn) {
      setStroke(withPlace(stroke, id, x, y, alt));
    }
  };
  /**
   * Adds the place a point names to a drag's marks.
   *
   * @param marks - the marks so far
   * @param id - the tile
   * @param x - where across the tile
   * @param y - where down the tile
   * @param alt - whether the mark takes the terrain away
   * @returns the marks with the place
   */
  function withPlace(marks: Stroke, id: number, x: number, y: number, alt: boolean): Stroke {
    if (set === null) {
      return marks;
    }
    const place = placeAt(set.type, x, y);
    if (place === null) {
      return marks;
    }
    // Alt takes marks away, as it takes away from a selection elsewhere.
    const mark: TerrainKey | 0 = alt ? 0 : (chosenKey ?? 0);
    const before = marks.get(id)?.get(place);
    if (before === mark || (before !== undefined && before !== 0 && mark !== 0 && before.number === mark.number && before.name === mark.name && before.color === mark.color && before.size === mark.size)) {
      return marks;
    }
    return new Map([...marks, [id, new Map([...(marks.get(id) ?? []), [place, mark]])]]);
  }
  const onMarkCancel = (): void => {
    if (stroke.size > 0) {
      setNotice({ text: t("tilesetEdit.notice.withdrawn"), undo: false });
    }
    setStroke(NO_STROKE);
    setWithdrawn(false);
  };
  const markWhole = (): void => {
    if (markable && chosen !== null) {
      const ids = wholeTile(set.type, color ?? 0);
      change((current) => {
        const index = setKey === null ? null : findTerrainSet(current, setKey);
        return index === null ? current : setWangId(current, index, chosen, ids.map((id) => (id > (terrainSetOf(current, index)?.names.length ?? 0) ? 0 : id)));
      }, t("tilesetEdit.done.marked", { count: 1 }));
    }
  };

  // While frames are added from the sheet, a cursor of its own walks the sheet; the animated tile stays chosen.
  const addFrame = (tile: number | null): void => {
    if (tile === null || chosen === null) {
      return;
    }
    // The frame goes after the frames stored at that moment, not after the ones the sheet showed.
    change((current) => {
      const frames = animationOf(current, chosen);
      return setAnimation(current, chosen, [...frames, { tileId: tile, duration: frames.at(-1)?.duration ?? 100 }]);
    }, t("tilesetEdit.done.animation", { id: chosen }));
  };
  const anchor = useRef<number | null>(null);
  const onCursor = (id: number, how: "key" | "range" | "click" | "mark"): void => {
    // The last input wins: a tile walked to with the keys shows, not the one the pointer rests on.
    setHover(null);
    // In the terrains, the click that ends a withdrawn drag must not take its notice away; a new press does.
    if (!terrains && how !== "click") {
      setNotice(null);
    }
    if (addingFrames) {
      setPickCursor(id);
      return;
    }
    setChosen(id);
    if (how === "key") {
      // The arrow keys alone choose one tile, as a click does.
      anchor.current = id;
      setSelection([id]);
    }
  };
  const onRange = (from: number, to: number, _done: boolean, byKey?: boolean): void => {
    // A drag over the sheet chooses a block from where it started; Shift and the arrows stretch the block from its
    // fixed anchor, the tile chosen first, as Shift and a click do.
    const start = byKey === true && anchor.current !== null ? anchor.current : from;
    anchor.current = start;
    setSelection(blockOf(tileset, start, to));
  };

  // Escape withdraws what is under way first, then lets go of the chosen tiles, as Escape clears a selection elsewhere.
  const onEscape = (): boolean => {
    if (stroke.size > 0) {
      setStroke(NO_STROKE);
      setWithdrawn(true);
      setNotice({ text: t("tilesetEdit.notice.withdrawn"), undo: false });
      return true;
    }
    if (picking) {
      setPicking(false);
      setNotice({ text: t("tilesetEdit.notice.pickingDone"), undo: false });
      return true;
    }
    if (chosen !== null || selection.length > 0) {
      setChosen(null);
      setSelection(NO_TILES);
      setPickCursor(null);
      anchor.current = null;
      return true;
    }
    return false;
  };
  // Escape works wherever the focus is in the editor, and on the page after a dialog closed: a field reverts its own
  // typing first and then hands the keys back to the sheet; elsewhere it withdraws and lets go, step by step.
  const rootRef = useRef<HTMLDivElement | null>(null);
  useEditorKeys(
    () => rootRef.current,
    (event) => {
      if (event.key !== "Escape") {
        return;
      }
      const palette = rootRef.current?.querySelector<HTMLElement>("[data-palette-scroll] [role=group][tabindex]") ?? null;
      if (isTextField(event.target)) {
        if (palette !== null) {
          event.preventDefault();
          palette.focus({ preventScroll: true });
        }
        return;
      }
      if (onEscape()) {
        event.preventDefault();
      }
    },
  );
  // A click says why it cannot do what the person may expect, never nothing; Shift and Ctrl or Cmd add to the tiles.
  const onClickSheet = (id: number, modifiers: { readonly shift: boolean; readonly toggle: boolean }): void => {
    if (addingFrames) {
      addFrame(id);
      return;
    }
    if (terrains) {
      if (!markable) {
        // The click that follows the release of a drag whose terrain went keeps the sentence that says so.
        const gone = t("tilesetEdit.notice.terrainGone");
        const why = !canEdit ? t("tilesetEdit.readOnly") : set === null ? t("tilesetEdit.notice.noSet") : set.names.length === 0 ? t("tilesetEdit.notice.noTerrain") : t("tilesetEdit.notice.chooseTerrain");
        setNotice((shown) => (shown?.text === gone ? shown : { text: why, undo: false }));
      }
      return;
    }
    setNotice(null);
    if (modifiers.toggle) {
      const current = tiles;
      const next = current.includes(id) ? current.filter((tile) => tile !== id) : [...current, id].sort((a, b) => a - b);
      setSelection(next);
      setChosen(next.includes(id) ? id : (next.at(-1) ?? null));
      anchor.current = id;
    } else if (modifiers.shift && anchor.current !== null) {
      setSelection(blockOf(tileset, anchor.current, id));
    } else {
      anchor.current = id;
      setSelection([id]);
    }
  };

  const shown = canEdit ? tiles : hover !== null ? [hover] : tiles;
  const modeButton = (value: Mode, label: string): ReactElement => (
    <button
      type="button"
      role="radio"
      aria-checked={mode === value}
      onClick={() => {
        setMode(value);
        setPicking(false);
        setNotice(null);
      }}
      className="inline-flex h-7 items-center rounded-[7px] px-2.5 text-ui text-text-secondary outline-none hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring aria-checked:bg-card aria-checked:font-medium aria-checked:text-foreground aria-checked:shadow-sm"
    >
      {label}
    </button>
  );

  // The terrain sets shown are the person's unsaved version while their conflict waits: the sheet says so with its frame.
  const sheetWaits = terrains && conflictsAt(document.conflicts, ["wangSets"]).length > 0;
  // The conflicts of what the panel shows; a probability waits in its own field.
  const panelConflicts = terrains
    ? conflictsAt(document.conflicts, ["wangSets"])
    : [
        ...shown.flatMap((tile) => conflictsAt(document.conflicts, ["tiles", { id: tile }])).filter((conflict) => !(shown.length === 1 && conflict.path.length === 3 && conflict.path[2] === "probability")),
        ...conflictsAt(document.conflicts, ["properties"]),
      ].filter((conflict, index, all) => all.findIndex((other) => other.id === conflict.id) === index);
  // Deciding the last conflict takes its buttons away: the focus stays in the panel instead of falling to the page.
  const detailsRef = useRef<HTMLElement>(null);
  const shownBefore = useRef(panelConflicts.length);
  useEffect(() => {
    if (panelConflicts.length < shownBefore.current && (globalThis.document.activeElement === null || globalThis.document.activeElement === globalThis.document.body)) {
      detailsRef.current?.focus();
    }
    shownBefore.current = panelConflicts.length;
  }, [panelConflicts.length]);

  return (
    <div ref={rootRef} className="flex min-h-0 flex-1 flex-col">
      <div className="flex min-h-10 shrink-0 items-center gap-2 border-b border-border/70 px-3 py-1">
        <div role="radiogroup" aria-labelledby={modeId} className="inline-flex shrink-0 items-center gap-0.5 rounded-[9px] bg-muted p-0.5">
          <span id={modeId} className="sr-only">
            {t("tilesetEdit.mode.label")}
          </span>
          {modeButton("tiles", t("tilesetEdit.mode.tiles"))}
          {modeButton("terrains", t("tilesetEdit.mode.terrains"))}
        </div>
        {canEdit ? (
          <span className="inline-flex shrink-0 items-center">
            <IconButton
              label={history.canUndo && (history.undoLabel ?? null) !== null ? t("tilesetEdit.undo.label", { label: history.undoLabel ?? "" }) : t("tilesetEdit.undo.plain")}
              icon={<Undo2 />}
              tooltip
              disabled={!history.canUndo}
              onClick={undo}
            />
            <IconButton
              label={history.canRedo && (history.redoLabel ?? null) !== null ? t("tilesetEdit.redo.label", { label: history.redoLabel ?? "" }) : t("tilesetEdit.redo.plain")}
              icon={<Redo2 />}
              tooltip
              disabled={!history.canRedo}
              onClick={redo}
            />
          </span>
        ) : null}
        {/* The bar's notice keeps its room, so saying something never moves the sheet or the inspector. */}
        <p role="status" aria-live="polite" className="flex min-w-0 flex-1 items-center gap-2 text-ui">
          {notice === null ? (
            <span className="min-w-0 truncate text-text-secondary">
              {tileset.columns === 0 && tileset.tiles.size > 0 ? `${t("tilesets.collection")} · ` : ""}
              {t("tileset.summary", { count: tileset.tileCount, width: tileset.tileWidth, height: tileset.tileHeight })}
            </span>
          ) : (
            <>
              <span className="min-w-0 truncate text-foreground">{shownNotice}</span>
              {notice.undo && history.undoLabel === notice.text ? (
                <button
                  type="button"
                  onClick={undo}
                  className="inline-flex h-7 shrink-0 items-center rounded-[7px] border border-border px-2 text-ui text-foreground outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
                >
                  {t("tilesetEdit.notice.undoAction")}
                </button>
              ) : null}
            </>
          )}
        </p>
        <IconButton label={t("tileset.zoomOut")} icon={<Minus />} tooltip onClick={() => setZoom(stepZoom(shownZoom, -1))} />
        <span className="figures w-14 text-center text-caption text-foreground">{t("tileset.zoom", { percent: zoomPercent(shownZoom) })}</span>
        <IconButton label={t("tileset.zoomIn")} icon={<Plus />} tooltip onClick={() => setZoom(stepZoom(shownZoom, 1))} />
      </div>
      {addingFrames ? (
        <div className="flex shrink-0 items-center gap-2 border-b border-border/70 bg-muted px-3 py-1.5 text-ui text-foreground">
          <span className="min-w-0 flex-1">{t("tilesetEdit.animation.addingTo", { id: chosen })}</span>
          <button
            type="button"
            onClick={() => {
              setPicking(false);
              setNotice({ text: t("tilesetEdit.notice.pickingDone"), undo: false });
            }}
            className="inline-flex h-7 shrink-0 items-center rounded-[7px] border border-border px-2 text-ui outline-none hover:bg-glass-hover focus-visible:ring-2 focus-visible:ring-ring"
          >
            {t("tilesetEdit.animation.done")}
          </button>
        </div>
      ) : null}
      <div className="flex min-h-0 flex-1">
        {/* The scroll bar's room stays reserved: the tiles' own bar coming or going never changes the room they lay out in. */}
        <div
          ref={scrollRef}
          data-palette-scroll=""
          data-conflict={sheetWaits ? "" : undefined}
          className={cn("flex min-h-0 min-w-0 flex-1 overflow-auto bg-muted p-4 [scrollbar-gutter:stable] [&>*]:m-auto", sheetWaits && "shadow-[inset_0_0_0_2px_var(--state-outdated-text)]")}
        >
          {tileset.tileCount === 0 && tileset.tiles.size === 0 ? (
            // A tileset without tiles asks for its image and tile size, as Tiled's New Tileset does.
            <SheetSetup tileset={tileset} documentName={summary.name} canEdit={canEdit} onChange={(update, label) => void change(update, label)} />
          ) : (
            <>
              <p id={keysId} className="sr-only">
                {markable ? t(`tilesetEdit.terrain.hint.${set.type}`) : terrains ? t("tilesets.paletteKeys") : t("tilesetEdit.tile.keys")}
              </p>
              <TilePalette
                tileset={tileset}
                image={image}
                zoom={shownZoom}
                width={width}
                cursor={addingFrames ? (pickCursor ?? chosen) : chosen}
                hover={hover}
                onHover={setHover}
                onCursor={onCursor}
                label={t("tilesets.palette", { name: tileset.name === "" ? summary.name : tileset.name })}
                describedBy={keysId}
                {...(decorate === undefined ? {} : { decorate })}
                {...(markable ? { onTake: markWhole } : {})}
                {...(terrains && canEdit && set !== null ? { onMark, onMarkCancel } : {})}
                {...(addingFrames ? { onTake: () => addFrame(pickCursor ?? chosen) } : {})}
                {...(!terrains && !addingFrames ? { onRange } : {})}
                onClickTile={onClickSheet}
                onEscape={onEscape}
              />
            </>
          )}
        </div>
        <FieldConflicts.Provider value={document.conflicts}>
        <KeptDrafts>
        <aside ref={detailsRef} tabIndex={-1} aria-label={t("tileset.details")} className="flex w-[22rem] shrink-0 flex-col gap-4 overflow-y-auto border-s border-border/70 bg-card px-4 py-3">
          {!canEdit ? <p className="text-caption text-text-secondary">{t("tilesetEdit.readOnly")}</p> : null}
          <ConflictNotices conflicts={panelConflicts} />
          <KeptDraftList />
          {terrains ? (
            <TerrainPanel content={content} canEdit={canEdit} set={followedSet} onSet={setSetIndex} color={color ?? -1} onColor={setColor} tile={chosen} change={change} />
          ) : (
            <>
              <section className="flex flex-col gap-3" aria-live={canEdit ? undefined : "polite"}>
                {shown.length === 0 ? (
                  <p className="text-ui text-text-secondary">{canEdit ? t("tilesetEdit.tile.choose") : t("tilesets.hover")}</p>
                ) : (
                  <TileEditor
                    key={shown.join(",")}
                    content={content}
                    tileset={tileset}
                    documentId={summary.id}
                    ids={shown}
                    image={image}
                    schemas={schemas}
                    canEdit={canEdit}
                    change={change}
                    picking={picking}
                    onPicking={setPicking}
                  />
                )}
              </section>
              <section className="flex flex-col gap-1.5 border-t border-border/70 pt-3">
                <h2 className="text-caption font-medium text-text-secondary">{t("tileset.tilesetProperties")}</h2>
                <TilesetPropertiesEditor content={content} schemas={schemas} canEdit={canEdit} change={change} />
              </section>
            </>
          )}
        </aside>
        </KeptDrafts>
        </FieldConflicts.Provider>
      </div>
    </div>
  );
}

/** What the sheet shows on a tile beside the tile itself. */
interface TileMarks {
  /** The tileset. */
  readonly tileset: TilesetJson;
  /** The stored tile, or `undefined`. */
  readonly stored: Raw | undefined;
  /** How collision is painted, in the person's color. */
  readonly collision: CollisionStyle;
  /** Whether it is one of several chosen tiles. */
  readonly selected: boolean;
  /** The numbers of the frames that show it while frames are added, or `null`. */
  readonly frames: readonly number[] | null;
  /** Whether the frame cursor is on it. */
  readonly picked: boolean;
  /** Whether it shows the person's unsaved version of a conflict. */
  readonly conflict: boolean;
}

/**
 * Draws over a tile of the sheet what it carries: its collision shapes, a mark for an animation, the selection of
 * several tiles, a frame for a tile that shows the person's unsaved version of a conflict, and while frames are added
 * the frames that show it.
 *
 * @param context - the palette's context
 * @param cell - the tile's place
 * @param scale - device pixels per unzoomed pixel
 * @param marks - what to show
 */
function decorateTile(context: CanvasRenderingContext2D, cell: PaletteCell, scale: number, marks: TileMarks): void {
  const { tileset, stored } = marks;
  const line = 1 / scale;
  const shapes = ((stored?.collision as Raw | undefined)?.objects ?? []) as readonly Raw[];
  if (shapes.length > 0) {
    // Shapes are in the tile's own pixels; a collection draws a tile's image at the bottom of its cell.
    const own = tileset.columns === 0 ? tileset.tiles.get(cell.id)?.image : undefined;
    const ownWidth = own !== undefined && own !== null && own.width > 0 ? own.width : cell.width;
    const ownHeight = own !== undefined && own !== null && own.height > 0 ? own.height : cell.height;
    const fit = Math.min(1, cell.width / ownWidth, cell.height / ownHeight);
    const left = cell.x;
    const top = cell.y + cell.height - ownHeight * fit;
    context.save();
    for (const shape of shapes) {
      const n = (key: string): number => (typeof shape[key] === "number" ? (shape[key] as number) : 0);
      context.beginPath();
      if (shape.shape === "ellipse") {
        context.ellipse(left + (n("x") + n("width") / 2) * fit, top + (n("y") + n("height") / 2) * fit, Math.max(0.1, (n("width") / 2) * fit), Math.max(0.1, (n("height") / 2) * fit), 0, 0, Math.PI * 2);
      } else {
        context.rect(left + n("x") * fit, top + n("y") * fit, n("width") * fit, n("height") * fit);
      }
      // In the person's collision color, with a halo that stands apart from it, so it reads on any art.
      paintCollision(context, marks.collision, line * 0.75, { fill: true });
    }
    context.restore();
  }
  const animated = Array.isArray(stored?.animation) && stored.animation.length > 0;
  if (animated) {
    // A small play mark in the tile's top right corner, on a light ground so it reads on any art.
    const size = Math.min(cell.width, cell.height, 14 / scale + 4) * 0.45;
    const x = cell.x + cell.width - size - 2 * line;
    const y = cell.y + 2 * line;
    context.fillStyle = "#ffffff";
    context.fillRect(x - line, y - line, size + 2 * line, size + 2 * line);
    context.beginPath();
    context.moveTo(x + size * 0.25, y + size * 0.15);
    context.lineTo(x + size * 0.85, y + size * 0.5);
    context.lineTo(x + size * 0.25, y + size * 0.85);
    context.closePath();
    context.fillStyle = "#101418";
    context.fill();
  }
  const accent = getComputedStyle(context.canvas).getPropertyValue("--primary").trim() || "#145ec1";
  if (marks.conflict) {
    // A tile that shows the person's unsaved version of a conflict: a dashed frame in the outdated hue, over a dark line
    // so it reads on any art.
    const outdated = getComputedStyle(context.canvas).getPropertyValue("--state-outdated-text").trim() || "#b45309";
    const inset = 1.5 * line;
    context.save();
    context.lineWidth = 3 * line;
    context.strokeStyle = "#101418";
    context.strokeRect(cell.x + inset, cell.y + inset, cell.width - 2 * inset, cell.height - 2 * inset);
    context.setLineDash([3 * line, 2 * line]);
    context.lineWidth = 2 * line;
    context.strokeStyle = outdated;
    context.strokeRect(cell.x + inset, cell.y + inset, cell.width - 2 * inset, cell.height - 2 * inset);
    context.restore();
  }
  if (marks.selected) {
    // A chosen tile reads on any art: a tint of the accent, and an outline of a dark and a light line, one of which
    // stands out from whatever the tile shows by well over 3:1.
    context.fillStyle = accent;
    context.globalAlpha = 0.35;
    context.fillRect(cell.x, cell.y, cell.width, cell.height);
    context.globalAlpha = 1;
    const inset = 1.5 * line;
    context.lineWidth = 3 * line;
    context.strokeStyle = "#101418";
    context.strokeRect(cell.x + inset, cell.y + inset, cell.width - 2 * inset, cell.height - 2 * inset);
    context.lineWidth = 1.5 * line;
    context.strokeStyle = "#ffffff";
    context.strokeRect(cell.x + inset, cell.y + inset, cell.width - 2 * inset, cell.height - 2 * inset);
  }
  if (marks.frames !== null || marks.picked) {
    context.save();
    context.setLineDash([4 * line, 3 * line]);
    context.lineWidth = 2 * line;
    context.strokeStyle = accent;
    context.strokeRect(cell.x + line, cell.y + line, cell.width - 2 * line, cell.height - 2 * line);
    context.restore();
    if (marks.frames !== null) {
      const text = marks.frames.join(",");
      context.font = `600 ${String(11 * line)}px sans-serif`;
      context.textBaseline = "top";
      const w = context.measureText(text).width + 4 * line;
      context.fillStyle = accent;
      context.fillRect(cell.x + 2 * line, cell.y + 2 * line, w, 13 * line);
      context.fillStyle = "#ffffff";
      context.fillText(text, cell.x + 4 * line, cell.y + 3 * line);
    }
  }
}
