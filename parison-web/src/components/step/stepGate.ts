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
 * Keeps the events of a full-screen step from everything beneath it.
 *
 * @remarks
 * A step that covers the app is a native modal dialog, so the browser itself lets neither the pointer nor the focus
 * reach anything else. What the browser does not decide is who hears of it: menus, popovers, dialogs and editors listen
 * on the document and the window, and take a press, a key or a focus anywhere else as a reason to close, to answer or
 * to pull the focus back. While a step shows, the gate therefore stops these events at the window, before anyone
 * hears them, whatever component listens. What the browser does by itself (moving the focus, pressing a button with
 * Enter, scrolling, selecting text) goes on, and a `click` in the step reaches the step.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";

/** A step that shows. */
export interface GatedStep {
  /** The element around the step, a child of the body. */
  readonly host: HTMLElement;
  /**
   * Called when Escape is pressed.
   */
  readonly escape: () => void;
}

/** The events withheld while a step shows. `click` has rules of its own. */
const WITHHELD = [
  "pointerdown", "pointermove", "pointerup", "pointercancel", "pointerover", "pointerout", "pointerenter", "pointerleave",
  "mousedown", "mousemove", "mouseup", "mouseover", "mouseout", "mouseenter", "mouseleave", "dblclick", "auxclick", "contextmenu",
  "touchstart", "touchmove", "touchend", "touchcancel", "wheel",
  "keydown", "keypress", "keyup", "focusin", "focusout", "focus", "blur", "copy", "cut", "paste",
  "dragstart", "drag", "dragenter", "dragover", "dragleave", "drop", "dragend",
] as const;

/** The events that go on with a gesture of the pointer, by the event that began it. */
const CONTINUES: ReadonlySet<string> = new Set([
  "pointermove", "pointerup", "pointercancel", "mousemove", "mouseup", "touchmove", "touchend", "touchcancel",
]);

/** The events that end it. */
const ENDS: ReadonlySet<string> = new Set(["pointerup", "pointercancel", "mouseup", "touchend", "touchcancel"]);

/** The events of one press, which a second press of a double click sends again. */
const PRESS: ReadonlySet<string> = new Set([
  "pointerdown", "pointerup", "mousedown", "mouseup", "touchstart", "touchend", "click", "dblclick", "auxclick", "contextmenu",
]);

/** How long after a press a second one still belongs to the same double click, in milliseconds. */
export const DOUBLE_PRESS_MS = 500;

/** How far apart the two presses of a double click may lie, in CSS pixels. */
const DOUBLE_PRESS_PX = 24;

/** The steps that show; only ever more than one for the moment in which one replaces another. */
const steps = new Set<GatedStep>();

/** Who follows whether a step shows. */
const listeners = new Set<() => void>();

/** The gestures that began while no step showed, by pointer, mouse or touch, and not yet ended. */
const gestures = new Set<string>();

/** The keys pressed while no step showed and not yet released. */
const keysBefore = new Set<string>();

/** The keys pressed in a step and not yet released. */
const keysInStep = new Set<string>();

/** The last press in a step: when and where. */
let lastPress: { readonly at: number; readonly x: number; readonly y: number } | null = null;

/**
 * Until when the presses are the second half of a double click that began in a step that has gone; zero when they
 * are not.
 */
let secondPressUntil = 0;

/**
 * Names the gesture an event belongs to.
 *
 * @param event - the event
 * @returns the gesture's name
 */
function gestureOf(event: Event): string {
  if (event.type.startsWith("pointer")) return `pointer ${(event as PointerEvent).pointerId}`;
  return event.type.startsWith("touch") ? "touch" : "mouse";
}

/**
 * Notes a press or a key that begins while no step shows, and stops what still belongs to a step that has just gone:
 * the second press of a double click on its button, and a key held down on it, would otherwise answer whatever lies
 * beneath.
 *
 * @param event - the event
 */
function withoutStep(event: Event): void {
  const { type } = event;
  if (type === "keydown" || type === "keyup") {
    // Whoever turns to the keyboard is no longer double clicking.
    if (type === "keydown") secondPressUntil = 0;
    const { code, repeat } = event as KeyboardEvent;
    if (keysInStep.has(code) && (type === "keyup" || repeat)) {
      event.stopImmediatePropagation();
      event.preventDefault();
    }
    if (type === "keyup" || !repeat) keysInStep.delete(code);
    if (type === "keydown") keysBefore.add(code);
    else keysBefore.delete(code);
    return;
  }
  if (type === "pointerdown" || type === "touchstart") {
    const { clientX = 0, clientY = 0 } = event as PointerEvent;
    // A press sent by a script is nobody's double click.
    const now = performance.now();
    const second = event.isTrusted && lastPress !== null && now - lastPress.at < DOUBLE_PRESS_MS
      && (type === "touchstart" || Math.hypot(clientX - lastPress.x, clientY - lastPress.y) < DOUBLE_PRESS_PX);
    secondPressUntil = second ? now + DOUBLE_PRESS_MS : 0;
  }
  // A click with no press behind it, from a keyboard, a screen reader or a script, is never half of a double click.
  const pressed = type !== "click" || (event.isTrusted && (event as MouseEvent).detail > 0);
  if (pressed && PRESS.has(type) && performance.now() < secondPressUntil) {
    event.stopImmediatePropagation();
    event.preventDefault();
    return;
  }
  if (type === "pointerdown" || type === "mousedown" || type === "touchstart") gestures.add(gestureOf(event));
  else if (ENDS.has(type)) gestures.delete(gestureOf(event));
}

/**
 * Withholds an event while a step shows.
 *
 * @param event - the event
 * @param step - the step
 */
function withStep(event: Event, step: GatedStep): void {
  const { type, target } = event;
  if (type === "click") {
    const inside = target instanceof Node && step.host.contains(target);
    // A press that began beneath and ended on the step clicks what is around both. A script that clicks a link, such
    // as a download that has just finished, goes on.
    if (!inside && (event.isTrusted || (target instanceof Node && target.contains(step.host)))) {
      event.stopImmediatePropagation();
      event.preventDefault();
    }
    return;
  }
  // The window's own focus is no one's focus: the app reads again what may have changed.
  if (type === "focus" && target === window) return;
  if (CONTINUES.has(type) && gestures.has(gestureOf(event))) {
    // What was being dragged when the step appeared can be put down.
    if (ENDS.has(type)) gestures.delete(gestureOf(event));
    return;
  }
  if (type === "keyup" && keysBefore.delete((event as KeyboardEvent).code)) return;
  event.stopImmediatePropagation();
  if (type === "pointerdown" || type === "mousedown" || type === "touchstart") {
    // A gesture that begins here ends here; one whose end never came is over.
    gestures.delete(gestureOf(event));
  }
  if (type === "pointerdown") {
    const { clientX, clientY } = event as PointerEvent;
    lastPress = { at: performance.now(), x: clientX, y: clientY };
  } else if (type === "keydown") {
    const { key, code } = event as KeyboardEvent;
    keysInStep.add(code);
    keysBefore.delete(code);
    if (key === "Escape") {
      event.preventDefault();
      step.escape();
    }
  } else if (type === "keyup") {
    keysInStep.delete((event as KeyboardEvent).code);
  } else if (type === "dragenter" || type === "dragover" || type === "drop") {
    // A file dropped on the page would be opened in place of the app.
    event.preventDefault();
    const { dataTransfer } = event as DragEvent;
    if (dataTransfer) dataTransfer.dropEffect = "none";
  }
}

if (typeof window !== "undefined") {
  const hear = (event: Event): void => {
    const step = [...steps].at(-1);
    if (step === undefined) withoutStep(event);
    else withStep(event, step);
  };
  for (const type of [...WITHHELD, "click"]) {
    window.addEventListener(type, hear, { capture: true, passive: false });
  }
}

/**
 * Closes the gate for a step: until the returned function is called, nothing but the step hears of presses, keys and
 * the focus.
 *
 * @param step - the step
 * @returns a function that opens the gate again
 */
export function raiseStepGate(step: GatedStep): () => void {
  steps.add(step);
  for (const listener of [...listeners]) listener();
  return () => {
    steps.delete(step);
    for (const listener of [...listeners]) listener();
  };
}

/**
 * Follows the gate.
 *
 * @param listener - called when a step appears or goes
 * @returns a function that stops following
 */
function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

/**
 * Tells whether a step shows.
 *
 * @returns `true` while one does
 */
function stepShown(): boolean {
  return steps.size > 0;
}

/**
 * Whether a full-screen step covers the app, for what would waste its time on screen meanwhile, such as a notice.
 *
 * @returns `true` while one does
 */
export function useStepShown(): boolean {
  return useSyncExternalStore(subscribe, stepShown, stepShown);
}
