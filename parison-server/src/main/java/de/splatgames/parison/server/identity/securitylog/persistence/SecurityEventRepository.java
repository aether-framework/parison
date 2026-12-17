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

package de.splatgames.parison.server.identity.securitylog.persistence;

import java.time.Instant;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores the security log.
 *
 * <p>Only inserts and reads are used, apart from {@link #deleteOlderThan(Instant)} for the retention: the log is
 * append-only. Filtered pages are read through {@link JpaSpecificationExecutor}, because each filter of the log is
 * optional.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SecurityEventEntity
 */
public interface SecurityEventRepository extends JpaRepository<SecurityEventEntity, Long>,
        JpaSpecificationExecutor<SecurityEventEntity> {

    /**
     * Deletes the entries that happened before a time; an entry exactly at that time stays.
     *
     * <p>The statement is plain SQL because the entity is immutable, and Hibernate refuses mutation queries on
     * immutable entities.
     *
     * @param before the time
     * @return the number of deleted entries
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "delete from security_event where occurred_at < :before", nativeQuery = true)
    int deleteOlderThan(@NotNull @Param("before") final Instant before);
}
