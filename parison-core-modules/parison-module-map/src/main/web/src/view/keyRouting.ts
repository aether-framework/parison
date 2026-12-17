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
 * Brings an editor's keys to it wherever the focus is inside the editor, and when the focus fell to the page.
 *
 * @remarks
 * A tool key or Escape must not depend on which part of an editor was clicked last: a panel, a rail button, the
 * inspector or nothing at all when a dialog closed and the focus fell to the page. Every editor that wants that
 * registers its root here; a key that reaches the document unanswered goes to the editor it was pressed in, or, with
 * the focus on the page, to the editor the person used last.
 *
 * @packageDocumentation
 */

import { useEffect, useEffectEvent } from "react";

/** Where a key came from: inside the editor's root, or from the page while this editor was the one used last. */
export type KeyOrigin = "inside" | "page";

/** The roles whose elements take typed characters for themselves. */
const TYPING_ROLES: ReadonlySet<string> = new Set(["textbox", "searchbox", "combobox", "spinbutton", "listbox", "option", "menu", "menuitem", "menuitemradio", "menuitemcheckbox", "grid", "gridcell"]);

/** The input types that take no typed characters. */
const KEYLESS_INPUTS: ReadonlySet<string> = new Set(["checkbox", "radio", "button", "submit", "reset", "range", "color", "file", "image"]);

/**
 * Tells whether an element takes typed characters for itself, such as a text field or a list with type-ahead.
 *
 * @param target - the element the key went to
 * @returns `true` when the element types
 */
export function isTypingTarget(target: EventTarget | null): boolean {
  if (!(target instanceof Element)) {
    return false;
  }
  if (target instanceof HTMLTextAreaElement || target instanceof HTMLSelectElement) {
    return true;
  }
  if (target instanceof HTMLInputElement) {
    return !KEYLESS_INPUTS.has(target.type);
  }
  if (target instanceof HTMLElement && target.isContentEditable) {
    return true;
  }
  const role = target.getAttribute("role");
  return role !== null && TYPING_ROLES.has(role);
}

/**
 * Tells whether an element is a field a person types text into: an input that takes text, a text area or an element
 * whose content is editable.
 *
 * @param target - the element the key went to
 * @returns `true` for a text field
 */
export function isTextField(target: EventTarget | null): boolean {
  if (target instanceof HTMLTextAreaElement) {
    return true;
  }
  if (target instanceof HTMLInputElement) {
    return !KEYLESS_INPUTS.has(target.type);
  }
  return target instanceof HTMLElement && target.isContentEditable;
}

/**
 * Tells whether a key is one an editor's router passes on from a control inside the editor: Escape, and a single
 * character without Ctrl, Cmd or Alt outside an element that types. Space, Enter, the arrows and the shortcuts with a
 * modifier stay with the control that has the focus, which needs them itself.
 *
 * @param event - the key
 * @returns `true` when the editor may answer it
 */
export function isEditorKey(event: KeyboardEvent): boolean {
  if (event.key === "Escape") {
    return true;
  }
  return event.key.length === 1 && event.key !== " " && !event.ctrlKey && !event.metaKey && !event.altKey && !isTypingTarget(event.target);
}

/** The roots of the editors that route keys, the one used last at the end. */
const editors: HTMLElement[] = [];

/**
 * Moves an editor to the end of the list, as the one used last.
 *
 * @param root - the editor's root
 */
function engage(root: HTMLElement): void {
  const index = editors.indexOf(root);
  if (index !== editors.length - 1) {
    if (index >= 0) {
      editors.splice(index, 1);
    }
    editors.push(root);
  }
}

/**
 * Tells whether the focus is on the page itself rather than on an element.
 *
 * @param target - the key's target
 * @returns `true` for the body or the document element
 */
function onPage(target: EventTarget | null): boolean {
  return target === globalThis.document.body || target === globalThis.document.documentElement || target === globalThis.document;
}

/**
 * Routes the keys of an editor: every key that reaches the document unanswered from inside the root, and every key
 * pressed while the focus is on the page and this editor was the one used last, goes to `onKey`.
 *
 * @remarks
 * The handler runs after the element with the focus had its chance, so a control that answers a key itself (a field
 * that reverts its draft on Escape, a menu that closes) marks it with `preventDefault` and the editor leaves it alone.
 * An editor counts as used when the focus or a pointer press enters it, and when it mounts while no other editor is.
 *
 * @param root - a function that returns the editor's root element, or `null` while there is none
 * @param onKey - answers a key; marks it with `preventDefault` when it did something
 */
export function useEditorKeys(root: () => HTMLElement | null, onKey: (event: KeyboardEvent, origin: KeyOrigin) => void): void {
  const answer = useEffectEvent(onKey);
  const rootOf = useEffectEvent(root);
  useEffect(() => {
    const element = rootOf();
    if (element === null) {
      return undefined;
    }
    if (!editors.includes(element)) {
      editors.unshift(element);
    }
    if (editors.length === 1) {
      engage(element);
    }
    const onEngage = (): void => engage(element);
    const onKeyDown = (event: KeyboardEvent): void => {
      if (event.defaultPrevented || event.isComposing) {
        return;
      }
      const target = event.target;
      if (target instanceof Node && element.contains(target)) {
        answer(event, "inside");
      } else if (onPage(target) && editors.at(-1) === element && element.isConnected) {
        answer(event, "page");
      }
    };
    element.addEventListener("focusin", onEngage);
    element.addEventListener("pointerdown", onEngage);
    globalThis.document.addEventListener("keydown", onKeyDown);
    return () => {
      element.removeEventListener("focusin", onEngage);
      element.removeEventListener("pointerdown", onEngage);
      globalThis.document.removeEventListener("keydown", onKeyDown);
      const index = editors.indexOf(element);
      if (index >= 0) {
        editors.splice(index, 1);
      }
    };
  }, []);
}

/** The things open over an editor that Escape closes first, the one opened last at the end. */
const escapeLayers: { readonly close: () => void }[] = [];

/**
 * Closes the thing opened last over an editor, such as a card of hints, as the first step of Escape.
 *
 * @returns `true` when something was closed
 */
export function closeEscapeLayer(): boolean {
  const top = escapeLayers.at(-1);
  if (top === undefined) {
    return false;
  }
  top.close();
  return true;
}

/**
 * Lets Escape close something while it is open over an editor, before Escape takes back a gesture or a selection,
 * as Escape closes a menu first.
 *
 * @remarks
 * Use it for a card or a panel that stays open beside the work without taking the focus; a menu or a dialog with the
 * focus closes on Escape by itself. The one opened last closes first.
 *
 * @param open - whether it is open now
 * @param close - closes it
 */
export function useEscapeLayer(open: boolean, close: () => void): void {
  const onClose = useEffectEvent(close);
  useEffect(() => {
    if (!open) {
      return undefined;
    }
    const layer = { close: () => onClose() };
    escapeLayers.push(layer);
    return () => {
      const index = escapeLayers.indexOf(layer);
      if (index >= 0) {
        escapeLayers.splice(index, 1);
      }
    };
  }, [open]);
}
