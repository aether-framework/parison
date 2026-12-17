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
 * A scene to read: what happens, step by step.
 *
 * @packageDocumentation
 */

import { useId } from "react";
import type { ReactElement, ReactNode } from "react";

import type { SceneStepJson } from "../api.ts";
import { messages } from "../messages.ts";
import type { Outline, OutlineStep, OutlineWay } from "./outline.ts";

/** Says what a step does. */
type Say = (step: SceneStepJson) => string;

/** Shows what a step says in its own words, or returns `null` for a step that says nothing. */
type Words = (step: SceneStepJson) => ReactNode;

/** The properties of {@link Steps}. */
interface StepsProps {
  /** What the list is called by a screen reader. */
  readonly label?: string;
  /** The steps. */
  readonly steps: readonly OutlineStep[];
  /** Says what a step does. */
  readonly say: Say;
  /** Shows what a step says, in place of what it does; absent when the words cannot be read. */
  readonly words?: Words | undefined;
}

/**
 * A list of steps, each with the ways through it.
 *
 * @param props - the steps
 * @returns the list
 */
function Steps(props: StepsProps): ReactElement {
  const t = messages.useT();
  const nameOf = (way: OutlineWay): string => {
    if (way.answer !== undefined) return t("way.answer", { number: way.answer });
    switch (way.outcome) {
      case "then":
      case "else":
      case "inside":
        return t(`way.${way.outcome}`);
      default:
        return t("way.other");
    }
  };
  return (
    <ol aria-label={props.label} className="flex min-w-0 flex-col gap-3">
      {props.steps.map((row) => (
        <li key={row.index} value={row.number} className="flex min-w-0 gap-3">
          <span aria-hidden className="text-ui w-8 shrink-0 text-right text-text-secondary tabular-nums">
            {row.number}
          </span>
          <div className="flex min-w-0 flex-1 flex-col gap-2">
            {props.words?.(row.step) ?? <p className="text-ui max-w-prose break-words text-foreground">{props.say(row.step)}</p>}
            {typeof row.step.note === "string" ? <p className="text-ui max-w-prose break-words whitespace-pre-wrap text-text-secondary">{row.step.note}</p> : null}
            {row.ways.map((way) => (
              <div key={way.outcome} className="flex min-w-0 flex-col gap-2">
                <p className="text-ui font-medium text-text-secondary">{nameOf(way)}</p>
                {way.steps.length === 0 ? <p className="text-ui text-text-secondary">{t("way.empty")}</p> : <Steps label={nameOf(way)} steps={way.steps} say={props.say} words={props.words} />}
              </div>
            ))}
          </div>
        </li>
      ))}
    </ol>
  );
}

/** The properties of {@link SceneReader}. */
export interface SceneReaderProps {
  /** The scene's name. */
  readonly name: string;
  /** Its steps in reading order. */
  readonly outline: Outline;
  /** Says what a step does. */
  readonly say: Say;
  /** Shows what a step says, in place of what it does; absent when the words cannot be read. */
  readonly words?: Words | undefined;
}

/**
 * Shows a scene as a list of its steps, to somebody who cannot change it.
 *
 * @param props - the scene
 * @returns the list
 */
export function SceneReader({ name, outline, say, words }: SceneReaderProps): ReactElement {
  const t = messages.useT();
  const loose = useId();
  return (
    <>
      {outline.steps.length + outline.loose.length === 0 ? (
        <div className="flex max-w-prose flex-col gap-1">
          <h2 className="text-heading text-foreground">{t("scene.empty")}</h2>
          <p className="text-ui text-text-secondary">{t("scene.emptyHint")}</p>
        </div>
      ) : null}
      {outline.steps.length === 0 ? null : <Steps label={t("scene.steps", { name })} steps={outline.steps} say={say} words={words} />}
      {outline.loose.length === 0 ? null : (
        <section aria-labelledby={loose} className="mt-10 flex flex-col gap-3">
          <div className="flex max-w-prose flex-col gap-1">
            <h2 id={loose} className="text-heading text-foreground">
              {t("scene.loose")}
            </h2>
            <p className="text-ui text-text-secondary">{t("scene.looseHint")}</p>
          </div>
          <Steps label={t("scene.loose")} steps={outline.loose} say={say} words={words} />
        </section>
      )}
    </>
  );
}
