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

import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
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
 * A stored organization, such as a studio: the table {@code organization}.
 *
 * <p>The slug names the organization in addresses and never changes; the name may. The entity is mutable and confined
 * to the transaction that loaded it; {@link OrganizationService} is the only code that changes it. {@link #version()}
 * is Hibernate's optimistic lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationRepository
 */
@Entity
@Table(name = "organization")
public class OrganizationEntity {

    /**
     * The organization id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The short lower-case name in addresses.
     */
    @Column(name = "slug", nullable = false, length = 40)
    @Nullable
    private String slug;

    /**
     * The name people see.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * When the organization was created.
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
    protected OrganizationEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an organization.
     *
     * @param id        the organization id
     * @param slug      the checked slug
     * @param name      the checked name
     * @param createdAt the creation time
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrganizationEntity(@NotNull final UUID id,
                              @NotNull final String slug,
                              @NotNull final String name,
                              @NotNull final Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.slug = Objects.requireNonNull(slug, "slug");
        this.name = Objects.requireNonNull(name, "name");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /**
     * Returns the organization id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the short name in addresses.
     *
     * @return the slug
     */
    @NotNull
    public String slug() {
        return Objects.requireNonNull(this.slug, "slug");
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
     * Returns when the organization was created.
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
     * Renames the organization.
     *
     * @param newName the checked new name
     */
    public void rename(@NotNull final String newName) {
        this.name = newName;
    }
}
