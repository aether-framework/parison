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
 * What the answers to the first questions add up to, with a way back to each question.
 *
 * @packageDocumentation
 */

import { conflictsAt, useLanguage } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import { useEffect, useRef } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { ENDINGS, QUESTIONS, textIn } from "../catalog.ts";
import { answerOf, isAnswered, openQuestions } from "../model/story.ts";

import { answerPath } from "./answerPath.ts";
import { startMessages } from "./messages.ts";
import type { NextPlace } from "./StoryView.tsx";

/** The properties of {@link Recap}. */
export interface RecapProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** Whether the person came here from a question, so that the keyboard goes to the heading. */
  readonly arrived: boolean;
  /** Shows a question by its index. */
  readonly onGo: (index: number) => void;
  /** Shows another place of the story; without it no way there is offered. */
  readonly onPlace?: (place: NextPlace) => void;
}

/**
 * Shows the answers and the questions that are still open.
 *
 * @param props - the properties
 * @returns the answers
 */
export function Recap({ story, arrived, onGo, onPlace }: RecapProps): ReactElement {
  const t = startMessages.useT();
  const language = useLanguage();
  const heading = useRef<HTMLHeadingElement | null>(null);
  const content = story.held;
  const open = openQuestions(content, QUESTIONS);
  const answered = QUESTIONS.filter((question) => isAnswered(content, question.id));
  const firstOpen = open[0];
  useEffect(() => {
    if (arrived) heading.current?.focus();
  }, [arrived]);
  /**
   * Reads an answer as people read it.
   *
   * @param question - the question's id
   * @returns the answer, an ending by its name
   */
  const shown = (question: string): string => {
    const answer = answerOf(content, question);
    if (question !== "ending") return answer;
    const ending = ENDINGS.find((entry) => entry.id === answer);
    return ending === undefined ? t("recap.newerEnding") : textIn(ending.label, language);
  };
  const lead = !story.canEdit
    ? `${t("recap.readOnly")}${answered.length === 0 ? ` ${t("recap.nobody")}` : ""}`
    : answered.length === 0 ? t("recap.none") : open.length === 0 ? t("recap.all") : t("recap.open", { count: open.length });
  return (
    <div className="flex flex-col gap-8">
      <div className="flex flex-col items-start gap-4">
        <div className="flex flex-col gap-2">
          <h1 ref={heading} tabIndex={-1} className="text-title text-balance text-foreground outline-none">
            {t("recap.title")}
          </h1>
          <p className="text-reading text-pretty text-text-secondary">{lead}</p>
        </div>
        {story.canEdit && firstOpen !== undefined ? <Button onClick={() => onGo(QUESTIONS.indexOf(firstOpen))}>{t("recap.begin")}</Button> : null}
      </div>
      {answered.length === 0 ? null : (
        <section aria-label={t("recap.answers")}>
          <ul className="flex flex-col divide-y divide-border">
            {answered.map((question) => {
              const text = textIn(question.question, language);
              return (
                <li key={question.id} className="flex items-start justify-between gap-4 py-4 first:pt-0">
                  <div className="flex min-w-0 flex-col gap-1">
                    <h2 className="text-ui text-pretty text-text-secondary">{text}</h2>
                    <p className="text-reading wrap-anywhere whitespace-pre-wrap text-foreground">{shown(question.id)}</p>
                    {conflictsAt(story.conflicts, answerPath(question.id)).length === 0 ? null : (
                      <p className="text-ui flex items-center gap-1.5 text-foreground">
                        <StateIcon state="outdated" />
                        {t("recap.waiting")}
                      </p>
                    )}
                  </div>
                  {story.canEdit ? (
                    <Button variant="tertiary" size="sm" aria-label={t("recap.changeLabel", { question: text })} onClick={() => onGo(QUESTIONS.indexOf(question))}>
                      {t("recap.change")}
                    </Button>
                  ) : null}
                </li>
              );
            })}
          </ul>
        </section>
      )}
      {open.length === 0 || !story.canEdit ? null : (
        <section className="flex flex-col gap-2">
          <h2 className="text-heading text-foreground">{t("recap.openTitle")}</h2>
          <ul className="flex flex-col">
            {open.map((question) => {
              const text = textIn(question.question, language);
              return (
                <li key={question.id} className="flex items-center justify-between gap-4 py-1.5">
                  <span className="text-reading min-w-0 text-pretty text-text-secondary">{text}</span>
                  <Button variant="tertiary" size="sm" aria-label={t("recap.answerLabel", { question: text })} onClick={() => onGo(QUESTIONS.indexOf(question))}>
                    {t("recap.answer")}
                  </Button>
                </li>
              );
            })}
          </ul>
        </section>
      )}
      {onPlace === undefined || !story.canEdit || answered.length === 0 ? null : (
        <div className="flex flex-col items-start gap-3">
          <p className="text-ui text-pretty text-text-secondary">{t("recap.onWhy")}</p>
          <div className="flex flex-wrap gap-2">
            <Button variant={open.length === 0 ? "primary" : "secondary"} onClick={() => onPlace("shape")}>{t("recap.onShape")}</Button>
            <Button variant="secondary" onClick={() => onPlace("cast")}>{t("recap.onCast")}</Button>
          </div>
        </div>
      )}
    </div>
  );
}
