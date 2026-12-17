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
 * A chevron that points to the side where a menu or popover really opens.
 *
 * @packageDocumentation
 */

import { ChevronDown, ChevronLeft, ChevronRight, ChevronUp } from "lucide-react";
import { Direction } from "radix-ui";
import {
  createContext,
  useCallback,
  useContext,
  useMemo,
  useState,
  type ReactElement,
  type ReactNode,
  type Ref,
  type RefCallback,
} from "react";

import { cn } from "../lib/cn.ts";

/** A side of a trigger that a menu or popover can open on, as Radix names it in `data-side`: physical, not logical. */
export type Side = "top" | "bottom" | "left" | "right";

/**
 * The side a submenu opens on by default: after the entry in the reading direction, right in a left-to-right text
 * and left in a right-to-left one.
 */
export type SideRequest = Side | "end";

/**
 * What an overlay's root tells the chevrons inside it: the side its content opened on last, and how the content
 * reports a new one.
 */
interface SideState {
  /** The side the content opened on last, or `null` while it has never opened. */
  readonly side: Side | null;
  /** The side the overlay asks for when the caller gives none. */
  readonly fallback: SideRequest;
  /** Reports the side the content is shown on now. */
  readonly report: (side: Side) => void;
}

/** The side of the nearest overlay root, or `null` outside one. */
const SideContext = createContext<SideState | null>(null);

/**
 * The properties of {@link SideProvider}.
 */
export interface SideProviderProps {
  /** The side the overlay asks for when the caller gives none: `bottom` for menus and popovers, `end` for submenus. */
  readonly fallback: SideRequest;
  /** The overlay's parts. */
  readonly children?: ReactNode;
}

/**
 * Keeps the side an overlay's content opened on, for the {@link SideChevron} in its trigger.
 *
 * @remarks
 * Internal to the kit: the roots of `DropdownMenu`, `ContextMenu`, their submenus and `Popover` render it, so a
 * module never does. The side outlives the open content, so a closed trigger keeps pointing where the content was
 * last time.
 *
 * @param props - the fallback side and the overlay's parts
 * @returns the provider
 */
export function SideProvider({ fallback, children }: SideProviderProps): ReactElement {
  const [side, setSide] = useState<Side | null>(null);
  const report = useCallback((next: Side) => setSide((current) => (current === next ? current : next)), []);
  const state = useMemo<SideState>(() => ({ side, fallback, report }), [side, fallback, report]);
  return <SideContext.Provider value={state}>{children}</SideContext.Provider>;
}

/**
 * Reads a `data-side` value.
 *
 * @param value - the attribute's value, or `null`
 * @returns the side, or `null` when the value is not one
 */
function sideOf(value: string | null): Side | null {
  return value === "top" || value === "bottom" || value === "left" || value === "right" ? value : null;
}

/**
 * Gives an element to a ref of any kind.
 *
 * @typeParam T - the element
 * @param ref - a callback ref, a ref object, or nothing
 * @param node - the element
 * @returns what takes the element back from the ref again: the callback ref's own cleanup, else a call with `null`
 */
function attach<T>(ref: Ref<T> | undefined, node: T | null): () => void {
  if (typeof ref === "function") {
    const result = ref(node);
    return typeof result === "function" ? result : () => ref(null);
  }
  if (ref !== null && ref !== undefined) {
    const target = ref as { current: T | null };
    target.current = node;
    return () => {
      target.current = null;
    };
  }
  return () => undefined;
}

/**
 * Returns a ref for an overlay's content that reports the side Radix places it on, now and whenever collision handling
 * flips it.
 *
 * @remarks
 * Internal to the kit. Radix writes the side to the content's `data-side` and rewrites it when the content flips, so a
 * `MutationObserver` on that attribute follows every flip; the observer goes with the content. Outside a
 * {@link SideProvider} the ref only passes the element on.
 *
 * @typeParam T - the content element
 * @param ref - the caller's ref, passed the element too
 * @returns the ref callback for the content
 */
export function useSideReport<T extends HTMLElement>(ref: Ref<T> | undefined): RefCallback<T> {
  const report = useContext(SideContext)?.report;
  return useCallback(
    (node: T | null) => {
      let observer: MutationObserver | undefined;
      if (node !== null && report !== undefined) {
        const read = (): void => {
          const side = sideOf(node.getAttribute("data-side"));
          if (side !== null) {
            report(side);
          }
        };
        read();
        observer = new MutationObserver(read);
        observer.observe(node, { attributes: true, attributeFilter: ["data-side"] });
      }
      const detach = attach(ref, node);
      return () => {
        observer?.disconnect();
        detach();
      };
    },
    [ref, report],
  );
}

/** The chevron of each side. */
const CHEVRONS = { top: ChevronUp, bottom: ChevronDown, left: ChevronLeft, right: ChevronRight } as const;

/**
 * The properties of {@link SideChevron}.
 */
export interface SideChevronProps {
  /**
   * The side the content is asked to open on, the same `side` the content is given: the chevron's direction until the
   * content has opened once.
   *
   * @defaultValue `bottom` in a menu or popover trigger, `end` in a submenu's entry
   */
  readonly side?: SideRequest;
  /** Extra classes, for example a size or a color. */
  readonly className?: string;
}

/**
 * A chevron in a trigger that points to the side where its menu or popover really opens.
 *
 * @remarks
 * A chevron is a promise about where the content appears, and Radix moves content to the other side when it does not
 * fit, so a fixed chevron would lie. Inside the trigger of the kit's `DropdownMenu`, `ContextMenu` submenu or
 * `Popover`, the chevron follows the content's real side: while it is open, the side it is shown on; while it is
 * closed, the side it opened on last; before it ever opened, the side asked for. `end` is the side after the trigger
 * in the reading direction: right, or left in a right-to-left text. Outside one of those overlays it points to the
 * side asked for.
 *
 * The chevron never turns on open; the side does the work. It is decorative, since the trigger's role and
 * `aria-expanded` already say that it opens something. For a select-like control that the caller can place anywhere,
 * use the neutral `ChevronsUpDown` instead, which promises a choice, not a direction.
 *
 * @example
 * ```tsx
 * <DropdownMenu.Root>
 *   <DropdownMenu.Trigger asChild>
 *     <Button variant="tertiary">{t("account")}<SideChevron side="top" /></Button>
 *   </DropdownMenu.Trigger>
 *   <DropdownMenu.Content side="top" align="start">…</DropdownMenu.Content>
 * </DropdownMenu.Root>
 * ```
 *
 * @param props - the side asked for and extra classes
 * @returns the chevron
 */
export function SideChevron({ side, className }: SideChevronProps): ReactElement {
  const state = useContext(SideContext);
  const direction = Direction.useDirection();
  const requested = side ?? state?.fallback ?? "bottom";
  const shown: Side = state?.side ?? (requested === "end" ? (direction === "rtl" ? "left" : "right") : requested);
  const Chevron = CHEVRONS[shown];
  return <Chevron aria-hidden data-side={shown} className={cn("size-3.5 shrink-0", className)} />;
}
