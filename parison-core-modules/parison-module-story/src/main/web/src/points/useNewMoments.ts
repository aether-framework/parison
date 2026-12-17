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
 * Connects the views of a story with the queue of the moments the person wrote down in it.
 *
 * @packageDocumentation
 */

import { stableId, useAction, useDraft, useEditorContext, useHostClock, usePerson, useProjectWork } from "@parison/module-sdk";
import type { PersonAtWork } from "@parison/module-sdk";
import { useDescribeError } from "@parison/ui";
import { useCallback, useEffect, useMemo, useRef, useSyncExternalStore } from "react";

import type { StoryPoint } from "../model/points.ts";
import { CREATE_POINTS, ORDER_POINTS } from "../service/actions.ts";
import { keptTexts } from "../service/keptTexts.ts";

import { MomentQueue, PLACE } from "./momentQueue.ts";
import { writeDown } from "./newMoments.ts";
import type { Anchor, NewMoment } from "./keptMoments.ts";

/** The moments on their way, and what the person can do with them. */
export interface NewMoments {
  /** What the person is writing and has not written down yet. It stays also when the page is loaded again. */
  readonly text: string;
  /** Changes it. */
  readonly setText: (text: string) => void;
  /** The moment the next one goes after; `null` for the end of the list. */
  readonly after: Anchor | null;
  /** Changes where the next one goes. */
  readonly setAfter: (after: Anchor | null) => void;
  /** The moments the list does not have from the server yet. */
  readonly queue: readonly NewMoment[];
  /** Puts sentences into the list, the next ones after them. */
  readonly write: (sentences: readonly string[]) => void;
  /** Sends every moment again that did not get through. */
  readonly retry: () => void;
  /**
   * Puts the sentence of a moment that did not get through back into what the person is writing. One the story may have
   * nevertheless only goes back when `warned` says that the person knows it.
   */
  readonly takeBack: (id: string, warned: boolean) => void;
}

/** The digits of a random end; without `0`, which no rank ends in. */
const TAIL_DIGITS = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

/**
 * Makes the random end of a rank.
 *
 * @returns six digits
 */
function newTail(): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(6)), (byte) => TAIL_DIGITS.charAt(byte % TAIL_DIGITS.length)).join("");
}

/** The queues of a page by their person and their story. Who signs out and in again is another one. */
const QUEUES = new WeakMap<PersonAtWork, Map<string, MomentQueue>>();

/**
 * Returns the one queue of a person for a story. It stays when the view that asked for it is gone, waits
 * while the person has to sign in again, and ends when they leave.
 *
 * @param person - the person
 * @param place - the project and the story
 * @returns the queue
 */
function queueOf(person: PersonAtWork, place: string): MomentQueue {
  const queues = QUEUES.get(person) ?? new Map<string, MomentQueue>();
  QUEUES.set(person, queues);
  const there = queues.get(place);
  if (there !== undefined) return there;
  const queue = new MomentQueue(
    keptTexts(`newMoments/${place}/`, person.storage()),
    keptTexts(`newMoment/${place}/`, person.storage({ lifetime: "tab", waits: (key) => !key.endsWith(`/${PLACE}`) })),
  );
  queues.set(place, queue);
  person.subscribe(() => {
    if (person.presence() === "here") queue.resume();
    else if (person.presence() === "gone") queue.leave();
  });
  return queue;
}

/**
 * Shows the queue of new moments and lets the person write into it.
 *
 * @remarks
 * Every view of a story works on the same {@link MomentQueue}. Until the server has every moment, the document counts
 * as unsaved, also after the view is gone, so nobody closes it without being asked; and who closes it nevertheless
 * finds the sentences and the text in the field again.
 *
 * @param points - the moments as the server has them
 * @returns the queue
 */
export function useNewMoments(points: readonly StoryPoint[]): NewMoments {
  const { run: create } = useAction(CREATE_POINTS);
  const { run: order } = useAction(ORDER_POINTS);
  const { refresh } = useProjectWork();
  const describe = useDescribeError();
  const clock = useHostClock();
  const person = usePerson();
  const { project, document } = useEditorContext();
  const queue = queueOf(person, `${project.id}/${document.id}`);
  const listed = useSyncExternalStore(queue.subscribe, queue.list);
  const { text, after } = useSyncExternalStore(queue.subscribe, queue.typed);
  const coming = useMemo(() => {
    if (listed.length === 0) return listed;
    const there = new Set(points.map((point) => point.id));
    return listed.filter((entry) => !there.has(entry.id));
  }, [listed, points]);
  const latest = useRef(points);
  useEffect(() => {
    latest.current = points;
    queue.seen(points);
  }, [queue, points]);

  useEffect(() => {
    queue.connect({
      create: (moments) => create({ points: moments }),
      order: (places) => order({ places }),
      refresh,
      describe,
      later: (run, ms) => clock.schedule(run, ms),
    });
  }, [queue, create, order, refresh, describe, clock]);

  useEffect(() => {
    /** Sends what did not get through once the connection is back. */
    const online = (): void => {
      queue.retry();
    };
    /** Follows the person's other tabs; a page that was asleep has missed what they did. */
    const look = (): void => {
      queue.sync();
    };
    window.addEventListener("online", online);
    window.addEventListener("storage", look);
    window.addEventListener("pageshow", look);
    return () => {
      window.removeEventListener("online", online);
      window.removeEventListener("storage", look);
      window.removeEventListener("pageshow", look);
    };
  }, [queue]);

  const unsaved = listed.filter((entry) => entry.state !== "saved");
  useDraft("newMoments", unsaved.length === 0 ? null : { flush: () => queue.emptied(), text: unsaved.map((entry) => entry.title).join("\n") });

  // Every sentence counts as unsaved, also one that was never written down.
  useDraft("newMoment", text.trim() === "" ? null : { flush: () => false, text });

  const setText = useCallback((next: string): void => queue.type({ text: next }), [queue]);
  const setAfter = useCallback((next: Anchor | null): void => queue.type({ after: next }), [queue]);
  const retry = useCallback((): void => queue.retry(), [queue]);
  const takeBack = useCallback((id: string, warned: boolean): void => queue.takeBack(id, warned), [queue]);
  const write = useCallback((sentences: readonly string[]): void => {
    const written = writeDown(latest.current, queue.list(), sentences, { after: queue.typed().after, newId: stableId, newTail });
    queue.add(written.written);
    setAfter(written.after);
  }, [queue, setAfter]);

  return useMemo(() => ({ text, setText, after, setAfter, queue: coming, write, retry, takeBack }), [text, setText, after, setAfter, coming, write, retry, takeBack]);
}
