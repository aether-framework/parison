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
 * The notes of a moment.
 *
 * @packageDocumentation
 */

import { stableId } from "@parison/module-sdk";
import { Button, IconButton } from "@parison/ui";
import { Plus, Trash2 } from "lucide-react";
import { useId, useLayoutEffect, useRef } from "react";
import type { ReactElement } from "react";

import { addNote, editNote, removeNote } from "../model/points.ts";
import { TextList } from "../service/TextList.tsx";
import { TextPlace } from "../service/TextPlace.tsx";

import { pointMessages } from "./messages.ts";
import type { SectionProps } from "./PeopleSection.tsx";
import { Section } from "./Section.tsx";

/**
 * Shows the notes, each with its own text.
 *
 * @param props - the properties
 * @returns the section
 */
export function NotesSection({ point }: SectionProps): ReactElement {
  const t = pointMessages.useT();
  const id = useId();
  const area = useRef<HTMLDivElement>(null);
  const begun = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (begun.current === null) return;
    const field = area.current?.querySelector<HTMLTextAreaElement>(`[data-note="${CSS.escape(begun.current)}"] textarea`);
    if (field === null || field === undefined) return;
    begun.current = null;
    field.focus();
  });
  const notes = point.held.notes;
  return (
    <Section title={t("notes.title")}>
      <div ref={area} className="flex flex-col gap-2">
        <span id={id} hidden>{t("notes.title")}</span>
        <TextList document={point} read={(content) => content.notes} labelledBy={id} className="flex flex-col gap-2 empty:hidden">
          {(note) => {
            const number = Math.max(0, notes.findIndex((entry) => entry.id === note.id)) + 1;
            return (
              <div data-note={note.id} className="flex items-start gap-1">
                <span id={`${id}-${note.id}`} hidden>{t("notes.note", { number })}</span>
                <div className="min-w-0 flex-1">
                  <TextPlace document={point} path={["notes", { id: note.id }, "text"]} rows={2} labelledBy={`${id}-${note.id}`} changeLabel={t("notes.added")} read={(content) => content.notes.find((entry) => entry.id === note.id)?.text ?? ""} write={(content, text) => editNote(content, note.id, text)} />
                </div>
                {point.canEdit ? <IconButton size="compact" variant="tertiary" label={t("notes.remove", { number })} icon={<Trash2 aria-hidden />} onClick={() => point.change((content) => removeNote(content, note.id), { label: t("notes.removed") })} /> : null}
              </div>
            );
          }}
        </TextList>
        {point.canEdit ? (
          <Button variant="tertiary" size="sm" className="self-start" onClick={() => {
            const note = stableId();
            begun.current = note;
            point.change((content) => addNote(content, note, ""), { label: t("notes.added") });
          }}>
            <Plus aria-hidden />
            {t(notes.length === 0 ? "add.notes" : "notes.add")}
          </Button>
        ) : null}
      </div>
    </Section>
  );
}
