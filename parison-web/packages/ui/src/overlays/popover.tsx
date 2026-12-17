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
 * Popovers: a small pane of controls that opens beside its trigger.
 *
 * @packageDocumentation
 */

import { Popover as Radix } from "radix-ui";
import type { ComponentProps, ReactElement } from "react";

import { MOTION_OPEN } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { named, type Part } from "../lib/parts.ts";
import { usePortalContainer } from "./portal.tsx";
import { SideProvider, useSideReport } from "../controls/side-chevron.tsx";

/**
 * The classes of an open popover: dense glass with a 14 px radius and a 16 px inset, never wider than the window less
 * 1 rem on each side, fading in unless the user asks for reduced motion.
 */
const CONTENT = `glass-pane-strong z-50 max-w-[calc(100vw-2rem)] rounded-[14px] p-4 text-foreground outline-none ${MOTION_OPEN}`;

/**
 * The properties of the popover's content: those of Radix's `Content`, and the portal's container.
 */
export type PopoverContentProps = ComponentProps<typeof Radix.Content> & {
  /**
   * The element the popover is portalled into.
   *
   * @defaultValue the container of the nearest `PortalContainerProvider`, else the end of the document body
   */
  readonly container?: HTMLElement | null;
};

/**
 * The parts of {@link Popover}: Radix's popover parts, with `Content` portalled and in Parison's material.
 */
export interface PopoverParts {
  /** The popover's state; Radix's `Root`. */
  readonly Root: Part<ComponentProps<typeof Radix.Root>>;
  /** The element that opens and closes the popover; Radix's `Trigger`. */
  readonly Trigger: Part<ComponentProps<typeof Radix.Trigger>>;
  /** An element to place the popover against other than the trigger; Radix's `Anchor`. */
  readonly Anchor: Part<ComponentProps<typeof Radix.Anchor>>;
  /** The open popover, portalled and styled. */
  readonly Content: Part<PopoverContentProps>;
  /** An element inside the popover that closes it; Radix's `Close`. */
  readonly Close: Part<ComponentProps<typeof Radix.Close>>;
}

/**
 * The open popover, portalled and styled.
 *
 * @param props - the Radix content's properties and the portal's container
 * @returns the popover
 */
function PopoverContent({ className, container, forceMount, ref, ...props }: PopoverContentProps): ReactElement {
  const fallback = usePortalContainer();
  const contentRef = useSideReport(ref);
  return (
    <Radix.Portal container={container ?? fallback} forceMount={forceMount}>
      <Radix.Content ref={contentRef} sideOffset={8} collisionPadding={8} forceMount={forceMount} className={cn(CONTENT, className)} {...props} />
    </Radix.Portal>
  );
}

/**
 * A popover in Parison's material: a small pane of controls, such as a filter or a short form, that opens beside its
 * trigger and does not block the page.
 *
 * @remarks
 * Radix supplies the behavior: the trigger opens and closes it and says whether it is open, the focus moves into
 * the popover and back to the trigger when it closes, and Escape or a click outside closes it. Unlike a dialog it is
 * not modal: the rest of the page stays usable. `Content` opens 8 px from its trigger, keeps 8 px from the window's
 * edges, and is portalled into the container of the nearest `PortalContainerProvider`, else to the end of the
 * document body. Give `Content` an `aria-label` or a heading with `aria-labelledby` so the pane is named, and a width
 * such as `w-80`. A trigger that shows a chevron uses `SideChevron`, which points to the side the popover really opens
 * on, also after Radix flipped it away from the window's edge.
 *
 * @example
 * ```tsx
 * <Popover.Root>
 *   <Popover.Trigger asChild><Button variant="outline" size="sm">{t("filter")}</Button></Popover.Trigger>
 *   <Popover.Content align="start" aria-label={t("filter")} className="w-72">
 *     <Checkbox id="missing" checked={missing} onCheckedChange={setMissing} />
 *     <Label htmlFor="missing">{t("onlyMissing")}</Label>
 *   </Popover.Content>
 * </Popover.Root>
 * ```
 */
export const Popover: PopoverParts = {
  Root: named("Popover.Root", (props) => (
    <SideProvider fallback="bottom">
      <Radix.Root {...props} />
    </SideProvider>
  )),
  Trigger: named("Popover.Trigger", (props) => <Radix.Trigger {...props} />),
  Anchor: named("Popover.Anchor", (props) => <Radix.Anchor {...props} />),
  Content: named("Popover.Content", PopoverContent),
  Close: named("Popover.Close", (props) => <Radix.Close {...props} />),
};
