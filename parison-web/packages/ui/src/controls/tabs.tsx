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
 * Tabs: views of one subject that share a place, one at a time.
 *
 * @packageDocumentation
 */

import { Tabs as Radix } from "radix-ui";
import type { ComponentProps } from "react";

import { FOCUS_RING } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { named, type Part } from "../lib/parts.ts";

/**
 * The classes of the row of tabs: a hairline under it, as under the shell's editor tabs. The row scrolls sideways when
 * the tabs do not fit, and a scrolling box may shrink to nothing in a flex column; `min-h-fit` keeps the row its full
 * height there, so long content below never squeezes the tabs under the header.
 */
const LIST = "flex min-h-fit min-w-0 items-stretch gap-1 overflow-x-auto border-b border-border/70 [scrollbar-width:none]";

/**
 * The classes of one tab: compact muted text that turns to the foreground when chosen, with a 2 px accent line on the
 * hairline below it; in forced colors, which drop the line's color, the chosen tab is underlined as well. The focus
 * ring is drawn inside the tab, so the scrolling row does not cut it off.
 */
const TRIGGER =
  "relative inline-flex h-8 shrink-0 items-center gap-1.5 rounded-[6px] px-2.5 text-ui whitespace-nowrap text-muted-foreground "
  + "hover:text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset "
  + "forced-colors:focus-visible:outline-2 forced-colors:focus-visible:outline-solid forced-colors:focus-visible:-outline-offset-2 "
  + "disabled:pointer-events-none disabled:opacity-50 "
  + "after:absolute after:inset-x-1.5 after:-bottom-px after:h-0.5 after:rounded-full after:content-[''] "
  + "data-[state=active]:text-foreground data-[state=active]:after:bg-primary "
  + "after:forced-color-adjust-none forced-colors:data-[state=active]:after:bg-[Highlight] "
  + "forced-colors:data-[state=active]:underline forced-colors:data-[state=active]:underline-offset-4 "
  + "[&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-3.5";

/** The classes of a tab's panel: it takes the focus as a whole, so it shows the ring when it has it. */
const CONTENT = `min-h-0 ${FOCUS_RING}`;

/**
 * The parts of {@link Tabs}: Radix's tabs parts, with `List`, `Trigger` and `Content` in Parison's style.
 */
export interface TabsParts {
  /** The tabs' state: `value` and `onValueChange`, or `defaultValue`; Radix's `Root`. */
  readonly Root: Part<ComponentProps<typeof Radix.Root>>;
  /** The row of tabs, styled; name it with `aria-label`. */
  readonly List: Part<ComponentProps<typeof Radix.List>>;
  /** One tab, styled; its `value` names the panel it shows. */
  readonly Trigger: Part<ComponentProps<typeof Radix.Trigger>>;
  /** The panel of one tab, shown while its tab is chosen. */
  readonly Content: Part<ComponentProps<typeof Radix.Content>>;
}

/**
 * Tabs in Parison's style: a row of compact tabs over a hairline, the chosen one marked by an accent line.
 *
 * @remarks
 * Radix supplies the behavior of the ARIA tabs pattern: the row is one stop of the Tab key, the arrow keys move
 * between tabs (mirrored in a right-to-left text) and choose them as they go, Home and End reach the first and last
 * tab, and each panel is named by its tab. Pass `activationMode="manual"` to `Root` when showing a panel is expensive,
 * so the arrow keys only move and Enter or Space chooses. Every part merges a given `className` last.
 *
 * @example
 * ```tsx
 * <Tabs.Root value={view} onValueChange={setView}>
 *   <Tabs.List aria-label={t("views")}>
 *     <Tabs.Trigger value="texts">{t("texts")}</Tabs.Trigger>
 *     <Tabs.Trigger value="history">{t("history")}</Tabs.Trigger>
 *   </Tabs.List>
 *   <Tabs.Content value="texts">…</Tabs.Content>
 *   <Tabs.Content value="history">…</Tabs.Content>
 * </Tabs.Root>
 * ```
 */
export const Tabs: TabsParts = {
  Root: named("Tabs.Root", (props) => <Radix.Root {...props} />),
  List: named("Tabs.List", ({ className, ...props }) => <Radix.List className={cn(LIST, className)} {...props} />),
  Trigger: named("Tabs.Trigger", ({ className, ...props }) => <Radix.Trigger className={cn(TRIGGER, className)} {...props} />),
  Content: named("Tabs.Content", ({ className, ...props }) => <Radix.Content className={cn(CONTENT, className)} {...props} />),
};
