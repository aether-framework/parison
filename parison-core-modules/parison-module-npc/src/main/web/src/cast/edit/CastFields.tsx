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
 * The fields the team keeps for every character, edited with the platform's field editor. Each change is one undo
 * step; the rest of the cast stays as it is. What a person is still setting up, such as a list without options, is
 * kept in the view's state, so switching tabs or documents never throws it away.
 *
 * @packageDocumentation
 */

import { useFieldSchema, useViewState, writeFieldSchema } from "@parison/module-sdk";
import type { DocumentHandle } from "@parison/module-sdk";
import { FieldSchemaEditor, NO_FIELD_DRAFTS } from "@parison/ui";
import type { FieldSchemaDrafts } from "@parison/ui";
import { useId } from "react";
import type { ReactElement } from "react";

import type { CastJson } from "../../service/documents.ts";

import { castEditorMessages } from "./messages.ts";

/** The view state key under which the field editor's drafts are kept, shared with the tab that marks them. */
export const FIELD_DRAFTS_KEY = "fieldDrafts";

/**
 * Counts the drafts a person has not finished: fields that cannot be stored yet and a new field with anything typed.
 *
 * @param drafts - the drafts
 * @returns how many there are
 */
export function unfinishedDrafts(drafts: FieldSchemaDrafts): number {
  const adding = drafts.adding;
  const typed = adding !== null && (adding.name.trim() !== "" || adding.options.trim() !== "");
  return Object.keys(drafts.held).length + (typed ? 1 : 0);
}

/** The properties of {@link CastFields}. */
export interface CastFieldsProps {
  /** The cast document. */
  readonly handle: DocumentHandle<CastJson>;
}

/**
 * Shows the field editor for the cast's fields.
 *
 * @param props - the properties
 * @returns the section
 */
export function CastFields({ handle }: CastFieldsProps): ReactElement {
  const t = castEditorMessages.useT();
  const heading = useId();
  const stored = (handle.content as { readonly fields?: unknown }).fields;
  const view = useFieldSchema(stored);
  const [drafts, setDrafts] = useViewState<FieldSchemaDrafts>(FIELD_DRAFTS_KEY, NO_FIELD_DRAFTS);
  return (
    <section aria-labelledby={heading} className="flex max-w-3xl flex-col gap-4">
      <div className="flex flex-col gap-1">
        <h2 id={heading} className="text-heading text-foreground">
          {t("fields.question")}
        </h2>
        <p className="text-ui max-w-prose text-text-secondary">{t("fields.intro")}</p>
      </div>
      {view.schema !== undefined ? (
        <FieldSchemaEditor
          schema={view.schema}
          readOnly={!handle.canEdit}
          drafts={drafts}
          onDraftsChange={setDrafts}
          onChange={(schema) => handle.change((current) => ({ ...current, fields: writeFieldSchema(schema) }), { label: t("undo.fields") })}
        />
      ) : (
        <p role="status" className="text-ui text-text-secondary">
          {t("fields.broken")}
        </p>
      )}
    </section>
  );
}
