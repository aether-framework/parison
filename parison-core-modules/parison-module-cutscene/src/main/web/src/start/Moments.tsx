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
 * Moments to begin with: a few steps at once, which stay open where the person has to say who.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { Button } from "@parison/ui";
import type { ReactElement } from "react";

import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { addMoment, FIRST_MOMENTS, stepsOf } from "./moments.ts";

/**
 * Offers the first moments of an empty scene.
 *
 * @param props - the scene
 * @returns the chips
 */
export function Moments({ kinds, edit }: PlaceProps): ReactElement {
  const t = messages.useT();
  return (
    <div role="group" aria-label={t("moment.label")} className="flex flex-wrap items-center gap-2 px-4 pt-4">
      <span className="text-ui basis-full text-text-secondary">{t("moment.label")}</span>
      {FIRST_MOMENTS.map((moment) => (
        <Button key={moment} type="button" variant="secondary" size="sm" title={t(`moment.${moment}Hint`)} onClick={() => void edit(addMoment(stepsOf(moment, kinds, stableId)))}>
          {t(`moment.${moment}`)}
        </Button>
      ))}
    </div>
  );
}
