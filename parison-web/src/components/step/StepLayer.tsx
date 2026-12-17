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
 * The layer of a step that covers the whole app and takes every press, key and the focus until it goes.
 *
 * @packageDocumentation
 */

import { useLayoutEffect, useRef, useState, type ReactElement, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { PortalContainerProvider } from "@parison/ui";

import { raiseStepGate } from "@/components/step/stepGate";

/** The properties of {@link StepLayer}. */
export interface StepLayerProps {
  /** The id of the heading that names the step for assistive technology. */
  readonly labelledBy: string;
  /** Called when Escape is pressed; the step itself never closes with it. */
  readonly onEscape?: () => void;
  /** The step, which lays itself out in the full window. */
  readonly children: ReactNode;
}

/**
 * A step over everything else: whatever is open beneath it stays open, untouched and out of reach until it goes.
 *
 * @remarks
 * Two things make it hold for every kind of overlay, also one that opens while the step shows:
 *
 * - The step is a native modal `dialog` in a host element of its own at the end of the body. It lies in the browser's
 *   top layer, above every `z-index`, and the browser makes the rest of the page inert: nothing else is hit by a
 *   pointer, takes the focus or is read by a screen reader. When the step goes, the browser gives the focus back to the
 *   element that had it. Should something else enter the top layer meanwhile, the step opens again above it.
 * - While it shows, {@link raiseStepGate | the step gate} keeps its events from every listener on the document and the
 *   window, so no overlay takes a press in the step for a press outside itself.
 *
 * Inside the step, components hear `click` and nothing else; native elements keep their own behavior, such as Enter on
 * a button. An overlay of the kit rendered inside is portalled into the step and so lies above it; the step makes its
 * own content inert meanwhile, which keeps the focus in the overlay.
 *
 * @param props - the name, what Escape does and the content
 * @returns the layer
 */
export function StepLayer({ labelledBy, onEscape, children }: StepLayerProps): ReactElement {
  const [host] = useState(() => document.createElement("div"));
  const [container, setContainer] = useState<HTMLDivElement | null>(null);
  const dialog = useRef<HTMLDialogElement>(null);
  const escape = useRef(onEscape);
  useLayoutEffect(() => {
    escape.current = onEscape;
  }, [onEscape]);
  useLayoutEffect(() => {
    const layer = dialog.current;
    if (layer === null) return undefined;
    document.body.append(host);
    const lower = raiseStepGate({ host, escape: () => escape.current?.() });
    let gone = false;
    const open = (): void => {
      if (gone || layer.open) return;
      layer.showModal();
    };
    // Only the app closes the step; a browser that closes it by itself, as with the back gesture, opens it again.
    const keep = (event: Event): void => event.preventDefault();
    const overtaken = (event: Event): void => {
      if (!(event.target instanceof Node) || host.contains(event.target) || (event as ToggleEvent).newState !== "open") return;
      const held = document.activeElement;
      layer.close();
      open();
      if (held instanceof HTMLElement && layer.contains(held)) held.focus();
    };
    const contain = (event: Event): void => event.stopPropagation();
    layer.addEventListener("cancel", keep);
    layer.addEventListener("close", open);
    document.addEventListener("toggle", overtaken, true);
    // React hears the click here, on the element the step is portalled into; nobody further out does.
    host.addEventListener("click", contain);
    const release = (): void => {
      gone = true;
      layer.removeEventListener("cancel", keep);
      layer.removeEventListener("close", open);
      document.removeEventListener("toggle", overtaken, true);
      host.removeEventListener("click", contain);
    };
    try {
      open();
    } catch (error) {
      // A step that cannot open must not leave the app locked behind a gate nobody can lower.
      release();
      lower();
      host.remove();
      throw error;
    }
    return () => {
      release();
      // Closed while the gate still holds: the focus goes back without anyone taking it for a move of the person.
      layer.close();
      lower();
      host.remove();
    };
  }, [host]);
  return createPortal(
    // `aria-live="off"` keeps a modal overlay that opens beneath from hiding the step from screen readers.
    <dialog
      ref={dialog}
      aria-labelledby={labelledBy}
      aria-live="off"
      className="pointer-events-auto fixed inset-0 m-0 size-full max-h-none max-w-none overflow-hidden border-0 bg-transparent p-0 text-foreground outline-none backdrop:bg-transparent"
    >
      {/* Takes the focus of a press on blank space or on an overlay's veil, so it never falls out of the step. */}
      <div ref={setContainer} tabIndex={-1} className="size-full outline-none">
        <PortalContainerProvider container={container}>{children}</PortalContainerProvider>
      </div>
    </dialog>,
    host,
  );
}
