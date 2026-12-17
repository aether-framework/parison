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
 * Picking an object on the map for a field: the inspector asks, the next click on an object (or Enter on the
 * keyboard cursor) answers, and Escape takes the question back.
 *
 * @remarks
 * While a pick is asked, the map's own selection does not change: the click belongs to the field that asked. Only one
 * pick is open at a time; asking again replaces the earlier one, which is told it was taken back.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

/** The object a pick answered with. */
export interface PickedObject {
  /** The layer. */
  readonly layerId: string;
  /** The object's stable id. */
  readonly id: string;
}

/** A pick under way. */
interface OpenPick {
  /** What the map says while it waits, such as the field's name. */
  readonly label: string;
  /** Takes the answer. */
  readonly onPick: (picked: PickedObject) => void;
  /** Hears that the pick was taken back. */
  readonly onCancel: () => void;
}

/** The pick of one map view. */
export class ObjectPick {
  /** The pick under way. */
  private open: OpenPick | null = null;
  /** The listeners. */
  private readonly listeners = new Set<() => void>();

  /**
   * Listens for a pick starting or ending.
   *
   * @param listener - called on every change
   * @returns stops listening
   */
  readonly subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  /**
   * Returns what the map says while a pick waits.
   *
   * @returns the label, or `null` when no pick is under way
   */
  readonly label = (): string | null => this.open?.label ?? null;

  /**
   * Asks for an object, taking back a pick under way.
   *
   * @param label - what the map says while it waits
   * @param onPick - takes the object
   * @param onCancel - hears that the pick was taken back
   * @returns takes this pick back while it is still the one under way, and leaves a later pick alone; returns whether
   *   it took one back
   */
  start(label: string, onPick: (picked: PickedObject) => void, onCancel: () => void = () => undefined): () => boolean {
    const before = this.open;
    const asked: OpenPick = { label, onPick, onCancel };
    this.open = asked;
    before?.onCancel();
    this.changed();
    return () => (this.open === asked ? this.cancel() : false);
  }

  /**
   * Answers the pick under way.
   *
   * @param picked - the object
   * @returns whether a pick was under way
   */
  finish(picked: PickedObject): boolean {
    const open = this.open;
    if (open === null) {
      return false;
    }
    this.open = null;
    this.changed();
    open.onPick(picked);
    return true;
  }

  /**
   * Takes the pick under way back.
   *
   * @returns whether a pick was under way
   */
  cancel(): boolean {
    const open = this.open;
    if (open === null) {
      return false;
    }
    this.open = null;
    this.changed();
    open.onCancel();
    return true;
  }

  /**
   * Tells the listeners.
   */
  private changed(): void {
    for (const listener of [...this.listeners]) {
      listener();
    }
  }
}

/** The pick of the surrounding map view. */
export const ObjectPickContext = createContext<ObjectPick | null>(null);

/**
 * Returns the pick of the surrounding map view.
 *
 * @returns the pick, or `null` outside a map view
 */
export function useObjectPick(): ObjectPick | null {
  return useContext(ObjectPickContext);
}
