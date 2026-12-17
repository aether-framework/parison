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
 * Builds the shell's side of the "scope-leak" fixture: one stylesheet compiled by Tailwind without the preset.
 *
 * @packageDocumentation
 */

import tailwindcss from "@tailwindcss/vite";
import { defineConfig } from "vite";

export default defineConfig({
  cacheDir: "target/vite-shell",
  plugins: [tailwindcss()],
  build: {
    outDir: "target/shell",
    emptyOutDir: true,
    rolldownOptions: { input: "shell/shell.css", output: { assetFileNames: "[name][extname]" } },
  },
});
