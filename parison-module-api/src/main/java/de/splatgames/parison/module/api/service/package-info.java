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
 * Lets a module read another module's data: services a host publishes in its API, and how other modules find them.
 *
 * <h2>The parts</h2>
 * <ul>
 *   <li>A <b>host</b> declares a {@link ServiceRef} and the service's interface in its API package, and publishes the
 *       service with {@link de.splatgames.parison.module.api.ModuleSpec#service( ServiceRef, String, ServiceProvider)},
 *       in a version such as {@code 1.2}.</li>
 *   <li>For every use, Parison calls the host's
 *       {@link ServiceProvider} with a {@link ServiceCall}: the project, the caller, and the host's own documents as
 *       the caller's person may see them. Permissions and folder access are applied there, so a hidden document is
 *       missing for the service.</li>
 *   <li>A <b>dependent</b> compiles against the host's API with {@code provided} scope and asks the
 *       {@link Services} of its context for the service, with the range of versions it was written for. A host that is
 *       missing, turned off or too old gives an empty result.</li>
 *   <li>The dependent receives a guard: failures of the host are reported against the host and become empty
 *       results, and returned collections and views are copied or guarded in turn.</li>
 * </ul>
 *
 * <p>Services carry the other direction of the extension points of
 * {@link de.splatgames.parison.module.api.extension}: contributions flow from a contributor into its host, services
 * carry the host's data out to its dependents. Services read; a module never writes another module's documents.
 *
 * <p>The types of the package are immutable and thread-safe as far as the providers and services are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Services
 */
package de.splatgames.parison.module.api.service;
