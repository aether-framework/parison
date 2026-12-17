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
 * The words of lines and answers as fields a person types in. The text lives in the project's translation table, and
 * Translation's fields keep what is typed in the browser until the server has it, so a closed tab, a lost connection
 * or a line somebody else deleted meanwhile never takes the words with it.
 *
 * @packageDocumentation
 */

import { actionRef, ProvidedOutlet, useAction } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import type { OwnedTexts, OwnedTextsSource, OwnedTextsStored, OwnedTextsWrite } from "@parison-api/core.translation";
import { useMemo, useState } from "react";
import type { KeyboardEvent, ReactElement, ReactNode } from "react";
import { messages } from "../messages.ts";
import { WordsContext } from "../outline/words.ts";
import type { Words, WordsProps } from "../outline/words.ts";
import type { DialogContent } from "../script/document.ts";
import { LineText } from "../script/LineText.tsx";
import { placeOf } from "./place.ts";
import { ShownTextsContext } from "./shown.ts";

/** Stores typed texts of a conversation; its answer is the server's proof that it has them. */
export const WRITE_TEXTS = actionRef<OwnedTextsWrite, OwnedTextsStored>("core.dialog.write_texts", 1);

/** How long a field that is still loading may take before the cursor stops waiting for it, in milliseconds. */
const LOADING_WAIT = 5000;

/**
 * Finds the element around the words of a text.
 *
 * @param slot - the name of the text
 * @returns the element, or `null` when its row is not drawn
 */
function wordsOf(slot: string): HTMLElement | null {
  return globalThis.document.querySelector<HTMLElement>(`[data-words="${CSS.escape(slot)}"]`);
}

/**
 * Puts the cursor into the field of a text, at its end; waits for a field that is still loading, as long as the row
 * keeps the keyboard.
 *
 * @param slot - the name of the text
 * @returns whether there is a field to type in
 */
function begin(slot: string): boolean {
  const around = wordsOf(slot);
  if (around === null || around.querySelector("[data-absent]") !== null) return false;
  const field = around.querySelector("textarea");
  if (field !== null) {
    field.focus();
    field.setSelectionRange(field.value.length, field.value.length);
    return true;
  }
  // Translation's field is still on its way: the row holds the keyboard until it is there. A person who moved on in
  // the meantime keeps the keyboard where they took it.
  const row = around.closest<HTMLElement>("[data-row]");
  row?.focus();
  const watch = new MutationObserver(() => {
    const arrived = around.querySelector("textarea");
    if (arrived === null) return;
    watch.disconnect();
    if (around.isConnected && row !== null && globalThis.document.activeElement === row) arrived.focus();
  });
  watch.observe(around, { childList: true, subtree: true });
  setTimeout(() => watch.disconnect(), LOADING_WAIT);
  return true;
}

/**
 * The field of one line or answer.
 *
 * @remarks
 * Enter finishes the words and adds what comes next, Shift+Enter breaks the line, and Escape gives the keyboard back to
 * the row. Undo and redo are the field's own, in one order with the conversation's changes.
 *
 * @param props - the text and what its keys do
 * @returns the field, or the name of the words while Translation cannot show one
 */
function TypedText({ slot, name, onNext, onLeave }: WordsProps): ReactElement {
  const t = messages.useT();
  const place = placeOf(slot);
  const plain = <LineText slot={slot} name={name} />;
  if (place === null) return plain;
  const keyDown = (event: KeyboardEvent<HTMLDivElement>): void => {
    if (event.defaultPrevented || event.nativeEvent.isComposing || event.altKey || event.ctrlKey || event.metaKey) return;
    if (event.key === "Enter" && !event.shiftKey) {
      event.preventDefault();
      onNext();
    } else if (event.key === "Escape") {
      event.preventDefault();
      onLeave();
    }
  };
  const label = place.length > 2 ? t("texts.answer") : t("texts.line");
  return (
    <div data-words={slot} onKeyDown={keyDown} className="min-w-0">
      <ProvidedOutlet
        slot="core.translation/owned-field@1"
        props={{ slot, place, label: name, placeholder: label, hideLabel: true }}
        absent={<span data-absent>{plain}</span>}
        loading={plain}
        fallback={plain}
      />
    </div>
  );
}

/** The words as fields; the same object for every conversation. */
const TYPED: Words = { Text: TypedText, begin };

/** The properties of {@link TypedTexts}. */
export interface TypedTextsProps {
  /** The conversation's document. */
  readonly document: DocumentHandle<DialogContent>;
  /** The outline whose lines get fields. */
  readonly children: ReactNode;
}

/**
 * Connects the outline with Translation: draws its keeper of typed texts once, above the lines, and gives every line
 * and answer a field, and hands the texts as the fields show them to the views beside the outline. A text that is
 * typed is stored in this conversation and nowhere else, also after the view moved on.
 *
 * @param props - the document and the outline
 * @returns the keeper and the outline
 */
export function TypedTexts({ document, children }: TypedTextsProps): ReactElement {
  const { run } = useAction(WRITE_TEXTS);
  const { canEdit, dirty, history, content, change } = document;
  const [shown, setShown] = useState<OwnedTexts | null>(null);
  const texts = useMemo<OwnedTextsSource>(
    () => ({
      document: {
        canEdit,
        dirty,
        history,
        content,
        change: (update, options) => change((current) => update(current) as DialogContent, options),
      },
      write: run,
    }),
    [canEdit, dirty, history, content, change, run],
  );
  return (
    <>
      <ProvidedOutlet slot="core.translation/owned-texts@1" props={{ texts, onTexts: setShown }} />
      <ShownTextsContext value={shown}>
        <WordsContext value={TYPED}>{children}</WordsContext>
      </ShownTextsContext>
    </>
  );
}
