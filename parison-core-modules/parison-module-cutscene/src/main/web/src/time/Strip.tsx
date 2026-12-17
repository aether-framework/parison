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
 * The strip unfolded: one row per person and per kind of thing, the steps as blocks to scale, the waits for the player
 * as breaks, the ruler and the playhead of the preview. It is one tab stop, a grid for screen readers.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { cn, IconButton } from "@parison/ui";
import { CircleHelp, Diamond, Hand, Maximize2, ZoomIn, ZoomOut } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { stepOf } from "../edit/place.ts";
import { startOf } from "../edit/start.ts";
import { apart, together } from "../edit/steps.ts";
import type { TimePlaceProps } from "../frame/places.ts";
import { useHere } from "../here/here.ts";
import { standings } from "../here/order.ts";
import { messages } from "../messages.ts";
import { useClock } from "../preview/clock/previewClock.ts";
import { gestureEdit, slotsOf, stretchOf } from "./gestures.ts";
import type { Gesture } from "./gestures.ts";
import { layoutOf, lengthWords, placeStrip } from "./layout.ts";
import type { StripBlock } from "./layout.ts";
import { Ruler } from "./Ruler.tsx";
import { useStripDrag } from "./useStripDrag.ts";

/** The height of one line of a row, in pixels. */
const LINE = 32;

/** The width of the names of the rows, in pixels. */
const NAMES = 104;

/** The hatching of a break, where the scene waits for the player and the time stands still. */
const HATCH = "repeating-linear-gradient(135deg, color-mix(in oklab, var(--border) 80%, transparent) 0 2px, transparent 2px 8px)";

/** The least zoom, in pixels per second. */
const MOST_OUT = 10;

/** The greatest zoom, in pixels per second. */
const MOST_IN = 400;

/**
 * Keeps a zoom within its bounds.
 *
 * @param value - the wished zoom, in pixels per second
 * @returns the zoom used
 */
function zoomed(value: number): number {
  return Math.min(MOST_IN, Math.max(MOST_OUT, Math.round(value)));
}

/**
 * Shows the steps to scale and lets the person move them, by pointer and by keyboard.
 *
 * @param props - the scene and the zoom
 * @returns the grid with its ruler
 */
export function Strip(props: TimePlaceProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { scene, outline, kinds, here, clock, say, nameOf, canEdit, zoom } = props;
  const timeline = useClock(clock, (state) => state.timeline);
  const layout = useMemo(() => layoutOf(timeline, scene), [timeline, scene]);
  const placed = useMemo(() => placeStrip(layout, zoom), [layout, zoom]);
  const numbers = useMemo(() => new Map([...standings(outline)].map(([id, standing]) => [id, standing.row.number])), [outline]);
  const marked = useHere(here, (state) => state.steps);
  const [told, setTold] = useState("");
  const keys = useId();
  const root = useRef<HTMLDivElement>(null);
  const num = (value: number): string => value.toLocaleString(language, { maximumFractionDigits: 1 });
  const seconds = (value: number): string => t("time.seconds", { seconds: num(value) });
  const wordsOf = (block: StripBlock): string => {
    const words = lengthWords(block.length);
    return words.values === undefined ? t(`time.${words.key}` as "time.notYet") : seconds(words.values.seconds);
  };
  const named = (id: string | null): string => {
    const step = id === null ? undefined : stepOf(scene.steps, id);
    return step === undefined ? t("time.start") : `${String(numbers.get(step.id) ?? "")} ${say(step)}`.trim();
  };
  const labelOf = (gesture: Gesture): string => {
    if (gesture.kind === "after") return gesture.target === null ? t("time.first") : t("time.after", { step: named(gesture.target) });
    if (gesture.kind === "with") return t("time.with", { step: named(gesture.target) });
    const step = stepOf(scene.steps, gesture.step);
    if (gesture.kind === "delay") return t("time.delay", { seconds: num(gesture.delay / 1_000), step: named(startOf(step ?? { id: "" })?.with ?? startOf(step ?? { id: "" })?.after ?? null) });
    const how = step === undefined ? null : stretchOf(step, kinds, timeline);
    if (how?.by === "pace") return t("time.pace", { seconds: num(gesture.millis / 1_000), pace: num(Math.round((how.pixels / Math.max(gesture.millis, 1)) * 1_000)) });
    return seconds(gesture.millis / 1_000);
  };
  /**
   * Does a gesture as one change and says what it did.
   *
   * @param gesture - the gesture
   */
  const commit = (gesture: Gesture): void => {
    const done = gestureEdit(scene, gesture, kinds, timeline);
    if (done !== null && props.edit(done) === null) setTold(labelOf(gesture));
  };
  const drag = useStripDrag({ zoom, canEdit, commit, labelOf, scene, timeline });
  // Left and Right go through the steps in time, Up and Down through the rows.
  const cells = useMemo(
    () => layout.blocks.filter((block) => placed.blocks.has(block.step)).toSorted((left, right) => (placed.blocks.get(left.step)?.x ?? 0) - (placed.blocks.get(right.step)?.x ?? 0)),
    [layout, placed],
  );
  const entry = cells.find((block) => block.step === marked.at(-1)) ?? cells[0];
  useEffect(() => {
    const id = marked.at(-1);
    if (id !== undefined) root.current?.querySelector(`[data-cell="${CSS.escape(id)}"]`)?.scrollIntoView({ block: "nearest", inline: "nearest" });
  }, [marked]);
  const go = (block: StripBlock | undefined): void => {
    if (block === undefined) return;
    here.mark([block.step]);
    root.current?.querySelector<HTMLElement>(`[data-cell="${CSS.escape(block.step)}"]`)?.focus();
  };
  const onKeyDown = (event: KeyboardEvent): void => {
    const focused = event.target instanceof Element ? event.target.closest("[data-cell]")?.getAttribute("data-cell") : null;
    const current = cells.find((block) => block.step === focused);
    if (current === undefined || drag.active) return;
    const at = cells.indexOf(current);
    const x = placed.blocks.get(current.step)?.x ?? 0;
    const row = (by: number): StripBlock | undefined => {
      const lane = layout.lanes[layout.lanes.indexOf(current.lane) + by];
      return cells.filter((block) => block.lane === lane).toSorted((left, right) => Math.abs((placed.blocks.get(left.step)?.x ?? 0) - x) - Math.abs((placed.blocks.get(right.step)?.x ?? 0) - x))[0];
    };
    const step = stepOf(scene.steps, current.step);
    const slots = slotsOf(scene, current.step);
    const slot = slots.findIndex((each) => each.here);
    const by = event.key === "ArrowRight" || event.key === "]" ? 1 : event.key === "ArrowLeft" || event.key === "[" ? -1 : 0;
    const length = timeline?.steps[current.step]?.length;
    if (canEdit && by !== 0 && event.altKey && event.shiftKey) {
      if (length?.known === true) commit({ kind: "length", step: current.step, millis: length.millis + by * (event.ctrlKey ? 1_000 : 100) });
      else if (layout.legs[current.leg]?.waits === current.step) setTold(t("time.noEdge"));
    } else if (canEdit && by !== 0 && (event.altKey || event.key === "[" || event.key === "]")) {
      const next = slots[slot + by];
      if (next !== undefined) commit(next.kind === "after" ? { kind: "after", step: current.step, target: next.target } : { kind: "with", step: current.step, target: next.target ?? "" });
    } else if (canEdit && (event.key === "g" || event.key === "G") && step !== undefined) {
      const done = startOf(step)?.with === undefined ? together(step.id) : apart(step.id);
      if (props.edit(done) === null) setTold(startOf(step)?.with === undefined ? t("time.together") : t("time.after", { step: named(slots[slot]?.target ?? null) }));
    } else if (by !== 0) go(cells[at + by]);
    else if (event.key === "ArrowUp" || event.key === "ArrowDown") go(row(event.key === "ArrowUp" ? -1 : 1));
    else if (event.key === "Home" || event.key === "End") go(event.key === "Home" ? cells[0] : cells.at(-1));
    else if (event.key === "+" || event.key === "=" || event.key === "-") props.setZoom(zoomed(zoom * (event.key === "-" ? 1 / 1.25 : 1.25)));
    else if (event.key === "0") whole();
    else if (event.key === "Escape") here.clear();
    else return;
    event.preventDefault();
  };
  /** Zooms so the whole scene fits the strip's width. */
  const whole = (): void => {
    const millis = layout.legs.reduce((sum, leg) => sum + leg.millis, 0);
    const fixed = placed.width - millis * (zoom / 1_000);
    const room = (root.current?.clientWidth ?? 0) - NAMES - 80 - fixed;
    if (millis > 0 && room > 0) props.setZoom(zoomed((room / millis) * 1_000));
  };
  const laneName = (lane: string): string => (lane.startsWith("person:") ? nameOf(lane.slice(7)).text : t(`time.lanes.${lane}` as "time.lanes.world"));
  return (
    <div ref={root} className="relative min-h-0 flex-1 overflow-auto px-4 pb-2">
      <div className="relative" style={{ width: NAMES + placed.width + 48 }}>
        <Ruler {...props} layout={layout} placed={placed} offset={NAMES} timeline={timeline} named={named} seconds={seconds}>
          <IconButton label={t("time.zoomOut")} icon={<ZoomOut aria-hidden />} disabled={zoom <= MOST_OUT} onClick={() => props.setZoom(zoomed(zoom / 1.25))} />
          <IconButton label={t("time.zoomIn")} icon={<ZoomIn aria-hidden />} disabled={zoom >= MOST_IN} onClick={() => props.setZoom(zoomed(zoom * 1.25))} />
          <IconButton label={t("time.whole")} icon={<Maximize2 aria-hidden />} disabled={timeline === null} onClick={whole} />
        </Ruler>
        {layout.legs.flatMap((leg) => {
          const at = leg.waits === null ? undefined : placed.blocks.get(leg.waits);
          return at === undefined ? [] : [<div key={leg.stretch} aria-hidden className="pointer-events-none absolute top-8 bottom-0 border-x border-border" style={{ left: NAMES + at.x, width: at.width, backgroundImage: HATCH }} />];
        })}
        <div role="grid" aria-label={t("time.label")} aria-describedby={keys} aria-rowcount={layout.lanes.length} onKeyDown={onKeyDown} className="relative">
          {layout.lanes.map((lane) => (
            <div key={lane} role="row" className="relative border-b border-border/60" style={{ height: LINE * (placed.levels.get(lane) ?? 1) }}>
              <div role="rowheader" className="text-caption sticky left-0 z-10 flex h-8 items-center truncate bg-background pe-2 text-text-secondary" style={{ width: NAMES }}>
                {laneName(lane)}
              </div>
              {layout.blocks.flatMap((block) => {
                const at = placed.blocks.get(block.step);
                const wait = layout.legs[block.leg]?.waits === block.step;
                if (block.lane !== lane && !(wait && lane === "lines")) return [];
                if (at === undefined || (wait && lane !== "lines")) return [];
                const step = stepOf(scene.steps, block.step);
                const choice = (timeline?.steps[block.step]?.ways.length ?? 0) > 0;
                const length = wait ? t(choice ? "time.waitsForAnswer" : "time.waitsForPlayer") : wordsOf(block);
                const what = step === undefined ? block.step : say(step);
                const open = block.length === null || !block.length.known;
                const instant = !open && !wait && block.length?.known === true && block.length.millis === 0;
                const stretch = canEdit && !wait && step !== undefined && block.length?.known === true && stretchOf(step, kinds, timeline) !== null;
                const isMarked = marked.includes(block.step);
                return [
                  <div
                    key={block.step}
                    role="gridcell"
                    data-cell={block.step}
                    tabIndex={block === entry ? 0 : -1}
                    aria-selected={isMarked}
                    aria-label={t("time.cell", { number: String(numbers.get(block.step) ?? ""), what, length }) + (block.reached ? "" : `, ${t("time.notPlayed")}`)}
                    // A block is often narrower than its words: the full words stand in its tooltip.
                    title={wait ? (canEdit ? `${length}. ${t("time.noEdge")}` : length) : instant ? what : `${what}, ${length}`}
                    onFocus={() => (isMarked ? undefined : here.mark([block.step]))}
                    onPointerDown={(event) => drag.start(event, block, "move")}
                    className={cn(
                      "text-caption absolute flex h-7 items-center gap-1 overflow-hidden rounded-sm border px-1.5 text-start text-foreground outline-none select-none focus-visible:ring-2 focus-visible:ring-ring",
                      wait ? "border-border bg-background" : open ? "border-dashed border-border bg-secondary/60" : "border-border bg-secondary",
                      isMarked && "border-ring bg-accent",
                      !block.reached && "bg-transparent text-text-secondary",
                      drag.moving === block.step && "pointer-events-none opacity-60",
                      canEdit && !wait && "cursor-grab",
                    )}
                    style={wait ? { left: NAMES + at.x + 4, width: at.width - 8, top: 2 } : { left: NAMES + at.x, width: at.width, top: 2 + LINE * at.level }}
                  >
                    {wait ? <Hand aria-hidden className="size-3.5 shrink-0 text-text-secondary" /> : instant ? <Diamond aria-hidden className="size-3.5 shrink-0 text-text-secondary" /> : null}
                    {instant ? null : <span className={cn("min-w-0 flex-1", wait ? "line-clamp-2 leading-[1.15] break-words" : "truncate")}>{wait ? length : what}</span>}
                    {wait || instant ? null : (
                      <span data-length className="flex shrink-0 items-center gap-0.5 text-text-secondary tabular-nums" title={open ? length : undefined}>
                        {open ? <CircleHelp aria-hidden className="size-3.5" /> : length}
                      </span>
                    )}
                    {stretch ? <span aria-hidden data-edge onPointerDown={(event) => drag.start(event, block, "edge")} className="absolute inset-y-0 -end-3 w-6 cursor-ew-resize" /> : null}
                  </div>,
                ];
              })}
            </div>
          ))}
        </div>
        <p id={keys} className="sr-only">
          {t("time.keys")}
        </p>
        <p data-told aria-live="polite" className="sr-only">
          {told}
        </p>
        {drag.label === null ? null : (
          <p data-drag aria-hidden className="text-caption pointer-events-none fixed z-50 rounded-sm border border-border bg-popover px-2 py-1 text-foreground shadow-md" style={{ left: drag.label.x + 12, top: drag.label.y + 12 }}>
            {drag.label.words}
          </p>
        )}
      </div>
    </div>
  );
}
