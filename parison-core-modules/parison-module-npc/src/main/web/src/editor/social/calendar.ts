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
 * Reads the world's calendar, and how its seasons and months read, for the birthday picker.
 *
 * @packageDocumentation
 */

import type { CalendarJson, PeriodJson } from "@parison-api/core.world";
import { useLanguage, useService } from "@parison/module-sdk";
import { useSyncExternalStore } from "react";

/**
 * Listens to nothing, for a project without the World module.
 *
 * @returns a function that stops nothing
 */
function noListening(): () => void {
  return () => undefined;
}

/**
 * Follows the calendar of the project's world.
 *
 * @returns the calendar, or `null` while the World module is off or the project has no world
 */
export function useWorldCalendar(): CalendarJson | null {
  const calendar = useService("core.world/calendar@1", "^1.0");
  return useSyncExternalStore(calendar === null ? noListening : calendar.subscribe, () => (calendar === null ? null : calendar.calendar()));
}

/**
 * Returns how a season or month reads for the person: as the World module shows it everywhere, so a renamed one keeps
 * the project's name.
 *
 * @returns the function that names a season or month
 */
export function usePeriodName(): (period: PeriodJson) => string {
  const calendar = useService("core.world/calendar@1", "^1.0");
  const language = useLanguage();
  return (period) => calendar?.periodName?.(period, language) ?? period.name;
}
