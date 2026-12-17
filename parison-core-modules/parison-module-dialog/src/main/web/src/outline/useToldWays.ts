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
 * Asks the server which ways the parts of other modules have that only their own data decides.
 *
 * @packageDocumentation
 */

import { useAction } from "@parison/module-sdk";
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import type { NodeKindJson } from "../api.ts";
import { waysOf } from "../edit/place.ts";
import type { ToldNode } from "../play/wire.ts";
import { WAYS } from "../play/wire.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";

/** How long the parts must stay as they are before the server is asked, in milliseconds. */
const ASK_MS = 300;

/** No answer. */
const NONE: ReadonlyMap<string, ToldNode> = new Map();

/**
 * Marks the parts whose ways only their own data decides, with what they hold now.
 *
 * @param nodes - the parts of the conversation
 * @param kindOf - finds the kind of a part another module adds
 * @returns the data of each such part as words, by its id
 */
function marksOf(nodes: readonly NodeJson[], kindOf: (node: NodeJson) => NodeKindJson | undefined): ReadonlyMap<string, string> {
  const marks = new Map<string, string>();
  for (const node of nodes) {
    if (waysOf(node) !== null) continue;
    const kind = kindOf(node);
    // Where it stands and its name change nothing about its ways.
    if (kind?.container === true && kind.outcomes === undefined) marks.set(node.id, JSON.stringify({ ...node, in: undefined, name: undefined }));
  }
  return marks;
}

/**
 * Returns what the server read of the ways of the parts whose own data decides them, for the parts as they stand now.
 *
 * @remarks
 * The server is asked once the parts stayed the same for a moment, with the conversation as it is on the screen. An
 * answer counts only for a part that still holds what it held when it was asked; a failed answer counts as none, so
 * the part shows the ways in use and says that it may have more. Nothing is asked while no part needs it.
 *
 * @param dialog - the conversation as it is on the screen
 * @param kindOf - finds the kind of a part another module adds
 * @returns the server's answer by the ids of the parts it still fits
 */
export function useToldWays(dialog: DialogContent, kindOf: (node: NodeJson) => NodeKindJson | undefined): ReadonlyMap<string, ToldNode> {
  const { run } = useAction(WAYS);
  const marks = useMemo(() => marksOf(dialog.nodes, kindOf), [dialog.nodes, kindOf]);
  const asked = JSON.stringify([...marks]);
  const [answer, setAnswer] = useState<{ readonly marks: ReadonlyMap<string, string>; readonly nodes: Readonly<Record<string, ToldNode>> } | null>(null);
  const now = useRef({ dialog, kindOf });
  useLayoutEffect(() => {
    now.current = { dialog, kindOf };
  });
  useEffect(() => {
    if (asked === "[]") return undefined;
    let live = true;
    const timer = setTimeout(() => {
      const sent = now.current;
      run({ content: sent.dialog }).then(
        (told) => {
          if (live) setAnswer({ marks: marksOf(sent.dialog.nodes, sent.kindOf), nodes: told.nodes });
        },
        () => undefined,
      );
    }, ASK_MS);
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [asked, run]);
  return useMemo(() => {
    if (answer === null) return NONE;
    const fitting = new Map<string, ToldNode>();
    for (const [id, mark] of marks) {
      const told = answer.nodes[id];
      if (told !== undefined && answer.marks.get(id) === mark) fitting.set(id, told);
    }
    return fitting;
  }, [answer, marks]);
}
