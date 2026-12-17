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
 * Plays the server's action on the arcs of a story in a test, on the documents of the fake server.
 *
 * @packageDocumentation
 */

import { defineModule } from "@parison/module-sdk";
import type { FakeHost, FakeModule } from "@parison/module-sdk/testing";

import type { ArcJson } from "../api.ts";
import { EMPTY_ARC } from "../model/arcs.ts";
import { BEGIN_ARC } from "../service/actions.ts";
import type { ArcToBegin } from "../service/actions.ts";
import { ARC_DOCUMENT } from "../service/documents.ts";

import { requestError } from "./pointActions.ts";

/** The Characters module, which only has to be there. */
export const CHARACTERS: FakeModule = { definition: defineModule({ id: "core.npc", views: [] }), displayName: "Characters" };

/**
 * Puts characters on the fake server.
 *
 * @param host - the host
 * @param names - their names by document id
 */
export function addCharacters(host: FakeHost, names: Readonly<Record<string, string>>): void {
  for (const [id, name] of Object.entries(names)) host.server.add({ id, module: "core.npc", type: "character", name, content: {} });
}

/**
 * Puts the arc of a character on the fake server.
 *
 * @param host - the host
 * @param id - its document id
 * @param character - the document id of the character
 * @param content - what differs from an empty arc
 */
export function addArc(host: FakeHost, id: string, character: string, content: Partial<ArcJson> = {}): void {
  host.server.add({ id, module: ARC_DOCUMENT.module, type: ARC_DOCUMENT.name, name: character, content: { ...EMPTY_ARC, character: { character: { document: character } }, ...content } });
}

/**
 * Reads the arcs the fake server has.
 *
 * @param host - the host
 * @returns the arcs with their document ids
 */
export function storedArcs(host: FakeHost): readonly { readonly id: string; readonly content: ArcJson }[] {
  return host.server.list()
    .filter((document) => document.module === ARC_DOCUMENT.module && document.type === ARC_DOCUMENT.name)
    .map((document) => ({ id: document.id, content: host.server.get(document.id)?.content as ArcJson }));
}

/** What goes wrong in a test. */
export interface ArcTrouble {
  /** The characters whose arc is in the trash, which the project keeps unique. */
  readonly trashed: Set<string>;
  /** The failure of the next request before it does anything; `null` for none. */
  refused: Error | null;
  /** Whether the next arc is made but the answer gets lost. */
  answerLost: boolean;
  /** What happens on the server before a request arrives, such as a colleague's arc; `null` for nothing. */
  before: (() => void) | null;
  /** Keeps every request on its way until it settles; `null` for none. */
  late: Promise<void> | null;
}

/**
 * Answers the action as the server does: a character has one arc, and the second request for it names the first's.
 *
 * @param host - the host
 * @returns what a test sets to let requests fail
 */
export function playArcActions(host: FakeHost): ArcTrouble {
  const trouble: ArcTrouble = { trashed: new Set(), refused: null, answerLost: false, before: null, late: null };
  host.setAction(BEGIN_ARC.id, async (input) => {
    if (trouble.late !== null) await trouble.late;
    trouble.before?.();
    if (trouble.refused !== null) throw trouble.refused;
    const { id, character, role = "other" } = input as ArcToBegin;
    const there = storedArcs(host).find((arc) => arc.content.character?.character.document === character);
    if (there === undefined && trouble.trashed.has(character)) throw requestError("The key is held by a document.", 409);
    if (there === undefined) addArc(host, id, character, { role });
    if (!trouble.answerLost) return { id: there?.id ?? id };
    trouble.answerLost = false;
    throw requestError("The server did not answer.", 0);
  });
  return trouble;
}
