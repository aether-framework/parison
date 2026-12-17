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
 * Provides the API every Parison module is written against.
 *
 * <p>A module is one content area of a Parison project, such as translations or tile maps. It is packaged as one jar,
 * installed on a Parison server and enabled per project. Everything a module declares is addressed by a
 * {@link ModuleId}, which namespaces its documents, permissions, formats and web routes.
 *
 * <p>The package depends on no web framework. A module compiled against it keeps working when the server changes the
 * framework it is built on.
 *
 * <p>The value types of this package are immutable and thread-safe.
 *
 * <h2>Packages</h2>
 * This package is the front door: a module starts at {@link ParisonModule} and declares itself on a {@link ModuleSpec}.
 * Everything narrower has a package of its own:
 * <ul>
 *   <li>{@link de.splatgames.parison.module.api.document}: the kinds of document a module stores, their codecs,
 *       versions and languages;</li>
 *   <li>{@link de.splatgames.parison.module.api.activity}: the things a person does in a project with the module;</li>
 *   <li>{@link de.splatgames.parison.module.api.work}: progress and open work in documents;</li>
 *   <li>{@link de.splatgames.parison.module.api.format}: export formats, with the text building blocks of
 *       {@code format.text};</li>
 *   <li>{@link de.splatgames.parison.module.api.parts}: documents stored in parts, with grids in {@code parts.grid} and
 *       object sets in {@code parts.object};</li>
 *   <li>{@link de.splatgames.parison.module.api.release}: release notes: what changed, whom it concerns and the areas
 *       it is grouped by;</li>
 *   <li>{@link de.splatgames.parison.module.api.media}: screenshots, clips, frames and illustrations shipped in the
 *       jar;</li>
 *   <li>{@link de.splatgames.parison.module.api.comment}: where inside a document a comment may point;</li>
 *   <li>{@link de.splatgames.parison.module.api.data}: the data representation and record codecs, built on Aether
 *       Datafixers;</li>
 *   <li>{@link de.splatgames.parison.module.api.extension}: extension points and the integrations that contribute to
 *       them;</li>
 *   <li>{@link de.splatgames.parison.module.api.service}: services a module publishes for other modules to read its
 *       data;</li>
 *   <li>{@link de.splatgames.parison.module.api.payload}: data one module keeps inside another module's documents;</li>
 *   <li>{@link de.splatgames.parison.module.api.reference}: typed references to files and to things other modules
 *       define;</li>
 *   <li>{@link de.splatgames.parison.module.api.template}: folder templates a new project can start with;</li>
 *   <li>{@link de.splatgames.parison.module.api.tool}: tools a module offers to agents, with the edits they return in
 *       {@code tool.edit};</li>
 *   <li>{@link de.splatgames.parison.module.api.prompt} and {@link de.splatgames.parison.module.api.resource}:
 *       prompts and resources a module offers to agents;</li>
 *   <li>{@link de.splatgames.parison.module.api.scope}: scopes along which a project narrows who may change
 *       what;</li>
 *   <li>{@link de.splatgames.parison.module.api.manifest}: the module manifest a server reads before it loads any
 *       code;</li>
 *   <li>{@link de.splatgames.parison.module.api.version}: semantic versions and version ranges;</li>
 *   <li>{@link de.splatgames.parison.module.api.testing}: checks a module in its own tests the way the server loads
 *       it.</li>
 * </ul>
 * Packages named {@code internal} are internal to Parison and not for modules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleId
 */
package de.splatgames.parison.module.api;
