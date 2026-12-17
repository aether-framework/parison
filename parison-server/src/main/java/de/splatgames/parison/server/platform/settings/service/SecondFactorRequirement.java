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
 * Who must use a second factor (an authenticator app or a passkey) when signing in with a password.
 *
 * <p>The names are stored and sent by the API; they never change. People who sign in through a provider use the
 * provider's second factor instead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettings#secondFactor()
 */
public enum SecondFactorRequirement {

    /**
     * A second factor is optional for everyone.
     */
    NOBODY,

    /**
     * Server administrators must use one.
     */
    ADMINISTRATORS,

    /**
     * Everyone must use one.
     */
    EVERYONE
}
