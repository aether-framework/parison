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
 * The room across a tile palette lays its tiles out in, measured so that the palette's own scroll bar never changes
 * it.
 *
 * @packageDocumentation
 */

import { useEffect, useState } from "react";
import type { RefObject } from "react";

/** The narrowest room a palette is given, in CSS pixels. */
const MIN_ROOM = 64;

/**
 * Measures the room across a scroll box gives its tiles: its width less its borders, its padding and the width of a
 * vertical scroll bar, whether the bar shows right now or not.
 *
 * The bar's width counts even while it is hidden because the tiles decide whether it shows: an image collection wraps
 * into fewer rows in more room, and the auto zoom picks a larger step in more room. Measured without the bar, room that
 * brings the bar up would shrink by it, the tiles would lay out lower, the bar would go and the room would grow again,
 * for ever.
 *
 * @param box - the scroll box
 * @param padding - its padding left and right together, in CSS pixels
 * @param gutter - the widest scroll bar seen in the box so far, in CSS pixels (`0` before any)
 * @returns the room across, at least 64, and the widest bar seen including this measure
 */
export function measurePaletteRoom(box: HTMLElement, padding: number, gutter: number): { readonly room: number; readonly gutter: number } {
  const borders = box.clientLeft * 2;
  const widest = Math.max(gutter, box.offsetWidth - borders - box.clientWidth);
  return { room: Math.max(MIN_ROOM, box.offsetWidth - borders - widest - padding), gutter: widest };
}

/**
 * Follows the room across a palette's scroll box with a resize observer, by {@link measurePaletteRoom}. The room
 * changes when the box is resized, never because the palette's own scroll bar came or went, so a zoom or a wrap that
 * depends on it settles; it may change once when the bar first shows in a browser that does not reserve its room.
 *
 * @param ref - the scroll box, observed from the first render on
 * @param padding - its padding left and right together, in CSS pixels
 * @param initial - the room until the first measure
 * @returns the room across, in CSS pixels
 */
export function usePaletteRoom(ref: RefObject<HTMLElement | null>, padding: number, initial: number): number {
  const [room, setRoom] = useState(initial);
  useEffect(() => {
    const box = ref.current;
    if (box === null || typeof ResizeObserver === "undefined") {
      return undefined;
    }
    let gutter = 0;
    const observer = new ResizeObserver(() => {
      const measured = measurePaletteRoom(box, padding, gutter);
      gutter = measured.gutter;
      setRoom(measured.room);
    });
    observer.observe(box);
    return () => observer.disconnect();
  }, [ref, padding]);
  return room;
}
