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
 * What every section of the character editor is given: the document, how it resolves over its archetypes, the cast,
 * and whether the person may change it.
 *
 * @packageDocumentation
 */

import type { DocumentHandle } from "@parison/module-sdk";

import type { ProjectArchetypes } from "../../../service/characters.ts";
import type { CastJson } from "../../../service/documents.ts";
import type { RelationTypeJson } from "../../relations/model/ties.ts";
import type { CharacterJson, Resolution } from "../model/inheritance.ts";

/** The cast as the sections read it: the shared vocabulary, the team's fields and which values are switched on. */
export interface SectionCast extends CastJson {
  /** The kinds of relation, each with its inverse. */
  readonly relationTypes?: readonly RelationTypeJson[];
  /** The team's field schema, as stored. */
  readonly fields?: unknown;
  /** Whether relations are switched on; on when absent. */
  readonly relations?: boolean;
  /** Whether social values are switched on; on when absent. */
  readonly social?: boolean;
}

/** The properties every section is given. */
export interface SectionProps {
  /** The document's id. */
  readonly id: string;
  /** The name shown for the character or archetype. */
  readonly name: string;
  /** Whether the document is an archetype. */
  readonly archetype: boolean;
  /** The open document. */
  readonly handle: DocumentHandle<CharacterJson>;
  /** How the document resolves over its archetypes. */
  readonly resolution: Resolution;
  /** The project's archetypes. */
  readonly archetypes: ProjectArchetypes;
  /** The cast. */
  readonly cast: SectionCast;
  /** Whether the person may only look. */
  readonly readOnly: boolean;
}

/**
 * Names an archetype by its document id.
 *
 * @param archetypes - the project's archetypes
 * @param id - the archetype's id
 * @param fallback - the name for an archetype that cannot be found
 * @returns its name
 */
export function archetypeName(archetypes: ProjectArchetypes, id: string, fallback: string): string {
  return archetypes.list.find((entry) => entry.id === id)?.name ?? fallback;
}
