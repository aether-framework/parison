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

package de.splatgames.parison.server.workspace.activity.persistence;

import de.splatgames.parison.server.workspace.activity.service.ProjectVisits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * When a user visits a project: the table {@code project_visit}.
 *
 * <p>There is one row per user and project, moved forward in place. A visit is a run of requests in which no two
 * are further apart than a gap; the first request after a longer pause starts a new visit and makes the end of the
 * one before the {@linkplain #previousVisitAt() previous visit}. The previous visit therefore stays the same for the
 * whole current visit, however many tabs or reloads it has. Rows go with their project and with their user.
 *
 * <p>The entity is not thread-safe; {@link ProjectVisits} loads and changes it inside one transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectVisits
 */
@Entity
@Table(name = "project_visit")
public class ProjectVisitEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The user.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * When the current visit began.
     */
    @Column(name = "started_at", nullable = false)
    @Nullable
    private Instant startedAt;

    /**
     * The latest request of the current visit.
     */
    @Column(name = "last_seen_at", nullable = false)
    @Nullable
    private Instant lastSeenAt;

    /**
     * The end of the visit before the current one, or {@code null} on the first visit.
     */
    @Column(name = "previous_visit_at")
    @Nullable
    private Instant previousVisitAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectVisitEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records the first visit of a user to a project.
     *
     * @param id        the row id
     * @param projectId the project
     * @param userId    the user
     * @param at        when the visit began
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectVisitEntity(@NotNull final UUID id,
                              @NotNull final UUID projectId,
                              @NotNull final UUID userId,
                              @NotNull final Instant at) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.userId = Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(at, "at");
        this.startedAt = at;
        this.lastSeenAt = at;
        this.previousVisitAt = null;
    }

    /**
     * Returns the project.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the user.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns when the current visit began.
     *
     * @return the start of the current visit
     */
    @NotNull
    public Instant startedAt() {
        return Objects.requireNonNull(this.startedAt, "startedAt");
    }

    /**
     * Returns the latest request of the current visit.
     *
     * @return the time of the latest request
     */
    @NotNull
    public Instant lastSeenAt() {
        return Objects.requireNonNull(this.lastSeenAt, "lastSeenAt");
    }

    /**
     * Returns the end of the visit before the current one.
     *
     * @return the end of the previous visit, or {@code null} if this is the first visit
     */
    @Nullable
    public Instant previousVisitAt() {
        return this.previousVisitAt;
    }

    /**
     * Records a request of the user in the project.
     *
     * <p>A request later than {@code gap} after the latest one starts a new visit: the latest request becomes the
     * previous visit's end. Otherwise the current visit continues and the previous visit stays as it is. A time
     * not after the latest request, from a request that finished late, changes nothing.
     *
     * @param at  when the request happened
     * @param gap the longest pause inside one visit
     * @throws NullPointerException if an argument is {@code null}
     */
    public void seen(@NotNull final Instant at, @NotNull final Duration gap) {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(gap, "gap");
        final Instant latest = this.lastSeenAt();
        if (!at.isAfter(latest)) {
            return;
        }
        if (Duration.between(latest, at).compareTo(gap) > 0) {
            this.previousVisitAt = latest;
            this.startedAt = at;
        }
        this.lastSeenAt = at;
    }
}
