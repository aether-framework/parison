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
 * A stand-in for another module's service in a module's tests.
 *
 * @packageDocumentation
 */

import type { ModuleUiDefinition } from "../contracts/module.ts";
import type { ServiceId, ServiceTypes } from "../contracts/services.ts";
import { parseSlotId } from "../contracts/slots.ts";
import { defineService } from "../contributions/services.ts";

/**
 * Returns a module that provides one service with a fixed object, for the fake host's `modules`, so the code under test
 * finds it with `useService` as it would find the real module's.
 *
 * @remarks
 * The module is named by the service's owner and has no views. Its service goes through the same guard as a real
 * one: a function of the fake that throws or rejects reaches the code under test as a `ServiceError`, and the failure
 * is listed in the host's `contributionFailures` under the key `<owner>:service`. Add the module with a seed instead
 * of the bare definition to test a disabled or loading host.
 *
 * @example
 * ```ts
 * const host = createFakeHost({
 *   modules: [fakeService("core.translation/strings@1", { find: async () => [GREETING] })],
 * });
 * ```
 *
 * @typeParam K - the service id
 * @param id - the service id
 * @param service - the object the service gives
 * @param version - the version the fake provides
 * @returns the module definition
 * @throws Error if `id` is not a service id, or `version` is not a version of its major
 *
 * @defaultValue `version` is `<major>.0`
 */
export function fakeService<K extends ServiceId>(id: K, service: ServiceTypes[K], version?: string): ModuleUiDefinition {
  const address = parseSlotId(id);
  if (address === null) {
    throw new Error(`fakeService: ${JSON.stringify(id) ?? String(id)} is not a service id`);
  }
  return Object.freeze({
    id: address.owner,
    views: Object.freeze([]),
    services: Object.freeze([defineService(id, { version: version ?? `${address.major}.0`, create: () => service })]),
  });
}
