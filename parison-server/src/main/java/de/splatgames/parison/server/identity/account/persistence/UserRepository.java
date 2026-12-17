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

package de.splatgames.parison.server.identity.account.persistence;

import de.splatgames.parison.server.identity.account.service.AccountState;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores user accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UserEntity
 */
public interface UserRepository extends JpaRepository<UserEntity, UUID> {

    /**
     * Returns the user with a login name.
     *
     * @param username the login name, lower case
     * @return the user, or empty if no user has that name
     */
    @NotNull
    Optional<UserEntity> findByUsername(@NotNull final String username);

    /**
     * Returns every user.
     *
     * @return the users ordered by login name
     */
    @NotNull
    List<UserEntity> findAllByOrderByUsernameAsc();

    /**
     * Finds the account with an email address.
     *
     * @param email the address in lower case
     * @return the account, or empty if no account has the address
     */
    @NotNull
    Optional<UserEntity> findByEmail(@NotNull final String email);

    /**
     * Counts the users with a state and an administration flag.
     *
     * @param state         the state
     * @param administrator whether the users administer the server
     * @return the number of such users
     */
    long countByStateAndAdministrator(@NotNull final AccountState state, final boolean administrator);

    /**
     * Finds the accounts in one of some states whose login name or display name contains a text, ignoring case.
     *
     * <p>The pattern is a SQL {@code like} pattern in lower case with {@code !} as its escape character, so a caller
     * escapes {@code !}, {@code %} and {@code _} of what a person typed and wraps it in {@code %}.
     *
     * @param states  the states
     * @param pattern the lower-case pattern
     * @param page    how many to return, from the first
     * @return the accounts, by display name and then login name
     */
    @NotNull
    @Query("select account from UserEntity account where account.state in :states"
            + " and (lower(account.username) like :pattern escape '!'"
            + " or lower(account.displayName) like :pattern escape '!')"
            + " order by lower(account.displayName), account.username")
    List<UserEntity> findMatching(@NotNull @Param("states") final Collection<AccountState> states,
                                  @NotNull @Param("pattern") final String pattern,
                                  @NotNull final Pageable page);

    /**
     * Records when somebody signed in, without raising the account's version, so a sign-in never makes an
     * administrator's pending change of the account fail as concurrent.
     *
     * @param id   the account
     * @param when when the person signed in
     * @return the number of changed rows, 1 if the account exists
     */
    @Modifying(flushAutomatically = true)
    @Query("update UserEntity account set account.lastSignInAt = :when where account.id = :id")
    int recordSignIn(@NotNull @Param("id") final UUID id, @NotNull @Param("when") final Instant when);

    /**
     * Records when a person was first welcomed, unless they were welcomed before; leaves the version alone, like
     * {@link #recordSignIn(UUID, Instant)}.
     *
     * @param id   the account
     * @param when when the person was welcomed
     * @return the number of changed rows: 1 the first time, 0 afterwards or if the account does not exist
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserEntity account set account.firstWelcomedAt = :when where account.id = :id "
            + "and account.firstWelcomedAt is null")
    int welcome(@NotNull @Param("id") final UUID id, @NotNull @Param("when") final Instant when);

    /**
     * Returns when a person was first welcomed, read from the table rather than from an entity loaded earlier.
     *
     * @param id the account
     * @return the time, or empty if the person was not welcomed yet or the account does not exist
     */
    @NotNull
    @Query("select account.firstWelcomedAt from UserEntity account where account.id = :id "
            + "and account.firstWelcomedAt is not null")
    Optional<Instant> firstWelcomedAt(@NotNull @Param("id") final UUID id);
}
