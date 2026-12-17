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
 * The example story as a person reads it, with the one way to copy it into their own story.
 *
 * @packageDocumentation
 */

import { stableId, useLanguage, useViewState } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, StateIcon, useDescribeError } from "@parison/ui";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { textIn } from "../catalog.ts";
import type { StoryPoint } from "../model/points.ts";
import { fateOf } from "../points/requests.ts";
import { useListAction } from "../points/useListAction.ts";
import { CREATE_POINTS } from "../service/actions.ts";
import type { PointToCreate } from "../service/actions.ts";

import { EXAMPLE_MOMENTS, EXAMPLE_SHAPE, exampleCopy, exampleText } from "./example.ts";
import { exampleMessages } from "./messages.ts";

/** The properties of {@link ExampleStory}. */
export interface ExampleStoryProps {
  /** The person's story, which a copy goes into. */
  readonly story: DocumentHandle<StoryJson>;
  /** The moments of the person's story as the server has them. */
  readonly points: readonly StoryPoint[];
  /** Shows the person's moments. */
  readonly onMoments: () => void;
}

/** Where a copy stands: on its way, made, not made, or made perhaps. */
type Copying =
  | { readonly state: "running" }
  | { readonly state: "done" }
  | { readonly state: "failed" | "unsure"; readonly reason: string };

/**
 * Makes the random end of a rank: a few digits nobody else makes at the same time, never ending in `0`.
 *
 * @returns the digits
 */
function newTail(): string {
  const digits = "123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
  return Array.from(crypto.getRandomValues(new Uint8Array(6)), (byte) => digits.charAt(byte % digits.length)).join("");
}

/**
 * Shows the example story and copies it into the person's story when they ask for it, never before.
 *
 * @param props - the properties
 * @returns the view
 */
export function ExampleStory({ story, points, onMoments }: ExampleStoryProps): ReactElement {
  const t = exampleMessages.useT();
  const language = useLanguage();
  const id = useId();
  const create = useListAction(CREATE_POINTS);
  const describe = useDescribeError();
  const [copying, setCopying] = useState<Copying | null>(null);
  // A copy keeps its ids until the server answers it, even if the person leaves and comes back, so trying it again
  // after a lost answer never copies it twice.
  const [open, setOpen] = useViewState<readonly PointToCreate[] | null>("example.open", null);
  const count = EXAMPLE_MOMENTS.length;
  const copy = (): void => {
    if (copying?.state === "running") return;
    const batch = open ?? exampleCopy(points, story.content.slots, language, { newId: stableId, newTail });
    setOpen(batch);
    setCopying({ state: "running" });
    create({ points: batch }).then(
      () => {
        setOpen(null);
        setCopying({ state: "done" });
      },
      (error: unknown) => {
        const fate = fateOf(error);
        if (fate !== "unknown" && fate !== "broken") setOpen(null);
        setCopying({ state: fate === "unknown" || fate === "broken" ? "unsure" : "failed", reason: describe(error) });
      },
    );
  };
  return (
    <div className="h-full min-h-0 overflow-auto">
      <article aria-labelledby={`${id}-title`} className="mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-6 px-5 py-6 sm:px-8">
        <header className="flex flex-col gap-2">
          <h1 id={`${id}-title`} className="text-heading text-balance text-foreground">{t("example.title")}</h1>
          <p className="text-ui text-pretty text-text-secondary">{t("example.why")}</p>
          <p className="text-ui text-pretty text-text-secondary">{t("example.shape", { shape: textIn(EXAMPLE_SHAPE.name, language), game: textIn(EXAMPLE_SHAPE.exampleGame, language) })}</p>
        </header>
        <section aria-labelledby={`${id}-moments`} className="flex flex-col gap-3">
          <h2 id={`${id}-moments`} className="text-ui font-medium text-foreground">{t("example.moments")}</h2>
          <ol className="flex flex-col divide-y divide-border">
            {EXAMPLE_MOMENTS.map((moment) => {
              const text = exampleText(moment, language);
              return (
                <li key={moment.part} className="flex flex-col gap-1 py-3">
                  <span className="text-caption text-text-secondary">{text.part}</span>
                  <span className="text-ui font-medium text-pretty text-foreground">{text.title}</span>
                  <span className="text-ui text-pretty text-foreground">{text.summary}</span>
                </li>
              );
            })}
          </ol>
        </section>
        <section aria-label={t("example.copy")} className="flex flex-col gap-3 border-t border-border pt-5">
          {story.canEdit ? (
            <>
              <p className="text-ui text-pretty text-text-secondary">{t("example.what", { count })}</p>
              <div className="flex flex-wrap items-center gap-3">
                <Button onClick={copy} aria-disabled={copying?.state === "running" ? true : undefined}>{copying?.state === "running" ? t("example.copying") : copying === null || copying.state === "done" ? t("example.copy") : t("example.again")}</Button>
              </div>
              <div role="status" className="text-ui text-pretty text-foreground">
                {copying?.state === "done" ? (
                  <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
                    <span>{t("example.done", { count })}</span>
                    <Button variant="link" size="sm" className="h-auto min-h-6 px-0" onClick={onMoments}>{t("example.show")}</Button>
                  </p>
                ) : copying?.state === "failed" || copying?.state === "unsure" ? (
                  <p className="flex items-start gap-2"><StateIcon state="problem" className="mt-0.5 shrink-0" />{t(copying.state === "failed" ? "example.failed" : "example.unsure", { reason: copying.reason })}</p>
                ) : null}
              </div>
            </>
          ) : <p className="text-ui text-pretty text-text-secondary">{t("example.readOnly")}</p>}
        </section>
      </article>
    </div>
  );
}
