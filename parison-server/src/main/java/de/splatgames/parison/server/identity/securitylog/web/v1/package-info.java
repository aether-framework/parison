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
 * The REST controller of the security log, version 1 of the API.
 *
 * <p>Server administrators read the log at {@code /api/v1/security-events}, newest first, filtered by person, kind
 * and time. The bodies are in {@code securitylog.dto}; the controller imports nothing from the persistence layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.securitylog.web.v1.SecurityEventController
 */
package de.splatgames.parison.server.identity.securitylog.web.v1;
