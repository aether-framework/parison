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

import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the provider accounts of people removed from the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DepartedIdentityEntity
 */
public interface DepartedIdentityRepository extends JpaRepository<DepartedIdentityEntity, UUID> {

    /**
     * Tells whether a provider account belonged to a removed person.
     *
     * @param providerId the provider
     * @param issuer     the issuer
     * @param subject    the provider's id of the person
     * @return {@code true} if it did
     */
    boolean existsByProviderIdAndIssuerAndSubject(@NotNull final UUID providerId,
                                                  @NotNull final String issuer,
                                                  @NotNull final String subject);
}
