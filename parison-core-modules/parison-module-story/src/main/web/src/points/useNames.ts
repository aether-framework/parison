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
 * The names of what moments refer to: threads, parts of the story and characters.
 *
 * @packageDocumentation
 */

import { useLanguage, useProjectWork } from "@parison/module-sdk";
import { useMemo } from "react";

import type { StoryJson, ThreadJson } from "../api.ts";
import { SHAPES, textIn } from "../catalog.ts";

/** Finds names; each returns `null` for something that is not there or that the person may not see. */
export interface Names {
  /** Finds a thread by its id. */
  readonly thread: (id: string) => ThreadJson | null;
  /** Names a part of the story by the id of its slot; `null` also for one of another version. */
  readonly part: (slotId: string) => string | null;
  /** Names a character by the id of its document. */
  readonly person: (documentId: string) => string | null;
}

/**
 * Reads the names once for a whole list.
 *
 * @param story - the story; `null` while it is not read
 * @returns the names, the same object until one of them changes
 */
export function useNames(story: Pick<StoryJson, "threads" | "slots"> | null): Names {
  const language = useLanguage();
  const { documents } = useProjectWork();
  const threads = story?.threads;
  const slots = story?.slots;
  // The list of documents is a new one whenever any document changed; the names in it seldom are.
  const people = JSON.stringify(documents.filter((document) => document.module === "core.npc" && document.type === "character").map((document) => [document.id, document.name]));
  return useMemo(() => {
    const labels = new Map(SHAPES.flatMap((shape) => shape.slots.map((slot) => [slot.id, textIn(slot.label, language)] as const)));
    const byThread = new Map(threads?.map((thread) => [thread.id, thread] as const));
    const bySlot = new Map(slots?.map((slot) => [slot.id, labels.get(slot.shapeSlot) ?? null] as const));
    const byPerson = new Map(JSON.parse(people) as readonly (readonly [string, string])[]);
    return {
      thread: (id) => byThread.get(id) ?? null,
      part: (slotId) => bySlot.get(slotId) ?? null,
      person: (documentId) => byPerson.get(documentId) ?? null,
    };
  }, [threads, slots, people, language]);
}
