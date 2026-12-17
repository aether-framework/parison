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
 * Who may call which endpoint: sessions, API tokens, CSRF protection and the answers to refused requests.
 *
 * <p>{@link de.splatgames.parison.server.common.security.SecurityConfiguration} sets the rules: the shell, the server
 * description, the setup, the login and the API documentation are public, every other {@code /api} endpoint needs a
 * logged-in user. Browsers log in with a session cookie and send the CSRF token with every changing request; tools send
 * a personal API token, checked by {@link de.splatgames.parison.server.common.security.ApiTokenFilter}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.common.security.SecurityConfiguration
 */
package de.splatgames.parison.server.common.security;
