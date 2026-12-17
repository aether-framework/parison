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
 * The ruler of the strip and the playhead of the preview. Each leg has its own ruler that starts at 0; dragging it, or
 * the arrow keys on it, move the one playhead the list, the picture and the play bar share.
 *
 * @packageDocumentation
 */

import { useRef } from "react";
import type { KeyboardEvent, PointerEvent, ReactElement, ReactNode } from "react";

import type { TimePlaceProps } from "../frame/places.ts";
import { useHere } from "../here/here.ts";
import { messages } from "../messages.ts";
import { held, playheadOf, positionOf, trackOf } from "../preview/clock/clock.ts";
import type { Position } from "../preview/clock/clock.ts";
import type { Timeline } from "../timeline/timeline.ts";
import { lengthWords, rulerMarks } from "./layout.ts";
import type { PlacedStrip, StripLayout } from "./layout.ts";

/** The spaces between two marks of the ruler that are tried, in milliseconds; the first at least 56 pixels wide is used. */
const SPACES = [100, 200, 500, 1_000, 2_000, 5_000, 10_000, 30_000, 60_000];

/** The properties of {@link Ruler}. */
export interface RulerProps extends TimePlaceProps {
  /** The layout of the strip. */
  readonly layout: StripLayout;
  /** Where everything is drawn. */
  readonly placed: PlacedStrip;
  /** Where the time begins, right of the names of the rows, in pixels. */
  readonly offset: number;
  /** The timeline the playhead is read on; `null` while there is none, and the ruler is still. */
  readonly timeline: Timeline | null;
  /** Names a step, `null` for the beginning of the scene. */
  readonly named: (id: string | null) => string;
  /** Says seconds in the person's language. */
  readonly seconds: (value: number) => string;
  /** The controls drawn left of the ruler, above the names of the rows. */
  readonly children?: ReactNode;
}

/**
 * Shows the ruler of each leg and the playhead, and moves the playhead.
 *
 * @param props - the strip
 * @returns the ruler
 */
export function Ruler({ layout, placed, offset, timeline, named, seconds, here, clock, zoom, children }: RulerProps): ReactElement {
  const t = messages.useT();
  const area = useRef<HTMLDivElement>(null);
  const scale = zoom / 1_000;
  const playhead = useHere(here, (state) => state.playhead);
  const track = timeline === null ? null : trackOf(timeline);
  const position = timeline === null ? null : positionOf(timeline, playhead);
  const leg = position === null ? undefined : placed.legs[position.leg];
  const x = position === null || leg === undefined ? null : leg.zero + Math.min(position.millis, layout.legs[position.leg]?.millis ?? 0) * scale;
  const moveTo = (next: Position): void => {
    if (timeline === null || track === null) return;
    clock.pause();
    const now = playheadOf(timeline, held(track, next));
    here.moveTo(now.step, now.millis);
  };
  const atPointer = (event: PointerEvent): void => {
    const left = event.clientX - (area.current?.getBoundingClientRect().left ?? 0);
    let index = placed.legs.findIndex((each) => left < each.x + each.width);
    if (index === -1) index = placed.legs.length - 1;
    const each = placed.legs[index];
    if (each !== undefined) moveTo({ leg: index, millis: Math.max(0, Math.round((left - each.zero) / scale)) });
  };
  const onKeyDown = (event: KeyboardEvent): void => {
    if (position === null || track === null) return;
    const step = event.shiftKey ? 1_000 : 100;
    const length = track.legs[position.leg]?.length ?? 0;
    if (event.key === "ArrowRight" || event.key === "ArrowUp") moveTo(position.millis >= length && position.leg + 1 < track.legs.length ? { leg: position.leg + 1, millis: 0 } : { leg: position.leg, millis: position.millis + step });
    else if (event.key === "ArrowLeft" || event.key === "ArrowDown") moveTo(position.millis <= 0 && position.leg > 0 ? { leg: position.leg - 1, millis: track.legs[position.leg - 1]?.length ?? 0 } : { leg: position.leg, millis: Math.max(0, position.millis - step) });
    else if (event.key === "Home") moveTo({ leg: 0, millis: 0 });
    else if (event.key === "End") moveTo({ leg: track.legs.length - 1, millis: track.legs.at(-1)?.length ?? 0 });
    else return;
    event.preventDefault();
  };
  const last = layout.legs.at(-1);
  const space = SPACES.find((each) => each * scale >= 56) ?? 60_000;
  const now = position === null || track === null ? 0 : (track.legs[position.leg]?.start ?? 0) + position.millis;
  return (
    <>
      {/* Opaque, so lanes scrolled under the ruler never show through its numbers. */}
      <div className="sticky top-0 z-20 flex h-8 bg-background">
        <div className="sticky left-0 z-10 flex shrink-0 items-center gap-0.5 bg-background" style={{ width: offset }}>
          {children}
        </div>
        <div
          ref={area}
          role="slider"
          tabIndex={timeline === null ? -1 : 0}
          aria-label={t("time.ruler")}
          aria-disabled={timeline === null || undefined}
          aria-valuemin={0}
          aria-valuemax={track?.length ?? 0}
          aria-valuenow={now}
          aria-valuetext={t("time.rulerAt", { seconds: seconds(now / 1_000), step: named(playhead.step) })}
          onKeyDown={onKeyDown}
          onPointerDown={(event) => {
            if (timeline === null || event.button !== 0) return;
            event.currentTarget.setPointerCapture(event.pointerId);
            atPointer(event);
          }}
          onPointerMove={(event) => (event.currentTarget.hasPointerCapture(event.pointerId) ? atPointer(event) : undefined)}
          className="relative flex-1 cursor-col-resize rounded-sm outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          {layout.legs.flatMap((each, index) => {
            const at = placed.legs[index];
            if (at === undefined) return [];
            return rulerMarks(each, space).map((mark) => (
              <span key={`${String(index)}-${String(mark.time)}`} aria-hidden className="text-caption absolute bottom-0 border-s border-border ps-1 leading-5 text-text-secondary tabular-nums" style={{ left: at.zero + mark.at * scale }}>
                {mark.time === 0 ? "0" : seconds(mark.time / 1_000)}
              </span>
            ));
          })}
          {last?.unknown === undefined ? null : (
            <span className="text-caption absolute bottom-0 truncate border-s border-dashed border-border ps-1 leading-5 text-text-secondary" style={{ left: placed.width + 8 }}>
              {t("time.unknownFrom", { why: t(`time.${lengthWords(last.unknown).key}` as "time.why.cannot-tell") })}
            </span>
          )}
        </div>
      </div>
      {x === null ? null : <div aria-hidden className="pointer-events-none absolute top-0 bottom-0 z-20 w-0.5 bg-primary" style={{ left: offset + x - 1 }} />}
    </>
  );
}
