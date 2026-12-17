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

import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores one-time links.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccountLinkEntity
 */
public interface AccountLinkRepository extends JpaRepository<AccountLinkEntity, UUID> {

    /**
     * Returns the link with a token hash, locked until the transaction ends, so two redemptions of the same link run
     * one after the other and only the first finds it open.
     *
     * @param tokenHash the SHA-256 hash of the token
     * @return the link, or empty if no link has that hash
     */
    @NotNull
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select link from AccountLinkEntity link where link.tokenHash = :tokenHash")
    Optional<AccountLinkEntity> lockByTokenHash(@NotNull @Param("tokenHash") final String tokenHash);

    /**
     * Returns the link with a token hash, without locking it.
     *
     * @param tokenHash the SHA-256 hash of the token
     * @return the link, or empty if no link has that hash
     */
    @NotNull
    Optional<AccountLinkEntity> findByTokenHash(@NotNull final String tokenHash);

    /**
     * Returns the links of an account with a purpose that were neither used nor canceled, expired ones included.
     *
     * @param userId  the account
     * @param purpose the purpose
     * @return the links, oldest first
     */
    @NotNull
    List<AccountLinkEntity> findByUserIdAndPurposeAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(
            @NotNull final UUID userId, @NotNull final LinkPurpose purpose);

    /**
     * Returns the links of an account that were neither used nor canceled, expired ones included.
     *
     * @param userId the account
     * @return the links, oldest first
     */
    @NotNull
    List<AccountLinkEntity> findByUserIdAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(
            @NotNull final UUID userId);

    /**
     * Tells whether a link of a purpose was created for an account after a time, used, canceled or not.
     *
     * @param userId  the account
     * @param purpose the purpose
     * @param after   the time
     * @return {@code true} if there is such a link
     */
    boolean existsByUserIdAndPurposeAndCreatedAtAfter(@NotNull final UUID userId,
                                                      @NotNull final LinkPurpose purpose,
                                                      @NotNull final Instant after);
}
