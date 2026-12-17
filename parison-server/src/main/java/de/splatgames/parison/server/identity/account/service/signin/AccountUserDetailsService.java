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
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsPasswordService;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gives Spring Security the login data of the accounts, and stores a password hash upgraded at sign-in.
 *
 * <p>Only an {@linkplain UserEntity#active() active} account with a password can sign in with one. Every other
 * account (invited, disabled, or one that signs in only through a provider) is reported as unknown, so Spring
 * Security checks a stand-in hash and answers exactly as for a wrong password, in about the same time; nobody learns
 * from the answer whether an account exists or in which state it is.
 *
 * <p>When a stored hash is in an older format (bcrypt), Spring Security hashes the password just checked with the
 * current format (PBKDF2) and passes it to {@link #updatePassword}, which stores it.
 *
 * <p>The service is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AccountUserDetailsService implements UserDetailsService, UserDetailsPasswordService {

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the service.
     *
     * @param users stores accounts
     * @throws NullPointerException if {@code users} is {@code null}
     */
    public AccountUserDetailsService(@NotNull final UserRepository users) {
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns the login data of an account that can sign in with a password.
     *
     * @param username the login name
     * @return the login data
     * @throws UsernameNotFoundException if no account has that name, or it is not active or has no password
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(@NotNull final String username) {
        final UserEntity user = this.users.findByUsername(username).filter(UserEntity::active)
                .orElseThrow(() -> new UsernameNotFoundException("No such user"));
        final UserDetails details = details(user);
        if (details == null) {
            throw new UsernameNotFoundException("No such user");
        }
        return details;
    }

    /**
     * Stores the hash of a password that was upgraded to the current format at sign-in.
     *
     * @param user        the login data that just signed in
     * @param newPassword the new hash, in the current format
     * @return the login data with the new hash
     * @throws UsernameNotFoundException if the account no longer exists
     */
    @NotNull
    @Override
    @Transactional
    public UserDetails updatePassword(@NotNull final UserDetails user, @Nullable final String newPassword) {
        final UserEntity stored = this.users.findByUsername(user.getUsername())
                .orElseThrow(() -> new UsernameNotFoundException("No such user"));
        stored.changePassword(newPassword);
        this.users.save(stored);
        final UserDetails details = details(stored);
        if (details == null) {
            throw new UsernameNotFoundException("No such user");
        }
        return details;
    }

    /**
     * Turns an account into login data.
     *
     * @param user the account
     * @return the login data with the account's authorities, or {@code null} if the account has no password
     */
    @Nullable
    private static UserDetails details(@NotNull final UserEntity user) {
        final String hash = user.passwordHash();
        if (hash == null) {
            return null;
        }
        return User.withUsername(user.username()).password(hash).authorities(authorities(user))
                .disabled(!user.active()).build();
    }

    /**
     * Returns the authorities of an account: {@code ROLE_USER}, and {@code ROLE_ADMIN} for administrators.
     *
     * <p>Decisions never rest on them: {@code CurrentUser} reads the account again on every request.
     *
     * @param user the account
     * @return the authorities
     */
    @NotNull
    public static List<GrantedAuthority> authorities(@NotNull final UserEntity user) {
        return user.administrator()
                ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
                : List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
}
