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
 * Buttons that show only an icon, and keyboard keys.
 *
 * @packageDocumentation
 */

import type { ComponentProps, ReactElement, ReactNode } from "react";

import { buttonVariants, type ButtonProps } from "./button.tsx";
import { FOCUS_RING } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { Tooltip } from "../overlays/tooltip.tsx";
import type { TooltipSide } from "../overlays/tooltip.tsx";

/**
 * The properties of {@link IconButton}: those of a button, with a required label and an icon instead of children.
 */
export type IconButtonProps = Omit<ButtonProps, "children" | "aria-label" | "asChild" | "size"> & {
  /** What the button does, already translated; its accessible name and its tooltip. */
  label: string;
  /** The icon, decorative; it is hidden from assistive technology. */
  icon: ReactNode;
  /**
   * The size: the shell's 28 px compact square, or the 36 px default square.
   *
   * @defaultValue "compact"
   */
  size?: "compact" | "default";
  /**
   * Shows the label in the kit's {@link Tooltip}, on hover and on keyboard focus, instead of the browser's own
   * tooltip, which appears on hover only.
   *
   * @defaultValue false
   */
  tooltip?: boolean;
  /**
   * Richer content for the tooltip than the label, such as a tool's name with its key and a sentence of what it
   * does; only used with `tooltip`. The label stays the accessible name.
   */
  tooltipContent?: ReactNode;
  /**
   * The side of the control the tooltip appears on.
   *
   * @defaultValue "top"
   */
  tooltipSide?: TooltipSide;
};

/**
 * The quiet look of the shell's toolbar buttons: muted until hovered, the glass's hover, the shell's focus ring.
 */
const QUIET =
  "inline-flex shrink-0 items-center justify-center text-muted-foreground hover:bg-glass-hover hover:text-foreground "
  + `${FOCUS_RING} disabled:pointer-events-none disabled:opacity-50 `
  + "[&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4";

/** The square of each size: 28 px with the shell's 7 px radius, or 36 px with the button radius. */
const SQUARE = { compact: "size-7 rounded-[7px]", default: "size-9 rounded-md" } as const;

/**
 * A square button that shows only an icon; the label names it for assistive technology and appears as a tooltip.
 *
 * @remarks
 * The label is required, so an icon button can never be nameless; it becomes `aria-label` and, by default, the
 * native `title`, which the browser shows on hover. With `tooltip`, the label appears in the kit's {@link Tooltip}
 * instead, on hover and on keyboard focus alike, which suits toolbars that are used from the keyboard. The target is
 * at least 24 px in either size.
 *
 * Without a `variant` the button has the quiet look of the shell's toolbars: a muted icon that lights up on hover.
 * With a `variant` it takes that {@link Button} variant's colors in the chosen square. `type` defaults to `button`,
 * so an icon button inside a form never submits it by accident. Icons without a size class are drawn at 16 px.
 *
 * @example
 * ```tsx
 * <IconButton label={t("addEntry")} icon={<Plus />} onClick={add} />
 * ```
 *
 * @param props - the label, the icon and the button properties
 * @returns the button
 */
export function IconButton({
  label,
  icon,
  size = "compact",
  variant,
  tooltip = false,
  tooltipContent,
  tooltipSide,
  className,
  type = "button",
  ...props
}: IconButtonProps): ReactElement {
  const look = variant === undefined || variant === null ? QUIET : buttonVariants({ variant, size: "icon" });
  const button = (
    <button type={type} aria-label={label} title={tooltip ? undefined : label} className={cn(look, SQUARE[size], className)} {...props}>
      <span aria-hidden className="contents">
        {icon}
      </span>
    </button>
  );
  return tooltip ? (
    <Tooltip content={tooltipContent ?? label} {...(tooltipSide === undefined ? {} : { side: tooltipSide })}>
      {button}
    </Tooltip>
  ) : (
    button
  );
}

/** The properties of {@link Kbd}: every property of a native `kbd`. */
export type KbdProps = ComponentProps<"kbd">;

/**
 * Shows a key or a key combination, such as `Ctrl` `S`, in the shell's key style.
 *
 * @remarks
 * A small framed key in the interface face set monospaced; `className` is merged last. Write one `Kbd` per key of a
 * combination, so each key gets its own frame.
 *
 * @example
 * ```tsx
 * <Kbd>F8</Kbd>
 * ```
 *
 * @param props - the key text and the element properties
 * @returns the key
 */
export function Kbd({ className, ...props }: KbdProps): ReactElement {
  return <kbd className={cn("rounded-[5px] border border-border px-1.5 py-px text-caption text-foreground", className)} {...props} />;
}
