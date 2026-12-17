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
 * The place of the words of a line or an answer.
 *
 * @packageDocumentation
 */

import { useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { useShownTexts } from "../texts/shown.ts";

/**
 * Listens to nothing, for the time Translation's keeper of texts is not there.
 *
 * @returns a function that stops listening, which has nothing to stop
 */
const NO_TEXTS = (): (() => void) => () => undefined;

/** The properties of {@link LineText}. */
export interface LineTextProps {
  /**
   * The name of the text in Translation, among the texts the conversation owns: `n.<node>` for a line and
   * `n.<node>.a.<answer>` for an answer.
   */
  readonly slot: string;
  /** What people call the line as long as its words are not there. */
  readonly name: string;
}

/**
 * Shows the words of a line or an answer.
 *
 * @remarks
 * The words belong to Translation, which keeps them in a row owned by the conversation's document and this slot, and
 * hands them out through its keeper of texts. Where the keeper is not there yet, or nobody has written the words,
 * this shows the name people can refer to the line by.
 *
 * @param props - the text and the name
 * @returns the text
 */
export function LineText(props: LineTextProps): ReactElement {
  const texts = useShownTexts();
  const words = useSyncExternalStore(texts?.subscribe ?? NO_TEXTS, () => texts?.read(props.slot)?.text ?? "");
  return words.trim() === "" ? (
    <span data-text-slot={props.slot} className="text-reading text-text-secondary">
      {props.name}
    </span>
  ) : (
    <span data-text-slot={props.slot} className="text-reading whitespace-pre-wrap text-foreground">
      {words}
    </span>
  );
}
