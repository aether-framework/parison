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
 * What is open and broken in the step on the screen.
 *
 * @packageDocumentation
 */

import { CircleDashed, Info } from "lucide-react";
import type { ReactElement } from "react";

import type { DetailsPlaceProps, PlaceProps } from "../../frame/places.ts";
import { messages } from "../../messages.ts";
import { goToPerson } from "./goTo.ts";
import { ProblemEntry } from "./ProblemEntry.tsx";
import { beginsUnseen } from "./problems.ts";
import { useAsked } from "./texts.ts";
import { useFoundIn } from "./useProblems.ts";

/**
 * Shows what is open and broken in a step.
 *
 * @param props - the step
 * @returns the notice, or nothing for a finished step
 */
export function StepNotice(props: DetailsPlaceProps): ReactElement | null {
  const { holes, problems: all } = useFoundIn(props.step.id);
  // The form below explains a step of a missing module itself.
  const problems = all.filter((problem) => problem.is !== "module");
  const asked = useAsked(props);
  const t = messages.useT();
  const unseen = beginsUnseen(props.scene, props.step);
  if (holes.length === 0 && problems.length === 0 && !unseen) return null;
  return (
    <div className="flex flex-col gap-3">
      {holes.length === 0 ? null : (
        <p className="text-ui flex items-start gap-2 text-state-missing-text">
          <CircleDashed aria-hidden className="mt-0.5 size-4 shrink-0" />
          {holes.map(asked).join(" ")}
        </p>
      )}
      {unseen ? (
        <p className="text-caption flex items-start gap-2 text-text-secondary">
          <Info aria-hidden className="mt-0.5 size-4 shrink-0" />
          {t("problems.unseen")}
        </p>
      ) : null}
      {problems.map((problem) => (
        <ProblemEntry key={problem.id} {...props} problem={problem} onPerson={(member) => goToPerson(props.here, member)} />
      ))}
    </div>
  );
}

/** The properties of {@link StepSigns}. */
export interface StepSignsProps extends Pick<PlaceProps, "scene" | "kinds"> {
  /** The step. */
  readonly id: string;
}

/**
 * Says in a row of the list what is open in its step.
 *
 * @param props - the step
 * @returns the questions, or nothing
 */
export function StepSigns({ id, scene, kinds }: StepSignsProps): ReactElement | null {
  const { holes } = useFoundIn(id);
  const asked = useAsked({ scene, kinds });
  if (holes.length === 0) return null;
  return (
    <span className="text-caption flex items-center gap-1 text-state-missing-text">
      <CircleDashed aria-hidden className="size-3.5 shrink-0" />
      {holes.map(asked).join(" ")}
    </span>
  );
}
