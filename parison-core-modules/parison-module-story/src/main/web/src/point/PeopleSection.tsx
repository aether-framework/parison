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
 * Who appears in a moment.
 *
 * @packageDocumentation
 */

import { openDocument, stableId, useModule, useProjectWork } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { Button, Combobox, IconButton } from "@parison/ui";
import { X } from "lucide-react";
import { useMemo } from "react";
import type { ReactElement } from "react";

import type { PointJson } from "../api.ts";
import { addPerson, removePerson } from "../model/points.ts";

import { pointMessages } from "./messages.ts";
import { Section } from "./Section.tsx";

/** The properties of a section of a moment. */
export interface SectionProps {
  /** The moment. */
  readonly point: DocumentHandle<PointJson>;
}

/**
 * Shows the characters of the moment and offers the others. Without the Characters module the stored ones stay and
 * the section says why they have no names.
 *
 * @param props - the properties
 * @returns the section
 */
export function PeopleSection({ point }: SectionProps): ReactElement {
  const t = pointMessages.useT();
  const present = useModule("core.npc") !== null;
  const { documents, status } = useProjectWork();
  const characters = useMemo(() => new Map(documents.filter((document) => document.module === "core.npc" && document.type === "character").map((document) => [document.id, document.name] as const)), [documents]);
  const people = point.held.people;
  const options = [...characters].filter(([id]) => !people.some((person) => person.character.character.document === id)).map(([value, label]) => ({ value, label }));
  return (
    <Section title={t("people.title")}>
      {people.length === 0 ? null : (
        <ul className="flex flex-col gap-1">
          {people.map((person) => {
            const id = person.character.character.document;
            const known = characters.get(id);
            const name = known ?? t("people.unknown");
            return (
              <li key={person.id} className="flex items-center gap-2">
                {known === undefined ? (
                  <span className="text-ui min-w-0 flex-1 text-text-secondary">{present && status !== "loading" ? name : "…"}</span>
                ) : (
                  <>
                    <Button variant="link" className="h-auto min-w-0 justify-start text-left whitespace-normal wrap-anywhere" aria-label={t("people.open", { name })} onClick={() => openDocument(id)}>{known}</Button>
                    <span className="flex-1" />
                  </>
                )}
                {point.canEdit ? <IconButton size="compact" variant="tertiary" label={t("people.remove", { name })} icon={<X aria-hidden />} onClick={() => point.change((content) => removePerson(content, id), { label: t("people.removed") })} /> : null}
              </li>
            );
          })}
        </ul>
      )}
      {!present ? <p className="text-ui text-text-secondary">{t("people.off")}</p>
        : !point.canEdit || status === "loading" ? null
          : characters.size === 0 ? <p className="text-ui text-text-secondary">{t("people.none")}</p>
            : options.length === 0 ? null : (
              <Combobox
                value={null}
                options={options}
                aria-label={t("people.choose")}
                placeholder={t("people.choose")}
                emptyText={t("people.empty")}
                onValueChange={(document) => point.change((content) => addPerson(content, stableId(), { character: { document } }), { label: t("people.added") })}
              />
            )}
    </Section>
  );
}
