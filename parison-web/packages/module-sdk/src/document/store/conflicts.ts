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
 * Finds the conflicts of one place of a document, for a view that shows them where the person works.
 *
 * @packageDocumentation
 */

import type { DocumentConflict, JsonPath } from "../../contracts/document.ts";
import { samePath } from "./diff.ts";

/**
 * Returns the open conflicts that touch a place: at it, inside it, or around it.
 *
 * @remarks
 * A conflict around the place counts because deciding it decides the place too: when the terrain sets conflict as one
 * value, every tile's marks are part of that conflict.
 *
 * @example
 * ```ts
 * const forTile = conflictsAt(tileset.conflicts, ["tiles", { id: 12, key: "id" }]);
 * ```
 *
 * @param conflicts - the handle's conflicts
 * @param path - the place
 * @returns the conflicts at, inside or around the place, in their order
 * @category Document
 */
export function conflictsAt(conflicts: readonly DocumentConflict[], path: JsonPath): readonly DocumentConflict[] {
  return conflicts.filter((conflict) => startsWith(conflict.path, path) || startsWith(path, conflict.path));
}

/**
 * Tells whether a path begins with another.
 *
 * @param path - the path
 * @param prefix - the beginning
 * @returns `true` when every segment of `prefix` is the same in `path`
 */
function startsWith(path: JsonPath, prefix: JsonPath): boolean {
  return prefix.length <= path.length && samePath(path.slice(0, prefix.length), prefix);
}
