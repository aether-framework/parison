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
 * Begins the arc of a character when the person asks for it, and says what became of that.
 *
 * @packageDocumentation
 */

import { openDocument, stableId } from "@parison/module-sdk";
import { useDescribeError } from "@parison/ui";
import { useCallback, useEffect, useRef, useState } from "react";

import type { StoryRoleKey } from "../api.ts";
import { fateOf } from "../points/requests.ts";
import { useListAction } from "../points/useListAction.ts";
import { BEGIN_ARC } from "../service/actions.ts";
import { useStoryArcs } from "../service/useStory.ts";

/** An arc the person asked for. */
export interface Beginning {
  /** The document id of the character. */
  readonly character: string;
  /** The character's name. */
  readonly name: string;
  /**
   * `running` until the server answers; `unseen` if there is one the person does not see; `unsure` if nobody knows
   * whether it was made; `failed` if it was not.
   */
  readonly state: "running" | "unseen" | "unsure" | "failed";
  /** Why it was not made. */
  readonly reason: string;
}

/** What begins arcs. */
export interface ArcBeginner {
  /** The last one the person asked for; `null` for none or after it opened. */
  readonly beginning: Beginning | null;
  /** Asks the server for the arc of a character and opens it. Does nothing while another one is being made. */
  readonly begin: (character: string, name: string, role: StoryRoleKey | null) => void;
}

/**
 * Reads the status of a failed request.
 *
 * @param error - why it failed
 * @returns whether the server has an arc of the character already that it did not show
 */
function isTaken(error: unknown): boolean {
  return typeof error === "object" && error !== null && "status" in error && error.status === 409;
}

/**
 * Begins arcs, one at a time. Asking again after a lost answer uses the same id, so it never makes a second one.
 *
 * @returns what begins them
 * @throws Error if called outside a view of the module
 */
export function useBeginArc(): ArcBeginner {
  const run = useListAction(BEGIN_ARC);
  const describe = useDescribeError();
  const { byCharacter, retry } = useStoryArcs();
  const [beginning, setBeginning] = useState<Beginning | null>(null);
  const ids = useRef(new Map<string, string>());
  const running = useRef(false);
  const here = useRef(true);
  useEffect(() => {
    here.current = true;
    return () => {
      here.current = false;
    };
  }, []);
  const waiting = beginning?.state === "unseen" ? beginning.character : null;
  const theirs = waiting === null ? undefined : byCharacter.get(waiting);
  useEffect(() => {
    // A refusal means somebody else was first; once the arcs are read again, theirs is there to go on in.
    if (theirs === undefined) return;
    ids.current.delete(waiting ?? "");
    if (here.current) openDocument(theirs.id);
  }, [theirs, waiting]);
  const begin = useCallback((character: string, name: string, role: StoryRoleKey | null): void => {
    if (running.current) return;
    running.current = true;
    const id = ids.current.get(character) ?? stableId();
    ids.current.set(character, id);
    setBeginning({ character, name, state: "running", reason: "" });
    run({ id, character, name, ...(role === null ? {} : { role }) }).then(
      (arc) => {
        // What it made may be deleted later, and its id makes nothing again.
        ids.current.delete(character);
        setBeginning(null);
        // Whoever went on to something else meanwhile stays there; the cast shows the arc when they come back.
        if (here.current) openDocument(arc.id);
      },
      (error: unknown) => {
        const fate = fateOf(error);
        const state = isTaken(error) ? "unseen" : fate === "unknown" || fate === "broken" ? "unsure" : "failed";
        if (state === "unseen") retry();
        setBeginning({ character, name, state, reason: describe(error) });
      },
    ).finally(() => {
      running.current = false;
    });
  }, [run, describe, retry]);
  // Once their arc is there, the refusal has been answered and there is nothing left to say.
  return { beginning: theirs === undefined ? beginning : null, begin };
}
