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
 * Agents as live participants: an agent's tool that writes parts of a document joins the document's live session in
 * the server's own process and submits its operations through the same path people's operations take.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The operations are the live channel's own: the same kinds, the same payloads, the same checks against a
 *       {@code base}, the same budgets, keyed on the participant.</li>
 *   <li>Viewers receive the agent's operations naming the agent, and the notices a person's would cause; a tile
 *       painted over another participant's is reported to that participant, naming the agent.</li>
 *   <li>An agent is shown in the document's presence while it works and leaves after a quiet time.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.content.live.agent;
