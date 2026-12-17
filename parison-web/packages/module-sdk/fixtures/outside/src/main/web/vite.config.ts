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
 * The build configuration of a module UI outside the Parison repository, with the preset's default layout: the
 * bundle lands in the jar's `META-INF/parison/ui/` and the descriptor in `target/parison-ui/`.
 *
 * @packageDocumentation
 */

import { parisonModule } from "@parison/module-sdk/vite";
import { defineConfig } from "vite";

export default defineConfig(async () => ({ plugins: await parisonModule({ id: "acme.notes" }) }));
