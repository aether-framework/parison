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
 * Describes a module in its manifest, the file a server reads before it loads any of the module's code.
 *
 * <p>The manifest is generated from the module's declaration, never written by hand, and travels inside the module
 * jar as {@value ModuleManifest#RESOURCE}. It lets a server list, check and order the installed modules, for example
 * refuse one whose host range or dependencies do not match, without running module code.
 *
 * <p>All types in the package are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleManifest
 */
package de.splatgames.parison.module.api.manifest;
