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

package de.splatgames.parison.server.identity.secondfactor.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import de.splatgames.parison.server.platform.host.service.SecondFactorReset;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * What second factors add to the ways to sign in: passkeys as a method of their own, and whether an account has a
 * second factor, for the people list.
 *
 * <p>Passkeys are offered on the sign-in and invitation pages while the server's public address is set. The source
 * is ordered after the password. Its nested resets remove, in this order, the authenticator app, the recovery codes
 * and the passkeys. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
@Order(10)
public class SecondFactorMethods implements SignInMethodSource {

    /**
     * The one passkey method.
     */
    @NotNull
    private static final List<Method> PASSKEY = List.of(new Method(SecondFactors.PASSKEY, SecondFactors.PASSKEY,
            "Passkey"));

    /**
     * The authenticator apps.
     */
    @NotNull
    private final TotpFactor totp;

    /**
     * The passkeys.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * Creates the source.
     *
     * @param totp     the authenticator apps
     * @param passkeys the passkeys
     * @throws NullPointerException if an argument is {@code null}
     */
    public SecondFactorMethods(@NotNull final TotpFactor totp, @NotNull final Passkeys passkeys) {
        this.totp = Objects.requireNonNull(totp, "totp");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
    }

    /**
     * {@inheritDoc}
     *
     * @return the passkey while passkeys are available, else nothing
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Method> offered() {
        return this.passkeys.available() ? PASSKEY : List.of();
    }

    /**
     * {@inheritDoc}
     *
     * @param user {@inheritDoc}
     * @return the passkey if the account has one
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<Method> of(@NotNull final UserEntity user) {
        return this.passkeys.count(user) > 0 ? PASSKEY : List.of();
    }

    /**
     * {@inheritDoc}
     *
     * @param user {@inheritDoc}
     * @return {@code true} if the account has an authenticator app or a passkey
     */
    @Override
    public boolean secondFactor(@NotNull final UserEntity user) {
        return this.totp.enabled(user) || this.passkeys.count(user) > 0;
    }

    /**
     * Removes authenticator apps for {@code admin reset-link --clear-2fa}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Component
    @Order(1)
    public static class TotpReset implements SecondFactorReset {

        /**
         * The authenticator apps.
         */
        @NotNull
        private final TotpFactor totp;

        /**
         * Creates the reset.
         *
         * @param totp the authenticator apps
         * @throws NullPointerException if {@code totp} is {@code null}
         */
        public TotpReset(@NotNull final TotpFactor totp) {
            this.totp = Objects.requireNonNull(totp, "totp");
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code totp}
         */
        @NotNull
        @Override
        public String factor() {
            return "totp";
        }

        /**
         * {@inheritDoc}
         *
         * @param user {@inheritDoc}
         * @return {@inheritDoc}
         */
        @Override
        public int clear(@NotNull final UserEntity user) {
            return this.totp.remove(user);
        }
    }

    /**
     * Removes recovery codes for {@code admin reset-link --clear-2fa}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Component
    @Order(2)
    public static class RecoveryCodeReset implements SecondFactorReset {

        /**
         * The recovery codes.
         */
        @NotNull
        private final RecoveryCodes codes;

        /**
         * Creates the reset.
         *
         * @param codes the recovery codes
         * @throws NullPointerException if {@code codes} is {@code null}
         */
        public RecoveryCodeReset(@NotNull final RecoveryCodes codes) {
            this.codes = Objects.requireNonNull(codes, "codes");
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code recovery-codes}
         */
        @NotNull
        @Override
        public String factor() {
            return "recovery-codes";
        }

        /**
         * {@inheritDoc}
         *
         * @param user {@inheritDoc}
         * @return {@inheritDoc}
         */
        @Override
        public int clear(@NotNull final UserEntity user) {
            return this.codes.clear(user);
        }
    }

    /**
     * Removes passkeys for {@code admin reset-link --clear-2fa}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Component
    @Order(3)
    public static class PasskeyReset implements SecondFactorReset {

        /**
         * The passkeys.
         */
        @NotNull
        private final Passkeys passkeys;

        /**
         * Creates the reset.
         *
         * @param passkeys the passkeys
         * @throws NullPointerException if {@code passkeys} is {@code null}
         */
        public PasskeyReset(@NotNull final Passkeys passkeys) {
            this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        }

        /**
         * {@inheritDoc}
         *
         * @return {@code passkey}
         */
        @NotNull
        @Override
        public String factor() {
            return "passkey";
        }

        /**
         * {@inheritDoc}
         *
         * @param user {@inheritDoc}
         * @return {@inheritDoc}
         */
        @Override
        public int clear(@NotNull final UserEntity user) {
            return this.passkeys.clear(user);
        }
    }
}
