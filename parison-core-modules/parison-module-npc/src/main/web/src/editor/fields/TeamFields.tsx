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
 * The team fields section: the fields the team defined in the cast, through the shared field form. A value the
 * character inherits shows as inherited with the archetype's name; an own value can be reset after a question.
 *
 * @packageDocumentation
 */

import { useFieldSchema } from "@parison/module-sdk";
import type { FieldChange } from "@parison/module-sdk";
import { FieldForm } from "@parison/ui";
import { useMemo } from "react";
import type { ReactElement } from "react";

import { useGuardedChange } from "../inherit/ui/guarded.ts";
import { sectionMessages } from "../inherit/ui/messages.ts";
import { archetypeName } from "../inherit/ui/section.ts";
import type { SectionProps } from "../inherit/ui/section.ts";
import { parentOf } from "../inherit/model/inheritance.ts";

import { applyTeamField, inheritedFields } from "./model/teamFields.ts";

/**
 * Shows and edits the team fields of a character or archetype.
 *
 * @param props - the section's document, archetypes, cast and access
 * @returns the section
 */
export function TeamFields({ id, name, handle, archetypes, cast, readOnly }: SectionProps): ReactElement {
  const t = sectionMessages.useT();
  const guarded = useGuardedChange();
  const view = useFieldSchema(cast.fields);
  const content = handle.content;
  const inherited = useMemo(() => inheritedFields(id, content, archetypes.lookup), [id, content, archetypes.lookup]);
  const parent = parentOf(content);
  const labelOf = (field: string): string => {
    const found = view.schema?.fields.find((entry) => entry.id === field);
    return found === undefined ? field : found.label.text;
  };
  const onChange = (change: FieldChange): void => {
    const field = String(change.path[0]);
    void guarded(handle, (current) => applyTeamField(current, inheritedFields(id, current, archetypes.lookup).values, change).content, {
      label: labelOf(field),
      removes: applyTeamField(content, inherited.values, change).removes,
      describe: (place) => labelOf(place.split("/")[1] ?? field),
    });
  };
  return (
    <section aria-labelledby="team-fields-title" className="flex max-w-2xl flex-col gap-4">
      <header className="flex flex-col gap-1">
        <h2 id="team-fields-title" className="text-heading text-foreground">
          {t("fields.title")}
        </h2>
        <p className="text-ui text-text-secondary">{t("fields.intro")}</p>
      </header>
      {view.schema === undefined ? (
        <p className="text-ui text-text-secondary">{t("fields.broken")}</p>
      ) : view.schema.fields.length === 0 ? (
        <p className="text-ui text-text-secondary">{t("fields.empty")}</p>
      ) : (
        <FieldForm
          schema={view.schema}
          values={content.fields ?? {}}
          inherited={inherited.values}
          inheritedFrom={parent === undefined ? undefined : archetypeName(archetypes, parent, t("inherit.archetype"))}
          onChange={onChange}
          readOnly={readOnly}
          aria-label={t("fields.label", { name })}
        />
      )}
    </section>
  );
}
