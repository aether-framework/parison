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
 * Pointer capture that never fails a press.
 *
 * @packageDocumentation
 */

/**
 * Returns where a pointer is in an element, in the element's own CSS pixels.
 *
 * @remarks
 * The element may be drawn scaled, as a live demo's frame is on its card: the box the browser reports is then the
 * scaled one, and the offset is divided by the scale so it names the same place in the element's own layout.
 *
 * @param element - the element
 * @param clientX - the pointer's position across the window
 * @param clientY - its position down
 * @returns the point from the element's top left
 */
export function pointIn(element: HTMLElement, clientX: number, clientY: number): { readonly x: number; readonly y: number } {
  const rect = element.getBoundingClientRect();
  const scaleX = element.offsetWidth > 0 && rect.width > 0 ? rect.width / element.offsetWidth : 1;
  const scaleY = element.offsetHeight > 0 && rect.height > 0 ? rect.height / element.offsetHeight : 1;
  return { x: (clientX - rect.left) / scaleX, y: (clientY - rect.top) / scaleY };
}

/**
 * Captures a pointer for an element, so a drag goes on outside it.
 *
 * @remarks
 * Browsers throw for a pointer that is not active, as a scripted press is (a live demo's click); capture is then left
 * out and the press goes on, since a press without a drag needs none.
 *
 * @param element - the element
 * @param pointerId - the pointer
 */
export function capturePointer(element: Element, pointerId: number): void {
  try {
    element.setPointerCapture?.(pointerId);
  } catch {
    // No active pointer to capture: a scripted press.
  }
}
