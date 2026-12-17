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
 * The place where the words of a line or an answer are read and written.
 *
 * @packageDocumentation
 */

import { createContext } from "react";
import type { ComponentType } from "react";

import type { LineTextProps } from "../script/LineText.tsx";
import { LineText } from "../script/LineText.tsx";

/** What the words of a line or an answer are given. */
export interface WordsProps extends LineTextProps {
  /** Called when the words are done and the next line is wanted. */
  readonly onNext: () => void;
  /** Called when the person leaves the words; the keyboard goes back to the row. */
  readonly onLeave: () => void;
  /** Called when the words name their speaker, as in "Mira: Hello". */
  readonly onSpeaker: (member: string) => void;
}

/** Shows the words and lets a person write them. */
export interface Words {
  /** Draws the words of one line or answer, as text or as a field. */
  readonly Text: ComponentType<WordsProps>;
  /**
   * Puts the cursor into the words.
   *
   * @param slot - the name of the text, as {@link LineTextProps.slot}
   * @returns whether they can be written; `false` leaves the keyboard on the row
   */
  readonly begin: (slot: string) => boolean;
}

/** The words as they are shown as long as nothing provides a way to write them. */
const ONLY_NAMES: Words = { Text: LineText, begin: () => false };

/** The words of the conversation that is open. */
export const WordsContext = createContext<Words>(ONLY_NAMES);
