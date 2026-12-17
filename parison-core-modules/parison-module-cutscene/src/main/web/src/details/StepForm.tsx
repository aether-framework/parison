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
 * The fields of a step, drawn from what the server says about its kind.
 *
 * @packageDocumentation
 */

import { FieldEditorsProvider, useDescribedContributions, useFieldSchema } from "@parison/module-sdk";
import type { FieldChange } from "@parison/module-sdk";
import { FieldForm } from "@parison/ui";
import { useCallback, useMemo, useRef } from "react";
import type { ReactElement } from "react";

import type { SceneStepJson, StepKindJson } from "../api.ts";
import type { SceneEdit } from "../edit/edit.ts";
import { joined } from "../edit/scene.ts";
import type { PlaceProps } from "../frame/places.ts";
import { messages } from "../messages.ts";
import { isObject } from "../scene/document.ts";
import { FormContext } from "./editors/form.ts";
import { Hint } from "./editors/Hint.tsx";
import { EDITORS } from "./editors/index.ts";
import { changeData, dataOf } from "./kindData.ts";

/** The fields that stand elsewhere in the details: who speaks stands before the words, and answers are written. */
const ELSEWHERE: ReadonlyMap<string, readonly string[]> = new Map([
  ["core.cutscene:line", ["speaker"]],
  ["core.cutscene:choice", ["answers"]],
]);

/** The properties of {@link StepForm}. */
export interface StepFormProps extends Pick<PlaceProps, "scene" | "kinds" | "canEdit" | "edit" | "nameOf"> {
  /** The step. */
  readonly step: SceneStepJson;
}

/**
 * Edits what a step does. A step of a module that is turned off is explained and stays as it is.
 *
 * @param props - the step
 * @returns the fields
 */
export function StepForm(props: StepFormProps): ReactElement | null {
  const t = messages.useT();
  const added = useDescribedContributions<StepKindJson>("core.cutscene/steps@1");
  const { step, kinds } = props;
  const type = step.step?.$payload;
  const kind = typeof type === "string" ? kinds.get(type) : undefined;
  if (kind === undefined || type === undefined) {
    if (added.status === "loading") return <Hint>{t("speaker.loading")}</Hint>;
    if (added.status === "failed") return <Hint problem>{t("form.kindsFailed")}</Hint>;
    return <Hint>{t("form.strangeKind", { module: typeof type === "string" ? (type.split(":")[0] ?? type) : "?" })}</Hint>;
  }
  const data = dataOf(step);
  if (data === null) return <Hint problem>{t("form.strangeData")}</Hint>;
  return <Fields key={type} {...props} kind={kind} type={type} data={data} />;
}

/** The properties of {@link Fields}. */
interface FieldsProps extends StepFormProps {
  /** The kind of step. */
  readonly kind: StepKindJson;
  /** The id of the kind. */
  readonly type: string;
  /** The stored fields. */
  readonly data: Readonly<Record<string, unknown>>;
}

/**
 * Draws the fields of a known kind.
 *
 * @param props - the step and its kind
 * @returns the fields, or nothing for a kind without any
 */
function Fields({ scene, step, kinds, kind, type, data, canEdit, edit, nameOf }: FieldsProps): ReactElement | null {
  const t = messages.useT();
  const hidden = ELSEWHERE.get(type);
  const stored = useMemo(() => {
    if (!isObject(kind.schema) || !Array.isArray(kind.schema.fields)) return kind.schema;
    const shown = (kind.schema.fields as unknown[]).filter((field) => !isObject(field) || hidden?.includes(String(field.id)) !== true);
    // What is still open is asked above the fields and is no mistake, so no field calls itself required.
    return { ...kind.schema, fields: shown.map((field) => (isObject(field) && field.mandatory === true ? { ...field, mandatory: false } : field)) };
  }, [hidden, kind]);
  const { schema } = useFieldSchema(stored);
  const before = useRef<readonly SceneEdit[]>([]);
  const form = useMemo(
    () => ({
      scene,
      step,
      kinds,
      nameOf,
      first: (edits: readonly SceneEdit[]): void => {
        before.current = edits;
      },
    }),
    [kinds, nameOf, scene, step],
  );
  const { id } = step;
  const change = useCallback(
    (next: FieldChange): void => {
      const edits = before.current;
      before.current = [];
      const last = changeData(id, type, next);
      edit(edits.length === 0 ? last : joined([...edits, last]));
    },
    [edit, id, type],
  );
  const values = useMemo(() => (hidden === undefined ? data : Object.fromEntries(Object.entries(data).filter(([name]) => !hidden.includes(name)))), [data, hidden]);
  if (schema === undefined) return <Hint problem>{t("form.strangeSchema")}</Hint>;
  if (schema.fields.length === 0 && Object.keys(values).length === 0) return null;
  return (
    <FormContext.Provider value={form}>
      <FieldEditorsProvider editors={EDITORS}>
        <FieldForm schema={schema} values={values} onChange={change} readOnly={!canEdit} aria-label={t("form.label")} />
      </FieldEditorsProvider>
    </FormContext.Provider>
  );
}
