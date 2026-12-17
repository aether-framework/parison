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
 * What the person painted without a connection and the map does not show: cells that somebody else painted meanwhile,
 * and strokes refused because the person lost their rights. Here they see how much it is and where, and decide.
 *
 * @packageDocumentation
 */

import { useCoveredPaintings, useHostClock, useToast, useViewState } from "@parison/module-sdk";
import type { CoveredPainting } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { History } from "lucide-react";
import { useEffect, useRef } from "react";
import type { MouseEvent, ReactElement } from "react";

import { useEditingState } from "../../edit/useEditing.ts";
import { messages } from "../../messages.ts";
import { lockOf } from "../../edit/headEdits.ts";
import { walkLayers } from "../../model/head.ts";
import { useMapView } from "../context.ts";
import { layerName } from "../inspector/describe.ts";

/** How long the count must rest before the person is told, in milliseconds: the strokes arrive one after another. */
const TELL_AFTER = 1000;

/**
 * Tells the person that late painting of theirs waits for a decision, once it has all arrived, and again when the map
 * is opened with some still undecided; mounted with the map view, so it is said whichever tab the dock shows. Draws
 * nothing.
 *
 * @returns nothing
 */
export function LatePaintingNotice(): null {
  const t = messages.useT();
  const toast = useToast();
  const clock = useHostClock();
  const { paintings } = useCoveredPaintings();
  const [, setTab] = useViewState<string | null>("dockTab", null);
  const [, setOpen] = useViewState<boolean | null>("dockOpen", null);
  const told = useRef(0);
  const count = paintings.reduce((sum, painting) => sum + painting.cells, 0);
  useEffect(() => {
    if (count <= told.current) {
      told.current = count;
      return undefined;
    }
    return clock.schedule(() => {
      told.current = count;
      toast({
        kind: "info",
        message: t("edit.late.told", { count }),
        action: {
          label: t("edit.late.decide"),
          run: () => {
            setOpen(true);
            setTab("layers");
          },
        },
      });
    }, TELL_AFTER);
  }, [count, clock, toast, t, setOpen, setTab]);
  return null;
}

/**
 * The covered late painting by layer, at the layers: how many cells, the way to them, and the two decisions. With
 * several layers one more button puts all of it on top, as one undo step.
 *
 * @returns the list, or nothing while nothing is covered
 */
export function LatePaintingList(): ReactElement | null {
  const t = messages.useT();
  const { paintings, putOnTop, letGo } = useCoveredPaintings();
  const { head, setActiveLayer, mayChangeLayer } = useMapView();
  const editing = useEditingState();
  if (paintings.length === 0) {
    return null;
  }
  const layers = new Map(walkLayers(head.layers).map(({ layer }) => [layer.id, layer]));
  const open = paintings.filter(({ layer }) => {
    const found = layers.get(layer);
    return editing.enabled && found !== undefined && lockOf(head, layer)?.lockedBy === null && mayChangeLayer(layer);
  });
  // The button goes with its notice: the keys then belong to the map again, where the undo is at hand.
  const decide = (event: MouseEvent<HTMLElement>, decision: () => void): void => {
    const map = event.currentTarget.closest("[data-map-editor]")?.querySelector<HTMLElement>("[role=application]");
    decision();
    map?.focus({ preventScroll: true });
  };
  const show = (painting: CoveredPainting): void => {
    const { x, y, width, height } = painting.region;
    // A data layer's cells can be finer than the map's: the map is shown by its own.
    const fine = layers.get(painting.layer)?.spec?.subdivision ?? 1;
    const [left, top] = [Math.floor(x / fine), Math.floor(y / fine)];
    setActiveLayer(painting.layer);
    editing.showNotice({ region: { x: left, y: top, width: Math.floor((x + width - 1) / fine) - left + 1, height: Math.floor((y + height - 1) / fine) - top + 1 } });
  };
  return (
    <section aria-label={t("edit.late.label")} className="flex flex-col gap-2 border-b border-border/70 px-3 py-2.5" data-late-painting="">
      <h3 className="flex items-center gap-1.5 text-caption font-medium text-state-outdated-text">
        <History aria-hidden className="size-3.5 shrink-0" />
        {t("edit.late.label")}
      </h3>
      <ul className="flex flex-col gap-2">
        {paintings.map((painting) => {
          const layer = layers.get(painting.layer);
          const name = layer === undefined ? "" : layerName(t, layer);
          const ready = open.includes(painting);
          // A group around the layer locks it as well; the line names what to unlock.
          const lockedBy = lockOf(head, painting.layer)?.lockedBy ?? null;
          return (
            <li key={`${painting.part}/${painting.layer}`} className="flex flex-col gap-1.5 rounded-[10px] border border-border bg-muted px-3 py-2 text-ui">
              <p className="text-pretty break-words text-foreground">{t(layer === undefined ? "edit.late.gone" : "edit.late.line", { count: painting.cells, layer: name })}</p>
              {ready || layer === undefined ? null : (
                <p className="text-pretty text-text-secondary">{editing.enabled && lockedBy !== null && mayChangeLayer(layer.id) ? t("edit.late.locked", { layer: layerName(t, lockedBy) }) : t("edit.late.noRights")}</p>
              )}
              <div className="flex flex-wrap justify-end gap-1.5">
                {layer === undefined ? null : (
                  <Button variant="tertiary" size="sm" onClick={() => show(painting)}>
                    {t("edit.late.show")}
                  </Button>
                )}
                <Button variant="tertiary" size="sm" onClick={(event) => decide(event, () => letGo([painting]))}>
                  {t(layer === undefined ? "edit.late.forget" : "edit.late.keepTheirs")}
                </Button>
                {ready ? (
                  <Button variant="secondary" size="sm" onClick={(event) => decide(event, () => void putOnTop([painting], t("edit.late.step")))}>
                    {t("edit.late.putOnTop")}
                  </Button>
                ) : null}
              </div>
            </li>
          );
        })}
      </ul>
      {open.length > 1 ? (
        <Button variant="secondary" size="sm" className="self-end" onClick={(event) => decide(event, () => void putOnTop(open, t("edit.late.step")))}>
          {t("edit.late.putAllOnTop")}
        </Button>
      ) : null}
    </section>
  );
}
