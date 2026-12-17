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
 * Short hints that appear beside a control on hover and on keyboard focus.
 *
 * @packageDocumentation
 */

import { Tooltip as Radix } from "radix-ui";
import type { ReactElement, ReactNode } from "react";

import { cn } from "../lib/cn.ts";
import { usePortalContainer } from "./portal.tsx";

/** The side of the trigger a tooltip appears on. */
export type TooltipSide = "top" | "right" | "bottom" | "left";

/**
 * The classes of a tooltip: dense glass with an 8 px radius, compact text, at most 16 rem wide, fading in unless the
 * user asks for reduced motion.
 */
const TOOLTIP =
  "glass-pane-strong z-50 max-w-64 rounded-[8px] px-2 py-1 text-caption leading-snug text-pretty text-foreground "
  + "data-[state=delayed-open]:animate-in data-[state=delayed-open]:fade-in-0 motion-reduce:data-[state=delayed-open]:animate-none";

/**
 * The properties of {@link Tooltip}.
 */
export interface TooltipProps {
  /** The hint, already translated; a few words, never something the user must read to use the control. */
  readonly content: ReactNode;
  /** The control the hint belongs to: a single element that takes the focus and forwards its ref, such as a button. */
  readonly children: ReactElement;
  /**
   * The side of the control the hint appears on; it flips when there is no room.
   *
   * @defaultValue "top"
   */
  readonly side?: TooltipSide;
  /**
   * How long the pointer rests on the control before the hint appears, in milliseconds; keyboard focus shows it at
   * once.
   *
   * @defaultValue 400
   */
  readonly delayDuration?: number;
  /** Extra classes for the hint. */
  readonly className?: string;
  /**
   * Whether the hint shows, for a hint the caller opens itself, such as on a tap or while a row holds the keyboard
   * focus; absent, the hint opens on hover and focus by itself.
   */
  readonly open?: boolean;
  /** Called when the hint asks to open or close: on hover, on focus, on Escape, or when the pointer leaves. */
  readonly onOpenChange?: (open: boolean) => void;
}

/**
 * Shows a short hint beside a control when the pointer rests on it or the keyboard focuses it.
 *
 * @remarks
 * Built on the Radix tooltip and complete in itself: it brings its own provider, so a view needs no
 * `Tooltip.Provider`. The hint describes the control for assistive technology while it shows, stays while the
 * pointer moves onto it, and Escape hides it. It is portalled into the container of the nearest
 * `PortalContainerProvider`, else to the end of the document body.
 *
 * A hint never carries the control's only name: an icon button keeps its `label`, which is its accessible name. Pass
 * `tooltip` to {@link IconButton} to show its label this way instead of the browser's own tooltip.
 *
 * Pass `open` and `onOpenChange` to decide yourself when the hint shows, for example on a tap, which touch screens
 * never turn into hover; Escape and the pointer leaving still ask to close it through `onOpenChange`.
 *
 * @example
 * ```tsx
 * <Tooltip content={t("missingOnlyHint")}>
 *   <Button variant="ghost" onClick={toggle}>{t("missingOnly")}</Button>
 * </Tooltip>
 * ```
 *
 * @param props - the hint, the control and where the hint appears
 * @returns the control with its hint
 */
export function Tooltip({ content, children, side = "top", delayDuration = 400, className, open, onOpenChange }: TooltipProps): ReactElement {
  const container = usePortalContainer();
  return (
    <Radix.Provider delayDuration={delayDuration}>
      <Radix.Root {...(open === undefined ? {} : { open })} {...(onOpenChange === undefined ? {} : { onOpenChange })}>
        <Radix.Trigger asChild>{children}</Radix.Trigger>
        <Radix.Portal container={container}>
          <Radix.Content side={side} sideOffset={6} collisionPadding={8} className={cn(TOOLTIP, className)}>
            {content}
          </Radix.Content>
        </Radix.Portal>
      </Radix.Root>
    </Radix.Provider>
  );
}
