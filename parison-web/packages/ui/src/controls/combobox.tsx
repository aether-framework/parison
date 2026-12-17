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
 * Picking one value out of a long list by typing: languages, keys, documents.
 *
 * @packageDocumentation
 */

import { Check, ChevronsUpDown } from "lucide-react";
import { Popover as Radix } from "radix-ui";
import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent, type ReactElement } from "react";

import { MENU_CONTENT, MENU_ITEM, MENU_ITEM_TICKED, MENU_TICK } from "../lib/classes.ts";
import { cn } from "../lib/cn.ts";
import { FIELD } from "./input.tsx";
import { useUiT } from "../lib/messages.ts";
import { usePortalContainer } from "../overlays/portal.tsx";

/**
 * One choice of a {@link Combobox}.
 */
export interface ComboboxOption {
  /** The value the choice stands for; never empty and unique within the options. */
  readonly value: string;
  /** What the choice is called; what the field shows once it is chosen. */
  readonly label: string;
  /** One line under the label that says more, if it helps to tell choices apart; it describes the option for assistive technology. */
  readonly description?: string;
  /** Further words the choice is found by, such as its name in another language or a common abbreviation. */
  readonly keywords?: readonly string[];
  /** Whether the choice is shown but cannot be taken. */
  readonly disabled?: boolean;
  /** Whether the label is a key, id or code, set monospaced. */
  readonly mono?: boolean;
}

/**
 * The properties of {@link Combobox}.
 */
export interface ComboboxProps {
  /** The chosen value, or `null` while nothing is chosen; a value outside the options is shown as it is. */
  readonly value: string | null;
  /** Called with the value the user chose. */
  readonly onValueChange: (value: string) => void;
  /** The choices, in the order they are listed. */
  readonly options: readonly ComboboxOption[];
  /**
   * Accepts a typed text that matches no choice as a value of its own: returns the value it stands for, or `null`
   * when it is not acceptable. While it returns a value, the list ends with an entry that takes it.
   *
   * @defaultValue only the options can be chosen
   */
  readonly acceptTyped?: (text: string) => string | null;
  /**
   * Tells whether a choice matches what the user typed.
   *
   * @defaultValue a choice matches when its label, its value or one of its keywords contains the text, ignoring case
   *   and accents
   */
  readonly filter?: (option: ComboboxOption, text: string) => boolean;
  /**
   * What the empty field shows, already translated.
   *
   * @defaultValue nothing
   */
  readonly placeholder?: string;
  /** The id of the field, so a `label` can name it with `htmlFor`. */
  readonly id?: string;
  /** The accessible name of the field when no visible label names it. */
  readonly "aria-label"?: string;
  /** Whether the chosen value is wrong; the field shows the error state and assistive technology announces it. */
  readonly "aria-invalid"?: boolean;
  /** The ids of the elements that describe the field, such as a hint or an error message. */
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
   * Whether the field cannot be used.
   *
   * @defaultValue false
   */
  readonly disabled?: boolean;
  /** Extra classes for the field's wrapper, for example its width. */
  readonly className?: string;
  /**
   * Called with what the user typed whenever it changes, and with an empty text when the list closes; for choices
   * that come from a search, together with a `filter` that keeps every option.
   *
   * @defaultValue nothing is called
   */
  readonly onQueryChange?: (text: string) => void;
  /**
   * What the open list says when it has no entry, already translated, such as "Type two letters of a name" while a
   * search waits for more text.
   *
   * @defaultValue "No matches"
   */
  readonly emptyText?: string;
}

/**
 * Turns a text into the form it is compared in: lower case, without accents.
 *
 * @param text - the text
 * @returns the folded text
 */
function fold(text: string): string {
  return text.normalize("NFKD").replace(/\p{M}/gu, "").toLocaleLowerCase();
}

/**
 * The default filter: the label, the value or a keyword contains the text, ignoring case and accents.
 *
 * @param option - the choice
 * @param text - what the user typed
 * @returns whether the choice matches
 */
function matches(option: ComboboxOption, text: string): boolean {
  const query = fold(text.trim());
  return query === "" || [option.label, option.value, ...(option.keywords ?? [])].some((candidate) => fold(candidate).includes(query));
}

/** An entry of the open list: a choice, or the typed text taken as a value of its own. */
interface Entry {
  /** The value it chooses. */
  readonly value: string;
  /** What it shows. */
  readonly label: string;
  /** The choice it stands for, or `null` for the typed text. */
  readonly option: ComboboxOption | null;
}

/**
 * Picks one value out of a long list by typing: a text field that filters the choices below it as the user types.
 *
 * @remarks
 * Follows the ARIA combobox pattern with a list box: the focus stays in the field while the arrow keys move through
 * the choices, which assistive technology follows through `aria-activedescendant`. Typing opens the list and filters
 * it; ArrowDown and ArrowUp open it and move through it, wrapping around; Enter or a click chooses; Escape closes the
 * list and puts the chosen value's label back, and a second Escape reaches whatever is around (a dialog closes). Home
 * and End stay in the text. Focusing or clicking the field while it shows the chosen value selects that text, so what
 * the user types next replaces it instead of being added to the end of the label. Enter while an input method is composing a word, as in Japanese, goes to the input
 * method. When the field loses the focus, the list closes and the field shows the chosen value again; typing alone
 * never changes the value.
 *
 * The list is the glass of the shell's menus, portalled into the container of the nearest `PortalContainerProvider`,
 * else to the end of the document body. The chosen value carries a tick. When nothing matches, the list says so and
 * a status line announces it. With `acceptTyped`, the list ends with an entry that takes the typed text itself, for
 * example a language tag that has no name. Name the field with a `label` (`htmlFor` set to `id`) or with
 * `aria-label`; the list is named like the field.
 *
 * Choices that come from a server search follow what the user types through `onQueryChange`: the screen asks the
 * server and passes the answer as `options`, with a `filter` that keeps every option, and says through `emptyText`
 * why the list is empty (too little typed, still searching, nobody found).
 *
 * For a short, fixed list use {@link Select}.
 *
 * @example
 * ```tsx
 * const options = useMemo(
 *   () => tags.map((tag) => ({ value: tag, label: languageName(tag, language), mono: false, keywords: [tag] })),
 *   [tags, language],
 * );
 * <Label htmlFor="locale">{t("language")}</Label>
 * <Combobox
 *   id="locale"
 *   value={locale}
 *   onValueChange={setLocale}
 *   options={options}
 *   acceptTyped={(text) => (isLanguageTag(text) ? text : null)}
 * />
 * ```
 *
 * @param props - the value, the choices, how typed text is treated and how the field is named
 * @returns the field and its list
 */
export function Combobox({
  value,
  onValueChange,
  options,
  acceptTyped,
  filter = matches,
  placeholder,
  id,
  "aria-label": ariaLabel,
  "aria-invalid": ariaInvalid,
  "aria-describedby": ariaDescribedBy,
  name,
  required = false,
  disabled = false,
  className,
  onQueryChange,
  emptyText,
}: ComboboxProps): ReactElement {
  const t = useUiT();
  const container = usePortalContainer();
  const base = useId();
  const listId = `${base}-list`;
  const input = useRef<HTMLInputElement>(null);
  const list = useRef<HTMLUListElement>(null);
  const [open, setOpen] = useState(false);
  // What the user typed since the field showed the chosen value; null while it shows the chosen value.
  const [query, setQuery] = useState<string | null>(null);
  const [active, setActive] = useState(-1);
  const [listName, setListName] = useState<string | undefined>(ariaLabel);
  // The text last told to onQueryChange, so closing the list twice tells it once.
  const reported = useRef("");

  const chosen = options.find((option) => option.value === value);
  const shown = query ?? chosen?.label ?? value ?? "";

  const entries = useMemo<readonly Entry[]>(() => {
    const text = query ?? "";
    const found: Entry[] = options
      .filter((option) => filter(option, text))
      .map((option) => ({ value: option.value, label: option.label, option }));
    const typed = acceptTyped === undefined || text.trim() === "" ? null : acceptTyped(text.trim());
    if (typed !== null && !options.some((option) => option.value === typed)) {
      found.push({ value: typed, label: t("useTyped", { text: typed }), option: null });
    }
    return found;
  }, [options, filter, acceptTyped, query, t]);

  const enabled = (index: number): boolean => entries[index] !== undefined && entries[index].option?.disabled !== true;
  const optionId = (index: number): string => `${base}-option-${index}`;

  /**
   * Finds the next enabled entry from an index in a direction, wrapping around.
   *
   * @param from - the index to start from, excluded; -1 starts before the first entry
   * @param step - 1 to move down, -1 to move up
   * @returns the index, or -1 when no entry is enabled
   */
  const next = (from: number, step: 1 | -1): number => {
    const count = entries.length;
    for (let moved = 1; moved <= count; moved += 1) {
      const index = (((from + step * moved) % count) + count) % count;
      if (enabled(index)) {
        return index;
      }
    }
    return -1;
  };

  /**
   * Opens the list, named like the field: its `aria-label`, else the text of the labels that name it.
   */
  const openList = (): void => {
    if (disabled) {
      return;
    }
    const labels = [...(input.current?.labels ?? [])].map((label) => label.textContent.trim()).filter((text) => text !== "");
    setListName(ariaLabel ?? (labels.length === 0 ? undefined : labels.join(" ")));
    setOpen(true);
  };

  /**
   * Tells `onQueryChange` a typed text, once for each change.
   *
   * @param text - what the field holds now
   */
  const report = (text: string): void => {
    if (reported.current !== text) {
      reported.current = text;
      onQueryChange?.(text);
    }
  };

  /**
   * Closes the list and shows the chosen value again.
   */
  const close = (): void => {
    setOpen(false);
    setQuery(null);
    setActive(-1);
    report("");
  };

  /**
   * Chooses an entry, if it can be chosen, and closes the list.
   *
   * @param index - the entry's index
   */
  const choose = (index: number): void => {
    const entry = entries[index];
    if (entry === undefined || !enabled(index)) {
      return;
    }
    onValueChange(entry.value);
    close();
  };

  // The highlighted entry: kept in range as the list changes, the chosen value's or the first enabled one when none
  // is highlighted yet.
  const highlighted = open
    ? enabled(active)
      ? active
      : (() => {
          const selected = entries.findIndex((entry) => entry.value === value);
          return query === null && selected !== -1 && enabled(selected) ? selected : next(-1, 1);
        })()
    : -1;

  useEffect(() => {
    if (highlighted !== -1) {
      document.getElementById(optionId(highlighted))?.scrollIntoView({ block: "nearest" });
    }
  });

  /**
   * Moves through, chooses from and closes the list from the keyboard.
   *
   * @param event - the key
   */
  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>): void => {
    if (event.nativeEvent.isComposing) {
      return;
    }
    switch (event.key) {
      case "ArrowDown":
      case "ArrowUp": {
        event.preventDefault();
        if (!open) {
          openList();
          return;
        }
        if (!event.altKey) {
          setActive(next(highlighted, event.key === "ArrowDown" ? 1 : -1));
        }
        return;
      }
      case "Enter": {
        if (open) {
          event.preventDefault();
          choose(highlighted);
        }
        return;
      }
      case "Escape": {
        if (open || query !== null) {
          event.preventDefault();
          event.stopPropagation();
          close();
        }
        return;
      }
      default:
        return;
    }
  };

  const empty = emptyText ?? t("noMatches");
  const status = open && entries.length === 0 ? empty : "";

  return (
    <Radix.Root open={open && !disabled} onOpenChange={(next) => (next ? openList() : close())}>
      <Radix.Anchor asChild>
        <div className={cn("relative w-full min-w-0", className)}>
          <input
            ref={input}
            id={id}
            type="text"
            role="combobox"
            aria-label={ariaLabel}
            aria-expanded={open}
            aria-controls={open ? listId : undefined}
            aria-autocomplete="list"
            aria-activedescendant={open && highlighted !== -1 ? optionId(highlighted) : undefined}
            aria-invalid={ariaInvalid}
            aria-describedby={ariaDescribedBy}
            autoComplete="off"
            spellCheck={false}
            required={required}
            disabled={disabled}
            placeholder={placeholder}
            value={shown}
            onChange={(event) => {
              setQuery(event.target.value);
              setActive(-1);
              report(event.target.value);
              if (!open) {
                openList();
              }
            }}
            onFocus={(event) => (query === null ? event.currentTarget.select() : undefined)}
            onClick={(event) => {
              // While the field shows the chosen value, a click selects it, so what is typed next replaces it.
              if (query === null) {
                event.currentTarget.select();
              }
              if (!open) {
                openList();
              }
            }}
            onKeyDown={onKeyDown}
            onBlur={(event) => {
              const target = event.relatedTarget;
              if (!(target instanceof Node && list.current?.contains(target) === true)) {
                close();
              }
            }}
            className={cn(FIELD, "h-9 ps-3 pe-9", chosen?.mono === true && query === null && "font-mono")}
          />
          <button
            type="button"
            tabIndex={-1}
            aria-label={t("showChoices")}
            aria-expanded={open}
            aria-controls={open ? listId : undefined}
            disabled={disabled}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => {
              if (open) {
                close();
              } else {
                input.current?.focus();
                openList();
              }
            }}
            className="absolute inset-y-0 end-0 inline-flex w-9 items-center justify-center text-muted-foreground hover:text-foreground disabled:opacity-50"
          >
            <ChevronsUpDown aria-hidden className="size-4" />
          </button>
          {name === undefined ? null : <input type="hidden" name={name} value={value ?? ""} />}
          <span role="status" className="sr-only">
            {status}
          </span>
        </div>
      </Radix.Anchor>
      <Radix.Portal container={container}>
        <Radix.Content
          align="start"
          sideOffset={6}
          collisionPadding={8}
          onOpenAutoFocus={(event) => event.preventDefault()}
          onCloseAutoFocus={(event) => event.preventDefault()}
          onInteractOutside={(event) => {
            // A click on the field or its button is not outside: the field handles it.
            const target = event.target;
            if (target instanceof Node && input.current?.parentElement?.contains(target) === true) {
              event.preventDefault();
            }
          }}
          className={cn(
            MENU_CONTENT,
            "max-h-[min(20rem,var(--radix-popover-content-available-height))] w-[var(--radix-popover-trigger-width)] overflow-y-auto",
          )}
        >
          <ul ref={list} id={listId} role="listbox" aria-label={listName} className="flex flex-col">
            {entries.length === 0 ? (
              <li role="presentation" className="px-2 py-1.5 text-muted-foreground">
                {empty}
              </li>
            ) : (
              entries.map((entry, index) => {
                const described = entry.option?.description === undefined ? undefined : `${optionId(index)}-description`;
                const selected = entry.value === value;
                return (
                  <li
                    key={entry.option === null ? `typed:${entry.value}` : entry.value}
                    id={optionId(index)}
                    role="option"
                    aria-selected={selected}
                    aria-disabled={entry.option?.disabled === true ? true : undefined}
                    aria-labelledby={described === undefined ? undefined : optionId(index) + "-label"}
                    aria-describedby={described}
                    data-highlighted={index === highlighted ? "" : undefined}
                    data-disabled={entry.option?.disabled === true ? "" : undefined}
                    onMouseDown={(event) => event.preventDefault()}
                    onMouseMove={() => (index !== highlighted && enabled(index) ? setActive(index) : undefined)}
                    onClick={() => choose(index)}
                    className={cn(MENU_ITEM, MENU_ITEM_TICKED, "flex-col items-stretch justify-center gap-0 py-1.5 pe-3")}
                  >
                    {selected ? (
                      <span className={MENU_TICK}>
                        <Check aria-hidden className="size-3.5" />
                      </span>
                    ) : null}
                    <span id={optionId(index) + "-label"} className={cn("leading-tight", entry.option?.mono === true && "font-mono text-caption")}>
                      {entry.label}
                    </span>
                    {described === undefined ? null : (
                      <span id={described} className="mt-0.5 text-caption text-muted-foreground">
                        {entry.option?.description}
                      </span>
                    )}
                  </li>
                );
              })
            )}
          </ul>
        </Radix.Content>
      </Radix.Portal>
    </Radix.Root>
  );
}
