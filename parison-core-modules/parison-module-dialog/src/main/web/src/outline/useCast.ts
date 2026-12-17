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
 * Who could talk in a conversation: the project's characters, their faces and its scenes.
 *
 * @packageDocumentation
 */

import { useProjectWork, useService } from "@parison/module-sdk";
import type { Loadable } from "@parison/module-sdk";
import type { CharacterInfo } from "@parison-api/core.npc";
import { useMemo, useSyncExternalStore } from "react";

import type { ParticipantJson } from "../api.ts";
import { isObject } from "../script/document.ts";

/**
 * Stops listening to nothing.
 *
 * @returns nothing
 */
const NOTHING = (): void => undefined;

/**
 * Listens to nothing, while the Characters module is not there.
 *
 * @returns a function that stops nothing
 */
const NEVER = (): (() => void) => NOTHING;

/**
 * Returns the project's characters, current while they change.
 *
 * @returns the characters as far as they are known, or `null` while the Characters module is turned off
 */
export function useCharacters(): Loadable<readonly CharacterInfo[]> | null {
  const service = useService("core.npc/characters@1", "^1.0");
  return useSyncExternalStore(service?.subscribe ?? NEVER, () => service?.list() ?? null);
}

/**
 * Returns the character somebody in the cast is.
 *
 * @param member - the cast member
 * @returns the id of the character's document, or `undefined` for anybody else
 */
export function characterOf(member: ParticipantJson): string | undefined {
  const who: unknown = isObject(member) ? member.who : undefined;
  const id: unknown = isObject(who) && isObject(who.character) ? who.character.document : undefined;
  return typeof id === "string" ? id : undefined;
}

/**
 * Returns the name of somebody in the cast who has no character page.
 *
 * @param member - the cast member
 * @returns the name, or `undefined` for anybody else
 */
export function extraOf(member: ParticipantJson | undefined): string | undefined {
  const who: unknown = isObject(member) ? member.who : undefined;
  return isObject(who) && typeof who.extra === "string" ? who.extra : undefined;
}

/** A document a conversation can point at. */
export interface Known {
  /** The document's id. */
  readonly id: string;
  /** The name people know it by. */
  readonly name: string;
}

/** The documents of one kind, as far as they are known. */
export interface KnownDocuments {
  /** Whether they are there, on their way, or could not be loaded. */
  readonly status: "ready" | "loading" | "failed";
  /** The documents, in the order of their names; empty unless they are there. */
  readonly list: readonly Known[];
}

/**
 * Returns the project's documents of one kind.
 *
 * @param module - the module
 * @param type - the type of document
 * @returns the documents
 */
export function useKnown(module: string, type: string): KnownDocuments {
  const work = useProjectWork();
  return useMemo(() => {
    if (work.status !== "ready") return { status: work.status === "error" ? "failed" : "loading", list: [] };
    const list = work.documents.filter((each) => each.module === module && each.type === type).map(({ id, name }) => ({ id, name }));
    return { status: "ready", list: list.toSorted((left, right) => left.name.localeCompare(right.name)) };
  }, [work, module, type]);
}
