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
 * The schedule editor of the Characters module, for the character and archetype editors to mount.
 *
 * @packageDocumentation
 */

export { ScheduleEditor } from "./ScheduleEditor.tsx";
export type { ScheduleEditorProps } from "./ScheduleEditor.tsx";
export { scheduleMessages, SCHEDULE_CATALOGS } from "./messages.ts";
export type { ScheduleJson, PlanSetJson, PlanJson, StopJson } from "./model/schedule.ts";
export { SIMULATE, EXPLAIN } from "./model/wire.ts";
export type {
  SimulateInput,
  SimulateOutput,
  SimulatedDayJson,
  SimulatedSpanJson,
  ExplainInput,
  ExplainOutput,
  ExplainLineJson,
} from "./model/wire.ts";
