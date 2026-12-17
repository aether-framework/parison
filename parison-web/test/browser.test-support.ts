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
 * What a browser does with presses, keys and the focus around overlays, for component tests: happy-dom knows neither
 * stacking nor inertness.
 *
 * @remarks
 * `installBrowser` gives modal `<dialog>` elements their meaning: everything outside the topmost one refuses the
 * focus, and closing it puts the focus back. `press` then finds what a real press would reach, following the two rules
 * that decide it: outside a modal dialog nothing is hit, and `pointer-events: none`, which an open modal overlay of the
 * kit sets on the body, lets a press fall through to what lies beneath.
 *
 * @packageDocumentation
 */

import { act } from "@testing-library/react";

/** Elements that can take the focus. */
const FOCUSABLE = "button:not([disabled]), input:not([disabled]), textarea:not([disabled]), a[href], [tabindex]";

/** The open modal dialogs, the topmost last, each with the element that had the focus before. */
const modals: { readonly dialog: HTMLDialogElement; readonly before: Element | null }[] = [];

/**
 * Tells whether an element is inert: outside the topmost modal dialog, or below an `inert` attribute.
 *
 * @param element - the element
 * @returns `true` when neither pointer nor focus reaches it
 */
export function isInert(element: Element): boolean {
  const top = modals.at(-1)?.dialog;
  return (top !== undefined && !top.contains(element)) || element.closest("[inert]") !== null;
}

/**
 * Tells whether a press passes through an element.
 *
 * @param element - the element
 * @returns `true` when the nearest element that says so turns pointer events off
 */
function passesThrough(element: Element): boolean {
  for (let at: Element | null = element; at !== null; at = at.parentElement) {
    const own = (at as HTMLElement).style.pointerEvents;
    if (own === "auto" || at.classList.contains("pointer-events-auto")) return false;
    if (own === "none" || at.classList.contains("pointer-events-none")) return true;
  }
  return false;
}

/**
 * Teaches happy-dom modal dialogs and inertness until the returned function is called.
 *
 * @returns a function that takes it back
 */
export function installBrowser(): () => void {
  const dialogs = HTMLDialogElement.prototype;
  const elements = HTMLElement.prototype;
  const { showModal, close } = dialogs;
  const { focus } = elements;
  elements.focus = function focusUnlessInert(this: HTMLElement, options?: FocusOptions) {
    if (!isInert(this)) focus.call(this, options);
  };
  dialogs.showModal = function show(this: HTMLDialogElement) {
    if (this.open) throw new DOMException("already open", "InvalidStateError");
    modals.push({ dialog: this, before: document.activeElement });
    this.setAttribute("open", "");
    (this.querySelector<HTMLElement>(FOCUSABLE) ?? this).focus();
  };
  dialogs.close = function hide(this: HTMLDialogElement) {
    const at = modals.findIndex((one) => one.dialog === this);
    const [gone] = at < 0 ? [] : modals.splice(at, 1);
    close.call(this);
    if (gone?.before instanceof HTMLElement && gone.before.isConnected) gone.before.focus();
  };
  return () => {
    modals.length = 0;
    Object.assign(dialogs, { showModal, close });
    elements.focus = focus;
  };
}

/**
 * Finds what a press meets that is aimed at an element.
 *
 * @param aim - the element the pointer is over as a person sees it
 * @param beneath - what lies at the same place under it
 * @returns the element the browser delivers the press to
 */
export function hit(aim: Element, beneath: Element | null): Element {
  const top = modals.at(-1)?.dialog;
  if (top !== undefined) {
    return top.contains(aim) && !isInert(aim) ? aim : (top.firstElementChild ?? top);
  }
  if (!passesThrough(aim) && !isInert(aim)) return aim;
  return beneath !== null && !passesThrough(beneath) && !isInert(beneath) ? beneath : document.documentElement;
}

/**
 * Presses and releases the main button, with every event a browser sends and the focus moving as it does.
 *
 * @param aim - the element the pointer is over
 * @param beneath - what lies at the same place under it
 */
export function press(aim: Element, beneath: Element | null = null): void {
  const target = hit(aim, beneath);
  const pointer = { bubbles: true, cancelable: true, composed: true, pointerId: 1, pointerType: "mouse", button: 0 };
  act(() => {
    target.dispatchEvent(new PointerEvent("pointermove", pointer));
    target.dispatchEvent(new PointerEvent("pointerdown", pointer));
    if (target.dispatchEvent(new MouseEvent("mousedown", pointer))) {
      const next = target.closest<HTMLElement>(FOCUSABLE);
      if (next !== null) next.focus();
      else if (document.activeElement instanceof HTMLElement) document.activeElement.blur();
    }
    target.dispatchEvent(new PointerEvent("pointerup", pointer));
    target.dispatchEvent(new MouseEvent("mouseup", pointer));
    target.dispatchEvent(new MouseEvent("click", pointer));
  });
}

/**
 * Presses and releases a key on what has the focus; Tab moves the focus and Enter presses a button unless the page
 * prevents it.
 *
 * @param key - the key as `KeyboardEvent.key` names it
 * @param options - `shift` for Shift, `repeat` for a key held down
 */
export function type(key: string, options: { readonly shift?: boolean; readonly repeat?: boolean } = {}): void {
  act(() => {
    const target = document.activeElement ?? document.body;
    const init = { key, code: key, bubbles: true, cancelable: true, composed: true, shiftKey: options.shift === true, repeat: options.repeat === true };
    const allowed = target.dispatchEvent(new KeyboardEvent("keydown", init));
    if (allowed && key === "Tab") {
      const stops = [...document.querySelectorAll<HTMLElement>(FOCUSABLE)].filter((one) => one.tabIndex >= 0 && !isInert(one));
      const at = stops.indexOf(target as HTMLElement);
      const next = options.shift === true ? (at <= 0 ? stops.length - 1 : at - 1) : (at + 1) % Math.max(1, stops.length);
      stops[next]?.focus();
    } else if (allowed && key === "Enter" && target instanceof HTMLButtonElement) {
      target.click();
    }
    (document.activeElement ?? document.body).dispatchEvent(new KeyboardEvent("keyup", init));
  });
}
