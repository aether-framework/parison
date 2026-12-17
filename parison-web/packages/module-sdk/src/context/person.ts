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
 * The person a view works for, with what the module keeps for them in the browser.
 *
 * @packageDocumentation
 */

import type { HostBridge } from "../contracts/host.ts";
import type { HostPerson, PersonAtWork } from "../contracts/person.ts";
import { useActingModule, useHostBridge } from "../host/bridge-helpers.ts";

/** The persons handed out, by the host's person and the module. */
const PERSONS = new WeakMap<object, Map<string, PersonAtWork>>();

/**
 * Returns the person of a host that names none of its own, such as a live demo: always here, with nothing kept.
 *
 * @param bridge - the host
 * @returns the person
 */
function guestOf(bridge: HostBridge): HostPerson {
  return { username: bridge.currentUser().username, presence: () => "here", subscribe: () => () => undefined, storage: () => null };
}

/**
 * Returns the person the view works for.
 *
 * @remarks
 * Use it for everything a module sends by itself or keeps in the browser. The host refuses every action, save and
 * upload of a person who is away or gone, whoever is signed in then, and the server refuses a request that names
 * another person than its session. A module therefore needs no check of its own before it sends; it only has to keep
 * the text after a refusal with the status `401`, and to send again when the person is back. What it keeps with
 * {@link PersonAtWork.storage} belongs to the person: nobody else sees it, signing out asks about it, and the person
 * finds it again at the next sign-in.
 *
 * This holds for what goes through the host, such as {@link useAction} and {@link useAssetActions}. A `fetch` of the
 * module's own names no person and is not protected: run from a timer, it stores one person's work under the name of
 * whoever is signed in by then. Run an action of the module instead.
 *
 * @example
 * ```tsx
 * const QUEUES = new WeakMap<PersonAtWork, Queue>();
 *
 * function useQueue(): Queue {
 *   const person = usePerson();
 *   const queue = QUEUES.get(person) ?? new Queue(person.storage());
 *   QUEUES.set(person, queue);
 *   // Sends again at once when the person signed in again.
 *   useEffect(() => person.subscribe(() => person.presence() === "here" && queue.send()), [person, queue]);
 *   return queue;
 * }
 * ```
 *
 * @returns the person; the same object for as long as they work in this page
 * @throws Error if no `HostProvider` is above the calling component
 * @category Context
 */
export function usePerson(): PersonAtWork {
  const bridge = useHostBridge("usePerson");
  const module = useActingModule() ?? "shell";
  const host = bridge.person?.();
  const key: object = host ?? bridge;
  const known = PERSONS.get(key) ?? new Map<string, PersonAtWork>();
  PERSONS.set(key, known);
  let person = known.get(module);
  if (person === undefined) {
    const { username, presence, subscribe, storage } = host ?? guestOf(bridge);
    person = Object.freeze({ username, presence, subscribe, storage: (options) => storage(module, options) } satisfies PersonAtWork);
    known.set(module, person);
  }
  return person;
}
