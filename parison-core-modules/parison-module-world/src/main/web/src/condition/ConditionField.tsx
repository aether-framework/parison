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
 * The condition field other modules embed (`core.world/condition-field@1`): the editor over the project's world, and
 * whether the condition would hold at the shared clock's moment.
 *
 * @packageDocumentation
 */

import { readFieldSchema, useDescribedContributions } from "@parison/module-sdk";
import { useMemo } from "react";
import type { ReactElement } from "react";

import type { ConditionFieldProps, ConditionJson, ConditionTermId, LocalizedTextJson } from "../api.ts";
import { isCondition } from "../model/condition.ts";
import { useClock, useWorld } from "../world.ts";
import { ConditionEditor } from "./ConditionEditor.tsx";
import type { ContributedTerm } from "./terms.ts";
import { WhyPanel } from "./WhyPanel.tsx";
import type { FieldSchema } from "@parison/module-sdk";

/** What a module describes at `core.world/condition-terms@1`. */
interface DescribedTerm {
  /** The test's name within its module. */
  readonly name: string;
  /** Its title. */
  readonly title: LocalizedTextJson;
  /** Its parameters, in the JSON form the server writes. */
  readonly parameters: unknown;
}

/**
 * Reads the parameters a module describes: the server leaves attributes at their default out, so the raw JSON is not
 * a schema the form can show until it is read.
 *
 * @param parameters - the described parameters
 * @returns the schema, or `null` when it cannot be read
 */
function parametersOf(parameters: unknown): FieldSchema | null {
  const reading = readFieldSchema(parameters);
  return reading.error === undefined ? reading.schema : null;
}

/** The subjects a field offers when the embedder names none. */
const DEFAULT_SUBJECTS = ["here", "player"] as const;

/**
 * Edits a condition, explains it at the shared moment, and stores it through the embedder.
 *
 * @param props - the value and where to store it
 * @returns the field
 */
export function ConditionField(props: ConditionFieldProps): ReactElement {
  const world = useWorld();
  const { moment } = useClock();
  const described = useDescribedContributions<DescribedTerm>("core.world/condition-terms@1");
  const terms = useMemo<readonly ContributedTerm[]>(
    () =>
      described.status === "ready"
        ? described.items.map((item) => ({ id: `${item.contributor}/${item.data.name}` as ConditionTermId, title: item.data.title, parameters: parametersOf(item.data.parameters) }))
        : [],
    [described],
  );
  const value = props.value === null ? undefined : props.value;
  const condition: ConditionJson | undefined = value === undefined ? { all: [] } : isCondition(value) ? value : undefined;
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <ConditionEditor
        value={value}
        onChange={(next) => props.onChange(next)}
        readOnly={props.readOnly === true}
        settings={world.settings}
        worldId={world.documentId}
        terms={terms}
        subjects={props.subjects ?? DEFAULT_SUBJECTS}
        id={props.id}
        describedBy={props.describedBy}
        question={props.question}
        place={props.place}
      />
      <WhyPanel condition={condition} settings={world.settings} moment={moment} />
    </div>
  );
}
