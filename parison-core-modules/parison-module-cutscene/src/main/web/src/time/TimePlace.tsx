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
 * What happens one after the other and what at once.
 *
 * @packageDocumentation
 */

import { useLanguage } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { ChevronDown, ChevronUp, WifiOff } from "lucide-react";
import { useMemo } from "react";
import type { ReactElement } from "react";

import type { StepKindJson } from "../api.ts";
import type { TimePlaceProps } from "../frame/places.ts";
import { standings } from "../here/order.ts";
import { messages } from "../messages.ts";
import { useClock } from "../preview/clock/previewClock.ts";
import type { OutlineStep } from "../scene/outline.ts";
import { layoutOf } from "./layout.ts";
import { Strip } from "./Strip.tsx";

/**
 * Tells whether the game waits for the player at a step.
 *
 * @param row - the step
 * @param kinds - the kinds by type
 * @returns whether it does
 */
export function waits(row: OutlineStep, kinds: ReadonlyMap<string, StepKindJson>): boolean {
  return kinds.get(row.step.step?.$payload ?? "")?.length.kind === "until-player";
}

/**
 * Shows the timing as one line, or unfolded as the strip: the steps to scale, one row per person and kind of thing.
 *
 * @param props - the scene
 * @returns the timing
 */
export function TimePlace(props: TimePlaceProps): ReactElement {
  const t = messages.useT();
  const language = useLanguage();
  const { scene, outline, kinds, open, setOpen, clock } = props;
  const all = useMemo(() => [...standings(outline).values()].map((each) => each.row), [outline]);
  const waiting = useMemo(() => all.filter((row) => waits(row, kinds)).length, [all, kinds]);
  const timeline = useClock(clock, (state) => state.timeline);
  const offline = useClock(clock, (state) => (state.status === "offline" ? state.asOf : null));
  const elsewhere = useMemo(() => layoutOf(timeline, scene).elsewhere.length, [timeline, scene]);
  return (
    <section aria-label={t("time.label")} className="flex min-h-0 flex-1 flex-col">
      <div className="flex shrink-0 items-center gap-3 px-4 py-1">
        <p className="text-caption min-w-0 flex-1 truncate text-text-secondary tabular-nums">
          {t("time.steps", { count: all.length })}
          {waiting === 0 ? null : ` · ${t("time.waits", { count: waiting })}`}
          {open && elsewhere > 0 ? ` · ${t("time.elsewhere", { count: elsewhere })}` : null}
        </p>
        {open && offline !== null ? (
          <p className="text-caption flex shrink-0 items-center gap-1 text-text-secondary">
            <WifiOff aria-hidden className="size-3.5" />
            {t("time.asOf", { time: new Date(offline).toLocaleTimeString(language, { hour: "2-digit", minute: "2-digit" }) })}
          </p>
        ) : null}
        <Button variant="tertiary" size="sm" aria-expanded={open} onClick={() => setOpen(!open)}>
          {t(open ? "time.hide" : "time.show")}
          {open ? <ChevronDown aria-hidden /> : <ChevronUp aria-hidden />}
        </Button>
      </div>
      {open ? <Strip {...props} /> : null}
    </section>
  );
}
