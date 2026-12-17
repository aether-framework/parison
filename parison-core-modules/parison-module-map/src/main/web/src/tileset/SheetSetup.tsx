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
 * The first step of a tileset without tiles: the image its tiles are cut from and the size of one tile.
 *
 * @remarks
 * A tileset made in Parison starts empty. Without this step a person who knows Tiled's "New Tileset" dialog finds a
 * sheet that says it has no tiles and nothing that adds any. The form asks what that dialog asks (the image, the tile
 * size, the margin around the tiles and the spacing between them), says how many tiles that makes, and cuts them in
 * one step the person can undo.
 *
 * @packageDocumentation
 */

import { useAsset, useAssetActions } from "@parison/module-sdk";
import type { AssetRef } from "@parison/module-sdk";
import { Button, Input, Label } from "@parison/ui";
import { ImagePlus } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import type { TilesetJson } from "../model/head.ts";
import { messages } from "../messages.ts";
import type { Raw } from "./edits.ts";

/**
 * How a sheet of a size divides into tiles.
 *
 * @param size - the image's width or height in pixels
 * @param tile - the tile's width or height
 * @param margin - the pixels around the tiles
 * @param spacing - the pixels between tiles
 * @returns how many whole tiles fit along that side, as Tiled counts them
 */
export function tilesAlong(size: number, tile: number, margin: number, spacing: number): number {
  if (tile <= 0 || size <= 0) {
    return 0;
  }
  return Math.max(0, Math.floor((size - 2 * margin + spacing) / (tile + spacing)));
}

/**
 * The properties of {@link SheetSetup}.
 */
export interface SheetSetupProps {
  /** The tileset, for the tile size it starts from. */
  readonly tileset: TilesetJson;
  /** The document's name, which a tileset without a name of its own takes, as Tiled writes one into every file. */
  readonly documentName: string;
  /** Whether the person may change the tileset. */
  readonly canEdit: boolean;
  /**
   * Changes the tileset as one step the person can undo.
   *
   * @param update - the change of the stored content
   * @param label - what the step is called in the undo history
   */
  readonly onChange: (update: (current: Raw) => Raw, label: string) => void;
}

/**
 * Reads a whole number of pixels a field holds.
 *
 * @param text - what the field holds
 * @param least - the smallest value allowed
 * @returns the number, or `null` when the text is not one or is below `least`
 */
function pixels(text: string, least: number): number | null {
  const value = Number(text.trim());
  return text.trim() !== "" && Number.isInteger(value) && value >= least ? value : null;
}

/**
 * Asks for the image and the tile size of a tileset without tiles, and cuts the tiles from it.
 *
 * @param props - the tileset, its document's name, whether it may change, and how it changes
 * @returns the form, or a sentence for a person who cannot change the tileset
 */
export function SheetSetup({ tileset, documentName, canEdit, onChange }: SheetSetupProps): ReactElement {
  const t = messages.useT();
  const { pickAsset } = useAssetActions();
  const [picked, setPicked] = useState<AssetRef | null>(null);
  const asset = useAsset(picked);
  const [width, setWidth] = useState(String(tileset.tileWidth));
  const [height, setHeight] = useState(String(tileset.tileHeight));
  const [margin, setMargin] = useState(String(tileset.margin));
  const [spacing, setSpacing] = useState(String(tileset.spacing));
  const [tried, setTried] = useState(false);
  const titleId = useId();
  const resultId = useId();
  const ids = { width: useId(), height: useId(), margin: useId(), spacing: useId() };

  if (!canEdit) {
    return <p className="max-w-prose text-ui text-text-secondary">{t("tilesetEdit.setup.readOnly")}</p>;
  }

  const info = asset.status === "available" ? asset.asset : null;
  const imageWidth = info?.width ?? 0;
  const imageHeight = info?.height ?? 0;
  const size = { width: pixels(width, 1), height: pixels(height, 1), margin: pixels(margin, 0), spacing: pixels(spacing, 0) };
  const valid = size.width !== null && size.height !== null && size.margin !== null && size.spacing !== null;
  const columns = valid ? tilesAlong(imageWidth, size.width ?? 0, size.margin ?? 0, size.spacing ?? 0) : 0;
  const rows = valid ? tilesAlong(imageHeight, size.height ?? 0, size.margin ?? 0, size.spacing ?? 0) : 0;
  const count = columns * rows;
  const problem = info === null ? t("tilesetEdit.setup.needImage") : valid && count === 0 ? t("tilesetEdit.setup.tooSmall") : null;

  const choose = async (): Promise<void> => {
    const ref = await pickAsset({ kind: "image", title: t("tilesetEdit.setup.pickTitle"), current: picked });
    if (ref !== null) {
      setPicked(ref);
    }
  };

  const apply = (): void => {
    setTried(true);
    if (info === null || !valid || count === 0 || picked === null) {
      return;
    }
    onChange(
      (current) => ({
        ...current,
        name: typeof current.name === "string" && current.name !== "" ? current.name : documentName,
        tileWidth: size.width,
        tileHeight: size.height,
        margin: size.margin,
        spacing: size.spacing,
        columns,
        tileCount: count,
        image: { source: info.name, file: { asset: picked.asset }, width: imageWidth, height: imageHeight, variants: [] },
      }),
      t("tilesetEdit.setup.applied", { count, name: info.name }),
    );
  };

  const field = (key: keyof typeof ids, value: string, set: (text: string) => void, least: number): ReactElement => (
    <div className="flex flex-col gap-1.5">
      <Label htmlFor={ids[key]}>{t(`tilesetEdit.setup.${key === "width" ? "tileWidth" : key === "height" ? "tileHeight" : key}`)}</Label>
      <div className="flex items-center gap-1.5">
        <Input
          id={ids[key]}
          inputMode="numeric"
          value={value}
          aria-invalid={pixels(value, least) === null ? true : undefined}
          aria-describedby={resultId}
          onChange={(event) => set(event.target.value)}
          className="w-20 font-mono tabular-nums"
        />
        <span aria-hidden className="text-caption text-muted-foreground">
          {t("tilesetEdit.setup.pixels")}
        </span>
      </div>
    </div>
  );

  return (
    <form
      aria-labelledby={titleId}
      className="flex w-full max-w-md flex-col gap-5 rounded-[12px] border border-border bg-background p-5"
      onSubmit={(event) => {
        event.preventDefault();
        apply();
      }}
    >
      <div className="flex flex-col gap-1">
        <h2 id={titleId} className="text-heading font-semibold text-balance">
          {t("tilesetEdit.setup.title")}
        </h2>
        <p className="text-ui text-pretty text-text-secondary">{t("tilesetEdit.setup.intro")}</p>
      </div>
      <div className="flex flex-col gap-1.5">
        <span className="text-ui font-medium">{t("tilesetEdit.setup.image")}</span>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="button" variant="secondary" size="sm" onClick={() => void choose()}>
            <ImagePlus aria-hidden className="size-4" />
            {picked === null ? t("tilesetEdit.setup.chooseImage") : t("tilesetEdit.setup.chooseOther")}
          </Button>
          <span className="text-ui text-pretty text-text-secondary">
            {info === null ? t("tilesetEdit.setup.noImage") : t("tilesetEdit.setup.imageSize", { name: info.name, width: imageWidth, height: imageHeight })}
          </span>
        </div>
      </div>
      <div className="grid grid-cols-2 gap-4">
        {field("width", width, setWidth, 1)}
        {field("height", height, setHeight, 1)}
        {field("margin", margin, setMargin, 0)}
        {field("spacing", spacing, setSpacing, 0)}
      </div>
      <p id={resultId} role="status" className={problem !== null && tried ? "text-ui text-state-problem-text" : "text-ui text-text-secondary"}>
        {problem ?? t("tilesetEdit.setup.result", { count, columns })}
      </p>
      <div>
        <Button type="submit" aria-describedby={resultId}>
          {t("tilesetEdit.setup.apply")}
        </Button>
      </div>
    </form>
  );
}
