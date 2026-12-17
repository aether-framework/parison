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
 * The World module's UI: the world settings view, the condition field, the field for changes, the time control and the
 * editors of the world's field types other modules embed, the project's shared clock, calendar and flags, and the clock
 * in a map's status bar.
 *
 * @packageDocumentation
 */

import { contribute, defineModule, defineProvidedComponent, provideComponent } from "@parison/module-sdk";

import { CALENDAR_SERVICE } from "./calendar/service.ts";
import { CLOCK_SERVICE } from "./clock/service.ts";
import { FLAGS_SERVICE } from "./flags/service.ts";
import { messages } from "./messages.ts";
import { WORLD } from "./model/world.ts";
import "./map/mapSlots.ts";

export default defineModule({
  id: "core.world",
  messages,
  views: [{ id: "world", documentType: WORLD, load: async () => (await import("./settings/WorldSettingsView.tsx")).WorldSettingsView }],
  slots: [
    defineProvidedComponent("core.world/condition-field@1"),
    defineProvidedComponent("core.world/effect-field@1"),
    defineProvidedComponent("core.world/time-control@1"),
    defineProvidedComponent("core.world/field-editor@1"),
  ],
  contributions: [
    provideComponent("core.world/condition-field@1", async () => (await import("./condition/ConditionField.tsx")).ConditionField),
    provideComponent("core.world/effect-field@1", async () => (await import("./effect/EffectField.tsx")).EffectField),
    provideComponent("core.world/time-control@1", async () => (await import("./clock/TimeControl.tsx")).TimeControl),
    provideComponent("core.world/field-editor@1", async () => (await import("./fields/WorldFieldEditor.tsx")).WorldFieldEditor),
    contribute("core.map/view-settings@1", "clock", { kind: "switch", title: "map.clock", initial: false }),
    contribute("core.map/status@1", "clock", { load: async () => (await import("./map/MapClock.tsx")).MapClock }),
  ],
  services: [CLOCK_SERVICE, CALENDAR_SERVICE, FLAGS_SERVICE],
});
