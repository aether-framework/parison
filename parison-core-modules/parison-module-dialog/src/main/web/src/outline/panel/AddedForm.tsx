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
 * The settings of a part another module adds, drawn from the fields that module describes.
 *
 * @packageDocumentation
 */

import { applyFieldChange, useFieldSchema } from "@parison/module-sdk";
import { FieldForm } from "@parison/ui";
import type { ReactElement } from "react";

import type { NodeKindJson } from "../../api.ts";
import { changeAdded } from "../../edit/nodes.ts";
import { messages } from "../../messages.ts";
import { isObject } from "../../script/document.ts";
import type { NodeJson } from "../../script/document.ts";
import { usePlace } from "../tools.ts";

/** The properties of {@link AddedForm}. */
interface AddedFormProps {
  /** The part. */
  readonly node: NodeJson;
  /** Its kind. */
  readonly kind: NodeKindJson;
  /** What the settings are called. */
  readonly label: string;
}

/**
 * Draws the settings. What another version of the module stored, or what cannot be read, is never written over.
 *
 * @param props - the part and its kind
 * @returns the form, or why there is none
 */
export function AddedForm({ node, kind, label }: AddedFormProps): ReactElement {
  const t = messages.useT();
  const { tools } = usePlace();
  const { schema, error } = useFieldSchema(kind.schema);
  const payload = isObject(node.payload) ? node.payload : {};
  const data = payload.data ?? {};
  if (schema === undefined || !isObject(data)) return <p className="text-ui text-text-secondary">{error ?? t("panel.unreadable")}</p>;
  const other = payload.version !== kind.version;
  return (
    <div className="flex max-w-xl min-w-0 flex-col gap-3">
      {other ? <p className="text-ui text-text-secondary">{t("panel.version")}</p> : null}
      <FieldForm
        schema={schema}
        values={data}
        readOnly={other}
        aria-label={label}
        onChange={(change) => {
          tools.edit(changeAdded(node.id, kind.type, (now) => applyFieldChange(now, change), change.path.join(".")));
        }}
      />
    </div>
  );
}
