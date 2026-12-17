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
 * The fields for what somebody shows: a facial expression and an action.
 *
 * @packageDocumentation
 */

import { useProjectWork, useService } from "@parison/module-sdk";
import type { FieldEditorProps, Loadable } from "@parison/module-sdk";
import { Combobox, IconButton } from "@parison/ui";
import type { Figure } from "@parison-api/core.npc";
import { X } from "lucide-react";
import { useSyncExternalStore } from "react";
import type { ReactElement } from "react";

import { messages } from "../../messages.ts";
import { isObject } from "../../scene/document.ts";
import { characterOf, memberOf } from "../../start/cast.ts";
import { useCharacter } from "../../start/useWho.ts";
import { useFormScene } from "./form.ts";
import { Hint } from "./Hint.tsx";

/**
 * Returns the character of the one a step is about.
 *
 * @param field - the field of the step that names them
 * @returns the character document's id, or `null` for somebody without one
 */
function useDoer(field: "speaker" | "who"): string | null {
  const { scene, step } = useFormScene();
  return characterOf(memberOf(scene, isObject(step.step?.data) ? step.step.data[field] : undefined));
}

/**
 * Picks the face somebody makes while they speak, out of the faces their character has.
 *
 * @param props - the field
 * @returns the field
 */
export function ExpressionField({ value, onChange, onClear, id, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  const character = useDoer("speaker");
  const found = useCharacter(character);
  const work = useProjectWork();
  const now = isObject(value) && typeof value.expression === "string" ? value.expression : null;
  // An expression belongs to the cast of the project, which every character of it shares.
  const cast = isObject(value) && isObject(value.cast) ? value.cast : work.documents.filter((each) => each.module === "core.npc" && each.type === "cast").map((each) => ({ document: each.id }))[0];
  const faces = found?.state === "ready" ? found.value.expressions : [];
  const known = faces.some((each) => each.id === now);
  if (now === null && character === null) return <Hint>{t("form.faceNeedsCharacter")}</Hint>;
  if (now === null && found?.state === "ready" && faces.length === 0) return <Hint>{t("form.noFaces", { name: found.value.name })}</Hint>;
  return (
    <div className="flex flex-col gap-1">
      <Clearable shown={now !== null && !readOnly} onClear={onClear}>
        <Combobox
          id={id}
          value={now}
          options={[...(now === null || known ? [] : [{ value: now, label: t(found?.state === "loading" ? "speaker.loading" : "form.otherFace"), disabled: true }]), ...faces.map((each) => ({ value: each.id, label: each.name ?? t("form.unnamed") }))]}
          placeholder={t("form.usualFace")}
          emptyText={t(found?.state === "ready" ? "form.nothingFits" : "form.charactersFailed")}
          disabled={readOnly || cast === undefined}
          className="min-w-0 flex-1"
          onValueChange={(expression) => {
            if (expression !== now && cast !== undefined) onChange({ cast, expression });
          }}
        />
      </Clearable>
      {now !== null && !known && (character === null || found?.state === "ready") ? <Hint problem>{t("form.otherFaceHint")}</Hint> : null}
      {found !== null && found.state !== "ready" && found.state !== "loading" ? <Hint problem>{t(found.state === "absent" ? "speaker.absent" : `speaker.${found.state}`)}</Hint> : null}
    </div>
  );
}

/**
 * Listens to nothing.
 *
 * @returns a function that does nothing
 */
const NEVER = (): (() => void) => () => undefined;

/**
 * Returns the figure of a character and follows it.
 *
 * @param character - the character document's id, or `null` for nobody
 * @returns where it stands, or `null` for nobody
 */
function useFigure(character: string | null): Loadable<Figure> | null {
  const service = useService("core.npc/characters@1", "^1.0");
  return useSyncExternalStore<Loadable<Figure> | null>(service?.subscribe ?? NEVER, () => (character === null ? null : (service?.figure(character) ?? null)));
}

/**
 * Picks what somebody does, out of what their figure can do; for a stand-in the action is a word of its own.
 *
 * @param props - the field
 * @returns the field
 */
export function ActionField({ value, onChange, onClear, id, readOnly }: FieldEditorProps): ReactElement {
  const t = messages.useT();
  const character = useDoer("who");
  const figure = useFigure(character);
  const can = figure?.state === "ready" ? figure.value.animations : [];
  const now = typeof value === "string" ? value : null;
  const strange = now !== null && !can.some((each) => each.key === now);
  return (
    <div className="flex flex-col gap-1">
      <Clearable shown={now !== null && !readOnly} onClear={onClear}>
        <Combobox
          id={id}
          value={now}
          options={[...(strange ? [{ value: now, label: now }] : []), ...can.map((each) => ({ value: each.key, label: each.name }))]}
          acceptTyped={(text) => (text.trim() === "" ? null : text.trim())}
          placeholder={t("form.whatDone")}
          emptyText={t("form.typeAction")}
          disabled={readOnly}
          className="min-w-0 flex-1"
          onValueChange={(action) => {
            if (action !== now) onChange(action);
          }}
        />
      </Clearable>
      {strange && figure?.state === "ready" && can.length > 0 ? <Hint problem>{t("form.cannotDo")}</Hint> : null}
      {character === null ? <Hint>{t("form.actionOfStandIn")}</Hint> : null}
      {figure?.state === "failed" ? <Hint problem>{t("form.charactersFailed")}</Hint> : null}
    </div>
  );
}

/** The properties of {@link Clearable}. */
interface ClearableProps {
  /** Whether there is something to take away. */
  readonly shown: boolean;
  /** Takes it away. */
  readonly onClear: () => void;
  /** The control. */
  readonly children: ReactElement;
}

/**
 * Puts a button that takes the choice away next to a control.
 *
 * @param props - the control
 * @returns the row
 */
export function Clearable({ shown, onClear, children }: ClearableProps): ReactElement {
  const t = messages.useT();
  return (
    <div className="flex min-w-0 items-center gap-1">
      {children}
      {shown ? <IconButton size="compact" label={t("form.clear")} icon={<X aria-hidden />} onClick={onClear} /> : null}
    </div>
  );
}
