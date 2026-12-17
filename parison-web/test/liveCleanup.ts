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
 * Setup of the component tests that stops the shell's live channels after each test file.
 *
 * @remarks
 * The module runtime keeps one live channel for the page, and the channel schedules its reconnects on timers. A file
 * that rendered the runtime ends while such a timer is pending; without this, the timer fires after the file's
 * environment and its `window` are gone, and the run fails with an error that no test caused.
 *
 * @packageDocumentation
 */

import { afterAll } from "vitest";
import { disposeShellLiveChannels } from "@/modules/bridge/live";

afterAll(() => disposeShellLiveChannels());
