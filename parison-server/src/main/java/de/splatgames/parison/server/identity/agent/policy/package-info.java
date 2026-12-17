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
 * What a project allows agents, and how each edit of an agent is routed.
 *
 * <p>A project owner sets a {@link de.splatgames.parison.server.identity.agent.policy.AgentPolicy policy} that a
 * connection can only make stricter. {@link de.splatgames.parison.server.identity.agent.policy.AgentModes} decides for
 * every single edit a tool produces whether it is stored, suggested or refused, by the connection's mode, its grant and
 * the policy.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The mode is the server's: no tool, argument, module or client can store what the mode or the policy says must
 *       wait. The decision is made per edit, by the host, never by the tool.</li>
 *   <li>An agent may always ask to suggest instead of storing; it can never ask to store what must be suggested.</li>
 *   <li>Deleting is a suggestion in every mode but accept-all, and refused where the grant or the policy does not
 *       allow deleting.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.identity.agent.policy;
