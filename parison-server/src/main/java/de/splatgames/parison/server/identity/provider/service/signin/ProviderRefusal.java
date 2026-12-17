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

package de.splatgames.parison.server.identity.provider.service.signin;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A sign-in through a provider that Parison refuses, with the reason the browser is sent back with.
 *
 * <p>The browser comes back to the page it started from with {@code ?problem=} and the reason's code, which the page
 * turns into a sentence. The message is for the security log and the test sign-in; it never carries a token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProviderRefusal extends RuntimeException {

    /**
     * The serial version.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Why the sign-in was refused.
     */
    @NotNull
    private final Reason reason;

    /**
     * Creates a refusal.
     *
     * @param reason  why
     * @param message what happened, for the log
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public ProviderRefusal(@NotNull final Reason reason, @NotNull final String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * Returns why the sign-in was refused.
     *
     * @return the reason
     */
    @NotNull
    public Reason reason() {
        return this.reason;
    }

    /**
     * Why a sign-in through a provider was refused. Each has a code the pages know; the codes never change.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * No account here is connected to the provider account, and the provider creates none.
         */
        UNKNOWN("unknown"),

        /**
         * No account is connected, but one has the provider's verified address: its owner signs in to it first and
         * connects the provider there.
         */
        LINK_EXISTING("link-existing"),

        /**
         * The provider account does not meet the provider's conditions, such as a group or an email domain.
         */
        NOT_ALLOWED("not-allowed"),

        /**
         * The connected account is disabled.
         */
        DISABLED("disabled"),

        /**
         * The provider account belonged to a person who was removed from the server.
         */
        REMOVED("removed"),

        /**
         * The provider account is connected to another account already.
         */
        TAKEN("taken"),

        /**
         * The account connected another account of this provider already.
         */
        ALREADY("already"),

        /**
         * The provider account is not the one connected to the signed-in account.
         */
        MISMATCH("mismatch"),

        /**
         * The provider's answer did not check out: state, nonce, issuer, signature or a token exchange.
         */
        FAILED("failed"),

        /**
         * The person canceled at the provider, or the provider refused.
         */
        CANCELED("canceled"),

        /**
         * The sign-in took too long or was started in another browser, so its state is not known here.
         */
        EXPIRED("expired"),

        /**
         * The provider is turned off.
         */
        OFF("provider-off"),

        /**
         * The invitation no longer works.
         */
        LINK("link"),

        /**
         * The provider is set to check a second factor itself, but its ID token does not show one.
         */
        SECOND_FACTOR("second-factor"),

        /**
         * A confirmation through the provider is not fresh: the provider did not ask the person to sign in again just
         * now ({@code auth_time} missing or older than two minutes).
         */
        NOT_FRESH("not-fresh"),

        /**
         * The server's public address is not set, so no provider knows where to send the person back.
         */
        NO_ADDRESS("no-address");

        /**
         * The code the pages know.
         */
        @NotNull
        private final String code;

        /**
         * Creates a reason.
         *
         * @param code the code the pages know
         */
        Reason(@NotNull final String code) {
            this.code = code;
        }

        /**
         * Returns the code the pages know.
         *
         * @return the code, such as {@code not-allowed}
         */
        @NotNull
        public String code() {
            return this.code;
        }
    }
}
