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
 * Copies and pastes parts of the outline through the clipboard, with their texts and, within a project, their
 * translations.
 *
 * @packageDocumentation
 */

import type { ClipboardEvent } from "react";

import { CLIP_TYPE, readClip } from "../clip.ts";
import type { Row } from "../rows.ts";
import { usePlace } from "../tools.ts";
import { spotBelow } from "./RowMenu.tsx";
import { useClipActions, wordsOf } from "./useClipActions.ts";

/** What the tree does with the clipboard. */
export interface ClipHandlers {
  /** Copies the part the person is on. */
  readonly onCopy: (event: ClipboardEvent<HTMLElement>) => void;
  /** Pastes copied parts below the row the person is on. */
  readonly onPaste: (event: ClipboardEvent<HTMLElement>) => void;
}

/**
 * Returns the row an event on the tree is about; none inside a field or a panel, which copy and paste their own text.
 *
 * @param event - the event
 * @param rows - the rows
 * @returns the row; `undefined` when the event is not about one
 */
function rowOfEvent(event: ClipboardEvent<HTMLElement>, rows: readonly Row[]): Row | undefined {
  const { target } = event;
  if (!(target instanceof HTMLElement) || !event.currentTarget.contains(target)) return undefined;
  if (target.isContentEditable || target.closest("input, textarea, [data-panel]") !== null) return undefined;
  const key = target.dataset.row;
  return key === undefined ? undefined : rows.find((row) => row.key === key);
}

/**
 * Lets the person copy a part with the usual keys and paste it below another row, here or in another conversation.
 * The copy gets ids of its own each time; its lines and answers begin with the copied words and, within the project,
 * with the rows they came from, so their translations come along. A part holding words that cannot come along, such as
 * those of a part another module added, is neither copied nor pasted, and a message says why.
 *
 * @param rows - the rows of the tree
 * @returns the handlers for the tree
 */
export function useClip(rows: readonly Row[]): ClipHandlers {
  const place = usePlace();
  const { copy, paste } = useClipActions();
  return {
    onCopy: (event) => {
      const row = rowOfEvent(event, rows);
      if (row?.is !== "part" || row.lost === true) return;
      event.preventDefault();
      const clip = copy(row.node.id);
      if (clip === null) return;
      event.clipboardData.setData(CLIP_TYPE, JSON.stringify(clip));
      event.clipboardData.setData("text/plain", wordsOf(clip));
    },
    onPaste: (event) => {
      const row = rowOfEvent(event, rows);
      const clip = row === undefined ? null : readClip(event.clipboardData.getData(CLIP_TYPE));
      if (row === undefined || clip === null) return;
      event.preventDefault();
      paste(clip, spotBelow(place, row));
    },
  };
}
