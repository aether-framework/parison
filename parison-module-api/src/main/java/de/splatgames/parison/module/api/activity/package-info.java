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
 * Declares activities: the things a person does in a project with a module, named in their words, such as "Paint maps"
 * or "Translate texts".
 *
 * <p>A module declares an activity with {@link de.splatgames.parison.module.api.ModuleSpec#activity(String)} and
 * describes it through the returned {@link ActivitySpec}; the checked result is an {@link ActivityDefinition} of the
 * module's {@link de.splatgames.parison.module.api.ModuleDefinition}.
 *
 * <p>Definitions are immutable and thread-safe; a specification is confined to the thread that runs the declaration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivitySpec
 */
package de.splatgames.parison.module.api.activity;
