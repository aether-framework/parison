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
 * What the map's character tools, overlay, inspector and writer share while a map is open: the stop markers each
 * map shows, the place the inspector marks and the moves waiting to be written.
 *
 * @remarks
 * A tool's code runs outside React and gets only the map's actions, so the overlay publishes what it draws here and
 * a component in the map's status bar writes the moves through the character documents.
 *
 * @packageDocumentation
 */

import type { StopMarker, StopMove } from "./stops.ts";

/** The shared state. */
export interface MapCharactersState {
  /**
   * The map document's id whose overlay drew last; the tools work on it. `null` while no overlay draws.
   *
   * @remarks
   * Tools are told nothing about the map they work on, so the map the person looks at is the one the overlay of
   * characters drew last.
   */
  readonly map: string | null;
  /** The id of the project of that map. */
  readonly project: string | null;
  /** The stop markers of that map. */
  readonly markers: readonly StopMarker[];
  /** The place the inspector shows, as `map#object`, whose visitors the overlay rings; `null` for none. */
  readonly mark: string | null;
  /** The moves waiting to be written, oldest first. */
  readonly moves: readonly StopMove[];
}

/** A store of the shared state that React can subscribe to. */
export interface MapCharactersStore {
  /**
   * Returns the current state.
   *
   * @returns the state
   */
  get(): MapCharactersState;
  /**
   * Replaces the state; listeners hear of it only when the update returns another object.
   *
   * @param update - computes the next state from the current one
   */
  update(update: (state: MapCharactersState) => MapCharactersState): void;
  /**
   * Listens for changes.
   *
   * @param listener - called after each change
   * @returns a function that stops listening
   */
  subscribe(listener: () => void): () => void;
}

/** The state of a fresh store. */
export const EMPTY_STATE: MapCharactersState = { map: null, project: null, markers: [], mark: null, moves: [] };

/**
 * Makes a store.
 *
 * @returns the store
 */
export function createStore(): MapCharactersStore {
  let state = EMPTY_STATE;
  const listeners = new Set<() => void>();
  return {
    get: () => state,
    update(update) {
      const next = update(state);
      if (Object.is(next, state)) return;
      state = next;
      for (const listener of [...listeners]) listener();
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}

/** The store the map's contributions of this module share. */
export const store: MapCharactersStore = createStore();
