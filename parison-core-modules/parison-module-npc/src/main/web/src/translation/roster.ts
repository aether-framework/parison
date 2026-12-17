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
 * The project's characters as Translation shows them: by the name they go by now, with their role and face.
 *
 * @packageDocumentation
 */

import { useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import type { AssetRefJson } from "../appearance/compose/compose.ts";
import { resolve } from "../editor/inherit/model/inheritance.ts";
import { faceOf, roleName, useArchetypes, useCast } from "../service/characters.ts";
import { CHARACTER_DOCUMENT } from "../service/documents.ts";
import { stringRef, useStoredTexts } from "../service/texts.ts";
import type { StringRefJson } from "../service/texts.ts";

/** One character of the roster. */
export interface RosterCharacter {
  /** The id of its document. */
  readonly id: string;
  /** Its name: the stored name text, else the document's name; empty when it has neither. */
  readonly name: string;
  /** Its role's name, or `null`. */
  readonly role: string | null;
  /** Its portrait, or `null`. */
  readonly portrait: AssetRefJson | null;
}

/**
 * Returns the project's characters with what they inherit resolved, ordered by name.
 *
 * @remarks
 * A character's name is the text its name string holds now, so a rename in the character editor or in a translation
 * table shows at once; a character whose name string is empty goes by its document's name.
 *
 * @returns the characters by id, and in their order; the same objects while nothing changes
 */
export function useRoster(): { readonly list: readonly RosterCharacter[]; readonly byId: ReadonlyMap<string, RosterCharacter> } {
  const characters = useModuleDocuments(CHARACTER_DOCUMENT);
  const archetypes = useArchetypes();
  const cast = useCast();
  const resolved = useMemo(
    () => characters.documents.map((document) => ({ document, resolution: resolve(document.id, document.content, archetypes.lookup) })),
    [characters, archetypes],
  );
  const nameRefs = useMemo(() => {
    const refs = new Map<string, StringRefJson>();
    for (const { document, resolution } of resolved) {
      const ref = stringRef(resolution.values.name);
      if (ref !== null) refs.set(document.id, ref);
    }
    return refs;
  }, [resolved]);
  const names = useStoredTexts(nameRefs);
  return useMemo(() => {
    const list = resolved
      .map(({ document, resolution }) => ({
        id: document.id,
        name: names.get(document.id)?.trim() || document.name.trim(),
        role: roleName(resolution.values.role, cast),
        portrait: faceOf(resolution.values.portraits, cast),
      }))
      .sort((a, b) => a.name.localeCompare(b.name) || a.id.localeCompare(b.id));
    return { list, byId: new Map(list.map((each) => [each.id, each])) };
  }, [resolved, names, cast]);
}
