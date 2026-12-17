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
 * Who acts in a request: a person alone, or an agent acting for a person over one of their connections.
 *
 * <p>An {@link de.splatgames.parison.server.common.actor.Actor} is the one value every permission check, every
 * attribution of a stored change and every live notice is computed from. Within a request it comes from the security
 * context through {@link de.splatgames.parison.server.common.actor.Actors}; anything that crosses a thread, such as
 * the live hub or an export running in the background, carries the actor explicitly instead of reading the context
 * again.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>An agent is never more than its person: whatever an actor with an agent may do is a subset of what the person
 *       alone may do now.</li>
 *   <li>An agent is never hidden: every row an agent's request writes carries the person, the connection, the agent's
 *       name at that time and the tool call.</li>
 *   <li>An agent is never the person's second browser tab: it is told apart from the person by
 *       {@link de.splatgames.parison.server.common.actor.Actor#participant()}.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.common.actor;
