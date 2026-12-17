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
 * What the cast view and the editor show of a character beyond its texts: its archetypes, its face and its role.
 *
 * @packageDocumentation
 */

import { useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import type { AssetRefJson } from "../appearance/compose/compose.ts";
import { resolve } from "../editor/inherit/model/inheritance.ts";
import type { Archetypes, CharacterJson, Resolution } from "../editor/inherit/model/inheritance.ts";

import { ARCHETYPE_DOCUMENT, CAST_DOCUMENT } from "./documents.ts";
import type { CastJson } from "./documents.ts";

/** An archetype of the project. */
export interface ArchetypeEntry {
  /** The document id. */
  readonly id: string;
  /** The document name. */
  readonly name: string;
  /** The content. */
  readonly content: CharacterJson;
}

/** The project's archetypes. */
export interface ProjectArchetypes {
  /** Whether they are being read for the first time, or again after {@link retry}. */
  readonly loading: boolean;
  /** The ids of the archetypes that are there and could not be read. */
  readonly failed: readonly string[];
  /** Reads those in {@link failed} again. */
  readonly retry: () => void;
  /** Every archetype, by name. */
  readonly list: readonly ArchetypeEntry[];
  /** Looks an archetype up by id, as inheritance does. */
  readonly lookup: Archetypes;
}

/**
 * Reads the project's archetypes.
 *
 * @returns the archetypes
 */
export function useArchetypes(): ProjectArchetypes {
  const documents = useModuleDocuments(ARCHETYPE_DOCUMENT);
  return useMemo(() => {
    const list = documents.documents
      .map((document) => ({ id: document.id, name: document.name, content: document.content }))
      .sort((a, b) => a.name.localeCompare(b.name));
    const byId = new Map(list.map((entry) => [entry.id, entry.content]));
    return { loading: documents.status === "loading", failed: documents.failed, retry: documents.retry, list, lookup: (id: string) => byId.get(id) };
  }, [documents]);
}

/**
 * Reads the project's cast, the roles, activities and expressions characters use.
 *
 * @returns the cast, empty while there is none
 */
export function useCast(): CastJson {
  const documents = useModuleDocuments(CAST_DOCUMENT);
  return useMemo(() => documents.documents[0]?.content ?? {}, [documents]);
}

/**
 * Resolves a character's values through its archetypes.
 *
 * @param id - the document id
 * @param content - the content
 * @param archetypes - the archetypes
 * @returns the resolution
 */
export function useResolution(id: string, content: CharacterJson, archetypes: Archetypes): Resolution {
  return useMemo(() => resolve(id, content, archetypes), [id, content, archetypes]);
}

/**
 * Picks a character's face: the portrait of the first expression of the cast it has one for.
 *
 * @param portraits - the resolved portraits by expression id
 * @param cast - the cast
 * @returns the portrait, or `null` when there is none
 */
export function faceOf(portraits: unknown, cast: CastJson): AssetRefJson | null {
  if (typeof portraits !== "object" || portraits === null) return null;
  const byExpression = portraits as Readonly<Record<string, unknown>>;
  const ids = [...(cast.expressions ?? []).map((expression) => expression.id), ...Object.keys(byExpression)];
  for (const id of ids) {
    const candidate = Object.hasOwn(byExpression, id) ? byExpression[id] : undefined;
    if (typeof candidate === "object" && candidate !== null && typeof (candidate as { asset?: unknown }).asset === "string") {
      return candidate as AssetRefJson;
    }
  }
  return null;
}

/**
 * Names a character's role from the cast.
 *
 * @param role - the resolved role key
 * @param cast - the cast
 * @returns the role's name, the key when the cast lacks it, or `null` for no role
 */
export function roleName(role: unknown, cast: CastJson): string | null {
  if (typeof role !== "string" || role === "") return null;
  return cast.roles?.find((candidate) => candidate.key === role)?.name ?? role;
}
