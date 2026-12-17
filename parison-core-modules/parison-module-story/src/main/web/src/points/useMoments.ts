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
 * The moments of a story as the list shows them: what the server has, what is on its way, and what the person moved
 * or deleted a moment ago.
 *
 * @packageDocumentation
 */

import { useDraft, useHostClock, useToast } from "@parison/module-sdk";
import type { ModuleDocumentView } from "@parison/module-sdk";
import { useDescribeError } from "@parison/ui";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import type { PointJson } from "../api.ts";
import { movePoint, orderPoints } from "../model/points.ts";
import type { RankChange } from "../model/points.ts";
import { ORDER_POINTS, TRASH_POINT } from "../service/actions.ts";
import { useStoryPoints } from "../service/useStory.ts";

import { pointsMessages } from "./messages.ts";
import { addMoves, pendingMoves, settleMoves, withMoves } from "./moves.ts";
import type { Moves } from "./moves.ts";
import { useCurrentList, useListAction } from "./useListAction.ts";
import { useNewMoments } from "./useNewMoments.ts";
import type { NewMoments } from "./useNewMoments.ts";

/** How long a deleted moment can be brought back in its place, in milliseconds. */
export const UNDO_MS = 12_000;

/** A moment the person deleted, until the server has put it into the trash. */
export interface Removal {
  /** The moment as it was when the person deleted it. */
  readonly moment: ModuleDocumentView<PointJson>;
  /** `asked` until it is known what uses it, `counting` while it can be brought back, then `gone`. */
  readonly phase: "asked" | "counting" | "gone";
}

/** The moments and what the person can do with them. */
export interface Moments {
  /** `loading` until every moment was read once. */
  readonly status: "loading" | "ready";
  /** Whether every moment could be read. */
  readonly complete: boolean;
  /** Reads what failed again. */
  readonly retry: () => void;
  /** The moments in order, each where the person put it, without those in the trash. */
  readonly points: readonly ModuleDocumentView<PointJson>[];
  /** The moments that are on their way. */
  readonly writing: NewMoments;
  /** The deleted moments by document id. */
  readonly removals: ReadonlyMap<string, Removal>;
  /** Puts a moment at another place of the list, counted from zero without the moment itself. */
  readonly move: (id: string, index: number) => void;
  /** Asks what uses a moment, to delete it then. */
  readonly remove: (moment: ModuleDocumentView<PointJson>) => void;
  /** Starts the time in which a moment can be brought back. */
  readonly beginRemoval: (id: string) => void;
  /** Stops that time while the person is at the message, and starts it again. */
  readonly holdRemoval: (id: string, held: boolean) => void;
  /** Brings a moment back. */
  readonly keep: (id: string) => void;
}

/**
 * Reads the moments and changes their list.
 *
 * @remarks
 * Nothing the person did is decided by what this screen shows: a move and a deletion go to the server, and where it
 * refuses, the list goes back to what the server has and a message says why. A deletion is sent only after the time
 * to undo it, or when the person leaves the story; closing the whole page in that time leaves the moment as it was.
 *
 * @returns the moments
 */
export function useMoments(): Moments {
  const t = pointsMessages.useT();
  const toast = useToast();
  const clock = useHostClock();
  const describe = useDescribeError();
  const { points: stored, status: reading, complete: readAll, retry } = useStoryPoints();
  const order = useListAction(ORDER_POINTS);
  const trash = useListAction(TRASH_POINT);
  useCurrentList();
  const [made, setMade] = useState<Moves>(() => new Map());
  const [removals, setRemovals] = useState<ReadonlyMap<string, Removal>>(() => new Map());

  // Each new moment is read when it appears. The list stays meanwhile, with the field the person writes in.
  const [known, setKnown] = useState<{ readonly complete: boolean } | null>(null);
  if (reading === "ready" && known?.complete !== readAll) setKnown({ complete: readAll });
  const status = known === null ? reading : "ready";
  const complete = reading === "ready" ? readAll : known?.complete ?? false;

  const moves = useMemo(() => pendingMoves(made, stored), [made, stored]);
  if (moves !== made) setMade(moves);
  const trashed = useMemo(() => [...removals].filter(([id, removal]) => removal.phase === "gone" && !stored.some((point) => point.id === id)), [removals, stored]);
  if (trashed.length > 0) setRemovals(new Map([...removals].filter((entry) => !trashed.some(([id]) => id === entry[0]))));

  const points = useMemo(() => orderPoints(withMoves(stored, moves)).filter((point) => removals.get(point.id)?.phase !== "gone"), [stored, moves, removals]);
  const writing = useNewMoments(points);

  const latest = useRef({ stored, points, removals });
  useEffect(() => {
    latest.current = { stored, points, removals };
  });

  const sending = useRef<Promise<void>>(Promise.resolve());
  const move = useCallback((id: string, index: number): void => {
    const changes: readonly RankChange[] = movePoint(latest.current.points, id, index);
    if (changes.length === 0) return;
    setMade((current) => addMoves(current, latest.current.stored, changes));
    // One after the other: two moves of one moment must arrive in the order the person made them.
    sending.current = sending.current.then(async () => {
      try {
        await order({ places: changes });
        setMade((current) => settleMoves(current, changes, true));
      } catch (error) {
        setMade((current) => settleMoves(current, changes, false));
        toast({ kind: "error", message: t("move.failed", { reason: describe(error) }) });
      }
    });
  }, [order, toast, t, describe]);
  const moving = [...moves.values()].some((entry) => !entry.settled);
  useDraft("moves", moving ? { flush: () => sending.current } : null);

  const timers = useRef(new Map<string, () => void>());
  const settle = useCallback((id: string): void => {
    timers.current.get(id)?.();
    timers.current.delete(id);
    const removal = latest.current.removals.get(id);
    if (removal?.phase !== "counting") return;
    setRemovals((current) => new Map(current).set(id, { ...removal, phase: "gone" }));
    void trash({ id, version: removal.moment.version }).catch((error: unknown) => {
      setRemovals((current) => new Map([...current].filter(([key]) => key !== id)));
      toast({ kind: "error", message: t("remove.failed", { title: removal.moment.content.title, reason: describe(error) }) });
    });
  }, [trash, toast, t, describe]);

  const holdRemoval = useCallback((id: string, held: boolean): void => {
    timers.current.get(id)?.();
    timers.current.delete(id);
    if (!held) timers.current.set(id, clock.schedule(() => settle(id), UNDO_MS));
  }, [clock, settle]);
  const beginRemoval = useCallback((id: string): void => {
    setRemovals((current) => {
      const removal = current.get(id);
      return removal?.phase === "asked" ? new Map(current).set(id, { ...removal, phase: "counting" }) : current;
    });
    if (!timers.current.has(id)) holdRemoval(id, false);
  }, [holdRemoval]);
  const remove = useCallback((moment: ModuleDocumentView<PointJson>): void => {
    setRemovals((current) => (current.has(moment.id) ? current : new Map(current).set(moment.id, { moment, phase: "asked" })));
  }, []);
  const keep = useCallback((id: string): void => {
    timers.current.get(id)?.();
    timers.current.delete(id);
    setRemovals((current) => new Map([...current].filter(([key, removal]) => key !== id || removal.phase === "gone")));
  }, []);

  const here = useRef(true);
  useEffect(() => {
    here.current = true;
    return () => {
      here.current = false;
      // In development React takes a view away and brings it back at once; that is no leaving.
      queueMicrotask(() => {
        if (here.current) return;
        for (const [id, removal] of latest.current.removals) if (removal.phase === "counting") settle(id);
      });
    };
  }, [settle]);

  return useMemo(
    () => ({ status, complete, retry, points, writing, removals, move, remove, beginRemoval, holdRemoval, keep }),
    [status, complete, retry, points, writing, removals, move, remove, beginRemoval, holdRemoval, keep],
  );
}
