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
 * The name of whoever changed something, as the map's notes and conflict lists say it: a person by their name, an
 * agent with the person it acts for ("Aiko (via Claude)"), so a change an agent made never reads as the person's own.
 *
 * @packageDocumentation
 */

import { actorName } from "@parison/module-sdk";
import type { NamedActor } from "@parison/module-sdk";

/**
 * Names whoever changed something.
 *
 * @param by - the person, with the agent that acted for them if one did, or `null` when unknown
 * @param language - the interface language
 * @returns the name, or `null` when unknown
 */
export function changedBy(by: NamedActor | null | undefined, language: string): string | null {
  return by === null || by === undefined ? null : actorName(by, language);
}
