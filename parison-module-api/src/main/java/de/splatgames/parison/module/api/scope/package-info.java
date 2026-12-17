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
 * Module scopes: dimensions along which a project narrows who may change what, such as the language of a translation,
 * for people and agents alike.
 *
 * <p>A module names a scope with a {@link de.splatgames.parison.module.api.scope.ScopeRef}, declares it with
 * {@link de.splatgames.parison.module.api.ModuleSpec#scope(ScopeRef)}, and tells for every change of a document type
 * which values it touches with a {@link de.splatgames.parison.module.api.scope.ScopeResolver}.
 *
 * <h2>Rules</h2>
 * A rule on a scope says which values a person, a team or an agent may change; it narrows changes only, never reads.
 * Owners and administrators are never narrowed. A rule never widens what a role allows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.module.api.scope;
