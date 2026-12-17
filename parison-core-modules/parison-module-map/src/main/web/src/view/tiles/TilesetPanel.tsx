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
 * The tileset dock: the tilesets the map uses, found by name, and the tiles of one, with the details of the tile under
 * the pointer or the cursor. For those who paint, a click takes a tile as the stamp and a drag over the sheet takes a
 * block of tiles; on the keyboard, Shift and the arrows stretch a block and Enter takes it.
 *
 * @packageDocumentation
 */

import { openDocument, useViewState } from "@parison/module-sdk";
import { IconButton, Input, Select } from "@parison/ui";
import { PencilLine, Search } from "lucide-react";
import { useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { TilesetJson } from "../../model/head.ts";
import { tilesetOfUse } from "../../model/scene.ts";
import { tilesetName } from "../../model/tiles.ts";
import { messages } from "../../messages.ts";
import { useMapView } from "../context.ts";
import { TileDetails } from "../inspector/TileDetails.tsx";
import { usePaletteRoom } from "./paletteRoom.ts";
import { TilePalette } from "./TilePalette.tsx";
import { sheetStamp } from "../../edit/stamp.ts";
import { useEditingState } from "../../edit/useEditing.ts";

/**
 * The tileset dock.
 *
 * @returns the panel
 */
export function TilesetPanel(): ReactElement {
  const t = messages.useT();
  const { head, tilesets, image } = useMapView();
  const [query, setQuery] = useState("");
  const [chosen, setChosen] = useViewState<number>("tilesetIndex", 0);
  // The tile cursor and the hovered tile belong to the tileset they were set in.
  const [cursorOf, setCursorOf] = useState<{ readonly tileset: number; readonly id: number } | null>(null);
  const [hoverOf, setHoverOf] = useState<{ readonly tileset: number; readonly id: number | null } | null>(null);
  const cursor = cursorOf?.tileset === chosen ? cursorOf.id : null;
  const hover = hoverOf?.tileset === chosen ? hoverOf.id : null;
  const setCursor = (id: number): void => {
    // The last input wins: a tile walked to with the keys shows, not the one the pointer rests on.
    setHoverOf(null);
    setCursorOf({ tileset: chosen, id });
  };
  const setHover = (id: number | null): void => setHoverOf({ tileset: chosen, id });
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const width = usePaletteRoom(scrollRef, 16, 280);
  const keysId = useId();
  const pickId = useId();
  const editing = useEditingState();
  // The block of tiles being chosen as the stamp, in the tileset it was chosen in.
  const [rangeOf, setRangeOf] = useState<{ readonly tileset: number; readonly from: number; readonly to: number } | null>(null);
  const range = editing.enabled && rangeOf?.tileset === chosen ? rangeOf : null;

  const entries = useMemo(
    () =>
      head.tilesets.map((use, index) => {
        const tileset = tilesetOfUse(use.embedded, use.document === null ? undefined : tilesets.get(use.document));
        return { index, use, tileset, name: tilesetName(use, tileset), missing: use.embedded === null && use.document === null };
      }),
    [head.tilesets, tilesets],
  );
  const matching = entries.filter((entry) => entry.name.toLocaleLowerCase().includes(query.trim().toLocaleLowerCase()));
  const current = entries[chosen] ?? entries[0];

  if (entries.length === 0) {
    return <p className="px-3 py-4 text-ui text-text-secondary">{t("tilesets.none")}</p>;
  }

  const tileset: TilesetJson | null = current?.tileset ?? null;
  const take = (from: number, to: number): void => {
    if (tileset === null || current === undefined) {
      return;
    }
    editing.setStamp(sheetStamp(current.use.firstGid, tileset.columns, from, to, tileset.tileCount));
  };
  const zoom = tileset === null ? 1 : paletteZoom(tileset, width);
  const shownTile = hover ?? cursor;

  return (
    <div className="flex min-h-0 flex-1 flex-col">
      <div className="flex flex-col gap-2 border-b border-border/70 px-3 py-2">
        <div role="search" className="relative">
          <Search aria-hidden className="pointer-events-none absolute start-2.5 top-1/2 size-4 -translate-y-1/2 text-text-secondary" />
          <Input value={query} onChange={(event) => setQuery(event.target.value)} placeholder={t("tilesets.search")} aria-label={t("tilesets.search")} className="h-8 ps-8" />
        </div>
        {matching.length === 0 ? (
          <p className="text-caption text-text-secondary">{t("tilesets.noMatch", { query: query.trim() })}</p>
        ) : (
          <div className="flex items-center gap-2">
            <label htmlFor={pickId} className="sr-only">
              {t("tilesets.pick")}
            </label>
            <div className="min-w-0 flex-1">
              <Select
                id={pickId}
                className="w-full"
                value={String(matching.some((entry) => entry.index === current?.index) ? current?.index : matching[0]?.index ?? 0)}
                onValueChange={(value) => setChosen(Number(value))}
                options={matching.map((entry) => ({
                  value: String(entry.index),
                  label: entry.name,
                  description: entry.tileset === null ? (entry.missing ? t("tilesets.missing") : t("tilesets.loading")) : entry.tileset.columns === 0 ? t("tilesets.collection") : t("tilesets.count", { count: entry.tileset.tileCount }),
                }))}
              />
            </div>
            {current !== undefined && current.use.document !== null && current.use.embedded === null ? (
              <IconButton
                label={t("tilesets.edit", { name: current.name })}
                icon={<PencilLine />}
                tooltip
                onClick={() => openDocument(current.use.document ?? "", { intent: cursor === null ? {} : { tile: String(cursor) } })}
              />
            ) : null}
          </div>
        )}
      </div>
      <div ref={scrollRef} data-palette-scroll="" className="relative min-h-0 flex-1 overflow-auto p-2">
        {current === undefined ? null : tileset === null ? (
          <p className="px-1 py-2 text-ui text-text-secondary">{current.missing ? t("tilesets.missing") : t("tilesets.loading")}</p>
        ) : (
          <>
            <p id={keysId} className="sr-only">
              {editing.enabled ? t("tilesets.paletteKeysPaint") : t("tilesets.paletteKeys")}
            </p>
            <TilePalette
              tileset={tileset}
              image={(ref) => image(ref) as CanvasImageSource | null}
              zoom={zoom}
              width={width}
              cursor={cursor}
              hover={hover}
              onHover={setHover}
              onCursor={setCursor}
              label={t("tilesets.palette", { name: current.name })}
              describedBy={keysId}
              {...(editing.enabled
                ? {
                    range,
                    onRange: (from: number, to: number, done: boolean) => {
                      setRangeOf({ tileset: chosen, from, to });
                      if (done) {
                        take(from, to);
                      }
                    },
                    onTake: () => {
                      if (range !== null) {
                        take(range.from, range.to);
                      } else if (cursor !== null) {
                        setRangeOf({ tileset: chosen, from: cursor, to: cursor });
                        take(cursor, cursor);
                      }
                    },
                  }
                : {})}
            />
          </>
        )}
      </div>
      <div className="relative max-h-[40%] overflow-y-auto border-t border-border/70 px-3 py-2.5" aria-live="polite">
        {tileset === null || shownTile === null ? (
          <p className="text-caption text-text-secondary">{t("tilesets.hover")}</p>
        ) : (
          <>
            <TileDetails tileset={tileset} id={shownTile} />
            {current !== undefined && current.use.document !== null && current.use.embedded === null ? (
              <button
                type="button"
                onClick={() => openDocument(current.use.document ?? "", { intent: { tile: String(shownTile) } })}
                className="mt-1.5 inline-flex h-7 items-center gap-1.5 rounded-[7px] px-2 text-ui text-text-secondary outline-none hover:bg-glass-hover hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring [&_svg]:size-4"
              >
                <PencilLine aria-hidden />
                {t("tilesets.editTile", { id: shownTile })}
              </button>
            ) : null}
          </>
        )}
      </div>
    </div>
  );
}

/**
 * Returns the zoom that shows a tileset's sheet across the panel: whole multiples for pixel art that fits at 1:1 or
 * more, a fraction for a sheet wider than the panel, and never above 4.
 *
 * @param tileset - the tileset
 * @param width - the room across, in CSS pixels
 * @returns the zoom
 */
export function paletteZoom(tileset: TilesetJson, width: number): number {
  if (tileset.columns === 0) {
    return Math.min(2, Math.max(0.5, Math.floor((width / Math.max(1, tileset.tileWidth * 4)) * 2) / 2));
  }
  const sheet = tileset.margin * 2 + tileset.columns * tileset.tileWidth + Math.max(0, tileset.columns - 1) * tileset.spacing;
  const fit = width / Math.max(1, sheet);
  return fit >= 1 ? Math.min(4, Math.floor(fit)) : Math.max(0.25, fit);
}
