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
 * How the map's tools explain themselves where they are used: which keys the person holds, the gesture line of the
 * status bar (what a click, a drag, each key and the right button do with the active tool), the note at the pointer
 * while a held key changes how a selection combines or a gesture was refused, and the rich tooltip of a rail button.
 *
 * @packageDocumentation
 */

import { useHostClock } from "@parison/module-sdk";
import { Kbd } from "@parison/ui";
import { CircleAlert, SquaresExclude, SquaresIntersect, SquaresSubtract, SquaresUnite } from "lucide-react";
import { useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement, ReactNode, RefObject } from "react";

import { messages } from "../messages.ts";
import type { MapT } from "../messages.ts";
import { isContributedTool } from "../edit/objects/session.ts";
import type { ContributedTool } from "../edit/objects/session.ts";
import type { MapTool } from "../edit/session.ts";
import { selectionMode } from "../edit/selection.ts";

/** The modifier keys a person holds. */
export interface HeldKeys {
  /** Shift. */
  readonly shift: boolean;
  /** Alt (⌥). */
  readonly alt: boolean;
  /** Ctrl, or ⌘ on Apple systems. */
  readonly ctrl: boolean;
}

/** No key held. */
const NONE: HeldKeys = Object.freeze({ shift: false, alt: false, ctrl: false });

/** The keys held now, shared by every reader. */
let held: HeldKeys = NONE;
/** Who reads them. */
const readers = new Set<() => void>();
/** Removes the window's listeners once the last reader leaves. */
let detach: (() => void) | null = null;

/**
 * Takes the modifier state of an event, telling the readers when it changed.
 *
 * @param event - a key or pointer event, which carries the state of every modifier
 */
function take(event: { readonly shiftKey: boolean; readonly altKey: boolean; readonly ctrlKey: boolean; readonly metaKey: boolean }): void {
  const next = { shift: event.shiftKey, alt: event.altKey, ctrl: event.ctrlKey || event.metaKey };
  if (next.shift === held.shift && next.alt === held.alt && next.ctrl === held.ctrl) {
    return;
  }
  held = next.shift || next.alt || next.ctrl ? next : NONE;
  for (const reader of readers) {
    reader();
  }
}

/**
 * Lets go of every key, when the window loses the focus and a key released elsewhere would never be seen.
 */
function release(): void {
  take({ shiftKey: false, altKey: false, ctrlKey: false, metaKey: false });
}

/**
 * Starts reading the keys for one more reader. The listeners only look: they never stop, prevent or consume an event,
 * so every key keeps doing what the map and the page make it do.
 *
 * @param reader - called when the held keys change
 * @returns the function that stops reading
 */
function subscribe(reader: () => void): () => void {
  readers.add(reader);
  if (detach === null) {
    const options = { capture: true, passive: true } as const;
    globalThis.addEventListener("keydown", take, options);
    globalThis.addEventListener("keyup", take, options);
    globalThis.addEventListener("pointermove", take, options);
    globalThis.addEventListener("pointerdown", take, options);
    globalThis.addEventListener("blur", release);
    detach = () => {
      globalThis.removeEventListener("keydown", take, options);
      globalThis.removeEventListener("keyup", take, options);
      globalThis.removeEventListener("pointermove", take, options);
      globalThis.removeEventListener("pointerdown", take, options);
      globalThis.removeEventListener("blur", release);
    };
  }
  return () => {
    readers.delete(reader);
    if (readers.size === 0) {
      detach?.();
      detach = null;
      held = NONE;
    }
  };
}

/**
 * Returns the held keys.
 *
 * @returns the keys
 */
function snapshot(): HeldKeys {
  return held;
}

/**
 * Returns the modifier keys the person holds, read from every key and pointer event of the page.
 *
 * @returns the keys, the same object while nothing changes
 */
export function useHeldKeys(): HeldKeys {
  return useSyncExternalStore(subscribe, snapshot, () => NONE);
}

/** How a pick combines with a selection, besides replacing it. */
export type CombineMode = "add" | "subtract" | "toggle" | "intersect";

/** The tools whose clicks and drags select, and so combine with held keys. */
const SELECTING: ReadonlySet<MapTool> = new Set<MapTool>(["select", "wand", "same", "objects"]);

/**
 * Returns how the next pick of a tool combines with the selection, given the held keys.
 *
 * @param tool - the active tool
 * @param keys - the held keys
 * @returns the mode, or `null` when the tool does not select or the pick replaces the selection
 */
export function combineModeOf(tool: MapTool, keys: HeldKeys): CombineMode | null {
  if (!SELECTING.has(tool)) {
    return null;
  }
  if (tool === "objects") {
    return keys.alt ? "subtract" : keys.ctrl ? "toggle" : keys.shift ? "add" : null;
  }
  const mode = selectionMode(keys);
  return mode === "replace" ? null : mode;
}

/** The icon of each way a pick combines. */
const MODE_ICONS: Readonly<Record<CombineMode, ReactNode>> = {
  add: <SquaresUnite aria-hidden className="size-3.5 shrink-0" />,
  subtract: <SquaresSubtract aria-hidden className="size-3.5 shrink-0" />,
  toggle: <SquaresExclude aria-hidden className="size-3.5 shrink-0" />,
  intersect: <SquaresIntersect aria-hidden className="size-3.5 shrink-0" />,
};

/** The gestures a line names: pointer gestures and held keys. */
export type GestureKey = "click" | "drag" | "clickOrDrag" | "altClick" | "rightDrag" | "shiftRightDrag" | "doubleClick" | "shift" | "alt" | "ctrl" | "shiftAlt" | "selectObjects" | "escape";

/** One gesture of a tool and what it does. */
export interface Gesture {
  /** The gesture. */
  readonly key: GestureKey;
  /** What it does, in the person's language. */
  readonly does: string;
  /** For a held key: the way it makes a pick combine, so the line can light it up while the key is down. */
  readonly mode?: CombineMode;
}

/**
 * Returns the gestures of a built-in tool, most used first; the right button's move of the map comes last, with every
 * tool.
 *
 * @param t - the strings
 * @param tool - the tool
 * @returns the gestures, or `null` for a tool another module contributes, which says its own words
 */
export function gesturesOf(t: MapT, tool: MapTool): readonly Gesture[] | null {
  if (isContributedTool(tool)) {
    return null;
  }
  const does = (key: Parameters<MapT>[0]): string => t(key);
  const combine: readonly Gesture[] = [
    { key: "shift", does: does("help.modes.add"), mode: "add" },
    { key: "alt", does: does("help.modes.subtract"), mode: "subtract" },
    { key: "ctrl", does: does("help.modes.toggle"), mode: "toggle" },
  ];
  const move: Gesture = { key: "rightDrag", does: does("help.does.moveMap") };
  const pick: Gesture = { key: "altClick", does: does("help.does.pickTile") };
  // A placing tool keeps placing, as in Tiled; the line says how to get to moving what was placed.
  const toSelect: Gesture = { key: "selectObjects", does: does("help.does.toSelect") };
  switch (tool) {
    case "inspect":
      return [{ key: "click", does: does("help.does.inspect") }, move];
    case "pan":
      return [{ key: "drag", does: does("help.does.pan") }];
    case "comment":
      return [{ key: "clickOrDrag", does: does("help.does.comment") }, move, { key: "escape", does: does("help.does.leaveComment") }];
    case "stamp":
      return [{ key: "clickOrDrag", does: does("help.does.stamp") }, pick, { key: "shiftRightDrag", does: does("help.does.takeBlock") }, move];
    case "eraser":
      return [{ key: "clickOrDrag", does: does("help.does.eraser") }, move];
    case "bucket":
      return [{ key: "click", does: does("help.does.bucket") }, pick, move];
    case "shape":
    case "line":
    case "circle":
      return [{ key: "drag", does: does(`help.does.${tool}`) }, pick, move];
    case "select":
      return [{ key: "drag", does: does("help.does.select") }, ...combine, move];
    case "wand":
    case "same":
      return [{ key: "click", does: does(`help.does.${tool}`) }, ...combine, move];
    case "objects":
      return [
        { key: "click", does: does("help.does.objects") },
        { key: "drag", does: does("help.does.band") },
        ...combine,
        { key: "altClick", does: does("help.does.takeAway") },
        { key: "doubleClick", does: does("help.does.editPoints") },
        move,
      ];
    case "rectangle":
    case "ellipse":
    case "text":
      return [{ key: "drag", does: does(`help.does.${tool}`) }, toSelect, move];
    case "point":
    case "polygon":
    case "polyline":
    case "tile":
      return [{ key: "click", does: does(`help.does.${tool}`) }, toSelect, move];
    default:
      return null;
  }
}

/**
 * Tells whether the page runs on an Apple system, where Ctrl is ⌘ and Alt is ⌥.
 *
 * @returns `true` on macOS, iOS and iPadOS
 */
function apple(): boolean {
  const platform = (globalThis.navigator as (Navigator & { readonly userAgentData?: { readonly platform?: string } }) | undefined);
  const name = platform?.userAgentData?.platform ?? platform?.platform ?? "";
  return /mac|iphone|ipad/i.test(name);
}

/**
 * Returns the words of a gesture's keys, with the key names of the person's system.
 *
 * @param t - the strings
 * @param key - the gesture
 * @returns the words
 */
export function gestureWords(t: MapT, key: GestureKey): string {
  if (apple() && (key === "ctrl" || key === "alt")) {
    return key === "ctrl" ? "⌘" : "⌥";
  }
  return t(`help.keys.${key}`);
}

/**
 * The gesture line of the status bar: what a click, a drag, each key and the right button do with the active tool.
 * While a key that changes how a pick combines is held, its gesture lights up and leads the line in words. While a
 * comment is looked at and the map stands back behind it, the line leads with the way back to the whole map.
 *
 * @param props - the tool, and whether the map is veiled behind a comment
 * @returns the line, or nothing for a tool without gestures of its own while nothing is veiled
 */
export function GestureLine(props: { readonly tool: MapTool; readonly veiled?: boolean }): ReactElement | null {
  const t = messages.useT();
  const keys = useHeldKeys();
  const own = gesturesOf(t, props.tool);
  const unveil: Gesture = { key: "escape", does: t("help.does.unveil") };
  // While veiled, Escape shows the map again first; what it does after that is for the next look at the line.
  const gestures = props.veiled === true ? [unveil, ...(own ?? []).filter((gesture) => gesture.key !== "escape")] : own;
  if (gestures === null) {
    return null;
  }
  const mode = combineModeOf(props.tool, keys);
  return (
    <span className="flex h-5 min-w-0 flex-1 flex-wrap items-center gap-x-3 overflow-hidden" data-hint="" data-mode={mode ?? undefined} aria-label={t("help.line")}>
      {mode === null ? null : (
        <span className="inline-flex shrink-0 items-center gap-1.5 font-medium text-foreground" data-held="">
          {MODE_ICONS[mode]}
          {t(`help.held.${mode}`)}
        </span>
      )}
      {gestures.map((gesture) => {
        const lit = mode !== null && gesture.mode === mode;
        return (
          <span key={gesture.key} className={`inline-flex h-5 shrink-0 items-center gap-1.5 ${mode !== null && !lit ? "opacity-60" : ""}`}>
            <Kbd className={`py-0 leading-4 ${lit ? "border-foreground/40 bg-glass-selected" : ""}`}>{gestureWords(t, gesture.key)}</Kbd>
            <span>{gesture.does}</span>
          </span>
        );
      })}
    </span>
  );
}

/** How long a refusal stays at the pointer, in milliseconds. */
const REFUSAL_AT_POINTER = 2600;

/** How far the note sits from the pointer, in CSS pixels, below and to the right as a cursor's badge does. */
const NOTE_OFFSET = 16;

/**
 * Places the note at the pointer, below and to the right of it, and always inside the map.
 *
 * @param element - the note
 * @param box - the map's box
 * @param at - the pointer's last place on the page, or `null` before it moved over the map
 */
function placeNote(element: HTMLElement | null, box: HTMLElement | null, at: { readonly x: number; readonly y: number } | null): void {
  if (element === null || box === null || at === null) {
    return;
  }
  const rect = box.getBoundingClientRect();
  const x = Math.max(0, Math.min(at.x - rect.left + NOTE_OFFSET, rect.width - element.offsetWidth - 4));
  const y = Math.max(0, Math.min(at.y - rect.top + NOTE_OFFSET, rect.height - element.offsetHeight - 4));
  element.style.transform = `translate(${String(x)}px, ${String(y)}px)`;
}

/**
 * The note at the pointer over the map: while a held key changes how a pick combines, the way it combines; for a
 * moment after a gesture was refused, why. It follows the pointer, takes no pointer events and stays inside the map.
 *
 * @param props - the map's box, the active tool, and the latest refusal
 * @returns the note
 */
export function PointerNote({ box: area, tool, refused }: { readonly box: RefObject<HTMLElement | null>; readonly tool: MapTool; readonly refused: string | null }): ReactElement {
  const t = messages.useT();
  const keys = useHeldKeys();
  const mode = combineModeOf(tool, keys);
  const note = useRef<HTMLDivElement | null>(null);
  const [inside, setInside] = useState(false);
  const clock = useHostClock();

  // The note follows the pointer by its style alone, so a move renders nothing. It is placed again whenever its words
  // change, since a longer note must still fit inside the map.
  const last = useRef<{ readonly x: number; readonly y: number } | null>(null);
  useEffect(() => {
    const box = area.current;
    if (box === null) {
      return undefined;
    }
    const move = (event: PointerEvent): void => {
      if (event.pointerType === "touch") {
        return;
      }
      last.current = { x: event.clientX, y: event.clientY };
      // A pointer already over the map when the view opened never entered it; its first move counts as entering.
      setInside(true);
      placeNote(note.current, box, last.current);
    };
    const leave = (): void => setInside(false);
    box.addEventListener("pointermove", move, { passive: true });
    box.addEventListener("pointerenter", move, { passive: true });
    box.addEventListener("pointerleave", leave, { passive: true });
    return () => {
      box.removeEventListener("pointermove", move);
      box.removeEventListener("pointerenter", move);
      box.removeEventListener("pointerleave", leave);
    };
  }, [area]);

  // A new refusal shows at the pointer for a moment; the status bar keeps it longer. The refusal that had its moment
  // is remembered until the bar lets go of it, so the same words said again later show again.
  const [expired, setExpired] = useState<string | null>(null);
  useEffect(() => clock.schedule(() => setExpired(refused), refused === null ? 0 : REFUSAL_AT_POINTER), [refused, clock]);
  const refusal = refused !== null && refused !== expired ? refused : null;

  const shown = inside && (refusal !== null || mode !== null);
  useLayoutEffect(() => {
    placeNote(note.current, area.current, last.current);
  }, [area, refusal, mode, shown]);
  return (
    <div
      ref={note}
      aria-hidden
      data-pointer-note={refusal !== null ? "refusal" : (mode ?? undefined)}
      className={`pointer-events-none absolute start-0 top-0 z-10 inline-flex max-w-72 items-center gap-1.5 rounded-[7px] border border-border bg-card px-1.5 py-0.5 text-caption text-foreground shadow-[0_8px_20px_-12px_rgb(0_0_0/0.5)] ${shown ? "" : "invisible"}`}
    >
      {refusal !== null ? (
        <>
          <CircleAlert className="size-3.5 shrink-0 text-text-secondary" />
          <span className="line-clamp-2">{refusal}</span>
        </>
      ) : mode === null ? null : (
        <>
          {MODE_ICONS[mode]}
          {t(`help.modes.${mode}`)}
        </>
      )}
    </div>
  );
}

/**
 * The rich tooltip of a rail button: the tool's name with its key, and one sentence of what it does.
 *
 * @param props - the tool, its name and its key
 * @returns the tooltip's content
 */
export function ToolTipContent(props: { readonly tool: MapTool; readonly name: string; readonly letter: string | undefined }): ReactElement {
  const t = messages.useT();
  const about = isContributedTool(props.tool) ? null : t(`help.about.${props.tool as Exclude<MapTool, ContributedTool>}`);
  return (
    <span className="flex flex-col gap-0.5 py-0.5">
      <span className="flex items-center justify-between gap-3 font-medium">
        {props.name}
        {props.letter === undefined ? null : (
          <Kbd className="py-0 leading-4" aria-label={t("help.key", { key: props.letter })}>
            {props.letter}
          </Kbd>
        )}
      </span>
      {about === null ? null : <span className="text-text-secondary">{about}</span>}
    </span>
  );
}
