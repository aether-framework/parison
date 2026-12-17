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
 * Shows what is different once the scene is over.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import { CornerDownRight, Plus } from "lucide-react";
import type { ReactElement } from "react";

import { addStep } from "../edit/steps.ts";
import type { StartPlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import type { CastMemberJson } from "../scene/document.ts";
import { Row } from "./Row.tsx";

/** The type of a step that changes something of the game. */
const CHANGE = "core.cutscene:change";

/**
 * Lists the steps that change something of the game, and who stays where the scene leaves them.
 *
 * @param props - the scene
 * @returns the row
 */
export function Afterward({ scene, kinds, canEdit, edit, say, nameOf, here, openDetails }: StartPlaceProps): ReactElement {
  const t = messages.useT();
  const steps = scene.steps.filter((step) => isObject(step));
  const changes = steps.filter((step) => step.step?.$payload === CHANGE);
  // Nobody here knows what a step of a module that is not there changes.
  const unknown = steps.filter((step) => typeof step.step?.$payload === "string" && !kinds.has(step.step.$payload));
  const stays = scene.cast.filter((member) => isObject(member) && (member as CastMemberJson & { readonly after?: unknown }).after === "stays");
  const count = changes.length + stays.length;
  const go = (step: string): void => {
    here.mark([step]);
    openDetails();
  };
  const add = (): void => {
    const id = stableId();
    if (edit(addStep({ id, step: { $payload: CHANGE, version: kinds.get(CHANGE)?.version ?? 1, data: {} } }, {})) === null) go(id);
  };
  return (
    <Row icon={CornerDownRight} label={t("start.afterward")} value={count === 0 ? t("start.nothing") : t("start.changes", { count })} open={count === 0} first={false}>
      {changes.length === 0 && unknown.length === 0 && stays.length === 0 ? <p className="text-caption max-w-prose text-text-secondary">{t("start.nothingHint")}</p> : null}
      <ul className="flex flex-col gap-1 empty:hidden">
        {[...changes, ...unknown].map((step) => (
          <li key={step.id}>
            <Button type="button" variant="link" size="sm" className="h-auto max-w-full py-1 text-start whitespace-normal" onClick={() => go(step.id)}>
              {changes.includes(step) ? say(step) : t("start.unknown", { step: say(step) })}
            </Button>
          </li>
        ))}
        {stays.map((member) => (
          <li key={`stays-${member.id}`} className="text-ui text-foreground">
            {t("start.stays", { name: nameOf(member.id).text })}
          </li>
        ))}
      </ul>
      {canEdit ? (
        <Button type="button" variant="secondary" size="sm" className="self-start" onClick={add}>
          <Plus aria-hidden />
          {t("start.addChange")}
        </Button>
      ) : null}
    </Row>
  );
}
