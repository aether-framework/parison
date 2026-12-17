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
 * The version of the SDK.
 *
 * @packageDocumentation
 */

/**
 * The version of this SDK, equal to the Parison version it belongs to and to the `version` of its `package.json`.
 *
 * @remarks
 * A module bundle records the version it was built with; the server refuses a bundle built with a newer SDK than its
 * own, and the shell checks again before loading one. Inside a module, the value is the shell's SDK at run time,
 * because `@parison/module-sdk` is shared through the import map; the version a bundle was built with is the `sdk` of
 * its identity probe.
 *
 * @category Define
 */
export const SDK_VERSION: string = "0.1.0";
