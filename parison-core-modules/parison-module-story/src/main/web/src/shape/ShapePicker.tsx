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
 * The shapes a story can take, to choose one of them.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { Check } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import type { StoryJson } from "../api.ts";
import { ENDINGS, SHAPES, suggestedShape, textIn } from "../catalog.ts";
import type { Shape } from "../catalog.ts";

import { shapeMessages } from "./messages.ts";

/** The properties of {@link ShapePicker}. */
export interface ShapePickerProps {
  /** The story; its ending marks one of the shapes. */
  readonly story: Pick<StoryJson, "ending" | "shape">;
  /** Takes a shape. */
  readonly onTake: (shape: Shape) => void;
}

/**
 * Shows every shape with what it is good for and its parts in a row. The one that fits the ending is marked; none is
 * chosen by itself.
 *
 * @param props - the properties
 * @returns the shapes
 */
export function ShapePicker({ story, onTake }: ShapePickerProps): ReactElement {
  const t = shapeMessages.useT();
  const language = useLanguage();
  const id = useId();
  const suggested = suggestedShape(story.ending);
  const endingKnown = story.ending !== "" && ENDINGS.some((ending) => ending.id === story.ending);
  return (
    <ul className="flex flex-col divide-y divide-border">
      {SHAPES.map((shape) => {
        const current = shape.id === story.shape;
        const name = textIn(shape.name, language);
        const mark = current ? t("pick.now") : shape === suggested ? t(endingKnown ? "pick.fitsEnding" : "pick.unsure") : null;
        return (
          <li key={shape.id} aria-labelledby={`${id}-${shape.id}`} className="flex flex-col gap-4 py-6 first:pt-0">
            <div className="flex flex-col gap-1.5">
              <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                <h2 id={`${id}-${shape.id}`} className="text-heading text-foreground">{name}</h2>
                {mark === null ? null : (
                  <p className="text-ui flex items-center gap-1 text-text-secondary">
                    <Check aria-hidden className="size-3.5 shrink-0" />
                    {mark}
                  </p>
                )}
              </div>
              <p className="text-reading text-pretty text-foreground">{textIn(shape.fits, language)}</p>
              <p className="text-ui text-pretty text-text-secondary">{t("pick.game", { game: textIn(shape.exampleGame, language) })}</p>
            </div>
            <ol aria-label={t("pick.parts", { name })} className="flex flex-col sm:flex-row">
              {shape.slots.map((slot, at) => (
                <li key={slot.id} className="relative flex flex-1 items-start gap-3 pb-3 last:pb-0 sm:flex-col sm:gap-2 sm:pr-3 sm:pb-0">
                  {at === shape.slots.length - 1 ? null : <span aria-hidden className="absolute top-3 bottom-[-0.25rem] left-[5px] w-px bg-field-edge sm:top-[5px] sm:right-0 sm:bottom-auto sm:left-3 sm:h-px sm:w-auto" />}
                  <span aria-hidden className="relative mt-1 size-[11px] shrink-0 rounded-full border-2 border-field-edge bg-field-edge sm:mt-0" />
                  <span className="text-caption text-pretty text-foreground">{textIn(slot.label, language)}</span>
                </li>
              ))}
            </ol>
            {current ? null : (
              <Button variant={shape === suggested ? "primary" : "secondary"} className="self-start" aria-label={t("pick.takeNamed", { name })} onClick={() => onTake(shape)}>
                {t("pick.take")}
              </Button>
            )}
          </li>
        );
      })}
    </ul>
  );
}
