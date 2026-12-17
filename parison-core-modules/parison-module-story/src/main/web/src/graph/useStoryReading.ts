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
 * Reads the story for its graph, with the names that other modules give to people and flags.
 *
 * @packageDocumentation
 */

import { useLanguage, useModule, useProjectWork, useService } from "@parison/module-sdk";
import { useMemo, useState, useSyncExternalStore } from "react";

import type {} from "@parison-api/core.world";
import { SHAPES, textIn } from "../catalog.ts";
import { useStory, useStoryArcs, useStoryPoints } from "../service/useStory.ts";

import { readStory, type StoryReading } from "./reading.ts";

/** The story as the graph shows it. */
export interface ProjectReading {
  /** Whether every document was read once. */
  readonly ready: boolean;
  /** Whether nothing failed to be read. */
  readonly complete: boolean;
  /** Reads what failed again. */
  readonly retry: () => void;
  /** The reading, the same object until something changes. */
  readonly reading: StoryReading;
  /** Names a part of the story by the id of its slot; `null` for one this version does not know. */
  readonly partName: (slot: string) => string | null;
}

/**
 * Listens to nothing, while no module offers flags.
 *
 * @returns what stops listening
 */
function unheard(): () => void {
  return () => undefined;
}

/**
 * Reads the story of the project and follows its changes.
 *
 * @returns the reading
 * @throws Error if called outside a view of the module
 */
export function useStoryReading(): ProjectReading {
  const language = useLanguage();
  const story = useStory();
  const points = useStoryPoints();
  const arcs = useStoryArcs();
  const { documents } = useProjectWork();
  const npc = useModule("core.npc") !== null;
  const world = useService("core.world/flags@1");
  const known = useSyncExternalStore(world?.subscribe ?? unheard, () => world?.flags() ?? null);
  const characterKey = npc ? documents.filter((document) => document.module === "core.npc" && document.type === "character").map((document) => `${document.id}\u0000${document.name}`).join("\u0001") : null;
  const characters = useMemo(() => characterKey === null ? null : new Map(characterKey === "" ? [] : characterKey.split("\u0001").map((entry) => entry.split("\u0000") as [string, string])), [characterKey]);
  const flags = useMemo(() => known === null ? null : new Map(known.map(({ ref, key, start }) => [`${ref.world.document}#${ref.flag}`, { key, start }] as const)), [known]);
  const sources = [story, points, arcs];
  const ready = sources.every((source) => source.status === "ready");
  const complete = sources.every((source) => source.complete);
  // What the reading uses is the id, version and name of each document, so a save of anything else costs nothing, and
  // a document that is read again keeps the last reading on screen until the new one is there.
  const key = [story.story, ...points.points, ...arcs.arcs].map((document) => document === null ? "" : `${document.id}@${document.version}#${document.name}`).join("\n") + (complete ? "+" : "-");
  const [held, setHeld] = useState<{ readonly key: string; readonly story: typeof story.story; readonly points: typeof points.points; readonly arcs: typeof arcs.arcs; readonly complete: boolean } | null>(null);
  // Once something is held, every new reading is taken over, also while one read is still out: it can stay out for good,
  // and a moment that was deleted, or that the person may no longer see, must not keep its title meanwhile. What is
  // known to be complete stays as it was until everything is ready.
  if ((ready || held !== null) && held?.key !== key) setHeld({ key, story: story.story, points: points.points, arcs: arcs.arcs, complete: ready ? complete : held?.complete ?? complete });
  const used = held ?? { story: story.story, points: points.points, arcs: arcs.arcs, complete };
  const reading = useMemo(() => readStory(used.story, used.points, used.arcs, { characters, flags }), [used.story, used.points, used.arcs, characters, flags]);
  const slots = used.story?.content.slots;
  const partName = useMemo(() => {
    const labels = new Map(SHAPES.flatMap((shape) => shape.slots.map((slot) => [slot.id, textIn(slot.label, language)] as const)));
    const names = new Map(slots?.map((slot) => [slot.id, labels.get(slot.shapeSlot) ?? null] as const));
    return (slot: string): string | null => names.get(slot) ?? null;
  }, [slots, language]);
  return {
    ready: held !== null,
    complete: used.complete,
    retry: () => sources.filter((source) => !source.complete).forEach((source) => source.retry()),
    reading,
    partName,
  };
}
