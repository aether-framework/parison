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
 * What the world's services share: they read the project's world document, follow its changes and wake their listeners
 * only for a change of what they show.
 *
 * @packageDocumentation
 */

import type { ServiceContext } from "@parison/module-sdk";

import type { WorldSettingsJson } from "./api.ts";
import { readSettings, WORLD } from "./model/world.ts";

/** The project's world as a service reads it. */
export interface ReadWorld {
  /** The id of the world document. */
  readonly id: string;
  /** Its settings. */
  readonly settings: WorldSettingsJson;
}

/** A part of the world that follows it. */
export interface WorldPart<T> {
  /** Returns the part, the same object until it changes; `null` until it is read. */
  readonly current: () => T | null;
  /** Listens for every change of the part and returns what stops it. */
  readonly subscribe: (listener: () => void) => () => void;
}

/**
 * Follows a part of the project's world: it is read again whenever the project's documents change.
 *
 * @remarks
 * A failed or unreadable read keeps the part shown, and a read that answers after a newer one is dropped, so the part
 * is never an outdated one. Nothing here throws, because the host switches a failing service off for the session.
 *
 * @typeParam T - the part, plain JSON
 * @param context - the project and its documents
 * @param service - the id of the service, for the message about a listener that fails
 * @param part - takes the part out of the world, `null` for a project without one; answers `undefined` to keep what is
 *   shown
 * @returns the part
 */
export function followWorld<T>(context: Pick<ServiceContext, "documents" | "subscribe">, service: string, part: (world: ReadWorld | null) => T | undefined): WorldPart<T> {
  let current: T | null = null;
  let shown = "null";
  let asked = 0;
  const listeners = new Set<() => void>();
  const refresh = (): void => {
    const ask = ++asked;
    context
      .documents(WORLD)
      .then((documents) => {
        if (ask !== asked) return;
        const first = documents[0];
        const settings = first === undefined ? null : readSettings(first.content);
        if (first !== undefined && settings === null) return;
        const next = part(first === undefined || settings === null ? null : { id: first.id, settings });
        if (next === undefined) return;
        const written = JSON.stringify(next);
        if (written === shown) return;
        current = next;
        shown = written;
        for (const listener of [...listeners]) {
          try {
            listener();
          } catch (error) {
            console.error(`${service}: a listener failed`, error);
          }
        }
      })
      .catch(() => undefined);
  };
  refresh();
  context.subscribe(refresh);
  return {
    current: () => current,
    subscribe: (listener) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}
