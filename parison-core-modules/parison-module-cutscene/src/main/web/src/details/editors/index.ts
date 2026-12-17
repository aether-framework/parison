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
 * The fields of the scenes' own types, by the type.
 *
 * @packageDocumentation
 */

import type { FieldEditor } from "@parison/module-sdk";

import { ActionField, ExpressionField } from "./acting.tsx";
import { LooksField, PlacesField, VariantField } from "./memory.tsx";
import { ChoiceField, DocumentField, WholeField } from "./simple.tsx";
import { SpotField } from "./SpotEditor.tsx";
import { WhoField } from "./WhoField.tsx";
import { ConditionField, EffectsField, WorldField } from "./world.tsx";

/** The fields, for every kind of step, also those other modules add. */
export const EDITORS: Readonly<Record<string, FieldEditor>> = {
  int: WholeField,
  choice: ChoiceField,
  reference: DocumentField,
  "core.cutscene/cast-member": WhoField,
  "core.cutscene/expression": ExpressionField,
  "core.cutscene/spot": SpotField,
  "core.cutscene/action": ActionField,
  "core.cutscene/condition": ConditionField,
  "core.cutscene/effects": EffectsField,
  "core.cutscene/world": WorldField,
  "core.cutscene/variant": VariantField,
  "core.cutscene/looks": LooksField,
  "core.cutscene/places": PlacesField,
};
