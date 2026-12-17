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
 * Buttons in the levels of Parison's action hierarchy.
 *
 * @packageDocumentation
 */

import { cva } from "class-variance-authority";
import { Slot } from "radix-ui";
import { useId, type ComponentProps, type MouseEvent, type ReactElement } from "react";

import { FOCUS_RING, TYPE } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { Tooltip } from "../overlays/tooltip.tsx";

/**
 * The look of a button: its level in the action hierarchy.
 *
 * @remarks
 * - `primary`: filled cobalt with white text at 600. Exactly one per view, the action the view exists for, such as
 *   "Confirm and next", "New string" or "Add member".
 * - `secondary`: tonal, the quiet fill with a hairline and ink text. Any number, grouped. Its icon may carry the
 *   state color of what the action is about.
 * - `tertiary`: ghost, the secondary text with the glass's hover. Navigation-like and rare actions.
 * - `destructive`: filled red, the confirming button of a dialog that asks whether to destroy something; nowhere
 *   else.
 * - `destructive-inline`: the tertiary look in the problem red, for a destructive action in place, such as "Remove"
 *   in a row. It always opens a dialog that names what is lost.
 * - `link`: text in the accent that reads as a link.
 *
 * The older names stay, so existing code keeps working: `default` is `primary`, `outline` is `secondary` and `ghost`
 * is `tertiary`.
 */
export type ButtonVariant =
  | "primary"
  | "secondary"
  | "tertiary"
  | "destructive"
  | "destructive-inline"
  | "link"
  | "default"
  | "outline"
  | "ghost";

/** The size of a button; `icon` is a square for a single icon. */
export type ButtonSize = "default" | "sm" | "lg" | "icon";

/**
 * The choices of {@link buttonVariants}.
 */
export interface ButtonVariantOptions {
  /**
   * The look.
   *
   * @defaultValue "primary"
   */
  readonly variant?: ButtonVariant | null;
  /**
   * The size.
   *
   * @defaultValue "default"
   */
  readonly size?: ButtonSize | null;
  /** Extra classes, appended after the variant's classes. */
  readonly className?: string;
}

/** How every level but the primary looks when it cannot be used: at half its strength. */
const DIMMED = "disabled:opacity-50 aria-disabled:opacity-50";

/**
 * The primary: filled cobalt, semibold. When it cannot be used it loses its fill for a faint wash of the ink with a
 * hairline and its text at half strength, so a button that does nothing is never the most salient thing on the
 * screen. The wash is translucent rather than the opaque secondary fill, so on the dark glass it stays part of the
 * pane instead of reading as a solid slab.
 */
const PRIMARY =
  "border border-transparent bg-primary font-semibold text-primary-foreground not-aria-disabled:hover:bg-primary/90 "
  + "disabled:border-foreground/10 disabled:bg-foreground/[0.05] disabled:text-foreground/50 "
  + "aria-disabled:border-foreground/10 aria-disabled:bg-foreground/[0.05] aria-disabled:text-foreground/50";

/** The secondary: the quiet fill, a hairline and ink text. */
const SECONDARY = `border border-border bg-secondary text-secondary-foreground not-aria-disabled:hover:bg-accent ${DIMMED}`;

/** The tertiary: no fill, the secondary text, the glass's hover. */
const TERTIARY = `text-text-secondary not-aria-disabled:hover:bg-glass-hover not-aria-disabled:hover:text-foreground ${DIMMED}`;

/**
 * The class sets of every variant and size, as `class-variance-authority` composes them.
 *
 * @remarks
 * The base classes give every button the same shape: an inline flex row in the interface text, the shell's focus
 * ring (a solid outline in forced colors), no transitions when the user asks for reduced motion, no pointer events
 * when disabled, and 16 px icons unless an icon carries its own size class. The filled destructive variant writes in
 * `--destructive-foreground`, which keeps 4.5:1 on the destructive red in both themes; the inline one in the problem
 * text color, at least 4.5:1 on the glass.
 */
const variants = cva(
  `inline-flex shrink-0 items-center justify-center gap-2 rounded-md ${TYPE.ui} font-medium whitespace-nowrap `
    + `transition-colors motion-reduce:transition-none ${FOCUS_RING} disabled:pointer-events-none `
    + "aria-disabled:cursor-not-allowed [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
  {
    variants: {
      variant: {
        primary: PRIMARY,
        default: PRIMARY,
        secondary: SECONDARY,
        outline: SECONDARY,
        tertiary: TERTIARY,
        ghost: TERTIARY,
        destructive: `bg-destructive font-semibold text-destructive-foreground not-aria-disabled:hover:bg-destructive/90 ${DIMMED}`,
        "destructive-inline": `text-state-problem-text not-aria-disabled:hover:bg-glass-hover ${DIMMED}`,
        link: `text-accent-text underline-offset-4 not-aria-disabled:hover:underline ${DIMMED}`,
      },
      size: {
        default: "h-9 px-4",
        sm: "h-8 px-3",
        lg: "h-10 px-6",
        icon: "size-9",
      },
    },
    defaultVariants: { variant: "primary", size: "default" },
  },
);

/**
 * Returns the classes of a button variant and size, so that links and other elements can look like a button without
 * rendering one.
 *
 * @remarks
 * The extra classes are appended, not merged; pass the result through {@link cn} with further classes when they
 * should override the variant's.
 *
 * @example
 * ```tsx
 * <a href="/docs" className={buttonVariants({ variant: "secondary", size: "sm" })}>Docs</a>
 * ```
 *
 * @param options - the variant, the size and extra classes
 * @returns the class string
 */
export function buttonVariants(options?: ButtonVariantOptions): string {
  return variants({ variant: options?.variant, size: options?.size, className: options?.className });
}

/**
 * The properties of {@link Button}: every property of a native `button` plus the variant, the size, `asChild` and
 * the reason a disabled button gives.
 */
export type ButtonProps = ComponentProps<"button"> & {
  /**
   * The look: the button's level in the action hierarchy.
   *
   * @defaultValue "primary"
   */
  variant?: ButtonVariant | null;
  /**
   * The size.
   *
   * @defaultValue "default"
   */
  size?: ButtonSize | null;
  /**
   * Renders the only child element with the button's classes and behavior instead of a `button` element.
   *
   * @defaultValue false
   */
  asChild?: boolean;
  /**
   * Why the button cannot be used right now, already translated, such as "Fix the placeholder first". Only read
   * while `disabled` is set: the button then stays focusable, shows the reason in a tooltip on hover and focus, is
   * described by it for assistive technology, and ignores presses.
   *
   * @defaultValue no reason; a disabled button is simply disabled
   */
  disabledReason?: string;
};

/**
 * Renders a button at one level of Parison's action hierarchy.
 *
 * @remarks
 * A view has at most one `primary` button: the action the view exists for. Everything else is `secondary` (tonal),
 * `tertiary` (ghost) or, for destroying something in place, `destructive-inline`; the filled `destructive` belongs to
 * the confirming button of the dialog that asks first.
 *
 * `className` is merged after the variant classes, so it can override them. With `asChild` the button renders its
 * single child, for example a link, and passes all properties to it. Like a native button, it submits a surrounding
 * form unless `type="button"` is given.
 *
 * A disabled primary never draws the eye: it takes the secondary look with its text at half strength. Prefer leaving
 * a button enabled and explaining on press what is missing; where it must be disabled, give `disabledReason`. The
 * button is then marked `aria-disabled` instead of `disabled`, so it keeps the focus and a keyboard user can read
 * why; presses do nothing, also in a form.
 *
 * @example
 * ```tsx
 * <Button onClick={confirmAndNext}>{t("confirmAndNext")}</Button>
 * <Button variant="secondary" onClick={skip}>{t("skip")}</Button>
 * <Button disabled={problems > 0} disabledReason={t("fixProblemsFirst")} onClick={confirm}>{t("confirm")}</Button>
 * ```
 *
 * @param props - the button properties
 * @returns the rendered button
 */
export function Button({
  className,
  variant,
  size,
  asChild = false,
  disabled,
  disabledReason,
  onClick,
  "aria-describedby": describedBy,
  ...props
}: ButtonProps): ReactElement {
  const reasonId = useId();
  const Component = asChild ? Slot.Root : "button";
  const classes = cn(buttonVariants({ variant, size, className }));
  if (disabled !== true || disabledReason === undefined) {
    return (
      <Component data-slot="button" className={classes} disabled={disabled} onClick={onClick} aria-describedby={describedBy} {...props} />
    );
  }
  const ignore = (event: MouseEvent<HTMLButtonElement>): void => {
    event.preventDefault();
    event.stopPropagation();
  };
  return (
    <>
      <Tooltip content={disabledReason}>
        <Component
          data-slot="button"
          className={classes}
          aria-disabled
          aria-describedby={describedBy === undefined ? reasonId : `${describedBy} ${reasonId}`}
          onClick={ignore}
          {...props}
        />
      </Tooltip>
      <span id={reasonId} hidden>
        {disabledReason}
      </span>
    </>
  );
}
