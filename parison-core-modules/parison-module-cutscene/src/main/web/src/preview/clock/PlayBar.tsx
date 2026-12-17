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
 * The play bar of the preview: play, wait, answer, step, skip like a player, and play as if the world were different.
 * It says what it plays on: the timing being worked out, offline with the time of the last answer, or where knowing ends.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { Button, Checkbox, cn, IconButton, Popover } from "@parison/ui";
import { CircleDashed, FastForward, LoaderCircle, OctagonX, Pause, Play, SkipBack, StepBack, StepForward, WifiOff } from "lucide-react";
import { useId } from "react";
import type { KeyboardEvent, ReactElement } from "react";

import { WorldField } from "../../details/editors/world.tsx";
import type { PlaceProps } from "../../frame/places.ts";
import { useHere } from "../../here/here.ts";
import { messages } from "../../messages.ts";
import { answerTextOf, wordsOf } from "../../texts/sceneTexts.ts";
import { useText } from "../../texts/useSceneTexts.tsx";
import { positionOf, trackOf } from "./clock.ts";
import { timeOf } from "./moves.ts";
import { useClock, usePicture } from "./previewClock.ts";
import { usePlaying } from "./useReplay.ts";

const WHY = ["module-off", "not-set", "no-way", "no-map", "cannot-tell", "map-shape", "map-size", "too-long"] as const;

/**
 * Picks the sentence for why knowing ends; a reason only a newer server knows gets the general one.
 *
 * @param why - the reason the server gave
 * @returns the reason's message key
 */
function whyKey(why: string): `clock.why.${(typeof WHY)[number] | "other"}` {
  const known = WHY.find((each) => each === why);
  return `clock.why.${known ?? "other"}`;
}

/**
 * Writes a time of the scene as minutes, seconds and tenths.
 *
 * @param millis - the time in milliseconds
 * @returns the time, such as `0:02.9`
 */
function clockTime(millis: number): string {
  const tenths = Math.floor(millis / 100);
  return `${Math.floor(tenths / 600)}:${String(Math.floor(tenths / 10) % 60).padStart(2, "0")}.${tenths % 10}`;
}

/**
 * One answer the player can give at a choice.
 *
 * @param props - the answer's text name, whether the timeline takes it, and what picking it does
 * @returns the button
 */
function Answer(props: { readonly name: string; readonly taken: boolean; readonly place: PlaceProps; readonly onPick: () => void }): ReactElement {
  const t = messages.useT();
  const words = wordsOf(useText(props.place.texts, props.name));
  return (
    <Button type="button" variant={props.taken ? "secondary" : "outline"} size="sm" className="max-w-full justify-start truncate" onClick={props.onPick}>
      {words ?? t("clock.noWords")}
    </Button>
  );
}

/**
 * Lays out the play bar under the stage.
 *
 * @param props - what a place is given
 * @returns the play bar
 */
export function PlayBar(props: PlaceProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const asIfId = useId();
  const { clock, here } = props;
  usePlaying(clock, here);
  const state = useClock(clock, (now) => now);
  const playing = useHere(here, (now) => now.playing);
  const playhead = useHere(here, (now) => now.playhead);
  const picture = usePicture(clock, here);
  const { timeline } = state;
  const waiting = clock.waiting();
  const track = timeline === null ? null : trackOf(timeline);
  const position = timeline === null ? null : (positionOf(timeline, playhead) ?? { leg: 0, millis: 0 });
  const open = track?.legs.at(-1)?.unknown !== undefined;
  const choice = waiting?.kind === "choice" ? waiting : null;
  const choiceStep = choice === null || timeline === null ? undefined : timeline.steps[choice.step];
  const none = timeline === null;
  const main = (): void => {
    if (waiting !== null && waiting.kind !== "end" && playing) clock.goOn();
    else if (playing) clock.pause();
    else clock.play();
  };
  const keys = (event: KeyboardEvent): void => {
    if (event.target instanceof HTMLElement && event.target.closest("button, input, textarea, select, [contenteditable], [role=dialog]") !== null) return;
    if (event.key === " ") main();
    else if (event.key === "Enter" && waiting?.kind === "line") clock.goOn();
    else if (event.key === "Home") clock.fromTop();
    else return;
    event.preventDefault();
  };
  const goesOn = waiting !== null && waiting.kind !== "end" && playing;
  const unknown = picture?.unknown;
  const status =
    state.status === "working" ? { icon: <LoaderCircle aria-hidden className="size-4 animate-spin motion-reduce:animate-none" />, words: t("clock.working"), tone: "" }
    : state.status === "offline" ? { icon: <WifiOff aria-hidden className="size-4" />, words: state.asOf === null ? t("clock.offlineFirst") : t("clock.offline", { time: new Date(state.asOf).toLocaleTimeString(language, { hour: "2-digit", minute: "2-digit" }) }), tone: "" }
    : state.status === "refused" ? { icon: <OctagonX aria-hidden className="size-4" />, words: t("clock.refused", { words: state.refusal ?? "" }), tone: "text-state-problem-text" }
    : unknown !== undefined && waiting?.kind === "end" ? { icon: <CircleDashed aria-hidden className="size-4" />, words: `${t("clock.knownUpTo")}. ${t(whyKey(unknown.why))}`, tone: "" }
    : waiting?.kind === "end" ? { icon: null, words: t("clock.end"), tone: "" }
    : state.status === "none" ? { icon: null, words: t("clock.none"), tone: "" }
    : null;
  return (
    <section aria-label={t("clock.label")} onKeyDown={keys} className="flex shrink-0 flex-col gap-2 border-t border-border px-3 py-2">
      {choice === null || choiceStep === undefined ? null : (
        <div role="group" aria-label={t("clock.answers")} className="flex flex-wrap items-center gap-2">
          <span className="text-caption text-text-secondary">{t("clock.answers")}</span>
          {state.pending === null ? (
            choiceStep.ways.map((way) => <Answer key={way.outcome} name={answerTextOf(choice.step, way.outcome)} taken={way.taken} place={props} onPick={() => clock.goOn(way.outcome)} />)
          ) : (
            <span className="text-caption flex items-center gap-1.5 text-text-secondary">
              <LoaderCircle aria-hidden className="size-4 animate-spin motion-reduce:animate-none" />
              {t("clock.workingWay")}
            </span>
          )}
        </div>
      )}
      <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
        <div className="flex items-center gap-1">
          <IconButton label={t("clock.fromTop")} icon={<SkipBack />} size="compact" variant="ghost" tooltip disabled={none} onClick={() => clock.fromTop()} />
          <IconButton label={t("clock.back")} icon={<StepBack />} size="compact" variant="ghost" tooltip disabled={none} onClick={() => clock.stepBack()} />
          <Button type="button" variant="secondary" size="sm" className="min-w-24" disabled={none} onClick={main}>
            {playing && !goesOn ? <Pause aria-hidden /> : <Play aria-hidden />}
            {goesOn ? t("clock.goOn") : playing ? t("clock.pause") : t("clock.play")}
          </Button>
          <IconButton label={t("clock.forward")} icon={<StepForward />} size="compact" variant="ghost" tooltip disabled={none} onClick={() => clock.stepForward()} />
          <IconButton label={t("clock.skip")} icon={<FastForward />} size="compact" variant="ghost" tooltip disabled={none} onClick={() => clock.skip()} />
        </div>
        {track === null || position === null ? null : (
          <span className="text-caption font-mono text-text-secondary tabular-nums slashed-zero">
            {t(open ? "clock.timeOpen" : "clock.time", { now: clockTime(timeOf(track, position)), all: clockTime(track.length) })}
          </span>
        )}
        <div className="ms-auto flex items-center gap-3">
          <label className="text-caption flex items-center gap-2 text-foreground">
            <Checkbox checked={state.byItself} onCheckedChange={(checked) => clock.setByItself(checked)} />
            {t("clock.byItself")}
          </label>
          <Popover.Root>
            <Popover.Trigger asChild>
              <Button type="button" variant="tertiary" size="sm">
                {state.asIf === null ? t("clock.asIf") : t("clock.asIfChanged")}
              </Button>
            </Popover.Trigger>
            <Popover.Content align="end" aria-labelledby={`${asIfId}-title`} className="flex max-h-[60vh] w-96 max-w-[calc(100vw-2rem)] flex-col gap-3 overflow-y-auto">
              <h2 id={`${asIfId}-title`} className="text-ui font-medium text-foreground">{t("clock.asIfTitle")}</h2>
              <p className="text-caption text-text-secondary">{t("clock.asIfHint")}</p>
              <WorldField id={asIfId} value={state.asIf ?? undefined} readOnly={false} onChange={(world) => clock.setAsIf(world)} onClear={() => clock.setAsIf(null)} />
              {state.asIf === null ? null : (
                <Button type="button" variant="tertiary" size="sm" className="self-start" onClick={() => clock.setAsIf(null)}>
                  {t("clock.asIfReset")}
                </Button>
              )}
            </Popover.Content>
          </Popover.Root>
        </div>
      </div>
      <p aria-live="polite" className={cn("text-caption flex min-h-5 items-center gap-1.5 text-text-secondary", status?.tone)}>
        {status?.icon}
        {status?.words}
      </p>
    </section>
  );
}
