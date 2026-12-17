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
 * The hooks the module's screens read the project's story with. Each gives what a screen shows: the one story, the
 * points in their order, the arcs by character.
 *
 * @remarks
 * They read. A screen changes the document it is the view of with `useDocument`, and another one, such as a point
 * moved in a list, with `useModuleDocument` and the edits in `model`.
 *
 * @packageDocumentation
 */

import { useModuleDocuments } from "@parison/module-sdk";
import type { ModuleDocumentsView, ModuleDocumentView } from "@parison/module-sdk";
import { useMemo } from "react";

import type { ArcJson, PointJson, StoryJson } from "../api.ts";
import { orderPoints } from "../model/points.ts";

import { ARC_DOCUMENT, POINT_DOCUMENT, STORY_DOCUMENT } from "./documents.ts";

/** How far the documents behind a hook are read. */
export interface ReadState {
  /** `loading` until every document was read once. */
  readonly status: "loading" | "ready";
  /**
   * Whether every document could be read. While it is `false`, a list is incomplete: do not decide from it that
   * nothing uses a thread or a slot.
   */
  readonly complete: boolean;
  /** Reads what failed again. */
  readonly retry: () => void;
}

/** The project's story. */
export interface ProjectStory extends ReadState {
  /** The story, or `null` if the project has none yet or it could not be read. */
  readonly story: ModuleDocumentView<StoryJson> | null;
}

/** The project's points. */
export interface ProjectPoints extends ReadState {
  /** Every point that could be read, in the order of the story. */
  readonly points: readonly ModuleDocumentView<PointJson>[];
}

/** The project's arcs. */
export interface ProjectArcs extends ReadState {
  /** Every arc that could be read, ordered by document id. */
  readonly arcs: readonly ModuleDocumentView<ArcJson>[];
  /** The arcs by the document id of their character; an arc without one is only in `arcs`. */
  readonly byCharacter: ReadonlyMap<string, ModuleDocumentView<ArcJson>>;
}

/**
 * Reads how far documents are read.
 *
 * @param view - the documents
 * @returns the state
 */
function readState(view: ModuleDocumentsView<unknown>): ReadState {
  return { status: view.status, complete: view.status === "ready" && view.failed.length === 0, retry: view.retry };
}

/**
 * Reads the project's one story and follows its changes.
 *
 * @returns the story
 * @throws Error if called outside a view of the module
 */
export function useStory(): ProjectStory {
  const view = useModuleDocuments(STORY_DOCUMENT);
  return useMemo(() => ({ ...readState(view), story: view.documents[0] ?? null }), [view]);
}

/**
 * Reads the project's points in the order of the story and follows their changes.
 *
 * @returns the points, each once
 * @throws Error if called outside a view of the module
 */
export function useStoryPoints(): ProjectPoints {
  const view = useModuleDocuments(POINT_DOCUMENT);
  return useMemo(() => ({ ...readState(view), points: orderPoints(view.documents) }), [view]);
}

/**
 * Reads the project's arcs and follows their changes.
 *
 * @returns the arcs
 * @throws Error if called outside a view of the module
 */
export function useStoryArcs(): ProjectArcs {
  const view = useModuleDocuments(ARC_DOCUMENT);
  return useMemo(() => {
    const byCharacter = new Map<string, ModuleDocumentView<ArcJson>>();
    for (const arc of view.documents) {
      const character = arc.content.character?.character.document;
      if (character !== undefined) byCharacter.set(character, arc);
    }
    return { ...readState(view), arcs: view.documents, byCharacter };
  }, [view]);
}
