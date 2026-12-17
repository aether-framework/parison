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
 * The calendar of the project's world as a browser service, for editors that ask for a day of the year, such as a
 * character's birthday.
 *
 * @packageDocumentation
 */

import { defineService, type ServiceContext } from "@parison/module-sdk";

import type { CalendarJson, WorldCalendar } from "../api.ts";
import { followWorld } from "../followWorld.ts";
import { periodName } from "../model/time.ts";

/**
 * Creates the calendar view of one project. It follows the project's world document; while there is none, the calendar
 * shown stays.
 *
 * @param context - the project and its documents
 * @returns the calendar view
 */
export function createWorldCalendar(context: Pick<ServiceContext, "documents" | "subscribe">): WorldCalendar {
  const { current, subscribe } = followWorld<CalendarJson>(context, "core.world/calendar@1", (world) => world?.settings.calendar);
  return { calendar: current, subscribe, periodName };
}

/** The service `core.world/calendar@1`. */
export const CALENDAR_SERVICE = defineService("core.world/calendar@1", {
  version: "1.1",
  create: (context) => createWorldCalendar(context),
});
