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
 * The options of the build preset for module UIs.
 *
 * @packageDocumentation
 */

/**
 * The options of `parisonModule`, the Vite preset that builds a module UI into the module's jar.
 *
 * @remarks
 * The default paths assume the module's web sources live in `src/main/web` of its Maven project, so the output lands
 * in the jar's `META-INF/parison/ui/` and the descriptor in `target/parison-ui/` for the manifest writer. Relative
 * paths are resolved against the Vite root.
 *
 * @example
 * ```ts
 * // src/main/web/vite.config.ts
 * import { parisonModule } from "@parison/module-sdk/vite";
 * import { defineConfig } from "vite";
 *
 * export default defineConfig(async () => ({ plugins: await parisonModule({ id: "acme.tilemap" }) }));
 * ```
 */
export interface ParisonModuleOptions {
  /** The module id; equal to `defineModule`'s id and to the id of the module's Java declaration. */
  readonly id: string;
  /**
   * The directory of the module's web sources, for a build started outside it: the build tools are loaded from the
   * package that contains it, and the default paths are checked against it. Give Vite the same directory as its
   * `root`. A relative path is resolved against the working directory.
   *
   * @defaultValue the working directory
   */
  readonly root?: string;
  /**
   * The entry module, whose default export is the `defineModule` result.
   *
   * @defaultValue "src/index.ts"
   */
  readonly entry?: string;
  /**
   * The output directory; emptied before every build.
   *
   * @defaultValue "../../../target/classes/META-INF/parison/ui"
   */
  readonly outDir?: string;
  /**
   * Where the bundle descriptor is written; it must lie outside `outDir`.
   *
   * @defaultValue "../../../target/parison-ui/bundle.json"
   */
  readonly descriptor?: string;
  /**
   * The origin of the shell's development server, for Fast Refresh inside the shell.
   *
   * @defaultValue "http://localhost:5173"
   */
  readonly shellOrigin?: string;
  /**
   * The source file of the module's extension API, for a module that opens slots. The build checks that it holds
   * types only, emits its declarations and writes a types-only package named `@parison-api/<id>` beside them. Without
   * it no package is written.
   *
   * @example "src/api.ts"
   */
  readonly api?: string;
  /**
   * The output directory of the extension API package; emptied before every build, so it must lie outside the
   * sources and the bundle's output directory.
   *
   * @defaultValue "../../../target/dist-api"
   */
  readonly apiOutDir?: string;
}

/** The default entry module of a module UI. */
export const DEFAULT_ENTRY = "src/index.ts";

/** The default output directory of a module UI, relative to `src/main/web`. */
export const DEFAULT_OUT_DIR = "../../../target/classes/META-INF/parison/ui";

/** The default path of the bundle descriptor, relative to `src/main/web`. */
export const DEFAULT_DESCRIPTOR = "../../../target/parison-ui/bundle.json";

/** The default origin of the shell's development server. */
export const DEFAULT_SHELL_ORIGIN = "http://localhost:5173";
