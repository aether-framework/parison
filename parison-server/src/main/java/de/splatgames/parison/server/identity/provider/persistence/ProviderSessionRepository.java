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

package de.splatgames.parison.server.identity.provider.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the browser sign-ins a provider may end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderSessionEntity
 */
public interface ProviderSessionRepository extends JpaRepository<ProviderSessionEntity, UUID> {

    /**
     * Finds the sign-ins of one provider session.
     *
     * @param providerId the provider
     * @param sid        the provider's session id
     * @return the sign-ins
     */
    @NotNull
    List<ProviderSessionEntity> findByProviderIdAndSid(@NotNull final UUID providerId, @NotNull final String sid);

    /**
     * Finds the sign-ins of one person through a provider.
     *
     * @param providerId the provider
     * @param subject    the provider's id of the person
     * @return the sign-ins
     */
    @NotNull
    List<ProviderSessionEntity> findByProviderIdAndSubject(@NotNull final UUID providerId,
                                                           @NotNull final String subject);

    /**
     * Forgets the sign-ins of an account through a provider.
     *
     * @param providerId the provider
     * @param userId     the account
     * @return the number of forgotten rows
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from ProviderSessionEntity signIn where signIn.providerId = :providerId "
            + "and signIn.userId = :userId")
    int deleteByProviderAndUser(@NotNull @Param("providerId") final UUID providerId,
                                @NotNull @Param("userId") final UUID userId);

    /**
     * Forgets sign-ins older than a time, whose browser sessions ended long ago.
     *
     * @param before the time
     * @return the number of forgotten rows
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from ProviderSessionEntity signIn where signIn.createdAt < :before")
    int deleteOlderThan(@NotNull @Param("before") final Instant before);
}
