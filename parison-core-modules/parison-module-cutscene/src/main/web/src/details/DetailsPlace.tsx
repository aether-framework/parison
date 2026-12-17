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
 * Everything about one step.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { Checkbox, cn, IconButton, Input, Label, Textarea } from "@parison/ui";
import { X } from "lucide-react";
import { useId, useState } from "react";
import type { ReactElement } from "react";

import { CHOICE, answersOf } from "../edit/answers.ts";
import { stepsIn } from "../edit/place.ts";
import { joined } from "../edit/scene.ts";
import { startOf } from "../edit/start.ts";
import { apart, changeField, changeProperty, together } from "../edit/steps.ts";
import type { DetailsPlaceProps } from "../frame/places.ts";
import { useHere } from "../here/here.ts";
import { castFor, speakerOf } from "../list/speaker.ts";
import { SpeakerPicker } from "../list/SpeakerPicker.tsx";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import { LineText } from "../texts/LineText.tsx";
import { answerTextOf, textOf } from "../texts/sceneTexts.ts";
import { keptOf } from "../texts/useSceneTexts.tsx";
import { StepNotice } from "./problems/StepNotice.tsx";
import { StepForm } from "./StepForm.tsx";
import { StepTiming } from "./StepTiming.tsx";

/** The longest pause in seconds. */
const MOST_SECONDS = 600;

/**
 * Shows what a step does and lets a person change it.
 *
 * @param props - the step
 * @returns the details
 */
export function DetailsPlace(props: DetailsPlaceProps): ReactElement {
  const t = messages.useT();
  const heading = useId();
  const field = useId();
  const { step, scene, canEdit, edit, texts, size, here } = props;
  const marked = useHere(here, (state) => state.steps.length);
  const type = step.step?.$payload;
  const data = isObject(step.step?.data) ? step.step.data : {};
  const first = stepsIn(scene.steps, step.in)[0]?.id === step.id;
  const joins = startOf(step) !== null;
  return (
    <section
      aria-labelledby={heading}
      data-details=""
      onKeyDown={(event) => {
        if (event.key !== "Escape" || event.nativeEvent.isComposing || event.defaultPrevented) return;
        event.preventDefault();
        event.stopPropagation();
        props.close();
      }}
      className={cn(
        "flex min-w-0 flex-col gap-4",
        size === "wide" && "w-80 shrink-0 overflow-y-auto border-s border-border px-5 py-4",
        size === "laptop" && "border-t border-border pt-3 pb-2",
        size === "narrow" && "max-h-[60%] shrink-0 overflow-y-auto border-t border-border px-4 py-3",
      )}
    >
      <div className="flex items-start gap-2">
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <h2 id={heading} className={size === "laptop" ? "text-ui font-medium text-foreground" : "text-heading text-foreground"}>
            {t("details.label")}
          </h2>
          {size === "laptop" ? null : <p className="text-ui break-words text-text-secondary">{props.say(step)}</p>}
          {marked > 1 ? <p className="text-caption text-text-secondary">{t("details.marked", { count: marked })}</p> : null}
        </div>
        <IconButton size="compact" label={t("details.close")} icon={<X aria-hidden />} onClick={props.close} />
      </div>
      <StepNotice {...props} />
      {type === "core.cutscene:line" && size !== "laptop" ? (
        <div className="flex flex-col gap-1">
          <span className="-ms-2 self-start">
            <SpeakerPicker
              speaker={speakerOf(step)}
              cast={scene.cast}
              nameOf={props.nameOf}
              onPick={(speaker) => {
                const cast = castFor(scene, speaker, stableId);
                const change = changeField(step.id, "speaker", cast.id);
                edit(cast.edits.length === 0 ? change : joined([...cast.edits, change]));
              }}
              onLost={keptOf(texts).keepName}
              onDone={() => undefined}
            />
          </span>
          <LineText name={textOf(step.id)} texts={texts} label={t("details.words")} placeholder={t("list.noWords")} canEdit={canEdit} />
        </div>
      ) : null}
      {type === CHOICE && size !== "laptop"
        ? answersOf(step).map((answer, index) => (
            <div key={answer.id} className="flex flex-col gap-1">
              <span className="text-caption text-text-secondary">{t("list.answerWords", { number: index + 1 })}</span>
              <LineText name={answerTextOf(step.id, answer.id)} texts={texts} label={t("list.answerWords", { number: index + 1 })} placeholder={t("list.answerPlaceholder")} canEdit={canEdit} />
            </div>
          ))
        : null}
      {type === "core.cutscene:wait" ? <Seconds millis={typeof data.millis === "number" ? data.millis : 0} canEdit={canEdit} onChange={(millis) => void edit(changeField(step.id, "millis", millis))} /> : null}
      {type === "core.cutscene:wait" ? null : <StepForm scene={scene} step={step} kinds={props.kinds} canEdit={canEdit} edit={edit} nameOf={props.nameOf} />}
      <div className="flex items-start gap-2">
        <Checkbox id={`${field}-together`} checked={joins} disabled={!canEdit || (first && !joins)} onCheckedChange={(on) => void edit(on === true ? together(step.id) : apart(step.id))} />
        <div className="flex min-w-0 flex-col gap-0.5">
          <Label htmlFor={`${field}-together`}>{t("details.together")}</Label>
          {first && !joins ? <p className="text-caption text-text-secondary">{t("details.first")}</p> : null}
        </div>
      </div>
      <StepTiming scene={scene} step={step} kinds={props.kinds} canEdit={canEdit} edit={edit} say={props.say} />
      <div className="flex flex-col gap-1">
        <Label htmlFor={`${field}-note`}>{t("details.note")}</Label>
        <Textarea
          id={`${field}-note`}
          rows={2}
          readOnly={!canEdit}
          value={typeof step.note === "string" ? step.note : ""}
          placeholder={t("details.notePlaceholder")}
          onChange={(event) => {
            keptOf(texts).note(step.id, event.target.value);
            edit(changeProperty(step.id, "note", event.target.value === "" ? undefined : event.target.value));
          }}
          onBlur={() => keptOf(texts).note(step.id, null)}
          className="field-sizing-content max-h-60 min-h-14 resize-none"
        />
      </div>
    </section>
  );
}

/** The properties of {@link Seconds}. */
interface SecondsProps {
  /** How long now, in milliseconds. */
  readonly millis: number;
  /** Whether it can be changed. */
  readonly canEdit: boolean;
  /** Called with a new length in milliseconds. */
  readonly onChange: (millis: number) => void;
}

/**
 * How long a pause is, typed in seconds with a point or a comma.
 *
 * @param props - the length
 * @returns the field
 */
function Seconds({ millis, canEdit, onChange }: SecondsProps): ReactElement {
  const t = messages.useT();
  const id = useId();
  const [typed, setTyped] = useState<string | null>(null);
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id}>{t("details.pause")}</Label>
      <Input
        id={id}
        inputMode="decimal"
        readOnly={!canEdit}
        value={typed ?? String(millis / 1_000)}
        onChange={(event) => {
          setTyped(event.target.value);
          const seconds = Number(event.target.value.trim().replace(",", "."));
          if (event.target.value.trim() !== "" && seconds >= 0 && seconds <= MOST_SECONDS) onChange(Math.round(seconds * 1_000));
        }}
        onBlur={() => setTyped(null)}
        className="w-28 tabular-nums"
      />
    </div>
  );
}
