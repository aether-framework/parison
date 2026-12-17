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
 * The service `core.npc/characters@1`: the characters and their figures for other modules' code in the browser.
 *
 * @packageDocumentation
 */

import { defineService } from "@parison/module-sdk";
import type { ServiceDefinition } from "@parison/module-sdk";

import { CANVAS, SPRITES } from "./canvas.ts";
import { charactersOf } from "./characters.ts";

/** The characters of a project and their figures, version 1.0. */
export const charactersService: ServiceDefinition<"core.npc/characters@1"> = defineService("core.npc/characters@1", {
  version: "1.0",
  create: (context) => charactersOf(context, SPRITES, CANVAS),
});
