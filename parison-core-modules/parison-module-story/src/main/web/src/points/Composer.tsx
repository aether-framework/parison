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
 * The field in which the person writes down one moment after the other.
 *
 * @packageDocumentation
 */

import { Button, StateIcon, Textarea } from "@parison/ui";
import { CornerDownLeft, X } from "lucide-react";
import { useId, useRef, useState } from "react";
import type { ReactElement, RefObject } from "react";

import { TEXT_LIMIT } from "../model/limits.ts";

import { pointsMessages } from "./messages.ts";
import { sentencesOf } from "./newMoments.ts";
import type { NewMoments } from "./useNewMoments.ts";

/** The properties of {@link Composer}. */
export interface ComposerProps {
  /** Where the sentences go. */
  readonly writing: NewMoments;
  /** Whether there is no moment yet, so that the question is the whole screen. */
  readonly first: boolean;
  /** Gets the field, to put the keyboard into it. */
  readonly field: RefObject<HTMLTextAreaElement | null>;
  /** Whether the person may write moments; if not, the field only keeps the text so that it can be copied. */
  readonly canEdit: boolean;
}

/**
 * Asks what happens, and writes each answer down with Enter. The keyboard stays in the field for the next one.
 *
 * @param props - the properties
 * @returns the question with its field
 */
export function Composer({ writing, first, field, canEdit }: ComposerProps): ReactElement {
  const t = pointsMessages.useT();
  const id = useId();
  const [tooLong, setTooLong] = useState(false);
  const composing = useRef(false);
  const { text, setText, after, setAfter, write } = writing;
  const blank = text.trim() === "";
  /** Writes down what is in the field. */
  const submit = (): void => {
    if (!canEdit) return;
    const sentences = sentencesOf(text);
    if (sentences.length === 0) return;
    if (sentences.some((sentence) => sentence.length > TEXT_LIMIT)) {
      setTooLong(true);
      return;
    }
    // Kept first, so that a page that dies in between has the sentences once too often rather than nowhere.
    write(sentences);
    setText("");
    field.current?.focus();
  };
  const question = first ? t("write.first") : after === null ? t("write.label") : t("write.after", { title: after.title });
  return (
    <div className="mx-auto flex w-full max-w-[68ch] flex-col gap-2">
      {first ? (
        <div className="flex flex-col gap-2 pb-2">
          <h1 id={`${id}-label`} className="text-title text-balance text-foreground">{question}</h1>
          <p id={`${id}-hint`} className="text-reading text-pretty text-text-secondary">{t("write.firstHint")}</p>
        </div>
      ) : (
        <div className="flex items-center justify-between gap-2">
          <p id={`${id}-label`} className="text-ui line-clamp-2 font-medium wrap-anywhere text-foreground">{question}</p>
          {after === null ? null : (
            <Button variant="tertiary" size="sm" onClick={() => { setAfter(null); field.current?.focus(); }}>
              <X aria-hidden />
              {t("write.end")}
            </Button>
          )}
        </div>
      )}
      <div className="flex items-end gap-2">
        <Textarea
          ref={field}
          rows={1}
          readOnly={!canEdit}
          value={text}
          aria-labelledby={`${id}-label`}
          aria-describedby={`${first ? `${id}-hint ` : ""}${id}-enter ${id}-status`}
          aria-invalid={tooLong ? true : undefined}
          placeholder={first ? t("write.placeholder") : undefined}
          className="text-reading max-h-40 min-h-11 flex-1 resize-none py-2.5"
          onChange={(event) => {
            setText(event.target.value);
            setTooLong(false);
          }}
          onCompositionStart={() => { composing.current = true; }}
          onCompositionEnd={() => { composing.current = false; }}
          onKeyDown={(event) => {
            // Enter that ends the writing of a Japanese word does not end the sentence.
            if (event.key !== "Enter" || event.shiftKey || composing.current || event.nativeEvent.isComposing) return;
            event.preventDefault();
            if (!event.repeat) submit();
          }}
        />
        <Button className="h-11 shrink-0" disabled={blank || !canEdit} onClick={submit} aria-label={t("write.add")}>
          <CornerDownLeft aria-hidden />
          <span className="max-sm:hidden">{t("write.add")}</span>
        </Button>
      </div>
      <div id={`${id}-status`} aria-live="polite" className="empty:hidden">
        {canEdit ? null : (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("write.mayNotWrite")}
          </p>
        )}
        {tooLong ? (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("write.tooLong")}
          </p>
        ) : null}
      </div>
      <p id={`${id}-enter`} className="text-ui text-text-secondary max-sm:sr-only">{t("write.enter")}</p>
    </div>
  );
}
