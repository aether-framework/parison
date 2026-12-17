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
 * The bar above the map: the variant switch (seasons and the like), the person's saved views, the chunk grid, and
 * what other modules add: their view settings, their overlays and their actions.
 *
 * @packageDocumentation
 */

import { usePreference } from "@parison/module-sdk";
import { Button, Dialog, DropdownMenu, Input, Label, Select } from "@parison/ui";
import { Bookmark, ChevronDown, Grid3x3, MapPin, Trash2 } from "lucide-react";
import { useId, useLayoutEffect, useRef, useState } from "react";
import type { FormEvent, ReactElement } from "react";

import type { VariantDimensionJson } from "../model/head.ts";
import { CommandMenu, ContributedSettings, OverlayMenu } from "../extend/ExtensionBar.tsx";
import { messages } from "../messages.ts";
import { MAX_VIEW_NAME, MAX_VIEWS_PER_MAP, preferences, withViews } from "../preferences.ts";
import type { NamedView } from "../preferences.ts";
import type { VariantSelection } from "../render/layers/tiles.ts";
import { useMapView } from "./context.ts";
import type { ChunkGridSetting } from "./MapView.tsx";

/** The block sizes the chunk grid offers besides the map's own. */
const GRID_SIZES: readonly number[] = [16, 32, 64];

/** The properties of {@link ViewBar}. */
export interface ViewBarProps {
  /** The map's variant dimensions. */
  readonly variants: readonly VariantDimensionJson[];
  /** The chosen value per dimension. */
  readonly chosen: VariantSelection;
  /**
   * Chooses a value of a dimension.
   *
   * @param dimension - the dimension
   * @param value - the value
   */
  readonly onChoose: (dimension: string, value: string) => void;
  /**
   * Chooses the values of every dimension at once, as a saved view does.
   *
   * @param values - the value per dimension
   */
  readonly onApplyVariants: (values: Readonly<Record<string, string>>) => void;
  /** The chunk grid. */
  readonly grid: ChunkGridSetting;
  /** The chunk size the map's editor settings name, or 0. */
  readonly defaultGridSize: number;
  /**
   * Changes the chunk grid.
   *
   * @param grid - the new setting
   */
  readonly onGrid: (grid: ChunkGridSetting) => void;
  /** Whether the simple view is on: places first, layers of objects and data folded away. */
  readonly simple: boolean;
  /**
   * Turns the simple view on or off.
   *
   * @param simple - whether it is on
   */
  readonly onSimple: (simple: boolean) => void;
}

/**
 * The bar above the map.
 *
 * @param props - the variants, the chunk grid and their changes
 * @returns the bar
 */
export function ViewBar(props: ViewBarProps): ReactElement {
  const t = messages.useT();
  const { grid, onGrid, defaultGridSize } = props;
  const sizes = [...new Set([...(defaultGridSize > 0 ? [defaultGridSize] : []), ...GRID_SIZES])];
  return (
    <div className="flex min-h-10 shrink-0 flex-wrap items-center gap-x-2 gap-y-1 border-b border-border/70 px-2 py-1">
      {props.variants.map((dimension) => (
        <VariantSwitch key={dimension.id} dimension={dimension} value={props.chosen.get(dimension.id) ?? dimension.base} onChoose={props.onChoose} />
      ))}
      <SavedViews chosen={props.chosen} onApplyVariants={props.onApplyVariants} />
      <Button
        type="button"
        variant="tertiary"
        size="sm"
        aria-pressed={props.simple}
        onClick={() => props.onSimple(!props.simple)}
        className="h-8 gap-1.5 px-2 aria-pressed:bg-glass-selected aria-pressed:text-foreground"
        title={t("face.simpleHint")}
      >
        <MapPin aria-hidden className="size-4" />
        <span>{t("face.simple")}</span>
      </Button>
      <ContributedSettings />
      <div className="ms-auto flex items-center gap-1">
        <CommandMenu />
        <OverlayMenu />
      </div>
      <div className="flex items-center">
        <Button
          type="button"
          variant="tertiary"
          size="sm"
          aria-pressed={grid.on}
          onClick={() => onGrid({ ...grid, on: !grid.on })}
          className="h-8 gap-1.5 rounded-e-none px-2 aria-pressed:bg-glass-selected aria-pressed:text-foreground"
          title={`${t("grid.toggle")} (${t("grid.toggleKey")})`}
        >
          <Grid3x3 aria-hidden className="size-4" />
          <span>{t("grid.toggle")}</span>
        </Button>
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <Button type="button" variant="tertiary" size="sm" className="h-8 rounded-s-none px-1.5" aria-label={t("grid.size", { width: grid.size, height: grid.size })}>
              <span className="figures text-caption text-text-secondary">{grid.size}</span>
              <ChevronDown aria-hidden className="size-3.5" />
            </Button>
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="end" className="min-w-56">
            <DropdownMenu.RadioGroup value={String(grid.size)} onValueChange={(value) => onGrid({ on: true, size: Number(value) })}>
              {sizes.map((size) => (
                <DropdownMenu.RadioItem key={size} value={String(size)}>
                  {size === defaultGridSize ? t("grid.fromMap", { width: size, height: size }) : t("grid.size", { width: size, height: size })}
                </DropdownMenu.RadioItem>
              ))}
            </DropdownMenu.RadioGroup>
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      </div>
    </div>
  );
}

/**
 * The switch of one variant dimension, such as the season.
 *
 * @param props - the dimension, its chosen value and the change
 * @returns the switch
 */
function VariantSwitch(props: { readonly dimension: VariantDimensionJson; readonly value: string; readonly onChoose: (dimension: string, value: string) => void }): ReactElement {
  const t = messages.useT();
  const { dimension, value, onChoose } = props;
  const id = useId();
  const name = dimension.name === "" ? dimension.id : dimension.name;
  return (
    <div className="flex items-center gap-1.5">
      <label htmlFor={id} className="text-caption text-text-secondary">
        {t("variant.label", { name })}
      </label>
      <div className="w-36">
        <Select id={id} className="w-full" value={value} onValueChange={(next) => onChoose(dimension.id, next)} options={dimension.values.map((option) => ({ value: option, label: option }))} />
      </div>
    </div>
  );
}

/**
 * The person's saved views of this map: go to one, save the current view, remove one.
 *
 * @param props - the chosen variants and how a view applies its own
 * @returns the menu and the dialog that names a new view
 */
function SavedViews(props: { readonly chosen: VariantSelection; readonly onApplyVariants: (values: Readonly<Record<string, string>>) => void }): ReactElement {
  const t = messages.useT();
  const { stage, documentId } = useMapView();
  const [all, setAll] = usePreference(preferences.views);
  const views = all[documentId] ?? [];
  // Edits build on the newest value, also when two follow each other before the next render.
  const latest = useRef(all);
  useLayoutEffect(() => {
    latest.current = all;
  }, [all]);
  const store = (next: readonly NamedView[]): void => {
    const value = withViews(latest.current, documentId, next);
    latest.current = value;
    setAll(value);
  };
  const [naming, setNaming] = useState(false);
  const [name, setName] = useState("");
  const fieldId = useId();

  const go = (view: NamedView): void => {
    props.onApplyVariants(view.variants);
    stage.centerOn({ x: view.x, y: view.y }, view.zoom);
  };
  const remove = (view: NamedView): void => {
    store((latest.current[documentId] ?? []).filter((candidate) => candidate !== view));
  };
  const save = (event: FormEvent): void => {
    event.preventDefault();
    const camera = stage.camera;
    if (camera === null) {
      return;
    }
    const size = stage.viewSize;
    const chosenName = (name.trim() === "" ? t("views.unnamed", { number: views.length + 1 }) : name.trim()).slice(0, MAX_VIEW_NAME);
    const view: NamedView = {
      name: chosenName,
      x: Math.round(camera.x + size.width / 2 / camera.zoom),
      y: Math.round(camera.y + size.height / 2 / camera.zoom),
      zoom: camera.zoom,
      variants: Object.fromEntries(props.chosen),
    };
    // No "saved" notice: the list shows the view at once, and the shell tells the person if the server refuses it.
    store([...(latest.current[documentId] ?? []), view]);
    setNaming(false);
    setName("");
  };
  const full = views.length >= MAX_VIEWS_PER_MAP;

  return (
    <>
      <DropdownMenu.Root>
        <DropdownMenu.Trigger asChild>
          <Button type="button" variant="tertiary" size="sm" className="h-8 gap-1.5 px-2" aria-label={t("views.menu")}>
            <Bookmark aria-hidden className="size-4" />
            <span>{t("views.label")}</span>
            {views.length > 0 ? <span className="figures text-caption text-text-secondary">{views.length}</span> : null}
            <ChevronDown aria-hidden className="size-3.5" />
          </Button>
        </DropdownMenu.Trigger>
        <DropdownMenu.Content align="start" className="min-w-64 max-w-80">
          {views.length === 0 ? <p className="px-2 py-1.5 text-caption text-text-secondary">{t("views.none")}</p> : null}
          {views.map((view, index) => (
            <div key={`${view.name}-${String(index)}`} className="flex items-center">
              <DropdownMenu.Item className="min-w-0 flex-1" onSelect={() => go(view)}>
                <span className="truncate">{view.name}</span>
              </DropdownMenu.Item>
              <DropdownMenu.Item aria-label={t("views.remove", { name: view.name })} className="text-text-secondary" onSelect={() => remove(view)}>
                <Trash2 aria-hidden className="size-3.5" />
              </DropdownMenu.Item>
            </div>
          ))}
          <DropdownMenu.Separator />
          <DropdownMenu.Item disabled={full} onSelect={() => setNaming(true)}>
            {t("views.save")}
          </DropdownMenu.Item>
          {full ? <p className="px-2 py-1 text-caption text-text-secondary">{t("views.full", { count: MAX_VIEWS_PER_MAP })}</p> : null}
        </DropdownMenu.Content>
      </DropdownMenu.Root>
      <Dialog
        open={naming}
        onOpenChange={setNaming}
        title={t("views.saveTitle")}
        description={t("views.saveText")}
        footer={
          <>
            <Button type="button" variant="tertiary" onClick={() => setNaming(false)}>
              {t("views.cancel")}
            </Button>
            <Button type="submit" form={`${fieldId}-form`}>
              {t("views.confirm")}
            </Button>
          </>
        }
      >
        <form id={`${fieldId}-form`} onSubmit={save} className="flex flex-col gap-1.5">
          <Label htmlFor={fieldId}>{t("views.name")}</Label>
          <Input id={fieldId} value={name} maxLength={MAX_VIEW_NAME} placeholder={t("views.namePlaceholder")} onChange={(event) => setName(event.target.value)} autoFocus />
        </form>
      </Dialog>
    </>
  );
}
