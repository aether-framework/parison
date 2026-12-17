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
 * The prompts and resources modules offer agents, loaded from the active modules' definitions and served for one actor
 * at a time.
 *
 * <p>{@link de.splatgames.parison.server.platform.modules.agent.content.ModulePrompts} lists, renders and completes
 * module prompts; {@link de.splatgames.parison.server.platform.modules.agent.content.ModuleResources} lists module
 * resources and reads them by address. The agents' endpoint adds the core resources, one per document, and speaks
 * the protocol.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Module code runs inside a {@link de.splatgames.parison.server.platform.modules.agent.ModuleCall}, so it sees
 *       only what the actor may read.</li>
 *   <li>A listed resource whose address is not one of its module's templates in the call's project is left out and
 *       logged against the module; a prompt that attaches a resource of another project is refused.</li>
 *   <li>A module's {@code ToolFailure} reaches the client with its message; any other failure is a
 *       {@link de.splatgames.parison.server.platform.modules.agent.ModuleCodeFailure}, logged against the module.</li>
 *   <li>An address no resource of the module matches reads exactly as a resource that does not exist.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.platform.modules.agent.content;
