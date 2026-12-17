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

package de.splatgames.parison.server.identity.profile.persistence;

import de.splatgames.parison.server.identity.profile.service.ProfileService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A person's profile in one project: the activities they chose, their latest resume point and how far onboarding got.
 *
 * <p>The list values are compact JSON text, written and read by the profile service. The version is an optimistic
 * lock, so two tabs that write at once do not lose each other's change silently: the later one is retried.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProfileService
 */
@Entity
@Table(name = "project_profile")
public class ProjectProfileEntity {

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
     * The person.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The chosen activities as a compact JSON array, or {@code null} while the person has not chosen.
     */
    @Column(name = "activities")
    @Nullable
    private String activities;

    /**
     * The latest resume point as compact JSON, or {@code null} if there is none.
     */
    @Column(name = "resume")
    @Nullable
    private String resume;

    /**
     * When the resume point was written, or {@code null} if there is none.
     */
    @Column(name = "resume_at")
    @Nullable
    private Instant resumeAt;

    /**
     * When the person finished onboarding, or {@code null} if they have not.
     */
    @Column(name = "onboarding_completed_at")
    @Nullable
    private Instant onboardingCompletedAt;

    /**
     * The activities onboarding already asked about, as a compact JSON array.
     */
    @Column(name = "onboarding_asked", nullable = false)
    @Nullable
    private String onboardingAsked;

    /**
     * The modules whose onboarding questions the person was shown, as a compact JSON array; {@code null} for none.
     */
    @Column(name = "onboarding_asked_modules")
    @Nullable
    private String onboardingAskedModules;

    /**
     * When the profile last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * The optimistic lock.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectProfileEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the empty profile of a person in a project.
     *
     * @param id        the row id
     * @param projectId the project
     * @param userId    the person
     * @param at        when the profile was created
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectProfileEntity(@NotNull final UUID id,
                                @NotNull final UUID projectId,
                                @NotNull final UUID userId,
                                @NotNull final Instant at) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.onboardingAsked = "[]";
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
     * Returns the person.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the chosen activities.
     *
     * @return a compact JSON array, or {@code null} while the person has not chosen
     */
    @Nullable
    public String activities() {
        return this.activities;
    }

    /**
     * Returns the latest resume point.
     *
     * @return compact JSON, or {@code null} if there is none
     */
    @Nullable
    public String resume() {
        return this.resume;
    }

    /**
     * Returns when the resume point was written.
     *
     * @return the time, or {@code null} if there is none
     */
    @Nullable
    public Instant resumeAt() {
        return this.resumeAt;
    }

    /**
     * Returns when the person finished onboarding.
     *
     * @return the time, or {@code null} if they have not
     */
    @Nullable
    public Instant onboardingCompletedAt() {
        return this.onboardingCompletedAt;
    }

    /**
     * Returns the activities onboarding already asked about.
     *
     * @return a compact JSON array
     */
    @NotNull
    public String onboardingAsked() {
        return Objects.requireNonNull(this.onboardingAsked, "onboardingAsked");
    }

    /**
     * Returns the modules whose onboarding questions the person was shown.
     *
     * @return a JSON array of module ids, {@code []} for none
     */
    @NotNull
    public String onboardingAskedModules() {
        return this.onboardingAskedModules == null ? "[]" : this.onboardingAskedModules;
    }

    /**
     * Replaces the modules whose onboarding questions the person was shown.
     *
     * @param modules a JSON array of module ids
     * @param at      when the change happened
     */
    public void askedModules(@NotNull final String modules, @NotNull final Instant at) {
        this.onboardingAskedModules = Objects.requireNonNull(modules, "modules");
        this.updatedAt = at;
    }

    /**
     * Returns when the profile last changed.
     *
     * @return the time
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Replaces the chosen activities.
     *
     * @param newActivities a compact JSON array, or {@code null} to forget the choice
     * @param at            when the change happened
     */
    public void choose(@Nullable final String newActivities, @NotNull final Instant at) {
        this.activities = newActivities;
        this.updatedAt = at;
    }

    /**
     * Replaces the onboarding state.
     *
     * @param completedAt when onboarding was finished, or {@code null} if it is not
     * @param asked       the activities it asked about, as a compact JSON array
     * @param at          when the change happened
     */
    public void onboarding(@Nullable final Instant completedAt, @NotNull final String asked,
                           @NotNull final Instant at) {
        this.onboardingCompletedAt = completedAt;
        this.onboardingAsked = Objects.requireNonNull(asked, "asked");
        this.updatedAt = at;
    }

    /**
     * Replaces the resume point.
     *
     * @param point the resume point as compact JSON, or {@code null} to remove it
     * @param at    when the change happened
     */
    public void resumeAt(@Nullable final String point, @NotNull final Instant at) {
        this.resume = point;
        this.resumeAt = point == null ? null : at;
        this.updatedAt = at;
    }
}
