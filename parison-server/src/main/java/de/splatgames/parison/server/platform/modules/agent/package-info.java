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
 * What modules offer agents, served for one actor at a time: the call a module's code receives, with the project's
 * documents capped by what the actor may read, and the loading of the modules' scopes, prompts and resources.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.agent.ModuleCalls} opens a
 * {@link de.splatgames.parison.server.platform.modules.agent.ModuleCall} for an actor's
 * {@link de.splatgames.parison.server.workspace.project.permission.EffectiveAccess}; tools, prompts and resources all
 * read through such a call, so they never disagree on what a caller sees. The sub-packages hold the rest:
 * <ul>
 *   <li>{@link de.splatgames.parison.server.platform.modules.agent.scope}: the scopes modules declare, the values a
 *       project offers, and which values a change touches;</li>
 *   <li>{@link de.splatgames.parison.server.platform.modules.agent.content}: the prompts and resources modules
 *       offer.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A call's documents are those the person may read, narrowed by the actor's effective access: modules it may
 *       not see and documents it may not read are absent, as if they did not exist. Pending suggestions are never
 *       among them.</li>
 *   <li>A call lives as long as the request it serves; module code that keeps it and uses it later, or from another
 *       thread, is refused.</li>
 *   <li>Module code that throws is contained: the failure is logged against the module and reaches the caller as a
 *       {@link de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure}, never as a broken request.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.modules.agent;
