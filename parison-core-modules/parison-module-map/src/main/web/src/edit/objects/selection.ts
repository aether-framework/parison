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
 * The selected objects of a map view: object ids per object layer, immutable, so a change is a new value that React
 * and the inspector see.
 *
 * @packageDocumentation
 */

/** One selected object: its layer and its stable id. */
export interface ObjectRef {
  /** The object layer. */
  readonly layerId: string;
  /** The object's stable id. */
  readonly id: string;
}

/**
 * The selected objects, by layer, in the order they were selected. A value never changes; every change returns a new
 * selection, and an unchanged one is returned as it is.
 */
export class ObjectSelection {
  /** The empty selection. */
  static readonly EMPTY = new ObjectSelection(new Map());

  /** The ids per layer; no layer holds an empty set. */
  private readonly byLayer: ReadonlyMap<string, ReadonlySet<string>>;

  /**
   * Creates a selection.
   *
   * @param byLayer - the ids per layer, taken over
   */
  private constructor(byLayer: ReadonlyMap<string, ReadonlySet<string>>) {
    this.byLayer = byLayer;
  }

  /**
   * Returns a selection of the given objects.
   *
   * @param refs - the objects; one named twice counts once
   * @returns the selection
   */
  static of(refs: Iterable<ObjectRef>): ObjectSelection {
    const byLayer = new Map<string, Set<string>>();
    for (const ref of refs) {
      let ids = byLayer.get(ref.layerId);
      if (ids === undefined) {
        ids = new Set();
        byLayer.set(ref.layerId, ids);
      }
      ids.add(ref.id);
    }
    return byLayer.size === 0 ? ObjectSelection.EMPTY : new ObjectSelection(byLayer);
  }

  /**
   * Returns how many objects are selected.
   *
   * @returns the count over every layer
   */
  get size(): number {
    let count = 0;
    for (const ids of this.byLayer.values()) {
      count += ids.size;
    }
    return count;
  }

  /**
   * Returns the layers that hold selected objects.
   *
   * @returns the layer ids, in the order their first object was selected
   */
  layers(): readonly string[] {
    return [...this.byLayer.keys()];
  }

  /**
   * Returns the selected ids of a layer.
   *
   * @param layerId - the layer
   * @returns the ids, in the order they were selected; empty when none are
   */
  ids(layerId: string): readonly string[] {
    return [...(this.byLayer.get(layerId) ?? [])];
  }

  /**
   * Returns every selected object.
   *
   * @returns the objects, layer by layer
   */
  refs(): readonly ObjectRef[] {
    return [...this.byLayer].flatMap(([layerId, ids]) => [...ids].map((id) => ({ layerId, id })));
  }

  /**
   * Tells whether an object is selected.
   *
   * @param layerId - the layer
   * @param id - the object's id
   * @returns `true` when it is
   */
  has(layerId: string, id: string): boolean {
    return this.byLayer.get(layerId)?.has(id) ?? false;
  }

  /**
   * Returns the only selected object.
   *
   * @returns the object, or `null` when none or several are selected
   */
  single(): ObjectRef | null {
    return this.size === 1 ? (this.refs()[0] ?? null) : null;
  }

  /**
   * Returns the selection with more objects.
   *
   * @param refs - the objects to add
   * @returns the selection
   */
  with(refs: Iterable<ObjectRef>): ObjectSelection {
    return ObjectSelection.of([...this.refs(), ...refs]);
  }

  /**
   * Returns the selection without some objects.
   *
   * @param refs - the objects to drop
   * @returns the selection
   */
  without(refs: Iterable<ObjectRef>): ObjectSelection {
    const drop = new Set([...refs].map((ref) => `${ref.layerId}\n${ref.id}`));
    return drop.size === 0 ? this : ObjectSelection.of(this.refs().filter((ref) => !drop.has(`${ref.layerId}\n${ref.id}`)));
  }

  /**
   * Returns the selection with an object added, or dropped when it was selected, as Ctrl and a click do.
   *
   * @param ref - the object
   * @returns the selection
   */
  toggle(ref: ObjectRef): ObjectSelection {
    return this.has(ref.layerId, ref.id) ? this.without([ref]) : this.with([ref]);
  }

  /**
   * Returns the selection without the objects a test drops, such as objects no longer loaded.
   *
   * @param keep - tells whether an object stays
   * @returns the selection; this one when every object stays
   */
  filter(keep: (ref: ObjectRef) => boolean): ObjectSelection {
    const refs = this.refs();
    const kept = refs.filter(keep);
    return kept.length === refs.length ? this : ObjectSelection.of(kept);
  }

  /**
   * Tells whether two selections hold the same objects.
   *
   * @param other - the other selection
   * @returns `true` when they do, whatever the order
   */
  equals(other: ObjectSelection): boolean {
    if (other === this) {
      return true;
    }
    if (other.size !== this.size) {
      return false;
    }
    return this.refs().every((ref) => other.has(ref.layerId, ref.id));
  }
}
