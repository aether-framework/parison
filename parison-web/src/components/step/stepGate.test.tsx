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
 * Tests of the step gate's double click rule: the second half of a double click on a step's button is swallowed once
 * the step has gone, and nothing else is.
 *
 * @packageDocumentation
 */

import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { DOUBLE_PRESS_MS, raiseStepGate } from "@/components/step/stepGate";

/**
 * Makes an event that counts as sent by the person, which a script's event never does.
 *
 * @param event - the event
 * @returns the same event
 */
function trusted<T extends Event>(event: T): T {
  Object.defineProperty(event, "isTrusted", { value: true });
  return event;
}

/**
 * Sends a press to the page and tells whether anything beneath the gate heard the click.
 *
 * @param target - where the click lands
 * @param init - what the click carries
 * @param person - whether the person made it
 * @returns `true` if the click got through
 */
function click(target: HTMLElement, init: MouseEventInit, person: boolean): boolean {
  const heard = vi.fn();
  target.addEventListener("click", heard, { once: true });
  const event = new MouseEvent("click", { bubbles: true, cancelable: true, ...init });
  target.dispatchEvent(person ? trusted(event) : event);
  target.removeEventListener("click", heard);
  return heard.mock.calls.length > 0;
}

/**
 * Presses at a point, as the person does.
 *
 * @param target - where
 */
function press(target: HTMLElement): void {
  target.dispatchEvent(trusted(new PointerEvent("pointerdown", { bubbles: true, cancelable: true, clientX: 5, clientY: 5, pointerId: 1 })));
  target.dispatchEvent(trusted(new PointerEvent("pointerup", { bubbles: true, cancelable: true, clientX: 5, clientY: 5, pointerId: 1 })));
}

let below: HTMLButtonElement;

beforeEach(() => {
  vi.useFakeTimers();
  below = document.createElement("button");
  document.body.append(below);
});

afterEach(() => {
  below.remove();
  vi.useRealTimers();
});

describe("the second half of a double click on a step's button", () => {
  /**
   * Presses twice in the step with the step going between the presses, as agreeing does.
   */
  function doublePressAcrossTheStep(): void {
    const host = document.createElement("div");
    const inside = document.createElement("button");
    host.append(inside);
    document.body.append(host);
    const lower = raiseStepGate({ host, escape: () => undefined });
    press(inside);
    lower();
    host.remove();
    press(below);
  }

  it("is swallowed at once, and later clicks of a keyboard, a screen reader or a script get through", () => {
    doublePressAcrossTheStep();
    expect(click(below, { detail: 1 }, true), "the second click of the double click").toBe(false);
    vi.advanceTimersByTime(DOUBLE_PRESS_MS + 50);
    expect(click(below, { detail: 0 }, true), "a click from the keyboard").toBe(true);
    expect(click(below, { detail: 1 }, false), "a click from a script").toBe(true);
  });

  it("lets a click with no press, or one sent by a script, through even straight after", () => {
    doublePressAcrossTheStep();
    expect(click(below, { detail: 0 }, true), "assistive technology").toBe(true);
    expect(click(below, { detail: 1 }, false), "a script").toBe(true);
  });

  it("ends with the first key pressed", () => {
    doublePressAcrossTheStep();
    below.dispatchEvent(trusted(new KeyboardEvent("keydown", { bubbles: true, cancelable: true, code: "Enter", key: "Enter" })));
    expect(click(below, { detail: 1 }, true), "a mouse click after a key").toBe(true);
  });
});
