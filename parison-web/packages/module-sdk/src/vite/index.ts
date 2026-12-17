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
 * Building module UIs: the Vite preset, the shared specifiers and the files that describe bundles and the shell.
 *
 * @remarks
 * Runs in Node, in a module's `vite.config.ts` and in the shell's build.
 *
 * @packageDocumentation
 */

export {
  DEFAULT_DESCRIPTOR,
  DEFAULT_ENTRY,
  DEFAULT_OUT_DIR,
  DEFAULT_SHELL_ORIGIN,
} from "../contracts/build.ts";
export type { ParisonModuleOptions } from "../contracts/build.ts";
export {
  BUNDLE_DESCRIPTOR_FORMAT_VERSION,
  CONTRIBUTION_CONTRACTS,
  DEV_DESCRIPTOR_PATH,
  moduleScopeClass,
  PROBE_EXPORT,
  SHELL_MANIFEST_FORMAT_VERSION,
} from "../contracts/bundle.ts";
export type {
  BundleDescriptor,
  ContributionContracts,
  DevModuleDescriptor,
  ModuleUiInfo,
  ParisonProbe,
  SharedVersions,
  ShellManifest,
} from "../contracts/bundle.ts";

export { API_PACKAGE_SCOPE, apiPackageName, isApiPackageSpecifier } from "./api.ts";
export { DEFAULT_API_OUT_DIR, parisonModule } from "./preset.ts";
export {
  FORBIDDEN_IN_BUNDLE,
  isSharedSpecifier,
  SHARED_DEV_PATH,
  SHARED_SPECIFIERS,
  SHIM_DEV_PATH,
  sharedModuleName,
} from "./specifiers.ts";
export type { SharedSpecifier } from "./specifiers.ts";
