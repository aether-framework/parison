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
 * The flags a moment sets or needs.
 *
 * @packageDocumentation
 */

import { ProvidedOutlet, stableId, useModule } from "@parison/module-sdk";
import { Button, IconButton, Select } from "@parison/ui";
import type { FlagRef } from "@parison-api/core.world";
import { Plus, X } from "lucide-react";
import { useState } from "react";
import type { ReactElement } from "react";

import type { FlagMeaningKey, PointFlagJson } from "../api.ts";
import { addFlag, removeFlag } from "../model/points.ts";

import { changeFlag } from "./flagUse.ts";
import { pointMessages } from "./messages.ts";
import type { SectionProps } from "./PeopleSection.tsx";
import { Section } from "./Section.tsx";

/** The type that picks the World module's editor for a flag. */
const FLAG_TYPE = { kind: "custom", custom: "core.world/flag" } as const;

/**
 * Reads what the World module's editor gave back.
 *
 * @param value - the value
 * @returns the flag, or `null` if the person cleared it
 */
function flagOf(value: unknown): FlagRef | null {
  if (typeof value !== "object" || value === null || !("flag" in value) || !("world" in value)) return null;
  return typeof value.flag === "string" && value.flag !== "" ? (value as FlagRef) : null;
}

/**
 * Shows the flags with the World module's own field. Without that module the stored ones stay, and the section says so.
 *
 * @param props - the properties
 * @returns the section
 */
export function FlagsSection({ point }: SectionProps): ReactElement {
  const t = pointMessages.useT();
  const present = useModule("core.world") !== null;
  const [draft, setDraft] = useState<FlagMeaningKey | null>(null);
  const flags = point.held.flags;
  const shownDraft = point.canEdit ? draft ?? (flags.length === 0 ? "sets" : null) : null;
  /**
   * Replaces a use of a flag by another one.
   *
   * @param use - the use as it is
   * @param flag - the flag
   * @param meaning - what the moment does with it
   */
  const put = (use: PointFlagJson, flag: FlagRef | null, meaning: FlagMeaningKey): void => {
    point.change((content) => (flag === null ? removeFlag(content, use.id) : changeFlag(content, use.id, { flag, meaning })), { label: t("flags.added") });
  };
  const note = (text: string): ReactElement => <p className="text-ui text-text-secondary">{text}</p>;
  /**
   * Shows one use: what it means and which flag.
   *
   * @param meaning - what the moment does with the flag
   * @param flag - the flag; `null` for none yet
   * @param onChange - takes a change of either
   * @returns the two fields
   */
  const fields = (meaning: FlagMeaningKey, flag: FlagRef | null, onChange: (flag: FlagRef | null, meaning: FlagMeaningKey) => void): ReactElement => (
    <div className="flex min-w-0 flex-1 flex-col gap-1.5 sm:flex-row sm:items-center">
      <Select
        aria-label={t("flags.meaning")}
        value={meaning}
        disabled={!point.canEdit}
        onValueChange={(next) => onChange(flag, next)}
        options={[
          { value: "sets", label: t("flags.sets") },
          { value: "needs", label: t("flags.needs") },
          ...(meaning === "sets" || meaning === "needs" ? [] : [{ value: meaning, label: t("flags.other") }]),
        ]}
      />
      <div role="group" aria-label={t("flags.fact")} className="min-w-0 flex-1">
        <ProvidedOutlet slot="core.world/field-editor@1" props={{ type: FLAG_TYPE, value: flag, onChange: (value: unknown) => onChange(flagOf(value), meaning), readOnly: !point.canEdit }} fallback={note(t("flags.failed"))} />
      </div>
    </div>
  );
  return (
    <Section title={t("flags.title")}>
      {present ? (<>
        {note(t("flags.why"))}
        {flags.length === 0 ? null : (
          <ul className="flex flex-col gap-2">
            {flags.map((use) => (
              <li key={use.id} className="flex items-start gap-1">
                {fields(use.meaning, use.flag, (flag, meaning) => put(use, flag, meaning))}
                {point.canEdit ? <IconButton size="compact" variant="tertiary" label={t("flags.remove")} icon={<X aria-hidden />} onClick={() => put(use, null, use.meaning)} /> : null}
              </li>
            ))}
          </ul>
        )}
        {shownDraft === null ? null : fields(shownDraft, null, (flag, meaning) => {
          if (flag === null) {
            setDraft(meaning);
            return;
          }
          setDraft(null);
          point.change((content) => addFlag(content, stableId(), flag, meaning), { label: t("flags.added") });
        })}
        {point.canEdit && shownDraft === null ? <Button variant="tertiary" size="sm" className="self-start" onClick={() => setDraft("sets")}><Plus aria-hidden />{t("flags.add")}</Button> : null}
      </>) : note(t("flags.off"))}
    </Section>
  );
}
