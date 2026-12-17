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
 * The clock in a map's status bar, shown while the map's "clock" view setting is on.
 *
 * @packageDocumentation
 */

import type { ReactElement } from "react";

import { TimeControl } from "../clock/TimeControl.tsx";
import type { MapStatusProps } from "./mapSlots.ts";

/** The id of the view setting that shows the clock, which is also the key of its value in the map's settings. */
export const CLOCK_SETTING = "clock";

/**
 * Shows the compact time control while the map's clock setting is on.
 *
 * @param props - the map
 * @returns the control, or nothing while the setting is off
 */
export function MapClock(props: MapStatusProps): ReactElement | null {
  return props.map.settings[CLOCK_SETTING] === true ? <TimeControl compact /> : null;
}
