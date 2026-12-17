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
 * Opening slots, contributing to them, and reading and rendering what others contributed.
 *
 * @packageDocumentation
 */

import {
  Component,
  createElement,
  lazy,
  Suspense,
  useCallback,
  useContext,
  useMemo,
  useSyncExternalStore,
  type ComponentType,
  type LazyExoticComponent,
  type ReactElement,
  type ReactNode,
} from "react";

import { moduleScopeClass } from "../contracts/bundle.ts";
import { VIEW_ID_PATTERN } from "../contracts/module.ts";
import {
  type Contribution,
  type ContributionOutletProps,
  type ModulePresence,
  parseSlotId,
  type ResolvedContribution,
  SLOT_ID_PATTERN,
  type SlotDefinition,
  type SlotId,
  type SlotTypes,
} from "../contracts/slots.ts";
import { ContributionScopeContext, type ContributionScopeValue, SlotsContext } from "../host/bridge-helpers.ts";
import { PortalContainerProvider, useContributorOverlays } from "../shell/portal.ts";

/** What every slot hook returns without a registry: no contributions. */
const NOTHING: readonly ResolvedContribution<never>[] = Object.freeze([]);

/**
 * Declares a slot the module opens for contributions; list the result in the module's `slots`.
 *
 * @remarks
 * The slot's id must be declared in `SlotTypes`, in the types-only file the module publishes for contributors, so
 * contributors and the owner agree on what a contribution gives. `defineModule` checks that the id names the module
 * as owner.
 *
 * @example
 * ```ts
 * export const OBJECT_TYPES = defineSlot("core.tilemap/object-types@1");
 * export const BRUSH = defineSlot("core.tilemap/brush@1", { cardinality: "one", internal: true });
 * ```
 *
 * @typeParam K - the slot id
 * @param id - the slot id, `<owner>/<name>@<major>`
 * @param options - how many contributions the slot takes and whether only its owner may contribute
 * @returns the frozen definition
 * @throws Error if `id` is not a slot id, `cardinality` is neither `many` nor `one`, or `internal` is not a boolean
 * @category Contributions
 */
export function defineSlot<K extends SlotId>(id: K, options?: Omit<SlotDefinition<K>, "id">): SlotDefinition<K> {
  if (parseSlotId(id) === null) {
    throw new Error(`defineSlot: ${JSON.stringify(id) ?? String(id)} does not match ${SLOT_ID_PATTERN.source}`);
  }
  const cardinality: unknown = options?.cardinality;
  if (cardinality !== undefined && cardinality !== "many" && cardinality !== "one") {
    throw new Error(`defineSlot: the cardinality of "${id}" is neither "many" nor "one"`);
  }
  const internal: unknown = options?.internal;
  if (internal !== undefined && typeof internal !== "boolean") {
    throw new Error(`defineSlot: internal of "${id}" is not a boolean`);
  }
  return Object.freeze({
    id,
    ...(cardinality === undefined ? {} : { cardinality }),
    ...(internal === undefined ? {} : { internal }),
  });
}

/**
 * Contributes to a slot; list the result in the module's `contributions`.
 *
 * @remarks
 * The slot is named exactly, major included. If its owner is not present in a project, the contribution is inert
 * there; if the owner does not offer that major, the contribution is refused with a reason the Modules page shows.
 * Keep components behind `load` functions in the value so their code loads only when the slot shows them.
 *
 * @example
 * ```ts
 * contribute("core.tilemap/object-types@1", "spawn-point", {
 *   title: "objects.spawnPoint",
 *   load: async () => (await import("./SpawnPoint.tsx")).SpawnPoint,
 * }, { order: 10 });
 * ```
 *
 * @typeParam K - the slot id
 * @param slot - the slot id
 * @param id - the contribution's id, unique per slot within the module; it matches `[a-z][a-z0-9-]{0,47}`
 * @param value - what the contribution gives the slot
 * @param options - where it goes among the slot's other contributions
 * @returns the frozen contribution
 * @throws Error if `slot` is not a slot id, `id` does not match the pattern, or `order` is not a finite number
 * @category Contributions
 */
export function contribute<K extends SlotId>(
  slot: K,
  id: string,
  value: SlotTypes[K],
  options?: { readonly order?: number },
): Contribution<K> {
  if (parseSlotId(slot) === null) {
    throw new Error(`contribute: ${JSON.stringify(slot) ?? String(slot)} does not match ${SLOT_ID_PATTERN.source}`);
  }
  if (typeof id !== "string" || !VIEW_ID_PATTERN.test(id)) {
    throw new Error(`contribute: the id ${JSON.stringify(id) ?? String(id)} of the contribution to ${slot} does not match ${VIEW_ID_PATTERN.source}`);
  }
  const order: unknown = options?.order;
  if (order !== undefined && (typeof order !== "number" || !Number.isFinite(order))) {
    throw new Error(`contribute: the order of "${id}" in ${slot} is not a finite number`);
  }
  return Object.freeze({
    slot,
    id,
    value: value as Contribution<K>["value"],
    ...(order === undefined ? {} : { order }),
  });
}

/**
 * Returns the contributions to a slot from the modules present in the project, in order; the component re-renders
 * when they change.
 *
 * @remarks
 * Present means installed, loaded in this browser and enabled in the project. The list is empty while nothing is
 * contributed, outside the shell's registry, and for a slot no present module owns: absence is a normal state. A
 * contributor whose UI arrives later appears then; one that keeps failing disappears for the session.
 *
 * The array keeps its identity as long as its contributions do not change, so it can be a dependency of `useMemo`.
 *
 * @example
 * ```tsx
 * const objectTypes = useSlot("core.tilemap/object-types@1");
 * return objectTypes.map((type) => (
 *   <ContributionOutlet key={type.key} contribution={type} load={type.value.load} props={{ tile }} fallback="—" />
 * ));
 * ```
 *
 * @typeParam K - the slot id
 * @param slot - the slot id
 * @returns the contributions
 * @category Contributions
 */
export function useSlot<K extends SlotId>(slot: K): readonly ResolvedContribution<SlotTypes[K]>[] {
  const registry = useContext(SlotsContext);
  const subscribe = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const read = useCallback(
    () => (registry === null ? NOTHING : registry.snapshot().contributions(slot)) as readonly ResolvedContribution<SlotTypes[K]>[],
    [registry, slot],
  );
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Returns a module's presence in the project, or `null` when it is not present; the component re-renders when that
 * changes.
 *
 * @remarks
 * Present means installed, loaded in this browser and enabled in the project. Use it to offer something only when
 * another module is there, and read its `slots` to see which majors of its slots it offers.
 *
 * @example
 * ```ts
 * const npc = useModule("acme.npc");
 * if (npc !== null && npc.slots.includes("acme.npc/portraits@1")) { … }
 * ```
 *
 * @param id - the module id
 * @returns the presence, the same object as long as it does not change, or `null`
 * @category Contributions
 */
export function useModule(id: string): ModulePresence | null {
  const registry = useContext(SlotsContext);
  const subscribe = useCallback(
    (listener: () => void) => (registry === null ? () => undefined : registry.subscribe(listener)),
    [registry],
  );
  const read = useCallback(() => (registry === null ? null : registry.snapshot().presence(id)), [registry, id]);
  return useSyncExternalStore(subscribe, read, read);
}

/**
 * Returns a function that reports a failure of a contribution against its module, for slot owners that call into
 * contributions themselves, such as a sort function or an options provider.
 *
 * @remarks
 * Components rendered with `ContributionOutlet` are reported by the outlet; report only what the owner's own code
 * catches. Five failures of one contribution within a minute switch it off for the session.
 *
 * @example
 * ```ts
 * const report = useReportContributionFailure();
 * const value = (() => { try { return type.value.sortValue(tile); } catch (error) { report(type, error); return null; } })();
 * ```
 *
 * @returns the reporter; outside the shell's registry it writes to the console
 * @category Contributions
 */
export function useReportContributionFailure(): (contribution: ResolvedContribution<unknown>, error: unknown) => void {
  const registry = useContext(SlotsContext);
  return useCallback(
    (contribution: ResolvedContribution<unknown>, error: unknown) => {
      if (registry === null) {
        console.error(`[module ${contribution.module.id}] the contribution ${contribution.key} to ${contribution.slot} failed`, error);
        return;
      }
      registry.report(contribution, error);
    },
    [registry],
  );
}

/** The lazily loaded components, by the load function that makes them. */
const components = new WeakMap<object, unknown>();

/**
 * Returns the lazy component of a load function, made once per function.
 *
 * @param load - the load function
 * @returns the lazy component
 */
function lazyComponent<P extends object>(load: () => Promise<ComponentType<P>>): LazyExoticComponent<ComponentType<P>> {
  const known = components.get(load);
  if (known !== undefined) {
    return known as unknown as LazyExoticComponent<ComponentType<P>>;
  }
  const made = lazy(async () => {
    try {
      return { default: await load() };
    } catch (error) {
      // A failed load is tried again by the next outlet that mounts.
      components.delete(load);
      throw error;
    }
  });
  components.set(load, made);
  return made;
}

/**
 * The properties of the boundary around one contributed component.
 */
interface BoundaryProps {
  /** Shown instead of the component once it failed. */
  readonly fallback: ReactNode;
  /**
   * Reports what the component threw.
   *
   * @param error - what was thrown
   */
  readonly onError: (error: unknown) => void;
  /** The contributed component. */
  readonly children?: ReactNode;
}

/**
 * The error boundary of one contributed component: shows the fallback and reports the error, so the slot's owner
 * keeps working.
 */
class ContributionBoundary extends Component<BoundaryProps, { failed: boolean }> {
  /** Whether the component failed. */
  override state: { failed: boolean } = { failed: false };

  /**
   * Switches to the fallback.
   *
   * @returns the next state
   */
  static getDerivedStateFromError(): { failed: boolean } {
    return { failed: true };
  }

  /**
   * Reports the error.
   *
   * @param error - what was thrown
   */
  override componentDidCatch(error: unknown): void {
    this.props.onError(error);
  }

  /**
   * Renders the component, or the fallback after it failed.
   *
   * @returns the content
   */
  override render(): ReactNode {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}

/**
 * Renders a contributed component inside the contributor's scope, error boundary and attribution.
 *
 * @remarks
 * The component loads lazily through `load`, once per load function. It renders inside an element that carries the
 * contributing module's CSS scope class (with `display: contents`, so it adds no box), and the SDK hooks inside act
 * as the contributing module: its strings, its own data and its error reports, never the host's. Overlays the
 * component opens, such as the kit's menus, popovers, dialogs and tooltips, are portalled into an element at the end
 * of the page that carries the contributor's scope class too, shared by all of the contributor's outlets, so they are
 * styled by the contributor's utilities and not by the host's.
 *
 * If the component cannot be loaded or throws, the outlet shows `fallback` and reports the failure against the
 * contributing module; five failures within a minute switch the contribution off for the session, after which
 * `useSlot` no longer returns it. A failure never reaches the owner's own error boundary.
 *
 * @example
 * ```tsx
 * <ContributionOutlet contribution={type} load={type.value.load} props={{ tile }} fallback="—" />
 * ```
 *
 * @typeParam P - the properties of the contributed component
 * @param props - the contribution, its component's loader and properties, and what to show while it loads or failed
 * @returns the outlet
 * @category Contributions
 */
export function ContributionOutlet<P extends object>(props: ContributionOutletProps<P>): ReactElement {
  const { contribution, load, fallback = null, loading = null } = props;
  const report = useReportContributionFailure();
  const scope = useMemo<ContributionScopeValue>(
    () => ({ moduleId: contribution.module.id, key: contribution.key, slot: contribution.slot }),
    [contribution.module.id, contribution.key, contribution.slot],
  );
  const overlays = useContributorOverlays(contribution.module.id);
  const Lazy = lazyComponent(load);
  return createElement(
    "span",
    {
      className: moduleScopeClass(contribution.module.id),
      style: { display: "contents" },
      "data-parison-contribution": contribution.key,
    },
    createElement(
      ContributionBoundary,
      { fallback, onError: (error: unknown) => report(contribution, error) },
      createElement(
        ContributionScopeContext.Provider,
        { value: scope },
        createElement(
          PortalContainerProvider,
          { container: overlays },
          createElement(Suspense, { fallback: loading }, createElement(Lazy as ComponentType<P>, props.props)),
        ),
      ),
    ),
  );
}
