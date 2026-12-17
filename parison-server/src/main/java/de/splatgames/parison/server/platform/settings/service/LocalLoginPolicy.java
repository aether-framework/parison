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

package de.splatgames.parison.server.platform.settings.service;

/**
 * Who may sign in with a password (or passkey) of this server rather than through a sign-in provider.
 *
 * <p>The names are stored and sent by the API; they never change. Administrators always keep their password, so a
 * broken provider never locks the server's administration out; and {@code admin enable-local-login} on the host
 * returns to {@link #EVERYONE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettings#localLogin()
 */
public enum LocalLoginPolicy {

    /**
     * Everyone with a password may use it.
     */
    EVERYONE,

    /**
     * People who connected a sign-in provider must use it; their password no longer signs them in. People without a
     * provider, and administrators, keep their password.
     */
    NOT_FOR_PROVIDER_ACCOUNTS
}
