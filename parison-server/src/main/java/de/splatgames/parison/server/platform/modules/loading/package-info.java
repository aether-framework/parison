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
 * Reads module jars, decides which can run, and loads them with PF4J, each in its own class loader.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.loading.ModuleScanner} reads every jar's manifest before
 * loading any code, refuses jars that cannot run, and loads the rest;
 * {@link de.splatgames.parison.server.platform.modules.loading.ModuleRegistry} holds the outcome, one
 * {@link de.splatgames.parison.server.platform.modules.loading.InstalledModule} per jar, and the class loaders until
 * the server stops. Each class loader takes the module API and its libraries from the server and everything else from
 * the module jar first. {@link de.splatgames.parison.server.platform.modules.loading.ModuleProperties} holds the
 * settings under {@code parison.modules}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.modules.loading.ModuleScanner
 * @see de.splatgames.parison.server.platform.modules.loading.ModuleRegistry
 */
package de.splatgames.parison.server.platform.modules.loading;
