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
 * Writes the stops the person moved on the map to the characters that hold them.
 *
 * @remarks
 * The map's tools run outside React and cannot open documents; the stop tool queues each move, and the writers here
 * make it in the character's document as one step of its history. A move waits, kept across reloads, until the
 * document took and saved it. One whose stop changed meanwhile, or that the person may not write, is dropped with a
 * message; nothing is ever written over. The background work of the page mounts the writers of a project, so they outlive
 * the map; the open map has them too for a page whose background work could not be loaded. Of all in a page one writes,
 * the background's where there is one; the writers of several tabs agree through the storage and the document's owner.
 *
 * @packageDocumentation
 */

import { useDraft, useModuleDocument, usePerson, useToast } from "@parison/module-sdk";
import type { DocumentHandle, SaveState } from "@parison/module-sdk";
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import type { CharacterJson } from "../editor/inherit/model/inheritance.ts";
import { CHARACTER_DOCUMENT } from "../schedule/data.ts";
import { perPerson, personalTexts } from "../service/keptTexts.ts";
import { useUnkeptToast } from "../service/unkept.ts";

import { mapMessages } from "./messages.ts";
import { StopMoves } from "./model/moves.ts";
import { applyMove, isMoved } from "./model/stops.ts";
import type { StopMove } from "./model/stops.ts";
import { store } from "./model/store.ts";

/** Finds the queue of a person in a project; the moves leave the map together with the person. */
const stopMovesOf = perPerson((person, project) => {
  const queue = new StopMoves(store, personalTexts(person, "stopMoves", project), project);
  person.subscribe(() => {
    if (person.presence() === "gone") queue.leave();
  });
  return queue;
});

/** How long a move waits for a document that cannot take it before the person hears of it, in milliseconds. */
const WAITING_LONG = 15_000;

/** The moves the person was told of that they wait, so that it is said once however often a writer is mounted. */
const told = new WeakSet<StopMove>();

/**
 * Returns the person's waiting moves in a project, made on first use with those an earlier page left.
 *
 * @param project - the project id
 * @returns the queue
 */
function useStopMoves(project: string): StopMoves {
  return stopMovesOf(usePerson(), project);
}

/** The properties of {@link StopMoveWriters}. */
export interface StopMoveWritersProps {
  /** The id of the project whose moves are written. */
  readonly project: string;
}

/** The properties of {@link Writers}. */
interface WritersProps extends StopMoveWritersProps {
  /** Whether these write before those of an open map. */
  readonly first: boolean;
}

/**
 * Takes the moves of the open map's tools into the project's queue, and keeps the page from closing unasked over one
 * the browser's storage did not take. Belongs into the open map alone: the tools of every project's maps fill one store.
 * While no background work writes the moves, since it could not be loaded, the map does.
 *
 * @param props - the project of the open map
 * @returns the writers, which show nothing
 */
export function StopMoveInbox({ project }: StopMoveWritersProps): ReactElement {
  const queue = useStopMoves(project);
  const subscribe = useCallback((listener: () => void) => queue.subscribe(listener), [queue]);
  useEffect(() => queue.follow(), [queue]);
  const atRisk = useSyncExternalStore(subscribe, () => queue.atRisk());
  useDraft("map:stopMoves", atRisk ? { flush: () => false } : null);
  return <Writers project={project} first={false} />;
}

/**
 * Writes every waiting move of a project, and says it when one is in this page alone.
 *
 * @param props - the project
 * @returns the writers, which show nothing
 */
export function StopMoveWriters({ project }: StopMoveWritersProps): ReactElement {
  return <Writers project={project} first />;
}

/**
 * Writes every waiting move of a project while it is this one's turn.
 *
 * @param props - the project, and whether these go first
 * @returns the writers, which show nothing
 */
function Writers({ project, first }: WritersProps): ReactElement {
  const queue = useStopMoves(project);
  const subscribe = useCallback((listener: () => void) => queue.subscribe(listener), [queue]);
  const [self] = useState<object>(() => ({}));
  useEffect(() => queue.claim(self, first), [queue, self, first]);
  const writes = useSyncExternalStore(subscribe, () => queue.writer() === self);
  const moves = useSyncExternalStore(subscribe, () => queue.list());
  const t = mapMessages.useT();
  // Outside the map nothing else keeps the page from closing over such a move.
  useUnkeptToast(useSyncExternalStore(subscribe, () => writes && queue.atRisk()), t("stops.unkept"), () => queue.warn());
  useEffect(() => {
    const sync = (): void => queue.sync();
    sync();
    // Another tab wrote or made a move; a page that comes back from the browser's history missed that.
    globalThis.addEventListener("storage", sync);
    globalThis.addEventListener("pageshow", sync);
    return () => {
      globalThis.removeEventListener("storage", sync);
      globalThis.removeEventListener("pageshow", sync);
    };
  }, [queue]);
  return (
    <>
      {writes
        ? moves.map((move) => <MoveWriter key={`${move.character}/${move.stop}/${move.map}#${move.object}`} queue={queue} move={move} project={project} />)
        : null}
    </>
  );
}

/** The properties of {@link MoveWriter}. */
interface MoveWriterProps {
  /** The queue the move waits in. */
  readonly queue: StopMoves;
  /** The move. */
  readonly move: StopMove;
  /** The id of the project of the character. */
  readonly project: string;
}

/**
 * Tells whether a document that took a move is done with it: it is saved, or the document itself keeps it and shows
 * the person why it is not.
 *
 * @param state - where saving stands
 * @returns `true` when the move need not wait any longer
 */
function isDone(state: SaveState): boolean {
  if (state.status === "failed") return !state.retryable;
  return state.status === "saved" || state.status === "review" || isFinal(state);
}

/**
 * Tells whether a document stays read-only, rather than only until a tab closes or the page reloads.
 *
 * @param state - where saving stands
 * @returns `true` when waiting does not help
 */
function isFinal(state: SaveState): boolean {
  return state.status === "readOnly" && (state.reason === "role" || state.reason === "gone");
}

/**
 * Writes one waiting move to its character's document, and lets it go once it is saved there.
 *
 * @remarks
 * The handle the move was made on still says "saved", for what was there before; only a later one of the same opening
 * tells whether the move was. A document that had to be opened again may have come back without the move, so it is
 * looked at afresh. Where the document is done without the move being stored, the person hears whose move it was: they
 * may be anywhere in the app by then.
 *
 * @param props - the queue, the move and the project
 * @returns nothing visible
 */
function MoveWriter({ queue, move, project }: MoveWriterProps): null {
  const opened = useModuleDocument(CHARACTER_DOCUMENT, move.character, project);
  const toast = useToast();
  const t = mapMessages.useT();
  const made = useRef<{ readonly move: StopMove; readonly on: unknown } | null>(null);
  useEffect(() => {
    if (opened.status !== "ready") made.current = null;
    if (opened.status === "loading") return undefined;
    const drop = (reason: string): void => {
      // Another tab wrote it meanwhile.
      if (!queue.list().includes(move)) return;
      queue.settle(move, false);
      toast({ kind: "error", message: move.name === undefined ? t("stops.failed", { reason }) : t("stops.dropped", { name: move.name, reason }) });
    };
    const isGone = (state: SaveState): boolean => state.status === "readOnly" && state.reason === "gone";
    const finish = (document: DocumentHandle<CharacterJson>, name: string): void => {
      if (!isDone(document.saveState) || !queue.list().includes(move)) return;
      if (isGone(document.saveState)) {
        drop(t("stops.gone"));
        return;
      }
      // A refused place goes back to what is stored and waits as a conflict, while the rest reads as saved.
      const stored = document.saveState.status === "saved" && (document.conflicts.length === 0 || isMoved(document.content, move));
      queue.settle(move, stored);
      if (stored) return;
      // The character may be closed, and opened again it offers the move but no longer says why it was refused.
      const reason = document.saveState.status === "failed" ? document.saveState.message : "";
      toast({ kind: "error", message: reason === "" ? t("stops.refused", { name }) : t("stops.refusedWhy", { name, reason }) });
    };
    const tell = (): void => {
      if (told.has(move)) return;
      told.add(move);
      toast({ kind: "info", message: t("stops.waiting") });
    };
    if (opened.status === "failed") {
      tell();
      const again = setTimeout(opened.retry, WAITING_LONG);
      globalThis.addEventListener("online", opened.retry);
      return () => {
        clearTimeout(again);
        globalThis.removeEventListener("online", opened.retry);
      };
    }
    if (opened.status !== "ready") {
      drop(t("stops.gone"));
      return undefined;
    }
    const { document } = opened;
    if (made.current?.move === move) {
      if (made.current.on !== document) finish(document, opened.name);
      return undefined;
    }
    if (!document.canEdit) {
      if (document.saveState.status !== "readOnly" || isFinal(document.saveState)) {
        drop(t(isGone(document.saveState) ? "stops.gone" : "stops.readOnly"));
        return undefined;
      }
      // Another tab has the document open and writes the move, or this page has to be reloaded first.
      const long = setTimeout(tell, WAITING_LONG);
      return () => clearTimeout(long);
    }
    // Another tab may have written the move a moment ago.
    queue.sync();
    if (!queue.list().includes(move)) return undefined;
    const outcome = document.change((content) => applyMove(content, move), { label: t("stops.label", { name: opened.name }) });
    if (outcome === "applied") {
      made.current = { move, on: document };
      void document.flush();
    } else if (outcome === "unchanged" && isMoved(document.content, move)) {
      // An earlier page made the move and closed before it heard that it was saved.
      made.current = { move, on: document };
      finish(document, opened.name);
    } else if (outcome !== "readOnly") {
      drop(t("stops.changed"));
    }
    return undefined;
  }, [opened, queue, move, toast, t]);
  return null;
}
