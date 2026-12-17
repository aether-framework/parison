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
 * The question "Who says this?" for words typed without a name while nobody was picked to speak.
 *
 * @packageDocumentation
 */

import { Button } from "@parison/ui";
import { useEffect, useId, useRef } from "react";
import type { ReactElement } from "react";

import { messages } from "../messages.ts";
import type { SpeakerName } from "../scene/useSpeakers.ts";
import { NARRATOR } from "./speaker.ts";
import type { Speaker } from "./speaker.ts";

/** The properties of {@link WhoSays}. */
export interface WhoSaysProps {
  /** Who spoke last, offered first; the narrator always comes after them. */
  readonly speakers: readonly Speaker[];
  /** Names somebody in the cast. */
  readonly nameOf: (member: unknown) => SpeakerName;
  /** Called with the one the person picked. */
  readonly onPick: (speaker: Speaker) => void;
  /** Called when the person goes back to the words without picking. */
  readonly onCancel: () => void;
}

/**
 * Asks who says the words, with the last speakers and narration as answers. It takes the keyboard when it appears, and
 * Escape gives it back to the words, which stay as they are.
 *
 * @param props - who can be offered and what to do
 * @returns the question
 */
export function WhoSays({ speakers, nameOf, onPick, onCancel }: WhoSaysProps): ReactElement {
  const t = messages.useT();
  const question = useId();
  const first = useRef<HTMLButtonElement>(null);
  useEffect(() => first.current?.focus(), []);
  const answers = [...speakers, NARRATOR];
  return (
    <div
      role="group"
      aria-labelledby={question}
      className="flex flex-wrap items-center gap-x-2 gap-y-1"
      onKeyDown={(event) => {
        // An Enter held down from the words must not answer the question for the person.
        if (event.key === "Enter" && event.repeat) event.preventDefault();
        if (event.key !== "Escape") return;
        event.preventDefault();
        event.stopPropagation();
        onCancel();
      }}
    >
      <span id={question} className="text-ui font-medium text-foreground">
        {t("list.whoSays")}
      </span>
      {answers.map((speaker, index) => (
        <Button key={speaker.is === "member" ? speaker.id : speaker.is} ref={index === 0 ? first : undefined} variant={index === 0 ? "secondary" : "tertiary"} size="sm" onClick={() => onPick(speaker)}>
          {speaker.is === "member" ? nameOf(speaker.id).text : t("list.asNarration")}
        </Button>
      ))}
      <span className="text-caption basis-full text-text-secondary">{t("list.nameInFront")}</span>
    </div>
  );
}
