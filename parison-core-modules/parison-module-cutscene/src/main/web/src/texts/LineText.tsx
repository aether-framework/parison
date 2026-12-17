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
 * The field for the words of a line or an answer.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet } from "@parison/module-sdk";
import { useLayoutEffect, useRef } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import type { LineTextProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { placeOf } from "./sceneTexts.ts";
import { useText } from "./useSceneTexts.tsx";

/**
 * Lets a person write the words, in the project's source language.
 *
 * @remarks
 * The field is Translation's: it keeps what is typed in the browser until the server has it, says where it stands,
 * asks when somebody else changed the same words, and puts the typing into the scene's undo order. Without
 * Translation it says that the words cannot be shown here. Where the person may only read, the words stand as text.
 *
 * @param props - the text
 * @returns the field
 */
export function LineText(props: LineTextProps): ReactElement {
  const t = messages.useT();
  const { texts, name, label, placeholder, autoFocus = false, onEnter, onEscape } = props;
  const text = useText(texts, name);
  const around = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    const place = around.current;
    if (!autoFocus || place === null) return undefined;
    // The field arrives once Translation's part is loaded, so the cursor waits for it.
    const take = (): boolean => {
      const field = place.querySelector("textarea");
      if (field === null) return false;
      field.focus();
      field.setSelectionRange(field.value.length, field.value.length);
      return true;
    };
    if (take()) return undefined;
    const watch = new MutationObserver(() => {
      if (take()) watch.disconnect();
    });
    watch.observe(place, { childList: true, subtree: true });
    return () => watch.disconnect();
  }, [autoFocus]);

  // Words not stored yet stay in Translation's field, which shows them read-only and offers to copy them.
  if (!props.canEdit && text.state !== "sending" && text.state !== "waiting") {
    const words = "text" in text ? text.text : "";
    return (
      <p className="text-ui max-w-prose min-w-0 flex-1 wrap-anywhere whitespace-pre-wrap text-text-secondary">
        {text.state === "elsewhere" ? t("texts.elsewhere") : text.state === "loading" ? t("texts.loading") : words === "" ? placeholder : words}
      </p>
    );
  }
  const onKeyDown = (event: KeyboardEvent): void => {
    // During Japanese input Enter and Escape belong to the input method.
    if (event.nativeEvent.isComposing || event.keyCode === 229 || !(event.target instanceof HTMLTextAreaElement)) return;
    if (event.key === "Enter" && !event.shiftKey && onEnter !== undefined) {
      event.preventDefault();
      onEnter();
    } else if (event.key === "Escape" && onEscape !== undefined) {
      event.preventDefault();
      event.stopPropagation();
      onEscape();
    }
  };
  return (
    // The keys are the field's own; the frame around it only hears what the field lets through.
    <div ref={around} className="min-w-0 flex-1" onKeyDown={onKeyDown}>
      <ProvidedOutlet
        slot="core.translation/owned-field@1"
        props={{ slot: name, place: placeOf(name), label, hideLabel: true, ...(placeholder === undefined ? {} : { placeholder }) }}
        absent={<p className="text-ui max-w-prose text-text-secondary">{t("texts.elsewhere")}</p>}
        fallback={<p className="text-ui max-w-prose text-text-secondary">{t("texts.elsewhere")}</p>}
      />
    </div>
  );
}
