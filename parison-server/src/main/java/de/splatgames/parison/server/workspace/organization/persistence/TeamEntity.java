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

package de.splatgames.parison.server.workspace.organization.persistence;

import de.splatgames.parison.server.workspace.organization.service.TeamService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A team inside an organization: the table {@code team}.
 *
 * <p>A team's name is unique in its organization regardless of case; the entity keeps the lower-case
 * {@linkplain #nameKey() key} the database checks that on. The entity is mutable and confined to the transaction that
 * loaded it; {@link TeamService} is the only code that changes it. {@link #version()} is Hibernate's optimistic lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamRepository
 */
@Entity
@Table(name = "team")
public class TeamEntity {

    /**
     * The team id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The organization the team belongs to.
     */
    @Column(name = "organization_id", nullable = false)
    @Nullable
    private UUID organizationId;

    /**
     * The name people see.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * The lower-case name, unique in the organization.
     */
    @Column(name = "name_key", nullable = false, length = 100)
    @Nullable
    private String nameKey;

    /**
     * What the team does, or {@code null}.
     */
    @Column(name = "description", length = 200)
    @Nullable
    private String description;

    /**
     * The activities the team suggests its people do, as a compact JSON array, or {@code null} for none.
     */
    @Column(name = "suggested_activities")
    @Nullable
    private String suggestedActivities;

    /**
     * The language the team suggests its people work in, or {@code null} for none.
     */
    @Column(name = "suggested_language", length = 35)
    @Nullable
    private String suggestedLanguage;

    /**
     * When the team was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * The optimistic lock version.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected TeamEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a team.
     *
     * @param id             the team id
     * @param organizationId the organization
     * @param name           the checked name
     * @param description    the checked description, or {@code null} for none
     * @param createdAt      the creation time
     * @throws NullPointerException if an argument other than {@code description} is {@code null}
     */
    public TeamEntity(@NotNull final UUID id,
                      @NotNull final UUID organizationId,
                      @NotNull final String name,
                      @Nullable final String description,
                      @NotNull final Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.name = Objects.requireNonNull(name, "name");
        this.nameKey = keyOf(name);
        this.description = description;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Returns the key a team name is unique by.
     *
     * @param name the name
     * @return the name in lower case, by the root locale
     */
    @NotNull
    public static String keyOf(@NotNull final String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the team id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the organization the team belongs to.
     *
     * @return the organization id
     */
    @NotNull
    public UUID organizationId() {
        return Objects.requireNonNull(this.organizationId, "organizationId");
    }

    /**
     * Returns the name people see.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the lower-case name, unique in the organization.
     *
     * @return the key
     */
    @NotNull
    public String nameKey() {
        return Objects.requireNonNull(this.nameKey, "nameKey");
    }

    /**
     * Returns what the team does.
     *
     * @return the description, or {@code null} if it has none
     */
    @Nullable
    public String description() {
        return this.description;
    }

    /**
     * Returns when the team was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version, starting at 0
     */
    public long version() {
        return this.version;
    }

    /**
     * Changes the name and the description.
     *
     * @param newName        the checked new name
     * @param newDescription the checked new description, or {@code null} for none
     */
    public void change(@NotNull final String newName, @Nullable final String newDescription) {
        this.name = newName;
        this.nameKey = keyOf(newName);
        this.description = newDescription;
    }

    /**
     * Returns the activities the team suggests its people do.
     *
     * @return a compact JSON array of {@code <module id>:<activity id>}, or {@code null} for none
     */
    @Nullable
    public String suggestedActivities() {
        return this.suggestedActivities;
    }

    /**
     * Returns the language the team suggests its people work in.
     *
     * @return a BCP 47 tag, or {@code null} for none
     */
    @Nullable
    public String suggestedLanguage() {
        return this.suggestedLanguage;
    }

    /**
     * Replaces what the team suggests its people do.
     *
     * @param activities a compact JSON array of checked activities, or {@code null} for none
     * @param language   a checked language tag, or {@code null} for none
     */
    public void suggest(@Nullable final String activities, @Nullable final String language) {
        this.suggestedActivities = activities;
        this.suggestedLanguage = language;
    }
}
