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
 * Signs agents in and lets them in: Parison as an OAuth 2.1 authorization server for AI clients, and the agents'
 * endpoint as the resource it protects.
 *
 * <p>{@link de.splatgames.parison.server.identity.agent.authorization.AgentAuthorizationConfiguration} sets up both
 * filter chains. A client registers itself ({@code client}), sends the person through the authorization endpoint,
 * the person consents on the shell's consent page ({@code consent}), and the client exchanges the code for opaque
 * tokens bound to the agents' endpoint ({@code token}). The endpoint checks every request's credential and marks it
 * with the connection it came through ({@code resource}).
 *
 * <h2>Invariants</h2>
 * <ul>
 *   <li>Agent credentials ({@code mcp_}) work only at the agents' endpoint, and only there; cookies and personal API
 *       tokens never work there.</li>
 *   <li>Every access token is bound to the agents' endpoint of this server and checked for it on every call.</li>
 *   <li>A credential works only while its connection may act
 *       ({@link de.splatgames.parison.server.identity.agent.authorization.ConnectionLiveness}): revoking, disabling the
 *       person or switching agents off takes effect on the next call.</li>
 *   <li>No code is issued without the person's consent through the consent API, with a fresh proof, for the person
 *       who is signed in.</li>
 *   <li>Redirect addresses are on the administrator's allowlist, at registration and at every sign-in.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.identity.agent.authorization;
