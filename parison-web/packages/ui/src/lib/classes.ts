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
 * The class sets of Parison's materials: the menus and the glass.
 *
 * @remarks
 * The class names refer to the kit's component stylesheet, which the shell loads; a module uses them as they are and
 * never defines them itself.
 *
 * @packageDocumentation
 */

/**
 * The classes of an open menu: dense glass with a 12 px radius, a 4 px inset and the shell's compact text.
 *
 * @remarks
 * Put them on the content element of a Radix menu, select or context menu. A menu that needs a width, a height limit
 * or scrolling adds those classes beside these; it never changes the material, the radius or the inset.
 *
 * @example
 * ```tsx
 * <primitives.DropdownMenu.Content className={cn(MENU_CONTENT, "min-w-64")}>…</primitives.DropdownMenu.Content>
 * ```
 */
export const MENU_CONTENT =
  "glass-pane-strong z-50 rounded-[12px] p-1 text-ui text-foreground "
  + "data-[state=open]:animate-in data-[state=open]:fade-in-0 motion-reduce:data-[state=open]:animate-none";

/**
 * The classes that fade an overlay in when it opens, unless the user asks for reduced motion.
 *
 * @remarks
 * Internal to the kit. The reduced-motion class carries the same state variant as the animation, so it is as specific
 * and comes later in the stylesheet; a bare `motion-reduce:animate-none` would lose to `data-[state=open]:animate-in`.
 */
export const MOTION_OPEN = "data-[state=open]:animate-in data-[state=open]:fade-in-0 motion-reduce:data-[state=open]:animate-none";

/**
 * The focus ring of the kit's controls: a 2 px cobalt ring at full strength, at least 3:1 against the glass in both
 * themes, and in forced colors, which drop the ring's shadow, a solid outline in the system's color.
 *
 * @remarks
 * Internal to the kit; the shell's look is unchanged outside forced colors.
 */
export const FOCUS_RING =
  "outline-none focus-visible:ring-2 focus-visible:ring-ring "
  + "forced-colors:focus-visible:outline-2 forced-colors:focus-visible:outline-solid forced-colors:focus-visible:outline-offset-2";

/**
 * The classes of one entry of a menu: at least 28 px high, aligned to the start, a 7 px radius, the glass's hover when
 * it is highlighted and half its strength when it cannot be chosen. In forced colors, which drop the hover's tint,
 * the highlighted entry is framed in the system's highlight color.
 *
 * @remarks
 * An entry with a tick puts it at the start in the 28 px inset {@link MENU_ITEM_TICKED} gives it, so the names line up
 * whether a tick shows or not. An entry with two lines raises its own height beside these classes.
 */
export const MENU_ITEM =
  "relative flex min-h-7 cursor-default items-center gap-2 rounded-[7px] px-2 outline-none select-none "
  + "data-[disabled]:opacity-50 data-[highlighted]:bg-glass-hover "
  + "forced-colors:data-[highlighted]:outline-2 forced-colors:data-[highlighted]:outline-solid "
  + "forced-colors:data-[highlighted]:-outline-offset-2 forced-colors:data-[highlighted]:outline-[Highlight]";

/**
 * The extra classes of an entry that can carry a tick: room for it at the start of the line (the left in a
 * left-to-right language), where {@link MENU_TICK} places it.
 */
export const MENU_ITEM_TICKED = "ps-7";

/**
 * The classes of the tick of a chosen entry: in the inset at the start of the line, level with the first line of the
 * entry, in the accent.
 */
export const MENU_TICK = "absolute top-[7px] start-2 inline-flex text-accent-text";

/**
 * The class of light glass: a translucent pane for surfaces inside the editor frame.
 */
export const GLASS_PANE = "glass-pane";

/**
 * The class of dense glass: menus, popovers and anything that floats over busy content.
 */
export const GLASS_PANE_STRONG = "glass-pane-strong";

/**
 * The class of a prism pane: tinted glass in Parison's indigo with a strong blur and a crisp edge; `PrismPane`
 * renders it.
 */
export const PRISM_PANE = "prism-pane";

/**
 * The class of the translucent tile a stacked prism pane lays behind itself.
 */
export const PRISM_TILE = "prism-tile";

/**
 * The type scale's steps as the kit's components set them: the size, its line height and its weight.
 *
 * @remarks
 * Internal to the kit. Each utility carries the step's line height and weight too; `cn` knows them as font sizes, so a
 * caller's size in `className` replaces the component's and its color stays.
 */
export const TYPE = {
  /** Keys, timestamps, kbd chips, counts beside a mark and initials: 12 px on 16 px, medium. */
  caption: "text-caption",
  /** Interface text, menu entries and buttons: 13 px on 18 px. */
  ui: "text-ui",
} as const;
