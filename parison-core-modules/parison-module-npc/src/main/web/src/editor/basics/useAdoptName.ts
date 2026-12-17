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
 * Gives a character without a display name the name its document was created with.
 *
 * A character made from the project explorer, or one whose name could not be written right after it was made, has a
 * document name but no text of its own. The editor shows the document name in its place already; this stores it as
 * the character's name, once, so the game sees the same name the person sees.
 *
 * @packageDocumentation
 */

import { useAction } from "@parison/module-sdk";
import { useEffect, useRef } from "react";

import { CHARACTER_TEXT } from "../profile/textStore.ts";

/** What decides whether the name is adopted. */
export interface AdoptNameInput {
  /** The document's id. */
  readonly id: string;
  /** The document's name in the project. */
  readonly documentName: string;
  /** Whether any document of the chain holds a name, its own or inherited. */
  readonly named: boolean;
  /** Whether every document of the chain was read; while an archetype is missing, nobody knows whether it has a name. */
  readonly chainKnown: boolean;
  /** Whether the person may change the document. */
  readonly canEdit: boolean;
  /** Whether the project has translations, where names live. */
  readonly translation: boolean;
  /** Whether the person typed a name in this page: one still on its way, or one stored whose link is not here yet. */
  readonly typing: boolean;
}

/**
 * Tells whether the document name should become the display name.
 *
 * @param input - the document and the person's situation
 * @returns `true` when the name is adopted
 */
export function adoptsName(input: AdoptNameInput): boolean {
  return input.canEdit && input.translation && input.chainKnown && !input.named && !input.typing && input.documentName.trim() !== "";
}

/**
 * Adopts the document name as the display name, at most once while the editor is open.
 *
 * @param input - the document and the person's situation
 */
export function useAdoptName(input: AdoptNameInput): void {
  const write = useAction(CHARACTER_TEXT);
  const tried = useRef(false);
  const adopt = adoptsName(input);
  useEffect(() => {
    if (!adopt || tried.current) return;
    tried.current = true;
    void write.run({ character: input.id, slot: "name", text: input.documentName.trim(), base: "" }).catch(() => undefined);
  }, [adopt, input.id, input.documentName, write]);
}
