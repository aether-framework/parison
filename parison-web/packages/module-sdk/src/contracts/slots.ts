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
 * The shapes of contribution slots: typed, versioned places that one module (or the shell) renders and other modules
 * fill, and the contributions that fill them.
 *
 * @packageDocumentation
 */

import type { ComponentType, ReactNode } from "react";

/**
 * Every slot's contribution type, by slot id.
 *
 * @remarks
 * The interface is empty in the SDK itself. A module that opens a slot declares its id and the type of what a
 * contribution gives by declaration merging, in the types-only file it publishes for contributors; the shell's own
 * slots are added the same way by the SDK files that define them. Once a slot is declared, {@link SlotId} includes
 * it, and `defineSlot`, `contribute` and `useSlot` check the value against its type.
 *
 * A slot id has the form `<owner>/<name>@<major>`: the owner is a module id or the reserved word `shell`, the name
 * matches {@link SLOT_NAME_PATTERN}, the major is a positive integer. An additive change to a slot's type keeps the
 * major; any other change is a new major, and the owner keeps the previous one for a while.
 *
 * @example
 * ```ts
 * // core.tilemap: src/api.ts
 * export interface ObjectType { readonly title: string; readonly load: () => Promise<ComponentType<ObjectProps>> }
 * declare module "@parison/module-sdk" {
 *   interface SlotTypes {
 *     "core.tilemap/object-types@1": ObjectType;
 *   }
 * }
 * ```
 *
 * @category Contributions
 */
// An empty interface is the point: slot owners add their slots to it by declaration merging.
// eslint-disable-next-line @typescript-eslint/no-empty-object-type
export interface SlotTypes {}

/**
 * The id of a slot that has been declared in {@link SlotTypes}.
 *
 * @category Contributions
 */
export type SlotId = keyof SlotTypes & string;

/**
 * The word that owns the shell's own slots, such as `shell/places@1`; it can never be a module id, because module ids
 * contain a dot.
 *
 * @category Contributions
 */
export const SHELL_SLOT_OWNER = "shell";

/**
 * The pattern of a slot's name, and of a contribution's id: a lower-case letter, then up to 47 lower-case letters,
 * digits or hyphens.
 *
 * @category Contributions
 */
export const SLOT_NAME_PATTERN: RegExp = /^[a-z][a-z0-9-]{0,47}$/;

/**
 * The pattern of a slot id, `<owner>/<name>@<major>`.
 *
 * @remarks
 * The owner is `shell` or a module id (the same rule as `MODULE_ID_PATTERN`), the name matches
 * {@link SLOT_NAME_PATTERN}, and the major is a positive integer without leading zeros, at most six digits.
 *
 * @example
 * ```ts
 * SLOT_ID_PATTERN.test("core.tilemap/object-types@1"); // true
 * SLOT_ID_PATTERN.test("shell/places@1");              // true
 * SLOT_ID_PATTERN.test("tilemap/object-types@1");      // false: no namespace in the owner
 * SLOT_ID_PATTERN.test("core.tilemap/object-types");   // false: no major
 * ```
 *
 * @category Contributions
 */
export const SLOT_ID_PATTERN: RegExp =
  /^(shell|(?=[a-z0-9.-]{1,64}\/)[a-z][a-z0-9]*(?:-[a-z0-9]+)*(?:\.[a-z][a-z0-9]*(?:-[a-z0-9]+)*)+)\/([a-z][a-z0-9-]{0,47})@([1-9][0-9]{0,5})$/;

/**
 * A slot id taken apart.
 *
 * @category Contributions
 */
export interface SlotAddress {
  /** The owner: a module id, or {@link SHELL_SLOT_OWNER}. */
  readonly owner: string;
  /** The slot's name within its owner. */
  readonly name: string;
  /** The major version. */
  readonly major: number;
}

/**
 * Takes a slot id apart.
 *
 * @example
 * ```ts
 * parseSlotId("core.tilemap/object-types@2"); // { owner: "core.tilemap", name: "object-types", major: 2 }
 * parseSlotId("object-types");                // null
 * ```
 *
 * @param id - the text to read
 * @returns the owner, name and major, or `null` when the text is not a slot id
 * @category Contributions
 */
export function parseSlotId(id: string): SlotAddress | null {
  if (typeof id !== "string") {
    return null;
  }
  const match = SLOT_ID_PATTERN.exec(id);
  if (match === null) {
    return null;
  }
  return { owner: match[1] ?? "", name: match[2] ?? "", major: Number(match[3]) };
}

/**
 * A slot a module opens for contributions, created with `defineSlot` and listed in the module's `slots`.
 *
 * @remarks
 * Only the owner declares a slot, and its id must name the declaring module as owner. A module may declare several
 * majors of the same slot at once, to keep contributors written for the previous major working.
 *
 * @typeParam K - the slot id
 * @category Contributions
 */
export interface SlotDefinition<K extends string = string> {
  /** The slot id, `<owner>/<name>@<major>`. */
  readonly id: K;
  /**
   * How many contributions the slot takes.
   *
   * @remarks
   * With `one`, the first contribution by order is used and every other one is refused with a reason, so the owner
   * can show who lost.
   *
   * @defaultValue `"many"`
   */
  readonly cardinality?: "many" | "one";
  /**
   * Whether only the owning module may contribute, so a module can use the slot mechanism for its own parts without
   * opening it to others; contributions from other modules are refused with a reason.
   *
   * @defaultValue `false`
   */
  readonly internal?: boolean;
}

/**
 * What a contribution gives its slot: the slot's type when the slot is declared in {@link SlotTypes}, otherwise
 * `unknown`.
 *
 * @typeParam K - the slot id
 * @category Contributions
 */
export type SlotValue<K extends string> = K extends SlotId ? SlotTypes[K] : unknown;

/**
 * A module's contribution to a slot, created with `contribute` and listed in the module's `contributions`.
 *
 * @remarks
 * The contribution is data: the shell reads it as soon as the module's entry has loaded, without rendering anything.
 * Put components behind a `load` function in the value, so their code loads only when the slot shows them.
 *
 * Its key is `<contributing module>:<id>`; the id is unique per slot within the module.
 *
 * @typeParam K - the slot id
 * @category Contributions
 */
export interface Contribution<K extends string = string> {
  /** The exact slot id the contribution was written for, major included. */
  readonly slot: K;
  /** The contribution's id, unique per slot within the module; it matches {@link SLOT_NAME_PATTERN}. */
  readonly id: string;
  /**
   * Where the contribution goes among the others: lower first; ties are ordered by the module's display name, then by
   * the module id, then by the contribution id.
   *
   * @defaultValue `0`
   */
  readonly order?: number;
  /** What the contribution gives the slot. */
  readonly value: SlotValue<K>;
}

/**
 * The facts about a module that another module or the shell may rely on.
 *
 * @remarks
 * A module is present when it is installed, its UI (if it has one) has loaded in this browser, and it is enabled in
 * the project at hand. A module that is not present has no presence at all: absence is a normal state, not an error.
 *
 * @category Contributions
 */
export interface ModulePresence {
  /** The module id. */
  readonly id: string;
  /** The module's version, as the server reports it. */
  readonly version: string;
  /** The module's name as people read it. */
  readonly displayName: string;
  /** The slot ids the module's UI declares, such as `core.tilemap/object-types@1`, sorted. */
  readonly slots: readonly string[];
}

/**
 * A contribution as the slot's owner sees it: accepted, from a module that is present.
 *
 * @typeParam V - what the contribution gives the slot
 * @category Contributions
 */
export interface ResolvedContribution<V> {
  /** The contribution's key, `<contributing module>:<id>`, such as `acme.npc:spawn-points`. */
  readonly key: string;
  /** The slot id. */
  readonly slot: string;
  /** The contribution's id within its module. */
  readonly id: string;
  /** The contributing module. */
  readonly module: ModulePresence;
  /** What the contribution gives the slot. */
  readonly value: V;
}

/**
 * A function component a contribution gives a slot, for slot types whose contributions choose a type of their own,
 * such as the data a column gathers once and hands to each of its cells.
 *
 * @remarks
 * A slot owner uses it in its types-only package where a contribution's component and its other parts share a type
 * parameter the owner does not know. Written as `ComponentType<CellProps<D>>`, a column whose data is a map would not
 * fit the slot's `D = unknown` without a cast, because a component that needs a map cannot take any value. A
 * `SlotComponent` is compared the way TypeScript compares methods, so a column of any data type fits; the owner
 * keeps the promise that makes this safe: it passes the component exactly what the contribution's own parts gave it.
 *
 * Use it only for such type parameters; a component whose properties the owner fully defines stays a
 * `ComponentType`.
 *
 * @example
 * ```ts
 * // In the owner's api.ts:
 * export interface ObjectPaletteEntry<D> {
 *   readonly useData: () => D;
 *   readonly Preview: SlotComponent<{ readonly tile: TileView; readonly data: D }>;
 * }
 * export interface ObjectType {
 *   readonly load: () => Promise<ObjectPaletteEntry<unknown>>;
 * }
 * // In the contributor: no cast.
 * contribute("core.tilemap/object-types@1", "spawn", { load: async () => (await import("./Spawn.tsx")).spawnEntry });
 * ```
 *
 * @typeParam P - the component's properties
 * @category Contributions
 */
export type SlotComponent<P> = {
  /**
   * Renders the component.
   *
   * @param props - the properties
   * @returns what to show
   */
  render(props: P): ReactNode;
}["render"];

/**
 * The properties of `ContributionOutlet`.
 *
 * @typeParam P - the properties of the contributed component
 * @category Contributions
 */
export interface ContributionOutletProps<P extends object> {
  /** The contribution whose component to render, as `useSlot` returned it. */
  readonly contribution: ResolvedContribution<unknown>;
  /**
   * Loads the contributed component, usually a function from the contribution's value.
   *
   * @remarks
   * Called once per function while the outlet is mounted somewhere; a rejected promise counts as a failure of the
   * contribution and is tried again when an outlet mounts anew.
   *
   * @returns the component
   */
  readonly load: () => Promise<ComponentType<P>>;
  /** The properties the slot passes to the component. */
  readonly props: P;
  /**
   * What is shown when the component cannot be loaded or throws, such as `—` in a table cell.
   *
   * @defaultValue nothing
   */
  readonly fallback?: ReactNode;
  /**
   * What is shown while the component loads.
   *
   * @defaultValue nothing, so the slot takes no room until the contribution is there
   */
  readonly loading?: ReactNode;
}
