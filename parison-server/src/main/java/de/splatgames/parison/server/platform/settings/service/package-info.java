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
 * The settings an administrator changes while the server runs: its public address, the email server, who may sign in
 * with a password, and who must use a second factor.
 *
 * <p>{@link de.splatgames.parison.server.platform.settings.service.ServerSettings} reads and changes them with their
 * types and rules and writes a security log entry for every change.
 * {@link de.splatgames.parison.server.platform.settings.service.ServerLocks} lets a transaction run a check and a
 * change alone, such as the setup of the first administrator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.platform.settings.service.ServerSettings
 */
package de.splatgames.parison.server.platform.settings.service;
