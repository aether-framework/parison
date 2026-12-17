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
 * Tests that the strings of the moments, the threads and a moment exist in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { test } from "node:test";

import { EXAMPLE_CATALOGS } from "../example/messages.ts";
import { EXPORT_CATALOGS } from "../export/messages.ts";
import { POINT_CATALOGS } from "../point/messages.ts";
import { POINTS_CATALOGS } from "../points/messages.ts";
import { STATUS_CATALOGS } from "../status/messages.ts";
import { assertCatalogs } from "../testing/catalogs.ts";
import { THREAD_CATALOGS } from "../threads/messages.ts";

import { HOME_CATALOGS } from "./messages.ts";

for (const [place, catalogs] of Object.entries({ story: HOME_CATALOGS, moments: POINTS_CATALOGS, moment: POINT_CATALOGS, threads: THREAD_CATALOGS, export: EXPORT_CATALOGS, status: STATUS_CATALOGS, example: EXAMPLE_CATALOGS })) {
  test(`the strings of the ${place} are there in every language`, () => {
    assertCatalogs(catalogs);
  });
}
