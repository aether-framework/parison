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
 * A box to tick.
 *
 * @packageDocumentation
 */

import { Check, Minus } from "lucide-react";
import { Checkbox as Radix } from "radix-ui";
import type { ReactElement } from "react";

import { FOCUS_RING } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";

/**
 * The properties of {@link Checkbox}.
 */
export interface CheckboxProps {
  /** Whether the box is ticked; `"indeterminate"` for a box that stands for a mixed group. */
  readonly checked: boolean | "indeterminate";
  /** Called with the new state when the user ticks or unticks the box; a mixed box becomes ticked. */
  readonly onCheckedChange: (checked: boolean) => void;
  /** The id of the box, so a `label` can name it with `htmlFor`. */
  readonly id?: string;
  /** The accessible name when no visible label names the box. */
  readonly "aria-label"?: string;
  /** The ids of the elements that describe the box, such as a hint. */
  readonly "aria-describedby"?: string;
  /** Whether the state is wrong, for example a required box left empty. */
  readonly "aria-invalid"?: boolean;
  /**
   * The name under which a surrounding form submits the box.
   *
   * @defaultValue not submitted
   */
  readonly name?: string;
  /**
   * The value a surrounding form submits for a ticked box.
   *
   * @defaultValue "on"
   */
  readonly value?: string;
  /**
   * Whether a surrounding form cannot be submitted while the box is empty.
   *
   * @defaultValue false
   */
  readonly required?: boolean;
  /**
   * Whether the box cannot be changed.
   *
   * @defaultValue false
   */
  readonly disabled?: boolean;
  /** Extra classes for the box. */
  readonly className?: string;
}

/**
 * A box to tick, in the shell's style: 16 px with a firm edge, filled in the accent with a tick when chosen.
 *
 * @remarks
 * Built on the Radix checkbox: it is a `checkbox` for assistive technology, Space toggles it, and a surrounding form
 * submits it through a hidden native checkbox when it has a `name`. The edge keeps 3:1 against the ground; the focus
 * ring stands 2 px off the box in the ground's color, so it stays apart from a ticked box's fill; the area
 * that takes a click or a tap reaches 4 px beyond the box, 24 px in all. A mixed box shows a dash and is announced
 * as mixed. Name it with a {@link Label} whose `htmlFor` is the box's `id`, which also makes the label's text
 * clickable, or with `aria-label`.
 *
 * @example
 * ```tsx
 * <div className="flex items-center gap-2">
 *   <Checkbox id="only-missing" checked={onlyMissing} onCheckedChange={setOnlyMissing} />
 *   <Label htmlFor="only-missing">{t("onlyMissing")}</Label>
 * </div>
 * ```
 *
 * @param props - the state, how it changes and how the box is named
 * @returns the box
 */
export function Checkbox({
  checked,
  onCheckedChange,
  id,
  "aria-label": ariaLabel,
  "aria-describedby": ariaDescribedBy,
  "aria-invalid": ariaInvalid,
  name,
  value,
  required = false,
  disabled = false,
  className,
}: CheckboxProps): ReactElement {
  return (
    <Radix.Root
      id={id}
      checked={checked}
      onCheckedChange={(next) => onCheckedChange(next === true)}
      aria-label={ariaLabel}
      aria-describedby={ariaDescribedBy}
      aria-invalid={ariaInvalid}
      name={name}
      value={value}
      required={required}
      disabled={disabled}
      className={cn(
        "relative inline-flex size-4 shrink-0 items-center justify-center rounded-[4px] border border-field-edge bg-background "
          + `text-primary-foreground transition-colors motion-reduce:transition-none ${FOCUS_RING} `
          // A ticked box is filled in the accent, the ring's own color: a gap in the ground keeps the ring apart from it.
          + "focus-visible:ring-offset-2 focus-visible:ring-offset-background "
          + "before:absolute before:-inset-1 before:content-[''] aria-invalid:border-destructive "
          + "data-[state=checked]:border-primary data-[state=checked]:bg-primary "
          + "data-[state=indeterminate]:border-primary data-[state=indeterminate]:bg-primary "
          + "disabled:cursor-not-allowed disabled:opacity-50",
        className,
      )}
    >
      <Radix.Indicator className="flex items-center justify-center">
        {checked === "indeterminate" ? <Minus aria-hidden className="size-3" strokeWidth={3} /> : <Check aria-hidden className="size-3" strokeWidth={3} />}
      </Radix.Indicator>
    </Radix.Root>
  );
}
