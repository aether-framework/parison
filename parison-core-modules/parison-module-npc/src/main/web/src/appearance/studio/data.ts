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
 * What the studio reads besides the character: the project's rigs and its expression vocabulary.
 *
 * @packageDocumentation
 */

import { documentType, useModuleDocuments } from "@parison/module-sdk";
import { useMemo } from "react";

import type { RigJson } from "../compose/compose.ts";
import { RIG_DOCUMENT } from "../../rig/document.ts";

export { RIG_DOCUMENT };

/** The part of the cast document the studio reads: the expressions every character maps a portrait to. */
export interface CastExpressionsJson {
  /** The project's expressions, in their order. */
  readonly expressions?: readonly { readonly id: string; readonly key: string; readonly name: string }[];
}

/** The cast document of the Characters module, once per project. */
export const CAST_DOCUMENT = documentType<CastExpressionsJson>("core.npc", "cast");

/** A rig as the studio offers it. */
export interface RigChoice {
  /** The rig document's id. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
  /** Its content. */
  readonly content: RigJson;
}

/** The project's rigs, as the studio reads them. */
export interface StudioRigs {
  /** Whether they are still being read. */
  readonly loading: boolean;
  /** The rigs, by name. */
  readonly list: readonly RigChoice[];
  /**
   * Returns a rig's content.
   *
   * @param id - the rig document's id
   * @returns the content, or `undefined` when there is no such rig
   */
  readonly rig: (id: string) => RigJson | undefined;
}

/**
 * Reads the project's rigs.
 *
 * @returns the rigs
 */
export function useRigs(): StudioRigs {
  const documents = useModuleDocuments(RIG_DOCUMENT);
  return useMemo(() => {
    const list = documents.documents
      .map((document) => ({ id: document.id, name: document.name, content: document.content }))
      .sort((a, b) => a.name.localeCompare(b.name));
    const byId = new Map(list.map((rig) => [rig.id, rig.content]));
    return { loading: documents.status === "loading", list, rig: (id: string) => byId.get(id) };
  }, [documents]);
}

/**
 * Reads the project's expressions.
 *
 * @returns the expressions, in the cast's order; empty while there is no cast
 */
export function useExpressions(): readonly { readonly id: string; readonly name: string }[] {
  const documents = useModuleDocuments(CAST_DOCUMENT);
  return useMemo(() => documents.documents[0]?.content.expressions ?? [], [documents]);
}
