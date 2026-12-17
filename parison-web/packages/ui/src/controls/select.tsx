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
 * Picking one value out of a short list.
 *
 * @packageDocumentation
 */

import { Check, ChevronsUpDown } from "lucide-react";
import { Select as Radix } from "radix-ui";
import { useId, useRef, useState, type ReactElement } from "react";

import { FOCUS_RING, MENU_CONTENT, MENU_ITEM, MENU_ITEM_TICKED, MENU_TICK } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { usePortalContainer } from "../overlays/portal.tsx";

/**
 * One choice of a {@link Select}.
 */
export interface SelectOption {
  /** The value the choice stands for; never empty. */
  readonly value: string;
  /** What the choice is called. */
  readonly label: string;
  /** One line under the label that says what the choice means, if it needs one; it describes the option for assistive technology. */
  readonly description?: string;
  /** Whether the choice is shown but cannot be taken. */
  readonly disabled?: boolean;
  /** Whether the label is a key, id or format name, set monospaced. */
  readonly mono?: boolean;
  /**
   * The language the label is written in, as a BCP 47 tag, when it is not the interface language, such as a
   * language's name in itself ("日本語"); screen readers pronounce it in that language and fonts shape it right.
   */
  readonly lang?: string;
  /**
   * A second name after the label, set apart by a middle dot, in its own language: for a language named in the
   * interface language and in itself, as in "Japanese · 日本語". It shows in the list and in the closed control.
   */
  readonly secondary?: {
    /** The second name. */
    readonly text: string;
    /** Its language as a BCP 47 tag. */
    readonly lang?: string;
  };
}

/**
 * The words of an option: its label in its language, then its second name in its own.
 *
 * @param props - the option
 * @returns the words
 */
function OptionWords({ option }: { readonly option: SelectOption }): ReactElement {
  return (
    <>
      <span lang={option.lang}>{option.label}</span>
      {option.secondary === undefined ? null : (
        <>
          <span aria-hidden> · </span>
          <span lang={option.secondary.lang}>{option.secondary.text}</span>
        </>
      )}
    </>
  );
}

/**
 * The properties of {@link Select}.
 */
export interface SelectProps {
  /** The chosen value: one of the options' values, or the empty string while nothing is chosen. */
  readonly value: string;
  /** Called with the value the user chose. */
  readonly onValueChange: (value: string) => void;
  /** The choices, in the order they are listed. */
  readonly options: readonly SelectOption[];
  /**
   * What the trigger shows while nothing is chosen, already translated.
   *
   * @defaultValue nothing
   */
  readonly placeholder?: string;
  /** The id of the trigger, so a `label` can name it with `htmlFor`. */
  readonly id?: string;
  /** The accessible name of the trigger when no visible label names it. */
  readonly "aria-label"?: string;
  /** Whether the chosen value is wrong; the trigger shows the error state and assistive technology announces it. */
  readonly "aria-invalid"?: boolean;
  /** The ids of the elements that describe the picker, such as a hint or an error message. */
  readonly "aria-describedby"?: string;
  /**
   * The name under which a surrounding form submits the value.
   *
   * @defaultValue not submitted
   */
  readonly name?: string;
  /**
   * Whether a surrounding form cannot be submitted while nothing is chosen.
   *
   * @defaultValue false
   */
  readonly required?: boolean;
  /**
   * Whether the picker cannot be opened.
   *
   * @defaultValue false
   */
  readonly disabled?: boolean;
  /** Extra classes for the trigger, for example its width. */
  readonly className?: string;
  /** Extra classes for the open list, for example a maximum width. */
  readonly contentClassName?: string;
}

/**
 * Picks one value out of a short list: roles, formats and the like.
 *
 * @remarks
 * Built on the Radix select, so it behaves as a list box for keyboard and screen readers: the trigger opens on Enter,
 * Space or the arrow keys, typing jumps to a choice, Escape closes. The menu is the glass of the shell's other menus
 * and marks the chosen value with a tick; a choice can carry a line that explains it, which describes the option to
 * assistive technology. Name the trigger with a `label` (`htmlFor` set to `id`) or with `aria-label`; the open list
 * is named like the trigger. The list is portalled into the container of the nearest `PortalContainerProvider`, else
 * to the end of the document body.
 *
 * With `name`, a surrounding form submits the value through a hidden native select; `required` keeps the form from
 * submitting while nothing is chosen. For a long or open-ended list, such as languages, use {@link Combobox}.
 *
 * @example
 * ```tsx
 * <Label htmlFor="role">Role</Label>
 * <Select
 *   id="role"
 *   value={role}
 *   onValueChange={setRole}
 *   options={[{ value: "VIEWER", label: "Viewer" }, { value: "EDITOR", label: "Editor" }]}
 * />
 * ```
 *
 * @param props - the value, the choices and how the trigger is named
 * @returns the picker
 */
export function Select({
  value,
  onValueChange,
  options,
  placeholder,
  id,
  "aria-label": ariaLabel,
  "aria-invalid": ariaInvalid,
  "aria-describedby": ariaDescribedBy,
  name,
  required = false,
  disabled = false,
  className,
  contentClassName,
}: SelectProps): ReactElement {
  const container = usePortalContainer();
  const base = useId();
  const trigger = useRef<HTMLButtonElement>(null);
  const [listName, setListName] = useState<string | undefined>(ariaLabel);
  const chosen = options.find((option) => option.value === value);
  return (
    <Radix.Root
      value={value}
      onValueChange={onValueChange}
      disabled={disabled}
      name={name}
      required={required}
      onOpenChange={(open) => {
        if (open) {
          // The list is named like the trigger: its aria-label, else the text of the labels that name it.
          const labels = [...(trigger.current?.labels ?? [])].map((label) => label.textContent.trim()).filter((text) => text !== "");
          setListName(ariaLabel ?? (labels.length === 0 ? undefined : labels.join(" ")));
        }
      }}
    >
      <Radix.Trigger
        ref={trigger}
        id={id}
        aria-label={ariaLabel}
        aria-invalid={ariaInvalid}
        aria-describedby={ariaDescribedBy}
        className={cn(
          "inline-flex h-7 min-w-0 shrink-0 items-center justify-between gap-1.5 rounded-[7px] border border-border/70 pe-1.5 ps-2.5 "
            + `text-ui hover:bg-glass-hover ${FOCUS_RING} aria-invalid:border-destructive `
            + "disabled:pointer-events-none disabled:opacity-50 data-[state=open]:bg-glass-hover data-[placeholder]:text-muted-foreground",
          className,
        )}
      >
        <span className={cn("truncate", chosen?.mono === true && "font-mono")}>
          <Radix.Value placeholder={placeholder} />
        </span>
        <Radix.Icon asChild>
          <ChevronsUpDown aria-hidden className="size-3.5 shrink-0 text-muted-foreground" />
        </Radix.Icon>
      </Radix.Trigger>
      <Radix.Portal container={container}>
        <Radix.Content
          position="popper"
          align="end"
          sideOffset={6}
          aria-label={listName}
          className={cn(
            MENU_CONTENT,
            "max-h-[var(--radix-select-content-available-height)] min-w-[var(--radix-select-trigger-width)] overflow-hidden",
            contentClassName,
          )}
        >
          <Radix.Viewport>
            {options.map((option, index) => {
              const described = option.description === undefined ? undefined : `${base}-${index}`;
              return (
                <Radix.Item
                  key={option.value}
                  value={option.value}
                  disabled={option.disabled}
                  aria-describedby={described}
                  className={cn(MENU_ITEM, MENU_ITEM_TICKED, "max-w-72 flex-col items-stretch justify-center gap-0 py-1.5 pe-3")}
                >
                  <Radix.ItemIndicator className={MENU_TICK}>
                    <Check aria-hidden className="size-3.5" />
                  </Radix.ItemIndicator>
                  <Radix.ItemText>
                    <span className={cn("leading-tight", option.mono === true && "font-mono text-caption")}>
                      <OptionWords option={option} />
                    </span>
                  </Radix.ItemText>
                  {described === undefined ? null : (
                    <span id={described} className="mt-0.5 text-caption text-muted-foreground">
                      {option.description}
                    </span>
                  )}
                </Radix.Item>
              );
            })}
          </Radix.Viewport>
        </Radix.Content>
      </Radix.Portal>
    </Radix.Root>
  );
}
