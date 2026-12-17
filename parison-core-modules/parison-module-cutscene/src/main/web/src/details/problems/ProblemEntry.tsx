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
 * One thing that is broken, with the ways out.
 *
 * @packageDocumentation
 */

import { Button, Combobox } from "@parison/ui";
import { CircleAlert, Lock, OctagonX, TriangleAlert } from "lucide-react";
import type { LucideIcon } from "lucide-react";
import type { ReactElement } from "react";

import { changeStart, moveSteps } from "../../edit/steps.ts";
import type { PlaceProps } from "../../frame/places.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { changeMember, removeMember } from "../../start/cast.ts";
import { changeData } from "../kindData.ts";
import { adoptStranger, safeFlashes } from "./problems.ts";
import type { Problem } from "./problems.ts";

/** The sign of each kind of problem; what is not listed is broken. */
const SIGNS: Partial<Record<Problem["is"], LucideIcon>> = { module: Lock, start: TriangleAlert, flash: TriangleAlert, flashTogether: TriangleAlert, twice: CircleAlert, loose: CircleAlert };

/** The properties of {@link ProblemEntry}. */
export interface ProblemEntryProps extends Pick<PlaceProps, "scene" | "kinds" | "canEdit" | "edit" | "nameOf"> {
  /** The problem. */
  readonly problem: Problem;
  /** Shows a step, where the whole scene is listed. */
  readonly onShow?: (step: string) => void;
  /** Opens somebody in the cast. */
  readonly onPerson: (member: string) => void;
}

/**
 * Says what is broken and offers one way out for every step it touches.
 *
 * @param props - the problem
 * @returns the entry
 */
export function ProblemEntry({ problem, scene, kinds, canEdit, edit, nameOf, onShow, onPerson }: ProblemEntryProps): ReactElement {
  const t = messages.useT();
  const Sign = SIGNS[problem.is] ?? OctagonX;
  const { about = "" } = problem;
  const [first] = problem.steps;
  const named = nameOf(about).text;
  const ways = problem.is === "character_missing" || problem.is === "character_unreadable" ? t("problems.characterWays") : problem.is === "map" || problem.is === "place" || problem.is === "module" ? t(`problems.${problem.is}Ways`) : null;
  const flash = scene.steps.find((step) => isObject(step) && step.id === first);
  return (
    <div className="flex items-start gap-2">
      <Sign aria-hidden className={problem.is === "module" ? "mt-0.5 size-4 shrink-0 text-text-secondary" : "mt-0.5 size-4 shrink-0 text-state-problem-text"} />
      <div className="flex min-w-0 flex-1 flex-col items-start gap-1.5">
        <p className="text-ui text-foreground">{t(`problems.${problem.is}`, problem.is === "module" ? { module: about } : { name: named })}</p>
        {ways === null ? null : <p className="text-caption text-text-secondary">{ways}</p>}
        <div className="flex flex-wrap items-center gap-2 empty:hidden">
          {canEdit && problem.is === "stranger" ? (
            <Combobox aria-label={t("problems.takeOver")} placeholder={t("problems.takeOver")} value={null} emptyText={t("cast.nobody")} className="w-44" options={scene.cast.filter((member) => isObject(member)).map((member) => ({ value: member.id, label: nameOf(member.id).text }))} onValueChange={(to) => void edit(adoptStranger(about, to, kinds))} />
          ) : null}
          {canEdit && (problem.is === "character_missing" || problem.is === "character_unreadable") ? (
            <>
              <Button type="button" variant="secondary" size="sm" onClick={() => onPerson(about)}>
                {t("problems.chooseOther")}
              </Button>
              <Button type="button" variant="secondary" size="sm" onClick={() => void edit(changeMember(about, "who", { extra: t("problems.standInName") }))}>
                {t("problems.standIn")}
              </Button>
            </>
          ) : null}
          {canEdit && problem.is === "twice" && problem.keep !== undefined ? (
            <Button type="button" variant="secondary" size="sm" onClick={() => void edit(removeMember(about, { steps: "to", to: problem.keep ?? "" }, kinds))}>
              {t("problems.merge")}
            </Button>
          ) : null}
          {canEdit && problem.is === "loose" && first !== undefined ? (
            <Button type="button" variant="secondary" size="sm" onClick={() => void edit(moveSteps([first], {}))}>
              {t("problems.toEnd")}
            </Button>
          ) : null}
          {canEdit && problem.is === "start" && first !== undefined ? (
            <Button type="button" variant="secondary" size="sm" onClick={() => void edit(changeStart(first, null))}>
              {t("problems.inTurn")}
            </Button>
          ) : null}
          {canEdit && (problem.is === "flash" || problem.is === "flashTogether") && flash !== undefined ? (
            <Button type="button" variant="secondary" size="sm" onClick={() => void edit(changeData(flash.id, "core.cutscene:flash", { path: ["times"], value: problem.times ?? safeFlashes(flash) }))}>
              {t("problems.calmer")}
            </Button>
          ) : null}
          {onShow === undefined || first === undefined ? null : (
            <Button type="button" size="sm" variant="tertiary" className="first:-ms-3" onClick={() => onShow(first)}>
              {problem.steps.length === 1 ? t("problems.show") : t("problems.used", { count: problem.steps.length })}
            </Button>
          )}
        </div>
      </div>
    </div>
  );
}
