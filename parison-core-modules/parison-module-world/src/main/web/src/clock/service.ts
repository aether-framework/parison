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
 * The project's shared game clock as a browser service: one moment per project, shown in the world's day window.
 *
 * @packageDocumentation
 */

import { defineService, type ServiceContext } from "@parison/module-sdk";

import type { WorldClock } from "../api.ts";
import { readSettings, WORLD } from "../model/world.ts";
import { BROWSER_SCHEDULER, createClockStore, type ClockScheduler } from "./clockStore.ts";

/**
 * Creates the clock of one project: it follows the day window of the project's world document and reads it again
 * whenever the project's documents change.
 *
 * @remarks
 * A failed read keeps the window the clock has; the clock never throws, because the host switches a failing service
 * off for the session.
 *
 * @param context - the project and its documents
 * @param scheduler - the time source and timer; the browser's by default
 * @returns the clock
 */
export function createWorldClock(context: Pick<ServiceContext, "documents" | "subscribe">, scheduler: ClockScheduler = BROWSER_SCHEDULER): WorldClock {
  const store = createClockStore(scheduler);
  const refresh = (): void => {
    context
      .documents(WORLD)
      .then((documents) => {
        const settings = readSettings(documents[0]?.content);
        if (settings !== null) {
          store.setWindow(settings.calendar.day);
        }
      })
      .catch(() => undefined);
  };
  refresh();
  context.subscribe(refresh);
  return {
    moment: store.moment,
    subscribe: store.subscribe,
    setTime: store.setTime,
    advance: store.advance,
    setPlaying: store.setPlaying,
    setSpeed: store.setSpeed,
    setFlag: store.setFlag,
    setVariable: store.setVariable,
    setInput: store.setInput,
  };
}

/** The service `core.world/clock@1`. */
export const CLOCK_SERVICE = defineService("core.world/clock@1", {
  version: "1.0",
  create: (context) => createWorldClock(context),
});
