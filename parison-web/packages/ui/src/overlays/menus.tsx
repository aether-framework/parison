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
 * Menus in Parison's material: the dropdown menu and the context menu.
 *
 * @packageDocumentation
 */

import { Check } from "lucide-react";
import { ContextMenu as RadixContextMenu, DropdownMenu as RadixDropdownMenu } from "radix-ui";
import type { ComponentProps, ReactElement } from "react";

import { MENU_CONTENT, MENU_ITEM, MENU_ITEM_TICKED, MENU_TICK } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { useMenuContentRef } from "../lib/focus.ts";
import { named, type Part } from "../lib/parts.ts";
import { usePortalContainer } from "./portal.tsx";
import { SideChevron, SideProvider, useSideReport } from "../controls/side-chevron.tsx";

/**
 * A part of a menu: a component taking the properties of the Radix part it wraps, named for React's developer tools.
 *
 * @typeParam P - the properties
 */
export type MenuPart<P> = Part<P>;

/**
 * Where an open menu is portalled to, beside the properties of its Radix content.
 */
export interface MenuPortalProps {
  /**
   * The element the menu is portalled into.
   *
   * @defaultValue the container of the nearest `PortalContainerProvider`, else the end of the document body
   */
  readonly container?: HTMLElement | null;
}

/** The classes of a heading inside a menu: small, muted, aligned with the entries' text. */
const MENU_LABEL = "px-2.5 pt-1.5 pb-1 text-caption text-muted-foreground";

/** The classes of the line between groups of entries. */
const MENU_SEPARATOR = "my-1 h-px bg-border";

/**
 * The classes of the arrow at the end of an entry that opens a submenu. The arrow is a {@link SideChevron}: it points
 * to the side the submenu really opens on, which is the other side when the menu sits against the window's edge.
 */
const SUB_ARROW = "ms-auto text-muted-foreground";

/** The space kept between an open menu and the window's edges, in pixels. */
const COLLISION_PADDING = 8;

/**
 * The parts of {@link DropdownMenu}: the Radix dropdown menu's parts, with the styled ones in Parison's material.
 *
 * @remarks
 * `Content` and `SubContent` are portalled and wear `MENU_CONTENT`; `Item`, `CheckboxItem`, `RadioItem` and
 * `SubTrigger` wear `MENU_ITEM`, the checkable ones with their tick; `Label` and `Separator` are styled to match.
 * The other parts behave exactly like Radix's. Every part merges a given `className` last. `Content` and
 * `SubContent` also take the portal's `container`, and their `forceMount` mounts the portal too.
 */
export interface DropdownMenuParts {
  /** The menu's state; Radix's `Root`. */
  readonly Root: MenuPart<ComponentProps<typeof RadixDropdownMenu.Root>>;
  /** The element that opens the menu; Radix's `Trigger`. */
  readonly Trigger: MenuPart<ComponentProps<typeof RadixDropdownMenu.Trigger>>;
  /** The open menu, portalled and styled. */
  readonly Content: MenuPart<ComponentProps<typeof RadixDropdownMenu.Content> & MenuPortalProps>;
  /** An entry, styled. */
  readonly Item: MenuPart<ComponentProps<typeof RadixDropdownMenu.Item>>;
  /** An entry with a tick, styled. */
  readonly CheckboxItem: MenuPart<ComponentProps<typeof RadixDropdownMenu.CheckboxItem>>;
  /** A group of exclusive entries; Radix's `RadioGroup`. */
  readonly RadioGroup: MenuPart<ComponentProps<typeof RadixDropdownMenu.RadioGroup>>;
  /** One of exclusive entries, styled with a tick. */
  readonly RadioItem: MenuPart<ComponentProps<typeof RadixDropdownMenu.RadioItem>>;
  /** A group of entries; Radix's `Group`. */
  readonly Group: MenuPart<ComponentProps<typeof RadixDropdownMenu.Group>>;
  /** A heading inside the menu, styled. */
  readonly Label: MenuPart<ComponentProps<typeof RadixDropdownMenu.Label>>;
  /** A line between entries, styled. */
  readonly Separator: MenuPart<ComponentProps<typeof RadixDropdownMenu.Separator>>;
  /** A submenu's state; Radix's `Sub`. */
  readonly Sub: MenuPart<ComponentProps<typeof RadixDropdownMenu.Sub>>;
  /** The entry that opens a submenu, styled with an arrow. */
  readonly SubTrigger: MenuPart<ComponentProps<typeof RadixDropdownMenu.SubTrigger>>;
  /** The open submenu, portalled and styled. */
  readonly SubContent: MenuPart<ComponentProps<typeof RadixDropdownMenu.SubContent> & MenuPortalProps>;
}

/**
 * The open dropdown menu, portalled and styled.
 *
 * @param props - the Radix content's properties and the portal's container
 * @returns the menu
 */
function DropdownContent({
  className,
  container,
  forceMount,
  ref,
  ...props
}: ComponentProps<typeof RadixDropdownMenu.Content> & MenuPortalProps): ReactElement {
  const fallback = usePortalContainer();
  const contentRef = useSideReport(useMenuContentRef(ref));
  return (
    <RadixDropdownMenu.Portal container={container ?? fallback} forceMount={forceMount}>
      <RadixDropdownMenu.Content
        ref={contentRef}
        sideOffset={6}
        collisionPadding={COLLISION_PADDING}
        forceMount={forceMount}
        className={cn(MENU_CONTENT, className)}
        {...props}
      />
    </RadixDropdownMenu.Portal>
  );
}

/**
 * The open dropdown submenu, portalled and styled.
 *
 * @param props - the Radix sub-content's properties and the portal's container
 * @returns the submenu
 */
function DropdownSubContent({
  className,
  container,
  forceMount,
  ref,
  ...props
}: ComponentProps<typeof RadixDropdownMenu.SubContent> & MenuPortalProps): ReactElement {
  const fallback = usePortalContainer();
  const contentRef = useSideReport(ref);
  return (
    <RadixDropdownMenu.Portal container={container ?? fallback} forceMount={forceMount}>
      <RadixDropdownMenu.SubContent
        ref={contentRef}
        sideOffset={4}
        collisionPadding={COLLISION_PADDING}
        forceMount={forceMount}
        className={cn(MENU_CONTENT, className)}
        {...props}
      />
    </RadixDropdownMenu.Portal>
  );
}

/**
 * A dropdown menu in Parison's material, opened from a trigger.
 *
 * @remarks
 * Radix supplies the behavior: the arrow keys move between entries, typing jumps to an entry, Enter or Space
 * chooses, Escape closes and returns the focus to the trigger. `Content` opens 6 px from its trigger and keeps 8 px
 * from the window's edges unless `sideOffset` or `collisionPadding` say otherwise. It is portalled into the container
 * of the nearest `PortalContainerProvider`, else to the end of the document body. A dialog opened from an entry gives
 * the focus back to the trigger when it closes.
 *
 * Every arrow follows the side the content really opens on: the arrow of a `SubTrigger` points to the side its
 * submenu is shown on, which is the left when the menu sits against the window's right edge, and a `SideChevron` in
 * the `Trigger` does the same for the menu itself. No arrow turns when its menu opens.
 *
 * @example
 * ```tsx
 * <DropdownMenu.Root>
 *   <DropdownMenu.Trigger asChild><IconButton label={t("more")} icon={<Ellipsis />} /></DropdownMenu.Trigger>
 *   <DropdownMenu.Content align="end">
 *     <DropdownMenu.Item onSelect={rename}>{t("rename")}</DropdownMenu.Item>
 *   </DropdownMenu.Content>
 * </DropdownMenu.Root>
 * ```
 */
export const DropdownMenu: DropdownMenuParts = {
  Root: named("DropdownMenu.Root", (props) => (
    <SideProvider fallback="bottom">
      <RadixDropdownMenu.Root {...props} />
    </SideProvider>
  )),
  Trigger: named("DropdownMenu.Trigger", (props) => <RadixDropdownMenu.Trigger {...props} />),
  Content: named("DropdownMenu.Content", DropdownContent),
  Item: named("DropdownMenu.Item", ({ className, ...props }) => <RadixDropdownMenu.Item className={cn(MENU_ITEM, className)} {...props} />),
  CheckboxItem: named("DropdownMenu.CheckboxItem", ({ className, children, ...props }) => (
    <RadixDropdownMenu.CheckboxItem className={cn(MENU_ITEM, MENU_ITEM_TICKED, className)} {...props}>
      <RadixDropdownMenu.ItemIndicator className={MENU_TICK}>
        <Check aria-hidden className="size-3.5" />
      </RadixDropdownMenu.ItemIndicator>
      {children}
    </RadixDropdownMenu.CheckboxItem>
  )),
  RadioGroup: named("DropdownMenu.RadioGroup", (props) => <RadixDropdownMenu.RadioGroup {...props} />),
  RadioItem: named("DropdownMenu.RadioItem", ({ className, children, ...props }) => (
    <RadixDropdownMenu.RadioItem className={cn(MENU_ITEM, MENU_ITEM_TICKED, className)} {...props}>
      <RadixDropdownMenu.ItemIndicator className={MENU_TICK}>
        <Check aria-hidden className="size-3.5" />
      </RadixDropdownMenu.ItemIndicator>
      {children}
    </RadixDropdownMenu.RadioItem>
  )),
  Group: named("DropdownMenu.Group", (props) => <RadixDropdownMenu.Group {...props} />),
  Label: named("DropdownMenu.Label", ({ className, ...props }) => <RadixDropdownMenu.Label className={cn(MENU_LABEL, className)} {...props} />),
  Separator: named("DropdownMenu.Separator", ({ className, ...props }) => (
    <RadixDropdownMenu.Separator className={cn(MENU_SEPARATOR, className)} {...props} />
  )),
  Sub: named("DropdownMenu.Sub", (props) => (
    <SideProvider fallback="end">
      <RadixDropdownMenu.Sub {...props} />
    </SideProvider>
  )),
  SubTrigger: named("DropdownMenu.SubTrigger", ({ className, children, ...props }) => (
    <RadixDropdownMenu.SubTrigger className={cn(MENU_ITEM, "data-[state=open]:bg-glass-hover", className)} {...props}>
      {children}
      <SideChevron className={SUB_ARROW} />
    </RadixDropdownMenu.SubTrigger>
  )),
  SubContent: named("DropdownMenu.SubContent", DropdownSubContent),
};

/**
 * The parts of {@link ContextMenu}, styled like those of {@link DropdownMenu}.
 */
export interface ContextMenuParts {
  /** The menu's state; Radix's `Root`. */
  readonly Root: MenuPart<ComponentProps<typeof RadixContextMenu.Root>>;
  /** The area that opens the menu on right click or the context menu key; Radix's `Trigger`. */
  readonly Trigger: MenuPart<ComponentProps<typeof RadixContextMenu.Trigger>>;
  /** The open menu, portalled and styled. */
  readonly Content: MenuPart<ComponentProps<typeof RadixContextMenu.Content> & MenuPortalProps>;
  /** An entry, styled. */
  readonly Item: MenuPart<ComponentProps<typeof RadixContextMenu.Item>>;
  /** An entry with a tick, styled. */
  readonly CheckboxItem: MenuPart<ComponentProps<typeof RadixContextMenu.CheckboxItem>>;
  /** A group of exclusive entries; Radix's `RadioGroup`. */
  readonly RadioGroup: MenuPart<ComponentProps<typeof RadixContextMenu.RadioGroup>>;
  /** One of exclusive entries, styled with a tick. */
  readonly RadioItem: MenuPart<ComponentProps<typeof RadixContextMenu.RadioItem>>;
  /** A group of entries; Radix's `Group`. */
  readonly Group: MenuPart<ComponentProps<typeof RadixContextMenu.Group>>;
  /** A heading inside the menu, styled. */
  readonly Label: MenuPart<ComponentProps<typeof RadixContextMenu.Label>>;
  /** A line between entries, styled. */
  readonly Separator: MenuPart<ComponentProps<typeof RadixContextMenu.Separator>>;
  /** A submenu's state; Radix's `Sub`. */
  readonly Sub: MenuPart<ComponentProps<typeof RadixContextMenu.Sub>>;
  /** The entry that opens a submenu, styled with an arrow. */
  readonly SubTrigger: MenuPart<ComponentProps<typeof RadixContextMenu.SubTrigger>>;
  /** The open submenu, portalled and styled. */
  readonly SubContent: MenuPart<ComponentProps<typeof RadixContextMenu.SubContent> & MenuPortalProps>;
}

/**
 * The open context menu, portalled and styled.
 *
 * @param props - the Radix content's properties and the portal's container
 * @returns the menu
 */
function ContextContent({
  className,
  container,
  forceMount,
  ref,
  ...props
}: ComponentProps<typeof RadixContextMenu.Content> & MenuPortalProps): ReactElement {
  const fallback = usePortalContainer();
  const contentRef = useSideReport(useMenuContentRef(ref));
  return (
    <RadixContextMenu.Portal container={container ?? fallback} forceMount={forceMount}>
      <RadixContextMenu.Content ref={contentRef} collisionPadding={COLLISION_PADDING} forceMount={forceMount} className={cn(MENU_CONTENT, className)} {...props} />
    </RadixContextMenu.Portal>
  );
}

/**
 * The open context submenu, portalled and styled.
 *
 * @param props - the Radix sub-content's properties and the portal's container
 * @returns the submenu
 */
function ContextSubContent({
  className,
  container,
  forceMount,
  ref,
  ...props
}: ComponentProps<typeof RadixContextMenu.SubContent> & MenuPortalProps): ReactElement {
  const fallback = usePortalContainer();
  const contentRef = useSideReport(ref);
  return (
    <RadixContextMenu.Portal container={container ?? fallback} forceMount={forceMount}>
      <RadixContextMenu.SubContent
        ref={contentRef}
        sideOffset={4}
        collisionPadding={COLLISION_PADDING}
        forceMount={forceMount}
        className={cn(MENU_CONTENT, className)}
        {...props}
      />
    </RadixContextMenu.Portal>
  );
}

/**
 * A context menu in Parison's material, opened by right click or the context menu key on its trigger area.
 *
 * @remarks
 * Behaves like {@link DropdownMenu} once open; it opens at the pointer and keeps 8 px from the window's edges. A
 * dialog opened from an entry gives the focus back to the element that had it before the menu opened.
 *
 * @example
 * ```tsx
 * <ContextMenu.Root>
 *   <ContextMenu.Trigger asChild><div role="row">…</div></ContextMenu.Trigger>
 *   <ContextMenu.Content>
 *     <ContextMenu.Item onSelect={remove}>{t("remove")}</ContextMenu.Item>
 *   </ContextMenu.Content>
 * </ContextMenu.Root>
 * ```
 */
export const ContextMenu: ContextMenuParts = {
  Root: named("ContextMenu.Root", (props) => (
    <SideProvider fallback="bottom">
      <RadixContextMenu.Root {...props} />
    </SideProvider>
  )),
  Trigger: named("ContextMenu.Trigger", (props) => <RadixContextMenu.Trigger {...props} />),
  Content: named("ContextMenu.Content", ContextContent),
  Item: named("ContextMenu.Item", ({ className, ...props }) => <RadixContextMenu.Item className={cn(MENU_ITEM, className)} {...props} />),
  CheckboxItem: named("ContextMenu.CheckboxItem", ({ className, children, ...props }) => (
    <RadixContextMenu.CheckboxItem className={cn(MENU_ITEM, MENU_ITEM_TICKED, className)} {...props}>
      <RadixContextMenu.ItemIndicator className={MENU_TICK}>
        <Check aria-hidden className="size-3.5" />
      </RadixContextMenu.ItemIndicator>
      {children}
    </RadixContextMenu.CheckboxItem>
  )),
  RadioGroup: named("ContextMenu.RadioGroup", (props) => <RadixContextMenu.RadioGroup {...props} />),
  RadioItem: named("ContextMenu.RadioItem", ({ className, children, ...props }) => (
    <RadixContextMenu.RadioItem className={cn(MENU_ITEM, MENU_ITEM_TICKED, className)} {...props}>
      <RadixContextMenu.ItemIndicator className={MENU_TICK}>
        <Check aria-hidden className="size-3.5" />
      </RadixContextMenu.ItemIndicator>
      {children}
    </RadixContextMenu.RadioItem>
  )),
  Group: named("ContextMenu.Group", (props) => <RadixContextMenu.Group {...props} />),
  Label: named("ContextMenu.Label", ({ className, ...props }) => <RadixContextMenu.Label className={cn(MENU_LABEL, className)} {...props} />),
  Separator: named("ContextMenu.Separator", ({ className, ...props }) => (
    <RadixContextMenu.Separator className={cn(MENU_SEPARATOR, className)} {...props} />
  )),
  Sub: named("ContextMenu.Sub", (props) => (
    <SideProvider fallback="end">
      <RadixContextMenu.Sub {...props} />
    </SideProvider>
  )),
  SubTrigger: named("ContextMenu.SubTrigger", ({ className, children, ...props }) => (
    <RadixContextMenu.SubTrigger className={cn(MENU_ITEM, "data-[state=open]:bg-glass-hover", className)} {...props}>
      {children}
      <SideChevron className={SUB_ARROW} />
    </RadixContextMenu.SubTrigger>
  )),
  SubContent: named("ContextMenu.SubContent", ContextSubContent),
};
