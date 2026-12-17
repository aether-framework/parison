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
 * Prism panes: the material of everything that floats over content in Parison.
 *
 * @packageDocumentation
 */

import type { HTMLAttributes, ReactElement } from "react";

import { PRISM_PANE, PRISM_TILE } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";

/**
 * The properties of {@link PrismPane}.
 */
export interface PrismPaneProps extends HTMLAttributes<HTMLElement> {
  /**
   * The element to render.
   *
   * @defaultValue "div"
   */
  as?: "div" | "section" | "aside" | "header" | "nav";
  /**
   * Lays a second, translucent tile behind the pane, offset toward the lower right, so the two overlap in a darker
   * facet like the tiles of Parison's mark.
   *
   * @defaultValue false
   */
  stacked?: boolean;
  /**
   * Extra classes for the wrapper that holds the pane and its stacked tile; only used with `stacked`.
   */
  wrapperClassName?: string;
}

/**
 * A prism pane: tinted glass in Parison's indigo over whatever lies behind it, with a strong blur and a crisp edge.
 *
 * @remarks
 * Use it for what floats over content: navigation, toolbars, popovers. Text on the pane keeps a contrast of at least
 * 4.5:1 over Parison's backgrounds. Users who ask for reduced transparency or more contrast get a fully opaque pane
 * with a stronger edge.
 *
 * With `stacked`, the pane is wrapped in a `div` that isolates a stacking context and holds the tile behind the pane;
 * panes that belong together are stacked alike, so they stay symmetrical.
 *
 * @example
 * ```tsx
 * <PrismPane as="section" stacked className="p-8">…</PrismPane>
 * ```
 *
 * @param props - the element, whether to stack a tile behind it, and the usual element properties
 * @returns the pane
 */
export function PrismPane({
  as: Element = "div",
  stacked = false,
  wrapperClassName,
  className,
  children,
  ...rest
}: PrismPaneProps): ReactElement {
  const pane = (
    <Element className={cn(PRISM_PANE, className)} {...rest}>
      {children}
    </Element>
  );
  if (!stacked) {
    return pane;
  }
  return (
    <div className={cn("relative isolate", wrapperClassName)}>
      <div aria-hidden className={PRISM_TILE} />
      {pane}
    </div>
  );
}
