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

package de.splatgames.parison.server.platform.host.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import org.jetbrains.annotations.NotNull;

/**
 * Removes every second factor of an account, for {@code admin reset-link <user> --clear-2fa} on the host.
 *
 * <p>Each kind of second factor the server keeps (an authenticator app, recovery codes, passkeys) provides a Spring
 * bean of this type; the host command calls all of them inside its transaction. Without any such bean, the command
 * says that there is nothing to remove.
 *
 * <p>Implementations write no security log entry of their own; the host command records one
 * {@code SECOND_FACTOR_REMOVED} per implementation that removed something.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostCommands
 */
public interface SecondFactorReset {

    /**
     * Returns the name of the factor, for the output and the security log, such as {@code totp}.
     *
     * @return the name
     */
    @NotNull
    String factor();

    /**
     * Removes every factor of this kind from an account.
     *
     * @param user the account
     * @return how many were removed
     */
    int clear(@NotNull final UserEntity user);
}
