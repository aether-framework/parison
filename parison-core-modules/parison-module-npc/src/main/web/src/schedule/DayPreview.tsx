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
 * The answer to "what does this character do on this day?": the plan followed or why there is none, what happens
 * then, the stops that are missed, and the explanation of how the plan was chosen, line by line.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet } from "@parison/module-sdk";
import { Check, CircleAlert, CircleHelp, LoaderCircle, Minus } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import { useSchedule } from "./context.ts";
import { DayWalk } from "./DayWalk.tsx";
import { scheduleMessages } from "./messages.ts";
import { findPlan } from "./model/schedule.ts";
import { reusedNames } from "./model/targets.ts";
import type { ExplainLineJson, SimulatedDayJson, TruthJson } from "./model/wire.ts";
import type { DaySimulation } from "./simulation.ts";

/** The editor's strings. */
type Words = ReturnType<typeof scheduleMessages.useT>;

/**
 * Says which plan the day follows, or why none, and what happens then.
 *
 * @param props - the summary's properties
 * @returns the summary
 */
function Summary(props: { readonly day: SimulatedDayJson }): ReactElement {
  const { day } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const set = context.value.planSets.find((each) => each.id === day.planSet);
  const sentences: string[] = [];
  if (day.plan !== undefined && day.plan !== null) {
    const plan = findPlan(context.value, day.plan);
    sentences.push(t("day.follows", { name: context.name, plan: plan?.name ?? "", set: set?.name ?? "" }));
    const last = day.reused.at(-1);
    if (last !== undefined) {
      const [document = "", planId = ""] = last.split("#");
      const names = reusedNames({ character: { document }, plan: planId }, context.value, context.name, context.owners, context.env);
      if (names !== undefined) sentences.push(t("day.followsThrough", { target: t("plan.reuseOf", names) }));
    }
  } else {
    switch (day.noPlan) {
      case "NO_PLAN":
        sentences.push(t("day.noPlan.NO_PLAN", { set: set?.name ?? "" }));
        break;
      case "REUSE_CYCLE":
        sentences.push(t("day.noPlan.REUSE_CYCLE"));
        break;
      case "REUSE_MISSING":
        sentences.push(t("day.noPlan.REUSE_MISSING"));
        break;
      default:
        sentences.push(t("day.noPlan.NO_PLAN_SET"));
    }
    sentences.push(day.outcome === "ABSENT" ? t("day.outcome.ABSENT", { name: context.name }) : t("day.outcome.STAY_HOME", { name: context.name }));
  }
  const loose = day.misses.filter((miss) => miss.stop === undefined || miss.stop === null);
  return (
    <div className="flex flex-col gap-1.5">
      <p className="text-ui text-foreground">{sentences.join(" ")}</p>
      {loose.map((miss) => (
        <p key={miss.reason} className="flex items-center gap-1.5 text-caption text-state-problem-text">
          <CircleAlert aria-hidden className="size-3.5" />
          {t(`stop.miss.${miss.reason}`)}
        </p>
      ))}
    </div>
  );
}

/**
 * Shows whether a line of the explanation holds, by icon and word.
 *
 * @param props - the mark's properties
 * @returns the mark
 */
function Truth(props: { readonly truth: TruthJson; readonly t: Words }): ReactElement {
  const { truth, t } = props;
  const icon = truth === "TRUE" ? <Check aria-hidden className="size-3.5 text-primary" /> : truth === "FALSE" ? <Minus aria-hidden className="size-3.5" /> : <CircleHelp aria-hidden className="size-3.5" />;
  return (
    <span className="flex shrink-0 items-center gap-1 text-caption text-text-secondary">
      {icon}
      {t(`day.truth.${truth}`)}
    </span>
  );
}

/**
 * The explanation, one line per step, indented by how deep the step lies.
 *
 * @param props - the explanation's properties
 * @returns the explanation
 */
function Explanation(props: { readonly lines: readonly ExplainLineJson[] }): ReactElement {
  const { lines } = props;
  const t = scheduleMessages.useT();
  const id = useId();
  return (
    <div className="flex flex-col gap-2">
      <h4 id={id} className="text-sm font-medium text-foreground">
        {t("day.why")}
      </h4>
      <ol aria-labelledby={id} className="flex flex-col gap-1">
        {lines.map((line, index) => (
          // The lines have no identity of their own; their order is the explanation.
          <li key={index} className="flex items-baseline justify-between gap-3 text-ui" style={{ paddingInlineStart: `${line.depth}rem` }}>
            <span className={line.truth === "FALSE" ? "text-text-secondary" : "text-foreground"}>{line.text}</span>
            {line.truth !== undefined && line.truth !== null && <Truth truth={line.truth} t={t} />}
          </li>
        ))}
      </ol>
    </div>
  );
}

/** The properties of {@link DayPreview}. */
export interface DayPreviewProps {
  /** The worked-out day. */
  readonly simulation: DaySimulation;
  /** Whether the shared clock is there. */
  readonly clock: boolean;
}

/**
 * The day the shared clock shows, worked out from the stored schedule.
 *
 * @param props - the preview's properties
 * @returns the preview
 */
export function DayPreview(props: DayPreviewProps): ReactElement {
  const { simulation, clock } = props;
  const context = useSchedule();
  const t = scheduleMessages.useT();
  const id = useId();
  return (
    <aside aria-labelledby={id} className="flex flex-col gap-4 rounded-xl bg-muted p-5">
      <div className="flex flex-col gap-1">
        <h3 id={id} className="text-heading text-foreground">
          {t("day.question", { name: context.name })}
        </h3>
        <p className="text-caption text-text-secondary">{clock ? t("day.hint") : t("day.noClock")}</p>
      </div>
      {clock && <ProvidedOutlet slot="core.world/time-control@1" props={{ compact: true }} />}
      <div aria-live="polite" className="flex flex-col gap-4">
        {simulation.status === "failed" && (
          <p className="flex items-center gap-1.5 text-caption text-state-problem-text">
            <CircleAlert aria-hidden className="size-3.5" />
            {t("day.failed", { message: simulation.error ?? "" })}
          </p>
        )}
        {simulation.day === null ? (
          simulation.status === "checking" && (
            <p className="flex items-center gap-1.5 text-caption text-text-secondary">
              <LoaderCircle aria-hidden className="size-3.5 motion-safe:animate-spin" />
              {t("day.checking")}
            </p>
          )
        ) : (
          <Summary day={simulation.day} />
        )}
      </div>
      {simulation.day !== null && simulation.day.spans.length > 0 && <DayWalk day={simulation.day} />}
      {simulation.lines.length > 0 && (
        <div aria-live="polite">
          <Explanation lines={simulation.lines} />
        </div>
      )}
    </aside>
  );
}
