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
 * The machinery behind a module's declaration, and helpers that several packages of the module API share.
 *
 * <p>{@link de.splatgames.parison.module.api.internal.ModuleRecorder} is the specification a module's {@code define}
 * method receives: it records the declaration with the recorders of document types, activities and illustrations,
 * checks it, and builds the {@link de.splatgames.parison.module.api.ModuleDefinition}. It also runs declarations of
 * release notes outside a module. Beside it sit the syntax of module ids and of the names that follow it, and the
 * check of demo names.
 *
 * <p>The package is internal to Parison and not for modules. Its types may change or disappear in any release, and no
 * public type of the module API names one of them in its signature.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
package de.splatgames.parison.module.api.internal;

import org.jetbrains.annotations.ApiStatus;
