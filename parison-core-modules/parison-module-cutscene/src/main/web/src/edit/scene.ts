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
 * Changing what belongs to the whole scene: who takes part, and its settings.
 *
 * @packageDocumentation
 */

import { isObject } from "../scene/document.ts";
import type { CastMemberJson } from "../scene/document.ts";
import { edit } from "./edit.ts";
import type { SceneEdit } from "./edit.ts";

/**
 * Adds somebody to the cast.
 *
 * @param member - who, with a new id
 * @returns the edit; nothing happens when the same one is in the cast already
 */
export function addToCast(member: CastMemberJson): SceneEdit {
  const who = JSON.stringify(member.who);
  return edit({ name: "cast" }, (scene) => (scene.cast.some((known) => isObject(known) && (known.id === member.id || JSON.stringify(known.who) === who)) ? "nothing" : { ...scene, cast: [...scene.cast, member] }));
}

/**
 * Changes a setting of the scene, such as whether players may skip it.
 *
 * @param setting - the name of the property
 * @param value - the value; `undefined` takes it away, which means the default
 * @returns the edit
 */
export function changeSetting(setting: "key" | "skippable" | "map" | "trigger" | "world" | "depth", value: unknown): SceneEdit {
  return edit({ name: "settings", coalesce: `scene.${setting}` }, (scene) => {
    const { [setting]: before, ...others } = scene as typeof scene & Readonly<Record<string, unknown>>;
    if (JSON.stringify(before) === JSON.stringify(value)) return "nothing";
    return (value === undefined ? others : { ...scene, [setting]: value }) as unknown as typeof scene;
  });
}

/**
 * Joins edits into one, which is undone at once, such as a new speaker and their first line.
 *
 * @param edits - the edits in order; the last names the whole and marks
 * @returns the edit; when one of them is refused for a reason, none is done
 */
export function joined(edits: readonly [...SceneEdit[], SceneEdit]): SceneEdit {
  const last = edits.at(-1) as SceneEdit;
  return edit({ name: last.name, ...(last.count === undefined ? {} : { count: last.count }), ...(last.mark === undefined ? {} : { mark: last.mark }) }, (scene) => {
    let now = scene;
    for (const each of edits) {
      const refused = each.refused(now);
      if (refused !== null && refused !== "nothing") return refused;
      now = each.apply(now);
    }
    return now;
  });
}
