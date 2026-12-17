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
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the authenticator apps of accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TotpSecretEntity
 */
public interface TotpSecretRepository extends JpaRepository<TotpSecretEntity, UUID> {

    /**
     * Returns the app of an account, locked until the transaction ends, so two requests with the same code run one
     * after the other and only the first finds its step unused.
     *
     * @param userId the account
     * @return the app, or empty if the account has none
     */
    @NotNull
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select totp from TotpSecretEntity totp where totp.userId = :userId")
    Optional<TotpSecretEntity> lock(@NotNull @Param("userId") final UUID userId);
}
