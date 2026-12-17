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
 * Holds back what the shell sends for a person who left: the requests of a bridge go out only while its own person is
 * at the browser, so that nothing a timer or a retry sends later is stored under the name of the next one.
 *
 * @packageDocumentation
 */

import { createPersonGate, type PersonGate, type PersonGateOptions } from "@parison/module-sdk/host";

import { ApiError } from "../../api/client.ts";
import type { DocumentProtocol } from "../runtime/protocol.ts";

/**
 * The gate of a bridge's person, with the answer a held back request gets.
 */
export interface PersonGuard {
  /** Whether the person is here, away or gone. */
  readonly gate: PersonGate;
  /**
   * Says why nothing is sent, for a person.
   *
   * @returns the sentence
   */
  readonly sentence: () => string;
  /**
   * Lets a request pass while the person is here.
   *
   * @throws ApiError with the status `401` while they are not
   */
  readonly allow: () => void;
}

/**
 * Creates the guard of a bridge.
 *
 * @param options - what the gate needs
 * @param sentence - says why nothing is sent, for a person
 * @returns the guard, with nobody named
 */
export function createPersonGuard(options: PersonGateOptions, sentence: () => string): PersonGuard {
  const gate = createPersonGate(options);
  return {
    gate,
    sentence,
    allow() {
      if (gate.presence() !== "here") {
        throw new ApiError(401, sentence(), null);
      }
    },
  };
}

/**
 * Puts a guard in front of every request of an object of functions.
 *
 * @example
 * ```ts
 * const actions = guardRequests(SERVER_ACTIONS, guard.allow);
 * ```
 *
 * @param requests - the requests; each of them answers with a promise
 * @param allow - throws when nothing may be sent; the request then rejects with it
 * @returns the same requests behind the guard
 */
export function guardRequests<T extends object>(requests: T, allow: () => void): T {
  const calls = requests as Record<string, unknown>;
  return Object.fromEntries(Object.keys(requests).map((name) => [
    name,
    typeof calls[name] !== "function"
      ? calls[name]
      : async (...parameters: unknown[]): Promise<unknown> => {
          allow();
          return (calls[name] as (...sent: unknown[]) => Promise<unknown>)(...parameters);
        },
  ])) as T;
}

/**
 * Puts a guard in front of the document requests. They answer with a problem instead of rejecting, as after a session
 * that ran out, so every open document keeps its changes and waits for its person.
 *
 * @param protocol - the requests
 * @param guard - the guard
 * @returns the same requests behind the guard
 */
export function guardProtocol(protocol: DocumentProtocol, guard: PersonGuard): DocumentProtocol {
  const calls = protocol as unknown as Record<string, (...sent: unknown[]) => Promise<unknown>>;
  return Object.fromEntries(Object.entries(calls).map(([name, call]) => [
    name,
    (...parameters: unknown[]): Promise<unknown> =>
      guard.gate.presence() === "here"
        ? call(...parameters)
        : Promise.resolve({ kind: "problem", problem: "unauthenticated", status: 401, message: guard.sentence() }),
  ])) as unknown as DocumentProtocol;
}
