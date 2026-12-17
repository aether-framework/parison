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
 * The build configuration of the Map module's UI: the Parison module preset with its defaults, which writes the bundle
 * into `target/classes/META-INF/parison/ui` of the module and its descriptor into `target/parison-ui/bundle.json`, and
 * the types of its slots, provided components and service (`src/api.ts`) as the types-only package
 * `@parison-api/core.map` into `target/dist-api`.
 *
 * @packageDocumentation
 */

import { parisonModule } from "@parison/module-sdk/vite";
import { defineConfig } from "vite";

export default defineConfig(async () => ({
  cacheDir: "../../../target/vite",
  plugins: await parisonModule({ id: "core.map", api: "src/api.ts" }),
}));
