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
 * The security log: what happened to accounts, sign-ins and the server's settings, who did it and through what.
 *
 * <p>Every authentication event and every administrative action writes an entry through
 * {@link de.splatgames.parison.server.identity.securitylog.service.SecurityEvents}. Administrators read the log
 * filtered by person, kind and time, so it answers a question such as "what happened with Aiko's account?". Entries
 * never hold a password, a token, a code or any other secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.identity.securitylog.service.SecurityEvents
 * @see de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind
 */
package de.splatgames.parison.server.identity.securitylog.service;
