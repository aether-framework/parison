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
 * One part of the story: its question, the answer, and the moments that happen in it.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, cn } from "@parison/ui";
import { useId } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { textIn } from "../catalog.ts";
import type { ShapeSlot } from "../catalog.ts";
import { answerSlot, askSlotLater, removeSlot, slotState } from "../model/story.ts";
import { TextPlace } from "../service/TextPlace.tsx";

import { shapeMessages } from "./messages.ts";
import { MomentAdder, MomentLinks } from "./PartMoments.tsx";
import type { PartMoments } from "./PartMoments.tsx";
import { slotPath } from "./parts.ts";

/** The properties of {@link ShapePart}. */
export interface ShapePartProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The id of the part's slot. */
  readonly slotId: string;
  /** What the catalog says about the part. */
  readonly entry: ShapeSlot;
  /** Whether the shape has no part after it. */
  readonly last: boolean;
  /** The ids of every slot of the shape, in order. */
  readonly parts: readonly string[];
  /** The story's moments. */
  readonly moments: PartMoments;
  /** Whether the field for a new moment is open here. */
  readonly writing: boolean;
  /** Opens or closes the field for a new moment. */
  readonly onWriting: (open: boolean) => void;
  /** Shows the list of every moment. */
  readonly onList: () => void;
}

/**
 * Shows a part. Its answer can be typed at any time, also when the person has put the question off.
 *
 * @param props - the properties
 * @returns the part
 */
export function ShapePart({ story, slotId, entry, last, parts, moments, writing, onWriting, onList }: ShapePartProps): ReactElement {
  const t = shapeMessages.useT();
  const language = useLanguage();
  const id = useId();
  const name = textIn(entry.label, language);
  const slot = story.held.slots.find((candidate) => candidate.id === slotId);
  const state = slot === undefined ? "open" : slotState(slot);
  const filled = state === "filled";
  const twice = story.held.slots.some((other) => other.shapeSlot === entry.id && other.id !== slotId);
  // Only when every moment was read is it certain that none stands in this part.
  const unused = moments.status === "ready" && moments.complete && !moments.writing.queue.some((moment) => moment.slotId === slotId) && removeSlot(story.held, slotId, moments.points).kind === "removed";
  return (
    <section aria-labelledby={`${id}-name`} className={cn("relative flex flex-col gap-4 pl-8", last ? null : "pb-10")}>
      {last ? null : <span aria-hidden className="absolute top-4 bottom-[-0.5rem] left-[6px] w-px bg-field-edge" />}
      <span aria-hidden className={cn("absolute top-1.5 left-0 size-[13px] rounded-full border-2 border-field-edge", filled ? "bg-field-edge" : "bg-background")} />
      <div className="flex flex-col gap-1">
        <h2 id={`${id}-name`} className="text-heading text-foreground">{name}</h2>
        <p id={`${id}-question`} className="text-reading text-pretty text-foreground">{textIn(entry.question, language)}</p>
      </div>
      <div className="flex flex-col gap-2">
        <TextPlace
          document={story}
          path={slotPath(slotId)}
          read={(content) => content.slots.find((candidate) => candidate.id === slotId)?.answer ?? ""}
          write={(content, text) => answerSlot(content, slotId, text)}
          labelledBy={`${id}-name ${id}-question`}
          describedBy={filled ? undefined : `${id}-example`}
          changeLabel={t("parts.did", { name })}
          rows={2}
        />
        {filled ? null : (
          <p id={`${id}-example`} className="text-ui text-pretty text-text-secondary">
            <span className="font-medium text-foreground">{t("parts.example")}</span> {textIn(entry.example, language)}
          </p>
        )}
        {state === "ask-later" ? <p role="status" className="text-ui text-text-secondary">{t("parts.isLater")}</p> : null}
      </div>
      <MomentLinks slotId={slotId} moments={moments} onList={onList} />
      {twice ? <p className="text-ui text-text-secondary">{t("parts.twice")}</p> : null}
      {!story.canEdit ? null : (
        <div className={cn("-ml-2 flex flex-wrap gap-1", writing ? "ml-0 flex-col" : null)}>
          <MomentAdder slotId={slotId} name={name} parts={parts} moments={moments} open={writing} onOpen={onWriting} />
          {filled ? null : (
            <Button variant="tertiary" size="sm" className="self-start" onClick={() => story.change((content) => askSlotLater(content, slotId, state !== "ask-later"), { label: t("parts.did", { name }) })}>
              {t(state === "ask-later" ? "parts.notLater" : "parts.later")}
            </Button>
          )}
          {twice && unused ? (
            <Button
              variant="tertiary"
              size="sm"
              className="self-start"
              onClick={() => story.change((content) => {
                const removal = removeSlot(content, slotId, moments.points);
                return removal.kind === "removed" ? removal.story : content;
              }, { label: t("parts.removed") })}
            >
              {t("parts.remove")}
            </Button>
          ) : null}
        </div>
      )}
    </section>
  );
}
