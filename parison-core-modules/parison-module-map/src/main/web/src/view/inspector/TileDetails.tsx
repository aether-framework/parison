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
 * The details of one tile of a tileset: its id, class, animation and properties.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import type { TilesetJson } from "../../model/head.ts";
import { messages } from "../../messages.ts";
import { PropertyList } from "./Properties.tsx";

/**
 * Shows a tile's details.
 *
 * @param props - the tileset and the tile's local id
 * @returns the details
 */
export function TileDetails({ tileset, id }: { readonly tileset: TilesetJson; readonly id: number }): ReactElement {
  const t = messages.useT();
  const tile = tileset.tiles.get(id);
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-baseline justify-between gap-2">
        <h2 className="text-ui font-medium text-foreground">{t("tilesets.tile", { id })}</h2>
        {tile !== undefined && tile.type !== "" ? <span className="min-w-0 truncate text-caption text-text-secondary">{tile.type}</span> : null}
      </div>
      {tile !== undefined && tile.animation.length > 0 ? <p className="text-caption text-text-secondary">{t("tilesets.animated", { count: tile.animation.length })}</p> : null}
      {tile === undefined || (tile.type === "" && tile.properties.length === 0) ? (
        <p className="text-caption text-text-secondary">{t("tilesets.noDetails")}</p>
      ) : (
        <PropertyList properties={tile.properties} empty={t("inspector.noProperties")} />
      )}
    </div>
  );
}
