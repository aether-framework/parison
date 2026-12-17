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

package de.splatgames.parison.server.identity.account.service.signin;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A kind of sign-in the server offers, such as the password, passkeys or a provider.
 *
 * <h2>Contract</h2>
 * <p>Each Spring bean of this type adds its methods to {@link SignInMethods}, in the order of the beans
 * ({@link org.springframework.core.annotation.Order}; the password comes first). A source answers three questions:
 * <ul>
 *   <li>{@link #offered()}: what a person may choose when they accept an invitation and what the sign-in page shows,
 *       such as one entry per enabled provider. It is asked on every request of those pages, so it is cheap.</li>
 *   <li>{@link #of(UserEntity)}: which of its methods an account can sign in with now, for the people list and the
 *       account page.</li>
 *   <li>{@link #secondFactor(UserEntity)}: whether the account has a second factor from this source.</li>
 * </ul>
 * Every method is called inside a read-only transaction or none, returns quickly, and never throws for an account
 * that has none of its methods; it returns an empty list or {@code false} instead. Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignInMethods
 */
public interface SignInMethodSource {

    /**
     * Returns the methods a person may choose when they accept an invitation.
     *
     * @return the methods, in the order to show them; empty if the source offers none at the moment
     */
    @NotNull
    @Unmodifiable
    List<Method> offered();

    /**
     * Returns the methods of this source an account can sign in with.
     *
     * @param user the account
     * @return the methods, empty if it has none of them
     */
    @NotNull
    @Unmodifiable
    List<Method> of(@NotNull final UserEntity user);

    /**
     * Tells whether an account has a second factor from this source, such as an authenticator app.
     *
     * @param user the account
     * @return {@code true} if it has one; the default is {@code false}
     */
    default boolean secondFactor(@NotNull final UserEntity user) {
        return false;
    }

    /**
     * One way to sign in.
     *
     * @param kind  what kind of method it is: {@code PASSWORD}, {@code PASSKEY} or {@code PROVIDER}
     * @param id    identifies the method within its kind, such as a provider's registration id; the kind's name for
     *              a kind with only one method
     * @param label the name people know it by, such as {@code Keycloak}; for {@code PASSWORD} and {@code PASSKEY}
     *              the interface writes its own words
     * @param icon  the name of the icon a provider's button shows, such as {@code key}; {@code null} for kinds whose
     *              icon the interface chooses
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Method(@NotNull String kind, @NotNull String id, @NotNull String label, @Nullable String icon) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if a part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Method {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
        }

        /**
         * Creates a method without an icon of its own.
         *
         * @param kind  what kind of method it is
         * @param id    identifies the method within its kind
         * @param label the name people know it by
         * @throws NullPointerException if a part is {@code null}
         */
        public Method(@NotNull final String kind, @NotNull final String id, @NotNull final String label) {
            this(kind, id, label, null);
        }
    }
}
