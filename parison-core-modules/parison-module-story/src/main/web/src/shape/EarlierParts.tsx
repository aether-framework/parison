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
 * What the person wrote into parts of a shape the story does not have anymore.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, DropdownMenu, StateIcon } from "@parison/ui";
import { Copy } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { SHAPES, textIn } from "../catalog.ts";
import { TEXT_LIMIT } from "../model/limits.ts";
import { answerSlot } from "../model/story.ts";
import type { FilledSlot } from "../model/story.ts";
import { holdingConflict, typeText } from "../service/place.ts";
import { TextPlace } from "../service/TextPlace.tsx";

import { shapeMessages } from "./messages.ts";
import { MomentLinks } from "./PartMoments.tsx";
import type { PartMoments } from "./PartMoments.tsx";
import { copyAnswer, slotPath } from "./parts.ts";

/** A part an answer can be copied into. */
export interface CopyTarget {
  /** The id of its slot. */
  readonly id: string;
  /** Its name. */
  readonly name: string;
}

/** The properties of {@link EarlierParts}. */
export interface EarlierPartsProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** The slots outside the story's shape that still matter. */
  readonly slots: readonly FilledSlot[];
  /** The parts of the shape, in order. */
  readonly targets: readonly CopyTarget[];
  /** The story's moments. */
  readonly moments: PartMoments;
  /** Shows the list of every moment. */
  readonly onList: () => void;
}

/**
 * Lists the parts from earlier shapes with their answers, which can be copied into a part of the shape.
 *
 * @param props - the properties
 * @returns the list, or nothing if there is none
 */
export function EarlierParts({ slots, ...rest }: EarlierPartsProps): ReactElement | null {
  const t = shapeMessages.useT();
  const id = useId();
  if (slots.length === 0) return null;
  return (
    <section aria-labelledby={`${id}-title`} className="flex flex-col gap-2 border-t border-border pt-8">
      <h2 id={`${id}-title`} className="text-heading text-foreground">{t("earlier.title")}</h2>
      <p className="text-ui text-pretty text-text-secondary">{t("earlier.why")}</p>
      <ul aria-labelledby={`${id}-title`} className="flex flex-col divide-y divide-border">
        {slots.map(({ slot, entry }) => <li key={slot.id}><EarlierPart filled={{ slot, entry }} {...rest} /></li>)}
      </ul>
    </section>
  );
}

/** The properties of {@link EarlierPart}. */
interface EarlierPartProps extends Omit<EarlierPartsProps, "slots"> {
  /** The slot. */
  readonly filled: FilledSlot;
}

/**
 * Shows one part from an earlier shape.
 *
 * @remarks
 * Its answer is text to read. While two versions of it wait for a choice, or it is too long to be saved, it is a
 * field, because neither can be settled anywhere else.
 *
 * @param props - the properties
 * @returns the part
 */
function EarlierPart({ story, filled: { slot, entry }, targets, moments, onList }: EarlierPartProps): ReactElement {
  const t = shapeMessages.useT();
  const language = useLanguage();
  const id = useId();
  const [told, setTold] = useState<{ readonly done: boolean; readonly name: string } | null>(null);
  const shape = SHAPES.find((candidate) => candidate.slots.some((part) => part.id === slot.shapeSlot));
  const name = entry === null ? t("earlier.unknown") : textIn(entry.label, language);
  const editing = holdingConflict(story.conflicts, slotPath(slot.id)) !== undefined || slot.answer.length > TEXT_LIMIT;
  /**
   * Copies the answer into a part, below what is in it.
   *
   * @param target - the part
   */
  const copy = (target: CopyTarget): void => {
    const text = copyAnswer(story.held, slot.id, target.id).slots.find((candidate) => candidate.id === target.id)?.answer;
    const done = text !== undefined && typeText(story, { path: slotPath(target.id), seen: story.held, write: (content, next) => answerSlot(content, target.id, next) }, text, { label: t("earlier.did") });
    setTold({ done, name: target.name });
  };
  return (
    <section aria-labelledby={`${id}-name`} className="flex flex-col gap-3 py-5">
      <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
        <h3 id={`${id}-name`} className="text-ui font-medium text-foreground">{name}</h3>
        {shape === undefined ? null : <p className="text-ui text-text-secondary">{t("earlier.from", { name: textIn(shape.name, language) })}</p>}
      </div>
      {editing ? (
        <TextPlace
          document={story}
          path={slotPath(slot.id)}
          read={(content) => content.slots.find((candidate) => candidate.id === slot.id)?.answer ?? ""}
          write={(content, text) => answerSlot(content, slot.id, text)}
          labelledBy={`${id}-name`}
          changeLabel={t("parts.did", { name })}
          rows={2}
        />
      ) : slot.answer.trim() === "" ? <p className="text-ui text-text-secondary">{t("earlier.nothing")}</p> : <p className="text-reading wrap-anywhere whitespace-pre-wrap text-foreground">{slot.answer}</p>}
      <MomentLinks slotId={slot.id} moments={moments} onList={onList} />
      {!story.canEdit || targets.length === 0 || slot.answer.trim() === "" ? null : (
        <DropdownMenu.Root>
          <DropdownMenu.Trigger asChild>
            <Button variant="secondary" size="sm" className="self-start" aria-label={t("earlier.copyNamed", { name })}>
              <Copy aria-hidden />
              {t("earlier.copy")}
            </Button>
          </DropdownMenu.Trigger>
          <DropdownMenu.Content align="start">
            {targets.map((target) => <DropdownMenu.Item key={target.id} onSelect={() => copy(target)}>{target.name}</DropdownMenu.Item>)}
          </DropdownMenu.Content>
        </DropdownMenu.Root>
      )}
      <div role="status" className="empty:hidden">
        {told === null ? null : told.done ? <p className="text-ui text-foreground">{t("earlier.copied", { name: told.name })}</p> : (
          <p className="text-ui flex items-start gap-1.5 text-foreground">
            <StateIcon state="problem" className="mt-0.5 shrink-0" />
            {t("earlier.notCopied", { name: told.name })}
          </p>
        )}
      </div>
    </section>
  );
}
