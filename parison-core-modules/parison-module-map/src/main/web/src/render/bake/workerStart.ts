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
 * Starts the baking worker. Kept apart from the renderer so that only a browser loads the worker's code: the build
 * inlines the worker into the bundle, and the shell's content policy admits workers from `blob:` addresses.
 *
 * @packageDocumentation
 */

import BakeWorker from "./bake.worker.ts?worker&inline";

import type { WorkerPort } from "./bakery.ts";

/**
 * Starts a baking worker.
 *
 * @returns the worker
 */
export function startBakeWorker(): WorkerPort {
  return new BakeWorker() as unknown as WorkerPort;
}
