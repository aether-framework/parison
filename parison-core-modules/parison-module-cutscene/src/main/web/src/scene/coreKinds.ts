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
 * The kinds of steps Parison brings, as the server describes them.
 *
 * @packageDocumentation
 */

import type { StepKindJson } from "../api.ts";
import described from "./core-kinds.json" with { type: "json" };

/**
 * The kinds, in the order in which a person is offered them.
 *
 * @remarks
 * `core-kinds.json` is written from the Java declarations, and a test of the module fails when the two differ.
 */
export const CORE_KINDS = described as readonly StepKindJson[];
