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
 * The scene as somebody sees it who does not write it: one step at a time, to read along.
 *
 * @packageDocumentation
 */

import { Button, cn } from "@parison/ui";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { useMemo, useState } from "react";
import type { ReactElement } from "react";

import { CHOICE } from "../../edit/answers.ts";
import type { PlaceProps } from "../../frame/places.ts";
import { useHere } from "../../here/here.ts";
import { standings, stepAfter, stepBefore } from "../../here/order.ts";
import { speakerOf } from "../../list/speaker.ts";
import { messages } from "../../messages.ts";
import type { OutlineWay } from "../../scene/outline.ts";
import { answerTextOf, textOf, wordsOf } from "../../texts/sceneTexts.ts";
import type { SceneTexts } from "../../texts/sceneTexts.ts";
import { useText } from "../../texts/useSceneTexts.tsx";
import { PictureStage } from "./PictureStage.tsx";

/**
 * Shows the step at the playhead and goes on from there.
 *
 * @param props - the scene
 * @returns the picture
 */
export function StagePlace(props: PlaceProps): ReactElement {
  const t = messages.useT();
  const { outline, here, texts } = props;
  const all = useMemo(() => standings(outline), [outline]);
  const at = useHere(here, (state) => state.playhead.step);
  const [ended, setEnded] = useState<string | null>(null);
  const standing = at === null ? undefined : all.get(at);
  const words = wordsOf(useText(texts, textOf(at ?? "")));
  const go = (id: string | null): void => {
    setEnded(id === null ? at : null);
    if (id !== null) here.mark([id]);
  };
  const begin = (
    <Button variant="secondary" onClick={() => go(outline.steps[0]?.step.id ?? null)}>
      {t("stage.begin")}
    </Button>
  );
  // A narrow window shows the picture small above the words; a short one scrolls the stage, never the play bar.
  const picture = <PictureStage {...props} />;
  if (at === null || standing === undefined) {
    return (
      <section aria-label={t("stage.label")} className="flex min-h-0 flex-1 flex-col overflow-y-auto overscroll-contain">
        {picture}
        <div className="flex min-h-fit flex-1 flex-col items-center justify-center gap-3 p-6">{begin}</div>
      </section>
    );
  }
  const { row } = standing;
  const narrow = props.size === "narrow";
  const type = row.step.step?.$payload;
  const over = ended === at;
  const asks = type === CHOICE || type === "core.cutscene:if";
  const speaker = speakerOf(row.step);
  const back = stepBefore(all, at);
  return (
    <section aria-label={t("stage.label")} className="flex min-h-0 flex-1 flex-col overflow-y-auto overscroll-contain">
      {picture}
      <div aria-live="polite" className={cn("flex min-h-fit flex-1 flex-col items-center justify-center gap-2 text-center", narrow ? "px-4 py-2" : "px-6 py-5")}>
        {over ? (
          <p className="text-heading text-foreground">{t("stage.end")}</p>
        ) : type === "core.cutscene:line" ? (
          <>
            <p className="text-ui font-medium text-text-secondary">{props.nameOf(speaker.is === "member" ? speaker.id : undefined).text}</p>
            <p className="text-title max-w-prose break-words whitespace-pre-wrap text-foreground">{words ?? t("list.noWords")}</p>
          </>
        ) : (
          <p className="text-heading max-w-prose break-words text-foreground">{type === CHOICE ? t("stage.answers") : props.say(row.step)}</p>
        )}
        {asks && !over ? (
          <div className="mt-2 flex w-full max-w-sm flex-col gap-2">
            {row.ways.map((way) => (
              <Way key={way.outcome} way={way} name={answerTextOf(at, way.outcome)} texts={texts} onTake={() => go(stepAfter(all, at, way.outcome))} />
            ))}
          </div>
        ) : null}
      </div>
      <div className={cn("flex shrink-0 items-center justify-center gap-2 px-4", narrow ? "pb-2" : "flex-wrap pb-4")}>
        <Button variant="secondary" aria-label={t("stage.back")} disabled={!over && back === null} onClick={() => go(over ? at : back)}>
          <ChevronLeft aria-hidden />
          {narrow ? null : t("stage.back")}
        </Button>
        <span className="text-caption min-w-28 text-center text-text-secondary tabular-nums">{t("stage.position", { number: row.number, count: all.size })}</span>
        {over ? (
          begin
        ) : (
          <Button variant="secondary" aria-label={t("stage.next")} onClick={() => go(stepAfter(all, at, asks ? undefined : row.ways[0]?.outcome))}>
            {narrow ? null : t("stage.next")}
            <ChevronRight aria-hidden />
          </Button>
        )}
      </div>
    </section>
  );
}

/** The properties of {@link Way}. */
interface WayProps {
  /** The way. */
  readonly way: OutlineWay;
  /** The name of the answer's text. */
  readonly name: string;
  /** The words of the scene. */
  readonly texts: SceneTexts;
  /** Takes it. */
  readonly onTake: () => void;
}

/**
 * A way the person can take, with the words of the answer.
 *
 * @param props - the way
 * @returns the button
 */
function Way({ way, name, texts, onTake }: WayProps): ReactElement {
  const t = messages.useT();
  const words = wordsOf(useText(texts, name));
  const { outcome, answer } = way;
  const called = answer === undefined ? (outcome === "then" || outcome === "else" ? t(`way.${outcome}`) : t("way.other")) : t("way.answer", { number: answer });
  return (
    <Button variant="secondary" className="h-auto min-h-9 py-1.5 whitespace-normal" onClick={onTake}>
      {words ?? called}
    </Button>
  );
}
