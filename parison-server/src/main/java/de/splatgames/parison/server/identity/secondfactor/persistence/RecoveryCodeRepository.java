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

package de.splatgames.parison.server.identity.secondfactor.persistence;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the recovery codes of accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecoveryCodeEntity
 */
public interface RecoveryCodeRepository extends JpaRepository<RecoveryCodeEntity, UUID> {

    /**
     * Returns every code of an account, used or not.
     *
     * @param userId the account
     * @return the codes
     */
    @NotNull
    List<RecoveryCodeEntity> findByUserId(@NotNull final UUID userId);

    /**
     * Returns the unused codes of an account, locked until the transaction ends, so a code is used once even when
     * two requests send it at the same time.
     *
     * @param userId the account
     * @return the unused codes
     */
    @NotNull
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select code from RecoveryCodeEntity code where code.userId = :userId and code.usedAt is null")
    List<RecoveryCodeEntity> lockUnused(@NotNull @Param("userId") final UUID userId);

    /**
     * Deletes every code of an account.
     *
     * @param userId the account
     * @return how many codes were deleted
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from RecoveryCodeEntity code where code.userId = :userId")
    int deleteByUser(@NotNull @Param("userId") final UUID userId);
}
