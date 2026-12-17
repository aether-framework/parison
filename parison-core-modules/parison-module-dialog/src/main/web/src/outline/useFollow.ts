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
 * What happens after the conversation changed: the person keeps a row to be on, hears what was done, and is told what
 * a colleague took away.
 *
 * @packageDocumentation
 */

import { useHistorySource } from "@parison/module-sdk";
import type { DocumentHistory } from "@parison/module-sdk";
import { useLayoutEffect, useMemo, useReducer, useRef } from "react";
import type { RefObject } from "react";

import type { DialogContent } from "../script/document.ts";
import type { Here } from "./here/here.ts";
import type { Notices } from "./here/notices.ts";
import type { Outline, Row } from "./rows.ts";
import { tellingOf } from "./tree/telling.ts";
import type { TellingOptions } from "./tree/telling.ts";
import type { Happened } from "./useTools.ts";

/** What {@link useFollow} needs. */
export interface FollowOptions {
  /** The conversation. */
  readonly dialog: DialogContent;
  /** Its rows. */
  readonly outline: Outline;
  /** The strings and the names. */
  readonly telling: TellingOptions;
  /** Where the person is. */
  readonly here: Here;
  /** What colleagues took away. */
  readonly notices: Notices;
  /** The conversation as the person knows it. */
  readonly knownRef: RefObject<DialogContent>;
  /** What the person did and is not told yet. */
  readonly happenedRef: RefObject<Happened | null>;
  /** The undo history. */
  readonly history: DocumentHistory;
}

/**
 * Says in a sentence what was done.
 *
 * @param happened - what was done
 * @param row - the row it is about
 * @param telling - the strings and the names
 * @returns the sentence
 */
function sentence(happened: Happened, row: Row, telling: TellingOptions): string {
  const { t } = telling;
  const { speaker, main } = tellingOf(row, telling);
  const what = speaker === undefined ? main : `${speaker}, ${main}`;
  if (happened.is !== "moved") return t(`edit.said.${happened.is}`, { what });
  return t("edit.said.moved", { what, position: row.position, size: row.size, level: row.level });
}

/**
 * Says a sentence in the region {@link useFollow} hands out, for news that does not come from a step in the outline.
 *
 * @param region - the region
 * @param sentence - what to say
 */
export function say(region: RefObject<HTMLDivElement | null>, sentence: string): void {
  if (region.current !== null) region.current.textContent = sentence;
}

/**
 * Follows the conversation.
 *
 * @param options - the conversation and where the person is
 * @returns where the sentences are said: an element a screen reader listens to
 */
export function useFollow({ dialog, outline, telling, here, notices, knownRef, happenedRef, history }: FollowOptions): RefObject<HTMLDivElement | null> {
  const said = useRef<HTMLDivElement>(null);
  const own = useRef(false);
  // Drawing again ends the step also where it changed nothing that is drawn.
  const [turn, draw] = useReducer((before: number) => before + 1, 0);
  const { undo, redo } = history;
  const told = useMemo(() => {
    const through = (step: () => void) => (): void => {
      own.current = true;
      draw();
      step();
    };
    return { undo: through(undo), redo: through(redo) };
  }, [undo, redo]);
  useHistorySource({ canUndo: history.canUndo, canRedo: history.canRedo, undoLabel: history.undoLabel ?? null, redoLabel: history.redoLabel ?? null, ...told });

  const before = useRef<readonly Row[]>([]);
  useLayoutEffect(() => {
    // What the person took back themselves is no news to them.
    notices.follow(own.current ? dialog.nodes : knownRef.current.nodes, dialog.nodes, here.state().at);
    knownRef.current = dialog;
    own.current = false;
  }, [dialog, turn, here, knownRef, notices]);
  useLayoutEffect(() => {
    const rows = [...outline.rows, ...outline.loose];
    const { at } = here.state();
    here.follow(before.current, rows);
    // The keyboard fell out of the page with the row that held it.
    if (at !== here.state().at && document.activeElement === document.body) here.settle();
    before.current = rows;
  }, [outline, here]);
  useLayoutEffect(() => {
    const done = happenedRef.current;
    if (done === null || said.current === null) return;
    const key = done.key ?? here.state().at;
    const row = [...outline.rows, ...outline.loose].find((each) => each.key === key);
    if (row === undefined) return;
    happenedRef.current = null;
    said.current.textContent = sentence(done, row, telling);
  }, [outline, telling, happenedRef, here]);
  return said;
}
