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

package de.splatgames.parison.server.workspace.activity.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.workspace.activity.persistence.RecentDocumentEntity;
import de.splatgames.parison.server.workspace.activity.persistence.RecentDocumentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the row of {@code recent_document} for a user and a document, in a transaction of its own.
 *
 * <p>The own transaction keeps a failed touch from undoing the request that caused it: two requests of the same user
 * for the same document may both try to insert the first row, and the loser fails on the unique constraint.
 * {@link ActivityRecorder} catches that, because the winner wrote a time that is just as good.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class RecentDocumentTouches {

    /**
     * Stores the rows.
     */
    @NotNull
    private final RecentDocumentRepository recent;

    /**
     * The source of row ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the component.
     *
     * @param recent stores the rows
     * @param clock  the source of row ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public RecentDocumentTouches(@NotNull final RecentDocumentRepository recent, @NotNull final Clock clock) {
        this.recent = Objects.requireNonNull(recent, "recent");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records that a user opened or changed a document.
     *
     * @param userId     the user
     * @param documentId the document, which must exist
     * @param at         when it happened
     * @throws org.springframework.dao.DataAccessException if the row cannot be written, for example because the
     *                                                     document was deleted in the meantime
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void touch(@NotNull final UUID userId, @NotNull final UUID documentId, @NotNull final Instant at) {
        final Optional<RecentDocumentEntity> existing = this.recent.findByUserIdAndDocumentId(userId, documentId);
        if (existing.isPresent()) {
            existing.get().touch(at);
        } else {
            this.recent.saveAndFlush(new RecentDocumentEntity(UUID.fromString(OrderedIds.next(this.clock)), userId,
                    documentId, at));
        }
    }
}
