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
 * The REST controllers of the module list, the module UI files and the development events, version 1 of the API.
 *
 * <p>Modules are jars in the modules directory, {@code modules} below the working directory unless the property
 * {@code parison.modules.directory} says otherwise. At start-up
 * {@link de.splatgames.parison.server.platform.modules.loading.ModuleScanner} checks every jar and loads the ones that
 * can run, each in its own class loader that shares the module API and its libraries with the server; the result is the
 * {@link de.splatgames.parison.server.platform.modules.loading.ModuleRegistry}. A module that cannot run is listed with
 * its problems and never stops the server. {@code modules.ui} holds the modules' browser UIs, {@code modules.dev} the
 * development mode that serves them from local folders, and {@code modules.config} the Spring wiring.
 *
 * <p>The {@code v1} in the package name is the API version, matching {@code /api/v1} in the paths. A new, incompatible
 * version of these endpoints goes into a sibling package {@code web.v2} with its own controllers, and this package
 * stays as it is, so clients of version 1 keep working. The feature's {@code dto} records are shared by its services
 * and every API version; a version that needs a different shape for a body declares its own records in
 * {@code web.v2.dto} and leaves the shared ones unchanged. Controllers translate between HTTP and the feature's
 * services and records, and import nothing from its persistence layer. The UI files at {@code /modules/...} and the
 * development events at {@code /dev/modules/events} carry no version in their paths; they belong to version 1 all the
 * same.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.web.v1.ModuleController
 * @see de.splatgames.parison.server.platform.modules.web.v1.ModuleAssetController
 */
package de.splatgames.parison.server.platform.modules.web.v1;
