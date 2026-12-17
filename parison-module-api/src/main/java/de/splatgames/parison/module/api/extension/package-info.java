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
 * Lets modules extend each other: typed extension points, the integrations that contribute to them, and what a host
 * reads when it uses its points.
 *
 * <h2>The parts</h2>
 * <ul>
 *   <li>A <b>host</b> module declares an {@link ExtensionPoint} with
 *       {@link de.splatgames.parison.module.api.ModuleSpec#extensionPoint(ExtensionPoint)} and publishes the point and
 *       its type in a thin API artifact, which its own jar contains.</li>
 *   <li>A <b>contributor</b> depends on that API artifact with {@code provided} scope, declares the host as an
 *       {@link de.splatgames.parison.module.api.ModuleSpec#optionalDependency(
 *       de.splatgames.parison.module.api.ModuleId, String) optional dependency}, and declares a
 *       {@link ModuleIntegration} created by a supplier, which is the only place that refers to the host's API.</li>
 *   <li>When both are loaded, the server runs the integration in a second phase, after every module's
 *       {@code define}, and checks each contribution against the points the host declares.</li>
 *   <li>The host reads the contributions through
 *       {@link Extensions} each time it uses them; only modules enabled in the project at hand are listed, and a
 *       failing contribution is contained by {@link Contributed#call(java.util.function.Function)}.</li>
 *   <li>An integration can also add an export format to one of the host's document types with
 *       {@link IntegrationSpec#contributeFormat( de.splatgames.parison.module.api.document.DocumentType,
 *       de.splatgames.aether.datafixers.api.DataVersion, de.splatgames.parison.module.api.format.DocumentFormat)}. The
 *       host declares nothing for it: Parison lists the format beside the host's own wherever formats are chosen, as
 *       long as the contributor is enabled.</li>
 * </ul>
 *
 * <h2>Two modules that extend each other</h2>
 * Module dependencies never form a cycle, optional ones included: the server refuses every module of a cycle. Two
 * modules that each want to contribute to the other leave both directions to a third, <em>bridge</em> module that
 * depends on both and holds the integrations with each of them.
 *
 * <p>The types of the package are immutable and thread-safe, except the specifications, which are confined to the
 * thread that runs {@code define}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExtensionPoint
 * @see ModuleIntegration
 */
package de.splatgames.parison.module.api.extension;
