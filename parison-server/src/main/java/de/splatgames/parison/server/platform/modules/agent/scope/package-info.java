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
 * The scopes modules declare: dimensions such as the language of a translation along which a project narrows who may
 * change what, for people and agents alike.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.agent.scope.ModuleScopes} lists the declared scopes, the
 * values a project offers for the rule pickers, and asks a document type's resolver which values a change touches.
 * The permission model compares the touch with the rules; the write guard asks for every change it checks.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A resolver that throws, or returns nothing, is logged against its module, and the change counts as touching
 *       every scope of the module as a whole: people narrowed on a scope cannot make it, the others can.</li>
 *   <li>A change of a type without a resolver, or of a module that is not active, touches no scope.</li>
 *   <li>Listing values never fails a request: a module whose listing fails offers no values, and the failure is
 *       logged.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.modules.agent.scope;
