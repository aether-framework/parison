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
 * Reads and changes the agent settings, checks every value and records each change in the security log.
 *
 * <p>These are how the installation lets agents in beyond the two switches: whether programs may register
 * themselves, the addresses a sign-in may return to, the limits each agent works under, and the address agents
 * connect to. The values live in the server settings under {@code agents.}, which {@link
 * de.splatgames.parison.server.platform.settings.service.ServerSettings#agents()} reads on every check, so a change
 * takes effect with the next sign-in or call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.parison.server.identity.agent.settings.service;
