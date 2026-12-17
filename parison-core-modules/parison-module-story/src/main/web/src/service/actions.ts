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
 * The actions of the module's server part that change the list of moments. Each does everything it is asked or
 * nothing, with the rights of the person.
 *
 * @packageDocumentation
 */

import { actionRef } from "@parison/module-sdk";

import type { RankChange } from "../model/points.ts";

/** A moment {@link CREATE_POINTS} makes. */
export interface PointToCreate {
  /** The id its document gets, made by `stableId` before the first request. */
  readonly id: string;
  /** What happens, in a sentence. */
  readonly title: string;
  /** The place among the points. */
  readonly rank: string;
  /** The part of the story; absent for none. */
  readonly slotId?: string;
  /** What else happens in it, as written; absent or blank for nothing. */
  readonly summary?: string;
}

/** How many moments one request of {@link CREATE_POINTS} makes at most. */
export const CREATE_LIMIT = 100;

/**
 * Makes moments, all of them or none. An id that was ever used makes nothing again, whatever happened to its moment,
 * so a repeated request is harmless; its answer is the same as the first one's.
 */
export const CREATE_POINTS = actionRef<{ readonly points: readonly PointToCreate[] }, { readonly count: number }>("core.story.points_create", 1);

/** Gives moments other places; a moment that is gone meanwhile is left out. */
export const ORDER_POINTS = actionRef<{ readonly places: readonly RankChange[] }, { readonly count: number }>("core.story.points_order", 1);

/** Names the document of a moment after its title, unless a person gave the document a name of its own. */
export const NAME_POINT = actionRef<{ readonly id: string; readonly version: number; readonly was: string }, unknown>("core.story.point_name", 1);

/** Puts a moment into the trash, unless it was changed since the given version or something still uses it. */
export const TRASH_POINT = actionRef<{ readonly id: string; readonly version: number }, unknown>("core.story.point_trash", 1);

/** The arc {@link BEGIN_ARC} begins. */
export interface ArcToBegin {
  /** The id its document gets, made by `stableId` before the first request and the same in every repeat. */
  readonly id: string;
  /** The document id of the character. */
  readonly character: string;
  /** The character's name, which the arc's document gets. */
  readonly name: string;
  /** What the character is to the story; absent for a part of another kind. */
  readonly role?: string;
}

/**
 * Begins the arc of a character. One the character already has stays as it is, and the answer names it. An arc the
 * person does not see, such as one in the trash, makes the request fail with the status 409.
 */
export const BEGIN_ARC = actionRef<ArcToBegin, { readonly id: string }>("core.story.arc_begin", 1);
