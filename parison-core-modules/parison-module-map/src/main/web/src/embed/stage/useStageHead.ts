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
 * Reads the head of the map an embedded stage shows, again whenever the map's version rises.
 *
 * @packageDocumentation
 */

import { useModuleParts, useProjectWork } from "@parison/module-sdk";
import { useEffect, useRef, useState } from "react";

import { MAP } from "../../documents.ts";
import { readHead } from "../../model/head.ts";
import type { MapHeadJson } from "../../model/head.ts";
import { RETRY_FIRST_MS, RETRY_MOST_MS } from "../partsLoader.ts";

/** One revision of a map as a stage shows it, the same object until another one is read. */
export interface StageRevision {
  /** The map's name. */
  readonly name: string;
  /** The map's head. */
  readonly head: MapHeadJson;
  /** The document's version the head was read at. */
  readonly version: number;
}

/** What is known of the map: nothing yet, that it is not there, that it could not be read, or its newest head. */
export type StageHead = "loading" | "missing" | "failed" | StageRevision;

/** The reads of one map's head. */
interface HeadReads {
  /** The map. */
  readonly map: string;
  /** How many reads were started. */
  asked: number;
  /** The newest read whose answer was taken; older answers are dropped. */
  taken: number;
  /** The pause before the next attempt after a failed read, in milliseconds. */
  pause: number;
}

/**
 * Reads a map's head and keeps it up to date.
 *
 * @remarks
 * A head that was read stays while it is read again and when that fails, as a picture a little old beats none; a failed
 * read is tried again after a pause. An answer is taken even when the map was saved again meanwhile, so a map saved
 * without a pause still shows its changes.
 *
 * @param mapId - the map
 * @returns what is known of it
 */
export function useStageHead(mapId: string): StageHead {
  const { read } = useModuleParts(MAP);
  const work = useProjectWork();
  const version = work.documents.find((summary) => summary.id === mapId)?.version ?? null;
  const [answer, setAnswer] = useState<{ readonly map: string; readonly head: Exclude<StageHead, "loading"> } | null>(null);
  const [attempt, setAttempt] = useState(0);
  const reads = useRef<HeadReads | null>(null);
  useEffect(() => {
    const own = reads.current?.map === mapId ? reads.current : { map: mapId, asked: 0, taken: 0, pause: RETRY_FIRST_MS };
    reads.current = own;
    const turn = ++own.asked;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let waiting = true;
    read(mapId, { keys: [], head: true }).then(
      (found) => {
        if (reads.current !== own || turn <= own.taken) {
          return;
        }
        own.taken = turn;
        own.pause = RETRY_FIRST_MS;
        const head = found === null ? null : readHead(found.head?.content);
        const next = found === null || head === null ? "missing" : { name: found.summary.name, head, version: found.summary.version };
        setAnswer((current) => (current?.map === mapId && sameRevision(current.head, next) ? current : { map: mapId, head: next }));
      },
      () => {
        if (reads.current !== own) {
          return;
        }
        setAnswer((current) => (current?.map === mapId && current.head !== "failed" ? current : { map: mapId, head: "failed" }));
        if (waiting) {
          timer = setTimeout(() => setAttempt((count) => count + 1), own.pause);
          own.pause = Math.min(own.pause * 2, RETRY_MOST_MS);
        }
      },
    );
    return () => {
      // A newer read, or none any more, takes the next attempt over.
      waiting = false;
      if (timer !== null) {
        clearTimeout(timer);
      }
    };
  }, [read, mapId, version, attempt]);
  useEffect(
    () => () => {
      reads.current = null;
    },
    [],
  );
  return answer === null || answer.map !== mapId ? "loading" : answer.head;
}

/**
 * Tells whether two answers say the same of the map.
 *
 * @param a - one answer
 * @param b - the other
 * @returns `true` when they are of the same version and name
 */
function sameRevision(a: StageHead, b: StageHead): boolean {
  return typeof a === "string" || typeof b === "string" ? a === b : a.version === b.version && a.name === b.name;
}
