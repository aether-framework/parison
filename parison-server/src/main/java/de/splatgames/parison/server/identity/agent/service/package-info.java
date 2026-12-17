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
 * Agent connections and their keys: connecting from the consent page, listing, changing, revoking and expiring
 * connections, and the connection keys clients without a browser sign-in paste in.
 *
 * <p>An agent is an AI client a person connects to Parison over the Model Context Protocol; it reads and edits
 * project data for that person under the same rules as people. What a connection may reach and its mode are in
 * {@link de.splatgames.parison.server.identity.agent.grant}; what a project allows agents and how one edit is routed
 * are in {@link de.splatgames.parison.server.identity.agent.policy}. An agent is never a project member and never has
 * a role; a connection's rights are never more than its person's, recomputed on every call.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A connection belongs to one person; only that person, and administrators for revoking, act on it.</li>
 *   <li>Revoking takes effect on the connection's next call. It optionally undoes what the agent did and rejects its
 *       open suggestions; both follow-ups are off unless the person asks for them.</li>
 *   <li>A connection unused for the configured time expires after a notice to its person.</li>
 *   <li>A key belongs to one connection, with its rights, mode and history; its secret is shown once and stored only as
 *       a hash; it expires, and an administrator can switch keys off for the installation. Personal API tokens never
 *       reach the agents' endpoint.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.identity.agent.service;
