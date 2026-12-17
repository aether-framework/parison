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
 * The story of a project as it opens: the first questions, one at a time, and then what their answers add up to.
 *
 * @packageDocumentation
 */

import { conflictsAt, useDocument, useLanguage, useViewState } from "@parison/module-sdk";
import type { DocumentHandle, JsonPath } from "@parison/module-sdk";
import { cn } from "@parison/ui";
import { Check, Split } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { QUESTIONS, textIn } from "../catalog.ts";
import { isAnswered, openQuestions } from "../model/story.ts";
import { STORY_DOCUMENT, storyPlace } from "../service/documents.ts";
import { SavingStopped } from "../service/SavingStopped.tsx";

import { answerPath } from "./answerPath.ts";
import { startMessages } from "./messages.ts";
import { QuestionCard } from "./QuestionCard.tsx";
import { Recap } from "./Recap.tsx";
import "../module.css";

/** Where the person can go on after the first questions. */
export type NextPlace = "shape" | "cast";

/** The properties of {@link StoryView}. */
export interface StoryViewProps {
  /** Shows another place of the story; without it no way there is offered. */
  readonly onPlace?: (place: NextPlace) => void;
}

/** What the view remembers while it shows the answers and no question. */
const ANSWERS = "answers";

/**
 * Shows the story. An empty one opens on the first question; one that was begun, on its first open question; one with
 * every answer, or one the person may only read, on the answers.
 *
 * @param props - the properties
 * @returns the view
 */
export function StoryView({ onPlace }: StoryViewProps): ReactElement {
  const t = startMessages.useT();
  const story = useDocument(STORY_DOCUMENT);
  const [shown, setShown] = useViewState<string>("question", story.canEdit ? openQuestions(story.content, QUESTIONS)[0]?.id ?? ANSWERS : ANSWERS);
  const [arrived, setArrived] = useState(false);
  // The first letter of the first answer must not take the welcome away: everything below it would jump up.
  const [unanswered] = useState(() => !QUESTIONS.some((entry) => isAnswered(story.held, entry.id)));
  const index = QUESTIONS.findIndex((question) => question.id === shown);
  const question = QUESTIONS[index];
  /**
   * Shows another question, or the answers.
   *
   * @param next - the index of the question, one past the last for the answers
   */
  const go = (next: number): void => {
    setArrived(true);
    setShown(QUESTIONS[next]?.id ?? ANSWERS);
  };
  /**
   * Finds the way to a text that is too long.
   *
   * @param path - the place of the text
   * @returns what shows its question, `here` if it is on the screen, or `null` for a text that answers no question
   */
  const wayTo = (path: JsonPath): (() => void) | "here" | null => {
    const at = QUESTIONS.findIndex((entry) => JSON.stringify(answerPath(entry.id)) === JSON.stringify(path));
    return at === -1 ? null : at === index ? "here" : () => go(at);
  };
  return (
    <div className="h-full min-h-0 overflow-auto">
      <div className={cn("mx-auto flex w-full max-w-[68ch] flex-col gap-8 px-5 py-8 sm:px-8", question === undefined ? null : "sm:pt-[12vh]")}>
        <SavingStopped document={story} told={t("start.stopped")} placeOf={storyPlace} wayTo={wayTo} />
        {question === undefined ? (
          <Recap story={story} arrived={arrived} onGo={go} {...(onPlace === undefined ? {} : { onPlace })} />
        ) : (
          <>
            <div className="flex flex-col gap-4">
              {unanswered && !arrived ? <p className="text-reading text-pretty text-foreground">{t("start.welcome")}</p> : null}
              <Steps story={story} index={index} onGo={go} />
            </div>
            <QuestionCard key={question.id} story={story} question={question} arrived={arrived} onGo={go} />
          </>
        )}
      </div>
    </div>
  );
}

/** The properties of {@link Steps}. */
interface StepsProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The index of the question on the screen. */
  readonly index: number;
  /** Shows a question by its index. */
  readonly onGo: (index: number) => void;
}

/**
 * Shows how far the person is, which questions have an answer, and the way to each of them.
 *
 * @param props - the properties
 * @returns the steps
 */
function Steps({ story, index, onGo }: StepsProps): ReactElement {
  const t = startMessages.useT();
  const language = useLanguage();
  return (
    <nav aria-label={t("start.steps")} className="flex items-center justify-between gap-3">
      <ol className="flex gap-1.5">
        {QUESTIONS.map((question, at) => {
          const waiting = conflictsAt(story.conflicts, answerPath(question.id)).length > 0;
          const answered = isAnswered(story.held, question.id);
          const state = t(waiting ? "start.stepWaiting" : answered ? "start.stepAnswered" : "start.stepOpen");
          return (
            <li key={question.id}>
              <button
                type="button"
                aria-label={`${t("start.step", { number: at + 1, question: textIn(question.question, language) })} (${state})`}
                aria-current={at === index ? "step" : undefined}
                onClick={() => onGo(at)}
                className={cn(
                  "text-caption figures grid size-7 cursor-pointer place-items-center rounded-full border text-foreground transition-colors hover:bg-muted focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring motion-reduce:transition-none",
                  at === index ? "border-2 border-primary font-medium" : "border-field-edge",
                )}
              >
                {waiting ? <Split aria-hidden className="size-3.5 text-state-outdated-text" /> : answered ? <Check aria-hidden className="size-3.5" /> : at + 1}
              </button>
            </li>
          );
        })}
      </ol>
      <p className="text-ui shrink-0 text-text-secondary">{t("start.progress", { number: index + 1, count: QUESTIONS.length })}</p>
    </nav>
  );
}
