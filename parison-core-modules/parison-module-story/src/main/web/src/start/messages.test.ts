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
 * Tests that the strings of the first questions exist in English, German and Japanese.
 *
 * @packageDocumentation
 */

import { test } from "node:test";

import { assertCatalogs } from "../testing/catalogs.ts";

import { START_CATALOGS } from "./messages.ts";

test("the strings of the first questions are there in every language", () => {
  assertCatalogs(START_CATALOGS);
});
