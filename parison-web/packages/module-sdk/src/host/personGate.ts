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
 * Lets only the person a page works for act through the host: once they are away or gone, nothing that still runs for
 * them reaches the server, whichever timer or retry started it.
 *
 * @packageDocumentation
 */

import type { HostClock } from "../contracts/host.ts";
import type { HostPerson, PersonalStorageOptions, PersonPresence } from "../contracts/person.ts";

/** The problem type of a request the server refused because the session belongs to somebody else than it names. */
export const OTHER_PERSON_TYPE = "urn:parison:problem:other-person";

/**
 * What the gate needs from its host.
 */
export interface PersonGateOptions {
  /** The clock the gate's own one runs on. */
  readonly clock: HostClock;
  /**
   * Names the person's last sign-out in this browser, whichever tab it happened in. The person is gone as soon as the
   * answer is another one than when they were named.
   *
   * @param username - the person
   * @returns a name no other sign-out has, or `null` when none is known
   * @defaultValue none is known
   */
  readonly lastSignOut?: (username: string) => string | null;
  /**
   * Opens a module's place in the browser for a person.
   *
   * @param username - the person
   * @param module - the module's id
   * @param open - tells whether the person is not gone
   * @param options - what the module asked for
   * @returns the place, or `null`
   * @defaultValue the browser keeps nothing
   */
  readonly storage?: (username: string, module: string, open: () => boolean, options?: PersonalStorageOptions) => Storage | null;
}

/**
 * The gate between what runs for a person and the server.
 */
export interface PersonGate {
  /** A clock whose timers never fire again after {@link PersonGate.close}. */
  readonly clock: HostClock;
  /**
   * Returns the person.
   *
   * @returns the person; one with an empty name before anybody was named
   */
  person(): HostPerson;
  /**
   * Names the person. The first name stays; another one ends the gate.
   *
   * @param username - the person
   */
  name(username: string): void;
  /**
   * Tells whether the person is here, away or gone.
   *
   * @returns the presence
   */
  presence(): PersonPresence;
  /** Notes that the person's session ended or is somebody else's. */
  leave(): void;
  /**
   * Notes that the person signed in again.
   *
   * @returns `false` when they are gone, so that nothing goes on
   */
  back(): boolean;
  /** Notes that the person signed out: this is for good. */
  end(): void;
  /** Ends the gate and stops its clock, once nothing has to be closed in order any more. */
  close(): void;
}

/**
 * Creates the gate of one person.
 *
 * @example
 * ```ts
 * const gate = createPersonGate({ clock });
 * gate.name("ada");
 * gate.leave();
 * gate.presence(); // "away"
 * ```
 *
 * @param options - the clock, the sign-outs and the storage
 * @returns the gate, with nobody named
 */
export function createPersonGate(options: PersonGateOptions): PersonGate {
  const listeners = new Set<() => void>();
  const timers = new Set<() => void>();
  let closed = false;
  let state: PersonPresence = "here";
  let signOut: string | null = null;

  const change = (next: PersonPresence): void => {
    if (state !== next && state !== "gone") {
      state = next;
      for (const listener of [...listeners]) {
        listener();
      }
    }
  };
  const presence = (): PersonPresence => {
    if (state !== "gone" && current.username !== "" && (options.lastSignOut?.(current.username) ?? null) !== signOut) {
      change("gone");
    }
    return state;
  };
  const open = (): boolean => presence() !== "gone";
  const personOf = (username: string): HostPerson => Object.freeze({
    username,
    presence,
    subscribe: (listener: () => void) => {
      const entry = (): void => listener();
      listeners.add(entry);
      return () => void listeners.delete(entry);
    },
    storage: (module: string, wanted?: PersonalStorageOptions) =>
      (username === "" ? null : options.storage?.(username, module, open, wanted) ?? null),
  });
  let current = personOf("");

  return {
    clock: {
      now: () => options.clock.now(),
      schedule(callback, delayMs) {
        if (closed) {
          return () => undefined;
        }
        const stop = (): void => {
          timers.delete(stop);
          cancel();
        };
        const cancel = options.clock.schedule(() => {
          timers.delete(stop);
          callback();
        }, delayMs);
        timers.add(stop);
        return stop;
      },
    },
    person: () => current,
    name(username) {
      if (username === current.username) {
        return;
      }
      if (current.username !== "") {
        change("gone");
        return;
      }
      signOut = options.lastSignOut?.(username) ?? null;
      current = personOf(username);
      change("here");
    },
    presence,
    leave: () => change("away"),
    back() {
      if (presence() === "gone") {
        return false;
      }
      change("here");
      return true;
    },
    end: () => change("gone"),
    close() {
      change("gone");
      closed = true;
      for (const stop of [...timers]) {
        stop();
      }
    },
  };
}
