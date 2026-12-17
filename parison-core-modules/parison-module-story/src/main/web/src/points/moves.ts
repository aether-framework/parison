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
 * Moves the person made and the list does not have from the server yet.
 *
 * @packageDocumentation
 */

import { setRank } from "../model/points.ts";
import type { RankChange, StoryPoint } from "../model/points.ts";

/** The place a moment was moved to, shown until the server's own answer is in the list. */
export interface MovedRank {
  /** The rank it was given. */
  readonly rank: string;
  /** The version of the document the person moved. */
  readonly version: number;
  /** Whether the server has taken the move. */
  readonly settled: boolean;
}

/** The moves by the document id of the moment. */
export type Moves = ReadonlyMap<string, MovedRank>;

/** A point with the version of its document. */
export interface VersionedPoint extends StoryPoint {
  /** The version of the document. */
  readonly version: number;
}

/**
 * Shows the moments where the person put them.
 *
 * @typeParam P - the kind of point
 * @param points - the moments as the server has them
 * @param moves - the moves
 * @returns the moments, each unmoved one as it was
 */
export function withMoves<P extends StoryPoint>(points: readonly P[], moves: Moves): readonly P[] {
  if (moves.size === 0) return points;
  return points.map((point) => {
    const move = moves.get(point.id);
    return move === undefined || move.rank === point.content.rank ? point : { ...point, content: setRank(point.content, move.rank) };
  });
}

/**
 * Adds a move.
 *
 * @param moves - the moves
 * @param points - the moments as the server has them
 * @param changes - the new ranks
 * @returns the moves with it
 */
export function addMoves(moves: Moves, points: readonly VersionedPoint[], changes: readonly RankChange[]): Moves {
  const next = new Map(moves);
  for (const { id, rank } of changes) next.set(id, { rank, version: points.find((point) => point.id === id)?.version ?? 0, settled: false });
  return next;
}

/**
 * Notes what came of a move. A later move of the same moment stays as it is.
 *
 * @param moves - the moves
 * @param changes - the ranks that were sent
 * @param taken - whether the server has them
 * @returns the moves; without those the server refused
 */
export function settleMoves(moves: Moves, changes: readonly RankChange[], taken: boolean): Moves {
  const next = new Map(moves);
  for (const { id, rank } of changes) {
    const move = next.get(id);
    if (move?.rank !== rank) continue;
    if (taken) next.set(id, { ...move, settled: true });
    else next.delete(id);
  }
  return next;
}

/**
 * Forgets the moves the list has from the server, and those a colleague's later move replaced.
 *
 * @param moves - the moves
 * @param points - the moments as the server has them
 * @returns the rest, the same map if there was nothing to forget
 */
export function pendingMoves(moves: Moves, points: readonly VersionedPoint[]): Moves {
  const rest = [...moves].filter(([id, move]) => {
    const point = points.find((entry) => entry.id === id);
    return point !== undefined && !(move.settled && (point.content.rank === move.rank || point.version > move.version));
  });
  return rest.length === moves.size ? moves : new Map(rest);
}
