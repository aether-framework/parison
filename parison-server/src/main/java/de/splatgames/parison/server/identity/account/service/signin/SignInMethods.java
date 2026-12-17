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
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * The ways to sign in, collected from every {@link SignInMethodSource}.
 *
 * <p>The password is a source of its own, {@link Password}, ordered first; passkeys and providers add theirs. The
 * service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignInMethodSource
 */
@Component
public class SignInMethods {

    /**
     * The sources, in their order.
     */
    @NotNull
    @Unmodifiable
    private final List<SignInMethodSource> sources;

    /**
     * Creates the service.
     *
     * @param sources the sources, in their order
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    public SignInMethods(@NotNull final List<SignInMethodSource> sources) {
        this.sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
    }

    /**
     * Returns the methods a person may choose when they accept an invitation.
     *
     * @return the methods of every source, in the sources' order
     */
    @NotNull
    @Unmodifiable
    public List<SignInMethodSource.Method> offered() {
        return this.sources.stream().flatMap(source -> source.offered().stream()).toList();
    }

    /**
     * Returns the methods an account can sign in with.
     *
     * @param user the account
     * @return the methods of every source, in the sources' order; empty for an account that cannot sign in yet
     */
    @NotNull
    @Unmodifiable
    public List<SignInMethodSource.Method> of(@NotNull final UserEntity user) {
        Objects.requireNonNull(user, "user");
        return this.sources.stream().flatMap(source -> source.of(user).stream()).toList();
    }

    /**
     * Tells whether an account has a second factor.
     *
     * @param user the account
     * @return {@code true} if any source says so
     */
    public boolean secondFactor(@NotNull final UserEntity user) {
        Objects.requireNonNull(user, "user");
        return this.sources.stream().anyMatch(source -> source.secondFactor(user));
    }

    /**
     * The password: offered to everyone who accepts an invitation, and had by every account with a password hash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Component
    @Order(0)
    public static class Password implements SignInMethodSource {

        /**
         * The one password method.
         */
        @NotNull
        private static final List<Method> PASSWORD = List.of(new Method("PASSWORD", "PASSWORD", "Password"));

        /**
         * Creates the source; Spring instantiates it while scanning components.
         */
        public Password() {
            // Stateless.
        }

        /**
         * {@inheritDoc}
         *
         * @return the password
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<Method> offered() {
            return PASSWORD;
        }

        /**
         * {@inheritDoc}
         *
         * @param user {@inheritDoc}
         * @return the password if the account has one
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<Method> of(@NotNull final UserEntity user) {
            return user.passwordHash() == null ? List.of() : PASSWORD;
        }
    }
}
