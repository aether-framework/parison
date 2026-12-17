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
 * Asks when the scene starts.
 *
 * @packageDocumentation
 */

import { Checkbox, Combobox, Label, Select } from "@parison/ui";
import { Flag } from "lucide-react";
import { useId } from "react";
import type { ReactElement } from "react";

import { Hint } from "../details/editors/Hint.tsx";
import { DocumentPicker } from "../details/editors/simple.tsx";
import { SpotEditor } from "../details/editors/SpotEditor.tsx";
import { ConditionEditor } from "../details/editors/world.tsx";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import { Row } from "./Row.tsx";
import { changeTrigger, chooseTrigger, isTriggerKind, openIn, TRIGGERS, triggerOf } from "./trigger.ts";
import { documentOf, sceneMap } from "./useMaps.ts";

/** The choice of nothing yet. */
const OPEN = "open";

/** The type of document a scene can come after. */
const SCENES = ["core.cutscene:scene"];

/**
 * Asks when the scene starts.
 *
 * @param props - the scene
 * @returns the question
 */
export function TriggerQuestion({ id, scene, canEdit, edit, nameOf }: PlaceProps): ReactElement {
  const t = messages.useT();
  const field = useId();
  const now = triggerOf(scene);
  const kind = now?.kind ?? OPEN;
  const strange = now !== null && !isTriggerKind(now.kind);
  const missing = now === null ? null : openIn(now);
  const put = (what: "place" | "who" | "scene" | "when" | "once", value: unknown): void => void edit(changeTrigger(kind, what, value));
  const cast = scene.cast.filter((member) => isObject(member) && typeof member.id === "string" && !(isObject(member.who) && member.who.player === true));
  const who = typeof now?.who === "string" ? now.who : null;
  const said = now === null ? t("start.undecided") : strange ? t("trigger.strange") : `${t(`trigger.${now.kind as (typeof TRIGGERS)[number]}`)}${missing === null ? "" : ` (${t("trigger.missing")})`}`;
  return (
    <Row icon={Flag} label={t("start.startsWhen")} value={said} open={now === null || missing !== null} first={false}>
      <Select
        className="h-9 w-full max-w-80"
        aria-label={t("trigger.question")}
        disabled={!canEdit}
        value={kind}
        options={[{ value: OPEN, label: t("start.undecided") }, ...(strange ? [{ value: kind, label: t("trigger.strange") }] : []), ...TRIGGERS.map((each) => ({ value: each, label: t(`trigger.${each}`) }))]}
        onValueChange={(picked) => {
          if (picked === kind) return;
          edit(chooseTrigger(isTriggerKind(picked) ? picked : null));
        }}
      />
      {strange ? <Hint>{t("trigger.strangeHint")}</Hint> : null}
      {kind === "named" ? <p className="text-caption max-w-prose text-text-secondary">{t("trigger.namedHint")}</p> : null}
      {kind === "enter" ? (
        <SpotEditor id={`${field}-place`} label={t("trigger.place")} value={now?.place} map={sceneMap(scene)} scene={scene} nameOf={nameOf} ways={["place", "cell"]} readOnly={!canEdit} onChange={(spot) => put("place", spot)} onClear={() => put("place", undefined)} />
      ) : null}
      {kind === "talk" ? (
        <div className="flex max-w-80 flex-col gap-1">
          <Label htmlFor={`${field}-who`}>{t("trigger.who")}</Label>
          <Combobox
            id={`${field}-who`}
            value={who}
            disabled={!canEdit}
            placeholder={t("form.who")}
            emptyText={t("trigger.nobody")}
            className="w-full"
            options={[...(who === null || cast.some((member) => member.id === who) ? [] : [{ value: who, label: t("form.notInCast"), disabled: true }]), ...cast.map((member) => ({ value: member.id, label: nameOf(member.id).text }))]}
            onValueChange={(picked) => put("who", picked)}
          />
        </div>
      ) : null}
      {kind === "after" ? (
        <div className="flex max-w-80 flex-col gap-1">
          <Label htmlFor={`${field}-scene`}>{t("trigger.scene")}</Label>
          <DocumentPicker id={`${field}-scene`} types={SCENES} value={documentOf(now?.scene)} except={id} readOnly={!canEdit} onChange={(document) => put("scene", document === null ? undefined : { document })} />
        </div>
      ) : null}
      {now === null || strange ? null : (
        <>
          <ConditionEditor value={now.when} question={t("trigger.when")} readOnly={!canEdit} onChange={(when) => put("when", when)} onClear={() => put("when", undefined)} />
          <div className="flex items-start gap-2">
            <Checkbox id={`${field}-once`} checked={now.once === true} disabled={!canEdit} onCheckedChange={(on) => put("once", on === true ? true : undefined)} />
            <Label htmlFor={`${field}-once`}>{t("trigger.once")}</Label>
          </div>
        </>
      )}
    </Row>
  );
}
