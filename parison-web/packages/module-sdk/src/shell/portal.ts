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
 * Where overlays are portalled to: the element at the end of the page that carries the CSS scope of the module whose
 * code opened them.
 *
 * @packageDocumentation
 */

import { createContext, createElement, useContext, useLayoutEffect, type ReactElement, type ReactNode } from "react";

import { moduleScopeClass } from "../contracts/bundle.ts";

/** The element overlays are portalled into, or `null` for the end of the document body. */
const PortalContainerContext = createContext<HTMLElement | null>(null);
PortalContainerContext.displayName = "ParisonPortalContainer";

/**
 * The properties of {@link PortalContainerProvider}.
 *
 * @category Shell
 */
export interface PortalContainerProviderProps {
  /**
   * The element every overlay below the provider is portalled into; `null` portals to the end of the document body.
   */
  readonly container: HTMLElement | null;
  /** The tree whose overlays go into the container. */
  readonly children?: ReactNode;
}

/**
 * Sets the element that the overlays below it are portalled into: the kit's menus, dialogs, pickers, tooltips and
 * popovers, and every Radix portal given {@link usePortalContainer}.
 *
 * @remarks
 * The shell provides it around every module view, with an element that carries the module's scope class, so that a
 * module's overlays are still styled by the module's own utilities although they leave the view's subtree.
 * `ContributionOutlet` provides one around every contributed component, with an element in the contributor's scope,
 * so a contribution's overlays are styled by the contributor, not by the module whose view shows it. A module never
 * renders one itself. `@parison/ui` exports the same provider and hook.
 *
 * The element should be an empty block at the end of the document body that creates no stacking context and no
 * containing block (no `transform`, `filter`, `contain` or `z-index`), so the overlays' fixed positions and their
 * `z-index` keep referring to the window.
 *
 * Without a provider, and while `container` is `null` (for example before the element is mounted), overlays go to
 * the end of the document body, as Radix places them by default.
 *
 * @example
 * ```tsx
 * const [overlays, setOverlays] = useState<HTMLElement | null>(null);
 * <div className={moduleScopeClass(module.id)}>
 *   <PortalContainerProvider container={overlays}>
 *     <ModuleView />
 *   </PortalContainerProvider>
 * </div>
 * {createPortal(<div ref={setOverlays} className={moduleScopeClass(module.id)} />, document.body)}
 * ```
 *
 * @param props - the container and the tree
 * @returns the provider
 * @category Shell
 */
export function PortalContainerProvider(props: PortalContainerProviderProps): ReactElement {
  return createElement(PortalContainerContext.Provider, { value: props.container }, props.children);
}

/**
 * Returns the element the nearest {@link PortalContainerProvider} portals overlays into.
 *
 * @remarks
 * Pass it as the `container` of a Radix `Portal` that a component renders itself, so its overlay lands beside the
 * kit's and is styled like them. The kit's own components already do.
 *
 * @example
 * ```tsx
 * const container = usePortalContainer();
 * <primitives.Popover.Portal container={container}>…</primitives.Popover.Portal>
 * ```
 *
 * @returns the container, or `undefined` for the end of the document body, which is what a Radix `Portal` expects
 * @category Shell
 */
export function usePortalContainer(): HTMLElement | undefined {
  return useContext(PortalContainerContext) ?? undefined;
}

/** The overlay element of each contributing module, by module id, made on first use. */
const overlays = new Map<string, HTMLElement>();

/** How many mounted outlets use each overlay element. */
const users = new WeakMap<HTMLElement, number>();

/**
 * Returns a module's overlay element, made when the module has none: an empty block with the module's scope class,
 * not yet in the page.
 *
 * @param moduleId - the contributing module
 * @returns the element
 */
function overlayElement(moduleId: string): HTMLElement {
  let element = overlays.get(moduleId);
  if (element === undefined) {
    element = document.createElement("div");
    element.className = moduleScopeClass(moduleId);
    element.dataset["parisonOverlays"] = moduleId;
    overlays.set(moduleId, element);
  }
  return element;
}

/**
 * Returns the element at the end of the body that a contributing module's overlays go into.
 *
 * @remarks
 * Internal to the SDK; `ContributionOutlet` uses it. Every outlet of one module shares the one element, which joins
 * the end of the body with the first mounted outlet and leaves it with the last, so a grid with a contributed column
 * adds one element, not one per cell. The element is empty, carries only the module's scope class and creates no
 * stacking context.
 *
 * @param moduleId - the contributing module
 * @returns the element, or `null` where there is no document
 */
export function useContributorOverlays(moduleId: string): HTMLElement | null {
  const element = typeof document === "undefined" ? null : overlayElement(moduleId);
  useLayoutEffect(() => {
    if (element === null) {
      return undefined;
    }
    users.set(element, (users.get(element) ?? 0) + 1);
    if (!element.isConnected) {
      document.body.append(element);
    }
    return () => {
      const left = (users.get(element) ?? 1) - 1;
      users.set(element, left);
      if (left === 0) {
        element.remove();
        if (overlays.get(moduleId) === element) {
          overlays.delete(moduleId);
        }
      }
    };
  }, [element, moduleId]);
  return element;
}
