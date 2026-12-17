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
 * What field forms build on: places and changes of values, the verdicts by place, typed numbers, reading a stored
 * schema and the registry of editors for custom types.
 *
 * @packageDocumentation
 */

export { FieldEditorsProvider, fieldEditorKey, useFieldEditors } from "./editors.ts";
export type { FieldEditor, FieldEditorProps, FieldEditors, FieldEditorsProviderProps } from "./editors.ts";
export { parseFieldNumber } from "./numbers.ts";
export type { ParsedFieldNumber } from "./numbers.ts";
export { applyFieldChange, fieldPathText, fieldValueAt } from "./paths.ts";
export type { FieldChange, FieldPath } from "./paths.ts";
export { checkFieldForm } from "./report.ts";
export type { FieldFormReport } from "./report.ts";
export { fieldTextIn, useFieldSchema } from "./useFieldSchema.ts";
export type { FieldSchemaView } from "./useFieldSchema.ts";
