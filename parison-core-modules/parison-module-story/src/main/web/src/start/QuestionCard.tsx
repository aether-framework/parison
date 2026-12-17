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
 * One of the first questions with its answer field: the whole screen asks one thing.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, cn } from "@parison/ui";
import { useEffect, useId, useRef } from "react";
import type { ReactElement, RefObject } from "react";

import type { StoryJson } from "../api.ts";
import { ENDINGS, QUESTIONS, textIn } from "../catalog.ts";
import type { StarterQuestion } from "../catalog.ts";
import { messages } from "../messages.ts";
import { answerOf, isAnswered, setAnswer } from "../model/story.ts";
import { OtherVersion } from "../service/OtherVersion.tsx";
import { TextPlace } from "../service/TextPlace.tsx";

import { answerPath } from "./answerPath.ts";
import { CharacterPick } from "./CharacterPick.tsx";
import { startMessages } from "./messages.ts";

/** The properties of {@link QuestionCard}. */
export interface QuestionCardProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The question. */
  readonly question: StarterQuestion;
  /** Whether the person came here from another question, so that the keyboard goes into the answer. */
  readonly arrived: boolean;
  /** Shows another question by its index; one past the last shows the answers. */
  readonly onGo: (index: number) => void;
}

/**
 * Shows a question, what makes it easy to answer, the answer and the way on.
 *
 * @param props - the properties
 * @returns the question
 */
export function QuestionCard({ story, question, arrived, onGo }: QuestionCardProps): ReactElement {
  const t = startMessages.useT();
  const language = useLanguage();
  const id = useId();
  const field = useRef<HTMLTextAreaElement | null>(null);
  const choices = useRef<HTMLDivElement | null>(null);
  const index = QUESTIONS.indexOf(question);
  const answered = isAnswered(story.held, question.id);
  useEffect(() => {
    if (arrived) (field.current ?? choices.current?.querySelector<HTMLInputElement>("input:checked") ?? choices.current?.querySelector("input"))?.focus();
  }, [arrived]);
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-2">
        <h1 id={`${id}-question`} className="text-title text-balance text-foreground">
          {textIn(question.question, language)}
        </h1>
        <p id={`${id}-hint`} className="text-reading text-pretty text-text-secondary">
          {textIn(question.hint, language)}
        </p>
      </div>
      {question.kind === "ending" ? (
        <EndingChoice story={story} labelledBy={`${id}-question`} describedBy={`${id}-hint ${id}-example`} choices={choices} changeLabel={textIn(question.question, language)} />
      ) : (
        <TextPlace
          document={story}
          path={answerPath(question.id)}
          read={(content) => answerOf(content, question.id)}
          write={(content, text) => setAnswer(content, question.id, text)}
          labelledBy={`${id}-question`}
          describedBy={`${id}-hint ${id}-example`}
          changeLabel={textIn(question.question, language)}
          rows={4}
          field={field}
        />
      )}
      {question.kind === "character" ? <CharacterPick story={story} question={question.id} path={answerPath(question.id)} changeLabel={textIn(question.question, language)} /> : null}
      <p id={`${id}-example`} className="text-reading text-pretty text-text-secondary">
        <span className="font-medium text-foreground">{t("start.example")}</span>
        <br />
        {textIn(question.example, language)}
      </p>
      <div className="flex flex-wrap-reverse items-center justify-between gap-3">
        {index === 0 ? <span /> : (
          <Button variant="tertiary" onClick={() => onGo(index - 1)}>
            {t("start.back")}
          </Button>
        )}
        <Button variant={answered ? "primary" : "secondary"} onClick={() => onGo(index + 1)}>
          {!answered && story.canEdit ? t("start.later") : index === QUESTIONS.length - 1 ? t("start.last") : t("start.next")}
        </Button>
      </div>
    </div>
  );
}

/** The properties of {@link EndingChoice}. */
interface EndingChoiceProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The id of the question. */
  readonly labelledBy: string;
  /** The ids of the hint and the example. */
  readonly describedBy: string;
  /** What the change is called in the undo history. */
  readonly changeLabel: string;
  /** Gets the group, to put the keyboard into it. */
  readonly choices: RefObject<HTMLDivElement | null>;
}

/**
 * Lets the person choose how the game ends, or say that they do not know yet.
 *
 * @param props - the properties
 * @returns the choices
 */
function EndingChoice({ story, labelledBy, describedBy, changeLabel, choices }: EndingChoiceProps): ReactElement {
  const shared = messages.useT();
  const t = startMessages.useT();
  const language = useLanguage();
  const name = useId();
  const conflict = story.conflicts.find((entry) => entry.path.length === 1 && entry.path[0] === "ending");
  const chosen = story.held.ending;
  /**
   * Names an ending.
   *
   * @param ending - the ending's key
   * @returns the name
   */
  const nameOf = (ending: unknown): string => {
    const entry = ENDINGS.find((candidate) => candidate.id === ending);
    return entry === undefined ? t("recap.newerEnding") : textIn(entry.label, language);
  };
  const known = ENDINGS.some((ending) => ending.id === chosen);
  return (
    <div className="flex flex-col gap-2">
      <div ref={choices} role="radiogroup" aria-labelledby={labelledBy} aria-describedby={describedBy} className="flex flex-col gap-2">
        {ENDINGS.map((ending) => (
          <label
            key={ending.id}
            className={cn(
              "text-reading flex min-h-11 items-center gap-3 rounded-md border px-3 py-2 text-foreground has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ring",
              chosen === ending.id ? "border-primary bg-primary/8" : "border-field-edge",
              story.canEdit ? "cursor-pointer" : null,
            )}
          >
            <input
              type="radio"
              name={name}
              value={ending.id}
              checked={chosen === ending.id}
              disabled={!story.canEdit}
              className="size-4 shrink-0 accent-[var(--primary)] outline-none"
              onChange={() => {
                if (conflict === undefined) story.change((content) => setAnswer(content, "ending", ending.id), { label: changeLabel });
                else conflict.setMine(ending.id);
              }}
            />
            {textIn(ending.label, language)}
          </label>
        ))}
      </div>
      {known ? null : <p className="text-ui text-text-secondary">{t("recap.newerEnding")}</p>}
      <OtherVersion conflict={conflict} theirs={conflict === undefined ? "" : nameOf(conflict.theirs)} canEdit={story.canEdit} onDecided={() => choices.current?.querySelector<HTMLInputElement>("input:checked")?.focus()} />
      {story.canEdit ? null : <p className="text-ui text-text-secondary">{shared("field.readOnly")}</p>}
    </div>
  );
}
