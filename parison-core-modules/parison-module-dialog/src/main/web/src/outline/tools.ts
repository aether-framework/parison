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
 * What the places of the conversation editor share: the one way to change the conversation, and where the person is.
 *
 * @packageDocumentation
 */

import { createContext, useContext } from "react";

import type { NodeKindJson } from "../api.ts";
import type { DialogEdit, Refusal, Spot } from "../edit/edit.ts";
import type { FreshParts } from "../edit/paste.ts";
import type { DialogContent, NodeJson } from "../script/document.ts";
import type { SpeakerName } from "../script/useSpeakers.ts";
import type { Addition } from "./fresh.ts";
import type { Colleague } from "./here/colleagues.ts";
import type { Here } from "./here/here.ts";
import type { Outline } from "./rows.ts";
import type { WaysThrough } from "./ways.ts";

/** What can be done with the conversation. The functions stay the same while the editor is open. */
export interface DialogTools {
  /** Where the person is. */
  readonly here: Here;
  /** Does an edit, and tells the person why not when it is refused; returns the reason, or `null` when it was done. */
  readonly edit: (wanted: DialogEdit) => Refusal | "locked" | null;
  /** Adds something at a spot, and goes there. */
  readonly add: (what: Addition, spot: Spot) => void;
  /** Pastes copied parts at a spot, and goes to the outermost one; returns whether they were pasted. */
  readonly paste: (fresh: FreshParts, spot: Spot) => boolean;
  /** Adds an answer behind another one, or as the last one, and goes there. */
  readonly addAnswer: (choice: string, after?: string) => void;
  /** Moves a part to a spot and says where it stands now. */
  readonly move: (id: string, spot: Spot, as?: "move" | "bringBack") => void;
  /** Moves a part or an answer one step and says where it stands now. */
  readonly step: (key: string, by: -1 | 1) => void;
  /**
   * Removes a part with what is in it, or keeps what is in it; asks first when a colleague is there, and with `sure`
   * also when parts go with it. A removal can always be undone from the message that follows it.
   */
  readonly remove: (id: string, inner: "too" | "stays", sure?: boolean) => void;
  /** Removes an answer with what is in it; asks first when a colleague is there, and with `sure` also when parts go with it. */
  readonly removeAnswer: (choice: string, answer: string, sure?: boolean) => void;
  /** Goes to the row of a key, also when it is hidden, and puts the keyboard there. */
  readonly go: (key: string) => void;
  /** Puts the keyboard back to the row the person is on, or into what is open below it. */
  readonly settle: () => void;
  /** Hides or shows what is inside a part. */
  readonly fold: (id: string, folded: boolean) => void;
}

/** What a place of the conversation editor is given. */
export interface DialogPlace {
  /** What people call the conversation. */
  readonly name: string;
  /** The conversation. */
  readonly dialog: DialogContent;
  /** Its rows. */
  readonly outline: Outline;
  /** Whether the person may change it. */
  readonly canEdit: boolean;
  /** What can be done. */
  readonly tools: DialogTools;
  /** Finds the kind of a part another module adds. */
  readonly kindOf: (node: NodeJson) => NodeKindJson | undefined;
  /** The kinds of parts other modules add. */
  readonly kinds: readonly NodeKindJson[];
  /** Whether those kinds are known. */
  readonly kindsAre: "ready" | "loading" | "failed";
  /** Finds the ways through a part. */
  readonly ways: WaysThrough;
  /** Names somebody by the id in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Names a part the way people call it. */
  readonly partName: (node: NodeJson) => string;
  /** The colleagues who have the conversation open. */
  readonly colleagues: readonly Colleague[];
}

/** The place everything in the outline stands in. */
export const PlaceContext = createContext<DialogPlace | null>(null);

/**
 * Returns the conversation something in the outline belongs to.
 *
 * @returns the conversation and what can be done with it
 * @throws Error outside the conversation editor
 */
export function usePlace(): DialogPlace {
  const place = useContext(PlaceContext);
  if (place === null) throw new Error("This belongs into the conversation editor");
  return place;
}
