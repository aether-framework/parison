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
 * Repairs character content as it is read, before an editor works on it.
 *
 * An earlier look editor wrote an empty body type for a look on a rig without bodies, which the server refuses; such a
 * look could never be saved, and the change waited in the browser's backup. Reading repairs it, wherever the content
 * comes from - the server, a re-read or a restored backup - so the person's other unsaved changes save with it.
 *
 * @packageDocumentation
 */

import { repairAppearance } from "../appearance/studio/model/appearance.ts";
import type { AppearanceJson } from "../appearance/studio/model/appearance.ts";
import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";

/**
 * Tells whether a value is a plain JSON object.
 *
 * @param value - the value
 * @returns whether it is one
 */
function isObject(value: unknown): value is Readonly<Record<string, unknown>> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Tells whether a value has the shape of an appearance far enough to repair it: a look that is an object and a list
 * of variants that each carry a look object.
 *
 * @param value - the value
 * @returns whether it has
 */
function isAppearance(value: unknown): value is AppearanceJson {
  return isObject(value) && isObject(value["look"]) && Array.isArray(value["variants"])
    && value["variants"].every((variant: unknown) => isObject(variant) && isObject(variant["look"]));
}

/**
 * Repairs a character's or archetype's content as it is read: a look that names an empty body type loses the empty
 * key. Everything else stays as it is, also properties this editor does not know; content that is not shaped like a
 * character is handed on unchanged for the editor to report.
 *
 * @param content - the content as the server or the backup holds it
 * @returns the content, the same object when there was nothing to repair
 */
export function repairCharacter(content: unknown): CharacterJson {
  if (!isObject(content) || !isObject(content["values"])) return content as unknown as CharacterJson;
  const values = content["values"];
  const appearance = values["appearance"];
  if (!isAppearance(appearance)) return content as unknown as CharacterJson;
  const repaired = repairAppearance(appearance);
  if (repaired === appearance) return content as unknown as CharacterJson;
  return { ...content, values: { ...values, appearance: repaired } } as unknown as CharacterJson;
}
