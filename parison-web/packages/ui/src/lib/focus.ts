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
 * Where the focus goes when an overlay opens and closes: the dialogs' openers and initial focus.
 *
 * @remarks
 * Internal to the kit. Radix returns the focus to its own `Trigger` only; the kit's dialogs are controlled and have
 * none, and they are often opened from a menu entry that is gone by the time the dialog closes. These helpers find the
 * element the focus should go back to.
 *
 * @packageDocumentation
 */

import { useCallback, useLayoutEffect, useRef, type Ref, type RefCallback, type RefObject } from "react";

/**
 * An element to move the focus to: a ref to it, or a function that returns it when the focus is about to move.
 *
 * @remarks
 * A function is called at that moment, so it can name an element that did not exist when the dialog was rendered,
 * such as the row that takes the place of a removed one. `null` leaves the decision to the kit.
 */
export type FocusTarget = RefObject<HTMLElement | null> | (() => HTMLElement | null);

/** The elements that can take the focus, as a selector. */
export const FOCUSABLE =
  ":is(input:not([disabled]):not([type=hidden]), select:not([disabled]), textarea:not([disabled]), button:not([disabled]), "
  + "a[href], [tabindex]:not([tabindex='-1']), [contenteditable='true'])";

/** The open menus, whose entries vanish when the menu closes. */
const MENU = "[role=menu]";

/** The element that had the focus just before the last kit menu opened, outside any menu. */
let beforeMenu: HTMLElement | null = null;

/** When the last kit menu closed, in `performance.now()` milliseconds; `-Infinity` before any did. */
let menuClosedAt = Number.NEGATIVE_INFINITY;

/**
 * How long after a menu closed a focus that fell to the body is still blamed on the menu, in milliseconds: the menu
 * entry that opened a dialog is removed in the same render that opens the dialog.
 */
const MENU_CLOSE_WINDOW_MS = 1_000;

/**
 * Returns a ref for a kit menu's content element that remembers, when the menu opens, which element had the focus
 * before it, so a dialog opened from the menu can give the focus back to it.
 *
 * @remarks
 * The ref is attached when the open menu's element is created, before Radix moves the focus into it. A context menu
 * has no trigger that takes the focus, so this is the only record of where the focus was. When the element goes, the
 * moment is noted, because the entry that had the focus is gone by the time a dialog it opened looks for its opener.
 *
 * @typeParam T - the element
 * @param ref - the caller's own ref, which receives the element too
 * @returns the ref to put on the content
 */
export function useMenuContentRef<T extends HTMLElement>(ref: Ref<T> | undefined): RefCallback<T> {
  return useCallback(
    (node: T | null) => {
      if (node === null) {
        menuClosedAt = performance.now();
      } else {
        const active = node.ownerDocument.activeElement;
        if (active instanceof HTMLElement && active !== node.ownerDocument.body && active.closest(MENU) === null) {
          beforeMenu = active;
        }
      }
      assignRef(ref, node);
    },
    [ref],
  );
}

/**
 * Gives an element to a ref of any kind.
 *
 * @typeParam T - the element
 * @param ref - a callback ref, a ref object, or nothing
 * @param node - the element, or `null` when it goes
 */
function assignRef<T>(ref: Ref<T> | undefined, node: T | null): void {
  if (typeof ref === "function") {
    ref(node);
  } else if (ref !== null && ref !== undefined) {
    (ref as { current: T | null }).current = node;
  }
}

/**
 * Returns the element that had the focus before the last menu opened, if it is in the document.
 *
 * @returns the element, or `null`
 */
function focusBeforeMenu(): HTMLElement | null {
  return beforeMenu?.isConnected === true ? beforeMenu : null;
}

/**
 * Resolves a {@link FocusTarget}.
 *
 * @param target - the target, or `undefined`
 * @returns the element, or `null` when there is none or it has left the document
 */
export function resolveFocusTarget(target: FocusTarget | undefined): HTMLElement | null {
  if (target === undefined) {
    return null;
  }
  const element = typeof target === "function" ? target() : target.current;
  return element !== null && element.isConnected ? element : null;
}

/**
 * Finds the element that opened an overlay from the element that has the focus.
 *
 * @remarks
 * An entry of a menu is not the opener: the menu closes as the dialog opens. The menu's trigger is, which Radix names
 * in the menu's `aria-labelledby`; for a submenu the chain is followed up to the trigger of the outermost menu. A menu
 * without a trigger, such as a context menu, gives the element that had the focus before it opened. When the focus
 * has already fallen to the body because a menu closed a moment ago and took its entry with it, the opener is again
 * the element that had the focus before that menu opened.
 *
 * @param active - the element that has the focus
 * @returns the opener, or `null`
 */
export function openerOf(active: Element | null): HTMLElement | null {
  if (!(active instanceof HTMLElement) || active === active.ownerDocument.body) {
    return performance.now() - menuClosedAt < MENU_CLOSE_WINDOW_MS ? focusBeforeMenu() : null;
  }
  let element: HTMLElement | null = active;
  for (let depth = 0; element !== null && depth < 8; depth += 1) {
    const menu: Element | null = element.closest(MENU);
    if (menu === null) {
      return element;
    }
    const trigger: string | null = menu.getAttribute("aria-labelledby");
    const next: HTMLElement | null = trigger === null ? null : element.ownerDocument.getElementById(trigger);
    element = next instanceof HTMLElement ? next : focusBeforeMenu();
  }
  return null;
}

/**
 * The opener of a dialog as it was recorded when the dialog opened.
 */
interface Opener {
  /** The element that opened the dialog. */
  readonly element: HTMLElement;
  /** Its ancestors, nearest first, for when it has left the document by the time the dialog closes. */
  readonly ancestors: readonly HTMLElement[];
}

/**
 * Records the opener of an element and its ancestors.
 *
 * @param element - the opener, or `null`
 * @returns the record, or `null`
 */
function record(element: HTMLElement | null): Opener | null {
  if (element === null) {
    return null;
  }
  const ancestors: HTMLElement[] = [];
  for (let parent = element.parentElement; parent !== null && parent !== element.ownerDocument.body; parent = parent.parentElement) {
    ancestors.push(parent);
  }
  return { element, ancestors };
}

/**
 * Tells whether an element can take the focus by script: natively focusable or carrying a `tabindex`.
 *
 * @param element - the element
 * @returns whether `focus()` moves the focus to it
 */
function canFocus(element: HTMLElement): boolean {
  return element.matches(FOCUSABLE) || element.hasAttribute("tabindex");
}

/**
 * Finds where the focus goes back to when a dialog closes.
 *
 * @param opener - the recorded opener
 * @param returnFocus - the dialog's explicit target
 * @returns the explicit target if it is in the document, else the opener if it still is, else the nearest of its
 *          former ancestors still in the document that can take the focus, else `null`
 */
function returnTarget(opener: Opener | null, returnFocus: FocusTarget | undefined): HTMLElement | null {
  const explicit = resolveFocusTarget(returnFocus);
  if (explicit !== null) {
    return explicit;
  }
  if (opener === null) {
    return null;
  }
  if (opener.element.isConnected) {
    return opener.element;
  }
  return opener.ancestors.find((ancestor) => ancestor.isConnected && canFocus(ancestor)) ?? null;
}

/**
 * Remembers which element opened a dialog and gives the focus back to the right element when it closes.
 *
 * @remarks
 * The opener is recorded in a layout effect when `open` turns `true`, before the dialog's content exists, so a field
 * with `autoFocus` inside the dialog cannot hide it. While the dialog stays open, a close of its content (the content
 * remounting for a new question) moves no focus.
 *
 * @param open - whether the dialog is open
 * @param returnFocus - where the focus goes when the dialog closes, before the kit's own choice
 * @returns the handler for the content's `onCloseAutoFocus`
 */
export function useDialogFocus(open: boolean, returnFocus: FocusTarget | undefined): (event: Event) => void {
  const opener = useRef<Opener | null>(null);
  const isOpen = useRef(open);
  const target = useRef(returnFocus);
  useLayoutEffect(() => {
    target.current = returnFocus;
  });
  useLayoutEffect(() => {
    isOpen.current = open;
    if (open) {
      opener.current = record(openerOf(document.activeElement));
    }
  }, [open]);
  return (event) => {
    if (isOpen.current) {
      event.preventDefault();
      return;
    }
    const element = returnTarget(opener.current, target.current);
    opener.current = null;
    if (element !== null) {
      event.preventDefault();
      element.focus();
    }
  };
}
