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
 * Text fields and their labels.
 *
 * @packageDocumentation
 */

import type { ComponentProps, ReactElement } from "react";

import { FOCUS_RING } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";

/**
 * The classes every text field shares: the field edge, the ground, the shell's focus ring and the error state.
 *
 * @remarks
 * Internal to the kit. The edge keeps 3:1 against the ground and the glass around the field, so a field can be found
 * without its placeholder. Focus turns the edge to the ring color and adds the soft ring; forced colors draw an
 * outline instead.
 */
export const FIELD =
  "w-full min-w-0 rounded-md border border-field-edge bg-background text-sm transition-[color,box-shadow] "
  + `motion-reduce:transition-none placeholder:text-muted-foreground focus-visible:border-ring ${FOCUS_RING} `
  + "disabled:cursor-not-allowed disabled:opacity-50 aria-invalid:border-destructive";

/** The properties of {@link Input}: every property of a native `input`. */
export type InputProps = ComponentProps<"input">;

/**
 * Renders a single-line text field in the shell's style.
 *
 * @remarks
 * `type` defaults to `text`. `className` is merged last, so it can override the defaults. A field with
 * `aria-invalid` shows the error state; point `aria-describedby` at the message that says what is wrong. Name the
 * field with a {@link Label} whose `htmlFor` is the field's `id`, or with `aria-label`.
 *
 * @example
 * ```tsx
 * <Label htmlFor="key">Key</Label>
 * <Input id="key" value={key} onChange={(event) => setKey(event.target.value)} />
 * ```
 *
 * @param props - the input properties
 * @returns the field
 */
export function Input({ className, type = "text", ...props }: InputProps): ReactElement {
  return <input type={type} className={cn(FIELD, "h-9 px-3 py-1", className)} {...props} />;
}

/** The properties of {@link Textarea}: every property of a native `textarea`. */
export type TextareaProps = ComponentProps<"textarea">;

/**
 * Renders a text field of several lines in the shell's style, for texts that may break across lines: a translation,
 * a description, a line of dialogue.
 *
 * @remarks
 * It looks like {@link Input}: the same edge, ground, focus ring and error state. It is at least five lines of
 * interface text high and grows with its text where the browser supports `field-sizing`; elsewhere, and beyond a
 * height the caller sets with a `max-h-*` class, it scrolls and can be resized vertically. Enter starts a new line;
 * a form that should submit from it handles the keys itself. `className` is merged last.
 *
 * @example
 * ```tsx
 * <Label htmlFor="text-de">German</Label>
 * <Textarea id="text-de" lang="de" value={text} onChange={(event) => setText(event.target.value)} />
 * ```
 *
 * @param props - the textarea properties
 * @returns the field
 */
export function Textarea({ className, ...props }: TextareaProps): ReactElement {
  return <textarea className={cn(FIELD, "field-sizing-content min-h-20 resize-y px-3 py-2 leading-relaxed", className)} {...props} />;
}

/** The properties of {@link Label}: every property of a native `label`. */
export type LabelProps = ComponentProps<"label">;

/**
 * Renders a field label in the shell's style.
 *
 * @remarks
 * Connect it to its field with `htmlFor`; `className` is merged last.
 *
 * @param props - the label properties
 * @returns the label
 */
export function Label({ className, ...props }: LabelProps): ReactElement {
  // No fixed line height: a label that wraps, as in German or at a phone's width, keeps the line height of its text size.
  return <label className={cn("text-sm font-medium select-none", className)} {...props} />;
}
