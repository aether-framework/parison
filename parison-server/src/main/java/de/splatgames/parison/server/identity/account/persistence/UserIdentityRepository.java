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

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the provider accounts connected to Parison accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UserIdentityEntity
 */
public interface UserIdentityRepository extends JpaRepository<UserIdentityEntity, UUID> {

    /**
     * Finds the Parison account of a provider account.
     *
     * @param providerId the provider
     * @param issuer     the issuer
     * @param subject    the provider's id of the person
     * @return the connection, or empty if the provider account is connected to none
     */
    @NotNull
    Optional<UserIdentityEntity> findByProviderIdAndIssuerAndSubject(@NotNull final UUID providerId,
                                                                     @NotNull final String issuer,
                                                                     @NotNull final String subject);

    /**
     * Finds the provider account of a provider that a Parison account connected.
     *
     * @param providerId the provider
     * @param userId     the account
     * @return the connection, or empty if the account connected none of that provider
     */
    @NotNull
    Optional<UserIdentityEntity> findByProviderIdAndUserId(@NotNull final UUID providerId,
                                                           @NotNull final UUID userId);

    /**
     * Finds the connections of a provider account under any issuer, which is how a provider's logout names it.
     *
     * @param providerId the provider
     * @param subject    the provider's id of the person
     * @return the connections
     */
    @NotNull
    List<UserIdentityEntity> findByProviderIdAndSubject(@NotNull final UUID providerId, @NotNull final String subject);

    /**
     * Returns the provider accounts an account connected.
     *
     * @param userId the account
     * @return the connections, the oldest first
     */
    @NotNull
    List<UserIdentityEntity> findByUserIdOrderByLinkedAtAsc(@NotNull final UUID userId);

    /**
     * Tells whether an account connected a provider account.
     *
     * @param userId the account
     * @return {@code true} if it connected at least one
     */
    boolean existsByUserId(@NotNull final UUID userId);

    /**
     * Tells whether an account connected a provider account of a provider that is turned on.
     *
     * @param userId the account
     * @return {@code true} if it can sign in through a provider
     */
    @Query("select count(identity) > 0 from UserIdentityEntity identity, SignInProviderEntity provider "
            + "where identity.providerId = provider.id and provider.enabled = true and identity.userId = :userId")
    boolean existsEnabledByUserId(@NotNull @Param("userId") final UUID userId);

    /**
     * Counts the accounts connected through a provider.
     *
     * @param providerId the provider
     * @return the number of connections
     */
    long countByProviderId(@NotNull final UUID providerId);

    /**
     * Returns the connections through a provider.
     *
     * @param providerId the provider
     * @return the connections
     */
    @NotNull
    List<UserIdentityEntity> findByProviderId(@NotNull final UUID providerId);
}
