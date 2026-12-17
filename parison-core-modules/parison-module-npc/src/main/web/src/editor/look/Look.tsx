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
 * The look and the daily routine of a character or archetype as sections of the editor. Both show what the document
 * resolves to: a character built on an archetype shows the archetype's look until "Customize", and "Use the
 * archetype's again" asks before it takes the own one away.
 *
 * @packageDocumentation
 */

import { useProblems } from "@parison/module-sdk";
import { useMemo } from "react";
import type { ReactElement } from "react";
import type { AssetRefJson } from "../../appearance/compose/compose.ts";
import { AppearanceStudio } from "../../appearance/studio/index.ts";
import type { AppearanceJson } from "../../appearance/studio/index.ts";
import { messages } from "../../messages.ts";
import { ProblemNotes } from "../../rig/ui/fields.tsx";
import { ScheduleEditor } from "../../schedule/index.ts";
import { useSpokenAspects } from "../aspects/spoken.ts";
import type { ScheduleJson } from "../../schedule/index.ts";
import type { JsonValue } from "../inherit/model/inheritance.ts";
import { SlotLine } from "../inherit/ui/Inherited.tsx";
import { sectionMessages } from "../inherit/ui/messages.ts";
import type { Place } from "../inherit/ui/model/guard.ts";
import type { SectionProps } from "../inherit/ui/section.ts";
import { useWholeSlot } from "../inherit/ui/WholeSlot.tsx";
import { withPortrait } from "./model/portraits.ts";
import { lookProblems } from "./model/problems.ts";
import { primaryHome } from "../basics/model/basics.ts";

/**
 * Shows and edits the look and the portraits, each inherited on its own. What the checks found at them, such as a rig
 * the game cannot use, stands above the studio, so it is read where the look is changed and before an export.
 *
 * @param props - the section's document, archetypes and access
 * @returns the section
 */
export function Look(props: SectionProps): ReactElement {
  const t = sectionMessages.useT();
  const tm = messages.useT();
  const describe = (place: Place): string => (place.startsWith("values/portraits") ? t("look.portraits") : place === "values/appearance" ? t("look.what") : t("look.whatPart"));
  const look = useWholeSlot(props, "appearance", tm("editor.look"), describe);
  const portraits = useWholeSlot(props, "portraits", tm("editor.look"), describe);
  const aspects = useSpokenAspects(props.resolution.aspects);
  const listing = useProblems(props.id);
  const problems = useMemo(() => lookProblems(listing.problems, props.id), [listing.problems, props.id]);
  return (
    <div className="flex flex-col gap-4">
      <SlotLine {...look.line} />
      <ProblemNotes problems={problems} />
      <AppearanceStudio
        value={look.value as unknown as AppearanceJson | undefined}
        onChange={(next) => look.replace(next as unknown as JsonValue)}
        portraits={(portraits.value ?? {}) as unknown as Readonly<Record<string, AssetRefJson>>}
        onPortraitsChange={portraits.readOnly ? undefined : (expression, portrait) => void portraits.change((current) => withPortrait(current, expression, portrait))}
        portraitsReadOnly={portraits.readOnly}
        portraitsNote={<SlotLine {...portraits.line} />}
        characterName={props.name}
        readOnly={look.readOnly}
        aspects={aspects}
      />
    </div>
  );
}

/**
 * The map of the character's main home as the schedule editor's `homeMap`, so a stop's place picker opens where the
 * character lives.
 *
 * @param props - the section's properties
 * @returns `{ homeMap }`, or nothing while the character has no home
 */
function homeMapOf(props: SectionProps): { readonly homeMap?: string } {
  const map = primaryHome(props.resolution.values.homes).at?.map.document;
  return map === undefined ? {} : { homeMap: map };
}

/**
 * Shows and edits the daily routine.
 *
 * @param props - the section's document, archetypes and access
 * @returns the section
 */
export function Day(props: SectionProps): ReactElement {
  const t = sectionMessages.useT();
  const tm = messages.useT();
  const day = useWholeSlot(props, "schedule", tm("editor.day"), (place) => (place === "values/schedule" ? t("look.day") : t("look.dayPart")));
  return (
    <div className="flex flex-col gap-4">
      <SlotLine {...day.line} />
      <ScheduleEditor
        value={day.value as unknown as ScheduleJson | undefined}
        onChange={(next, rename) =>
          rename === undefined
            ? day.replace(next as unknown as JsonValue)
            : day.change((stored) => (stored === undefined ? undefined : (rename(stored as unknown as ScheduleJson) as unknown as JsonValue)))
        }
        characterName={props.name}
        documentId={props.id}
        readOnly={day.readOnly}
        {...homeMapOf(props)}
      />
    </div>
  );
}
