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
 * The shape of the story: which one it has, its parts one below the other, and what is left of earlier shapes.
 *
 * @packageDocumentation
 */

import { stableId, useLanguage, useViewState } from "@parison/module-sdk";
import type { DocumentHandle, JsonPath } from "@parison/module-sdk";
import { Button, StateIcon } from "@parison/ui";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { SHAPES, shapeOf, textIn } from "../catalog.ts";
import type { Shape, ShapeSlot } from "../catalog.ts";
import { messages } from "../messages.ts";
import { chooseShape, earlierSlots, slotsOf, slotState } from "../model/story.ts";
import { asPoint } from "../points/newMoments.ts";
import { storyPlace } from "../service/documents.ts";
import { OtherVersion } from "../service/OtherVersion.tsx";
import { SavingStopped } from "../service/SavingStopped.tsx";
import { TextList } from "../service/TextList.tsx";

import { EarlierParts } from "./EarlierParts.tsx";
import { shapeMessages } from "./messages.ts";
import type { PartMoments } from "./PartMoments.tsx";
import { ShapePart } from "./ShapePart.tsx";
import { ShapePicker } from "./ShapePicker.tsx";

/** The properties of {@link ShapeView}. */
export interface ShapeViewProps {
  /** The story. */
  readonly story: DocumentHandle<StoryJson>;
  /** Its moments. */
  readonly moments: PartMoments;
  /** Shows the list of every moment. */
  readonly onList: () => void;
}

/** A part as the list of them shows it. */
interface Part {
  /** The id of its slot. */
  readonly id: string;
  /** What the catalog says about it. */
  readonly entry: ShapeSlot;
}

/**
 * Lists the parts of a story's shape.
 *
 * @param story - the story
 * @returns the parts in order; none without a shape this version knows
 */
function partsOf(story: StoryJson): readonly Part[] {
  const shape = shapeOf(story.shape);
  return shape === null ? [] : slotsOf(story, shape).flatMap(({ slot, entry }) => (entry === null ? [] : [{ id: slot.id, entry }]));
}

/**
 * Shows the shapes to choose from while the story has none, and then the parts of the chosen one, each with its
 * question. Another shape can be taken at any time; it only ever adds parts.
 *
 * @param props - the properties
 * @returns the view
 */
export function ShapeView({ story, moments, onList }: ShapeViewProps): ReactElement {
  const t = shapeMessages.useT();
  const shared = messages.useT();
  const language = useLanguage();
  const id = useId();
  const title = useRef<HTMLHeadingElement | null>(null);
  const changeButton = useRef<HTMLButtonElement | null>(null);
  const [picking, setPicking] = useState(false);
  const [writingIn, setWritingIn] = useViewState<string>("writingIn", "");
  const [first, setFirst] = useState(story.held.shape);
  // A story's first shape replaces none, so there is nothing to say about the answers from before.
  if (first === "" && story.held.shape !== "") setFirst(story.held.shape);
  const moved = useRef<"title" | "button" | null>(null);
  useEffect(() => {
    if (moved.current === "title") title.current?.focus();
    else if (moved.current === "button") changeButton.current?.focus();
    moved.current = null;
  });

  const { held } = story;
  const shape = shapeOf(held.shape);
  const conflict = story.conflicts.find((entry) => entry.path.length === 1 && entry.path[0] === "shape");
  const changing = picking && story.canEdit && conflict === undefined;
  const choosing = held.shape === "" || changing;
  const parts = partsOf(held);
  const missing = shape !== null && shape.slots.some((entry) => !parts.some((part) => part.entry.id === entry.id));
  const answered = new Set(parts.filter((part) => held.slots.some((slot) => slot.id === part.id && slotState(slot) === "filled")).map((part) => part.entry.id)).size;
  const { points, writing } = moments;
  const everyMoment = useMemo(() => [...points, ...writing.queue.map(asPoint)], [points, writing.queue]);
  const earlier = earlierSlots(held, SHAPES, everyMoment);

  /**
   * Takes a shape.
   *
   * @param next - the shape
   */
  const take = (next: Shape): void => {
    // Made once, because the change may run again on what a colleague saved meanwhile.
    const ids = next.slots.map(() => stableId());
    const outcome = story.change((content) => {
      const free = [...ids];
      return chooseShape(content, next, () => free.shift() ?? stableId());
    }, { label: t("pick.did") });
    if (outcome !== "applied" && outcome !== "unchanged") return;
    moved.current = "title";
    setPicking(false);
  };
  /** Leaves the shape as it is. */
  const stay = (): void => {
    moved.current = "button";
    setPicking(false);
  };
  /**
   * Names a shape.
   *
   * @param value - what is stored
   * @returns its name; nothing for no shape
   */
  const nameOf = (value: unknown): string => {
    if (value === "" || value === undefined) return "";
    const found = shapeOf(String(value));
    return found === null ? shared("place.unknown") : textIn(found.name, language);
  };
  /**
   * Finds the way to a text that is too long.
   *
   * @param path - the place of the text
   * @returns `here` for an answer of a part, which is on this screen; a way to it while the shapes hide it; else `null`
   */
  const wayTo = (path: JsonPath): (() => void) | "here" | null => (path[0] !== "slots" ? null : changing ? stay : "here");

  return (
    <div
      className="h-full min-h-0 overflow-auto"
      onKeyDown={(event) => {
        if (event.key !== "Escape" || !changing || event.defaultPrevented) return;
        event.preventDefault();
        stay();
      }}
    >
      <div className="mx-auto flex w-full max-w-[calc(68ch+4rem)] flex-col gap-8 px-5 py-6 sm:px-8">
        <SavingStopped document={story} told={t("parts.stopped")} placeOf={storyPlace} wayTo={wayTo} />
        <header className="flex flex-col items-start gap-3">
          <h1 ref={title} tabIndex={-1} id={`${id}-title`} className="text-title text-balance text-foreground outline-none">
            {!choosing ? t("parts.title") : held.shape !== "" ? t("pick.change") : story.canEdit ? t("pick.title") : t("pick.nobody")}
          </h1>
          {choosing ? (
            <>
              {story.canEdit ? <p className="text-reading text-pretty text-text-secondary">{held.shape === "" ? t("pick.why") : t("pick.changeWhy")}</p> : null}
              {changing ? <Button variant="secondary" onClick={stay}>{t("pick.stay")}</Button> : null}
            </>
          ) : (
            <>
              <p className="text-reading text-pretty text-text-secondary">
                {shape === null ? t("parts.unknown") : t("parts.now", { name: textIn(shape.name, language), answered, count: shape.slots.length, fits: textIn(shape.fits, language) })}
              </p>
              <p role="status" className="text-ui text-foreground empty:hidden">{shape !== null && first !== held.shape ? t("parts.changed", { name: textIn(shape.name, language) }) : null}</p>
              {story.canEdit && conflict === undefined ? (
                <Button
                  ref={changeButton}
                  variant="secondary"
                  onClick={() => {
                    moved.current = "title";
                    setPicking(true);
                  }}
                >
                  {t("parts.change")}
                </Button>
              ) : null}
            </>
          )}
          <OtherVersion conflict={conflict} theirs={nameOf(conflict?.theirs)} canEdit={story.canEdit} onDecided={() => title.current?.focus()} />
          {story.canEdit ? null : <p className="text-ui text-text-secondary">{shared("field.readOnly")}</p>}
        </header>
        {moments.status === "ready" && !moments.complete ? (
          <div role="alert" className="flex flex-col items-start gap-2">
            <p className="text-ui flex items-start gap-2 text-foreground">
              <StateIcon state="problem" className="mt-0.5 shrink-0" />
              {t("moments.unread")}
            </p>
            <Button variant="secondary" size="sm" onClick={moments.retry}>{t("moments.readAgain")}</Button>
          </div>
        ) : null}
        {choosing && story.canEdit ? <ShapePicker story={held} onTake={take} /> : null}
        {/* Also without a shape: the part a person types in stays when a colleague takes the shape back. */}
        {changing ? null : (
          <TextList document={story} read={partsOf} labelledBy={`${id}-title`} className="flex flex-col empty:hidden">
            {(part) => (
              <ShapePart
                story={story}
                slotId={part.id}
                entry={part.entry}
                last={part.id === parts.at(-1)?.id}
                parts={parts.map((entry) => entry.id)}
                moments={moments}
                writing={writingIn === part.id}
                onWriting={(open) => setWritingIn(open ? part.id : "")}
                onList={onList}
              />
            )}
          </TextList>
        )}
        {missing && !choosing && story.canEdit && conflict === undefined ? (
          <div className="flex flex-col items-start gap-2">
            <p className="text-ui text-foreground">{t("parts.missing")}</p>
            <Button variant="secondary" onClick={() => take(shape)}>{t("parts.addMissing")}</Button>
          </div>
        ) : null}
        {changing ? null : <EarlierParts story={story} slots={earlier} targets={parts.map((part) => ({ id: part.id, name: textIn(part.entry.label, language) }))} moments={moments} onList={onList} />}
      </div>
    </div>
  );
}
