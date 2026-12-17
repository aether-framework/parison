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
 * How much is open or broken in the scene, the list of it, and the way from one to the next.
 *
 * @packageDocumentation
 */

import { Button, Popover } from "@parison/ui";
import { CircleAlert, CircleDashed } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import type { ReactElement } from "react";

import type { PlaceProps } from "../../frame/places.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { focusStep, goToPerson } from "./goTo.ts";
import { ProblemEntry } from "./ProblemEntry.tsx";
import { useAsked } from "./texts.ts";
import type { Found } from "./useProblems.ts";

/** The properties of {@link ProblemsButton}. */
export interface ProblemsButtonProps extends PlaceProps {
  /** What is open and broken. */
  readonly found: Found;
  /** Opens the details of the marked step. */
  readonly openDetails: () => void;
}

/**
 * Shows how much there is to look at. F8 goes to the next one, broken things first.
 *
 * @param props - what was found
 * @returns the button, or nothing for a finished scene
 */
export function ProblemsButton(props: ProblemsButtonProps): ReactElement | null {
  const { found, openDetails, here, scene, say } = props;
  const { holes, problems } = found;
  const t = messages.useT();
  const asked = useAsked(props);
  const [open, setOpen] = useState(false);
  const [said, setSaid] = useState("");
  // Set while the list closes because the person goes somewhere, so that the keyboard goes there and not back.
  const leaving = useRef(false);
  const show = (step: string, at?: string): void => {
    leaving.current = open;
    setOpen(false);
    here.mark([step]);
    openDetails();
    focusStep(step, at);
  };
  const last = useRef<string | null>(null);
  const next = useRef<() => void>(() => undefined);
  useEffect(() => {
    next.current = () => {
      const all = [
        ...problems.flatMap((problem) => problem.steps.slice(0, 1).map((step) => ({ key: problem.id, step, text: t(`problems.${problem.is}`, { name: props.nameOf(problem.about).text, module: problem.about ?? "" }), at: undefined }))),
        ...holes.flatMap((hole) => (hole.step === null ? [] : [{ key: `${hole.step} ${hole.field}`, step: hole.step, text: asked(hole), at: hole.field }])),
      ];
      const at = all[(all.findIndex((each) => each.key === last.current) + 1) % Math.max(1, all.length)];
      if (at === undefined) return setSaid(t("problems.none"));
      last.current = at.key;
      setSaid(at.text);
      show(at.step, at.at);
    };
  });
  useEffect(() => {
    const onKey = (event: KeyboardEvent): void => {
      if (event.key !== "F8" || event.defaultPrevented || document.querySelector("[role=dialog]") !== null) return;
      event.preventDefault();
      next.current();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);
  const words = (step: string): string => {
    const there = scene.steps.find((each) => isObject(each) && each.id === step);
    return there === undefined ? "" : say(there);
  };
  return (
    <>
      <span role="status" className="sr-only">
        {said}
      </span>
      {holes.length === 0 && problems.length === 0 ? null : (
        <Popover.Root open={open} onOpenChange={setOpen}>
          <Popover.Trigger asChild>
            <Button type="button" variant="tertiary" size="sm" className="shrink-0">
              {problems.length === 0 ? null : (
                <span className="flex items-center gap-1 text-state-problem-text">
                  <CircleAlert aria-hidden />
                  {t("problems.count", { count: problems.length })}
                </span>
              )}
              {holes.length === 0 ? null : (
                <span className="flex items-center gap-1 text-state-missing-text">
                  <CircleDashed aria-hidden />
                  {t("problems.open", { count: holes.length })}
                </span>
              )}
            </Button>
          </Popover.Trigger>
          <Popover.Content
            onCloseAutoFocus={(event) => {
              if (leaving.current) event.preventDefault();
              leaving.current = false;
            }}
            align="end" aria-label={t("problems.label")} className="flex max-h-[60vh] w-96 max-w-[calc(100vw-2rem)] flex-col gap-4 overflow-y-auto">
            {problems.map((problem) => (
              <ProblemEntry key={problem.id} {...props} problem={problem} onShow={show} onPerson={(member) => {
                leaving.current = true;
                setOpen(false);
                goToPerson(here, member);
              }} />
            ))}
            {holes.length === 0 ? null : (
              <section className="flex flex-col gap-1">
                <h2 className="text-ui font-medium text-foreground">{t("problems.holes")}</h2>
                <p className="text-caption text-text-secondary">{t("problems.holesHint")}</p>
                <ul className="flex flex-col">
                  {holes.map((hole) => (
                    <li key={`${hole.step ?? ""} ${hole.field}`}>
                      {hole.step === null ? (
                        <p className="text-ui py-1 text-foreground">{t("problems.at", { step: t("start.startsWhen"), field: asked(hole) })}</p>
                      ) : (
                        <Button type="button" variant="link" size="sm" className="h-auto min-h-6 max-w-full py-1 text-start whitespace-normal" onClick={() => show(hole.step ?? "", hole.field)}>
                          {t("problems.at", { step: words(hole.step), field: asked(hole) })}
                        </Button>
                      )}
                    </li>
                  ))}
                </ul>
              </section>
            )}
          </Popover.Content>
        </Popover.Root>
      )}
    </>
  );
}
