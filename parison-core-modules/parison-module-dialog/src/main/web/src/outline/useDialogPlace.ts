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
 * The conversation's place for those who look at it: its rows, its names and its tools, the same for the editor and
 * for a reader.
 *
 * @packageDocumentation
 */

import { useEditorContext } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { useCallback, useMemo, useRef } from "react";
import type { RefObject } from "react";

import type { DialogContent } from "../script/document.ts";
import { useColleagues } from "./here/colleagues.ts";
import { Here } from "./here/here.ts";
import { Notices } from "./here/notices.ts";
import { MOST_FOLDED, useDialogViewState } from "./here/view.ts";
import { outlineOf } from "./rows.ts";
import type { Outline } from "./rows.ts";
import type { DialogPlace, DialogTools } from "./tools.ts";
import type { TellingOptions } from "./tree/telling.ts";
import { useKinds, useTelling } from "./useTelling.ts";
import { useTools } from "./useTools.ts";
import type { Happened } from "./useTools.ts";
import { useToldWays } from "./useToldWays.ts";
import { waysThrough, withToldWays } from "./ways.ts";

/** What {@link useDialogPlace} gives. */
export interface DialogPlaceParts {
  /** What people call the conversation. */
  readonly name: string;
  /** The remembered way of looking at the conversation, and a way to change it. */
  readonly view: ReturnType<typeof useDialogViewState>[0];
  /** Changes the remembered way of looking. */
  readonly setView: ReturnType<typeof useDialogViewState>[1];
  /** Where the person is. */
  readonly here: Here;
  /** What was done to the conversation that people are told. */
  readonly notices: Notices;
  /** The colleagues who have the conversation open. */
  readonly colleagues: ReturnType<typeof useColleagues>;
  /** The rows. */
  readonly outline: Outline;
  /** How the rows are told. */
  readonly telling: TellingOptions;
  /** What can be done. */
  readonly tools: DialogTools;
  /** The place views are given. */
  readonly place: DialogPlace;
  /** The conversation the tools last knew. */
  readonly known: RefObject<DialogContent>;
  /** What the tools did last. */
  readonly happened: RefObject<Happened | null>;
}

/**
 * Builds the place of a conversation from its document.
 *
 * @param document - the conversation's document, to read or to change
 * @returns the place and what it is made of
 */
export function useDialogPlace(document: DocumentHandle<DialogContent>): DialogPlaceParts {
  const { name } = useEditorContext().document;
  const { content: dialog, canEdit } = document;
  const [view, setView] = useDialogViewState();
  const { here, notices } = useMemo(() => ({ here: new Here(), notices: new Notices() }), []);
  const colleagues = useColleagues(here);
  const plainKinds = useKinds();
  const told = useToldWays(dialog, plainKinds.of);
  const kinds = useMemo(() => ({ ...plainKinds, of: withToldWays(plainKinds.of, told) }), [plainKinds, told]);
  const ways = useMemo(() => waysThrough(kinds.of), [kinds]);
  const { folded: foldedList } = view;
  const folded = useMemo(() => new Set(foldedList), [foldedList]);
  const outline = useMemo(() => outlineOf(dialog.nodes, { folded, ways }), [dialog.nodes, folded, ways]);
  const telling = useTelling({ dialog, numbers: outline.numbers, kinds, folded, colleagues });
  const known = useRef(dialog);
  const happened = useRef<Happened | null>(null);
  const setFolded = useCallback((next: readonly string[]) => setView({ folded: next.slice(-MOST_FOLDED) }), [setView]);
  const tools = useTools({ document, name, here, colleagues, ways, folded: view.folded, setFolded, known, happened });
  const { nameOf, partName } = telling;
  const place: DialogPlace = useMemo(
    () => ({ name, dialog, outline, canEdit, tools, kindOf: kinds.of, kinds: kinds.list, kindsAre: kinds.are, ways, nameOf, partName, colleagues }),
    [name, dialog, outline, canEdit, tools, kinds, ways, nameOf, partName, colleagues],
  );
  return { name, view, setView, here, notices, colleagues, outline, telling, tools, place, known, happened };
}
