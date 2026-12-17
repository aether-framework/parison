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
 * The field schema model in the browser: reading and writing schemas, resolving presets and checking values with the
 * server's verdicts.
 *
 * @packageDocumentation
 */

export { checkFieldValues, FIELD_VIOLATION_CODES } from "./check.ts";
export type { CustomFieldCheck } from "./check.ts";
export { FIELD_TYPE_MAX_DEPTH, fieldPresetProblems, readFieldSchema, resolveField, writeFieldSchema } from "./schema.ts";
export type { FieldSchemaReading } from "./schema.ts";
