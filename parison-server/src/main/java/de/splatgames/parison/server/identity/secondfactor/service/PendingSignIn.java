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

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.core.authority.FactorGrantedAuthority;

/**
 * A sign-in whose first step was right and that waits for its second step, kept in the browser's session.
 *
 * <p>The first step is the password, or a sign-in through a provider that does not check a second factor itself.
 * While the record waits the browser is not signed in: the session's security context stays empty, so every endpoint
 * that needs a signed-in person refuses it. Only the endpoints of the second step read this record.
 *
 * @param userId     the account
 * @param username   the account's login name
 * @param credential a fingerprint of the account's password hash when the first step was proven, so a password
 *                   changed or reset since ends the step
 * @param step       what the step is
 * @param first      how the first step was proven: {@link #PASSWORD} or {@link #PROVIDER}
 * @param provider   the key of the provider of a {@link #PROVIDER} first step, or {@code null}
 * @param firstAt    when the first step was proven
 * @param expiresAt  until when the step can be finished
 * @param failures   how many wrong codes were sent in this step
 * @param keep       the session attributes to set once the sign-in finishes, such as a provider's sign-in marker
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record PendingSignIn(@NotNull UUID userId,
                            @NotNull String username,
                            @NotNull String credential,
                            @NotNull Step step,
                            @NotNull String first,
                            @Nullable String provider,
                            @NotNull Instant firstAt,
                            @NotNull Instant expiresAt,
                            int failures,
                            @NotNull @Unmodifiable Map<String, Serializable> keep) implements Serializable {

    /**
     * A first step proven with the password.
     */
    public static final String PASSWORD = "password";

    /**
     * A first step proven at a sign-in provider.
     */
    public static final String PROVIDER = "provider";

    /**
     * The version of the serialized form, which Spring Session stores.
     */
    @Serial
    private static final long serialVersionUID = 2L;

    /**
     * Checks the parts and copies the attributes.
     *
     * @throws NullPointerException     if a required part is {@code null}
     * @throws IllegalArgumentException if {@code first} is neither {@link #PASSWORD} nor {@link #PROVIDER}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PendingSignIn {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(credential, "credential");
        Objects.requireNonNull(step, "step");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(firstAt, "firstAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (!PASSWORD.equals(first) && !PROVIDER.equals(first)) {
            throw new IllegalArgumentException("A first step is password or provider, not " + first);
        }
        keep = Collections.unmodifiableMap(new LinkedHashMap<>(keep));
    }

    /**
     * Returns the same step with one more wrong code.
     *
     * @return the new record
     */
    @NotNull
    public PendingSignIn failed() {
        return new PendingSignIn(this.userId, this.username, this.credential, this.step, this.first, this.provider,
                this.firstAt, this.expiresAt, this.failures + 1, this.keep);
    }

    /**
     * Returns the factor the first step proved, with the time it was proven.
     *
     * @return the factor
     */
    @NotNull
    public FactorGrantedAuthority firstFactor() {
        return BrowserSignIn.factor(PROVIDER.equals(this.first) ? FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY
                : FactorGrantedAuthority.PASSWORD_AUTHORITY, this.firstAt);
    }

    /**
     * Describes the step without the fingerprint and the kept attributes.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "PendingSignIn[" + this.username + ", " + this.first + ", " + this.step + ", until " + this.expiresAt
                + "]";
    }

    /**
     * What a waiting sign-in still needs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Step {

        /**
         * One of the person's second factors.
         */
        SECOND_FACTOR,

        /**
         * Setting up a second factor, which the server requires and whose grace period is over.
         */
        SET_UP_SECOND_FACTOR
    }
}
